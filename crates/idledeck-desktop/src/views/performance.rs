//! Performa & Tema view: FPS Cap, Auto Trim (seconds), 5-Theme Gallery, Stream Presets & HP Activity Log.

use idledeck_core::client::ControllerAction;
use idledeck_core::config::{StreamPreset, ThemeId};
use idledeck_core::updater::{UpdateRequest, UpdateStatus};
use idledeck_proto::ClientMessage;
use rust_glass::context::Cursor;
use rust_glass::prelude::*;

use crate::state::DeskApp;
use crate::theme::Palette;
use crate::widgets::{BtnVariant, animate_seeded, deck_button, label_styled, label_wrapped, matte_card, segmented_row};

const FPS_PRESETS: [u32; 5] = [10, 15, 20, 30, 60];
const FPS_LABELS: [&str; 5] = ["10", "15", "20", "30", "60"];

const TRIM_PRESETS: [u32; 5] = [0, 10, 30, 60, 300];
const TRIM_LABELS: [&str; 5] = ["Mati", "10d", "30d", "1m", "5m"];

pub fn draw(ui: &mut Ui, app: &mut DeskApp, pal: Palette) {
    let total_w = ui.available_width().max(380.0);

    label_styled(ui, "Performa & Tema", 20.0, Weight::Bold, pal.text);
    label_styled(
        ui,
        "Atur batas FPS Roblox, Auto Trim RAM per detik, 5 varian tema IdleDeck, dan log aktivitas HP",
        12.5,
        Weight::Regular,
        pal.muted,
    );
    ui.space(12.0);

    let two_col = total_w >= 860.0;
    if two_col {
        let gap = 16.0;
        let left_w = ((total_w - gap) * 0.60).floor();
        let right_w = (total_w - gap - left_w).floor();
        ui.horizontal(|ui| {
            ui.vertical(left_w, |ui| draw_left_column(ui, app, pal, left_w));
            ui.space(gap);
            ui.vertical(right_w, |ui| {
                draw_update_card(ui, app, pal, right_w);
                ui.space(12.0);
                draw_log_column(ui, app, pal, right_w, 468.0);
            });
        });
    } else {
        draw_left_column(ui, app, pal, total_w);
        ui.space(14.0);
        draw_update_card(ui, app, pal, total_w);
        ui.space(14.0);
        draw_log_column(ui, app, pal, total_w, 320.0);
    }
}

