//! Performance view: FPS Cap, Auto Trim RAM (seconds), HD Stream Quality & Device Activity Log.

use idledeck_core::config::StreamPreset;
use idledeck_proto::ClientMessage;
use rust_glass::prelude::*;

use crate::i18n::tr;
use crate::state::DeskApp;
use crate::theme::Palette;
use crate::widgets::{
    BtnVariant, deck_button, label_styled, label_wrapped, matte_card, segmented_row, two_columns_top,
};

const FPS_PRESETS: [u32; 5] = [10, 15, 20, 30, 60];
const FPS_LABELS: [&str; 5] = ["10", "15", "20", "30", "60"];
const TRIM_PRESETS: [u32; 5] = [0, 10, 30, 60, 300];
const GRID_FPS_PRESETS: [u8; 5] = [2, 5, 10, 15, 30];
const GRID_FPS_LABELS: [&str; 5] = ["2", "5", "10", "15", "30"];
const FOCUS_FPS_PRESETS: [u8; 5] = [5, 10, 15, 30, 60];
const FOCUS_FPS_LABELS: [&str; 5] = ["5", "10", "15", "30", "60"];

pub fn draw(ui: &mut Ui, app: &mut DeskApp, pal: Palette) {
    let lang = app.lang();
    let total_w = ui.available_width().max(380.0);

    label_styled(ui, tr(lang, "Performance", "Performa"), 20.0, Weight::Bold, pal.text);
    label_styled(
        ui,
        tr(
            lang,
            "Configure FPS cap, Auto RAM Trim interval, HD stream quality, and live device activity logs",
            "Atur batas FPS, Auto Trim RAM per detik, kualitas stream HD, dan riwayat aktivitas HP",
        ),
        12.5,
        Weight::Regular,
        pal.muted,
    );
    ui.space(12.0);

    if total_w >= 860.0 {
        two_columns_top(
            ui,
            app,
            total_w,
            0.56,
            16.0,
            |ui, app, lw| draw_left_column(ui, app, pal, lw),
            |ui, app, rw| draw_log_column(ui, app, pal, rw, 500.0),
        );
    } else {
        draw_left_column(ui, app, pal, total_w);
        ui.space(14.0);
        draw_log_column(ui, app, pal, total_w, 300.0);
    }
}

