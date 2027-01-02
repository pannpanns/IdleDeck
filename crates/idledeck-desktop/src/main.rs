//! IdleDeck Desktop — Native Rust Windows Controller (rust-glass + wgpu + Tokio).

#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

mod apl_icons;
mod i18n;
mod modals;
#[cfg(windows)]
mod setup;
mod state;
mod theme;
mod views;
mod widgets;

use std::sync::atomic::Ordering;
use std::sync::Arc;
use std::time::Instant;

use idledeck_core::adb::{AdbEvent, AdbRequest, AdbWorker};
use idledeck_core::apl_tracker::{find_item_def, spawn_apl_scanner};
use idledeck_core::client::{ConnectionPhase, ControllerAction, ControllerEvent, spawn_controller};
use idledeck_core::updater::{UpdateEvent, UpdateRequest, spawn_updater};
use idledeck_proto::PHONE_SCREEN_SLOT_ID;
use rust_glass::context::HostCommand;
use rust_glass::input::Key;
use rust_glass::prelude::*;
use rust_glass::WindowIcon;
use tokio::sync::mpsc;

use crate::state::{DeskApp, FrameSlotTexture, Tab};
use crate::theme::Palette;
use crate::views::{SIDEBAR_FULL_W, SIDEBAR_RAIL_W};

