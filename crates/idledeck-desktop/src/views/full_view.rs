//! Interactive Full View stage with direct mouse-to-touch forwarding and keyboard input bar.

use idledeck_proto::{ClientMessage, TouchAction, clamp_uv};
use rust_glass::context::Cursor;
use rust_glass::input::Key;
use rust_glass::prelude::*;

use crate::i18n::tr;
use crate::state::DeskApp;
use crate::theme::Palette;
use crate::widgets::{BtnVariant, deck_button, label_styled, label_wrapped, paint_dot, truncate_text};

pub fn draw(app: &mut DeskApp, ui: &mut Ui, pal: Palette, slot_id: i32) {
    let lang = app.lang();
    let Some(slot) = app.engine.slots.iter().find(|s| s.slot_id == slot_id).cloned() else {
        app.close_full_view();
        return;
    };

    let w = ui.available_width();

    // Header Control Bar (responsive wrap on narrow screens + clean top note instead of overlay pill!)
    let (_, focus_fps, max_w, quality) = app.config.effective_stream_params();
    let meta = format!(
        "Display #{} · {}p Q{} · {} FPS · {} MiB",
        slot.display_id,
        (max_w as u32 * 9) / 16,
        quality,
        focus_fps,
        slot.ram_mib()
    );
    let draw_fv_btns = |app: &mut DeskApp, ui: &mut Ui, pal: Palette| {
        if deck_button(ui, pal, tr(lang, "Friends", "Teman"), BtnVariant::Secondary, Some(68.0), 32.0, None).clicked {
            app.send_cmd(ClientMessage::SendInput { slot_id, command: "tap:160,7".into() });
        }
        if deck_button(ui, pal, "Game", BtnVariant::Secondary, Some(62.0), 32.0, None).clicked {
            app.send_cmd(ClientMessage::SendInput { slot_id, command: "home".into() });
        }
        if deck_button(ui, pal, tr(lang, "Back", "Kembali"), BtnVariant::Secondary, Some(66.0), 32.0, None).clicked {
            app.send_cmd(ClientMessage::SendInput { slot_id, command: "key:4".into() });
        }
        if deck_button(ui, pal, "<", BtnVariant::Secondary, Some(34.0), 32.0, None).clicked {
            step_focused_slot(app, -1);
        }
        if deck_button(ui, pal, ">", BtnVariant::Secondary, Some(34.0), 32.0, None).clicked {
            step_focused_slot(app, 1);
        }
        if deck_button(ui, pal, tr(lang, "Close · Esc", "Tutup · Esc"), BtnVariant::Primary, Some(98.0), 32.0, None).clicked {
            app.close_full_view();
        }
    };

    if w >= 860.0 {
        let hdr = ui.allocate(vec2(w, 38.0));
        let hdr_id = ui.make_id("full_view_hdr");
        ui.in_rect(hdr_id, hdr, |ui| {
            ui.horizontal(|ui| {
                let ctrl_w = 68.0 + 62.0 + 62.0 + 34.0 + 34.0 + 98.0 + 5.0 * 8.0;
                let t_st = TextStyle::new(17.5).weight(Weight::Bold);
                let title_c = truncate_text(ui, slot.display_title(), &t_st, ((w - ctrl_w) * 0.48).max(80.0));
                label_styled(ui, &title_c, 17.5, Weight::Bold, pal.text);
                ui.space(6.0);
                let dot_box = ui.allocate(vec2(10.0, 20.0));
                paint_dot(&mut ui.painter(), dot_box.center(), 3.5, if slot.live { pal.success } else { pal.faint });
                let m_st = TextStyle::new(11.5).weight(Weight::Medium);
                let rem_w = (ui.available_width() - ctrl_w - 16.0).max(40.0);
                let meta_c = truncate_text(ui, &meta, &m_st, rem_w);
                label_styled(ui, &meta_c, 11.5, Weight::Medium, pal.muted);

                let spacer = (ui.available_width() - ctrl_w).max(8.0);
                ui.space(spacer);
                draw_fv_btns(app, ui, pal);
            });
        });
    } else {
        ui.horizontal(|ui| {
            let t_st = TextStyle::new(17.0).weight(Weight::Bold);
            let title_c = truncate_text(ui, slot.display_title(), &t_st, (w * 0.52).max(100.0));
            label_styled(ui, &title_c, 17.0, Weight::Bold, pal.text);
            ui.space(6.0);
            let dot_box = ui.allocate(vec2(10.0, 20.0));
            paint_dot(&mut ui.painter(), dot_box.center(), 3.5, if slot.live { pal.success } else { pal.faint });
            let m_st = TextStyle::new(11.5).weight(Weight::Medium);
            let meta_c = truncate_text(ui, &meta, &m_st, (ui.available_width() - 12.0).max(40.0));
            label_styled(ui, &meta_c, 11.5, Weight::Medium, pal.muted);
        });
        ui.space(4.0);
        ui.horizontal(|ui| draw_fv_btns(app, ui, pal));
    }

    ui.space(4.0);
    let fv_note = match app.last_touch_coords {
        Some((x, y)) => format!(
            "{}  ·  Touch ({x}, {y})",
            tr(lang, "Notes: Right-click = Back · Scroll = Zoom · WASD / Space", "Catatan: Klik kanan = Back · Scroll = Zoom · WASD / Space")
        ),
        None => tr(
            lang,
            "Notes: Click/drag directly to control · Right-click = Back · Scroll = Zoom · WASD / Space",
            "Catatan: Klik/geser langsung untuk kontrol · Klik kanan = Back · Scroll = Zoom · WASD / Space",
        )
        .into(),
    };
    label_wrapped(ui, &fv_note, 11.0, Weight::Regular, pal.muted);

    ui.space(6.0);

    // 16:9 Interactive Touch Canvas (never pushes bottom keyboard bar off-screen!)
    let kb_h = 52.0;
    let avail_h = (ui.available_height() - kb_h - 12.0).max(120.0);
    let max_w = w;
    let (stage_w, stage_h) = if max_w * 9.0 / 16.0 <= avail_h {
        (max_w, max_w * 9.0 / 16.0)
    } else {
        (avail_h * 16.0 / 9.0, avail_h)
    };

    let row_r = ui.allocate(vec2(w, avail_h));
    let stage_r = Rect::from_center_size(row_r.center(), vec2(stage_w, stage_h));
    let stage_id = ui.make_id(("fv_canvas", slot_id));
    let resp = ui.interact(stage_id, stage_r, Sense::Drag);

    if resp.held {
        ui.ctx.cursor = Cursor::Grab;
    } else if resp.hovered {
        ui.ctx.cursor = Cursor::Pointer;
    }

    if resp.secondary_clicked {
        app.send_cmd(ClientMessage::SendInput {
            slot_id,
            command: "key:4".into(),
        });
    }

    if resp.hovered && ui.ctx.input.scroll.y.abs() > 2.0 {
        let dy: f32 = if ui.ctx.input.scroll.y > 0.0 { 0.18 } else { -0.18 };
        app.send_cmd(ClientMessage::Swipe {
            slot_id,
            display_id: slot.display_id,
            u1: 0.5,
            v1: 0.5,
            u2: 0.5,
            v2: (0.5_f32 + dy).clamp(0.1, 0.9),
            duration_ms: 140,
        });
    }

    if let Some(pos) = resp.pointer {
        let u = (pos.x - stage_r.min.x) / stage_r.width().max(1.0);
        let v = (pos.y - stage_r.min.y) / stage_r.height().max(1.0);
        let (cu, cv) = clamp_uv(u, v);

        let action = if resp.pressed {
            Some(TouchAction::Down)
        } else if resp.released {
            Some(TouchAction::Up)
        } else if resp.held && (resp.delta.x.abs() > 0.5 || resp.delta.y.abs() > 0.5) {
            Some(TouchAction::Move)
        } else {
            None
        };

        if let Some(act) = action {
            let px = (cu * slot.frame_w.max(640) as f32).round() as i32;
            let py = (cv * slot.frame_h.max(360) as f32).round() as i32;
            app.last_touch_coords = Some((px, py));
            app.send_cmd(ClientMessage::Touch {
                slot_id,
                display_id: slot.display_id,
                action: act,
                u: cu,
                v: cv,
            });
        }
    }

    {
        let mut p = ui.painter();
        p.fill(stage_r, Corner::Radius(12.0), pal.stage);
        if let Some(tex) = app.textures.get(&slot_id) {
            p.image(stage_r, Corner::Radius(12.0), tex.image_id, rect(0.0, 0.0, 1.0, 1.0), Color::WHITE);
        } else {
            let msg = ui.layout_text(
                tr(lang, "Waiting for live stream from phone...", "Menunggu stream layar dari HP..."),
                &TextStyle::new(13.5),
            );
            ui.painter().text_centered(stage_r, &msg, pal.muted, 1.0);
        }
        ui.painter().stroke(stage_r, Corner::Radius(12.0), 1.0, pal.border_strong);
    }

    ui.space(10.0);

    // Bottom Keyboard Input Strip
    let kb_r = ui.allocate(vec2(w, kb_h));
    ui.painter().fill(kb_r, Corner::Radius(12.0), pal.card);
    ui.painter().stroke(kb_r, Corner::Radius(12.0), 1.0, pal.border);

    let kb_id = ui.make_id("fv_keyboard_bar");
    let mut text_field_focused = false;
    // Detect Enter BEFORE single-line TextEdit consumes Key::Enter and clears focus
    let enter_hit = app.kb_input_focused && ui.ctx.input.key(Key::Enter);
    let mut kb_field_id = None;
    ui.in_rect(kb_id, kb_r.shrink2(vec2(10.0, 8.0)), |ui| {
        ui.horizontal(|ui| {
            let narrow = w < 600.0;
            let b1 = if narrow { 54.0 } else { 72.0 };
            let b2 = if narrow { 74.0 } else { 112.0 };
            let b3 = if narrow { 54.0 } else { 70.0 };
            let b4 = if narrow { 48.0 } else { 74.0 };
            let btns_w = b1 + b2 + b3 + b4 + 4.0 * 8.0;
            let field_w = (ui.available_width() - btns_w).max(80.0);
            let field = ui.add(
                TextEdit::new(&mut app.keyboard_input)
                    .hint(tr(
                        lang,
                        "Type text or username and press Enter...",
                        "Ketik teks atau username lalu tekan Enter...",
                    ))
                    .width(field_w)
                    .corner(9.0),
            );
            kb_field_id = Some(field.id);
            text_field_focused = field.focused || enter_hit;
            app.kb_input_focused = field.focused;

            if deck_button(ui, pal, tr(lang, "Send", "Kirim"), BtnVariant::Secondary, Some(b1), 34.0, None).clicked
                && !app.keyboard_input.trim().is_empty()
            {
                let txt = std::mem::take(&mut app.keyboard_input);
                app.send_cmd(ClientMessage::SendInput { slot_id, command: format!("text:{txt}") });
            }
            let enter_lbl = if narrow { "Enter" } else { tr(lang, "Send + Enter", "Kirim + Enter") };
            if (deck_button(ui, pal, enter_lbl, BtnVariant::Primary, Some(b2), 34.0, None).clicked || enter_hit)
                && !app.keyboard_input.trim().is_empty()
            {
                let txt = std::mem::take(&mut app.keyboard_input);
                app.send_cmd(ClientMessage::SendInput { slot_id, command: format!("typeenter:{txt}") });
                if enter_hit
                    && let Some(id) = kb_field_id
                {
                    ui.ctx.set_focus(Some(id));
                    app.kb_input_focused = true;
                }
            }
            if deck_button(ui, pal, "Space", BtnVariant::Secondary, Some(b3), 34.0, None).clicked {
                app.send_cmd(ClientMessage::SendInput { slot_id, command: "key:62".into() });
            }
            if deck_button(ui, pal, tr(lang, "Del", "Hapus"), BtnVariant::Secondary, Some(b4), 34.0, None).clicked {
                app.send_cmd(ClientMessage::SendInput { slot_id, command: "key:67".into() });
            }
        });
    });

    // Direct scrcpy-style physical keyboard forwarding when the text input bar is NOT focused
    if !text_field_focused && !ui.ctx.input.modifiers.command {
        let mapped: Option<&str> = if ui.ctx.input.take_key(Key::Space) {
            Some("key:62")
        } else if ui.ctx.input.take_key(Key::Up) {
            Some("key:19")
        } else if ui.ctx.input.take_key(Key::Down) {
            Some("key:20")
        } else if ui.ctx.input.take_key(Key::Left) {
            Some("key:21")
        } else if ui.ctx.input.take_key(Key::Right) {
            Some("key:22")
        } else if ui.ctx.input.take_key(Key::Char('w')) {
            Some("key:51")
        } else if ui.ctx.input.take_key(Key::Char('a')) {
            Some("key:29")
        } else if ui.ctx.input.take_key(Key::Char('s')) {
            Some("key:47")
        } else if ui.ctx.input.take_key(Key::Char('d')) {
            Some("key:32")
        } else if ui.ctx.input.take_key(Key::Enter) {
            Some("key:66")
        } else if ui.ctx.input.take_key(Key::Backspace) {
            Some("key:67")
        } else {
            None
        };
        if let Some(cmd) = mapped {
            app.send_cmd(ClientMessage::SendInput {
                slot_id,
                command: cmd.into(),
            });
        }
    }
}

fn step_focused_slot(app: &mut DeskApp, delta: isize) {
    let active_ids: Vec<i32> = app
        .engine
        .slots
        .iter()
        .filter(|s| s.on_vd)
        .map(|s| s.slot_id)
        .collect();
    if active_ids.len() < 2 {
        return;
    }
    if let Some(cur) = app.focused_slot
        && let Some(pos) = active_ids.iter().position(|&id| id == cur)
    {
        let next = (pos as isize + delta).rem_euclid(active_ids.len() as isize) as usize;
        app.open_full_view(active_ids[next]);
    }
}
