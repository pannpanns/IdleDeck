//! Application state, tabs, modal form drafts, and command helpers for IdleDeck Desktop.

use std::collections::HashMap;
use std::time::Instant;

use idledeck_core::adb::{AdbDevice, AdbEvent, AdbRequest, ConsoleLine};
use idledeck_core::apl_tracker::{AplInventoryStore, AplScanRequest, AplScanResult};
use idledeck_core::client::{ConnectionPhase, ControllerAction, ControllerEvent, FrameMailbox};
use idledeck_core::config::{AppConfig, ConnectionKind, DeviceProfile, Language, SplitPaneMode, ThemeId};
use idledeck_core::updater::{UpdateEvent, UpdateRequest, UpdateStatus};
use idledeck_proto::{ClientMessage, EngineState, SlotSnapshot, extract_account_input, is_prefixed_alias};
use rust_glass::prelude::*;
use tokio::sync::mpsc;

use crate::widgets::HoldState;

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Tab {
    LiveGrid,
    PhoneScreen,
    Inventory,
    Slots,
    Automation,
    Performance,
    AdbScrcpy,
    Settings,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Default)]
pub enum SettingsTab {
    #[default]
    Theme,
    Updates,
    General,
}

#[derive(Clone, Debug, Default)]
pub struct AddDeviceModalState {
    pub open: bool,
    pub editing_id: Option<String>,
    pub kind: ConnectionKind,
    pub name: String,
    pub host: String,
    pub port_text: String,
    pub pin: String,
    pub show_pin: bool,
    pub test_status: Option<(bool, String, String)>,
}

#[derive(Clone, Debug, Default)]
pub struct RenameModalState {
    pub open: bool,
    pub slot_id: i32,
    pub default_name: String,
    pub account_input: String,
    pub keep_prefix: bool,
}

#[derive(Clone, Debug, Default)]
pub struct GuardModalState {
    pub open: bool,
    pub enabled: bool,
    pub vip_link: String,
    pub usernames: String,
}

#[derive(Clone, Debug, Default)]
pub struct SessionModalState {
    pub open: bool,
    pub slot_id: i32,
    pub default_name: String,
    pub account_input: String,
    pub keep_prefix: bool,
    pub size_idx: usize,
    pub delay_idx: usize,
    pub retry_limit: u32,
    pub paused: bool,
    pub game_link: String,
    pub is_native: bool,
}

#[derive(Clone, Debug, Default)]
pub struct InstallApkModalState {
    pub open: bool,
    pub serial: String,
    pub apk_path: String,
    pub clean_install: bool,
    pub auto_shizuku: bool,
}

pub struct FrameSlotTexture {
    pub image_id: ImageId,
    pub width: u32,
    pub height: u32,
}

/// Independent live device runtime for the Right Pane in Dual-Device Split View.
pub struct SecondaryPaneState {
    pub device_id: Option<String>,
    pub phase: ConnectionPhase,
    pub engine: EngineState,
    pub textures: HashMap<i32, FrameSlotTexture>,
    pub apl_store: AplInventoryStore,
    pub apl_phone_synced: bool,
    pub focused_slot: Option<i32>,
    pub hold_stop: HoldState,
    pub keyboard_input: String,
    pub kb_input_focused: bool,
    pub last_touch_coords: Option<(i32, i32)>,
    pub ctrl_tx: Option<mpsc::UnboundedSender<ControllerAction>>,
    pub ctrl_rx: Option<mpsc::UnboundedReceiver<ControllerEvent>>,
    pub frame_mailbox: FrameMailbox,
    pub frame_wake: std::sync::Arc<std::sync::atomic::AtomicBool>,
}

