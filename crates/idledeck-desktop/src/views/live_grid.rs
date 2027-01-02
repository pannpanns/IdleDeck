//! Live Grid primary cockpit (Slots left + Live Activity Log right) + Onboarding, Connecting, and Error states.

use idledeck_core::apl_tracker::{ItemRarity, find_item_def, format_commas};
use idledeck_core::client::{ConnectionPhase, ControllerAction};
use idledeck_core::config::TileSize;
use idledeck_proto::{ClientMessage, SlotSnapshot, TouchAction, clamp_uv};
use rust_glass::context::Cursor;
use rust_glass::prelude::*;

use crate::i18n::tr;
use crate::state::{DeskApp, Tab};
use crate::theme::Palette;
use crate::widgets::{
    BtnVariant, deck_button, grid_columns, hold_stop_button, label_styled, label_wrapped, matte_card, paint_dot,
    segmented_row, truncate_text, two_columns_top,
};

/// Computes the largest centered rectangle inside `bounds` preserving `src_w : src_h` aspect ratio.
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

pub fn draw(app: &mut DeskApp, ui: &mut Ui, pal: Palette) {
    crate::apl_icons::ensure_loaded(&mut app.apl_icons, ui.ctx);
    match app.phase.clone() {
        ConnectionPhase::Disconnected => {
            draw_onboarding(app, ui, pal);
            return;
        }
        ConnectionPhase::Connecting { target, attempt } => {
            draw_connecting(app, ui, pal, &target, attempt);
            return;
        }
        ConnectionPhase::Error { target, reason } => {
            draw_error(app, ui, pal, &target, &reason);
            return;
        }
        ConnectionPhase::Connected { .. } => {}
    }

    draw_toolbar(app, ui, pal);
    ui.space(12.0);

    let total_w = ui.available_width().max(260.0);
    if total_w >= 920.0 {
        let log_w = (total_w * 0.29).clamp(290.0, 396.0);
        let left_ratio = ((total_w - log_w - 14.0) / total_w).clamp(0.56, 0.74);
        let log_h = (ui.ctx.screen.height() - 410.0).clamp(200.0, 520.0);
        two_columns_top(
            ui,
            app,
            total_w,
            left_ratio,
            14.0,
            |ui, app, lw| draw_tiles(app, ui, pal, lw),
            |ui, app, rw| {
                draw_compact_gems_loot_card(app, ui, pal, rw);
                ui.space(12.0);
                draw_right_log_panel(app, ui, pal, rw, log_h);
            },
        );
    } else {
        draw_tiles(app, ui, pal, total_w);
        ui.space(12.0);
        draw_compact_gems_loot_card(app, ui, pal, total_w);
        ui.space(12.0);
        draw_right_log_panel(app, ui, pal, total_w, 240.0);
    }
}

fn draw_onboarding(app: &mut DeskApp, ui: &mut Ui, pal: Palette) {
    let lang = app.lang();
    let w = ui.available_width();
    let card_w = w.min(680.0);
    let pad_x = ((w - card_w) * 0.5).max(0.0);
    ui.space(36.0);
    let area = ui.allocate(vec2(w, 460.0));
    let card = Rect::from_min_size(vec2(area.min.x + pad_x, area.min.y), vec2(card_w, 452.0));
    ui.painter().fill(card, Corner::Radius(16.0), pal.card);
    ui.painter().stroke(card, Corner::Radius(16.0), 1.0, pal.border);

    let id = ui.make_id("onboarding_card");
    ui.in_rect(id, card.shrink(28.0), |ui| {
        label_styled(
            ui,
            tr(lang, "Connect Your Android Device", "Hubungkan Perangkat Android Anda"),
            20.0,
            Weight::Bold,
            pal.text,
        );
        ui.space(6.0);
        label_wrapped(
            ui,
            tr(
                lang,
                "No saved devices yet. Follow the 3 steps below to monitor and control all slots directly from your desktop.",
                "Belum ada perangkat tersimpan. Ikuti 3 langkah di bawah untuk memantau dan mengontrol seluruh slot langsung dari laptop.",
            ),
            12.5,
            Weight::Regular,
            pal.muted,
        );
        ui.space(16.0);

        let steps = [
            (
                "1",
                tr(lang, "Enable Remote Server on IdleDeck Android", "Aktifkan Remote Server di IdleDeck Android"),
                tr(
                    lang,
                    "Open IdleDeck on your phone, turn on Remote Server, and note the IP address & 6-digit PIN.",
                    "Buka IdleDeck di HP Anda, aktifkan Remote Server, lalu catat alamat IP & PIN 6 digit.",
                ),
            ),
            (
                "2",
                tr(lang, "Use Same Wi-Fi or Tailscale", "Gunakan Satu Wi-Fi atau Tailscale"),
                tr(
                    lang,
                    "For remote access outside your local network, connect both your phone and laptop to Tailscale.",
                    "Untuk kontrol jarak jauh lintas jaringan, nyalakan Tailscale di HP dan laptop ini.",
                ),
            ),
            (
                "3",
                tr(lang, "Add Your Phone to IdleDeck Desktop", "Tambahkan Perangkat di IdleDeck Desktop"),
                tr(
                    lang,
                    "Enter the IP address (e.g. 100.64.0.10), port 8765, and PIN to open the Live Grid.",
                    "Masukkan alamat IP (mis. 100.64.0.10), port 8765, dan PIN untuk membuka Live Grid.",
                ),
            ),
        ];
        let rw = ui.available_width();
        for (num, title, desc) in steps {
            let row_r = ui.allocate(vec2(rw, 72.0));
            ui.painter().fill(row_r, Corner::Radius(12.0), pal.raised);
            ui.painter().stroke(row_r, Corner::Radius(12.0), 1.0, pal.border);
            let badge = Rect::from_min_size(row_r.min + vec2(14.0, 18.0), vec2(32.0, 32.0));
            ui.painter().fill(badge, Corner::Radius(8.0), pal.card);
            ui.painter().stroke(badge, Corner::Radius(8.0), 1.0, pal.border_strong);
            let nl = ui.layout_text(num, &TextStyle::new(13.0).weight(Weight::Bold));
            let tl = ui.layout_text(title, &TextStyle::new(13.5).weight(Weight::Bold));
            let dl = ui.layout_text(desc, &TextStyle::new(11.5).wrap((rw - 72.0).max(80.0)));
            let mut p = ui.painter();
            p.text_centered(badge, &nl, pal.text, 1.0);
            p.text(row_r.min + vec2(58.0, 12.0), &tl, pal.text);
            p.text(row_r.min + vec2(58.0, 34.0), &dl, pal.muted);
            ui.space(8.0);
        }

        ui.space(12.0);
        if deck_button(
            ui,
            pal,
            tr(lang, "Add Phone Device", "Tambah Perangkat HP"),
            BtnVariant::Primary,
            Some(220.0),
            42.0,
            Some(Icon::Plus),
        )
        .clicked
        {
            app.open_add_device_modal(None);
        }
    });
}

