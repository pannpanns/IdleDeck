//! Dual-Device Split View: side-by-side live monitoring & interactive control of two Android phones
//! simultaneously (e.g. Left = Redmi Note 8 Pro, Right = POCO X3 NFC), each with independent
//! Live Grid / Phone Screen modes, full touch/drag/scroll forwarding, and draggable split divider.

use idledeck_core::apl_tracker::format_commas;
use idledeck_core::client::{ConnectionPhase, ControllerAction};
use idledeck_core::config::{SplitPaneMode, TileSize};
use idledeck_proto::{ClientMessage, PHONE_SCREEN_SLOT_ID, SlotSnapshot, TouchAction, clamp_uv};
use rust_glass::context::Cursor;
use rust_glass::input::Key;
use rust_glass::prelude::*;

use crate::i18n::tr;
use crate::state::DeskApp;
use crate::theme::Palette;
use crate::widgets::{
    BtnVariant, deck_button, hold_stop_button, label_styled, label_wrapped, paint_dot, segmented_row, truncate_text,
};

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
enum PaneSide {
    Left,
    Right,
}

fn fit_aspect_rect(bounds: Rect, src_w: f32, src_h: f32) -> Rect {
    if src_w <= 0.0 || src_h <= 0.0 || bounds.width() <= 1.0 || bounds.height() <= 1.0 {
        return bounds;
    }
    let scale = (bounds.width() / src_w).min(bounds.height() / src_h);
    let rw = (src_w * scale).max(1.0);
    let rh = (src_h * scale).max(1.0);
    let x = bounds.min.x + (bounds.width() - rw) * 0.5;
    let y = bounds.min.y + (bounds.height() - rh) * 0.5;
    Rect::from_min_size(vec2(x, y), vec2(rw, rh))
}

fn format_compact_num(n: u64) -> String {
    if n >= 1_000_000 {
        format!("{:.2}M", n as f64 / 1_000_000.0)
    } else if n >= 10_000 {
        format!("{:.1}k", n as f64 / 1_000.0)
    } else {
        format_commas(n)
    }
}

pub fn draw(app: &mut DeskApp, ui: &mut Ui, pal: Palette) {
    crate::apl_icons::ensure_loaded(&mut app.apl_icons, ui.ctx);
    let total_w = ui.available_width().max(260.0);

    draw_split_topbar(app, ui, pal, total_w);
    ui.space(8.0);

    let avail_h = ui.available_height().max(220.0);
    let area = ui.allocate(vec2(total_w, avail_h));

    if total_w >= 700.0 {
        // Side-by-side split with draggable center divider (double-click resets 50/50)
        let div_w = 12.0;
        let ratio = app.config.split_ratio.clamp(0.28, 0.72);
        let left_w = ((total_w - div_w) * ratio).floor().max(260.0);
        let right_w = (total_w - div_w - left_w).floor().max(260.0);

        let left_rect = Rect::from_min_size(area.min, vec2(left_w, avail_h));
        let div_rect = Rect::from_min_size(vec2(left_rect.max.x, area.min.y), vec2(div_w, avail_h));
        let right_rect = Rect::from_min_size(vec2(div_rect.max.x, area.min.y), vec2(right_w, avail_h));

        // Interactive draggable divider
        let div_resp = ui.interact(Id::new("split_center_divider"), div_rect, Sense::Drag);
        if div_resp.hovered || div_resp.held {
            ui.ctx.cursor = Cursor::ResizeHorizontal;
        }
        if div_resp.double_clicked {
            app.config.split_ratio = 0.5;
            app.save_config(ui.ctx);
        } else if div_resp.held && let Some(pt) = div_resp.pointer {
            let new_ratio = ((pt.x - area.min.x) / total_w.max(1.0)).clamp(0.28, 0.72);
            if (new_ratio - app.config.split_ratio).abs() > 0.002 {
                app.config.split_ratio = new_ratio;
            }
        } else if div_resp.released {
            app.save_config(ui.ctx);
        }

        // Paint subtle divider grip
        {
            let mut p = ui.painter();
            let cx = div_rect.center().x;
            let cy = div_rect.center().y;
            let line_col = if div_resp.hovered || div_resp.held {
                pal.accent.fade(0.75)
            } else {
                pal.border
            };
            p.fill(
                Rect::from_center_size(vec2(cx, cy), vec2(2.0, (avail_h - 40.0).max(24.0))),
                Corner::Capsule,
                line_col.fade(0.45),
            );
            p.fill(
                Rect::from_center_size(vec2(cx, cy), vec2(4.0, 36.0)),
                Corner::Capsule,
                line_col,
            );
        }

        draw_pane(app, ui, pal, PaneSide::Left, left_rect);
        draw_pane(app, ui, pal, PaneSide::Right, right_rect);
    } else {
        // Automatic Top / Bottom vertical stack on very narrow windows so neither phone clips
        let gap = 8.0;
        let half_h = ((avail_h - gap) * 0.5).floor().max(180.0);
        let top_rect = Rect::from_min_size(area.min, vec2(total_w, half_h));
        let bot_rect = Rect::from_min_size(vec2(area.min.x, top_rect.max.y + gap), vec2(total_w, half_h));
        draw_pane(app, ui, pal, PaneSide::Left, top_rect);
        draw_pane(app, ui, pal, PaneSide::Right, bot_rect);
    }
}