fn draw_left_column(ui: &mut Ui, app: &mut DeskApp, pal: Palette, col_w: f32) {
    // 1. Batas FPS
    matte_card(ui, pal, col_w, 174.0, 14.0, |ui| {
        let iw = ui.available_width();
        ui.horizontal(|ui| {
            label_styled(ui, "Batas FPS Roblox", 14.5, Weight::Bold, pal.text);
            ui.space(8.0);
            let badge = format!("Saat ini: {} FPS", app.engine.fps_cap);
            label_styled(ui, &badge, 12.0, Weight::Medium, pal.muted);
        });
        ui.space(6.0);
        let cur_fps = FPS_PRESETS.iter().position(|&v| v == app.engine.fps_cap).unwrap_or(usize::MAX);
        if let Some(i) = segmented_row(ui, pal, &FPS_LABELS, cur_fps, iw.min(380.0), 36.0) {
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
    matte_card(ui, pal, col_w, 178.0, 14.0, |ui| {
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
        if let Some(i) = segmented_row(ui, pal, &TRIM_LABELS, cur_trim, iw.min(380.0), 36.0) {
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

    // 3. Galeri 5 Varian Tema
    let cols = if col_w >= 540.0 { 3 } else { 2 };
    let rows = (ThemeId::ALL.len() + cols - 1) / cols;
    let card_h = 186.0 + rows as f32 * 102.0;
    matte_card(ui, pal, col_w, card_h, 14.0, |ui| {
        let iw = ui.available_width();
        label_styled(ui, "Tema IdleDeck (5 Varian)", 14.5, Weight::Bold, pal.text);
        label_wrapped(
            ui,
            "Pilih tampilan utama laptop. Seluruh palet sudah terkalibrasi kontras WCAG AA.",
            12.0,
            Weight::Regular,
            pal.muted,
        );
        ui.space(8.0);

        let gap = 10.0;
        let tile_w = ((iw - gap * (cols as f32 - 1.0)) / cols as f32).floor().max(130.0);
        let tile_h = 92.0;

        for chunk in ThemeId::ALL.chunks(cols) {
            ui.horizontal(|ui| {
                for &tid in chunk {
                    let tp = Palette::of(tid);
                    let active = app.config.theme == tid;
                    let r = ui.allocate_response(vec2(tile_w, tile_h), Sense::Click);
                    if r.hovered {
                        ui.ctx.cursor = Cursor::Pointer;
                    }
                    if r.clicked {
                        app.set_theme(tid, ui.ctx);
                    }

                    let hov = ui.ctx.animate_bool(r.id.with("hov"), r.hovered, Tuning::new(0.18, 1.0));
                    let draw_r = Rect::from_min_size(r.rect.min - vec2(0.0, hov * 1.8), r.rect.size());
                    let mut p = ui.painter();
                    let border_col = if active {
                        pal.accent
                    } else {
                        pal.border.lerp(pal.border_strong, hov)
                    };
                    p.fill(draw_r, Corner::Radius(11.0), tp.bg);
                    p.stroke(draw_r, Corner::Radius(11.0), if active { 2.0 } else { 1.0 + hov * 0.5 }, border_col);

                    // Mini UI preview inside swatch: sidebar + 2 mini tiles + accent chip
                    let inner = draw_r.shrink(8.0);
                    let mini_sb = Rect::from_min_size(inner.min, vec2(22.0, 44.0));
                    p.fill(mini_sb, Corner::Radius(5.0), tp.sidebar);
                    p.stroke(mini_sb, Corner::Radius(5.0), 1.0, tp.border);

                    let c1 = Rect::from_min_size(
                        vec2(mini_sb.max.x + 6.0, inner.min.y),
                        vec2((inner.width() - 34.0) * 0.5, 28.0),
                    );
                    let c2 = Rect::from_min_size(
                        vec2(c1.max.x + 6.0, inner.min.y),
                        vec2(c1.width(), 28.0),
                    );
                    p.fill(c1, Corner::Radius(5.0), tp.card);
                    p.stroke(c1, Corner::Radius(5.0), 1.0, tp.border);
                    p.fill(c2, Corner::Radius(5.0), tp.card);
                    p.stroke(c2, Corner::Radius(5.0), 1.0, tp.border);
                    // Accent bar & status dot
                    p.fill(
                        Rect::from_min_size(vec2(mini_sb.max.x + 6.0, inner.min.y + 34.0), vec2(28.0, 8.0)),
                        Corner::Radius(4.0),
                        tp.accent,
                    );
                    p.fill(
                        Rect::from_min_size(vec2(mini_sb.max.x + 40.0, inner.min.y + 34.0), vec2(12.0, 8.0)),
                        Corner::Radius(4.0),
                        tp.success,
                    );

                    // Theme title & active pill
                    let lbl_st = TextStyle::new(11.5).weight(Weight::Semibold);
                    let lbl_l = ui.layout_text(tid.label(), &lbl_st);
                    ui.painter().text(
                        vec2(inner.min.x, inner.max.y - lbl_l.size.y - 1.0),
                        &lbl_l,
                        tp.text,
                    );
                    if active {
                        let tag_st = TextStyle::new(10.0).weight(Weight::Bold);
                        let tag_l = ui.layout_text("Aktif", &tag_st);
                        let pill = Rect::from_min_size(
                            vec2(inner.max.x - tag_l.size.x - 10.0, inner.max.y - 17.0),
                            vec2(tag_l.size.x + 10.0, 17.0),
                        );
                        let mut p2 = ui.painter();
                        p2.fill(pill, Corner::Radius(5.0), tp.accent);
                        p2.text_centered(pill, &tag_l, tp.accent_ink, 1.0);
                    }
                }
            });
            ui.space(gap);
        }

        // Theme behavior toggles
        if ui
            .add(
                Toggle::new(&mut app.config.glass_accent)
                    .label("Aksen Glass pada Sidebar & Modal")
                    .tint(pal.success),
            )
            .changed
        {
            app.save_config(ui.ctx);
        }
        if ui
            .add(
                Toggle::new(&mut app.config.sync_theme_to_phone)
                    .label("Sinkronkan Tema ke IdleDeck Android")
                    .tint(pal.success),
            )
            .changed
        {
            app.save_config(ui.ctx);
        }
        if ui
            .add(
                Toggle::new(&mut app.config.reduce_motion)
                    .label("Kurangi Animasi (Reduce Motion)")
                    .tint(pal.success),
            )
            .changed
        {
            app.save_config(ui.ctx);
        }
    });

    ui.space(12.0);

    // 4. Stream Kualitas HD & Koneksi
    matte_card(ui, pal, col_w, 178.0, 14.0, |ui| {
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

fn draw_update_card(ui: &mut Ui, app: &mut DeskApp, pal: Palette, col_w: f32) {
    let status = app.update_status.clone();
    matte_card(ui, pal, col_w, 198.0, 14.0, |ui| {
        let iw = ui.available_width();
        let cur_ver = env!("CARGO_PKG_VERSION");

        ui.horizontal(|ui| {
            label_styled(ui, "Pembaruan Otomatis", 14.5, Weight::Bold, pal.text);
            ui.space(8.0);
            label_styled(ui, &format!("v{cur_ver}"), 12.0, Weight::Semibold, pal.muted);
        });

        let (summary, col) = match &status {
            UpdateStatus::Idle => ("Siap memeriksa versi terbaru dari GitHub Releases.".into(), pal.muted),
            UpdateStatus::Checking => ("Memeriksa rilis terbaru di GitHub...".into(), pal.secondary),
            UpdateStatus::UpToDate { current } => (format!("IdleDeck v{current} sudah versi terbaru."), pal.success),
            UpdateStatus::Available { latest, size_bytes, .. } => {
                let mb = *size_bytes as f64 / (1024.0 * 1024.0);
                (format!("Versi baru v{latest} tersedia ({mb:.1} MB)."), pal.success)
            }
            UpdateStatus::Downloading { latest, downloaded, total } => {
                let pct = if *total > 0 { (*downloaded * 100 / *total).min(100) } else { 0 };
                (format!("Mengunduh v{latest}... {pct}%"), pal.accent)
            }
            UpdateStatus::ReadyToInstall { latest, .. } => (
                format!("IdleDeck v{latest} selesai diunduh dan siap dipasang."),
                pal.success,
            ),
            UpdateStatus::Error(e) => (e.clone(), pal.danger),
        };
        label_wrapped(ui, &summary, 12.0, Weight::Regular, col);

        if let UpdateStatus::Downloading { downloaded, total, .. } = &status {
            ui.space(4.0);
            let frac = if *total > 0 { (*downloaded as f32 / *total as f32).clamp(0.0, 1.0) } else { 0.15 };
            let smooth_frac = animate_seeded(ui.ctx, Id::new("upd_dl_bar"), frac, Tuning::new(0.28, 0.95));
            let bar = ui.allocate(vec2(iw, 6.0));
            ui.painter().fill(bar, Corner::Radius(3.0), pal.raised);
            ui.painter().fill(
                Rect::from_min_size(bar.min, vec2(bar.width() * smooth_frac, 6.0)),
                Corner::Radius(3.0),
                pal.accent,
            );
        }

        ui.space(8.0);
        ui.horizontal(|ui| {
            let busy = matches!(status, UpdateStatus::Checking | UpdateStatus::Downloading { .. });
            ui.add_enabled(!busy, |ui| {
                if deck_button(ui, pal, "Cek Update", BtnVariant::Secondary, None, 34.0, Some(Icon::Refresh)).clicked {
                    app.send_update(UpdateRequest::CheckNow {
                        current_version: cur_ver.into(),
                        silent: false,
                    });
                }
            });

            match &status {
                UpdateStatus::Available { latest, download_url, .. } => {
                    if deck_button(
                        ui,
                        pal,
                        &format!("Download v{latest}"),
                        BtnVariant::Primary,
                        None,
                        34.0,
                        Some(Icon::Download),
                    )
                    .clicked
                    {
                        app.send_update(UpdateRequest::Download {
                            latest: latest.clone(),
                            download_url: download_url.clone(),
                        });
                    }
                }
                UpdateStatus::ReadyToInstall { installer_path, .. } => {
                    if deck_button(ui, pal, "Pasang & Restart", BtnVariant::Success, None, 34.0, Some(Icon::Check))
                        .clicked
                    {
                        app.send_update(UpdateRequest::InstallAndRestart {
                            installer_path: installer_path.clone(),
                        });
                    }
                }
                _ => {}
            }
        });

        ui.space(6.0);
        if ui
            .add(
                Toggle::new(&mut app.config.auto_check_updates)
                    .label("Cek update otomatis saat aplikasi dibuka")
                    .tint(pal.success),
            )
            .changed
        {
            app.save_config(ui.ctx);
        }
    });
}

fn draw_log_column(ui: &mut Ui, app: &mut DeskApp, pal: Palette, col_w: f32, card_h: f32) {
    matte_card(ui, pal, col_w, card_h, 14.0, |ui| {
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

        let box_h = (card_h - 84.0).max(160.0);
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
