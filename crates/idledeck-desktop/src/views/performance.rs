//! Performa view: Batas FPS Roblox, Auto Trim RAM (detik), Kualitas Stream HD, dan Riwayat Aktivitas HP.

use idledeck_core::client::ControllerAction;
use idledeck_core::config::StreamPreset;
use idledeck_proto::ClientMessage;
use rust_glass::prelude::*;

use crate::state::DeskApp;
use crate::theme::Palette;
use crate::widgets::{
    BtnVariant, deck_button, label_styled, label_wrapped, matte_card, segmented_row, two_columns_top,
};

const FPS_PRESETS: [u32; 5] = [10, 15, 20, 30, 60];
const FPS_LABELS: [&str; 5] = ["10", "15", "20", "30", "60"];

const TRIM_PRESETS: [u32; 5] = [0, 10, 30, 60, 300];
const TRIM_LABELS: [&str; 5] = ["Mati", "10d", "30d", "1m", "5m"];

pub fn draw(ui: &mut Ui, app: &mut DeskApp, pal: Palette) {
    let total_w = ui.available_width().max(380.0);

    label_styled(ui, "Performa", 20.0, Weight::Bold, pal.text);
    label_styled(
        ui,
        "Atur batas FPS Roblox, Auto Trim RAM per detik, kualitas stream HD, dan riwayat aktivitas HP",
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
    // 1. Batas FPS
    matte_card(ui, pal, col_w, 14.0, |ui| {
        let iw = ui.available_width();
        ui.horizontal(|ui| {
            label_styled(ui, "Batas FPS Roblox", 14.5, Weight::Bold, pal.text);
            ui.space(8.0);
            let badge = format!("Saat ini: {} FPS", app.engine.fps_cap);
            label_styled(ui, &badge, 12.0, Weight::Medium, pal.muted);
        });
        ui.space(6.0);
        let cur_fps = FPS_PRESETS.iter().position(|&v| v == app.engine.fps_cap).unwrap_or(usize::MAX);
        if let Some(i) = segmented_row(ui, pal, &FPS_LABELS, cur_fps, iw.min(400.0), 36.0) {
            let fps = FPS_PRESETS[i];
            app.engine.fps_cap = fps;
            app.fps_input_draft = fps.to_string();
            app.send_cmd(ClientMessage::SetFpsCap { fps });
            ui.ctx.toast(Some(Icon::Check), format!("Batas FPS diatur ke {fps} FPS"));
        }
        ui.space(8.0);
        ui.horizontal(|ui| {
            ui.add(
                TextEdit::new(&mut app.fps_input_draft)
                    .hint("5..120")
                    .width(100.0)
                    .corner(9.0),
            );
            if deck_button(ui, pal, "Terapkan FPS", BtnVariant::Secondary, None, 36.0, None).clicked {
                if let Ok(v) = app.fps_input_draft.trim().parse::<u32>() {
                    let fps = v.clamp(5, 120);
                    app.engine.fps_cap = fps;
                    app.fps_input_draft = fps.to_string();
                    app.send_cmd(ClientMessage::SetFpsCap { fps });
                    ui.ctx.toast(Some(Icon::Check), format!("Batas FPS diterapkan: {fps} FPS"));
                } else {
                    ui.ctx.toast(Some(Icon::Warning), "Masukkan angka FPS antara 5 sampai 120");
                }
            }
        });
    });

    ui.space(12.0);

    // 2. Auto Trim RAM (Detik)
    matte_card(ui, pal, col_w, 14.0, |ui| {
        let iw = ui.available_width();
        ui.horizontal(|ui| {
            label_styled(ui, "Auto Trim RAM", 14.5, Weight::Bold, pal.text);
            ui.space(8.0);
            let txt = if app.engine.trim_seconds == 0 {
                "Nonaktif".into()
            } else {
                format!("Tiap {} detik", app.engine.trim_seconds)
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
        if let Some(i) = segmented_row(ui, pal, &TRIM_LABELS, cur_trim, iw.min(400.0), 36.0) {
            let secs = TRIM_PRESETS[i];
            app.engine.trim_seconds = secs;
            app.trim_input_draft = secs.to_string();
            app.send_cmd(ClientMessage::SetTrimSeconds { seconds: secs });
            ui.ctx.toast(
                Some(Icon::Check),
                if secs == 0 {
                    "Auto Trim RAM dimatikan".into()
                } else {
                    format!("Auto Trim RAM setiap {secs} detik")
                },
            );
        }
        ui.space(8.0);
        ui.horizontal(|ui| {
            ui.add(
                TextEdit::new(&mut app.trim_input_draft)
                    .hint("Detik (0..3600)")
                    .width(100.0)
                    .corner(9.0),
            );
            if deck_button(ui, pal, "Set Detik", BtnVariant::Secondary, None, 36.0, None).clicked {
                if let Ok(v) = app.trim_input_draft.trim().parse::<u32>() {
                    let secs = v.min(3600);
                    app.engine.trim_seconds = secs;
                    app.trim_input_draft = secs.to_string();
                    app.send_cmd(ClientMessage::SetTrimSeconds { seconds: secs });
                    ui.ctx.toast(Some(Icon::Check), format!("Auto Trim diatur ke {secs} detik"));
                } else {
                    ui.ctx.toast(Some(Icon::Warning), "Masukkan jumlah detik yang valid");
                }
            }
            let connected = app.is_connected();
            ui.add_enabled(connected, |ui| {
                if deck_button(ui, pal, "Trim Sekarang", BtnVariant::Primary, None, 36.0, Some(Icon::Flash))
                    .clicked
                {
                    app.send_cmd(ClientMessage::TrimAll);
                    ui.ctx.toast(Some(Icon::Check), "Perintah Trim RAM semua slot dikirim");
                }
            });
        });
    });

    ui.space(12.0);

    // 3. Stream Kualitas HD & Koneksi
    matte_card(ui, pal, col_w, 14.0, |ui| {
        let iw = ui.available_width();
        label_styled(ui, "Kualitas Stream HD & Koneksi", 14.5, Weight::Bold, pal.text);
        label_wrapped(
            ui,
            "Atur ketajaman resolusi (hingga Full HD 1080p) dan FPS stream Live Grid / Full View.",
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
            &["540p Hemat", "720p HD", "1080p FHD", "Ultra HD"],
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
            ui.ctx.toast(
                Some(Icon::Check),
                format!("Kualitas stream: {}", app.config.stream_preset.label()),
            );
        }
        ui.space(10.0);
        ui.horizontal(|ui| {
            if deck_button(ui, pal, "Edit Koneksi HP", BtnVariant::Secondary, None, 34.0, Some(Icon::Wifi))
                .clicked
            {
                let active = app.config.active_device().cloned();
                app.open_add_device_modal(active.as_ref());
            }
            if app.is_simulator() {
                if deck_button(ui, pal, "Keluar Simulator", BtnVariant::DangerSoft, None, 34.0, None).clicked {
                    app.send_action(ControllerAction::Disconnect);
                }
            } else if deck_button(ui, pal, "Mode Simulator", BtnVariant::Ghost, None, 34.0, None).clicked {
                app.send_action(ControllerAction::EnableSimulator);
                ui.ctx.toast(Some(Icon::Info), "Mode Simulator diaktifkan");
            }
        });
    });
}

fn draw_log_column(ui: &mut Ui, app: &mut DeskApp, pal: Palette, col_w: f32, box_h: f32) {
    matte_card(ui, pal, col_w, 14.0, |ui| {
        let iw = ui.available_width();
        ui.horizontal(|ui| {
            label_styled(ui, "Riwayat Aktivitas HP", 14.5, Weight::Bold, pal.text);
            ui.space((iw - 260.0).max(8.0));
            if deck_button(ui, pal, "Salin Log", BtnVariant::Secondary, None, 30.0, Some(Icon::Copy)).clicked
            {
                let all = app.engine.history.join("\n");
                if all.is_empty() {
                    ui.ctx.toast(Some(Icon::Info), "Belum ada log untuk disalin");
                } else {
                    ui.ctx.copy_text(all);
                    ui.ctx.toast(Some(Icon::Check), "Log disalin ke clipboard");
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
                        "Belum ada catatan aktivitas dari HP. Log Pulih, Reconnect, Trim RAM, dan Webhook akan tampil real-time di sini.",
                        12.0,
                        Weight::Regular,
                        pal.faint,
                    );
                } else {
                    let line_w = ui.available_width().max(80.0);
                    let st = TextStyle::new(11.5).mono().wrap(line_w);
                    for line in &logs {
                        let col = if line.contains("gagal") || line.contains("error") || line.contains("putus")
                        {
                            pal.danger
                        } else if line.contains("terkirim") || line.contains("aktif") || line.contains("selesai")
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
    });
}