impl SecondaryPaneState {
    pub fn new(device_id: Option<String>) -> Self {
        let apl_store = AplInventoryStore::load_for_device(device_id.as_deref());
        Self {
            device_id,
            phase: ConnectionPhase::Disconnected,
            engine: EngineState::default(),
            textures: HashMap::new(),
            apl_store,
            apl_phone_synced: false,
            focused_slot: None,
            hold_stop: HoldState::default(),
            keyboard_input: String::new(),
            kb_input_focused: false,
            last_touch_coords: None,
            ctrl_tx: None,
            ctrl_rx: None,
            frame_mailbox: std::sync::Arc::new(std::sync::Mutex::new(HashMap::new())),
            frame_wake: std::sync::Arc::new(std::sync::atomic::AtomicBool::new(false)),
        }
    }

    pub fn is_connected(&self) -> bool {
        matches!(self.phase, ConnectionPhase::Connected { .. })
    }
}

pub struct DeskApp {
    pub runtime: tokio::runtime::Runtime,
    pub config: AppConfig,
    pub tab: Tab,
    pub settings_tab: SettingsTab,
    pub phase: ConnectionPhase,
    pub engine: EngineState,
    pub focused_slot: Option<i32>,
    pub keyboard_input: String,
    pub hold_stop: HoldState,

    pub brand_image: Option<ImageId>,
    pub apl_icons: HashMap<&'static str, ImageId>,
    pub apl_phone_synced: bool,

    // Live GPU textures keyed by slot_id + latest CPU RGBA snapshot for OCR scanning
    pub textures: HashMap<i32, FrameSlotTexture>,
    pub latest_frames_rgba: HashMap<i32, (u32, u32, Vec<u8>)>,
    pub last_touch_coords: Option<(i32, i32)>,

    // Anime Pixel Legends Per-Account Gems & Raid Loot tracker
    pub apl_store: AplInventoryStore,
    pub apl_selected_slot: Option<i32>,
    pub apl_boss_filter: usize,
    pub apl_rarity_filter: usize,
    pub apl_loot_search: String,
    pub apl_blue_draft: String,
    pub apl_webhook_url_draft: String,
    pub last_apl_autoscan: Option<Instant>,

    // Smooth spring animation state for tab/Full-View transitions & startup reveal
    pub last_view_key: u32,
    pub view_anim: Spring,
    pub startup_anim: Spring,

    // Automation & Performance local text drafts synced from engine
    pub webhook_url_draft: String,
    pub fps_input_draft: String,
    pub trim_input_draft: String,
    pub grid_fps_draft: String,
    pub focus_fps_draft: String,
    pub synced_engine_once: bool,

    // USB & ADB / scrcpy state
    pub adb_devices: Vec<AdbDevice>,
    pub selected_adb_serial: Option<String>,
    pub adb_console: Vec<ConsoleLine>,
    pub adb_console_seq: u64,
    pub adb_console_seen_seq: u64,
    pub grid_log_seen_key: (usize, String),
    pub perf_log_seen_key: (usize, String),
    pub adb_cmd_input: String,
    pub adb_input_focused: bool,
    pub kb_input_focused: bool,
    pub bundled_scrcpy_ready: bool,
    pub show_manual_paths: bool,
    pub scrcpy_running: bool,
    pub scrcpy_summary: String,

    // Secondary live phone runtime (Right Pane when Dual-Device Split View is active)
    pub secondary: SecondaryPaneState,

    // Modals & Device Switcher
    pub switcher_open: bool,
    pub add_device: AddDeviceModalState,
    pub rename: RenameModalState,
    pub guard_modal: GuardModalState,
    pub session_modal: SessionModalState,
    pub install_apk: InstallApkModalState,

    // Auto-Updater state
    pub update_status: UpdateStatus,