fn draw_split_topbar(app: &mut DeskApp, ui: &mut Ui, pal: Palette, total_w: f32) {
    let lang = app.lang();
    let devices = app.config.devices.clone();
    let left_dev = app.config.active_device().cloned();
    let right_dev = app.config.secondary_device().cloned();

    let left_name = left_dev
        .as_ref()
        .map(|d| d.name.clone())
        .unwrap_or_else(|| tr(lang, "Left Phone", "HP Kiri").into());
    let right_name = right_dev
        .as_ref()
        .map(|d| d.name.clone())
        .unwrap_or_else(|| tr(lang, "Right Phone", "HP Kanan").into());

    let online_cnt = usize::from(app.is_connected()) + usize::from(app.secondary.is_connected());
    let status_badge = format!("{online_cnt}/2 {}", tr(lang, "online", "aktif"));

    let sz_idx = match app.config.tile_size {
        TileSize::Small => 0,
        TileSize::Medium => 1,
        TileSize::Large => 2,
    };
    let ctl_var = if app.config.direct_grid_control {
        BtnVariant::Success
    } else {
        BtnVariant::Secondary
    };
    let ctl_lbl = if app.config.direct_grid_control {
        tr(lang, "Control: ON", "Kontrol: ON")
    } else {
        tr(lang, "View Only", "Pantau")
    };

    let cycle_device = |app: &mut DeskApp, side: PaneSide, ctx: &mut Context| {
        if devices.len() < 2 {
            app.open_add_device_modal(None);
            return;
        }
        if devices.len() == 2 {
            app.swap_split_devices(ctx);
            return;
        }
        let other_id = match side {
            PaneSide::Left => app.config.secondary_device().map(|d| d.id.clone()),
            PaneSide::Right => app.config.active_device_id.clone(),
        };
        let cur_id = match side {
            PaneSide::Left => app.config.active_device_id.clone(),
            PaneSide::Right => app.config.secondary_device().map(|d| d.id.clone()),
        };
        let cur_idx = cur_id
            .as_deref()
            .and_then(|id| devices.iter().position(|d| d.id == id))
            .unwrap_or(0);
        for step in 1..=devices.len() {
            let cand = &devices[(cur_idx + step) % devices.len()];
            if other_id.as_deref() != Some(cand.id.as_str()) {
                match side {
                    PaneSide::Left => app.switch_device(cand.clone(), ctx),
                    PaneSide::Right => app.switch_secondary_device(cand.clone(), ctx),
                }
                break;
            }
        }
    };

    if total_w >= 980.0 {
        let bar = ui.allocate(vec2(total_w, 38.0));
        ui.in_rect(Id::new("split_topbar_wide"), bar, |ui| {
            ui.horizontal(|ui| {
                let ic_box = ui.allocate(vec2(18.0, 28.0));
                ui.painter().icon(ic_box.center(), 16.0, Icon::Devices, pal.accent);
                label_styled(ui, "Split View", 17.5, Weight::Bold, pal.text);
                ui.space(4.0);
                label_styled(
                    ui,
                    &format!("· {status_badge}"),
                    12.0,
                    Weight::Medium,
                    if online_cnt == 2 { pal.success } else { pal.muted },
                );

                let right_w = 136.0 + 34.0 + 136.0 + 88.0 + 102.0 + 86.0 + 5.0 * 8.0;
                let sp = (ui.available_width() - right_w).max(8.0);
                ui.space(sp);

                if deck_button(
                    ui,
                    pal,
                    &format!("L: {left_name}"),
                    BtnVariant::Secondary,
                    Some(136.0),
                    32.0,
                    None,
                )
                .clicked
                {
                    cycle_device(app, PaneSide::Left, ui.ctx);
                }
                let swap_r = deck_button(ui, pal, "", BtnVariant::Secondary, Some(34.0), 32.0, Some(Icon::Repeat));
                if swap_r.hovered {
                    tooltip(ui.ctx, swap_r.id, swap_r.rect, tr(lang, "Swap Left & Right", "Tukar Kiri & Kanan"));
                }
                if swap_r.clicked {
                    app.swap_split_devices(ui.ctx);
                }
                if deck_button(
                    ui,
                    pal,
                    &format!("R: {right_name}"),
                    BtnVariant::Secondary,
                    Some(136.0),
                    32.0,
                    None,
                )
                .clicked
                {
                    cycle_device(app, PaneSide::Right, ui.ctx);
                }
                if let Some(picked) = segmented_row(ui, pal, &["S", "M", "L"], sz_idx, 88.0, 32.0) {
                    app.config.tile_size = match picked {
                        0 => TileSize::Small,
                        2 => TileSize::Large,
                        _ => TileSize::Medium,
                    };
                    app.save_config(ui.ctx);
                }
                if deck_button(
                    ui,
                    pal,
                    ctl_lbl,
                    ctl_var,
                    Some(102.0),
                    32.0,
                    Some(if app.config.direct_grid_control { Icon::Check } else { Icon::Lock }),
                )
                .clicked
                {
                    app.config.direct_grid_control = !app.config.direct_grid_control;
                    app.save_config(ui.ctx);
                }
                if deck_button(
                    ui,
                    pal,
                    tr(lang, "Single", "Tunggal"),
                    BtnVariant::Ghost,
                    Some(86.0),
                    32.0,
                    Some(Icon::Close),
                )
                .clicked
                {
                    app.toggle_split_view(ui.ctx);
                }
            });
        });
    } else {
        // Compact responsive 2-row topbar for smaller resolutions
        let r1 = ui.allocate(vec2(total_w, 34.0));
        ui.in_rect(Id::new("split_topbar_r1"), r1, |ui| {
            ui.horizontal(|ui| {
                let ic_box = ui.allocate(vec2(16.0, 26.0));
                ui.painter().icon(ic_box.center(), 15.0, Icon::Devices, pal.accent);
                label_styled(ui, "Split View", 16.5, Weight::Bold, pal.text);
                ui.space(4.0);
                label_styled(
                    ui,
                    &format!("· {status_badge}"),
                    11.5,
                    Weight::Medium,
                    if online_cnt == 2 { pal.success } else { pal.muted },
                );

                let right_w = 96.0 + 78.0 + 8.0;
                let sp = (ui.available_width() - right_w).max(6.0);
                ui.space(sp);

                if deck_button(ui, pal, ctl_lbl, ctl_var, Some(96.0), 30.0, None).clicked {
                    app.config.direct_grid_control = !app.config.direct_grid_control;
                    app.save_config(ui.ctx);
                }
                if deck_button(ui, pal, tr(lang, "Single", "Tunggal"), BtnVariant::Ghost, Some(78.0), 30.0, Some(Icon::Close)).clicked {
                    app.toggle_split_view(ui.ctx);
                }
            });
        });
        ui.space(4.0);
        let r2 = ui.allocate(vec2(total_w, 32.0));
        ui.in_rect(Id::new("split_topbar_r2"), r2, |ui| {
            ui.horizontal(|ui| {
                let seg_w = 78.0;
                let swap_w = 32.0;
                let pick_w = ((total_w - seg_w - swap_w - 3.0 * 8.0) * 0.5).clamp(80.0, 170.0);
                if deck_button(ui, pal, &format!("L: {left_name}"), BtnVariant::Secondary, Some(pick_w), 30.0, None).clicked {
                    cycle_device(app, PaneSide::Left, ui.ctx);
                }
                if deck_button(ui, pal, "", BtnVariant::Secondary, Some(swap_w), 30.0, Some(Icon::Repeat)).clicked {
                    app.swap_split_devices(ui.ctx);
                }
                if deck_button(ui, pal, &format!("R: {right_name}"), BtnVariant::Secondary, Some(pick_w), 30.0, None).clicked {
                    cycle_device(app, PaneSide::Right, ui.ctx);
                }
                let sp = (ui.available_width() - seg_w).max(4.0);
                ui.space(sp);
                if let Some(picked) = segmented_row(ui, pal, &["S", "M", "L"], sz_idx, seg_w, 30.0) {
                    app.config.tile_size = match picked {
                        0 => TileSize::Small,
                        2 => TileSize::Large,
                        _ => TileSize::Medium,
                    };
                    app.save_config(ui.ctx);
                }
            });
        });
    }
}