fn draw_connecting(app: &mut DeskApp, ui: &mut Ui, pal: Palette, target: &str, attempt: u32) {
    let lang = app.lang();
    let w = ui.available_width();
    let card_w = w.min(540.0);
    let pad_x = ((w - card_w) * 0.5).max(0.0);
    ui.space(64.0);
    let area = ui.allocate(vec2(w, 240.0));
    let card = Rect::from_min_size(vec2(area.min.x + pad_x, area.min.y), vec2(card_w, 224.0));
    ui.painter().fill(card, Corner::Radius(16.0), pal.card);
    ui.painter().stroke(card, Corner::Radius(16.0), 1.0, pal.border);

    let id = ui.make_id("connecting_card");
    ui.in_rect(id, card.shrink(24.0), |ui| {
        label_styled(ui, tr(lang, "CONNECTING", "MENYAMBUNG"), 10.0, Weight::Bold, pal.muted);
        ui.space(6.0);
        label_styled(
            ui,
            tr(lang, "Connecting to IdleDeck Android", "Menyambung ke IdleDeck Android"),
            18.0,
            Weight::Bold,
            pal.text,
        );
        ui.space(6.0);
        let detail = format!(
            "Target: {target}\n{} #{attempt} · {}",
            tr(lang, "Attempt", "Percobaan"),
            tr(lang, "verifying WebSocket & PIN handshake...", "memverifikasi koneksi WebSocket & PIN...")
        );
        label_wrapped(ui, &detail, 12.5, Weight::Regular, pal.muted);
        ui.space(18.0);
        if deck_button(ui, pal, tr(lang, "Cancel", "Batalkan"), BtnVariant::Secondary, Some(120.0), 38.0, None).clicked
        {
            app.send_action(ControllerAction::Disconnect);
        }
    });
}

fn draw_error(app: &mut DeskApp, ui: &mut Ui, pal: Palette, target: &str, reason: &str) {
    let lang = app.lang();
    let w = ui.available_width();
    let card_w = w.min(580.0);
    let pad_x = ((w - card_w) * 0.5).max(0.0);
    ui.space(56.0);
    let area = ui.allocate(vec2(w, 290.0));
    let card = Rect::from_min_size(vec2(area.min.x + pad_x, area.min.y), vec2(card_w, 276.0));
    ui.painter().fill(card, Corner::Radius(16.0), pal.card);
    ui.painter().stroke(card, Corner::Radius(16.0), 1.0, pal.danger_border);

    let id = ui.make_id("error_card");
    ui.in_rect(id, card.shrink(24.0), |ui| {
        label_styled(ui, tr(lang, "CONNECTION FAILED", "KONEKSI GAGAL"), 10.0, Weight::Bold, pal.danger);
        ui.space(6.0);
        label_styled(
            ui,
            tr(lang, "Could Not Connect to Phone", "Gagal Terhubung ke HP"),
            18.0,
            Weight::Bold,
            pal.text,
        );
        ui.space(6.0);
        label_wrapped(
            ui,
            &format!(
                "{}: {target}\n{}: {reason}",
                tr(lang, "Address", "Alamat"),
                tr(lang, "Reason", "Penyebab")
            ),
            12.5,
            Weight::Regular,
            pal.muted,
        );
        ui.space(12.0);
        label_wrapped(
            ui,
            tr(
                lang,
                "• Make sure Tailscale is active on both devices (or on the same Wi-Fi)\n• Verify Remote Server is enabled on IdleDeck Android\n• Confirm your 6-digit PIN matches",
                "• Pastikan Tailscale aktif di HP & laptop (atau di Wi-Fi lokal yang sama)\n• Pastikan Remote Server menyala di IdleDeck Android\n• Periksa PIN 6 digit sudah cocok",
            ),
            11.5,
            Weight::Regular,
            pal.secondary,
        );
        ui.space(16.0);
        ui.horizontal(|ui| {
            if deck_button(
                ui,
                pal,
                tr(lang, "Retry Connection", "Coba Sambung Ulang"),
                BtnVariant::Primary,
                Some(166.0),
                38.0,
                None,
            )
            .clicked
                && let Some(dev) = app.config.active_device().cloned()
            {
                app.send_action(ControllerAction::ConnectDevice(dev));
            }
            if deck_button(
                ui,
                pal,
                tr(lang, "Edit IP / PIN", "Edit IP / PIN"),
                BtnVariant::Secondary,
                Some(124.0),
                38.0,
                None,
            )
            .clicked
            {
                let existing = app.config.active_device().cloned();
                app.open_add_device_modal(existing.as_ref());
            }
        });
    });
}