    // Channels (initialized in setup once Context::waker() is available)
    pub ctrl_tx: Option<mpsc::UnboundedSender<ControllerAction>>,
    pub ctrl_rx: Option<mpsc::UnboundedReceiver<ControllerEvent>>,
    pub adb_tx: Option<mpsc::UnboundedSender<AdbRequest>>,
    pub adb_rx: Option<mpsc::UnboundedReceiver<AdbEvent>>,
    pub upd_tx: Option<mpsc::UnboundedSender<UpdateRequest>>,
    pub upd_rx: Option<mpsc::UnboundedReceiver<UpdateEvent>>,
    pub apl_tx: Option<mpsc::UnboundedSender<AplScanRequest>>,
    pub apl_rx: Option<mpsc::UnboundedReceiver<AplScanResult>>,
    pub apl_wh_tx: Option<mpsc::UnboundedSender<(bool, String)>>,
    pub apl_wh_rx: Option<mpsc::UnboundedReceiver<(bool, String)>>,
    pub frame_mailbox: FrameMailbox,
    pub frame_wake: std::sync::Arc<std::sync::atomic::AtomicBool>,
    pub wake_fn: Option<std::sync::Arc<dyn Fn() + Send + Sync>>,
}

impl DeskApp {
    pub fn new() -> Self {
        let runtime = tokio::runtime::Builder::new_multi_thread()
            .worker_threads(2)
            .enable_all()
            .build()
            .expect("Failed to initialize Tokio runtime");
        let config = AppConfig::load();
        let bundled_dir = idledeck_core::config::bundled_scrcpy_dir();
        let bundled_ready = bundled_dir.join("adb.exe").exists() && bundled_dir.join("scrcpy.exe").exists();
        let grid_fps_draft = config.live_grid_fps.clamp(1, 60).to_string();
        let focus_fps_draft = config.focus_fps.clamp(1, 60).to_string();
        let apl_webhook_url_draft = config.apl_webhook_url.clone();
        let apl_store = AplInventoryStore::load_for_device(config.active_device_id.as_deref());
        let sec_dev_id = config.secondary_device().map(|d| d.id.clone());
        let secondary = SecondaryPaneState::new(sec_dev_id);
        Self {
            runtime,
            config,
            tab: Tab::LiveGrid,
            settings_tab: SettingsTab::Theme,
            phase: ConnectionPhase::Disconnected,
            engine: EngineState::default(),
            focused_slot: None,
            keyboard_input: String::new(),
            hold_stop: HoldState::default(),
            brand_image: None,
            apl_icons: HashMap::new(),
            apl_phone_synced: false,
            textures: HashMap::new(),
            latest_frames_rgba: HashMap::new(),
            last_touch_coords: None,
            apl_store,
            apl_selected_slot: None,
            apl_boss_filter: 0,
            apl_rarity_filter: 0,
            apl_loot_search: String::new(),
            apl_blue_draft: String::new(),
            apl_webhook_url_draft,
            last_apl_autoscan: None,
            last_view_key: 0,
            view_anim: Spring::new(1.0),
            startup_anim: Spring::new(0.0),
            webhook_url_draft: String::new(),
            fps_input_draft: "10".into(),
            trim_input_draft: "10".into(),
            grid_fps_draft,
            focus_fps_draft,
            synced_engine_once: false,
            adb_devices: Vec::new(),
            selected_adb_serial: None,
            adb_console: Vec::new(),
            adb_console_seq: 0,
            adb_console_seen_seq: 0,
            grid_log_seen_key: (0, String::new()),
            perf_log_seen_key: (0, String::new()),
            adb_cmd_input: String::new(),
            adb_input_focused: false,
            kb_input_focused: false,
            bundled_scrcpy_ready: bundled_ready,
            show_manual_paths: false,
            scrcpy_running: false,
            scrcpy_summary: "Idle".into(),
            secondary,
            switcher_open: false,
            add_device: AddDeviceModalState::default(),
            rename: RenameModalState::default(),
            guard_modal: GuardModalState::default(),
            session_modal: SessionModalState::default(),
            install_apk: InstallApkModalState::default(),
            update_status: UpdateStatus::Idle,
            ctrl_tx: None,
            ctrl_rx: None,
            adb_tx: None,
            adb_rx: None,
            upd_tx: None,
            upd_rx: None,
            apl_tx: None,
            apl_rx: None,
            apl_wh_tx: None,
            apl_wh_rx: None,
            frame_mailbox: std::sync::Arc::new(std::sync::Mutex::new(HashMap::new())),
            frame_wake: std::sync::Arc::new(std::sync::atomic::AtomicBool::new(false)),
            wake_fn: None,
        }
    }

