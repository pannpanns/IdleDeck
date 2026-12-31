//! Dedicated Tema & Pembaruan view: 5-Theme Gallery, Glass/Motion preferences, Auto-Updater & Bundled Tools info.

use idledeck_core::config::{AppConfig, ThemeId, bundled_scrcpy_dir};
use idledeck_core::updater::{UpdateRequest, UpdateStatus};
use rust_glass::context::Cursor;
use rust_glass::prelude::*;

use crate::state::DeskApp;
use crate::theme::Palette;
use crate::widgets::{
    BtnVariant, animate_seeded, deck_button, label_styled, label_wrapped, matte_card, paint_dot,
    two_columns_top,
};

pub fn draw(ui: &mut Ui, app: &mut DeskApp, pal: Palette) {
    let total_w = ui.available_width().max(380.0);

    label_styled(ui, "Tema & Pembaruan", 20.0, Weight::Bold, pal.text);
    label_styled(
        ui,
        "Personalisasi 5 varian tema IdleDeck, preferensi animasi & glass, serta pembaruan otomatis aplikasi",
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
            0.58,
            16.0,
            |ui, app, lw| draw_theme_card(ui, app, pal, lw),
            |ui, app, rw| {
                draw_update_card(ui, app, pal, rw);
                ui.space(12.0);
                draw_app_info_card(ui, app, pal, rw);
            },
        );
    } else {
        draw_theme_card(ui, app, pal, total_w);
        ui.space(14.0);
        draw_update_card(ui, app, pal, total_w);
        ui.space(14.0);
        draw_app_info_card(ui, app, pal, total_w);
    }
}

fn draw_theme_card(ui: &mut Ui, app: &mut DeskApp, pal: Palette, col_w: f32) {
    matte_card(ui, pal, col_w, 14.0, |ui| {
        let iw = ui.available_width();
        label_styled(ui, "Tema IdleDeck (5 Varian)", 15.0, Weight::Bold, pal.text);
        label_wrapped(
            ui,
            "Pilih tampilan utama laptop. Seluruh palet sudah terkalibrasi kontras WCAG AA.",
            12.0,
            Weight::Regular,
            pal.muted,
        );
        ui.space(10.0);

        let cols = if iw >= 480.0 { 3 } else { 2 };
        let gap = 10.0;
        let tile_w = ((iw - gap * (cols as f32 - 1.0)) / cols as f32).floor().max(130.0);
        let tile_h = 94.0;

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
                    p.stroke(
                        draw_r,
                        Corner::Radius(11.0),
                        if active { 2.0 } else { 1.0 + hov * 0.5 },
                        border_col,
                    );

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

        ui.space(4.0);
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
                    .label("Kurangi Animasi (Reduce Motion · Hemat GPU)")
                    .tint(pal.success),
            )
            .changed
        {
            app.save_config(ui.ctx);
        }
    });
}

fn draw_update_card(ui: &mut Ui, app: &mut DeskApp, pal: Palette, col_w: f32) {
    let status = app.update_status.clone();
    matte_card(ui, pal, col_w, 14.0, |ui| {
        let iw = ui.available_width();
        let cur_ver = env!("CARGO_PKG_VERSION");

        ui.horizontal(|ui| {
            label_styled(ui, "Pembaruan Otomatis", 15.0, Weight::Bold, pal.text);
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
                if deck_button(ui, pal, "Cek Update", BtnVariant::Secondary, None, 34.0, Some(Icon::Refresh))
                    .clicked
                {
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

fn draw_app_info_card(ui: &mut Ui, app: &mut DeskApp, pal: Palette, col_w: f32) {
    matte_card(ui, pal, col_w, 14.0, |ui| {
        let iw = ui.available_width();
        label_styled(ui, "Aplikasi & Paket Bawaan", 14.5, Weight::Bold, pal.text);
        ui.space(6.0);

        let st_row = ui.allocate(vec2(iw, 20.0));
        let dot_col = if app.bundled_scrcpy_ready { pal.success } else { pal.faint };
        paint_dot(&mut ui.painter(), vec2(st_row.min.x + 5.0, st_row.center().y), 4.0, dot_col);
        let status_txt = if app.bundled_scrcpy_ready {
            "Bundled scrcpy + ADB siap dipakai (otomatis tanpa isi path)"
        } else {
            "Menggunakan ADB / scrcpy dari sistem atau path manual"
        };
        let l = ui.layout_text(status_txt, &TextStyle::new(12.0).weight(Weight::Medium));
        ui.painter().text(
            vec2(st_row.min.x + 15.0, st_row.center().y - l.size.y * 0.5),
            &l,
            if app.bundled_scrcpy_ready { pal.success } else { pal.muted },
        );

        ui.space(6.0);
        let cfg_str = format!("Config: {}", AppConfig::config_path().display());
        label_wrapped(ui, &cfg_str, 11.0, Weight::Regular, pal.faint);
        let tools_str = format!("Tools:  {}", bundled_scrcpy_dir().display());
        label_wrapped(ui, &tools_str, 11.0, Weight::Regular, pal.faint);
    });
}