fn draw_pane(app: &mut DeskApp, ui: &mut Ui, pal: Palette, side: PaneSide, pane_rect: Rect) {
    let lang = app.lang();
    let is_left = side == PaneSide::Left;
    let id_tag = if is_left { "split_pane_l" } else { "split_pane_r" };

    // Outer pane card
    ui.painter().fill(pane_rect, Corner::Radius(14.0), pal.card);
    ui.painter().stroke(pane_rect, Corner::Radius(14.0), 1.0, pal.border);

    let pad = 10.0;
    let inner = pane_rect.shrink(pad);

    ui.in_rect(Id::new(id_tag), inner, |ui| {
        let pw = ui.available_width().max(180.0);

        let (phase, dev_name, connected, touch_locked, batch_fitting, active_cnt, total_cnt) = if is_left {
            let dn = app
                .config
                .active_device()
                .map(|d| d.name.clone())
                .unwrap_or_else(|| tr(lang, "Left Phone", "HP Kiri").into());
            (
                app.phase.clone(),
                dn,
                app.is_connected(),
                app.engine.touch_locked,
                app.engine.batch_fitting,
                app.engine.active_count(),
                app.engine.slots.len(),
            )
        } else {
            let dn = app
                .config
                .secondary_device()
                .map(|d| d.name.clone())
                .unwrap_or_else(|| tr(lang, "Right Phone", "HP Kanan").into());
            (
                app.secondary.phase.clone(),
                dn,
                app.secondary.is_connected(),
                app.secondary.engine.touch_locked,
                app.secondary.engine.batch_fitting,
                app.secondary.engine.active_count(),
                app.secondary.engine.slots.len(),
            )
        };

        let cur_mode = if is_left {
            app.config.split_left_mode
        } else {
            app.config.split_right_mode
        };

        // 1. Pane Header Row: Status dot + Name + Latency + [Grid | Screen] mode pill
        let hdr = ui.allocate(vec2(pw, 30.0));
        let (dot_col, lat_txt) = match &phase {
            ConnectionPhase::Connected { latency_ms, .. } => {
                let l = latency_ms.map(|m| format!("{m}ms")).unwrap_or_else(|| "live".into());
                (pal.success, l)
            }
            ConnectionPhase::Connecting { attempt, .. } => (pal.muted, format!("#{attempt}...")),
            ConnectionPhase::Error { .. } => (pal.danger, tr(lang, "err", "gagal").into()),
            ConnectionPhase::Disconnected => (pal.faint, tr(lang, "off", "mati").into()),
        };

        let mode_w = 116.0_f32.min((pw * 0.36).max(86.0));
        let title_area_w = (pw - mode_w - 8.0).max(60.0);
        {
            let t_st = TextStyle::new(13.5).weight(Weight::Bold);
            let l_st = TextStyle::new(10.5).weight(Weight::Medium);
            let lat_l = ui.layout_text(&lat_txt, &l_st);
            let name_c = truncate_text(ui, &dev_name, &t_st, (title_area_w - lat_l.size.x - 24.0).max(36.0));
            let name_l = ui.layout_text(&name_c, &t_st);
            let mut p = ui.painter();
            paint_dot(&mut p, vec2(hdr.min.x + 6.0, hdr.center().y), 4.0, dot_col);
            p.text(
                vec2((hdr.min.x + 16.0).round(), (hdr.center().y - name_l.size.y * 0.5).round()),
                &name_l,
                pal.text,
            );
            p.text(
                vec2((hdr.min.x + 22.0 + name_l.size.x).round(), (hdr.center().y - lat_l.size.y * 0.5).round()),
                &lat_l,
                dot_col,
            );
        }

        let mode_rect = Rect::from_min_size(vec2(hdr.max.x - mode_w, hdr.min.y + 1.0), vec2(mode_w, 28.0));
        let mode_idx = match cur_mode {
            SplitPaneMode::LiveGrid => 0,
            SplitPaneMode::PhoneScreen => 1,
        };
        ui.in_rect(Id::new((id_tag, "mode_seg")), mode_rect, |ui| {
            if let Some(picked) = segmented_row(
                ui,
                pal,
                &["Grid", tr(lang, "Screen", "Layar")],
                mode_idx,
                mode_w,
                28.0,
            ) {
                let next = if picked == 1 {
                    SplitPaneMode::PhoneScreen
                } else {
                    SplitPaneMode::LiveGrid
                };
                if is_left {
                    app.config.split_left_mode = next;
                    app.focused_slot = None;
                    app.save_config(ui.ctx);
                    app.push_stream_settings();
                } else {
                    app.config.split_right_mode = next;
                    app.secondary.focused_slot = None;
                    app.save_config(ui.ctx);
                    app.push_secondary_stream_settings();
                }
            }
        });

        // 2. Compact Telemetry Strip (Slots · RAM · CPU · Bat · Gems)
        let tel_line = build_pane_telemetry(app, side, active_cnt, total_cnt);
        let tel_st = TextStyle::new(10.5).weight(Weight::Medium);
        let tel_c = truncate_text(ui, &tel_line, &tel_st, pw);
        label_styled(ui, &tel_c, 10.5, Weight::Medium, pal.muted);

        ui.space(4.0);

        // 3. Connection guard states
        match phase {
            ConnectionPhase::Disconnected => {
                draw_pane_status_box(
                    app,
                    ui,
                    pal,
                    side,
                    pw,
                    tr(lang, "Not Connected", "Belum Terhubung"),
                    tr(lang, "Click Connect to start streaming this phone.", "Klik Sambungkan untuk mulai memantau HP ini."),
                    false,
                );
                return;
            }
            ConnectionPhase::Connecting { target, attempt } => {
                draw_pane_status_box(
                    app,
                    ui,
                    pal,
                    side,
                    pw,
                    tr(lang, "Connecting...", "Menyambung..."),
                    &format!("{target} (#{attempt})"),
                    false,
                );
                return;
            }
            ConnectionPhase::Error { target, reason } => {
                draw_pane_status_box(
                    app,
                    ui,
                    pal,
                    side,
                    pw,
                    tr(lang, "Connection Failed", "Koneksi Gagal"),
                    &format!("{target}\n{reason}"),
                    true,
                );
                return;
            }
            ConnectionPhase::Connected { .. } => {}
        }

        // 4. Compact Pane Action Strip (wraps cleanly if pane is narrow!)
        let focused_slot = if is_left { app.focused_slot } else { app.secondary.focused_slot };
        if let Some(slot_id) = focused_slot {
            draw_pane_full_view(app, ui, pal, side, slot_id, pw);
            return;
        }

        if cur_mode == SplitPaneMode::LiveGrid {
            draw_pane_grid_actions(app, ui, pal, side, pw, connected, touch_locked, batch_fitting);
            ui.space(6.0);
            draw_pane_live_grid(app, ui, pal, side);
        } else {
            draw_pane_screen_actions(app, ui, pal, side, pw, touch_locked);
            ui.space(6.0);
            draw_pane_phone_screen(app, ui, pal, side, pw);
        }
    });
}

