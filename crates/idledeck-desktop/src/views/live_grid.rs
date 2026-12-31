//! Live Grid primary cockpit + honest Empty/Onboarding, Loading, and Error states.

use idledeck_core::client::{ConnectionPhase, ControllerAction};
use idledeck_proto::{ClientMessage, SlotSnapshot, TouchAction, clamp_uv};
use rust_glass::context::Cursor;
use rust_glass::prelude::*;

use crate::state::DeskApp;
use crate::theme::Palette;
use crate::widgets::{BtnVariant, deck_button, grid_columns, hold_stop_button, label_styled, label_wrapped, paint_dot};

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
        ConnectionPhase::Connected { is_simulator, .. } => {
            if is_simulator {
                draw_simulator_banner(app, ui, pal);
                ui.space(10.0);
            }
        }
    }

    draw_toolbar(app, ui, pal);
    ui.space(12.0);
    draw_tiles(app, ui, pal);
}

fn draw_onboarding(app: &mut DeskApp, ui: &mut Ui, pal: Palette) {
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
        label_styled(ui, "Hubungkan HP IdleDeck Android", 20.0, Weight::Bold, pal.text);
        ui.space(6.0);
        label_wrapped(
            ui,
            "Belum ada perangkat HP yang tersimpan. Ikuti 3 langkah di bawah untuk mengontrol 5 slot Roblox langsung dari laptop tanpa scrcpy.",
            12.5,
            Weight::Regular,
            pal.muted,
        );
        ui.space(16.0);

        let steps = [
            ("1", "Aktifkan Remote Server di IdleDeck HP", "Buka tab Performa pada IdleDeck Android, aktifkan Remote Server, lalu catat Alamat IP & PIN 6 digit."),
            ("2", "Pastikan Satu Wi-Fi atau Nyalakan Tailscale", "Untuk kontrol beda jaringan / dari luar rumah, pasang Tailscale gratis di HP dan laptop ini."),
            ("3", "Tambahkan Perangkat di Laptop", "Masukkan IP (mis. 100.64.0.12), port 8765, dan PIN untuk menyambungkan Live Grid."),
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
        let bw = ((rw - 12.0) * 0.5).max(120.0);
        ui.horizontal(|ui| {
            if deck_button(ui, pal, "Tambah Perangkat HP", BtnVariant::Primary, Some(bw), 42.0, Some(Icon::Plus)).clicked {
                app.open_add_device_modal(None);
            }
            ui.space(4.0);
            if deck_button(ui, pal, "Buka Mode Simulator (Offline)", BtnVariant::Secondary, Some(bw), 42.0, None).clicked {
                app.send_action(ControllerAction::EnableSimulator);
            }
        });
    });
}

fn draw_connecting(app: &mut DeskApp, ui: &mut Ui, pal: Palette, target: &str, attempt: u32) {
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
        label_styled(ui, "STATE · MENYAMBUNG", 10.0, Weight::Bold, pal.muted);
        ui.space(6.0);
        label_styled(ui, "Menyambung ke IdleDeck HP", 18.0, Weight::Bold, pal.text);
        ui.space(6.0);
        label_wrapped(
            ui,
            &format!("Target: {target}\nPercobaan #{attempt} · memverifikasi koneksi WebSocket & PIN akses..."),
            12.5,
            Weight::Regular,
            pal.muted,
        );
        ui.space(18.0);
        ui.horizontal(|ui| {
            if deck_button(ui, pal, "Batalkan", BtnVariant::Secondary, Some(120.0), 38.0, None).clicked {
                app.send_action(ControllerAction::Disconnect);
            }
            if deck_button(ui, pal, "Buka Mode Simulator", BtnVariant::Ghost, Some(172.0), 38.0, None).clicked {
                app.send_action(ControllerAction::EnableSimulator);
            }
        });
    });
}

