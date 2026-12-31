//! Slot & Akun view — clean 5-slot management list matching IdleDeck Android.

use idledeck_proto::ClientMessage;
use rust_glass::prelude::*;

use crate::state::DeskApp;
use crate::theme::Palette;
use crate::widgets::{BtnVariant, deck_button, label_styled, paint_dot};

pub fn draw(app: &mut DeskApp, ui: &mut Ui, pal: Palette) {
    let w = ui.available_width();

    // Header row
    ui.horizontal(|ui| {
        label_styled(ui, "Slot & Akun Roblox", 20.0, Weight::Bold, pal.text);
        let gap = (ui.available_width() - 108.0).max(12.0);
        ui.space(gap);
        if deck_button(ui, pal, "Segarkan", BtnVariant::Secondary, Some(100.0), 34.0, None).clicked {
            app.send_cmd(ClientMessage::RequestStatus);
        }
    });
    ui.space(4.0);
    let sub = if app.is_connected() {
        format!(
            "{} slot terdeteksi di {}  ·  {} sedang berjalan",
            app.engine.slots.len(),
            if app.engine.device_name.is_empty() { "HP" } else { &app.engine.device_name },
            app.engine.active_count()
        )
    } else {
        "Hubungkan HP atau buka Mode Simulator di Live Grid untuk melihat daftar slot.".into()
    };
    label_styled(ui, &sub, 12.5, Weight::Regular, pal.muted);
    ui.space(14.0);

    let slots = app.engine.slots.clone();
    if slots.is_empty() {
        let empty = ui.allocate(vec2(w, 120.0));
        ui.painter().fill(empty, Corner::Radius(14.0), pal.card);
        ui.painter().stroke(empty, Corner::Radius(14.0), 1.0, pal.border);
        let msg = ui.layout_text("Belum ada slot aktif. Sambungkan perangkat HP terlebih dahulu.", &TextStyle::new(13.0));
        ui.painter().text_centered(empty, &msg, pal.muted, 1.0);
        return;
    }

    for (idx, slot) in slots.iter().enumerate() {
        let card = ui.allocate(vec2(w, 114.0));
        ui.painter().fill(card, Corner::Radius(14.0), pal.card);
        ui.painter().stroke(card, Corner::Radius(14.0), 1.0, pal.border);

        let id = ui.make_id(("slot_card", slot.slot_id));
        ui.in_rect(id, card.shrink2(vec2(16.0, 12.0)), |ui| {
            // Top row: Name + Slot #N + Rename + RAM
            ui.horizontal(|ui| {
                label_styled(ui, slot.display_title(), 14.5, Weight::Bold, pal.text);
                ui.space(4.0);
                let tag = ui.allocate(vec2(54.0, 22.0));
                ui.painter().fill(tag, Corner::Radius(6.0), pal.raised);
                ui.painter().stroke(tag, Corner::Radius(6.0), 1.0, pal.border);
                let tl = ui.layout_text(&format!("Slot #{}", idx + 1), &TextStyle::new(10.5).weight(Weight::Semibold));
                ui.painter().text_centered(tag, &tl, pal.secondary, 1.0);

                if deck_button(ui, pal, "Rename", BtnVariant::Ghost, Some(74.0), 24.0, Some(Icon::Pencil)).clicked {
                    app.open_rename_modal(slot);
                }

                let ram_txt = if slot.live { format!("{} MiB", slot.ram_mib()) } else { "—".into() };
                let ram_lay = ui.layout_text(&ram_txt, &TextStyle::new(13.5).weight(Weight::Bold));
                let gap = (ui.available_width() - ram_lay.size.x - 4.0).max(8.0);
                ui.space(gap);
                let rr = ui.allocate(ram_lay.size);
                ui.painter().text(rr.min, &ram_lay, pal.text);
            });

            ui.space(4.0);

            // Middle status line
            ui.horizontal(|ui| {
                let d = ui.allocate(vec2(10.0, 16.0));
                paint_dot(&mut ui.painter(), d.center(), 3.5, if slot.live { pal.success } else { pal.faint });
                let st_txt = if slot.status_text.is_empty() { "Belum dibuka" } else { &slot.status_text };
                label_styled(ui, st_txt, 11.5, Weight::Medium, pal.muted);

                if !slot.last_trim_text.is_empty() {
                    let tl = ui.layout_text(&slot.last_trim_text, &TextStyle::new(11.0));
                    let gap = (ui.available_width() - tl.size.x - 4.0).max(8.0);
                    ui.space(gap);
                    let tr = ui.allocate(tl.size);
                    ui.painter().text(tr.min, &tl, pal.faint);
                }
            });

            ui.space(8.0);

            // Action buttons row
            let bw = ((ui.available_width() - 3.0 * 8.0) / 4.0).max(72.0);
            ui.horizontal(|ui| {
                if deck_button(ui, pal, "Buka", BtnVariant::Secondary, Some(bw), 32.0, None).clicked {
                    app.send_cmd(ClientMessage::ShowSlot { slot_id: slot.slot_id });
                }
                if deck_button(ui, pal, "Hide", BtnVariant::Secondary, Some(bw), 32.0, None).clicked {
                    app.send_cmd(ClientMessage::HideSlot { slot_id: slot.slot_id });
                }
                ui.add_enabled(slot.on_vd, |ui| {
                    let fv = if slot.on_vd { BtnVariant::Primary } else { BtnVariant::Ghost };
                    if deck_button(ui, pal, "Full view", fv, Some(bw), 32.0, None).clicked {
                        app.tab = crate::state::Tab::LiveGrid;
                        app.open_full_view(slot.slot_id);
                    }
                });
                if deck_button(ui, pal, "Stop", BtnVariant::DangerSoft, Some(bw), 32.0, None).clicked {
                    app.send_cmd(ClientMessage::StopSlot { slot_id: slot.slot_id });
                }
            });
        });

        ui.space(10.0);
    }
}