fn build_pane_telemetry(app: &DeskApp, side: PaneSide, active: usize, total: usize) -> String {
    let (connected, eng, store) = if side == PaneSide::Left {
        (app.is_connected(), &app.engine, &app.apl_store)
    } else {
        (app.secondary.is_connected(), &app.secondary.engine, &app.secondary.apl_store)
    };
    if !connected {
        return "—".into();
    }
    let mut parts = Vec::with_capacity(5);
    parts.push(format!("{active}/{total} slots"));
    if eng.device_ram_kib > 0 && (eng.system_ram_used_kib > 0 || eng.system_ram_avail_kib > 0) {
        parts.push(format!(
            "RAM {:.1}/{:.1}G",
            eng.system_ram_used_kib as f64 / (1024.0 * 1024.0),
            eng.device_ram_kib as f64 / (1024.0 * 1024.0),
        ));
    } else if eng.total_ram_kib > 0 {
        parts.push(format!("RAM {:.2}G", eng.total_ram_kib as f64 / (1024.0 * 1024.0)));
    }
    if let Some(t) = eng.cpu_temp_c {
        if let Some(u) = eng.cpu_usage_pct {
            parts.push(format!("{t:.0}°C {u:.0}%"));
        } else {
            parts.push(format!("{t:.0}°C"));
        }
    }
    if let Some(pct) = eng.battery_pct {
        parts.push(format!("Bat {pct}%"));
    }
    if store.accounts.values().any(|a| a.blue_gems.is_some()) {
        parts.push(format!("{} Gems", format_compact_num(store.total_blue_gems())));
    }
    parts.join(" · ")
}

fn draw_pane_status_box(
    app: &mut DeskApp,
    ui: &mut Ui,
    pal: Palette,
    side: PaneSide,
    pw: f32,
    title: &str,
    detail: &str,
    is_err: bool,
) {
    let lang = app.lang();
    let h = ui.available_height().max(120.0);
    let box_r = ui.allocate(vec2(pw, h));
    ui.painter().fill(box_r, Corner::Radius(10.0), pal.input);
    ui.painter().stroke(
        box_r,
        Corner::Radius(10.0),
        1.0,
        if is_err { pal.danger_border } else { pal.border },
    );
    let card_w = (pw - 24.0).min(340.0).max(150.0);
    let inner = Rect::from_center_size(box_r.center(), vec2(card_w, 124.0_f32.min(h - 12.0)));
    ui.in_rect(Id::new(("split_st_box", side == PaneSide::Left)), inner, |ui| {
        label_styled(ui, title, 14.0, Weight::Bold, if is_err { pal.danger } else { pal.text });
        ui.space(4.0);
        label_wrapped(ui, detail, 11.5, Weight::Regular, pal.muted);
        ui.space(10.0);
        if deck_button(
            ui,
            pal,
            tr(lang, "Reconnect", "Sambungkan"),
            BtnVariant::Primary,
            Some(126.0),
            30.0,
            Some(Icon::Refresh),
        )
        .clicked
        {
            if side == PaneSide::Left {
                if let Some(d) = app.config.active_device().cloned() {
                    app.send_action(ControllerAction::ConnectDevice(d));
                }
            } else if let Some(d) = app.config.secondary_device().cloned() {
                app.switch_secondary_device(d, ui.ctx);
            }
        }
    });
}

fn send_pane_cmd(app: &DeskApp, side: PaneSide, cmd: ClientMessage) {
    if side == PaneSide::Left {
        app.send_cmd(cmd);
    } else {
        app.send_secondary_cmd(cmd);
    }
}