fn draw_toolbar(app: &mut DeskApp, ui: &mut Ui, pal: Palette) {
    let lang = app.lang();
    let total = app.engine.slots.len();
    let active = app.engine.active_count();
    let avail_w = ui.available_width();

    let sz_idx = match app.config.tile_size {
        TileSize::Small => 0,
        TileSize::Medium => 1,
        TileSize::Large => 2,
    };
    let pulih_var = if app.engine.guard_active { BtnVariant::Success } else { BtnVariant::Secondary };
    let pulih_ic = if app.engine.guard_active { Some(Icon::Check) } else { None };
    let rec_var = if app.engine.auto_reconnect { BtnVariant::Success } else { BtnVariant::Secondary };
    let rec_ic = if app.engine.auto_reconnect { Some(Icon::Check) } else { None };
    let ctl_var = if app.config.direct_grid_control { BtnVariant::Success } else { BtnVariant::Secondary };
    let ctl_ic = if app.config.direct_grid_control { Some(Icon::Check) } else { Some(Icon::Lock) };
    let ctl_lbl = if app.config.direct_grid_control {
        tr(lang, "Control: ON", "Kontrol: ON")
    } else {
        tr(lang, "View Only", "Pantau Saja")
    };
    let touch_locked = app.engine.touch_locked;
    let lock_var = if touch_locked { BtnVariant::Success } else { BtnVariant::Secondary };
    let lock_lbl = if touch_locked {
        tr(lang, "Touch Locked", "Terkunci")
    } else {
        tr(lang, "Lock Touch", "Kunci HP")
    };
    let fit_lbl = if app.engine.batch_fitting {
        tr(lang, "Cancel", "Batal")
    } else {
        "Fit All"
    };

    let has_multi_dev = app.config.devices.len() >= 2;
    let split_btn_w = if has_multi_dev { 76.0 } else { 0.0 };

    if avail_w >= 1160.0 + split_btn_w {
        let bar = ui.allocate(vec2(avail_w, 40.0));
        let id = ui.make_id("grid_toolbar");
        ui.in_rect(id, bar, |ui| {
            ui.horizontal(|ui| {
                label_styled(ui, "Live Grid", 20.0, Weight::Bold, pal.text);
                ui.space(4.0);
                let summary = format!("·  {active} / {total} {}", tr(lang, "active", "aktif"));
                label_styled(ui, &summary, 13.0, Weight::Medium, pal.muted);

                let extra_split = if has_multi_dev { split_btn_w + 8.0 } else { 0.0 };
                let right_w = 100.0 + 82.0 + 104.0 + 114.0 + 112.0 + 104.0 + 78.0 + 78.0 + 7.0 * 8.0 + extra_split;
                let spacer = (ui.available_width() - right_w).max(10.0);
                ui.space(spacer);

                if has_multi_dev
                    && deck_button(ui, pal, "Split", BtnVariant::Secondary, Some(split_btn_w), 34.0, Some(Icon::Devices))
                        .clicked
                {
                    app.toggle_split_view(ui.ctx);
                }
                if hold_stop_button(ui, pal, lang, &mut app.hold_stop, 100.0, 34.0) {
                    app.send_cmd(ClientMessage::StopAll);
                }
                if deck_button(ui, pal, tr(lang, "Recover", "Pulih"), pulih_var, Some(82.0), 34.0, pulih_ic).clicked {
                    app.open_guard_modal();
                }
                if deck_button(ui, pal, "Reconnect", rec_var, Some(104.0), 34.0, rec_ic).clicked {
                    let next = !app.engine.auto_reconnect;
                    app.send_cmd(ClientMessage::SetAutoReconnect { enabled: next });
                }
                if deck_button(ui, pal, ctl_lbl, ctl_var, Some(114.0), 34.0, ctl_ic).clicked {
                    app.config.direct_grid_control = !app.config.direct_grid_control;
                    app.save_config(ui.ctx);
                }
                if deck_button(ui, pal, lock_lbl, lock_var, Some(112.0), 34.0, Some(Icon::Lock)).clicked {
                    app.send_cmd(ClientMessage::SetTouchLock { locked: !touch_locked });
                }
                if let Some(picked) = segmented_row(ui, pal, &["S", "M", "L"], sz_idx, 104.0, 34.0) {
                    app.config.tile_size = match picked {
                        0 => TileSize::Small,
                        2 => TileSize::Large,
                        _ => TileSize::Medium,
                    };
                    app.config.large_tiles = app.config.tile_size == TileSize::Large;
                    app.save_config(ui.ctx);
                }
                if deck_button(ui, pal, "Join All", BtnVariant::Secondary, Some(78.0), 34.0, None).clicked {
                    app.send_cmd(ClientMessage::JoinAll);
                }
                if deck_button(ui, pal, fit_lbl, BtnVariant::Primary, Some(78.0), 34.0, None).clicked {
                    if app.engine.batch_fitting {
                        app.send_cmd(ClientMessage::CancelFitAll);
                    } else {
                        app.send_cmd(ClientMessage::FitAll);
                    }
                }
            });
        });
    } else if avail_w >= 580.0 {
        // Clean 2-row responsive toolbar on medium / laptop screens
        let row1 = ui.allocate(vec2(avail_w, 36.0));
        let id1 = ui.make_id("grid_toolbar_r1");
        ui.in_rect(id1, row1, |ui| {
            ui.horizontal(|ui| {
                label_styled(ui, "Live Grid", 18.5, Weight::Bold, pal.text);
                ui.space(4.0);
                let summary = format!("· {active}/{total}");
                label_styled(ui, &summary, 12.5, Weight::Medium, pal.muted);

                let extra_split = if has_multi_dev { 74.0 + 8.0 } else { 0.0 };
                let r1_btns = 90.0 + 72.0 + 72.0 + 2.0 * 8.0 + extra_split;
                let spacer = (ui.available_width() - r1_btns).max(6.0);
                ui.space(spacer);

                if has_multi_dev
                    && deck_button(ui, pal, "Split", BtnVariant::Secondary, Some(74.0), 32.0, Some(Icon::Devices))
                        .clicked
                {
                    app.toggle_split_view(ui.ctx);
                }
                if hold_stop_button(ui, pal, lang, &mut app.hold_stop, 90.0, 32.0) {
                    app.send_cmd(ClientMessage::StopAll);
                }
                if deck_button(ui, pal, "Join All", BtnVariant::Secondary, Some(72.0), 32.0, None).clicked {
                    app.send_cmd(ClientMessage::JoinAll);
                }
                if deck_button(ui, pal, fit_lbl, BtnVariant::Primary, Some(72.0), 32.0, None).clicked {
                    if app.engine.batch_fitting {
                        app.send_cmd(ClientMessage::CancelFitAll);
                    } else {
                        app.send_cmd(ClientMessage::FitAll);
                    }
                }
            });
        });
        ui.space(6.0);
        let row2 = ui.allocate(vec2(avail_w, 34.0));
        let id2 = ui.make_id("grid_toolbar_r2");
        ui.in_rect(id2, row2, |ui| {
            ui.horizontal(|ui| {
                let seg_w = 88.0;
                let bw = ((avail_w - seg_w - 4.0 * 8.0) / 4.0).floor().clamp(72.0, 108.0);
                if deck_button(ui, pal, tr(lang, "Recover", "Pulih"), pulih_var, Some(bw), 32.0, pulih_ic).clicked {
                    app.open_guard_modal();
                }
                if deck_button(ui, pal, "Reconnect", rec_var, Some(bw), 32.0, rec_ic).clicked {
                    let next = !app.engine.auto_reconnect;
                    app.send_cmd(ClientMessage::SetAutoReconnect { enabled: next });
                }
                if deck_button(ui, pal, ctl_lbl, ctl_var, Some(bw), 32.0, ctl_ic).clicked {
                    app.config.direct_grid_control = !app.config.direct_grid_control;
                    app.save_config(ui.ctx);
                }
                if deck_button(ui, pal, lock_lbl, lock_var, Some(bw), 32.0, Some(Icon::Lock)).clicked {
                    app.send_cmd(ClientMessage::SetTouchLock { locked: !touch_locked });
                }
                let spacer = (ui.available_width() - seg_w).max(4.0);
                ui.space(spacer);
                if let Some(picked) = segmented_row(ui, pal, &["S", "M", "L"], sz_idx, seg_w, 32.0) {
                    app.config.tile_size = match picked {
                        0 => TileSize::Small,
                        2 => TileSize::Large,
                        _ => TileSize::Medium,
                    };
                    app.config.large_tiles = app.config.tile_size == TileSize::Large;
                    app.save_config(ui.ctx);
                }
            });
        });
    } else {
        // Ultra-compact responsive 3-row toolbar on very narrow windows (< 580px) — zero clipping!
        ui.horizontal(|ui| {
            label_styled(ui, "Live Grid", 17.5, Weight::Bold, pal.text);
            ui.space(4.0);
            label_styled(ui, &format!("· {active}/{total}"), 12.0, Weight::Medium, pal.muted);
            let seg_w = 82.0;
            let extra = if has_multi_dev { 66.0 + 6.0 } else { 0.0 };
            let sp = (ui.available_width() - seg_w - extra).max(4.0);
            ui.space(sp);
            if has_multi_dev
                && deck_button(ui, pal, "Split", BtnVariant::Secondary, Some(66.0), 30.0, Some(Icon::Devices)).clicked
            {
                app.toggle_split_view(ui.ctx);
            }
            if let Some(picked) = segmented_row(ui, pal, &["S", "M", "L"], sz_idx, seg_w, 30.0) {
                app.config.tile_size = match picked {
                    0 => TileSize::Small,
                    2 => TileSize::Large,
                    _ => TileSize::Medium,
                };
                app.config.large_tiles = app.config.tile_size == TileSize::Large;
                app.save_config(ui.ctx);
            }
        });
        ui.space(6.0);
        let b3 = ((avail_w - 16.0) / 3.0).floor().max(64.0);
        ui.horizontal(|ui| {
            if hold_stop_button(ui, pal, lang, &mut app.hold_stop, b3, 30.0) {
                app.send_cmd(ClientMessage::StopAll);
            }
            if deck_button(ui, pal, "Join All", BtnVariant::Secondary, Some(b3), 30.0, None).clicked {
                app.send_cmd(ClientMessage::JoinAll);
            }
            if deck_button(ui, pal, fit_lbl, BtnVariant::Primary, Some(b3), 30.0, None).clicked {
                if app.engine.batch_fitting {
                    app.send_cmd(ClientMessage::CancelFitAll);
                } else {
                    app.send_cmd(ClientMessage::FitAll);
                }
            }
        });
        ui.space(6.0);
        let b4 = ((avail_w - 24.0) / 4.0).floor().max(54.0);
        ui.horizontal(|ui| {
            if deck_button(ui, pal, tr(lang, "Recover", "Pulih"), pulih_var, Some(b4), 30.0, None).clicked {
                app.open_guard_modal();
            }
            if deck_button(ui, pal, "Reconn", rec_var, Some(b4), 30.0, None).clicked {
                let next = !app.engine.auto_reconnect;
                app.send_cmd(ClientMessage::SetAutoReconnect { enabled: next });
            }
            if deck_button(ui, pal, ctl_lbl, ctl_var, Some(b4), 30.0, None).clicked {
                app.config.direct_grid_control = !app.config.direct_grid_control;
                app.save_config(ui.ctx);
            }
            if deck_button(ui, pal, lock_lbl, lock_var, Some(b4), 30.0, None).clicked {
                app.send_cmd(ClientMessage::SetTouchLock { locked: !touch_locked });
            }
        });
    }
}

