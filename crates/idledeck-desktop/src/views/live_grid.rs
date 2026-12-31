//! Live Grid primary cockpit + Custom Freeform Draggable/Resizable Layout + Onboarding, Connecting, and Error states.

use std::collections::BTreeMap;

use idledeck_core::client::{ConnectionPhase, ControllerAction};
use idledeck_core::config::{CardLayoutRect, TileSize};
use idledeck_proto::{ClientMessage, SlotSnapshot, TouchAction, clamp_uv};
use rust_glass::context::Cursor;
use rust_glass::prelude::*;

use crate::i18n::tr;
use crate::state::DeskApp;
use crate::theme::Palette;
use crate::widgets::{
    BtnVariant, deck_button, grid_columns, hold_stop_button, label_styled, label_wrapped, matte_card, paint_dot,
    segmented_row,
};

const LOG_LAYOUT_KEY: &str = "log";

fn slot_layout_key(slot_id: i32) -> String {
    format!("slot:{slot_id}")
}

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

fn snap8(v: f32) -> f32 {
    (v / 8.0).round() * 8.0
}

fn compute_default_layout(avail_w: f32, size: TileSize, slots: &[SlotSnapshot]) -> BTreeMap<String, CardLayoutRect> {
    let mut map = BTreeMap::new();
    let cols = grid_columns(avail_w, size, slots.len().max(1));
    let gap = match size {
        TileSize::Small => 10.0,
        TileSize::Medium => 14.0,
        TileSize::Large => 16.0,
    };
    let min_tile = match size {
        TileSize::Small => 176.0,
        TileSize::Medium => 220.0,
        TileSize::Large => 300.0,
    };
    let tile_w = ((avail_w - gap * (cols as f32 - 1.0)) / cols as f32).max(min_tile);
    let stage_h = (tile_w - 16.0) * 9.0 / 16.0;
    let tile_h = stage_h + 64.0;

    let mut cur_y = 0.0_f32;
    let mut i = 0usize;
    while i < slots.len() {
        let count_in_row = (slots.len() - i).min(cols);
        let used_w = count_in_row as f32 * tile_w + (count_in_row.saturating_sub(1)) as f32 * gap;
        let start_x = if count_in_row < cols {
            ((avail_w - used_w) * 0.5).max(0.0)
        } else {
            0.0
        };
        for c in 0..count_in_row {
            let slot = &slots[i + c];
            map.insert(
                slot_layout_key(slot.slot_id),
                CardLayoutRect {
                    x: snap8(start_x + c as f32 * (tile_w + gap)),
                    y: snap8(cur_y),
                    w: snap8(tile_w),
                    h: snap8(tile_h),
                },
            );
        }
        cur_y += tile_h + gap;
        i += count_in_row;
    }

    let log_h = match size {
        TileSize::Small => 360.0,
        TileSize::Medium => 280.0,
        TileSize::Large => 230.0,
    };
    map.insert(
        LOG_LAYOUT_KEY.to_string(),
        CardLayoutRect {
            x: 0.0,
            y: snap8(cur_y + 4.0),
            w: snap8(avail_w.max(320.0)),
            h: log_h,
        },
    );
    map
}