fn draw_pane_grid_actions(
    app: &mut DeskApp,
    ui: &mut Ui,
    pal: Palette,
    side: PaneSide,
    pw: f32,
    connected: bool,
    touch_locked: bool,
    batch_fitting: bool,
) {
    let lang = app.lang();
    let fit_lbl = if batch_fitting { tr(lang, "Cancel", "Batal") } else { "Fit All" };
    let lock_var = if touch_locked { BtnVariant::Success } else { BtnVariant::Secondary };
    let lock_lbl = if touch_locked { tr(lang, "Locked", "Kunci ON") } else { tr(lang, "Lock", "Kunci") };

    let compact = pw < 420.0;
    let gap = 6.0;
    let cols: usize = if compact { 3 } else { 5 };
    let bw = ((pw - gap * (cols as f32 - 1.0)) / cols as f32).floor().max(58.0);

    ui.add_enabled(connected, |ui| {
        if !compact {
            ui.horizontal(|ui| {
                if deck_button(ui, pal, fit_lbl, BtnVariant::Primary, Some(bw), 28.0, None).clicked {
                    send_pane_cmd(
                        app,
                        side,
                        if batch_fitting { ClientMessage::CancelFitAll } else { ClientMessage::FitAll },
                    );
                }
                if deck_button(ui, pal, "Join All", BtnVariant::Secondary, Some(bw), 28.0, None).clicked {
                    send_pane_cmd(app, side, ClientMessage::JoinAll);
                }
                if deck_button(ui, pal, "Trim", BtnVariant::Secondary, Some(bw), 28.0, Some(Icon::Flash)).clicked {
                    send_pane_cmd(app, side, ClientMessage::TrimAll);
                    ui.ctx.toast(Some(Icon::Check), tr(lang, "RAM Trim sent", "Trim RAM dikirim"));
                }
                if deck_button(ui, pal, lock_lbl, lock_var, Some(bw), 28.0, Some(Icon::Lock)).clicked {
                    send_pane_cmd(app, side, ClientMessage::SetTouchLock { locked: !touch_locked });
                }
                let stop_fired = if side == PaneSide::Left {
                    hold_stop_button(ui, pal, lang, &mut app.hold_stop, bw, 28.0)
                } else {
                    hold_stop_button(ui, pal, lang, &mut app.secondary.hold_stop, bw, 28.0)
                };
                if stop_fired {
                    send_pane_cmd(app, side, ClientMessage::StopAll);
                }
            });
        } else {
            ui.horizontal(|ui| {
                if deck_button(ui, pal, fit_lbl, BtnVariant::Primary, Some(bw), 28.0, None).clicked {
                    send_pane_cmd(
                        app,
                        side,
                        if batch_fitting { ClientMessage::CancelFitAll } else { ClientMessage::FitAll },
                    );
                }
                if deck_button(ui, pal, "Join", BtnVariant::Secondary, Some(bw), 28.0, None).clicked {
                    send_pane_cmd(app, side, ClientMessage::JoinAll);
                }
                if deck_button(ui, pal, "Trim", BtnVariant::Secondary, Some(bw), 28.0, Some(Icon::Flash)).clicked {
                    send_pane_cmd(app, side, ClientMessage::TrimAll);
                    ui.ctx.toast(Some(Icon::Check), tr(lang, "RAM Trim sent", "Trim RAM dikirim"));
                }
            });
            ui.space(4.0);
            let bw2 = ((pw - gap) * 0.5).floor().max(70.0);
            ui.horizontal(|ui| {
                if deck_button(ui, pal, lock_lbl, lock_var, Some(bw2), 28.0, Some(Icon::Lock)).clicked {
                    send_pane_cmd(app, side, ClientMessage::SetTouchLock { locked: !touch_locked });
                }
                let stop_fired = if side == PaneSide::Left {
                    hold_stop_button(ui, pal, lang, &mut app.hold_stop, bw2, 28.0)
                } else {
                    hold_stop_button(ui, pal, lang, &mut app.secondary.hold_stop, bw2, 28.0)
                };
                if stop_fired {
                    send_pane_cmd(app, side, ClientMessage::StopAll);
                }
            });
        }
    });
}

fn draw_pane_screen_actions(
    app: &mut DeskApp,
    ui: &mut Ui,
    pal: Palette,
    side: PaneSide,
    pw: f32,
    touch_locked: bool,
) {
    let lang = app.lang();
    let lock_var = if touch_locked { BtnVariant::Success } else { BtnVariant::Secondary };
    let lock_lbl = if touch_locked { tr(lang, "Locked", "Kunci") } else { tr(lang, "Lock", "Kunci") };
    let gap = 6.0;
    let bw = ((pw - gap * 4.0) / 5.0).floor().max(48.0);

    ui.horizontal(|ui| {
        if deck_button(ui, pal, tr(lang, "Back", "Back"), BtnVariant::Secondary, Some(bw), 28.0, None).clicked {
            send_pane_cmd(app, side, ClientMessage::SendInput { slot_id: PHONE_SCREEN_SLOT_ID, command: "back".into() });
        }
        if deck_button(ui, pal, tr(lang, "Home", "Home"), BtnVariant::Secondary, Some(bw), 28.0, None).clicked {
            send_pane_cmd(app, side, ClientMessage::SendInput { slot_id: PHONE_SCREEN_SLOT_ID, command: "home".into() });
        }
        if deck_button(ui, pal, tr(lang, "Recents", "Apps"), BtnVariant::Secondary, Some(bw), 28.0, None).clicked {
            send_pane_cmd(app, side, ClientMessage::SendInput { slot_id: PHONE_SCREEN_SLOT_ID, command: "recents".into() });
        }
        if deck_button(ui, pal, tr(lang, "Wake", "Nyala"), BtnVariant::Secondary, Some(bw), 28.0, None).clicked {
            send_pane_cmd(app, side, ClientMessage::SendInput { slot_id: PHONE_SCREEN_SLOT_ID, command: "wake".into() });
        }
        if deck_button(ui, pal, lock_lbl, lock_var, Some(bw), 28.0, Some(Icon::Lock)).clicked {
            send_pane_cmd(app, side, ClientMessage::SetTouchLock { locked: !touch_locked });
        }
    });
}

fn draw_pane_live_grid(app: &mut DeskApp, ui: &mut Ui, pal: Palette, side: PaneSide) {
    let lang = app.lang();
    let is_left = side == PaneSide::Left;
    let slots = if is_left {
        app.engine.slots.clone()
    } else {
        app.secondary.engine.slots.clone()
    };

    let scroll_h = ui.available_height().max(120.0);
    let scroll_id = if is_left { "split_grid_scroll_l" } else { "split_grid_scroll_r" };

    ScrollArea::new().id(scroll_id).height(scroll_h).show(ui, |ui| {
        let iw = ui.available_width().max(160.0);
        if slots.is_empty() {
            let empty = ui.allocate(vec2(iw, 110.0));
            ui.painter().fill(empty, Corner::Radius(10.0), pal.input);
            ui.painter().stroke(empty, Corner::Radius(10.0), 1.0, pal.border);
            let msg = ui.layout_text(
                tr(lang, "Waiting for slots from phone...", "Menunggu daftar slot dari HP..."),
                &TextStyle::new(12.0),
            );
            ui.painter().text_centered(empty, &msg, pal.muted, 1.0);
            return;
        }

        let cols = match app.config.tile_size {
            TileSize::Small => {
                if iw >= 640.0 {
                    3
                } else if iw >= 340.0 {
                    2
                } else {
                    1
                }
            }
            TileSize::Medium => {
                if iw >= 430.0 { 2 } else { 1 }
            }
            TileSize::Large => {
                if iw >= 640.0 { 2 } else { 1 }
            }
        };
        let gap = 8.0;
        let tile_w = ((iw - gap * (cols as f32 - 1.0)) / cols as f32).floor().max(150.0);
        let stage_h = ((tile_w - 12.0) * 9.0 / 16.0).max(76.0);
        let tile_h = stage_h + 52.0;

        let mut i = 0usize;
        while i < slots.len() {
            let count_in_row = (slots.len() - i).min(cols);
            let row_r = ui.allocate(vec2(iw, tile_h));
            for c in 0..count_in_row {
                let slot = &slots[i + c];
                let card_r = Rect::from_min_size(
                    vec2(row_r.min.x + c as f32 * (tile_w + gap), row_r.min.y),
                    vec2(tile_w, tile_h),
                );
                draw_split_tile(app, ui, pal, side, card_r, slot);
            }
            i += count_in_row;
            if i < slots.len() {
                ui.space(gap);
            }
        }
    });
}

