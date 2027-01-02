//! Performance view: FPS Cap, Auto Trim RAM (seconds), HD Stream Quality & Device Activity Log.

use idledeck_core::config::StreamPreset;
use idledeck_proto::ClientMessage;
use rust_glass::prelude::*;

use crate::i18n::tr;
use crate::state::DeskApp;
use crate::theme::Palette;
use crate::widgets::{
    BtnVariant, deck_button, label_styled, label_wrapped, matte_card, segmented_row, truncate_text, two_columns_top,
};

const TRIM_PRESETS: [u32; 5] = [0, 10, 30, 60, 300];
const GRID_FPS_PRESETS: [u8; 5] = [2, 5, 10, 15, 30];
const GRID_FPS_LABELS: [&str; 5] = ["2", "5", "10", "15", "30"];
const FOCUS_FPS_PRESETS: [u8; 5] = [5, 10, 15, 30, 60];
const FOCUS_FPS_LABELS: [&str; 5] = ["5", "10", "15", "30", "60"];

pub fn draw(ui: &mut Ui, app: &mut DeskApp, pal: Palette) {
    let lang = app.lang();
    let total_w = ui.available_width().max(260.0);

    label_styled(ui, tr(lang, "Performance", "Performa"), 20.0, Weight::Bold, pal.text);
    label_wrapped(
        ui,
        tr(
            lang,
            "Configure Auto RAM Trim interval, HD stream quality, Live Grid FPS, and live device activity logs",
            "Atur Auto Trim RAM per detik, kualitas stream HD, FPS Live Grid, dan riwayat aktivitas HP",
        ),
        12.5,
        Weight::Regular,
        pal.muted,
    );
    ui.space(10.0);

    // Live Hardware Telemetry Strip (Processor Temp + Usage %, RAM Used / Available, Recommended DPI)
    draw_telemetry_strip(ui, app, pal, total_w);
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

fn draw_telemetry_strip(ui: &mut Ui, app: &DeskApp, pal: Palette, total_w: f32) {
    let lang = app.lang();
    let connected = app.is_connected();

    let cpu_val = if connected {
        let t = app.engine.cpu_temp_c.map(|v| format!("{v:.1}°C")).unwrap_or_else(|| "—".into());
        match app.engine.cpu_usage_pct {
            Some(u) => format!("{t}  ·  {u:.0}%"),
            None => t,
        }
    } else {
        "—".into()
    };
    let cpu_sub = if connected {
        let b = app.engine.battery_temp_c.map(|v| format!("{v:.1}°C")).unwrap_or_else(|| "—".into());
        let pct = app.engine.battery_pct.map(|p| format!(" ({p}%)")).unwrap_or_default();
        format!("{}: {b}{pct}", tr(lang, "Battery", "Baterai"))
    } else {
        tr(lang, "Connect phone for live CPU stats", "Hubungkan HP untuk statistik CPU").into()
    };

    let has_sys = connected && app.engine.device_ram_kib > 0 && (app.engine.system_ram_used_kib > 0 || app.engine.system_ram_avail_kib > 0);
    let ram_val = if has_sys {
        format!(
            "{:.2} / {:.2} GiB",
            app.engine.system_ram_used_kib as f64 / (1024.0 * 1024.0),
            app.engine.device_ram_kib as f64 / (1024.0 * 1024.0),
        )
    } else if connected {
        format!("{:.2} GiB", app.engine.total_ram_kib as f64 / (1024.0 * 1024.0))
    } else {
        "—".into()
    };
    let ram_sub = if has_sys {
        format!(
            "{:.2} GiB {} · {} {:.2} GiB",
            app.engine.system_ram_avail_kib as f64 / (1024.0 * 1024.0),
            tr(lang, "available", "tersedia"),
            tr(lang, "Slots", "Slot"),
            app.engine.total_ram_kib as f64 / (1024.0 * 1024.0),
        )
    } else {
        tr(lang, "System RAM used from available", "Pemakaian RAM dari RAM tersedia").into()
    };

    let dpi_val = match (app.engine.device_sw_dp, app.engine.device_dpi) {
        (Some(sw), Some(dpi)) => format!("{sw} dp ({dpi} dpi)"),
        _ => "760 dp (~228 dpi)".into(),
    };
    let dpi_sub = tr(
        lang,
        "Recommended: Smallest Width 720–760 dp (~228 dpi)",
        "Rekomendasi: Lebar Terkecil 720–760 dp (~228 dpi)",
    )
    .to_string();

    let tiles = [
        (tr(lang, "PROCESSOR (TEMP · USAGE)", "PROSESOR (SUHU · CPU%)"), cpu_val, cpu_sub),
        (tr(lang, "SYSTEM RAM (USED / TOTAL)", "RAM SISTEM (TERPAKAI / TOTAL)"), ram_val, ram_sub),
        (tr(lang, "PHONE DISPLAY DPI", "DPI LAYAR HP"), dpi_val, dpi_sub),
    ];

    let gap = 10.0;
    let cols: usize = if total_w >= 760.0 { 3 } else { 1 };
    let cw = ((total_w - gap * (cols as f32 - 1.0)) / cols as f32).min(total_w).max(160.0);
    let th = 76.0;

    for chunk in tiles.chunks(cols) {
        let row = ui.allocate(vec2(total_w, th));
        for (i, (lbl, val, sub)) in chunk.iter().enumerate() {
            let r = Rect::from_min_size(vec2(row.min.x + i as f32 * (cw + gap), row.min.y), vec2(cw, th));
            let s1 = TextStyle::new(9.5).weight(Weight::Bold);
            let s2 = TextStyle::new(16.0).weight(Weight::Bold);
            let s3 = TextStyle::new(10.5).weight(Weight::Medium);
            let max_tw = (cw - 24.0).max(40.0);
            let lbl_c = truncate_text(ui, lbl, &s1, max_tw);
            let val_c = truncate_text(ui, val, &s2, max_tw);
            let sub_c = truncate_text(ui, sub, &s3, max_tw);
            let l1 = ui.layout_text(&lbl_c, &s1);
            let l2 = ui.layout_text(&val_c, &s2);
            let l3 = ui.layout_text(&sub_c, &s3);
            let mut p = ui.painter();
            p.fill(r, Corner::Radius(12.0), pal.card);
            p.stroke(r, Corner::Radius(12.0), 1.0, pal.border);
            p.text(vec2((r.min.x + 12.0).round(), (r.min.y + 10.0).round()), &l1, pal.muted);
            p.text(vec2((r.min.x + 12.0).round(), (r.min.y + 27.0).round()), &l2, pal.text);
            p.text(vec2((r.min.x + 12.0).round(), (r.min.y + 52.0).round()), &l3, pal.faint);
        }
        if cols == 1 {
            ui.space(gap);
        }
    }
}

fn draw_left_column(ui: &mut Ui, app: &mut DeskApp, pal: Palette, col_w: f32) {
    let lang = app.lang();

    // 1. Auto Trim RAM (Seconds)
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
            let enter_trim = ui
                .add(
                    TextEdit::new(&mut app.trim_input_draft)
                        .hint(tr(lang, "Seconds (0..3600)", "Detik (0..3600)"))
                        .width(100.0)
                        .corner(9.0),
                )
                .submitted;
            if enter_trim
                || deck_button(ui, pal, tr(lang, "Set Seconds", "Set Detik"), BtnVariant::Secondary, None, 36.0, None)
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
            let enter_gfps = ui
                .add(
                    TextEdit::new(&mut app.grid_fps_draft)
                        .hint("1..60")
                        .width(96.0)
                        .corner(9.0),
                )
                .submitted;
            if enter_gfps
                || deck_button(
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
            let enter_ffps = ui
                .add(
                    TextEdit::new(&mut app.focus_fps_draft)
                        .hint("1..60")
                        .width(96.0)
                        .corner(9.0),
                )
                .submitted;
            if enter_ffps
                || deck_button(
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
            let t_st = TextStyle::new(14.5).weight(Weight::Bold);
            let title_c = truncate_text(
                ui,
                tr(lang, "Device Activity Log", "Riwayat Aktivitas HP"),
                &t_st,
                (iw - 116.0).max(80.0),
            );
            label_styled(ui, &title_c, 14.5, Weight::Bold, pal.text);
            let sp = (ui.available_width() - 104.0).max(8.0);
            ui.space(sp);
            if deck_button(ui, pal, tr(lang, "Copy Log", "Salin Log"), BtnVariant::Secondary, Some(98.0), 30.0, Some(Icon::Copy))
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
            let line_w = ui.available_width().max(80.0);
            let st = TextStyle::new(11.5).mono().wrap(line_w);
            let mut laid_out = Vec::with_capacity(logs.len());
            for line in &logs {
                let col = if line.contains("fail") || line.contains("gagal") || line.contains("error") {
                    pal.danger
                } else if line.contains("sent") || line.contains("active") || line.contains("terkirim") || line.contains("selesai") {
                    pal.success
                } else {
                    pal.secondary
                };
                let l = ui.layout_text(line, &st);
                laid_out.push((l, col));
            }
            // engine.history is newest-first, so newest entries remain naturally visible at the top.
            ScrollArea::new()
                .id("perf_logs_scroll")
                .height(box_h - 20.0)
                .show(ui, |ui| {
                    if laid_out.is_empty() {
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
                        for (l, col) in &laid_out {
                            let r = ui.allocate(vec2(line_w, l.size.y));
                            ui.painter().text(r.min, l, *col);
                        }
                    }
                });
        });
    });
}