    pub fn sync_apl_webhook_to_phone(&self) {
        if !self.is_connected() {
            return;
        }
        let alert = if self.config.apl_webhook_alert_rare { 1 } else { 0 };
        let mins = self.config.apl_webhook_interval_min;
        let url = self.config.apl_webhook_url.trim();
        self.send_cmd(ClientMessage::AplAction {
            payload: format!("wh_cfg:{mins}:{alert}:{url}"),
        });
    }

    pub fn send_apl_webhook_now(&self) {
        let url = self.apl_webhook_url_draft.trim().to_string();
        let store = self.apl_store.clone();
        let Some(tx) = self.apl_wh_tx.clone() else {
            return;
        };
        let wake = self.wake_fn.clone();
        self.runtime.spawn(async move {
            let res = idledeck_core::apl_webhook::send_inventory_report(url, store).await;
            let msg = match res {
                Ok(ok) => (true, ok),
                Err(err) => (false, err),
            };
            let _ = tx.send(msg);
            if let Some(w) = wake {
                w();
            }
        });
    }

    pub fn trigger_apl_scan_slot(&self, slot_id: i32) -> bool {
        if self.is_connected() {
            self.send_cmd(ClientMessage::AplAction {
                payload: format!("scan:{slot_id}"),
            });
            return true;
        }
        let Some(tx) = &self.apl_tx else {
            return false;
        };
        let Some((w, h, rgba)) = self.latest_frames_rgba.get(&slot_id) else {
            return false;
        };
        let account_name = self
            .engine
            .slots
            .iter()
            .find(|s| s.slot_id == slot_id)
            .map(|s| s.display_title().to_string())
            .unwrap_or_else(|| format!("Slot {slot_id}"));
        let _ = tx.send(AplScanRequest {
            slot_id,
            account_name,
            width: *w,
            height: *h,
            rgba: rgba.clone(),
        });
        true
    }

    pub fn trigger_apl_scan_all(&self) -> usize {
        if self.is_connected() {
            self.send_cmd(ClientMessage::AplAction {
                payload: "scan".into(),
            });
            return self.engine.slots.iter().filter(|s| s.on_vd).count().max(1);
        }
        let mut sent = 0;
        for slot in &self.engine.slots {
            if slot.on_vd && self.trigger_apl_scan_slot(slot.slot_id) {
                sent += 1;
            }
        }
        sent
    }

    pub fn send_action(&self, action: ControllerAction) {
        if let Some(tx) = &self.ctrl_tx {
            let _ = tx.send(action);
        }
    }

    pub fn send_cmd(&self, cmd: ClientMessage) {
        self.send_action(ControllerAction::Send(cmd));
    }

    pub fn send_adb(&self, req: AdbRequest) {
        if let Some(tx) = &self.adb_tx {
            let _ = tx.send(req);
        }
    }

    pub fn send_update(&self, req: UpdateRequest) {
        if let Some(tx) = &self.upd_tx {
            let _ = tx.send(req);
        }
    }

    pub fn push_stream_settings(&self) {
        let (grid_fps, focus_fps, max_width, quality) = self.config.effective_stream_params();
        let effective_focus = if self.focused_slot.is_some() {
            self.focused_slot
        } else if self.config.split_view {
            match self.config.split_left_mode {
                SplitPaneMode::PhoneScreen => Some(idledeck_proto::PHONE_SCREEN_SLOT_ID),
                SplitPaneMode::LiveGrid => None,
            }
        } else if self.tab == Tab::PhoneScreen {
            Some(idledeck_proto::PHONE_SCREEN_SLOT_ID)
        } else {
            None
        };
        self.send_action(ControllerAction::SetStreamFocus {
            focused_slot: effective_focus,
            grid_fps,
            focus_fps,
            max_width,
            quality,
        });
        if self.config.split_view {
            self.push_secondary_stream_settings();
        }
    }