fn draw_left_column(ui: &mut Ui, app: &mut DeskApp, pal: Palette, col_w: f32) {
    let lang = app.lang();

    // 1. FPS Cap
    matte_card(ui, pal, col_w, 14.0, |ui| {
        let iw = ui.available_width();
        ui.horizontal(|ui| {
            label_styled(ui, tr(lang, "FPS Cap", "Batas FPS"), 14.5, Weight::Bold, pal.text);
            ui.space(8.0);
            let badge = format!("{}: {} FPS", tr(lang, "Current", "Saat ini"), app.engine.fps_cap);
            label_styled(ui, &badge, 12.0, Weight::Medium, pal.muted);
        });
        ui.space(6.0);
        let cur_fps = FPS_PRESETS.iter().position(|&v| v == app.engine.fps_cap).unwrap_or(usize::MAX);
        if let Some(i) = segmented_row(ui, pal, &FPS_LABELS, cur_fps, iw.min(400.0), 36.0) {
            let fps = FPS_PRESETS[i];
            app.engine.fps_cap = fps;
            app.fps_input_draft = fps.to_string();
            app.send_cmd(ClientMessage::SetFpsCap { fps });
            ui.ctx.toast(Some(Icon::Check), format!("FPS cap: {fps} FPS"));
        }
        ui.space(8.0);
        ui.horizontal(|ui| {
            ui.add(
                TextEdit::new(&mut app.fps_input_draft)
                    .hint("5..120")
                    .width(100.0)
                    .corner(9.0),
            );
            if deck_button(ui, pal, tr(lang, "Apply FPS", "Terapkan FPS"), BtnVariant::Secondary, None, 36.0, None)
                .clicked
            {
                if let Ok(v) = app.fps_input_draft.trim().parse::<u32>() {
                    let fps = v.clamp(5, 120);
                    app.engine.fps_cap = fps;
                    app.fps_input_draft = fps.to_string();
                    app.send_cmd(ClientMessage::SetFpsCap { fps });
                    ui.ctx.toast(Some(Icon::Check), format!("FPS cap applied: {fps} FPS"));
                } else {
                    ui.ctx.toast(
                        Some(Icon::Warning),
                        tr(lang, "Enter an FPS number between 5 and 120", "Masukkan angka FPS antara 5 sampai 120"),
                    );
                }
            }
        });
    });

    ui.space(12.0);

    // 2. Auto Trim RAM (Seconds)
    let trim_labels = [tr(lang, "Off", "Mati"), "10s", "30s", "1m", "5m"];
    matte_card(ui, pal, col_w, 14.0, |ui| {
        let iw = ui.available_width();
        ui.horizontal(|ui| {
            label_styled(ui, "Auto Trim RAM", 14.5, Weight::Bold, pal.text);
            ui.space(8.0);
            let txt = if app.engine.trim_seconds == 0 {
                tr(lang, "Disabled", "Nonaktif").into()
            } else {
                format!("{} {}s", tr(lang, "Every", "Tiap"), app.engine.trim_seconds)
            };
            label_styled(
                ui,
                &txt,
                12.0,
                Weight::Medium,
                if app.engine.trim_seconds > 0 { pal.success } else { pal.muted },
            );
        });
        ui.space(6.0);
        let cur_trim = TRIM_PRESETS
            .iter()
            .position(|&s| s == app.engine.trim_seconds)
            .unwrap_or(usize::MAX);
        if let Some(i) = segmented_row(ui, pal, &trim_labels, cur_trim, iw.min(400.0), 36.0) {
            let secs = TRIM_PRESETS[i];
            app.engine.trim_seconds = secs;
            app.trim_input_draft = secs.to_string();
            app.send_cmd(ClientMessage::SetTrimSeconds { seconds: secs });
            ui.ctx.toast(
                Some(Icon::Check),
                if secs == 0 {
                    tr(lang, "Auto Trim disabled", "Auto Trim dimatikan").into()
                } else {
                    format!("Auto Trim: {} {secs}s", tr(lang, "every", "tiap"))
                },
            );
        }
        ui.space(8.0);
        ui.horizontal(|ui| {
            ui.add(
                TextEdit::new(&mut app.trim_input_draft)
                    .hint(tr(lang, "Seconds (0..3600)", "Detik (0..3600)"))
                    .width(100.0)
                    .corner(9.0),
            );
            if deck_button(ui, pal, tr(lang, "Set Seconds", "Set Detik"), BtnVariant::Secondary, None, 36.0, None)
                .clicked
            {
                if let Ok(v) = app.trim_input_draft.trim().parse::<u32>() {
                    let secs = v.min(3600);
                    app.engine.trim_seconds = secs;
                    app.trim_input_draft = secs.to_string();
                    app.send_cmd(ClientMessage::SetTrimSeconds { seconds: secs });
                    ui.ctx.toast(Some(Icon::Check), format!("Auto Trim: {secs}s"));
                } else {
                    ui.ctx.toast(
                        Some(Icon::Warning),
                        tr(lang, "Enter a valid number of seconds", "Masukkan jumlah detik yang valid"),
                    );
                }
            }
            let connected = app.is_connected();
            ui.add_enabled(connected, |ui| {
                if deck_button(
                    ui,
                    pal,
                    tr(lang, "Trim Now", "Trim Sekarang"),
                    BtnVariant::Primary,
                    None,
                    36.0,
                    Some(Icon::Flash),
                )
                .clicked
                {
                    app.send_cmd(ClientMessage::TrimAll);
                    ui.ctx.toast(Some(Icon::Check), tr(lang, "RAM Trim sent to all slots", "Perintah Trim RAM dikirim"));
                }
            });
        });
    });

    ui.space(12.0);

    // 3. HD Stream Quality & Live Grid FPS
    matte_card(ui, pal, col_w, 14.0, |ui| {
        let iw = ui.available_width();
        label_styled(
            ui,
            tr(lang, "HD Stream Quality & Live Grid FPS", "Kualitas Stream HD & FPS Live Grid"),
            14.5,
            Weight::Bold,
            pal.text,
        );
        label_wrapped(
            ui,
            tr(
                lang,
                "Set stream resolution and freely choose your preferred FPS for Live Grid, Full View, and Phone Screen.",
                "Atur ketajaman resolusi dan tentukan bebas FPS stream untuk Live Grid, Full View, dan Layar HP.",
            ),
            12.0,
            Weight::Regular,
            pal.muted,
        );
        ui.space(8.0);
        let s_idx = match app.config.stream_preset {
            StreamPreset::Low => 0,
            StreamPreset::Balanced => 1,
            StreamPreset::Smooth => 2,
            StreamPreset::UltraHd => 3,
        };
        if let Some(i) = segmented_row(
            ui,
            pal,
            &[tr(lang, "540p Saver", "540p Hemat"), "720p HD", "1080p FHD", "Ultra HD"],
            s_idx,
            iw.min(500.0),
            36.0,
        ) {
            app.config.stream_preset = match i {
                0 => StreamPreset::Low,
                2 => StreamPreset::Smooth,
                3 => StreamPreset::UltraHd,
                _ => StreamPreset::Balanced,
            };
            app.save_config(ui.ctx);
            app.push_stream_settings();
            ui.ctx.toast(Some(Icon::Check), format!("Stream: {}", app.config.stream_preset.label()));
        }

        // Custom Live Grid FPS (1 - 60 FPS)
        ui.space(12.0);
        ui.horizontal(|ui| {
            label_styled(ui, "Live Grid FPS", 13.0, Weight::Semibold, pal.text);
            ui.space(8.0);
            let badge = format!("{}: {} FPS", tr(lang, "Current", "Saat ini"), app.config.live_grid_fps);
            label_styled(ui, &badge, 11.5, Weight::Medium, pal.muted);
        });
        ui.space(6.0);
        let cur_grid_fps = GRID_FPS_PRESETS
            .iter()
            .position(|&v| v == app.config.live_grid_fps)
            .unwrap_or(usize::MAX);
        if let Some(i) = segmented_row(ui, pal, &GRID_FPS_LABELS, cur_grid_fps, iw.min(400.0), 34.0) {
            let fps = GRID_FPS_PRESETS[i];
            app.config.live_grid_fps = fps;
            app.grid_fps_draft = fps.to_string();
            app.save_config(ui.ctx);
            app.push_stream_settings();
            ui.ctx.toast(Some(Icon::Check), format!("Live Grid FPS: {fps} FPS"));
        }
        ui.space(6.0);
        ui.horizontal(|ui| {
            ui.add(
                TextEdit::new(&mut app.grid_fps_draft)
                    .hint("1..60")
                    .width(96.0)
                    .corner(9.0),
            );
            if deck_button(
                ui,
                pal,
                tr(lang, "Apply Grid FPS", "Terapkan FPS Grid"),
                BtnVariant::Secondary,
                None,
                34.0,
                None,
            )
            .clicked
            {
                if let Ok(v) = app.grid_fps_draft.trim().parse::<u8>() {
                    let fps = v.clamp(1, 60);
                    app.config.live_grid_fps = fps;
                    app.grid_fps_draft = fps.to_string();
                    app.save_config(ui.ctx);
                    app.push_stream_settings();
                    ui.ctx.toast(Some(Icon::Check), format!("Live Grid FPS: {fps} FPS"));
                } else {
                    ui.ctx.toast(
                        Some(Icon::Warning),
                        tr(lang, "Enter a number between 1 and 60", "Masukkan angka antara 1 sampai 60"),
                    );
                }
            }
        });

        // Custom Full View / Phone Screen FPS (1 - 60 FPS)
        ui.space(12.0);
        ui.horizontal(|ui| {
            label_styled(
                ui,
                tr(lang, "Full View / Phone Screen FPS", "FPS Full View / Layar HP"),
                13.0,
                Weight::Semibold,
                pal.text,
            );
            ui.space(8.0);
            let badge = format!("{}: {} FPS", tr(lang, "Current", "Saat ini"), app.config.focus_fps);
            label_styled(ui, &badge, 11.5, Weight::Medium, pal.muted);
        });
        ui.space(6.0);
        let cur_focus_fps = FOCUS_FPS_PRESETS
            .iter()
            .position(|&v| v == app.config.focus_fps)
            .unwrap_or(usize::MAX);
        if let Some(i) = segmented_row(ui, pal, &FOCUS_FPS_LABELS, cur_focus_fps, iw.min(400.0), 34.0) {
            let fps = FOCUS_FPS_PRESETS[i];
            app.config.focus_fps = fps;
            app.focus_fps_draft = fps.to_string();
            app.save_config(ui.ctx);
            app.push_stream_settings();
            ui.ctx.toast(Some(Icon::Check), format!("Full View / Phone FPS: {fps} FPS"));
        }
        ui.space(6.0);
        ui.horizontal(|ui| {
            ui.add(
                TextEdit::new(&mut app.focus_fps_draft)
                    .hint("1..60")
                    .width(96.0)
                    .corner(9.0),
            );
            if deck_button(
                ui,
                pal,
                tr(lang, "Apply Focus FPS", "Terapkan FPS Focus"),
                BtnVariant::Secondary,
                None,
                34.0,
                None,
            )
            .clicked
            {
                if let Ok(v) = app.focus_fps_draft.trim().parse::<u8>() {
                    let fps = v.clamp(1, 60);
                    app.config.focus_fps = fps;
                    app.focus_fps_draft = fps.to_string();
                    app.save_config(ui.ctx);
                    app.push_stream_settings();
                    ui.ctx.toast(Some(Icon::Check), format!("Full View / Phone FPS: {fps} FPS"));
                } else {
                    ui.ctx.toast(
                        Some(Icon::Warning),
                        tr(lang, "Enter a number between 1 and 60", "Masukkan angka antara 1 sampai 60"),
                    );
                }
            }
        });

        ui.space(10.0);
        ui.horizontal(|ui| {
            if deck_button(
                ui,
                pal,
                tr(lang, "Edit Phone Connection", "Edit Koneksi HP"),
                BtnVariant::Secondary,
                None,
                34.0,
                Some(Icon::Wifi),
            )
            .clicked
            {
                let active = app.config.active_device().cloned();
                app.open_add_device_modal(active.as_ref());
            }
        });
    });
}