fn draw_error(app: &mut DeskApp, ui: &mut Ui, pal: Palette, target: &str, reason: &str) {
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
        label_styled(ui, "STATE · KONEKSI GAGAL", 10.0, Weight::Bold, pal.danger);
        ui.space(6.0);
        label_styled(ui, "Gagal Terhubung ke HP", 18.0, Weight::Bold, pal.text);
        ui.space(6.0);
        label_wrapped(ui, &format!("Alamat: {target}\nPenyebab: {reason}"), 12.5, Weight::Regular, pal.muted);
        ui.space(12.0);
        label_wrapped(
            ui,
            "• Pastikan Tailscale aktif di HP & laptop (atau di Wi-Fi lokal yang sama)\n• Pastikan Remote Server menyala di tab Performa IdleDeck HP\n• Periksa PIN 6 digit sudah cocok",
            11.5,
            Weight::Regular,
            pal.secondary,
        );
        ui.space(16.0);
        ui.horizontal(|ui| {
            if deck_button(ui, pal, "Coba Sambung Ulang", BtnVariant::Primary, Some(166.0), 38.0, None).clicked
                && let Some(dev) = app.config.active_device().cloned()
            {
                app.send_action(ControllerAction::ConnectDevice(dev));
            }
            if deck_button(ui, pal, "Edit IP / PIN", BtnVariant::Secondary, Some(118.0), 38.0, None).clicked {
                let existing = app.config.active_device().cloned();
                app.open_add_device_modal(existing.as_ref());
            }
            if deck_button(ui, pal, "Mode Simulator", BtnVariant::Ghost, Some(130.0), 38.0, None).clicked {
                app.send_action(ControllerAction::EnableSimulator);
            }
        });
    });
}

fn draw_simulator_banner(app: &mut DeskApp, ui: &mut Ui, pal: Palette) {
    let w = ui.available_width();
    let r = ui.allocate(vec2(w, 42.0));
    ui.painter().fill(r, Corner::Radius(11.0), pal.raised);
    ui.painter().stroke(r, Corner::Radius(11.0), 1.0, pal.border_strong);

    let id = ui.make_id("sim_banner");
    ui.in_rect(id, r.shrink2(vec2(12.0, 5.0)), |ui| {
        ui.horizontal(|ui| {
            let badge = ui.allocate(vec2(84.0, 22.0));
            ui.painter().fill(badge, Corner::Radius(6.0), pal.card);
            ui.painter().stroke(badge, Corner::Radius(6.0), 1.0, pal.border_strong);
            let bl = ui.layout_text("SIMULATOR", &TextStyle::new(10.0).weight(Weight::Bold));
            ui.painter().text_centered(badge, &bl, pal.text, 1.0);

            ui.space(4.0);
            label_styled(
                ui,
                "Pratinjau simulasi lokal (uji UI sebelum disambungkan ke IdleDeck HP).",
                12.0,
                Weight::Regular,
                pal.secondary,
            );
            let gap = (ui.available_width() - 144.0).max(8.0);
            ui.space(gap);
            if deck_button(ui, pal, "Hubungkan HP Asli", BtnVariant::Primary, Some(138.0), 30.0, None).clicked {
                app.open_add_device_modal(None);
            }
        });
    });
}