    pub fn send_secondary_action(&self, action: ControllerAction) {
        if let Some(tx) = &self.secondary.ctrl_tx {
            let _ = tx.send(action);
        }
    }

    pub fn send_secondary_cmd(&self, cmd: ClientMessage) {
        self.send_secondary_action(ControllerAction::Send(cmd));
    }

    pub fn push_secondary_stream_settings(&self) {
        if !self.config.split_view {
            return;
        }
        let (grid_fps, focus_fps, max_width, quality) = self.config.effective_stream_params();
        let effective_focus = if self.secondary.focused_slot.is_some() {
            self.secondary.focused_slot
        } else {
            match self.config.split_right_mode {
                SplitPaneMode::PhoneScreen => Some(idledeck_proto::PHONE_SCREEN_SLOT_ID),
                SplitPaneMode::LiveGrid => None,
            }
        };
        self.send_secondary_action(ControllerAction::SetStreamFocus {
            focused_slot: effective_focus,
            grid_fps,
            focus_fps,
            max_width,
            quality,
        });
    }

    pub fn save_secondary_apl_store_async(&self) {
        let snap = self.secondary.apl_store.clone();
        let dev_id = self.secondary.device_id.clone();
        self.runtime
            .spawn_blocking(move || snap.save_for_device(dev_id.as_deref()));
    }

    pub fn ensure_secondary_connected(&mut self, ctx: &mut Context) {
        let Some(dev) = self.config.secondary_device().cloned() else {
            return;
        };
        let same_connected = self.secondary.device_id.as_deref() == Some(dev.id.as_str())
            && !matches!(self.secondary.phase, ConnectionPhase::Disconnected);
        if same_connected {
            return;
        }
        self.switch_secondary_device(dev, ctx);
    }

    pub fn disconnect_secondary(&mut self, ctx: &mut Context) {
        self.save_secondary_apl_store_async();
        self.send_secondary_action(ControllerAction::Disconnect);
        for (_, tex) in self.secondary.textures.drain() {
            ctx.remove_image(tex.image_id);
        }
        if let Ok(mut guard) = self.secondary.frame_mailbox.lock() {
            guard.clear();
        }
        self.secondary.focused_slot = None;
        self.secondary.engine = EngineState::default();
        self.secondary.phase = ConnectionPhase::Disconnected;
    }

    pub fn switch_secondary_device(&mut self, dev: DeviceProfile, ctx: &mut Context) {
        self.save_secondary_apl_store_async();
        self.config.split_right_device_id = Some(dev.id.clone());
        self.save_config(ctx);

        self.secondary.device_id = Some(dev.id.clone());
        self.secondary.apl_store = AplInventoryStore::load_for_device(Some(&dev.id));
        self.secondary.apl_phone_synced = false;
        self.secondary.focused_slot = None;
        self.secondary.last_touch_coords = None;
        self.secondary.engine = EngineState::default();
        for (_, tex) in self.secondary.textures.drain() {
            ctx.remove_image(tex.image_id);
        }
        if let Ok(mut guard) = self.secondary.frame_mailbox.lock() {
            guard.clear();
        }
        self.send_secondary_action(ControllerAction::ConnectDevice(dev));
    }