impl DeskApp {
    fn drain_events(&mut self, ctx: &mut Context) {
        let mut ctrl_events = Vec::new();
        if let Some(rx) = &mut self.ctrl_rx {
            while let Ok(ev) = rx.try_recv() {
                ctrl_events.push(ev);
            }
        }
        let mut latest_state: Option<Box<idledeck_proto::EngineState>> = None;
        for ev in ctrl_events {
            match ev {
                ControllerEvent::PhaseChanged(phase) => {
                    let was_connected = matches!(self.phase, ConnectionPhase::Connected { .. });
                    let just_connected = !was_connected && matches!(phase, ConnectionPhase::Connected { .. });
                    if matches!(phase, ConnectionPhase::Disconnected) {
                        for (_, tex) in self.textures.drain() {
                            ctx.remove_image(tex.image_id);
                        }
                        if let Ok(mut guard) = self.frame_mailbox.lock() {
                            guard.clear();
                        }
                        self.focused_slot = None;
                        self.synced_engine_once = false;
                    }
                    self.phase = phase;
                    if just_connected {
                        self.push_stream_settings();
                        self.sync_apl_webhook_to_phone();
                        let code = match self.config.language {
                            idledeck_core::config::Language::En => "en",
                            idledeck_core::config::Language::Id => "id",
                        };
                        self.send_cmd(idledeck_proto::ClientMessage::SetLanguage { lang: code.into() });
                    }
                }
                ControllerEvent::StateUpdated(state) => {
                    latest_state = Some(state);
                }
                ControllerEvent::Toast { message, is_error } => {
                    let ic = if is_error { Icon::Warning } else { Icon::Check };
                    ctx.toast(Some(ic), message);
                }
                ControllerEvent::TestResult { ok, summary, detail } => {
                    self.add_device.test_status = Some((ok, summary, detail));
                }
            }
        }

        if let Some(state) = latest_state {
            if !self.synced_engine_once {
                self.webhook_url_draft = state.webhook_url.clone();
                self.fps_input_draft = state.fps_cap.to_string();
                self.trim_input_draft = state.trim_seconds.to_string();
                self.synced_engine_once = true;
            }
            let mut store_changed = false;
            if let Some(synced) = &state.apl_tracker {
                if self.apl_store.sync_from_phone(synced) {
                    store_changed = true;
                }
                if !self.apl_phone_synced {
                    self.apl_phone_synced = true;
                    // Phone handles 24/7 APL OCR on-device; drop redundant Desktop CPU RGBA snapshots to cut RAM
                    self.latest_frames_rgba.clear();
                    self.latest_frames_rgba.shrink_to_fit();
                }
            }
            if !state.slots.is_empty() {
                let live_slots: Vec<(i32, &str)> = state
                    .slots
                    .iter()
                    .map(|s| (s.slot_id, s.display_title()))
                    .collect();
                if self.apl_store.retain_live_slots(&live_slots) {
                    store_changed = true;
                }
                if let Some(sel) = self.apl_selected_slot
                    && !state.slots.iter().any(|s| s.slot_id == sel)
                {
                    self.apl_selected_slot = None;
                }
            }
            if store_changed {
                self.save_apl_store_async();
            }
            self.engine = *state;
        }

        // Release off-screen video textures when viewing non-video tabs to keep Desktop RAM & VRAM low
        let on_video_tab =
            self.config.split_view || matches!(self.tab, Tab::LiveGrid | Tab::PhoneScreen) || self.focused_slot.is_some();
        if !on_video_tab && !self.textures.is_empty() {
            for (_, tex) in self.textures.drain() {
                ctx.remove_image(tex.image_id);
            }
            self.textures.shrink_to_fit();
        }

        // Drain coalesced latest frames (at most 1 newest frame per visible slot per UI tick)
        // Uses zero-mipmap in-place GPU texture reuse so Live Grid stays silky smooth with minimal RAM!
        self.frame_wake.store(false, Ordering::Release);
        let pending_frames = self
            .frame_mailbox
            .lock()
            .map(|mut guard| std::mem::take(&mut *guard))
            .unwrap_or_default();
        for (slot_id, frame) in pending_frames {
            let visible = if let Some(foc) = self.focused_slot {
                slot_id == foc
            } else if self.config.split_view {
                match self.config.split_left_mode {
                    idledeck_core::config::SplitPaneMode::PhoneScreen => slot_id == PHONE_SCREEN_SLOT_ID,
                    idledeck_core::config::SplitPaneMode::LiveGrid => slot_id != PHONE_SCREEN_SLOT_ID,
                }
            } else {
                match self.tab {
                    Tab::LiveGrid => slot_id != PHONE_SCREEN_SLOT_ID,
                    Tab::PhoneScreen => slot_id == PHONE_SCREEN_SLOT_ID,
                    _ => false,
                }
            };
            if !self.apl_phone_synced && slot_id != PHONE_SCREEN_SLOT_ID {
                self.latest_frames_rgba
                    .insert(slot_id, (frame.width, frame.height, frame.rgba.clone()));
            }
            if !visible {
                continue;
            }
            let reuse_id = self.textures.get(&slot_id).map(|t| t.image_id);
            let image_id = ctx.upload_stream_rgba(reuse_id, frame.width, frame.height, frame.rgba);
            self.textures.insert(
                slot_id,
                FrameSlotTexture {
                    image_id,
                    width: frame.width,
                    height: frame.height,
                },
            );
        }

        // Drain secondary live device events & video frames (when Dual-Device Split View is active)
        let mut sec_events = Vec::new();
        if let Some(rx) = &mut self.secondary.ctrl_rx {
            while let Ok(ev) = rx.try_recv() {
                sec_events.push(ev);
            }
        }
        let mut latest_sec_state: Option<Box<idledeck_proto::EngineState>> = None;
        for ev in sec_events {
            match ev {
                ControllerEvent::PhaseChanged(phase) => {
                    let was_connected = matches!(self.secondary.phase, ConnectionPhase::Connected { .. });
                    let just_connected = !was_connected && matches!(phase, ConnectionPhase::Connected { .. });
                    if matches!(phase, ConnectionPhase::Disconnected) {
                        for (_, tex) in self.secondary.textures.drain() {
                            ctx.remove_image(tex.image_id);
                        }
                        if let Ok(mut guard) = self.secondary.frame_mailbox.lock() {
                            guard.clear();
                        }
                        self.secondary.focused_slot = None;
                    }
                    self.secondary.phase = phase;
                    if just_connected {
                        self.push_secondary_stream_settings();
                        let code = match self.config.language {
                            idledeck_core::config::Language::En => "en",
                            idledeck_core::config::Language::Id => "id",
                        };
                        self.send_secondary_cmd(idledeck_proto::ClientMessage::SetLanguage { lang: code.into() });
                    }
                }
                ControllerEvent::StateUpdated(state) => {
                    latest_sec_state = Some(state);
                }
                ControllerEvent::Toast { message, is_error } => {
                    let ic = if is_error { Icon::Warning } else { Icon::Check };
                    ctx.toast(Some(ic), message);
                }
                ControllerEvent::TestResult { .. } => {}
            }
        }
        if let Some(state) = latest_sec_state {
            let mut changed = false;
            if let Some(synced) = &state.apl_tracker {
                if self.secondary.apl_store.sync_from_phone(synced) {
                    changed = true;
                }
                self.secondary.apl_phone_synced = true;
            }
            if !state.slots.is_empty() {
                let live_slots: Vec<(i32, &str)> = state
                    .slots
                    .iter()
                    .map(|s| (s.slot_id, s.display_title()))
                    .collect();
                if self.secondary.apl_store.retain_live_slots(&live_slots) {
                    changed = true;
                }
            }
            if changed {
                self.save_secondary_apl_store_async();
            }
            self.secondary.engine = *state;
        }
        if !self.config.split_view && !self.secondary.textures.is_empty() {
            for (_, tex) in self.secondary.textures.drain() {
                ctx.remove_image(tex.image_id);
            }
            self.secondary.textures.shrink_to_fit();
        }
        self.secondary.frame_wake.store(false, Ordering::Release);
        let sec_frames = self
            .secondary
            .frame_mailbox
            .lock()
            .map(|mut guard| std::mem::take(&mut *guard))
            .unwrap_or_default();
        if self.config.split_view {
            for (slot_id, frame) in sec_frames {
                let visible = if let Some(foc) = self.secondary.focused_slot {
                    slot_id == foc
                } else {
                    match self.config.split_right_mode {
                        idledeck_core::config::SplitPaneMode::PhoneScreen => slot_id == PHONE_SCREEN_SLOT_ID,
                        idledeck_core::config::SplitPaneMode::LiveGrid => slot_id != PHONE_SCREEN_SLOT_ID,
                    }
                };
                if !visible {
                    continue;
                }
                let reuse_id = self.secondary.textures.get(&slot_id).map(|t| t.image_id);
                let image_id = ctx.upload_stream_rgba(reuse_id, frame.width, frame.height, frame.rgba);
                self.secondary.textures.insert(
                    slot_id,
                    FrameSlotTexture {
                        image_id,
                        width: frame.width,
                        height: frame.height,
                    },
                );
            }
        }

        let mut adb_events = Vec::new();
        if let Some(rx) = &mut self.adb_rx {
            while let Ok(ev) = rx.try_recv() {
                adb_events.push(ev);
            }
        }
        for ev in adb_events {
            match ev {
                AdbEvent::DevicesUpdated(list) => {
                    if self.selected_adb_serial.is_none()
                        && let Some(first) = list.first()
                    {
                        self.selected_adb_serial = Some(first.serial.clone());
                    }
                    self.adb_devices = list;
                }
                AdbEvent::Line(line) => {
                    self.adb_console.push(line);
                    if self.adb_console.len() > 250 {
                        let excess = self.adb_console.len() - 250;
                        self.adb_console.drain(0..excess);
                    }
                    self.adb_console_seq = self.adb_console_seq.wrapping_add(1);
                }
                AdbEvent::ScrcpyState { running, summary, .. } => {
                    self.scrcpy_running = running;
                    self.scrcpy_summary = summary;
                }
                AdbEvent::BinariesReady { adb_path, scrcpy_path, bundled } => {
                    self.config.scrcpy.adb_path = adb_path;
                    self.config.scrcpy.scrcpy_path = scrcpy_path;
                    self.bundled_scrcpy_ready = bundled;
                    self.save_config(ctx);
                }
                AdbEvent::Toast { message, is_error } => {
                    let ic = if is_error { Icon::Warning } else { Icon::Check };
                    ctx.toast(Some(ic), message);
                }
            }
        }

        let mut apl_events = Vec::new();
        if let Some(rx) = &mut self.apl_rx {
            while let Ok(ev) = rx.try_recv() {
                apl_events.push(ev);
            }
        }
        for res in apl_events {
            let mut changed = false;
            {
                let acc = self.apl_store.ensure_account(res.slot_id, &res.account_name);
                acc.last_scan_hms = res.timestamp_hms.clone();
                acc.last_ocr_raw = res.raw_text.clone();
                if let Some(b) = res.blue_gems {
                    acc.blue_gems = Some(b);
                    if acc.session_start_blue_gems.is_none() {
                        acc.session_start_blue_gems = Some(b);
                    }
                    changed = true;
                }
            }
            for item_id in &res.detected_item_ids {
                self.apl_store
                    .record_drop(res.slot_id, &res.account_name, item_id, 1, "Auto OCR");
                if let Some(def) = find_item_def(item_id) {
                    ctx.toast(
                        Some(Icon::Check),
                        format!("{} got {} [{}]!", res.account_name, def.name, def.rarity.label()),
                    );
                }
                changed = true;
            }
            if changed {
                self.save_apl_store_async();
            }
        }

        // Background fallback OCR only if phone is older than Android v1.1.0 (which scans 24/7 natively)
        if !self.apl_phone_synced
            && self.config.auto_scan_apl
            && self.is_connected()
            && !self.latest_frames_rgba.is_empty()
        {
            let due = self
                .last_apl_autoscan
                .is_none_or(|t| t.elapsed().as_secs() >= 8);
            if due {
                self.last_apl_autoscan = Some(Instant::now());
                let _ = self.trigger_apl_scan_all();
            }
        }

        let mut wh_events = Vec::new();
        if let Some(rx) = &mut self.apl_wh_rx {
            while let Ok(ev) = rx.try_recv() {
                wh_events.push(ev);
            }
        }
        for (ok, msg) in wh_events {
            ctx.toast(Some(if ok { Icon::Check } else { Icon::Warning }), msg);
        }

        let mut upd_events = Vec::new();
        if let Some(rx) = &mut self.upd_rx {
            while let Ok(ev) = rx.try_recv() {
                upd_events.push(ev);
            }
        }
        for ev in upd_events {
            match ev {
                UpdateEvent::StatusChanged(st) => {
                    self.update_status = st;
                }
                UpdateEvent::Toast { message, is_error } => {
                    let ic = if is_error { Icon::Warning } else { Icon::Check };
                    ctx.toast(Some(ic), message);
                }
                UpdateEvent::ExitForRestart => {
                    ctx.host_commands.push(HostCommand::Close);
                }
            }
        }
    }