pub fn draw(app: &mut DeskApp, ui: &mut Ui, pal: Palette) {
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

    let use_custom = app.edit_grid_layout || !app.config.custom_grid_layout.is_empty();
    if use_custom && !app.engine.slots.is_empty() {
        draw_custom_freeform_canvas(app, ui, pal);
    } else {
        draw_tiles(app, ui, pal);
        ui.space(14.0);
        draw_bottom_log_card(app, ui, pal);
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
    let has_custom = !app.config.custom_grid_layout.is_empty();
    let show_reset = app.edit_grid_layout || has_custom;

    // Row 1: Title + primary actions
    let bar = ui.allocate(vec2(avail_w, 40.0));
    let id = ui.make_id("grid_toolbar");
    ui.in_rect(id, bar, |ui| {
        ui.horizontal(|ui| {
            label_styled(ui, "Live Grid", 20.0, Weight::Bold, pal.text);
            ui.space(4.0);
            let summary = format!("·  {active} / {total} {}", tr(lang, "active", "aktif"));
            label_styled(ui, &summary, 13.0, Weight::Medium, pal.muted);

            let reset_w = if show_reset { 72.0 + 8.0 } else { 0.0 };
            let right_w = 96.0 + 78.0 + 98.0 + 108.0 + 96.0 + 102.0 + reset_w + 74.0 + 74.0 + 7.0 * 8.0;
            let spacer = (ui.available_width() - right_w).max(8.0);
            ui.space(spacer);

            if hold_stop_button(ui, pal, &mut app.hold_stop, 96.0, 34.0) {
                app.send_cmd(ClientMessage::StopAll);
            }

            let pulih_var = if app.engine.guard_active { BtnVariant::Success } else { BtnVariant::Secondary };
            let pulih_ic = if app.engine.guard_active { Some(Icon::Check) } else { None };
            if deck_button(ui, pal, tr(lang, "Recover", "Pulih"), pulih_var, Some(78.0), 34.0, pulih_ic).clicked {
                app.open_guard_modal();
            }

            let rec_var = if app.engine.auto_reconnect { BtnVariant::Success } else { BtnVariant::Secondary };
            let rec_ic = if app.engine.auto_reconnect { Some(Icon::Check) } else { None };
            if deck_button(ui, pal, "Reconnect", rec_var, Some(98.0), 34.0, rec_ic).clicked {
                let next = !app.engine.auto_reconnect;
                app.send_cmd(ClientMessage::SetAutoReconnect { enabled: next });
            }

            let ctl_var = if app.config.direct_grid_control { BtnVariant::Success } else { BtnVariant::Secondary };
            let ctl_ic = if app.config.direct_grid_control { Some(Icon::Check) } else { Some(Icon::Lock) };
            let ctl_lbl = if app.config.direct_grid_control {
                tr(lang, "Control: ON", "Kontrol: ON")
            } else {
                tr(lang, "View Only", "Pantau Saja")
            };
            if deck_button(ui, pal, ctl_lbl, ctl_var, Some(108.0), 34.0, ctl_ic).clicked {
                app.config.direct_grid_control = !app.config.direct_grid_control;
                app.save_config(ui.ctx);
            }

            let sz_idx = match app.config.tile_size {
                TileSize::Small => 0,
                TileSize::Medium => 1,
                TileSize::Large => 2,
            };
            if let Some(picked) = segmented_row(ui, pal, &["S", "M", "L"], sz_idx, 96.0, 34.0) {
                app.config.tile_size = match picked {
                    0 => TileSize::Small,
                    2 => TileSize::Large,
                    _ => TileSize::Medium,
                };
                app.config.large_tiles = app.config.tile_size == TileSize::Large;
                app.config.custom_grid_layout.clear();
                app.edit_grid_layout = false;
                app.save_config(ui.ctx);
            }

            let edit_var = if app.edit_grid_layout { BtnVariant::Primary } else { BtnVariant::Secondary };
            let edit_lbl = if app.edit_grid_layout {
                tr(lang, "Done Layout", "Selesai")
            } else {
                tr(lang, "Edit Layout", "Atur Layout")
            };
            if deck_button(ui, pal, edit_lbl, edit_var, Some(102.0), 34.0, None).clicked {
                if !app.edit_grid_layout {
                    let defaults = compute_default_layout(avail_w, app.config.tile_size, &app.engine.slots);
                    for (k, v) in defaults {
                        app.config.custom_grid_layout.entry(k).or_insert(v);
                    }
                    app.edit_grid_layout = true;
                } else {
                    app.edit_grid_layout = false;
                    app.save_config(ui.ctx);
                    ui.ctx.toast(
                        Some(Icon::Check),
                        tr(lang, "Custom Live Grid layout saved", "Layout kustom Live Grid disimpan"),
                    );
                }
            }

            if show_reset
                && deck_button(ui, pal, tr(lang, "Reset", "Reset"), BtnVariant::Secondary, Some(72.0), 34.0, None)
                    .clicked
            {
                app.config.custom_grid_layout.clear();
                app.edit_grid_layout = false;
                app.save_config(ui.ctx);
                ui.ctx.toast(
                    Some(Icon::Check),
                    tr(lang, "Live Grid layout reset to auto-grid", "Layout Live Grid dikembalikan ke otomatis"),
                );
            }

            if deck_button(ui, pal, "Join All", BtnVariant::Secondary, Some(74.0), 34.0, None).clicked {
                app.send_cmd(ClientMessage::JoinAll);
            }

            let fit_lbl = if app.engine.batch_fitting {
                tr(lang, "Cancel", "Batal")
            } else {
                "Fit All"
            };
            if deck_button(ui, pal, fit_lbl, BtnVariant::Primary, Some(74.0), 34.0, None).clicked {
                if app.engine.batch_fitting {
                    app.send_cmd(ClientMessage::CancelFitAll);
                } else {
                    app.send_cmd(ClientMessage::FitAll);
                }
            }
        });
    });

    if app.edit_grid_layout {
        ui.space(8.0);
        let tip_r = ui.allocate(vec2(avail_w, 32.0));
        ui.painter().fill(tip_r, Corner::Radius(10.0), pal.raised);
        ui.painter().stroke(tip_r, Corner::Radius(10.0), 1.0, Color::hex(0x38BDF8).fade(0.6));
        let tip_txt = tr(
            lang,
            "Layout Mode: Drag any card (slots or Live Activity Log) to move anywhere  ·  Drag bottom-right corner to resize  ·  Click Done Layout to save & lock.",
            "Mode Atur Layout: Geser kartu mana saja (slot atau Log Aktivitas) ke posisi bebas  ·  Tarik sudut kanan-bawah untuk ubah ukuran  ·  Klik Selesai untuk simpan.",
        );
        let tl = ui.layout_text(tip_txt, &TextStyle::new(11.5).weight(Weight::Medium));
        ui.painter().text(
            vec2(tip_r.min.x + 12.0, tip_r.center().y - tl.size.y * 0.5),
            &tl,
            pal.text,
        );
    }
}

fn draw_custom_freeform_canvas(app: &mut DeskApp, ui: &mut Ui, pal: Palette) {
    let avail_w = ui.available_width().max(340.0);
    let slots = app.engine.slots.clone();
    let defaults = compute_default_layout(avail_w, app.config.tile_size, &slots);
    for (k, v) in defaults {
        app.config.custom_grid_layout.entry(k).or_insert(v);
    }

    let mut max_bottom = 620.0_f32;
    for slot in &slots {
        if let Some(r) = app.config.custom_grid_layout.get(&slot_layout_key(slot.slot_id)) {
            max_bottom = max_bottom.max(r.y + r.h + 24.0);
        }
    }
    if let Some(lr) = app.config.custom_grid_layout.get(LOG_LAYOUT_KEY) {
        max_bottom = max_bottom.max(lr.y + lr.h + 24.0);
    }

    let canvas_r = ui.allocate(vec2(avail_w, max_bottom));

    // Subtle dot grid while editing layout
    if app.edit_grid_layout {
        let mut p = ui.painter();
        p.fill(canvas_r, Corner::Radius(14.0), pal.input.fade(0.45));
        p.stroke(canvas_r, Corner::Radius(14.0), 1.0, pal.border);
        let step = 28.0;
        let mut y = canvas_r.min.y + step;
        while y < canvas_r.max.y - 8.0 {
            let mut x = canvas_r.min.x + step;
            while x < canvas_r.max.x - 8.0 {
                paint_dot(&mut p, vec2(x, y), 1.1, pal.border_strong.fade(0.55));
                x += step;
            }
            y += step;
        }
    }

    let mut layout_changed_release = false;

    // 1. Render every Slot Card at its custom (x, y, w, h)
    for slot in &slots {
        let key = slot_layout_key(slot.slot_id);
        let Some(mut lr) = app.config.custom_grid_layout.get(&key).copied() else {
            continue;
        };
        lr.w = lr.w.clamp(210.0, avail_w);
        lr.h = lr.h.clamp(180.0, 900.0);
        lr.x = lr.x.clamp(0.0, (avail_w - lr.w).max(0.0));
        lr.y = lr.y.max(0.0);
        let card_r = Rect::from_min_size(canvas_r.min + vec2(lr.x, lr.y), vec2(lr.w, lr.h));

        if app.edit_grid_layout {
            draw_single_tile_visual_only(app, ui, pal, card_r, slot);
            if apply_edit_overlay(ui, pal, &key, card_r, avail_w, 210.0, 180.0, &mut lr) {
                layout_changed_release = true;
            }
            app.config.custom_grid_layout.insert(key, lr);
        } else {
            draw_single_tile(app, ui, pal, card_r, slot);
        }
    }

    // 2. Render Live Activity Log Card at its custom (x, y, w, h)
    if let Some(mut lr) = app.config.custom_grid_layout.get(LOG_LAYOUT_KEY).copied() {
        lr.w = lr.w.clamp(280.0, avail_w);
        lr.h = lr.h.clamp(150.0, 920.0);
        lr.x = lr.x.clamp(0.0, (avail_w - lr.w).max(0.0));
        lr.y = lr.y.max(0.0);
        let log_card_r = Rect::from_min_size(canvas_r.min + vec2(lr.x, lr.y), vec2(lr.w, lr.h));
        draw_log_card_in_rect(app, ui, pal, log_card_r, app.edit_grid_layout);
        if app.edit_grid_layout {
            if apply_edit_overlay(ui, pal, LOG_LAYOUT_KEY, log_card_r, avail_w, 280.0, 150.0, &mut lr) {
                layout_changed_release = true;
            }
            app.config.custom_grid_layout.insert(LOG_LAYOUT_KEY.to_string(), lr);
        }
    }

    if layout_changed_release {
        app.save_config(ui.ctx);
    }
}

/// Interactive drag-to-move and bottom-right resize grip overlay for Edit Layout mode.
/// Returns `true` when the user finishes a drag/resize release (so config can be persisted).
fn apply_edit_overlay(
    ui: &mut Ui,
    pal: Palette,
    key: &str,
    card_r: Rect,
    avail_w: f32,
    min_w: f32,
    min_h: f32,
    lr: &mut CardLayoutRect,
) -> bool {
    let mut released = false;
    let grip_sz = 24.0;
    let grip_r = Rect::from_min_size(
        vec2(card_r.max.x - grip_sz, card_r.max.y - grip_sz),
        vec2(grip_sz, grip_sz),
    );
    let resize_id = ui.make_id(("layout_resize", key));
    let resize_resp = ui.interact(resize_id, grip_r, Sense::Drag);
    if resize_resp.hovered || resize_resp.held {
        ui.ctx.cursor = Cursor::ResizeNwSe;
    }
    if resize_resp.held {
        lr.w = (lr.w + resize_resp.delta.x).clamp(min_w, (avail_w - lr.x).max(min_w));
        lr.h = (lr.h + resize_resp.delta.y).clamp(min_h, 920.0);
    }
    if resize_resp.released {
        lr.w = snap8(lr.w).clamp(min_w, (avail_w - lr.x).max(min_w));
        lr.h = snap8(lr.h).clamp(min_h, 920.0);
        released = true;
    }

    let move_id = ui.make_id(("layout_move", key));
    let move_resp = ui.interact(move_id, card_r, Sense::Drag);
    if !resize_resp.hovered && !resize_resp.held {
        if move_resp.hovered || move_resp.held {
            ui.ctx.cursor = Cursor::Grab;
        }
        if move_resp.held {
            lr.x = (lr.x + move_resp.delta.x).clamp(0.0, (avail_w - lr.w).max(0.0));
            lr.y = (lr.y + move_resp.delta.y).max(0.0);
        }
        if move_resp.released {
            lr.x = snap8(lr.x).clamp(0.0, (avail_w - lr.w).max(0.0));
            lr.y = snap8(lr.y).max(0.0);
            released = true;
        }
    }

    let accent = Color::hex(0x38BDF8);
    let active = move_resp.held || resize_resp.held;
    let mut p = ui.painter();
    p.stroke(
        card_r,
        Corner::Radius(14.0),
        if active { 2.0 } else { 1.4 },
        if active { accent } else { accent.fade(0.55) },
    );

    // Top-right size pill while editing
    let dim_txt = format!("{}×{}", lr.w.round() as i32, lr.h.round() as i32);
    let dl = ui.layout_text(&dim_txt, &TextStyle::new(10.0).weight(Weight::Bold));
    let pill = Rect::from_min_size(vec2(card_r.max.x - dl.size.x - 20.0, card_r.min.y + 8.0), vec2(dl.size.x + 12.0, 20.0));
    let mut p = ui.painter();
    p.fill(pill, Corner::Radius(6.0), pal.bg.fade(0.85));
    p.stroke(pill, Corner::Radius(6.0), 1.0, accent.fade(0.6));
    p.text_centered(pill, &dl, pal.text, 1.0);

    // Bottom-right resize grip indicator
    let grip_bg = if resize_resp.hovered || resize_resp.held {
        accent
    } else {
        accent.fade(0.75)
    };
    p.fill(
        Rect::from_min_size(vec2(card_r.max.x - 16.0, card_r.max.y - 16.0), vec2(12.0, 12.0)),
        Corner::Radius(4.0),
        grip_bg,
    );

    released
}

fn draw_tiles(app: &mut DeskApp, ui: &mut Ui, pal: Palette) {
    let lang = app.lang();
    let slots = app.engine.slots.clone();
    if slots.is_empty() {
        let w = ui.available_width();
        let box_r = ui.allocate(vec2(w, 160.0));
        ui.painter().fill(box_r, Corner::Radius(14.0), pal.card);
        ui.painter().stroke(box_r, Corner::Radius(14.0), 1.0, pal.border);
        let msg = ui.layout_text(
            tr(lang, "Waiting for slot list from IdleDeck Android...", "Menunggu daftar slot dari IdleDeck Android..."),
            &TextStyle::new(13.0),
        );
        ui.painter().text_centered(box_r, &msg, pal.muted, 1.0);
        return;
    }

    let avail_w = ui.available_width();
    let cols = grid_columns(avail_w, app.config.tile_size, slots.len());
    let gap = match app.config.tile_size {
        TileSize::Small => 10.0,
        TileSize::Medium => 14.0,
        TileSize::Large => 16.0,
    };
    let min_tile = match app.config.tile_size {
        TileSize::Small => 176.0,
        TileSize::Medium => 220.0,
        TileSize::Large => 300.0,
    };
    let tile_w = ((avail_w - gap * (cols as f32 - 1.0)) / cols as f32).max(min_tile);
    let stage_h = (tile_w - 16.0) * 9.0 / 16.0;
    let tile_h = stage_h + 64.0;

    let mut i = 0usize;
    while i < slots.len() {
        let count_in_row = (slots.len() - i).min(cols);
        let row_r = ui.allocate(vec2(avail_w, tile_h));
        let used_w = count_in_row as f32 * tile_w + (count_in_row.saturating_sub(1)) as f32 * gap;
        let start_x = row_r.min.x + if count_in_row < cols { (avail_w - used_w) * 0.5 } else { 0.0 };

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

fn draw_single_tile_visual_only(app: &DeskApp, ui: &mut Ui, pal: Palette, card_r: Rect, slot: &SlotSnapshot) {
    let lang = app.lang();
    ui.painter().fill(card_r, Corner::Radius(14.0), pal.card);
    let stage_r = Rect::from_min_size(
        card_r.min + vec2(8.0, 8.0),
        vec2((card_r.width() - 16.0).max(40.0), (card_r.height() - 64.0).max(40.0)),
    );
    {
        let mut p = ui.painter();
        p.fill(stage_r, Corner::Radius(10.0), pal.stage);
        if slot.on_vd
            && let Some(tex) = app.textures.get(&slot.slot_id)
        {
            let img_r = fit_aspect_rect(stage_r, tex.width as f32, tex.height as f32);
            p.image(img_r, Corner::Radius(8.0), tex.image_id, rect(0.0, 0.0, 1.0, 1.0), Color::WHITE);
        } else {
            let hl = ui.layout_text(tr(lang, "Drag card to arrange", "Geser kartu untuk atur"), &TextStyle::new(12.0));
            ui.painter().text_centered(stage_r, &hl, pal.faint, 1.0);
        }
        ui.painter().stroke(stage_r, Corner::Radius(10.0), 1.0, pal.border);
    }
    let foot_y = stage_r.max.y + 8.0;
    let nl = ui.layout_text(slot.display_title(), &TextStyle::new(13.0).weight(Weight::Bold));
    ui.painter().text(vec2(card_r.min.x + 14.0, foot_y + 6.0), &nl, pal.text);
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

    let status_line = if slot.on_vd && slot.live {
        format!("{}×{} · {} MiB", slot.frame_w.max(slot.frame_h), slot.frame_w.min(slot.frame_h), slot.ram_mib())
    } else if !slot.status_text.is_empty() {
        slot.status_text.clone()
    } else {
        tr(lang, "Stopped", "Belum dibuka").into()
    };

    {
        let nl = ui.layout_text(slot.display_title(), &TextStyle::new(13.0).weight(Weight::Bold));
        let sl = ui.layout_text(&status_line, &TextStyle::new(11.0).weight(Weight::Medium));
        let mut p = ui.painter();
        if title_resp.hovered {
            p.fill(title_r, Corner::Radius(8.0), pal.raised.fade(0.6));
        }
        p.text(title_r.min + vec2(4.0, 3.0), &nl, pal.text);
        paint_dot(
            &mut p,
            title_r.min + vec2(8.0, 29.0),
            3.0,
            if slot.live { pal.success } else { pal.faint },
        );
        p.text(title_r.min + vec2(17.0, 23.0), &sl, if slot.live { pal.muted } else { pal.faint });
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
                    if compact { "Full" } else { "Full view" },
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

fn draw_bottom_log_card(app: &mut DeskApp, ui: &mut Ui, pal: Palette) {
    let total_w = ui.available_width();
    let base_h = match app.config.tile_size {
        TileSize::Small => 380.0,
        TileSize::Medium => 280.0,
        TileSize::Large => 220.0,
    };
    let win_rem = (ui.ctx.screen.height() - ui.next_pos().y - 52.0).max(base_h);
    let box_h = win_rem.min(480.0);
    matte_card(ui, pal, total_w, 14.0, |ui| {
        draw_log_card_contents(app, ui, pal, box_h, false);
    });
}

fn draw_log_card_in_rect(app: &mut DeskApp, ui: &mut Ui, pal: Palette, card_r: Rect, editing: bool) {
    ui.painter().fill(card_r, Corner::Radius(14.0), pal.card);
    ui.painter().stroke(card_r, Corner::Radius(14.0), 1.0, pal.border);
    let inner = card_r.shrink(14.0);
    let box_h = (inner.height() - 44.0).max(72.0);
    ui.in_rect("custom_log_card", inner, |ui| {
        draw_log_card_contents(app, ui, pal, box_h, editing);
    });
}

fn draw_log_card_contents(app: &mut DeskApp, ui: &mut Ui, pal: Palette, box_h: f32, editing: bool) {
    let lang = app.lang();
    let iw = ui.available_width().max(220.0);
    let total_mib = app.engine.total_ram_kib as f64 / 1024.0;
    let ram_badge = if total_mib >= 1024.0 {
        format!("RAM: {:.2} GiB", total_mib / 1024.0)
    } else if total_mib > 0.0 {
        format!("RAM: {:.0} MiB", total_mib)
    } else {
        "RAM: —".into()
    };
    let trim_badge = if app.engine.trim_seconds > 0 {
        format!("Auto Trim: {}s", app.engine.trim_seconds)
    } else {
        tr(lang, "Auto Trim: Off", "Auto Trim: Mati").into()
    };

    let hdr = ui.allocate(vec2(iw, 34.0));
    let hdr_id = ui.make_id("grid_log_hdr");
    ui.in_rect(hdr_id, hdr, |ui| {
        ui.horizontal(|ui| {
            label_styled(
                ui,
                tr(lang, "Live Activity Log", "Log Aktivitas Live"),
                14.0,
                Weight::Bold,
                pal.text,
            );
            if iw > 460.0 {
                ui.space(8.0);
                label_styled(ui, &format!("{ram_badge}  ·  {trim_badge}"), 11.5, Weight::Medium, pal.muted);
            }

            if !editing {
                let btns_w = 114.0 + 96.0 + 8.0;
                let spacer = (ui.available_width() - btns_w).max(8.0);
                ui.space(spacer);

                if deck_button(
                    ui,
                    pal,
                    tr(lang, "Trim Now", "Trim RAM"),
                    BtnVariant::Primary,
                    Some(114.0),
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
                    Some(96.0),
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
            }
        });
    });

    ui.space(8.0);
    let log_rect = ui.allocate(vec2(iw, box_h));
    ui.painter().fill(log_rect, Corner::Radius(10.0), pal.input);
    ui.painter().stroke(log_rect, Corner::Radius(10.0), 1.0, pal.border);

    let logs = app.engine.history.clone();
    ui.in_rect("grid_log_box", log_rect.shrink(10.0), |ui| {
        ScrollArea::new().id("grid_logs_scroll").height((box_h - 20.0).max(40.0)).show(ui, |ui| {
            if logs.is_empty() {
                label_wrapped(
                    ui,
                    tr(
                        lang,
                        "No activity logs yet. Click Trim Now or Fit All to see live RAM trims, recovery, reconnect, and webhook events here.",
                        "Belum ada catatan aktivitas. Klik Trim RAM atau Fit All untuk melihat log trim RAM, pulih, reconnect, dan webhook secara live di sini.",
                    ),
                    12.0,
                    Weight::Regular,
                    pal.faint,
                );
            } else {
                let line_w = ui.available_width().max(80.0);
                let st = TextStyle::new(11.5).mono().wrap(line_w);
                for line in &logs {
                    let low = line.to_ascii_lowercase();
                    let col = if low.contains("fail") || low.contains("gagal") || low.contains("error") {
                        pal.danger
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
                    let r = ui.allocate(vec2(line_w, l.size.y));
                    ui.painter().text(r.min, &l, col);
                }
            }
        });
    });
}