fn draw_tiles(app: &mut DeskApp, ui: &mut Ui, pal: Palette, avail_w: f32) {
    let lang = app.lang();
    let slots = app.engine.slots.clone();
    if slots.is_empty() {
        let box_r = ui.allocate(vec2(avail_w, 160.0));
        ui.painter().fill(box_r, Corner::Radius(14.0), pal.card);
        ui.painter().stroke(box_r, Corner::Radius(14.0), 1.0, pal.border);
        let msg = ui.layout_text(
            tr(lang, "Waiting for slot list from IdleDeck Android...", "Menunggu daftar slot dari IdleDeck Android..."),
            &TextStyle::new(13.0),
        );
        ui.painter().text_centered(box_r, &msg, pal.muted, 1.0);
        return;
    }

    let cols = grid_columns(avail_w, app.config.tile_size, slots.len());
    let gap = match app.config.tile_size {
        TileSize::Small => 10.0,
        TileSize::Medium => 12.0,
        TileSize::Large => 14.0,
    };
    let tile_w = ((avail_w - gap * (cols as f32 - 1.0)) / cols as f32)
        .min(avail_w)
        .max(150.0_f32.min(avail_w));
    let stage_h = ((tile_w - 16.0) * 9.0 / 16.0).max(80.0);
    let tile_h = stage_h + 64.0;

    let mut i = 0usize;
    while i < slots.len() {
        let count_in_row = (slots.len() - i).min(cols);
        let row_r = ui.allocate(vec2(avail_w, tile_h));
        let used_w = count_in_row as f32 * tile_w + (count_in_row.saturating_sub(1)) as f32 * gap;
        let start_x = row_r.min.x + if count_in_row < cols { ((avail_w - used_w) * 0.5).max(0.0) } else { 0.0 };

        for c in 0..count_in_row {
            let slot = &slots[i + c];
            let tr_rect = Rect::from_min_size(
                vec2(start_x + c as f32 * (tile_w + gap), row_r.min.y),
                vec2(tile_w, tile_h),
            );
            draw_single_tile(app, ui, pal, tr_rect, slot);
        }
        i += count_in_row;
        if i < slots.len() {
            ui.space(gap);
        }
    }
}

