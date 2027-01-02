//! Automation view: Anti-AFK (Jump / Safe Tap Center) & Discord Webhook HD settings.

use idledeck_proto::{AfkMode, ClientMessage};
use rust_glass::prelude::*;

use crate::i18n::tr;
use crate::state::DeskApp;
use crate::theme::Palette;
use crate::widgets::{BtnVariant, deck_button, label_styled, label_wrapped, matte_card, paint_dot, segmented_row};

const AFK_INTERVALS: [u32; 5] = [0, 3, 5, 10, 15];
const WEBHOOK_INTERVALS: [u32; 4] = [0, 1, 5, 10];

pub fn draw(ui: &mut Ui, app: &mut DeskApp, pal: Palette) {
    let lang = app.lang();
    let content_w = ui.available_width().min(920.0).max(240.0);

    label_styled(ui, tr(lang, "Automation", "Otomasi"), 20.0, Weight::Bold, pal.text);
    label_styled(
        ui,
        tr(
            lang,
            "Automatic Anti-AFK actions & Discord Webhook HD status reports",
            "Anti-AFK otomatis & laporan Discord Webhook HD (status slot, suhu CPU/Baterai, screenshot PNG)",
        ),
        12.5,
        Weight::Regular,
        pal.muted,
    );
    ui.space(12.0);

    if !app.is_connected() {
        let banner = ui.allocate(vec2(content_w, 44.0));
        ui.painter().fill(banner, Corner::Radius(10.0), pal.card);
        ui.painter().stroke(banner, Corner::Radius(10.0), 1.0, pal.border);
        let msg = tr(
            lang,
            "Not connected to a phone — connect a device to apply automation settings.",
            "Belum terhubung ke HP — hubungkan perangkat agar pengaturan dikirim ke engine.",
        );
        let st = TextStyle::new(12.0).weight(Weight::Medium);
        let l = ui.layout_text(msg, &st);
        ui.painter().text(
            vec2(banner.min.x + 14.0, banner.center().y - l.size.y * 0.5),
            &l,
            pal.muted,
        );
        ui.space(12.0);
    }

    let off_lbl = tr(lang, "Off", "Mati");
    let afk_labels = [off_lbl, "3m", "5m", "10m", "15m"];
    let wh_labels = [off_lbl, "1m", "5m", "10m"];

    // Card 1: Anti-AFK
    matte_card(ui, pal, content_w, 14.0, |ui| {
        let inner_w = ui.available_width();
        ui.horizontal(|ui| {
            label_styled(ui, "Anti-AFK", 15.0, Weight::Bold, pal.text);
            ui.space(10.0);
            let active = app.engine.afk_minutes > 0;
            let status_txt = if active {
                format!(
                    "{} · {} {}m",
                    tr(lang, "Active", "Aktif"),
                    tr(lang, "every", "tiap"),
                    app.engine.afk_minutes
                )
            } else {
                tr(lang, "Disabled", "Nonaktif").into()
            };
            label_styled(
                ui,
                &status_txt,
                12.0,
                Weight::Medium,
                if active { pal.success } else { pal.muted },
            );
        });
        label_wrapped(
            ui,
            tr(
                lang,
                "Prevents idle 20-minute disconnect across all active game slots.",
                "Mencegah disconnect idle 20 menit di seluruh slot yang sedang aktif.",
            ),
            12.0,
            Weight::Regular,
            pal.muted,
        );
        ui.space(10.0);

        label_styled(ui, tr(lang, "Interval", "Interval Gerakan"), 12.0, Weight::Semibold, pal.secondary);
        ui.space(4.0);
        let cur_idx = AFK_INTERVALS
            .iter()
            .position(|&m| m == app.engine.afk_minutes)
            .unwrap_or(0);
        if let Some(picked) = segmented_row(ui, pal, &afk_labels, cur_idx, inner_w.min(460.0), 38.0) {
            let mins = AFK_INTERVALS[picked];
            app.engine.afk_minutes = mins;
            app.send_cmd(ClientMessage::SetAntiAfk {
                minutes: mins,
                mode: app.engine.afk_mode,
            });
            let note = if mins == 0 {
                tr(lang, "Anti-AFK disabled", "Anti-AFK dimatikan").into()
            } else {
                format!("Anti-AFK: {} {mins}m", tr(lang, "every", "tiap"))
            };
            ui.ctx.toast(Some(Icon::Check), note);
        }

        ui.space(10.0);
        label_styled(ui, tr(lang, "Action Mode", "Metode Aksi"), 12.0, Weight::Semibold, pal.secondary);
        ui.space(4.0);
        let mode_idx = match app.engine.afk_mode {
            AfkMode::Jump => 0,
            AfkMode::SafeTap => 1,
        };
        let modes = [
            tr(lang, "Jump (Space)", "Loncat (Space)"),
            tr(lang, "Safe Tap (Center)", "Tap Aman (Tengah)"),
        ];
        if let Some(picked) = segmented_row(ui, pal, &modes, mode_idx, inner_w.min(460.0), 38.0) {
            let mode = if picked == 0 { AfkMode::Jump } else { AfkMode::SafeTap };
            app.engine.afk_mode = mode;
            app.send_cmd(ClientMessage::SetAntiAfk {
                minutes: app.engine.afk_minutes,
                mode,
            });
            ui.ctx.toast(Some(Icon::Check), modes[picked]);
        }

        ui.space(10.0);
        ui.horizontal(|ui| {
            let connected = app.is_connected();
            ui.add_enabled(connected, |ui| {
                if deck_button(
                    ui,
                    pal,
                    tr(lang, "Test Anti-AFK Now", "Tes Anti-AFK Sekarang"),
                    BtnVariant::Secondary,
                    None,
                    34.0,
                    Some(Icon::Play),
                )
                .clicked
                {
                    app.send_cmd(ClientMessage::AntiAfkNow);
                    ui.ctx.toast(Some(Icon::Check), tr(lang, "Anti-AFK test sent", "Sinyal tes Anti-AFK dikirim"));
                }
            });
        });
    });

    ui.space(14.0);

    // Card 2: Discord Webhook HD
    matte_card(ui, pal, content_w, 14.0, |ui| {
        let inner_w = ui.available_width();
        label_styled(ui, "Discord Webhook (HD Screenshot)", 15.0, Weight::Bold, pal.text);
        label_wrapped(
            ui,
            tr(
                lang,
                "Sends lossless HD PNG screenshots, slot status, RAM, and CPU/Battery temperatures to Discord.",
                "Mengirim tangkapan layar PNG lossless HD, status slot, RAM, serta suhu CPU & Baterai HP secara berkala.",
            ),
            12.0,
            Weight::Regular,
            pal.muted,
        );
        ui.space(10.0);

        label_styled(ui, tr(lang, "Discord Webhook URL", "URL Webhook Discord"), 12.0, Weight::Semibold, pal.secondary);
        ui.space(4.0);
        let enter_wh = ui
            .add(
                TextEdit::new(&mut app.webhook_url_draft)
                    .hint("https://discord.com/api/webhooks/...")
                    .width(inner_w)
                    .corner(10.0),
            )
            .submitted;

        ui.space(10.0);
        label_styled(ui, tr(lang, "Report Interval", "Interval Pengiriman"), 12.0, Weight::Semibold, pal.secondary);
        ui.space(4.0);
        let cur_wh_idx = WEBHOOK_INTERVALS
            .iter()
            .position(|&m| m == app.engine.webhook_minutes)
            .unwrap_or(0);
        if let Some(picked) = segmented_row(ui, pal, &wh_labels, cur_wh_idx, inner_w.min(420.0), 38.0) {
            let mins = WEBHOOK_INTERVALS[picked];
            app.engine.webhook_minutes = mins;
            app.send_cmd(ClientMessage::SetWebhook {
                url: app.webhook_url_draft.trim().to_string(),
                minutes: mins,
            });
            ui.ctx.toast(
                Some(Icon::Check),
                if mins == 0 {
                    tr(lang, "Scheduled webhook disabled", "Webhook berkala dimatikan").into()
                } else {
                    format!("Webhook: {} {mins}m", tr(lang, "every", "tiap"))
                },
            );
        }

        ui.space(12.0);
        ui.horizontal(|ui| {
            let connected = app.is_connected();
            ui.add_enabled(connected, |ui| {
                if (connected && enter_wh)
                    || deck_button(
                        ui,
                        pal,
                        tr(lang, "Save & Send HD Test", "Simpan & Tes Kirim HD"),
                        BtnVariant::Primary,
                        None,
                        36.0,
                        Some(Icon::Check),
                    )
                    .clicked
                {
                    let url = app.webhook_url_draft.trim().to_string();
                    if url.is_empty() {
                        ui.ctx.toast(
                            Some(Icon::Warning),
                            tr(lang, "Enter a Discord Webhook URL first", "Isi URL Discord Webhook terlebih dahulu"),
                        );
                    } else {
                        app.engine.webhook_url = url.clone();
                        app.send_cmd(ClientMessage::SetWebhook {
                            url: url.clone(),
                            minutes: app.engine.webhook_minutes,
                        });
                        app.send_cmd(ClientMessage::TestWebhook { url });
                        ui.ctx.toast(
                            Some(Icon::Info),
                            tr(lang, "Sending HD screenshot test to Discord...", "Mengirim tes screenshot HD ke Discord..."),
                        );
                    }
                }
                if deck_button(ui, pal, tr(lang, "Save URL", "Simpan URL"), BtnVariant::Secondary, None, 36.0, None).clicked
                {
                    let url = app.webhook_url_draft.trim().to_string();
                    app.engine.webhook_url = url.clone();
                    app.send_cmd(ClientMessage::SetWebhook {
                        url,
                        minutes: app.engine.webhook_minutes,
                    });
                    ui.ctx.toast(Some(Icon::Check), tr(lang, "Webhook settings saved", "Pengaturan Webhook disimpan"));
                }
            });
        });

        ui.space(8.0);
        let st_row = ui.allocate(vec2(inner_w, 20.0));
        let st_low = app.engine.webhook_status.to_lowercase();
        let ok = st_low.contains("sent") || st_low.contains("active") || st_low.contains("terkirim") || st_low.contains("aktif");
        let dot_col = if ok { pal.success } else { pal.faint };
        paint_dot(&mut ui.painter(), vec2(st_row.min.x + 5.0, st_row.center().y), 4.0, dot_col);
        let shown = if app.engine.webhook_status.is_empty() {
            tr(lang, "No webhook sent yet", "Belum ada webhook terkirim")
        } else {
            &app.engine.webhook_status
        };
        let st = TextStyle::new(11.5).weight(Weight::Medium);
        let l = ui.layout_text(shown, &st);
        ui.painter().text(
            vec2(st_row.min.x + 15.0, st_row.center().y - l.size.y * 0.5),
            &l,
            pal.muted,
        );
    });
}
