//! Slots & Accounts view — clean slot management list.

use idledeck_proto::ClientMessage;
use rust_glass::prelude::*;

use crate::i18n::tr;
use crate::state::DeskApp;
use crate::theme::Palette;
use crate::widgets::{BtnVariant, deck_button, label_styled, label_wrapped, matte_card, paint_dot, truncate_text};

pub fn draw(app: &mut DeskApp, ui: &mut Ui, pal: Palette) {
    let lang = app.lang();
    let w = ui.available_width();

    ui.horizontal(|ui| {
        label_styled(ui, tr(lang, "Slots & Accounts", "Slot & Akun"), 20.0, Weight::Bold, pal.text);
        let gap = (ui.available_width() - 108.0).max(12.0);
        ui.space(gap);
        if deck_button(ui, pal, tr(lang, "Refresh", "Segarkan"), BtnVariant::Secondary, Some(100.0), 34.0, None).clicked
        {
            app.send_cmd(ClientMessage::RequestStatus);
        }
    });
    ui.space(4.0);
    let sub = if app.is_connected() {
        format!(
            "{} {} {}  ·  {} {}",
            app.engine.slots.len(),
            tr(lang, "slots detected on", "slot terdeteksi di"),
            if app.engine.device_name.is_empty() { "Phone" } else { &app.engine.device_name },
            app.engine.active_count(),
            tr(lang, "running", "sedang berjalan")
        )
    } else {
        tr(
            lang,
            "Connect an IdleDeck Android device to view and manage slots.",
            "Hubungkan perangkat IdleDeck Android untuk melihat dan mengelola slot.",
        )
        .into()
    };
    label_wrapped(ui, &sub, 12.5, Weight::Regular, pal.muted);
    ui.space(12.0);

    let slots = app.engine.slots.clone();
    if slots.is_empty() {
        let empty = ui.allocate(vec2(w, 110.0));
        ui.painter().fill(empty, Corner::Radius(14.0), pal.card);
        ui.painter().stroke(empty, Corner::Radius(14.0), 1.0, pal.border);
        let msg = ui.layout_text(
            tr(lang, "No active slots. Connect a phone first.", "Belum ada slot aktif. Hubungkan HP terlebih dahulu."),
            &TextStyle::new(13.0),
        );
        ui.painter().text_centered(empty, &msg, pal.muted, 1.0);
        return;
    }

    for (idx, slot) in slots.iter().enumerate() {
        matte_card(ui, pal, w, 14.0, |ui| {
            let iw = ui.available_width();
            ui.horizontal(|ui| {
                let ram_txt = if slot.live { format!("{} MiB", slot.ram_mib()) } else { "—".into() };
                let ram_lay = ui.layout_text(&ram_txt, &TextStyle::new(13.5).weight(Weight::Bold));
                let title_st = TextStyle::new(14.5).weight(Weight::Bold);
                let max_title_w = (iw - 54.0 - 94.0 - ram_lay.size.x - 36.0).max(80.0);
                let title_c = truncate_text(ui, slot.display_title(), &title_st, max_title_w);
                label_styled(ui, &title_c, 14.5, Weight::Bold, pal.text);
                ui.space(4.0);
                let tag = ui.allocate(vec2(54.0, 22.0));
                ui.painter().fill(tag, Corner::Radius(6.0), pal.raised);
                ui.painter().stroke(tag, Corner::Radius(6.0), 1.0, pal.border);
                let tl = ui.layout_text(&format!("Slot #{}", idx + 1), &TextStyle::new(10.5).weight(Weight::Semibold));
                ui.painter().text_centered(tag, &tl, pal.secondary, 1.0);

                if deck_button(ui, pal, "Rename", BtnVariant::Ghost, Some(94.0), 24.0, Some(Icon::Pencil)).clicked {
                    app.open_rename_modal(slot);
                }

                let gap = (ui.available_width() - ram_lay.size.x - 4.0).max(8.0);
                ui.space(gap);
                let rr = ui.allocate(ram_lay.size);
                ui.painter().text(vec2(rr.min.x.round(), rr.min.y.round()), &ram_lay, pal.text);
            });

            ui.space(4.0);

            ui.horizontal(|ui| {
                let d = ui.allocate(vec2(10.0, 16.0));
                paint_dot(&mut ui.painter(), d.center(), 3.5, if slot.live { pal.success } else { pal.faint });
                let st_txt = match slot.status_text.trim() {
                    "" | "Belum dibuka" => tr(lang, "Stopped", "Belum dibuka"),
                    "Latar belakang" => tr(lang, "Background", "Latar belakang"),
                    "Membuka…" | "Membuka..." => tr(lang, "Launching...", "Membuka…"),
                    other => other,
                };
                let trim_shown = match slot.last_trim_text.trim() {
                    "" => "",
                    "Belum diukur" => tr(lang, "Not measured", "Belum diukur"),
                    other => other,
                };
                let trim_lay = if !trim_shown.is_empty() {
                    Some(ui.layout_text(trim_shown, &TextStyle::new(11.0)))
                } else {
                    None
                };
                let trim_w = trim_lay.as_ref().map(|l| l.size.x + 12.0).unwrap_or(0.0);
                let st_style = TextStyle::new(11.5).weight(Weight::Medium);
                let st_c = truncate_text(ui, st_txt, &st_style, (iw - trim_w - 24.0).max(60.0));
                label_styled(ui, &st_c, 11.5, Weight::Medium, pal.muted);

                if let Some(tl) = trim_lay {
                    let gap = (ui.available_width() - tl.size.x - 4.0).max(8.0);
                    ui.space(gap);
                    let tr_r = ui.allocate(tl.size);
                    ui.painter().text(vec2(tr_r.min.x.round(), tr_r.min.y.round()), &tl, pal.faint);
                }
            });

            ui.space(8.0);

            if iw >= 360.0 {
                let bw = ((iw - 3.0 * 8.0) / 4.0).floor().max(64.0);
                ui.horizontal(|ui| {
                    if deck_button(ui, pal, tr(lang, "Open", "Buka"), BtnVariant::Secondary, Some(bw), 32.0, None).clicked
                    {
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
            } else {
                let bw = ((iw - 8.0) * 0.5).floor().max(64.0);
                ui.horizontal(|ui| {
                    if deck_button(ui, pal, tr(lang, "Open", "Buka"), BtnVariant::Secondary, Some(bw), 32.0, None).clicked
                    {
                        app.send_cmd(ClientMessage::ShowSlot { slot_id: slot.slot_id });
                    }
                    if deck_button(ui, pal, "Hide", BtnVariant::Secondary, Some(bw), 32.0, None).clicked {
                        app.send_cmd(ClientMessage::HideSlot { slot_id: slot.slot_id });
                    }
                });
                ui.space(6.0);
                ui.horizontal(|ui| {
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
            }
        });

        ui.space(10.0);
    }
}