    pub fn toggle_split_view(&mut self, ctx: &mut Context) {
        if self.config.split_view {
            self.config.split_view = false;
            self.disconnect_secondary(ctx);
            self.save_config(ctx);
            self.push_stream_settings();
            return;
        }
        if self.config.devices.len() < 2 {
            ctx.toast(
                Some(Icon::Info),
                self.tr(
                    "Add at least 2 phones to use Dual-Device Split View",
                    "Tambahkan minimal 2 HP untuk memakai Split View 2 Perangkat",
                ),
            );
            self.open_add_device_modal(None);
            return;
        }
        self.config.split_view = true;
        self.focused_slot = None;
        self.secondary.focused_slot = None;
        if let Some(sec) = self.config.secondary_device().cloned() {
            self.config.split_right_device_id = Some(sec.id.clone());
        }
        self.save_config(ctx);
        self.ensure_secondary_connected(ctx);
        self.push_stream_settings();
        self.push_secondary_stream_settings();
    }

    pub fn swap_split_devices(&mut self, ctx: &mut Context) {
        let Some(left_dev) = self.config.active_device().cloned() else {
            return;
        };
        let Some(right_dev) = self.config.secondary_device().cloned() else {
            return;
        };
        // Swap left <-> right cleanly
        self.config.split_right_device_id = Some(left_dev.id.clone());
        self.switch_device(right_dev, ctx);
        self.switch_secondary_device(left_dev, ctx);
        ctx.toast(
            Some(Icon::Repeat),
            self.tr("Swapped Left & Right devices", "Posisi perangkat Kiri & Kanan ditukar"),
        );
    }

    pub fn select_tab(&mut self, tab: Tab) {
        let was_split = self.config.split_view;
        let changed = self.tab != tab || self.focused_slot.is_some() || was_split;
        self.tab = tab;
        self.focused_slot = None;
        self.last_touch_coords = None;
        if was_split {
            self.config.split_view = false;
            self.send_secondary_action(ControllerAction::Disconnect);
            self.secondary.focused_slot = None;
            let _ = self.config.save();
        }
        if changed {
            self.push_stream_settings();
        }
    }

    pub fn save_config(&self, ctx: &mut Context) {
        if let Err(e) = self.config.save() {
            ctx.toast(Some(Icon::Warning), e);
        }
    }

    pub fn save_apl_store_async(&self) {
        let snap = self.apl_store.clone();
        let dev_id = self.config.active_device_id.clone();
        self.runtime
            .spawn_blocking(move || snap.save_for_device(dev_id.as_deref()));
    }

    pub fn switch_device(&mut self, dev: DeviceProfile, ctx: &mut Context) {
        let prev_active = self.config.active_device().cloned();
        // Persist current device's inventory before swapping to the target device's isolated store
        self.save_apl_store_async();
        self.config.active_device_id = Some(dev.id.clone());
        let need_swap_right = self.config.split_view
            && self.config.split_right_device_id.as_deref() == Some(dev.id.as_str());
        self.save_config(ctx);

        self.apl_store = AplInventoryStore::load_for_device(Some(&dev.id));
        self.apl_phone_synced = false;
        self.apl_selected_slot = None;
        self.synced_engine_once = false;
        self.focused_slot = None;
        self.last_touch_coords = None;
        self.engine = EngineState::default();
        for (_, tex) in self.textures.drain() {
            ctx.remove_image(tex.image_id);
        }
        self.latest_frames_rgba.clear();
        if let Ok(mut guard) = self.frame_mailbox.lock() {
            guard.clear();
        }
        self.send_action(ControllerAction::ConnectDevice(dev));
        if need_swap_right && let Some(prev) = prev_active {
            self.switch_secondary_device(prev, ctx);
        }
    }

    pub fn quick_switch_next(&mut self, ctx: &mut Context) {
        if self.config.devices.len() < 2 {
            return;
        }
        let cur_idx = self
            .config
            .active_device_id
            .as_deref()
            .and_then(|id| self.config.devices.iter().position(|d| d.id == id))
            .unwrap_or(0);
        let next = self.config.devices[(cur_idx + 1) % self.config.devices.len()].clone();
        let name = next.name.clone();
        self.switch_device(next, ctx);
        ctx.toast(
            Some(Icon::Smartphone),
            format!("{}: {name}", self.tr("Switched device", "Pindah perangkat")),
        );
    }