fn draw_split_tile(
    app: &mut DeskApp,
    ui: &mut Ui,
    pal: Palette,
    side: PaneSide,
    card_r: Rect,
    slot: &SlotSnapshot,
) {
    let lang = app.lang();
    let is_left = side == PaneSide::Left;
    let id_prefix = if is_left { "sp_l" } else { "sp_r" };

    ui.painter().fill(card_r, Corner::Radius(11.0), pal.raised.fade(0.42));
    ui.painter().stroke(card_r, Corner::Radius(11.0), 1.0, pal.border);

    let stage_r = Rect::from_min_size(
        card_r.min + vec2(6.0, 6.0),
        vec2((card_r.width() - 12.0).max(40.0), (card_r.height() - 52.0).max(40.0)),
    );

    let tex_opt = if is_left {
        app.textures.get(&slot.slot_id).map(|t| (t.image_id, t.width, t.height))
    } else {
        app.secondary.textures.get(&slot.slot_id).map(|t| (t.image_id, t.width, t.height))
    };

    let img_r = if slot.on_vd
        && let Some((_, tw, th)) = tex_opt
    {
        fit_aspect_rect(stage_r, tw as f32, th as f32)
    } else {
        stage_r
    };

    let stage_id = ui.make_id((id_prefix, "stage", slot.slot_id));
    let can_direct = app.config.direct_grid_control && slot.on_vd && !slot.container_only;
    if can_direct {
        let resp = ui.interact(stage_id, stage_r, Sense::Drag);
        if resp.held {
            ui.ctx.cursor = Cursor::Grab;
        } else if resp.hovered {
            ui.ctx.cursor = Cursor::Pointer;
        }
        if resp.double_clicked {
            open_pane_full_view(app, side, slot.slot_id);
        } else if resp.secondary_clicked {
            send_pane_cmd(app, side, ClientMessage::SendInput { slot_id: slot.slot_id, command: "key:4".into() });
        } else if let Some(pos) = resp.pointer {
            let u = (pos.x - img_r.min.x) / img_r.width().max(1.0);
            let v = (pos.y - img_r.min.y) / img_r.height().max(1.0);
            let (cu, cv) = clamp_uv(u, v);
            let act = if resp.pressed {
                Some(TouchAction::Down)
            } else if resp.released {
                Some(TouchAction::Up)
            } else if resp.held && (resp.delta.x.abs() > 0.5 || resp.delta.y.abs() > 0.5) {
                Some(TouchAction::Move)
            } else {
                None
            };
            if let Some(action) = act {
                send_pane_cmd(
                    app,
                    side,
                    ClientMessage::Touch {
                        slot_id: slot.slot_id,
                        display_id: slot.display_id,
                        action,
                        u: cu,
                        v: cv,
                    },
                );
            }
        }
        if resp.hovered && ui.ctx.input.scroll.y.abs() > 2.0 {
            let dy: f32 = if ui.ctx.input.scroll.y > 0.0 { 0.16 } else { -0.16 };
            send_pane_cmd(
                app,
                side,
                ClientMessage::Swipe {
                    slot_id: slot.slot_id,
                    display_id: slot.display_id,
                    u1: 0.5,
                    v1: 0.5,
                    u2: 0.5,
                    v2: (0.5_f32 + dy).clamp(0.1, 0.9),
                    duration_ms: 140,
                },
            );
        }
    } else if !slot.on_vd {
        let resp = ui.interact(stage_id, stage_r, Sense::Click);
        if resp.hovered {
            ui.ctx.cursor = Cursor::Pointer;
        }
        if resp.clicked {
            send_pane_cmd(app, side, ClientMessage::FitSlot { slot_id: slot.slot_id });
        }
    }

    {
        let mut p = ui.painter();
        p.fill(stage_r, Corner::Radius(8.0), pal.stage);
        if slot.on_vd
            && let Some((img_id, _, _)) = tex_opt
        {
            p.image(img_r, Corner::Radius(6.0), img_id, rect(0.0, 0.0, 1.0, 1.0), Color::WHITE);
        } else {
            let hint = if slot.fitting {
                tr(lang, "Opening...", "Membuka...")
            } else if slot.on_vd {
                tr(lang, "Streaming...", "Memuat...")
            } else {
                "+ Fit"
            };
            let hl = ui.layout_text(hint, &TextStyle::new(11.5).weight(Weight::Medium));
            ui.painter().text_centered(stage_r, &hl, pal.faint, 1.0);
        }
        ui.painter().stroke(stage_r, Corner::Radius(8.0), 1.0, pal.border);
    }

    // Compact tile footer: Title + RAM/Gems on left, Fit/Stop + Full on right
    let foot_y = stage_r.max.y + 5.0;
    let compact = card_r.width() < 230.0;
    let btns_w = if compact { 82.0 } else { 104.0 };
    let title_w = (card_r.width() - btns_w - 16.0).max(40.0);

    let gems_opt = if is_left {
        app.apl_store.accounts.get(&slot.slot_id).and_then(|a| a.blue_gems)
    } else {
        app.secondary.apl_store.accounts.get(&slot.slot_id).and_then(|a| a.blue_gems)
    };
    let status_txt = if slot.on_vd && slot.live {
        if let Some(g) = gems_opt {
            format!("{}M · {}", slot.ram_mib(), format_compact_num(g))
        } else {
            format!("{} MiB", slot.ram_mib())
        }
    } else if slot.fitting {
        tr(lang, "Opening...", "Membuka...").into()
    } else {
        tr(lang, "Stopped", "Mati").into()
    };

    {
        let n_st = TextStyle::new(11.5).weight(Weight::Bold);
        let s_st = TextStyle::new(10.0).weight(Weight::Medium);
        let tc = truncate_text(ui, slot.display_title(), &n_st, title_w);
        let sc = truncate_text(ui, &status_txt, &s_st, (title_w - 12.0).max(24.0));
        let nl = ui.layout_text(&tc, &n_st);
        let sl = ui.layout_text(&sc, &s_st);
        let mut p = ui.painter();
        p.text(vec2((card_r.min.x + 8.0).round(), (foot_y + 2.0).round()), &nl, pal.text);
        paint_dot(
            &mut p,
            vec2(card_r.min.x + 11.0, foot_y + 25.0),
            2.8,
            if slot.live { pal.success } else { pal.faint },
        );
        p.text(
            vec2((card_r.min.x + 18.0).round(), (foot_y + 19.0).round()),
            &sl,
            if slot.live { pal.muted } else { pal.faint },
        );
    }

    let btns_r = Rect::from_min_size(vec2(card_r.max.x - btns_w - 6.0, foot_y + 5.0), vec2(btns_w, 28.0));
    ui.in_rect(ui.make_id((id_prefix, "btns", slot.slot_id)), btns_r, |ui| {
        ui.horizontal(|ui| {
            let b1_w = if compact { 36.0 } else { 46.0 };
            let b2_w = if compact { 38.0 } else { 50.0 };
            if slot.on_vd {
                if deck_button(ui, pal, "Stop", BtnVariant::DangerSoft, Some(b1_w), 26.0, None).clicked {
                    send_pane_cmd(app, side, ClientMessage::StopSlot { slot_id: slot.slot_id });
                }
            } else if deck_button(ui, pal, "Fit", BtnVariant::Secondary, Some(b1_w), 26.0, None).clicked {
                send_pane_cmd(app, side, ClientMessage::FitSlot { slot_id: slot.slot_id });
            }
            ui.add_enabled(slot.on_vd, |ui| {
                let fv_var = if slot.on_vd { BtnVariant::Primary } else { BtnVariant::Ghost };
                if deck_button(ui, pal, tr(lang, "Full", "Full"), fv_var, Some(b2_w), 26.0, None).clicked {
                    open_pane_full_view(app, side, slot.slot_id);
                }
            });
        });
    });
}