    fn any_modal_open(&self) -> bool {
        self.switcher_open
            || self.add_device.open
            || self.rename.open
            || self.guard_modal.open
            || self.session_modal.open
            || self.install_apk.open
    }

    fn current_view_key(&self) -> u32 {
        if self.config.split_view {
            return 900;
        }
        let tab_num = match self.tab {
            Tab::LiveGrid => 1,
            Tab::PhoneScreen => 2,
            Tab::Inventory => 3,
            Tab::Slots => 4,
            Tab::Automation => 5,
            Tab::Performance => 6,
            Tab::AdbScrcpy => 7,
            Tab::Settings => 8,
        };
        if let Some(slot_id) = self.focused_slot {
            1000 + (slot_id.unsigned_abs() & 0xFFFF)
        } else {
            tab_num
        }
    }
}

impl App for DeskApp {
    fn setup(&mut self, ctx: &mut Context) {
        // Auto quality keeps full HD rendering when GPU is fast (<14ms/frame) and prevents GPU stalls / Not Responding
        ctx.quality = Quality::Auto;
        self.last_view_key = self.current_view_key();
        self.view_anim = Spring::new(0.0);
        self.startup_anim = Spring::new(0.0);
        let waker = ctx.waker();
        let wake_fn: Arc<dyn Fn() + Send + Sync> = Arc::new(move || {
            if let Some(w) = &waker {
                w.wake();
            }
        });

        let (ctrl_ev_tx, ctrl_ev_rx) = mpsc::unbounded_channel();
        let (sec_ev_tx, sec_ev_rx) = mpsc::unbounded_channel();
        let (adb_ev_tx, adb_ev_rx) = mpsc::unbounded_channel();
        let (upd_ev_tx, upd_ev_rx) = mpsc::unbounded_channel();
        let (apl_ev_tx, apl_ev_rx) = mpsc::unbounded_channel();
        let (apl_wh_tx, apl_wh_rx) = mpsc::unbounded_channel();

        let _guard = self.runtime.enter();
        let ctrl_tx = spawn_controller(
            ctrl_ev_tx,
            Arc::clone(&self.frame_mailbox),
            Arc::clone(&self.frame_wake),
            Arc::clone(&wake_fn),
        );
        let sec_ctrl_tx = spawn_controller(
            sec_ev_tx,
            Arc::clone(&self.secondary.frame_mailbox),
            Arc::clone(&self.secondary.frame_wake),
            Arc::clone(&wake_fn),
        );
        let adb_tx = AdbWorker::spawn(
            self.config.scrcpy.adb_path.clone(),
            self.config.scrcpy.scrcpy_path.clone(),
            bundled_scrcpy_zip(),
            adb_ev_tx,
            Arc::clone(&wake_fn),
        );
        let upd_tx = spawn_updater(upd_ev_tx, Arc::clone(&wake_fn));
        let apl_tx = spawn_apl_scanner(apl_ev_tx, Arc::clone(&wake_fn));

        self.wake_fn = Some(wake_fn);
        self.ctrl_tx = Some(ctrl_tx);
        self.ctrl_rx = Some(ctrl_ev_rx);
        self.secondary.ctrl_tx = Some(sec_ctrl_tx);
        self.secondary.ctrl_rx = Some(sec_ev_rx);
        self.adb_tx = Some(adb_tx);
        self.adb_rx = Some(adb_ev_rx);
        self.upd_tx = Some(upd_tx);
        self.upd_rx = Some(upd_ev_rx);
        self.apl_tx = Some(apl_tx);
        self.apl_rx = Some(apl_ev_rx);
        self.apl_wh_tx = Some(apl_wh_tx);
        self.apl_wh_rx = Some(apl_wh_rx);

        // Auto-check GitHub Releases silently on startup
        if self.config.auto_check_updates {
            self.send_update(UpdateRequest::CheckNow {
                current_version: env!("CARGO_PKG_VERSION").into(),
                silent: true,
            });
        }

        // Auto-connect saved active phone (and secondary phone when Split View was left enabled)
        if let Some(dev) = self.config.active_device().cloned() {
            self.send_action(ControllerAction::ConnectDevice(dev));
        }
        if self.config.split_view {
            if self.config.devices.len() >= 2 {
                if let Some(sec) = self.config.secondary_device().cloned() {
                    self.secondary.device_id = Some(sec.id.clone());
                    self.send_secondary_action(ControllerAction::ConnectDevice(sec));
                }
            } else {
                self.config.split_view = false;
            }
        }
    }