    pub fn lang(&self) -> Language {
        self.config.language
    }

    pub fn tr(&self, en: &'static str, id: &'static str) -> &'static str {
        crate::i18n::tr(self.config.language, en, id)
    }

    pub fn set_theme(&mut self, theme: ThemeId, ctx: &mut Context) {
        self.config.theme = theme;
        self.save_config(ctx);
        let prefix = self.tr("Theme", "Tema");
        ctx.toast(Some(Icon::Check), format!("{prefix}: {}", theme.label()));
    }

    pub fn open_full_view(&mut self, slot_id: i32) {
        self.focused_slot = Some(slot_id);
        self.last_touch_coords = None;
        self.push_stream_settings();
    }

    pub fn close_full_view(&mut self) {
        if self.focused_slot.take().is_some() {
            self.push_stream_settings();
        }
    }

    pub fn open_add_device_modal(&mut self, existing: Option<&DeviceProfile>) {
        self.switcher_open = false;
        if let Some(dev) = existing {
            self.add_device = AddDeviceModalState {
                open: true,
                editing_id: Some(dev.id.clone()),
                kind: dev.kind,
                name: dev.name.clone(),
                host: dev.host.clone(),
                port_text: dev.port.to_string(),
                pin: dev.pin.clone(),
                show_pin: false,
                test_status: None,
            };
        } else {
            self.add_device = AddDeviceModalState {
                open: true,
                editing_id: None,
                kind: ConnectionKind::Tailscale,
                name: String::new(),
                host: String::new(),
                port_text: "8765".into(),
                pin: String::new(),
                show_pin: false,
                test_status: None,
            };
        }
    }

    pub fn open_rename_modal(&mut self, slot: &SlotSnapshot) {
        self.rename = RenameModalState {
            open: true,
            slot_id: slot.slot_id,
            default_name: slot.default_name.clone(),
            account_input: extract_account_input(&slot.default_name, &slot.alias),
            keep_prefix: is_prefixed_alias(&slot.default_name, &slot.alias),
        };
    }

    pub fn open_guard_modal(&mut self) {
        self.guard_modal = GuardModalState {
            open: true,
            enabled: self.engine.guard_active,
            vip_link: self.engine.guard_vip_link.clone(),
            usernames: self.engine.guard_usernames.clone(),
        };
    }

    pub fn open_session_modal(&mut self, slot: &SlotSnapshot) {
        let waits = [30u32, 45, 60, 120, 300];
        let delay_idx = waits.iter().position(|&w| w == slot.reconnect_delay_sec).unwrap_or(1);
        self.session_modal = SessionModalState {
            open: true,
            slot_id: slot.slot_id,
            default_name: slot.default_name.clone(),
            account_input: extract_account_input(&slot.default_name, &slot.alias),
            keep_prefix: is_prefixed_alias(&slot.default_name, &slot.alias),
            size_idx: slot.session_size_idx.min(2),
            delay_idx,
            retry_limit: slot.reconnect_limit.clamp(1, 5),
            paused: slot.paused,
            game_link: slot.game_link.clone(),
            is_native: slot.pkg == "com.roblox.client",
        };
    }

    pub fn open_install_apk_modal(&mut self, serial: String) {
        self.install_apk = InstallApkModalState {
            open: true,
            serial,
            apk_path: self.config.scrcpy.last_apk_path.clone(),
            clean_install: self.config.scrcpy.clean_install,
            auto_shizuku: self.config.scrcpy.auto_start_shizuku,
        };
    }

    pub fn is_connected(&self) -> bool {
        matches!(self.phase, ConnectionPhase::Connected { .. })
    }

    pub fn selected_adb(&self) -> Option<String> {
        if let Some(s) = &self.selected_adb_serial
            && self.adb_devices.iter().any(|d| &d.serial == s)
        {
            return Some(s.clone());
        }
        self.adb_devices.first().map(|d| d.serial.clone())
    }
}