fn open_pane_full_view(app: &mut DeskApp, side: PaneSide, slot_id: i32) {
    if side == PaneSide::Left {
        app.focused_slot = Some(slot_id);
        app.push_stream_settings();
    } else {
        app.secondary.focused_slot = Some(slot_id);
        app.push_secondary_stream_settings();
    }
}

fn close_pane_full_view(app: &mut DeskApp, side: PaneSide) {
    if side == PaneSide::Left {
        if app.focused_slot.take().is_some() {
            app.push_stream_settings();
        }
    } else if app.secondary.focused_slot.take().is_some() {
        app.push_secondary_stream_settings();
    }
}

fn draw_pane_full_view(app: &mut DeskApp, ui: &mut Ui, pal: Palette, side: PaneSide, slot_id: i32, pw: f32) {
    let lang = app.lang();
    let is_left = side == PaneSide::Left;
    let slot_opt = if is_left {
        app.engine.slots.iter().find(|s| s.slot_id == slot_id).cloned()
    } else {
        app.secondary.engine.slots.iter().find(|s| s.slot_id == slot_id).cloned()
    };
    let Some(slot) = slot_opt else {
        close_pane_full_view(app, side);
        return;
    };

    // In-pane Full View Header
    let hdr = ui.allocate(vec2(pw, 30.0));
    ui.in_rect(Id::new(("split_fv_hdr", is_left)), hdr, |ui| {
        ui.horizontal(|ui| {
            let btns_w = 56.0 + 66.0 + 8.0;
            let st = TextStyle::new(13.0).weight(Weight::Bold);
            let tc = truncate_text(ui, slot.display_title(), &st, (pw - btns_w - 12.0).max(40.0));
            label_styled(ui, &tc, 13.0, Weight::Bold, pal.text);
            let sp = (ui.available_width() - btns_w).max(4.0);
            ui.space(sp);
            if deck_button(ui, pal, "Back", BtnVariant::Secondary, Some(56.0), 26.0, None).clicked {
                send_pane_cmd(app, side, ClientMessage::SendInput { slot_id, command: "key:4".into() });
            }
            if deck_button(ui, pal, tr(lang, "Close", "Tutup"), BtnVariant::Primary, Some(66.0), 26.0, None).clicked {
                close_pane_full_view(app, side);
            }
        });
    });

    ui.space(6.0);
    let kb_h = 44.0;
    let avail_h = (ui.available_height() - kb_h - 8.0).max(120.0);
    let row_r = ui.allocate(vec2(pw, avail_h));
    let stage_r = fit_aspect_rect(row_r, 16.0, 9.0);

    let resp = ui.interact(Id::new(("split_fv_stage", is_left, slot_id)), stage_r, Sense::Drag);
    if resp.held {
        ui.ctx.cursor = Cursor::Grab;
    } else if resp.hovered {
        ui.ctx.cursor = Cursor::Pointer;
    }
    if resp.secondary_clicked {
        send_pane_cmd(app, side, ClientMessage::SendInput { slot_id, command: "key:4".into() });
    }
    if let Some(pos) = resp.pointer {
        let u = (pos.x - stage_r.min.x) / stage_r.width().max(1.0);
        let v = (pos.y - stage_r.min.y) / stage_r.height().max(1.0);
        let (cu, cv) = clamp_uv(u, v);
        let act = if resp.pressed {
            Some(TouchAction::Down)
        } else if resp.released {
            Some(TouchAction::Up)
        } else if resp.held && (resp.delta.x.abs() > 0.5 || resp.delta.y.abs() > 0.5) {
            Some(TouchAction::Move)
        } else {
            None
        };
        if let Some(action) = act {
            send_pane_cmd(
                app,
                side,
                ClientMessage::Touch {
                    slot_id,
                    display_id: slot.display_id,
                    action,
                    u: cu,
                    v: cv,
                },
            );
        }
    }

    let tex_id = if is_left {
        app.textures.get(&slot_id).map(|t| t.image_id)
    } else {
        app.secondary.textures.get(&slot_id).map(|t| t.image_id)
    };
    {
        let mut p = ui.painter();
        p.fill(stage_r, Corner::Radius(10.0), pal.stage);
        if let Some(img_id) = tex_id {
            p.image(stage_r, Corner::Radius(10.0), img_id, rect(0.0, 0.0, 1.0, 1.0), Color::WHITE);
        } else {
            let msg = ui.layout_text(tr(lang, "Streaming...", "Memuat stream..."), &TextStyle::new(12.0));
            ui.painter().text_centered(stage_r, &msg, pal.muted, 1.0);
        }
        ui.painter().stroke(stage_r, Corner::Radius(10.0), 1.0, pal.border_strong);
    }

    ui.space(6.0);
    draw_pane_keyboard_bar(app, ui, pal, side, slot_id, pw, kb_h);
}