fn draw_single_tile(app: &mut DeskApp, ui: &mut Ui, pal: Palette, card_r: Rect, slot: &SlotSnapshot) {
    let lang = app.lang();
    let tile_hovered = ui.ctx.input.pointer.is_some_and(|pt| card_r.contains(pt));
    let hov = ui.ctx.animate_bool(ui.make_id(("tile_hov", slot.slot_id)), tile_hovered, Tuning::new(0.18, 1.0));
    let card_border = pal.border.lerp(pal.border_strong, hov);
    let card_fill = pal.card.lerp(pal.raised, hov * 0.35);
    ui.painter().fill(card_r, Corner::Radius(14.0), card_fill);
    ui.painter().stroke(card_r, Corner::Radius(14.0), 1.0 + hov * 0.35, card_border);

    let stage_r = Rect::from_min_size(
        card_r.min + vec2(8.0, 8.0),
        vec2((card_r.width() - 16.0).max(40.0), (card_r.height() - 64.0).max(40.0)),
    );
    let img_r = if slot.on_vd
        && let Some(tex) = app.textures.get(&slot.slot_id)
    {
        fit_aspect_rect(stage_r, tex.width as f32, tex.height as f32)
    } else {
        stage_r
    };

    let stage_id = ui.make_id(("stage", slot.slot_id));
    let can_direct = app.config.direct_grid_control && slot.on_vd && !slot.container_only;
    if can_direct {
        let stage_resp = ui.interact(stage_id, stage_r, Sense::Drag);
        if stage_resp.held {
            ui.ctx.cursor = Cursor::Grab;
        } else if stage_resp.hovered {
            ui.ctx.cursor = Cursor::Pointer;
        }
        if stage_resp.double_clicked {
            app.open_full_view(slot.slot_id);
        } else if stage_resp.secondary_clicked {
            app.send_cmd(ClientMessage::SendInput {
                slot_id: slot.slot_id,
                command: "key:4".into(),
            });
        } else if let Some(pos) = stage_resp.pointer {
            let u = (pos.x - img_r.min.x) / img_r.width().max(1.0);
            let v = (pos.y - img_r.min.y) / img_r.height().max(1.0);
            let (cu, cv) = clamp_uv(u, v);
            let act = if stage_resp.pressed {
                Some(TouchAction::Down)
            } else if stage_resp.released {
                Some(TouchAction::Up)
            } else if stage_resp.held && (stage_resp.delta.x.abs() > 0.5 || stage_resp.delta.y.abs() > 0.5) {
                Some(TouchAction::Move)
            } else {
                None
            };
            if let Some(action) = act {
                app.send_cmd(ClientMessage::Touch {
                    slot_id: slot.slot_id,
                    display_id: slot.display_id,
                    action,
                    u: cu,
                    v: cv,
                });
            }
        }
        if stage_resp.hovered && ui.ctx.input.scroll.y.abs() > 2.0 {
            let dy: f32 = if ui.ctx.input.scroll.y > 0.0 { 0.16 } else { -0.16 };
            app.send_cmd(ClientMessage::Swipe {
                slot_id: slot.slot_id,
                display_id: slot.display_id,
                u1: 0.5,
                v1: 0.5,
                u2: 0.5,
                v2: (0.5_f32 + dy).clamp(0.1, 0.9),
                duration_ms: 140,
            });
        }
    } else if !slot.on_vd {
        let stage_resp = ui.interact(stage_id, stage_r, Sense::Click);
        if stage_resp.hovered {
            ui.ctx.cursor = Cursor::Pointer;
        }
        if stage_resp.clicked {
            app.send_cmd(ClientMessage::FitSlot { slot_id: slot.slot_id });
        }
    }

    {
        let mut p = ui.painter();
        p.fill(stage_r, Corner::Radius(10.0), pal.stage);
        if slot.on_vd
            && let Some(tex) = app.textures.get(&slot.slot_id)
        {
            p.image(img_r, Corner::Radius(8.0), tex.image_id, rect(0.0, 0.0, 1.0, 1.0), Color::WHITE);
        } else {
            let hint = if slot.fitting {
                tr(lang, "Launching...", "Membuka...")
            } else if slot.on_vd {
                tr(lang, "Connecting stream...", "Menghubungkan stream...")
            } else {
                "+  Fit slot"
            };
            let hl = ui.layout_text(hint, &TextStyle::new(12.5).weight(Weight::Medium));
            ui.painter().text_centered(stage_r, &hl, pal.faint, 1.0);
        }
        ui.painter().stroke(stage_r, Corner::Radius(10.0), 1.0, pal.border);
    }

    let foot_y = stage_r.max.y + 8.0;
    let compact = card_r.width() < 260.0;
    let btn_group_w = if compact { 104.0 } else { 152.0 };
    let title_w = (card_r.width() - btn_group_w - 20.0).max(60.0);
    let title_r = Rect::from_min_size(vec2(card_r.min.x + 10.0, foot_y), vec2(title_w, 42.0));
    let title_id = ui.make_id(("tile_rename", slot.slot_id));
    let title_resp = ui.interact(title_id, title_r, Sense::Click);
    if title_resp.hovered {
        ui.ctx.cursor = Cursor::Pointer;
    }
    if title_resp.clicked {
        app.open_rename_modal(slot);
    }

    let gems_suffix = app
        .apl_store
        .accounts
        .get(&slot.slot_id)
        .and_then(|a| a.blue_gems)
        .map(|g| format!(" · {} Gems", format_compact_num(g)))
        .unwrap_or_default();

    let status_line = if slot.on_vd && slot.live {
        format!(
            "{}×{} · {} MiB{gems_suffix}",
            slot.frame_w.max(slot.frame_h),
            slot.frame_w.min(slot.frame_h),
            slot.ram_mib()
        )
    } else if !slot.status_text.is_empty() {
        localize_slot_status(lang, &slot.status_text)
    } else {
        tr(lang, "Stopped", "Belum dibuka").into()
    };

    {
        let n_st = TextStyle::new(13.0).weight(Weight::Bold);
        let s_st = TextStyle::new(11.0).weight(Weight::Medium);
        let title_clipped = truncate_text(ui, slot.display_title(), &n_st, (title_w - 8.0).max(28.0));
        let status_clipped = truncate_text(ui, &status_line, &s_st, (title_w - 22.0).max(28.0));
        let nl = ui.layout_text(&title_clipped, &n_st);
        let sl = ui.layout_text(&status_clipped, &s_st);
        let mut p = ui.painter();
        if title_resp.hovered {
            p.fill(title_r, Corner::Radius(8.0), pal.raised.fade(0.6));
        }
        p.text(
            vec2((title_r.min.x + 4.0).round(), (title_r.min.y + 3.0).round()),
            &nl,
            pal.text,
        );
        paint_dot(
            &mut p,
            title_r.min + vec2(8.0, 29.0),
            3.0,
            if slot.live { pal.success } else { pal.faint },
        );
        p.text(
            vec2((title_r.min.x + 17.0).round(), (title_r.min.y + 23.0).round()),
            &sl,
            if slot.live { pal.muted } else { pal.faint },
        );
    }

    let btns_r = Rect::from_min_size(vec2(card_r.max.x - btn_group_w - 8.0, foot_y + 4.0), vec2(btn_group_w, 34.0));
    let btns_id = ui.make_id(("tile_btns", slot.slot_id));
    ui.in_rect(btns_id, btns_r, |ui| {
        ui.horizontal(|ui| {
            let fit_lbl = if slot.fitting {
                "..."
            } else if slot.on_vd && !slot.container_only {
                if compact { tr(lang, "Opt", "Opsi") } else { tr(lang, "Options", "Opsi") }
            } else {
                "Fit"
            };
            let opt_w = if compact { 44.0 } else { 66.0 };
            let fv_w = if compact { 52.0 } else { 76.0 };
            if deck_button(ui, pal, fit_lbl, BtnVariant::Secondary, Some(opt_w), 32.0, None).clicked {
                if slot.on_vd && !slot.container_only {
                    app.open_session_modal(slot);
                } else {
                    app.send_cmd(ClientMessage::FitSlot { slot_id: slot.slot_id });
                }
            }
            let fv_var = if slot.on_vd { BtnVariant::Primary } else { BtnVariant::Ghost };
            ui.add_enabled(slot.on_vd, |ui| {
                if deck_button(
                    ui,
                    pal,
                    if compact { tr(lang, "Full", "Penuh") } else { tr(lang, "Full view", "Layar penuh") },
                    fv_var,
                    Some(fv_w),
                    32.0,
                    None,
                )
                .clicked
                {
                    app.open_full_view(slot.slot_id);
                }
            });
        });
    });
}