fn draw_toolbar(app: &mut DeskApp, ui: &mut Ui, pal: Palette) {
    let total = app.engine.slots.len();
    let active = app.engine.active_count();
    let w = ui.available_width();
    let bar = ui.allocate(vec2(w, 40.0));
    let id = ui.make_id("grid_toolbar");

    ui.in_rect(id, bar, |ui| {
        ui.horizontal(|ui| {
            label_styled(ui, "Live Grid", 20.0, Weight::Bold, pal.text);
            ui.space(4.0);
            let summary = if app.is_simulator() {
                format!("·  {active} / {total} simulasi")
            } else {
                format!("·  {active} / {total} aktif")
            };
            label_styled(ui, &summary, 13.0, Weight::Medium, pal.muted);

            let right_w = 108.0 + 84.0 + 110.0 + 120.0 + 82.0 + 82.0 + 84.0 + 6.0 * 8.0;
            let spacer = (ui.available_width() - right_w).max(12.0);
            ui.space(spacer);

            // Exact user-approved toolbar order: Stop Semua (left of Pulih) | Pulih | Reconnect | Kontrol Grid | Perbesar | Join All | Fit All
            if hold_stop_button(ui, pal, &mut app.hold_stop, 108.0, 36.0) {
                app.send_cmd(ClientMessage::StopAll);
            }

            let pulih_var = if app.engine.guard_active { BtnVariant::Success } else { BtnVariant::Secondary };
            let pulih_ic = if app.engine.guard_active { Some(Icon::Check) } else { None };
            if deck_button(ui, pal, "Pulih", pulih_var, Some(84.0), 36.0, pulih_ic).clicked {
                app.open_guard_modal();
            }

            let rec_var = if app.engine.auto_reconnect { BtnVariant::Success } else { BtnVariant::Secondary };
            let rec_ic = if app.engine.auto_reconnect { Some(Icon::Check) } else { None };
            if deck_button(ui, pal, "Reconnect", rec_var, Some(110.0), 36.0, rec_ic).clicked {
                let next = !app.engine.auto_reconnect;
                app.send_cmd(ClientMessage::SetAutoReconnect { enabled: next });
            }

            let ctl_var = if app.config.direct_grid_control { BtnVariant::Success } else { BtnVariant::Secondary };
            let ctl_ic = if app.config.direct_grid_control { Some(Icon::Check) } else { None };
            if deck_button(ui, pal, "Kontrol Grid", ctl_var, Some(120.0), 36.0, ctl_ic).clicked {
                app.config.direct_grid_control = !app.config.direct_grid_control;
                app.save_config(ui.ctx);
                ui.ctx.toast(
                    Some(Icon::Check),
                    if app.config.direct_grid_control {
                        "Kontrol langsung Live Grid aktif (klik & geser tiap layar seperti scrcpy)"
                    } else {
                        "Kontrol langsung Live Grid dimatikan (klik layar untuk Full View)"
                    },
                );
            }

            let zoom_lbl = if app.config.large_tiles { "Ringkas" } else { "Perbesar" };
            if deck_button(ui, pal, zoom_lbl, BtnVariant::Secondary, Some(82.0), 36.0, None).clicked {
                app.config.large_tiles = !app.config.large_tiles;
                app.save_config(ui.ctx);
            }

            if deck_button(ui, pal, "Join All", BtnVariant::Secondary, Some(82.0), 36.0, None).clicked {
                app.send_cmd(ClientMessage::JoinAll);
            }

            let fit_lbl = if app.engine.batch_fitting { "Batal" } else { "Fit All" };
            if deck_button(ui, pal, fit_lbl, BtnVariant::Primary, Some(84.0), 36.0, None).clicked {
                if app.engine.batch_fitting {
                    app.send_cmd(ClientMessage::CancelFitAll);
                } else {
                    app.send_cmd(ClientMessage::FitAll);
                }
            }
        });
    });
}

fn draw_tiles(app: &mut DeskApp, ui: &mut Ui, pal: Palette) {
    let slots = app.engine.slots.clone();
    if slots.is_empty() {
        let w = ui.available_width();
        let box_r = ui.allocate(vec2(w, 160.0));
        ui.painter().fill(box_r, Corner::Radius(14.0), pal.card);
        ui.painter().stroke(box_r, Corner::Radius(14.0), 1.0, pal.border);
        let msg = ui.layout_text("Menunggu daftar slot dari IdleDeck HP...", &TextStyle::new(13.0));
        ui.painter().text_centered(box_r, &msg, pal.muted, 1.0);
        return;
    }

    let avail_w = ui.available_width();
    let cols = grid_columns(avail_w, app.config.large_tiles, slots.len());
    let gap = 14.0;
    let tile_w = ((avail_w - gap * (cols as f32 - 1.0)) / cols as f32).max(220.0);
    let stage_h = (tile_w - 16.0) * 9.0 / 16.0;
    let tile_h = stage_h + 68.0;

    let mut row_idx = 0usize;
    let mut i = 0usize;
    while i < slots.len() {
        let count_in_row = (slots.len() - i).min(cols);
        let row_r = ui.allocate(vec2(avail_w, tile_h));
        // Center bottom row of 2 tiles neatly under 3-column grid (matching IdleDeck Android & FigCraft spec!)
        let used_w = count_in_row as f32 * tile_w + (count_in_row.saturating_sub(1)) as f32 * gap;
        let start_x = row_r.min.x + if count_in_row < cols { (avail_w - used_w) * 0.5 } else { 0.0 };

        for c in 0..count_in_row {
            let slot = &slots[i + c];
            let tr = Rect::from_min_size(
                vec2(start_x + c as f32 * (tile_w + gap), row_r.min.y),
                vec2(tile_w, tile_h),
            );
            draw_single_tile(app, ui, pal, tr, slot);
        }
        i += count_in_row;
        row_idx += 1;
        if i < slots.len() {
            ui.space(gap);
        }
        let _ = row_idx;
    }

    ui.space(10.0);
    let hint_line = if app.config.direct_grid_control {
        "Kontrol Grid aktif: klik & geser langsung di tiap layar seperti scrcpy  ·  Klik kanan = Back  ·  Scroll = Zoom  ·  Klik 2× / Full view untuk layar penuh."
    } else {
        "Ketuk layar untuk Full View  ·  Ketuk nama slot untuk rename  ·  Tahan Stop Semua 1,2 detik untuk hentikan semua sesi."
    };
    label_styled(ui, hint_line, 11.5, Weight::Regular, pal.faint);
}