fn draw_pane_phone_screen(app: &mut DeskApp, ui: &mut Ui, pal: Palette, side: PaneSide, pw: f32) {
    let lang = app.lang();
    let is_left = side == PaneSide::Left;

    let kb_h = 44.0;
    let avail_h = (ui.available_height() - kb_h - 8.0).max(120.0);
    let tex_info = if is_left {
        app.textures.get(&PHONE_SCREEN_SLOT_ID).map(|t| (t.image_id, t.width, t.height))
    } else {
        app.secondary.textures.get(&PHONE_SCREEN_SLOT_ID).map(|t| (t.image_id, t.width, t.height))
    };
    let (fw, fh) = tex_info
        .map(|(_, w, h)| (w.max(1) as f32, h.max(1) as f32))
        .unwrap_or((16.0, 9.0));

    let row_r = ui.allocate(vec2(pw, avail_h));
    let stage_r = fit_aspect_rect(row_r, fw, fh);

    let resp = ui.interact(Id::new(("split_ps_canvas", is_left)), stage_r, Sense::Drag);
    if resp.held {
        ui.ctx.cursor = Cursor::Grab;
    } else if resp.hovered {
        ui.ctx.cursor = Cursor::Pointer;
    }
    if resp.secondary_clicked {
        send_pane_cmd(app, side, ClientMessage::SendInput { slot_id: PHONE_SCREEN_SLOT_ID, command: "back".into() });
    }
    if resp.hovered && ui.ctx.input.scroll.y.abs() > 2.0 {
        let dy: f32 = if ui.ctx.input.scroll.y > 0.0 { 0.24 } else { -0.24 };
        send_pane_cmd(
            app,
            side,
            ClientMessage::Swipe {
                slot_id: PHONE_SCREEN_SLOT_ID,
                display_id: 0,
                u1: 0.5,
                v1: 0.5,
                u2: 0.5,
                v2: (0.5_f32 + dy).clamp(0.12, 0.88),
                duration_ms: 160,
            },
        );
    }
    if let Some(pos) = resp.pointer {
        let u = (pos.x - stage_r.min.x) / stage_r.width().max(1.0);
        let v = (pos.y - stage_r.min.y) / stage_r.height().max(1.0);
        let (cu, cv) = clamp_uv(u, v);
        let act = if resp.pressed {
            Some(TouchAction::Down)
        } else if resp.released {
            Some(TouchAction::Up)
        } else if resp.held && (resp.delta.x.abs() > 0.5 || resp.delta.y.abs() > 0.5) {
            Some(TouchAction::Move)
        } else {
            None
        };
        if let Some(action) = act {
            send_pane_cmd(
                app,
                side,
                ClientMessage::Touch {
                    slot_id: PHONE_SCREEN_SLOT_ID,
                    display_id: 0,
                    action,
                    u: cu,
                    v: cv,
                },
            );
        }
    }

    {
        let mut p = ui.painter();
        p.fill(stage_r, Corner::Radius(10.0), pal.stage);
        if let Some((img_id, _, _)) = tex_info {
            p.image(stage_r, Corner::Radius(10.0), img_id, rect(0.0, 0.0, 1.0, 1.0), Color::WHITE);
        } else {
            let msg = ui.layout_text(
                tr(lang, "Connecting phone display...", "Menghubungkan layar HP..."),
                &TextStyle::new(12.0),
            );
            ui.painter().text_centered(stage_r, &msg, pal.muted, 1.0);
        }
        ui.painter().stroke(stage_r, Corner::Radius(10.0), 1.0, pal.border_strong);
    }

    ui.space(6.0);
    draw_pane_keyboard_bar(app, ui, pal, side, PHONE_SCREEN_SLOT_ID, pw, kb_h);
}

fn draw_pane_keyboard_bar(
    app: &mut DeskApp,
    ui: &mut Ui,
    pal: Palette,
    side: PaneSide,
    slot_id: i32,
    pw: f32,
    kb_h: f32,
) {
    let lang = app.lang();
    let is_left = side == PaneSide::Left;
    let kb_r = ui.allocate(vec2(pw, kb_h));
    ui.painter().fill(kb_r, Corner::Radius(9.0), pal.input);
    ui.painter().stroke(kb_r, Corner::Radius(9.0), 1.0, pal.border);

    let was_focused = if is_left { app.kb_input_focused } else { app.secondary.kb_input_focused };
    let enter_hit = was_focused && ui.ctx.input.key(Key::Enter);
    let mut send_text_cmd: Option<String> = None;

    ui.in_rect(Id::new(("split_kb", is_left)), kb_r.shrink2(vec2(6.0, 6.0)), |ui| {
        ui.horizontal(|ui| {
            let compact = pw < 360.0;
            let b1 = if compact { 46.0 } else { 54.0 };
            let b2 = if compact { 54.0 } else { 66.0 };
            let b3 = if compact { 40.0 } else { 48.0 };
            let field_w = (ui.available_width() - b1 - b2 - b3 - 24.0).max(70.0);

            let (field_id, focused) = if is_left {
                let f = ui.add(
                    TextEdit::new(&mut app.keyboard_input)
                        .hint(tr(lang, "Type text...", "Ketik teks..."))
                        .width(field_w)
                        .corner(7.0),
                );
                app.kb_input_focused = f.focused;
                (f.id, f.focused)
            } else {
                let f = ui.add(
                    TextEdit::new(&mut app.secondary.keyboard_input)
                        .hint(tr(lang, "Type text...", "Ketik teks..."))
                        .width(field_w)
                        .corner(7.0),
                );
                app.secondary.kb_input_focused = f.focused;
                (f.id, f.focused)
            };
            let _ = focused;

            if deck_button(ui, pal, tr(lang, "Send", "Kirim"), BtnVariant::Secondary, Some(b1), 30.0, None).clicked {
                let buf = if is_left { &mut app.keyboard_input } else { &mut app.secondary.keyboard_input };
                if !buf.trim().is_empty() {
                    send_text_cmd = Some(format!("text:{}", std::mem::take(buf)));
                }
            }
            if deck_button(ui, pal, "Enter", BtnVariant::Primary, Some(b2), 30.0, None).clicked || enter_hit {
                let buf = if is_left { &mut app.keyboard_input } else { &mut app.secondary.keyboard_input };
                if !buf.trim().is_empty() {
                    send_text_cmd = Some(format!("typeenter:{}", std::mem::take(buf)));
                }
                if enter_hit {
                    ui.ctx.set_focus(Some(field_id));
                    if is_left {
                        app.kb_input_focused = true;
                    } else {
                        app.secondary.kb_input_focused = true;
                    }
                }
            }
            if deck_button(ui, pal, "Del", BtnVariant::Secondary, Some(b3), 30.0, None).clicked {
                send_text_cmd = Some("key:67".into());
            }
        });
    });

    if let Some(cmd) = send_text_cmd {
        send_pane_cmd(app, side, ClientMessage::SendInput { slot_id, command: cmd });
    }
}