fn localize_slot_status(lang: idledeck_core::config::Language, raw: &str) -> String {
    match raw.trim() {
        "Belum dibuka" => tr(lang, "Stopped", "Belum dibuka").into(),
        "Latar belakang" => tr(lang, "Background", "Latar belakang").into(),
        "Membuka…" | "Membuka..." => tr(lang, "Launching...", "Membuka…").into(),
        other => other.to_string(),
    }
}

fn item_monogram_short(name: &str) -> String {
    let mut out = String::new();
    for word in name.split_whitespace().take(2) {
        if let Some(ch) = word.chars().next() {
            out.push(ch.to_ascii_uppercase());
        }
    }
    if out.is_empty() { "IT".into() } else { out }
}

fn clean_short_name(raw: &str) -> String {
    let trimmed = raw.trim();
    if let (Some(open), Some(close)) = (trimmed.rfind('('), trimmed.rfind(')'))
        && close > open + 1
    {
        let inner = trimmed[open + 1..close].trim();
        if !inner.is_empty() {
            return inner.to_string();
        }
    }
    trimmed.to_string()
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

fn rarity_accent(r: ItemRarity) -> Color {
    match r {
        ItemRarity::Secret => Color::hex(0xFBBF24),
        ItemRarity::Mythic => Color::hex(0xFB7185),
        ItemRarity::Legendary => Color::hex(0xF59E0B),
        ItemRarity::Epic => Color::hex(0xC084FC),
        ItemRarity::Material => Color::hex(0x38BDF8),
    }
}

/// Compact Gems & Raid Loot overview directly inside Live Grid (above Live Activity Log).
fn draw_compact_gems_loot_card(app: &mut DeskApp, ui: &mut Ui, pal: Palette, col_w: f32) {
    let lang = app.lang();
    let has_gems = app.apl_store.accounts.values().any(|a| a.blue_gems.is_some());
    let total_gems_str = if has_gems {
        format_commas(app.apl_store.total_blue_gems())
    } else {
        "—".into()
    };
    let raid_clears = app.apl_store.total_raid_clears();
    let raid_gems = app.apl_store.total_raid_gems_all();
    let raid_str = if raid_gems > 0 {
        format!("+{}", format_commas(raid_gems))
    } else {
        "0".into()
    };
    let raid_sub = format!("{raid_clears} {}", tr(lang, "raids", "raid"));

    matte_card(ui, pal, col_w, 14.0, |ui| {
        let iw = ui.available_width().max(220.0);
        // Header row with Details -> button pinned right
        let hdr = ui.allocate(vec2(iw, 28.0));
        let title_l = ui.layout_text(tr(lang, "Gems & Raid Loot", "Gems & Loot Raid"), &TextStyle::new(14.0).weight(Weight::Bold));
        ui.painter().text(
            vec2(hdr.min.x.round(), (hdr.center().y - title_l.size.y * 0.5).round()),
            &title_l,
            pal.text,
        );
        let btn_w = 80.0;
        let btn_r = Rect::from_min_size(vec2(hdr.max.x - btn_w, hdr.min.y), vec2(btn_w, 26.0));
        ui.in_rect("grid_open_inv_btn", btn_r, |ui| {
            if deck_button(ui, pal, tr(lang, "Full ->", "Lengkap"), BtnVariant::Secondary, Some(btn_w), 26.0, None).clicked {
                app.select_tab(Tab::Inventory);
            }
        });

        ui.space(8.0);

        // 2-pill summary strip: Total Gems | Raid Gems Earned
        let gap = 8.0;
        let pw = ((iw - gap) * 0.5).max(100.0);
        let row = ui.allocate(vec2(iw, 52.0));
        let left_pill = Rect::from_min_size(row.min, vec2(pw, 52.0));
        let right_pill = Rect::from_min_size(row.min + vec2(pw + gap, 0.0), vec2(pw, 52.0));

        {
            let max_lw = (pw - 42.0).max(40.0);
            let s1 = TextStyle::new(9.5).weight(Weight::Bold);
            let s2 = TextStyle::new(14.0).weight(Weight::Bold);
            let t1 = truncate_text(ui, "TOTAL GEMS", &s1, max_lw);
            let t2 = truncate_text(ui, &total_gems_str, &s2, max_lw);
            let l1 = ui.layout_text(&t1, &s1);
            let l2 = ui.layout_text(&t2, &s2);
            let mut p = ui.painter();
            p.fill(left_pill, Corner::Radius(10.0), pal.input);
            p.stroke(left_pill, Corner::Radius(10.0), 1.0, Color::hex(0x38BDF8).fade(0.45));
            if let Some(&img_id) = app.apl_icons.get("gem_blue") {
                p.image(
                    Rect::from_min_size(left_pill.min + vec2(9.0, 14.0), vec2(22.0, 22.0)),
                    Corner::Radius(4.0),
                    img_id,
                    rect(0.0, 0.0, 1.0, 1.0),
                    Color::WHITE,
                );
                p.text(vec2((left_pill.min.x + 36.0).round(), (left_pill.min.y + 8.0).round()), &l1, Color::hex(0x38BDF8));
                p.text(vec2((left_pill.min.x + 36.0).round(), (left_pill.min.y + 24.0).round()), &l2, pal.text);
            } else {
                p.text(vec2((left_pill.min.x + 10.0).round(), (left_pill.min.y + 8.0).round()), &l1, Color::hex(0x38BDF8));
                p.text(vec2((left_pill.min.x + 10.0).round(), (left_pill.min.y + 24.0).round()), &l2, pal.text);
            }
        }

        {
            let max_rw = (pw - 20.0).max(40.0);
            let s1 = TextStyle::new(9.5).weight(Weight::Bold);
            let s2 = TextStyle::new(14.0).weight(Weight::Bold);
            let raid_lbl = format!("RAID · {raid_sub}");
            let t1 = truncate_text(ui, &raid_lbl, &s1, max_rw);
            let t2 = truncate_text(ui, &raid_str, &s2, max_rw);
            let l1 = ui.layout_text(&t1, &s1);
            let l2 = ui.layout_text(&t2, &s2);
            let mut p = ui.painter();
            p.fill(right_pill, Corner::Radius(10.0), pal.input);
            p.stroke(right_pill, Corner::Radius(10.0), 1.0, pal.success.fade(0.45));
            p.text(vec2((right_pill.min.x + 10.0).round(), (right_pill.min.y + 8.0).round()), &l1, pal.success);
            p.text(vec2((right_pill.min.x + 10.0).round(), (right_pill.min.y + 24.0).round()), &l2, pal.text);
        }

        // Compact per-account rows synced strictly to Live Grid slots!
        let tracked: Vec<_> = if !app.engine.slots.is_empty() {
            app.engine
                .slots
                .iter()
                .filter_map(|slot| {
                    app.apl_store.accounts.get(&slot.slot_id).map(|a| {
                        let mut c = a.clone();
                        c.account_name = slot.display_title().to_string();
                        c
                    })
                })
                .collect()
        } else {
            app.apl_store
                .accounts
                .values()
                .filter(|a| a.blue_gems.is_some() || a.raid_clears > 0 || !a.items.is_empty())
                .cloned()
                .collect()
        };

        if !tracked.is_empty() {
            ui.space(8.0);
            for acc in tracked.iter().take(8) {
                let short = clean_short_name(&acc.account_name);
                let g_txt = acc.blue_gems.map(format_commas).unwrap_or_else(|| "—".into());
                let mut drops: Vec<(&str, u32)> = acc
                    .items
                    .iter()
                    .filter(|&(_, &c)| c > 0)
                    .map(|(k, &c)| (k.as_str(), c))
                    .collect();
                drops.sort_by(|a, b| b.1.cmp(&a.1));

                let row_h = if drops.is_empty() { 28.0 } else { 54.0 };
                let r = ui.allocate(vec2(iw, row_h));
                ui.painter().fill(r, Corner::Radius(9.0), pal.input);
                ui.painter().stroke(r, Corner::Radius(9.0), 1.0, pal.border);

                let n_st = TextStyle::new(11.5).weight(Weight::Bold);
                let g_st = TextStyle::new(11.5).weight(Weight::Bold);
                let gl = ui.layout_text(&g_txt, &g_st);
                let short_clipped = truncate_text(ui, &short, &n_st, (r.width() - gl.size.x - 26.0).max(32.0));
                let nl = ui.layout_text(&short_clipped, &n_st);
                {
                    let mut p = ui.painter();
                    p.text(vec2((r.min.x + 9.0).round(), (r.min.y + 6.0).round()), &nl, pal.text);
                    p.text(
                        vec2((r.max.x - gl.size.x - 9.0).round(), (r.min.y + 6.0).round()),
                        &gl,
                        Color::hex(0x38BDF8),
                    );
                }

                if !drops.is_empty() {
                    let mut cx = r.min.x + 8.0;
                    let cy = r.min.y + 26.0;
                    for (item_id, cnt) in drops.iter().take(5) {
                        let def = find_item_def(item_id);
                        let rar_col = def.map(|d| rarity_accent(d.rarity)).unwrap_or(pal.border);
                        let item_name = def.map(|d| d.name).unwrap_or(*item_id);
                        let cl = ui.layout_text(&format!("×{cnt}"), &TextStyle::new(10.0).weight(Weight::Bold));
                        let chip_w = (26.0 + cl.size.x + 8.0).max(48.0);
                        if cx + chip_w > r.max.x - 4.0 {
                            break;
                        }
                        let chip = Rect::from_min_size(vec2(cx, cy), vec2(chip_w, 22.0));
                        let ic_r = Rect::from_min_size(chip.min + vec2(3.0, 2.0), vec2(18.0, 18.0));
                        let mono_l = if !app.apl_icons.contains_key(*item_id) {
                            Some(ui.layout_text(&item_monogram_short(item_name), &TextStyle::new(8.5).weight(Weight::Bold)))
                        } else {
                            None
                        };
                        let mut p = ui.painter();
                        p.fill(chip, Corner::Radius(6.0), pal.card);
                        p.stroke(chip, Corner::Radius(6.0), 1.0, rar_col.fade(0.7));
                        if let Some(&img_id) = app.apl_icons.get(*item_id) {
                            p.image(ic_r, Corner::Radius(3.0), img_id, rect(0.0, 0.0, 1.0, 1.0), Color::WHITE);
                        } else if let Some(ml) = &mono_l {
                            p.fill(ic_r, Corner::Radius(4.0), pal.raised);
                            p.stroke(ic_r, Corner::Radius(4.0), 1.0, rar_col.fade(0.6));
                            p.text_centered(ic_r, ml, rar_col, 1.0);
                        }
                        p.text(vec2((chip.min.x + 24.0).round(), (chip.center().y - cl.size.y * 0.5).round()), &cl, pal.text);
                        cx += chip_w + 5.0;
                    }
                }
                ui.space(5.0);
            }
        }
    });
}

/// Right-hand Live Activity Log panel beside Live Grid slots.
fn draw_right_log_panel(app: &mut DeskApp, ui: &mut Ui, pal: Palette, col_w: f32, box_h: f32) {
    let lang = app.lang();
    let has_sys = app.engine.device_ram_kib > 0 && (app.engine.system_ram_used_kib > 0 || app.engine.system_ram_avail_kib > 0);
    let ram_badge = if has_sys {
        format!(
            "RAM: {:.2}/{:.2} GiB ({:.2} free)",
            app.engine.system_ram_used_kib as f64 / (1024.0 * 1024.0),
            app.engine.device_ram_kib as f64 / (1024.0 * 1024.0),
            app.engine.system_ram_avail_kib as f64 / (1024.0 * 1024.0),
        )
    } else {
        let total_mib = app.engine.total_ram_kib as f64 / 1024.0;
        if total_mib >= 1024.0 {
            format!("RAM: {:.2} GiB", total_mib / 1024.0)
        } else if total_mib > 0.0 {
            format!("RAM: {:.0} MiB", total_mib)
        } else {
            "RAM: —".into()
        }
    };
    let cpu_badge = match (app.engine.cpu_temp_c, app.engine.cpu_usage_pct) {
        (Some(t), Some(u)) => format!("CPU: {t:.0}°C ({u:.0}%)"),
        (Some(t), None) => format!("CPU: {t:.0}°C"),
        (None, Some(u)) => format!("CPU: {u:.0}%"),
        _ => String::new(),
    };
    let trim_badge = if app.engine.trim_seconds > 0 {
        format!("Trim: {}s", app.engine.trim_seconds)
    } else {
        tr(lang, "Trim: Off", "Trim: Mati").into()
    };

    matte_card(ui, pal, col_w, 14.0, |ui| {
        let iw = ui.available_width().max(220.0);
        label_styled(
            ui,
            tr(lang, "Live Activity Log", "Log Aktivitas Live"),
            14.5,
            Weight::Bold,
            pal.text,
        );
        ui.space(2.0);
        let sub_line = if cpu_badge.is_empty() {
            format!("{ram_badge}  ·  {trim_badge}")
        } else {
            format!("{ram_badge}\n{cpu_badge}  ·  {trim_badge}")
        };
        label_wrapped(ui, &sub_line, 11.0, Weight::Medium, pal.muted);
        ui.space(8.0);

        // Quick Trim Now + Copy Log action row
        let half_btn = ((iw - 8.0) * 0.5).max(90.0);
        ui.horizontal(|ui| {
            if deck_button(
                ui,
                pal,
                tr(lang, "Trim Now", "Trim RAM"),
                BtnVariant::Primary,
                Some(half_btn),
                32.0,
                Some(Icon::Flash),
            )
            .clicked
            {
                app.send_cmd(ClientMessage::TrimAll);
                ui.ctx.toast(
                    Some(Icon::Check),
                    tr(lang, "RAM Trim sent to all active slots", "Perintah Trim RAM dikirim ke semua slot aktif"),
                );
            }
            if deck_button(
                ui,
                pal,
                tr(lang, "Copy Log", "Salin Log"),
                BtnVariant::Secondary,
                Some(half_btn),
                32.0,
                Some(Icon::Copy),
            )
            .clicked
            {
                let all = app.engine.history.join("\n");
                if all.is_empty() {
                    ui.ctx.toast(Some(Icon::Info), tr(lang, "No logs to copy yet", "Belum ada log untuk disalin"));
                } else {
                    ui.ctx.copy_text(all);
                    ui.ctx.toast(Some(Icon::Check), tr(lang, "Logs copied to clipboard", "Log disalin ke clipboard"));
                }
            }
        });

        ui.space(10.0);
        let log_rect = ui.allocate(vec2(iw, box_h));
        ui.painter().fill(log_rect, Corner::Radius(10.0), pal.input);
        ui.painter().stroke(log_rect, Corner::Radius(10.0), 1.0, pal.border);

        let logs = app.engine.history.clone();
        ui.in_rect("grid_log_box", log_rect.shrink(10.0), |ui| {
            let line_w = ui.available_width().max(80.0);
            let st = TextStyle::new(11.0).mono().wrap(line_w);
            let mut laid_out = Vec::with_capacity(logs.len());
            for line in &logs {
                let low = line.to_ascii_lowercase();
                let col = if low.contains("fail") || low.contains("gagal") || low.contains("error") {
                    pal.danger
                } else if low.contains("apl raid") || low.contains("gems") {
                    Color::hex(0x38BDF8)
                } else if low.contains("trim")
                    || low.contains("sent")
                    || low.contains("active")
                    || low.contains("terkirim")
                    || low.contains("selesai")
                {
                    pal.success
                } else {
                    pal.secondary
                };
                let l = ui.layout_text(line, &st);
                laid_out.push((l, col));
            }
            // engine.history is newest-first, so keep natural top alignment (newest entry stays at top).
            ScrollArea::new()
                .id("grid_logs_scroll")
                .height((box_h - 20.0).max(80.0))
                .show(ui, |ui| {
                    if laid_out.is_empty() {
                        label_wrapped(
                            ui,
                            tr(
                                lang,
                                "No activity logs yet. Click Trim Now or Fit All to see live RAM trims, raid clears, recovery, reconnect, and webhook events here.",
                                "Belum ada catatan aktivitas. Klik Trim RAM atau Fit All untuk melihat log trim RAM, raid clear, pulih, reconnect, dan webhook di sini.",
                            ),
                            11.5,
                            Weight::Regular,
                            pal.faint,
                        );
                    } else {
                        for (l, col) in &laid_out {
                            let r = ui.allocate(vec2(line_w, l.size.y + 2.0));
                            ui.painter().text(r.min, l, *col);
                        }
                    }
                });
        });
    });
}