fn draw_single_tile(app: &mut DeskApp, ui: &mut Ui, pal: Palette, card_r: Rect, slot: &SlotSnapshot) {
    let tile_hovered = ui.ctx.input.pointer.is_some_and(|pt| card_r.contains(pt));
    let hov = ui.ctx.animate_bool(ui.make_id(("tile_hov", slot.slot_id)), tile_hovered, Tuning::new(0.18, 1.0));
    let card_border = pal.border.lerp(pal.border_strong, hov);
    let card_fill = pal.card.lerp(pal.raised, hov * 0.35);
    ui.painter().fill(card_r, Corner::Radius(14.0), card_fill);
    ui.painter().stroke(card_r, Corner::Radius(14.0), 1.0 + hov * 0.35, card_border);

    // 16:9 Stage area (supports direct scrcpy-like touch/drag/scroll when Kontrol Grid is active!)
    let stage_r = Rect::from_min_size(
        card_r.min + vec2(8.0, 8.0),
        vec2(card_r.width() - 16.0, card_r.height() - 68.0),
    );
    let stage_id = ui.make_id(("stage", slot.slot_id));
    let can_direct = app.config.direct_grid_control && slot.on_vd && !slot.container_only;
    let stage_resp = ui.interact(
        stage_id,
        stage_r,
        if can_direct { Sense::Drag } else { Sense::Click },
    );
    if can_direct {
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
            let u = (pos.x - stage_r.min.x) / stage_r.width().max(1.0);
            let v = (pos.y - stage_r.min.y) / stage_r.height().max(1.0);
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
    } else {
        if stage_resp.hovered {
            ui.ctx.cursor = Cursor::Pointer;
        }
        if stage_resp.clicked {
            if slot.on_vd && !slot.container_only {
                app.open_full_view(slot.slot_id);
            } else {
                app.send_cmd(ClientMessage::FitSlot { slot_id: slot.slot_id });
            }
        }
    }

    {
        let mut p = ui.painter();
        p.fill(stage_r, Corner::Radius(10.0), pal.stage);
        if slot.on_vd
            && let Some(tex) = app.textures.get(&slot.slot_id)
        {
            p.image(stage_r, Corner::Radius(10.0), tex.image_id, rect(0.0, 0.0, 1.0, 1.0), Color::WHITE);
        } else {
            let hint = if slot.fitting {
                "Membuka..."
            } else if slot.on_vd {
                "Menghubungkan stream..."
            } else {
                "+  Fit clone"
            };
            let hl = ui.layout_text(hint, &TextStyle::new(12.5).weight(Weight::Medium));
            ui.painter().text_centered(stage_r, &hl, pal.faint, 1.0);
        }
        ui.painter().stroke(stage_r, Corner::Radius(10.0), 1.0, pal.border);
    }

    // Bottom info & action row
    let foot_y = stage_r.max.y + 8.0;
    let btn_group_w = 148.0;
    let title_w = (card_r.width() - btn_group_w - 22.0).max(80.0);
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
        "Belum dibuka".into()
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

    // Buttons: Opsi / Fit clone + Full view
    let btns_r = Rect::from_min_size(vec2(card_r.max.x - btn_group_w - 8.0, foot_y + 4.0), vec2(btn_group_w, 34.0));
    let btns_id = ui.make_id(("tile_btns", slot.slot_id));
    ui.in_rect(btns_id, btns_r, |ui| {
        ui.horizontal(|ui| {
            let fit_lbl = if slot.fitting {
                "..."
            } else if slot.on_vd && !slot.container_only {
                "Opsi"
            } else {
                "Fit clone"
            };
            if deck_button(ui, pal, fit_lbl, BtnVariant::Secondary, Some(64.0), 32.0, None).clicked {
                if slot.on_vd && !slot.container_only {
                    app.open_session_modal(slot);
                } else {
                    app.send_cmd(ClientMessage::FitSlot { slot_id: slot.slot_id });
                }
            }
            let fv_var = if slot.on_vd { BtnVariant::Primary } else { BtnVariant::Ghost };
            ui.add_enabled(slot.on_vd, |ui| {
                if deck_button(ui, pal, "Full view", fv_var, Some(74.0), 32.0, None).clicked {
                    app.open_full_view(slot.slot_id);
                }
            });
        });
    });
}
