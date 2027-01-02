//! Live full Android phone screen (Display 0) mirror & remote touch/keyboard control over Tailscale or Wi-Fi.

use idledeck_proto::{ClientMessage, PHONE_SCREEN_SLOT_ID, TouchAction, clamp_uv};
use rust_glass::context::Cursor;
use rust_glass::input::Key;
use rust_glass::prelude::*;

use crate::i18n::tr;
use crate::state::DeskApp;
use crate::theme::Palette;
use crate::widgets::{BtnVariant, deck_button, label_styled, label_wrapped, matte_card, paint_dot, truncate_text};

pub fn draw(app: &mut DeskApp, ui: &mut Ui, pal: Palette) {
    let lang = app.lang();
    let w = ui.available_width();

    if !app.is_connected() {
        matte_card(ui, pal, w, 14.0, |ui| {
            label_styled(
                ui,
                tr(lang, "Live Phone Screen (Remote Display)", "Layar HP Live (Kontrol Jarak Jauh)"),
                18.0,
                Weight::Bold,
                pal.text,
            );
            ui.space(6.0);
            label_styled(
                ui,
                tr(
                    lang,
                    "Connect your Android phone over Tailscale or Wi-Fi to view and control the full phone screen directly without scrcpy or USB.",
                    "Hubungkan HP Android lewat Tailscale atau Wi-Fi untuk melihat dan mengontrol layar HP penuh langsung tanpa scrcpy atau kabel USB.",
                ),
                12.5,
                Weight::Regular,
                pal.muted,
            );
            ui.space(14.0);
            if deck_button(
                ui,
                pal,
                tr(lang, "Add Phone Device", "Tambah Perangkat HP"),
                BtnVariant::Primary,
                Some(180.0),
                36.0,
                Some(Icon::Plus),
            )
            .clicked
            {
                app.open_add_device_modal(None);
            }
        });
        return;
    }

    // Header Row: Device title + live badge + Android hardware nav buttons (responsive wrap on narrow screens)
    let has_tex = app.textures.contains_key(&PHONE_SCREEN_SLOT_ID);
    let meta = if let Some(tex) = app.textures.get(&PHONE_SCREEN_SLOT_ID) {
        let (_, focus_fps, _, quality) = app.config.effective_stream_params();
        format!("{}×{} · Q{} · {} FPS", tex.width, tex.height, quality, focus_fps)
    } else {
        tr(lang, "Display 0 · Connecting...", "Display 0 · Menghubungkan...").into()
    };

    if w >= 740.0 {
        let hdr = ui.allocate(vec2(w, 38.0));
        let hdr_id = ui.make_id("phone_screen_hdr");
        ui.in_rect(hdr_id, hdr, |ui| {
            ui.horizontal(|ui| {
                label_styled(ui, tr(lang, "Phone Screen", "Layar HP"), 18.0, Weight::Bold, pal.text);
                ui.space(6.0);
                let dot_box = ui.allocate(vec2(10.0, 20.0));
                paint_dot(&mut ui.painter(), dot_box.center(), 3.5, if has_tex { pal.success } else { pal.muted });
                let m_st = TextStyle::new(11.5).weight(Weight::Medium);
                let nav_w = 60.0 + 60.0 + 72.0 + 58.0 + 58.0 + 4.0 * 8.0;
                let max_meta_w = (ui.available_width() - nav_w - 16.0).max(40.0);
                let m_txt = truncate_text(ui, &meta, &m_st, max_meta_w);
                label_styled(ui, &m_txt, 11.5, Weight::Medium, pal.muted);

                let spacer = (ui.available_width() - nav_w).max(8.0);
                ui.space(spacer);

                if deck_button(ui, pal, tr(lang, "Back", "Kembali"), BtnVariant::Secondary, Some(64.0), 30.0, None).clicked {
                    app.send_cmd(ClientMessage::SendInput { slot_id: PHONE_SCREEN_SLOT_ID, command: "back".into() });
                }
                if deck_button(ui, pal, tr(lang, "Home", "Beranda"), BtnVariant::Secondary, Some(64.0), 30.0, None).clicked {
                    app.send_cmd(ClientMessage::SendInput { slot_id: PHONE_SCREEN_SLOT_ID, command: "home".into() });
                }
                if deck_button(ui, pal, tr(lang, "Recents", "Terbaru"), BtnVariant::Secondary, Some(72.0), 30.0, None).clicked {
                    app.send_cmd(ClientMessage::SendInput { slot_id: PHONE_SCREEN_SLOT_ID, command: "recents".into() });
                }
                if deck_button(ui, pal, "Notif", BtnVariant::Secondary, Some(58.0), 30.0, None).clicked {
                    app.send_cmd(ClientMessage::SendInput { slot_id: PHONE_SCREEN_SLOT_ID, command: "notif".into() });
                }
                if deck_button(ui, pal, tr(lang, "Wake", "Nyala"), BtnVariant::Secondary, Some(58.0), 30.0, None).clicked {
                    app.send_cmd(ClientMessage::SendInput { slot_id: PHONE_SCREEN_SLOT_ID, command: "wake".into() });
                }
            });
        });
    } else {
        ui.horizontal(|ui| {
            label_styled(ui, tr(lang, "Phone Screen", "Layar HP"), 18.0, Weight::Bold, pal.text);
            ui.space(6.0);
            let dot_box = ui.allocate(vec2(10.0, 20.0));
            paint_dot(&mut ui.painter(), dot_box.center(), 3.5, if has_tex { pal.success } else { pal.muted });
            label_styled(ui, &meta, 11.5, Weight::Medium, pal.muted);
        });
        ui.space(4.0);
        ui.horizontal(|ui| {
            if deck_button(ui, pal, tr(lang, "Back", "Kembali"), BtnVariant::Secondary, Some(64.0), 30.0, None).clicked {
                app.send_cmd(ClientMessage::SendInput { slot_id: PHONE_SCREEN_SLOT_ID, command: "back".into() });
            }
            if deck_button(ui, pal, tr(lang, "Home", "Beranda"), BtnVariant::Secondary, Some(64.0), 30.0, None).clicked {
                app.send_cmd(ClientMessage::SendInput { slot_id: PHONE_SCREEN_SLOT_ID, command: "home".into() });
            }
            if deck_button(ui, pal, tr(lang, "Recents", "Terbaru"), BtnVariant::Secondary, Some(72.0), 30.0, None).clicked {
                app.send_cmd(ClientMessage::SendInput { slot_id: PHONE_SCREEN_SLOT_ID, command: "recents".into() });
            }
            if deck_button(ui, pal, "Notif", BtnVariant::Secondary, Some(58.0), 30.0, None).clicked {
                app.send_cmd(ClientMessage::SendInput { slot_id: PHONE_SCREEN_SLOT_ID, command: "notif".into() });
            }
            if deck_button(ui, pal, tr(lang, "Wake", "Nyala"), BtnVariant::Secondary, Some(58.0), 30.0, None).clicked {
                app.send_cmd(ClientMessage::SendInput { slot_id: PHONE_SCREEN_SLOT_ID, command: "wake".into() });
            }
        });
    }

    ui.space(4.0);

    // Clean top Notes strip (replaces the old floating Click/Drag pill over the screen!)
    let lock_hint = if app.engine.touch_locked {
        tr(lang, " · Physical Touch LOCKED (Anti-Ghost Active)", " · Sentuhan Fisik TERKUNCI (Anti-Ghost Aktif)")
    } else {
        ""
    };
    let note_txt = match app.last_touch_coords {
        Some((x, y)) => format!(
            "{}  ·  Tap ({x}, {y}){lock_hint}",
            tr(
                lang,
                "Notes: Tap or drag directly on screen · Right-click = Back · Scroll = Swipe",
                "Catatan: Tap/geser langsung di layar · Klik kanan = Back · Scroll = Geser",
            )
        ),
        None => format!(
            "{}{lock_hint}",
            tr(
                lang,
                "Notes: Tap or drag directly on screen · Right-click = Back · Scroll = Swipe · Use shortcuts below for quick maintenance",
                "Catatan: Tap/geser langsung di layar · Klik kanan = Back · Scroll = Geser · Gunakan pintasan di bawah untuk akses cepat",
            )
        ),
    };
    label_wrapped(ui, &note_txt, 11.5, Weight::Regular, if app.engine.touch_locked { pal.success } else { pal.muted });

    ui.space(6.0);

    let touch_locked = app.engine.touch_locked;
    let lock_var = if touch_locked { BtnVariant::Success } else { BtnVariant::Secondary };
    let lock_lbl = if touch_locked {
        tr(lang, "Touch Locked", "Layar Terkunci")
    } else {
        tr(lang, "Lock Touch", "Kunci Layar")
    };

    // Quick Maintenance Shortcuts Row (wraps cleanly on narrow windows so nothing clips!)
    let draw_shortcuts = |app: &mut DeskApp, ui: &mut Ui, pal: Palette| {
        if deck_button(ui, pal, lock_lbl, lock_var, Some(118.0), 30.0, Some(Icon::Lock)).clicked {
            app.send_cmd(ClientMessage::SetTouchLock { locked: !touch_locked });
        }
        if deck_button(
            ui,
            pal,
            tr(lang, "Update Roblox (Play Store)", "Update Roblox (Play Store)"),
            BtnVariant::Primary,
            Some(182.0),
            30.0,
            Some(Icon::Download),
        )
        .clicked
        {
            app.send_cmd(ClientMessage::SendInput {
                slot_id: PHONE_SCREEN_SLOT_ID,
                command: "open_play".into(),
            });
        }
        if deck_button(ui, pal, "IdleDeck", BtnVariant::Secondary, Some(78.0), 30.0, None).clicked {
            app.send_cmd(ClientMessage::SendInput {
                slot_id: PHONE_SCREEN_SLOT_ID,
                command: "open_idledeck".into(),
            });
        }
        if deck_button(ui, pal, "Tailscale", BtnVariant::Secondary, Some(78.0), 30.0, None).clicked {
            app.send_cmd(ClientMessage::SendInput {
                slot_id: PHONE_SCREEN_SLOT_ID,
                command: "open_tailscale".into(),
            });
        }
        if deck_button(ui, pal, "Shizuku", BtnVariant::Secondary, Some(74.0), 30.0, None).clicked {
            app.send_cmd(ClientMessage::SendInput {
                slot_id: PHONE_SCREEN_SLOT_ID,
                command: "open_shizuku".into(),
            });
        }
        if deck_button(ui, pal, tr(lang, "Phone Settings", "Setelan HP"), BtnVariant::Secondary, Some(104.0), 30.0, None).clicked {
            app.send_cmd(ClientMessage::SendInput {
                slot_id: PHONE_SCREEN_SLOT_ID,
                command: "open_settings".into(),
            });
        }
    };
    if w >= 690.0 {
        ui.horizontal(|ui| draw_shortcuts(app, ui, pal));
    } else {
        ui.horizontal(|ui| {
            if deck_button(ui, pal, lock_lbl, lock_var, Some(116.0), 30.0, Some(Icon::Lock)).clicked {
                app.send_cmd(ClientMessage::SetTouchLock { locked: !touch_locked });
            }
            if deck_button(
                ui,
                pal,
                tr(lang, "Update Roblox", "Update Roblox"),
                BtnVariant::Primary,
                Some(134.0),
                30.0,
                Some(Icon::Download),
            )
            .clicked
            {
                app.send_cmd(ClientMessage::SendInput { slot_id: PHONE_SCREEN_SLOT_ID, command: "open_play".into() });
            }
            if deck_button(ui, pal, "IdleDeck", BtnVariant::Secondary, Some(76.0), 30.0, None).clicked {
                app.send_cmd(ClientMessage::SendInput { slot_id: PHONE_SCREEN_SLOT_ID, command: "open_idledeck".into() });
            }
        });
        ui.space(4.0);
        ui.horizontal(|ui| {
            if deck_button(ui, pal, "Tailscale", BtnVariant::Secondary, Some(76.0), 30.0, None).clicked {
                app.send_cmd(ClientMessage::SendInput { slot_id: PHONE_SCREEN_SLOT_ID, command: "open_tailscale".into() });
            }
            if deck_button(ui, pal, "Shizuku", BtnVariant::Secondary, Some(74.0), 30.0, None).clicked {
                app.send_cmd(ClientMessage::SendInput { slot_id: PHONE_SCREEN_SLOT_ID, command: "open_shizuku".into() });
            }
            if deck_button(ui, pal, tr(lang, "Phone Settings", "Setelan HP"), BtnVariant::Secondary, Some(108.0), 30.0, None).clicked {
                app.send_cmd(ClientMessage::SendInput { slot_id: PHONE_SCREEN_SLOT_ID, command: "open_settings".into() });
            }
        });
    }

    ui.space(6.0);

    // Dynamic-Aspect Interactive Phone Display Canvas (top-aligned neatly with zero wasted vertical gap)
    let kb_h = 54.0;
    let avail_h = (ui.available_height() - kb_h - 14.0).max(200.0);
    let (frame_w, frame_h) = app
        .textures
        .get(&PHONE_SCREEN_SLOT_ID)
        .map(|t| (t.width.max(1) as f32, t.height.max(1) as f32))
        .unwrap_or((16.0, 9.0));
    let aspect = frame_w / frame_h;
    let (stage_w, stage_h) = if w / aspect <= avail_h {
        (w, w / aspect)
    } else {
        (avail_h * aspect, avail_h)
    };

    let row_r = ui.allocate(vec2(w, avail_h));
    let stage_r = Rect::from_min_size(
        vec2(row_r.min.x + ((w - stage_w) * 0.5).max(0.0), row_r.min.y + ((avail_h - stage_h) * 0.35).max(0.0)),
        vec2(stage_w, stage_h),
    );
    let stage_id = ui.make_id("phone_screen_canvas");
    let resp = ui.interact(stage_id, stage_r, Sense::Drag);

    if resp.held {
        ui.ctx.cursor = Cursor::Grab;
    } else if resp.hovered {
        ui.ctx.cursor = Cursor::Pointer;
    }

    if resp.secondary_clicked {
        app.send_cmd(ClientMessage::SendInput {
            slot_id: PHONE_SCREEN_SLOT_ID,
            command: "back".into(),
        });
    }

    if resp.hovered && ui.ctx.input.scroll.y.abs() > 2.0 {
        let dy: f32 = if ui.ctx.input.scroll.y > 0.0 { 0.24 } else { -0.24 };
        app.send_cmd(ClientMessage::Swipe {
            slot_id: PHONE_SCREEN_SLOT_ID,
            display_id: 0,
            u1: 0.5,
            v1: 0.5,
            u2: 0.5,
            v2: (0.5_f32 + dy).clamp(0.12, 0.88),
            duration_ms: 160,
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
            let px = (cu * frame_w).round() as i32;
            let py = (cv * frame_h).round() as i32;
            app.last_touch_coords = Some((px, py));
            app.send_cmd(ClientMessage::Touch {
                slot_id: PHONE_SCREEN_SLOT_ID,
                display_id: 0,
                action: act,
                u: cu,
                v: cv,
            });
        }
    }

    {
        let mut p = ui.painter();
        p.fill(stage_r, Corner::Radius(12.0), pal.stage);
        if let Some(tex) = app.textures.get(&PHONE_SCREEN_SLOT_ID) {
            p.image(stage_r, Corner::Radius(12.0), tex.image_id, rect(0.0, 0.0, 1.0, 1.0), Color::WHITE);
        } else {
            let msg = ui.layout_text(
                tr(
                    lang,
                    "Waiting for live phone screen (make sure IdleDeck Android v1.0.1+ is installed)...",
                    "Menunggu layar HP live (pastikan IdleDeck Android v1.0.1+ sudah terpasang)...",
                ),
                &TextStyle::new(13.0),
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

    let kb_id = ui.make_id("ps_keyboard_bar");
    let mut text_field_focused = false;
    let enter_hit = app.kb_input_focused && ui.ctx.input.key(Key::Enter);
    let mut kb_field_id = None;
    ui.in_rect(kb_id, kb_r.shrink2(vec2(10.0, 9.0)), |ui| {
        ui.horizontal(|ui| {
            let btns_w = 72.0 + 112.0 + 74.0 + 3.0 * 8.0;
            let field_w = (ui.available_width() - btns_w).max(160.0);
            let field = ui.add(
                TextEdit::new(&mut app.keyboard_input)
                    .hint(tr(
                        lang,
                        "Type text to send to phone and press Enter...",
                        "Ketik teks untuk dikirim ke HP lalu tekan Enter...",
                    ))
                    .width(field_w)
                    .corner(9.0),
            );
            kb_field_id = Some(field.id);
            text_field_focused = field.focused || enter_hit;
            app.kb_input_focused = field.focused;

            if deck_button(ui, pal, tr(lang, "Send", "Kirim"), BtnVariant::Secondary, Some(72.0), 36.0, None).clicked
                && !app.keyboard_input.trim().is_empty()
            {
                let txt = std::mem::take(&mut app.keyboard_input);
                app.send_cmd(ClientMessage::SendInput {
                    slot_id: PHONE_SCREEN_SLOT_ID,
                    command: format!("text:{txt}"),
                });
            }
            if (deck_button(ui, pal, tr(lang, "Send + Enter", "Kirim + Enter"), BtnVariant::Primary, Some(112.0), 36.0, None).clicked || enter_hit)
                && !app.keyboard_input.trim().is_empty()
            {
                let txt = std::mem::take(&mut app.keyboard_input);
                app.send_cmd(ClientMessage::SendInput {
                    slot_id: PHONE_SCREEN_SLOT_ID,
                    command: format!("typeenter:{txt}"),
                });
                if enter_hit
                    && let Some(id) = kb_field_id
                {
                    ui.ctx.set_focus(Some(id));
                    app.kb_input_focused = true;
                }
            }
            if deck_button(ui, pal, tr(lang, "Del", "Hapus"), BtnVariant::Secondary, Some(74.0), 36.0, None).clicked {
                app.send_cmd(ClientMessage::SendInput {
                    slot_id: PHONE_SCREEN_SLOT_ID,
                    command: "key:67".into(),
                });
            }
        });
    });

    if !text_field_focused && !ui.ctx.input.modifiers.command {
        let mapped: Option<&str> = if ui.ctx.input.take_key(Key::Escape) {
            Some("back")
        } else if ui.ctx.input.take_key(Key::Up) {
            Some("key:19")
        } else if ui.ctx.input.take_key(Key::Down) {
            Some("key:20")
        } else if ui.ctx.input.take_key(Key::Left) {
            Some("key:21")
        } else if ui.ctx.input.take_key(Key::Right) {
            Some("key:22")
        } else if ui.ctx.input.take_key(Key::Enter) {
            Some("key:66")
        } else if ui.ctx.input.take_key(Key::Backspace) {
            Some("key:67")
        } else if ui.ctx.input.take_key(Key::Space) {
            Some("key:62")
        } else {
            None
        };
        if let Some(cmd) = mapped {
            app.send_cmd(ClientMessage::SendInput {
                slot_id: PHONE_SCREEN_SLOT_ID,
                command: cmd.into(),
            });
        }
    }
}