    fn sleep(&mut self, _ctx: &mut Context) {
        self.brand_image = None;
        self.apl_icons.clear();
        self.textures.clear();
        self.textures.shrink_to_fit();
        self.secondary.textures.clear();
        self.secondary.textures.shrink_to_fit();
        self.latest_frames_rgba.clear();
        self.latest_frames_rgba.shrink_to_fit();
    }

    fn woken(&mut self, ctx: &mut Context) {
        ctx.request_repaint();
    }

    fn update(&mut self, ctx: &mut Context, _info: &FrameInfo) {
        self.drain_events(ctx);

        let pal = Palette::of(self.config.theme);
        pal.apply_to_context(
            self.config.theme,
            ctx,
            self.config.glass_accent,
            self.config.reduce_motion,
        );
        ctx.clear_color = pal.bg;

        let screen = ctx.screen;
        ctx.background().fill(screen, 0.0, pal.bg);

        // Global keyboard shortcuts (when no modal is blocking)
        if !self.any_modal_open() {
            if (self.focused_slot.is_some() || self.secondary.focused_slot.is_some())
                && ctx.input.take_key(Key::Escape)
            {
                self.close_full_view();
                if self.secondary.focused_slot.take().is_some() {
                    self.push_secondary_stream_settings();
                }
            }
            if ctx.input.modifiers.command {
                if ctx.input.take_key(Key::Char('b')) || ctx.input.take_key(Key::Char('B')) {
                    self.config.sidebar_hidden = !self.config.sidebar_hidden;
                    self.save_config(ctx);
                } else if ctx.input.take_key(Key::Char('d')) || ctx.input.take_key(Key::Char('D')) {
                    self.toggle_split_view(ctx);
                } else if ctx.input.take_key(Key::Tab) {
                    self.quick_switch_next(ctx);
                }
                let target_tab = if ctx.input.take_key(Key::Char('1')) {
                    Some(Tab::LiveGrid)
                } else if ctx.input.take_key(Key::Char('2')) {
                    Some(Tab::PhoneScreen)
                } else if ctx.input.take_key(Key::Char('3')) {
                    Some(Tab::Inventory)
                } else if ctx.input.take_key(Key::Char('4')) {
                    Some(Tab::Slots)
                } else if ctx.input.take_key(Key::Char('5')) {
                    Some(Tab::Automation)
                } else if ctx.input.take_key(Key::Char('6')) {
                    Some(Tab::Performance)
                } else if ctx.input.take_key(Key::Char('7')) {
                    Some(Tab::AdbScrcpy)
                } else if ctx.input.take_key(Key::Char('8')) {
                    Some(Tab::Settings)
                } else {
                    None
                };
                if let Some(t) = target_tab {
                    self.select_tab(t);
                }
            }
        }

        // Smooth spring animations for startup reveal & tab/Full-View transitions
        let view_key = self.current_view_key();
        if view_key != self.last_view_key {
            self.last_view_key = view_key;
            self.view_anim = Spring::new(0.0);
        }
        let startup_tuning = ctx.tuning(Tuning::new(0.32, 0.94));
        if self.startup_anim.step(1.0, startup_tuning, ctx.dt) {
            ctx.request_repaint();
        }
        let view_tuning = ctx.tuning(Tuning::new(0.26, 0.92));
        if self.view_anim.step(1.0, view_tuning, ctx.dt) {
            ctx.request_repaint();
        }
        let vt = (self.view_anim.value * self.startup_anim.value).clamp(0.0, 1.0);
        let slide_y = if self.config.reduce_motion { 0.0 } else { (1.0 - vt) * 10.0 };

        // Responsive Glass Sidebar / Hideable Full-Width Workspace
        let pad = if screen.width() < 860.0 { 8.0 } else { 12.0 };
        let main_rect = if self.config.sidebar_hidden {
            let top_h = 40.0;
            let top_rect = Rect::from_min_size(
                vec2(screen.min.x + pad, screen.min.y + pad),
                vec2((screen.width() - pad * 2.0).max(200.0), top_h),
            );
            views::draw_hidden_topbar(self, ctx, pal, top_rect);
            Rect {
                min: vec2(screen.min.x + pad, top_rect.max.y + 8.0 + slide_y),
                max: vec2((screen.max.x - pad).max(screen.min.x + pad + 200.0), (screen.max.y - pad).max(200.0)),
            }
        } else {
            let collapsed = screen.width() < 960.0 || self.config.split_view;
            let sb_w = if collapsed { SIDEBAR_RAIL_W } else { SIDEBAR_FULL_W };
            let sb_gap = if collapsed { 10.0 } else { 12.0 };
            let sb_rect = Rect::from_min_size(
                vec2(screen.min.x + pad, screen.min.y + pad),
                vec2(sb_w, (screen.height() - pad * 2.0).max(200.0)),
            );
            views::draw_sidebar(self, ctx, pal, sb_rect, collapsed);
            Rect {
                min: vec2(sb_rect.max.x + sb_gap, screen.min.y + pad + slide_y),
                max: vec2((screen.max.x - pad).max(sb_rect.max.x + 120.0), (screen.max.y - pad).max(200.0)),
            }
        };

        let is_split = self.config.split_view;
        let focused = self.focused_slot;
        let is_phone_screen = !is_split && focused.is_none() && self.tab == Tab::PhoneScreen;
        region(ctx, "idledeck_main", main_rect, |ui| {
            ui.opacity = if self.config.reduce_motion { 1.0 } else { vt.max(0.05) };
            if is_split {
                views::split_view::draw(self, ui, pal);
            } else if let Some(slot_id) = focused {
                views::full_view::draw(self, ui, pal, slot_id);
            } else if is_phone_screen {
                views::phone_screen::draw(self, ui, pal);
            } else {
                ScrollArea::new().id("main_content_scroll").show(ui, |ui| {
                    ui.padded(vec2(6.0, 6.0), |ui| match self.tab {
                        Tab::LiveGrid => views::live_grid::draw(self, ui, pal),
                        Tab::PhoneScreen => {}
                        Tab::Inventory => views::inventory::draw(ui, self, pal),
                        Tab::Slots => views::slots::draw(self, ui, pal),
                        Tab::Automation => views::automation::draw(ui, self, pal),
                        Tab::Performance => views::performance::draw(ui, self, pal),
                        Tab::AdbScrcpy => views::adb_scrcpy::draw(ui, self, pal),
                        Tab::Settings => views::settings::draw(ui, self, pal),
                    });
                });
            }
        });

        // Always render every modal so spring close animations finish cleanly
        modals::draw_all(self, ctx, pal);
    }