fn draw_log_column(ui: &mut Ui, app: &mut DeskApp, pal: Palette, col_w: f32, box_h: f32) {
    let lang = app.lang();
    matte_card(ui, pal, col_w, 14.0, |ui| {
        let iw = ui.available_width();
        ui.horizontal(|ui| {
            label_styled(ui, tr(lang, "Device Activity Log", "Riwayat Aktivitas HP"), 14.5, Weight::Bold, pal.text);
            ui.space((iw - 260.0).max(8.0));
            if deck_button(ui, pal, tr(lang, "Copy Log", "Salin Log"), BtnVariant::Secondary, None, 30.0, Some(Icon::Copy))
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
        ui.space(8.0);

        let log_rect = ui.allocate(vec2(iw, box_h));
        ui.painter().fill(log_rect, Corner::Radius(10.0), pal.input);
        ui.painter().stroke(log_rect, Corner::Radius(10.0), 1.0, pal.border);

        let logs = app.engine.history.clone();
        ui.in_rect("perf_log_box", log_rect.shrink(10.0), |ui| {
            ScrollArea::new().id("perf_logs_scroll").height(box_h - 20.0).show(ui, |ui| {
                if logs.is_empty() {
                    label_wrapped(
                        ui,
                        tr(
                            lang,
                            "No activity logs yet. Recovery, Auto-Reconnect, RAM Trim, and Webhook events from your phone appear here live.",
                            "Belum ada catatan aktivitas dari HP. Log Pulih, Reconnect, Trim RAM, dan Webhook akan tampil real-time di sini.",
                        ),
                        12.0,
                        Weight::Regular,
                        pal.faint,
                    );
                } else {
                    let line_w = ui.available_width().max(80.0);
                    let st = TextStyle::new(11.5).mono().wrap(line_w);
                    for line in &logs {
                        let col = if line.contains("fail") || line.contains("gagal") || line.contains("error") {
                            pal.danger
                        } else if line.contains("sent") || line.contains("active") || line.contains("terkirim") || line.contains("selesai") {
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
    });
}