    fn closed(&mut self) {
        self.send_action(ControllerAction::Disconnect);
        self.send_secondary_action(ControllerAction::Disconnect);
        self.send_adb(AdbRequest::StopScrcpy);
    }
}

fn bundled_scrcpy_zip() -> Option<&'static [u8]> {
    #[cfg(bundled_scrcpy)]
    {
        Some(include_bytes!("../assets/scrcpy-win64.zip"))
    }
    #[cfg(not(bundled_scrcpy))]
    {
        None
    }
}

pub(crate) fn load_window_icon() -> Option<WindowIcon> {
    const ICON_PNG: &[u8] = include_bytes!("../assets/idledeck-128.png");
    let img = image::load_from_memory(ICON_PNG).ok()?.to_rgba8();
    let (width, height) = img.dimensions();
    Some(WindowIcon {
        width,
        height,
        rgba: img.into_raw(),
    })
}

fn main() -> Result<(), String> {
    #[cfg(windows)]
    if let Some(res) = setup::startup() {
        return res;
    }

    let opts = Options {
        title: "IdleDeck Desktop".into(),
        app_id: "idledeck.desktop".into(),
        size: (1280.0, 800.0),
        min_size: (640.0, 460.0),
        low_power: true,
        icon: load_window_icon(),
        title_bar_follows_theme: true,
        ..Options::default()
    };
    run(opts, DeskApp::new())
}
