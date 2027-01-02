//! Organized Settings view with clickable sub-navigation bar: Theme | Updates | General (Language & Tools).

use idledeck_core::config::{AppConfig, Language, ThemeId, bundled_scrcpy_dir};
use idledeck_core::updater::{UpdateRequest, UpdateStatus};
use rust_glass::context::Cursor;
use rust_glass::prelude::*;

use crate::i18n::tr;
use crate::state::{DeskApp, SettingsTab};
use crate::theme::Palette;
use crate::widgets::{
    BtnVariant, animate_seeded, deck_button, label_styled, label_wrapped, matte_card, paint_dot,
    segmented_row, truncate_text,
};

pub fn draw(ui: &mut Ui, app: &mut DeskApp, pal: Palette) {
    let lang = app.lang();
    let content_w = ui.available_width().min(880.0).max(240.0);

    label_styled(ui, tr(lang, "Settings", "Pengaturan"), 20.0, Weight::Bold, pal.text);
    label_wrapped(
        ui,
        tr(
            lang,
            "Customize appearance, manage app updates, and switch language",
            "Atur tampilan tema, kelola pembaruan aplikasi, dan pilih bahasa",
        ),
        12.5,
        Weight::Regular,
        pal.muted,
    );
    ui.space(12.0);

    // Clean clickable Settings sub-navigation bar
    let tab_idx = match app.settings_tab {
        SettingsTab::Theme => 0,
        SettingsTab::Updates => 1,
        SettingsTab::General => 2,
    };
    let tabs = [
        tr(lang, "Theme", "Tema"),
        tr(lang, "Updates", "Pembaruan"),
        tr(lang, "General", "Umum"),
    ];
    if let Some(i) = segmented_row(ui, pal, &tabs, tab_idx, content_w.min(420.0), 38.0) {
        app.settings_tab = match i {
            1 => SettingsTab::Updates,
            2 => SettingsTab::General,
            _ => SettingsTab::Theme,
        };
    }

    ui.space(14.0);

    match app.settings_tab {
        SettingsTab::Theme => draw_theme_section(ui, app, pal, content_w),
        SettingsTab::Updates => draw_updates_section(ui, app, pal, content_w),
        SettingsTab::General => draw_general_section(ui, app, pal, content_w),
    }
}

fn draw_theme_section(ui: &mut Ui, app: &mut DeskApp, pal: Palette, col_w: f32) {
    let lang = app.lang();
    matte_card(ui, pal, col_w, 14.0, |ui| {
        let iw = ui.available_width();
        label_styled(ui, tr(lang, "Theme Gallery", "Galeri Tema"), 15.0, Weight::Bold, pal.text);
        label_wrapped(
            ui,
            tr(
                lang,
                "Choose a color palette for IdleDeck Desktop. All 5 themes are calibrated for crisp readability.",
                "Pilih palet warna utama untuk IdleDeck Desktop. Seluruh 5 tema terkalibrasi kontras tinggi.",
            ),
            12.0,
            Weight::Regular,
            pal.muted,
        );
        ui.space(10.0);

        let cols = if iw >= 520.0 { 3 } else { 2 };
        let gap = 10.0;
        let tile_w = ((iw - gap * (cols as f32 - 1.0)) / cols as f32).floor().max(140.0);
        let tile_h = 96.0;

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
                    let max_lbl_w = if active { (inner.width() - 48.0).max(40.0) } else { inner.width().max(40.0) };
                    let lbl_c = truncate_text(ui, tid.label(), &lbl_st, max_lbl_w);
                    let lbl_l = ui.layout_text(&lbl_c, &lbl_st);
                    ui.painter().text(
                        vec2(inner.min.x, inner.max.y - lbl_l.size.y - 1.0),
                        &lbl_l,
                        tp.text,
                    );
                    if active {
                        let tag_st = TextStyle::new(10.0).weight(Weight::Bold);
                        let tag_l = ui.layout_text(tr(lang, "Active", "Aktif"), &tag_st);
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
                    .label(tr(lang, "Glass accent on sidebar & modals", "Aksen glass pada sidebar & modal"))
                    .tint(pal.success),
            )
            .changed
        {
            app.save_config(ui.ctx);
        }
        if ui
            .add(
                Toggle::new(&mut app.config.sync_theme_to_phone)
                    .label(tr(lang, "Sync theme to IdleDeck Android", "Sinkronkan tema ke IdleDeck Android"))
                    .tint(pal.success),
            )
            .changed
        {
            app.save_config(ui.ctx);
        }
        if ui
            .add(
                Toggle::new(&mut app.config.reduce_motion)
                    .label(tr(lang, "Reduce motion (lower GPU usage)", "Kurangi animasi (hemat GPU)"))
                    .tint(pal.success),
            )
            .changed
        {
            app.save_config(ui.ctx);
        }
    });
}

fn draw_updates_section(ui: &mut Ui, app: &mut DeskApp, pal: Palette, col_w: f32) {
    let lang = app.lang();
    let status = app.update_status.clone();
    matte_card(ui, pal, col_w, 14.0, |ui| {
        let iw = ui.available_width();
        let cur_ver = env!("CARGO_PKG_VERSION");

        ui.horizontal(|ui| {
            label_styled(ui, tr(lang, "Software Updates", "Pembaruan Aplikasi"), 15.0, Weight::Bold, pal.text);
            ui.space(8.0);
            label_styled(ui, &format!("v{cur_ver}"), 12.0, Weight::Semibold, pal.muted);
        });

        let (summary, col) = match &status {
            UpdateStatus::Idle => (
                tr(
                    lang,
                    "Check GitHub Releases for newer versions of IdleDeck Desktop.",
                    "Periksa versi terbaru IdleDeck Desktop dari GitHub Releases.",
                )
                .into(),
                pal.muted,
            ),
            UpdateStatus::Checking => (
                tr(lang, "Checking for updates...", "Memeriksa pembaruan...").into(),
                pal.secondary,
            ),
            UpdateStatus::UpToDate { current } => (
                format!(
                    "IdleDeck v{current} {}",
                    tr(lang, "is up to date.", "sudah versi terbaru.")
                ),
                pal.success,
            ),
            UpdateStatus::Available { latest, size_bytes, .. } => {
                let mb = *size_bytes as f64 / (1024.0 * 1024.0);
                (
                    format!(
                        "{} v{latest} ({mb:.1} MB)",
                        tr(lang, "New version available:", "Versi baru tersedia:")
                    ),
                    pal.success,
                )
            }
            UpdateStatus::Downloading { latest, downloaded, total } => {
                let pct = if *total > 0 { (*downloaded * 100 / *total).min(100) } else { 0 };
                (
                    format!("{} v{latest}... {pct}%", tr(lang, "Downloading", "Mengunduh")),
                    pal.accent,
                )
            }
            UpdateStatus::ReadyToInstall { latest, .. } => (
                format!(
                    "IdleDeck v{latest} {}",
                    tr(lang, "is ready to install.", "siap dipasang.")
                ),
                pal.success,
            ),
            UpdateStatus::Error(e) => (e.clone(), pal.danger),
        };
        label_wrapped(ui, &summary, 12.0, Weight::Regular, col);

        if let UpdateStatus::Downloading { downloaded, total, .. } = &status {
            ui.space(6.0);
            let frac = if *total > 0 { (*downloaded as f32 / *total as f32).clamp(0.0, 1.0) } else { 0.15 };
            let smooth_frac = animate_seeded(ui.ctx, Id::new("upd_dl_bar"), frac, Tuning::new(0.28, 0.95));
            let bar = ui.allocate(vec2(iw, 7.0));
            ui.painter().fill(bar, Corner::Capsule, pal.raised);
            ui.painter().fill(
                Rect::from_min_size(bar.min, vec2(bar.width() * smooth_frac, 7.0)),
                Corner::Capsule,
                pal.success,
            );
        }

        ui.space(10.0);
        ui.horizontal(|ui| {
            let busy = matches!(status, UpdateStatus::Checking | UpdateStatus::Downloading { .. });
            ui.add_enabled(!busy, |ui| {
                if deck_button(
                    ui,
                    pal,
                    tr(lang, "Check for Updates", "Cek Pembaruan"),
                    BtnVariant::Secondary,
                    None,
                    36.0,
                    Some(Icon::Refresh),
                )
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
                        &format!("{} v{latest}", tr(lang, "Download", "Unduh")),
                        BtnVariant::Primary,
                        None,
                        36.0,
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
                    if deck_button(
                        ui,
                        pal,
                        tr(lang, "Install & Restart", "Pasang & Restart"),
                        BtnVariant::Success,
                        None,
                        36.0,
                        Some(Icon::Check),
                    )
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

        ui.space(8.0);
        if ui
            .add(
                Toggle::new(&mut app.config.auto_check_updates)
                    .label(tr(
                        lang,
                        "Check for updates automatically on startup",
                        "Cek pembaruan otomatis saat aplikasi dibuka",
                    ))
                    .tint(pal.success),
            )
            .changed
        {
            app.save_config(ui.ctx);
        }
    });
}

fn draw_general_section(ui: &mut Ui, app: &mut DeskApp, pal: Palette, col_w: f32) {
    let lang = app.lang();
    matte_card(ui, pal, col_w, 14.0, |ui| {
        let iw = ui.available_width();
        label_styled(ui, tr(lang, "Language", "Bahasa"), 15.0, Weight::Bold, pal.text);
        label_wrapped(
            ui,
            tr(
                lang,
                "Switch the display language instantly across IdleDeck Desktop.",
                "Ganti bahasa tampilan IdleDeck Desktop secara langsung.",
            ),
            12.0,
            Weight::Regular,
            pal.muted,
        );
        ui.space(8.0);

        let lang_idx = match app.config.language {
            Language::En => 0,
            Language::Id => 1,
        };
        if let Some(i) = segmented_row(ui, pal, &["English", "Bahasa Indonesia"], lang_idx, iw.min(340.0), 36.0) {
            app.config.language = if i == 1 { Language::Id } else { Language::En };
            app.save_config(ui.ctx);
            let code = match app.config.language {
                Language::En => "en",
                Language::Id => "id",
            };
            app.send_cmd(idledeck_proto::ClientMessage::SetLanguage { lang: code.into() });
            ui.ctx.toast(
                Some(Icon::Check),
                match app.config.language {
                    Language::En => "Language changed to English (synced with phone)",
                    Language::Id => "Bahasa diubah ke Bahasa Indonesia (tersinkron ke HP)",
                },
            );
        }
    });

    ui.space(12.0);

    matte_card(ui, pal, col_w, 14.0, |ui| {
        let iw = ui.available_width();
        label_styled(ui, tr(lang, "Bundled Tools & Info", "Alat Bawaan & Info"), 15.0, Weight::Bold, pal.text);
        ui.space(6.0);

        let st_row = ui.allocate(vec2(iw, 20.0));
        let dot_col = if app.bundled_scrcpy_ready { pal.success } else { pal.faint };
        paint_dot(&mut ui.painter(), vec2(st_row.min.x + 5.0, st_row.center().y), 4.0, dot_col);
        let status_txt = if app.bundled_scrcpy_ready {
            tr(
                lang,
                "Bundled scrcpy + ADB ready (no manual path required)",
                "Bundled scrcpy + ADB siap dipakai (tanpa isi path manual)",
            )
        } else {
            tr(
                lang,
                "Using system or custom ADB / scrcpy path",
                "Menggunakan path ADB / scrcpy sistem atau manual",
            )
        };
        let l = ui.layout_text(status_txt, &TextStyle::new(12.0).weight(Weight::Medium));
        ui.painter().text(
            vec2(st_row.min.x + 15.0, st_row.center().y - l.size.y * 0.5),
            &l,
            if app.bundled_scrcpy_ready { pal.success } else { pal.muted },
        );

        ui.space(6.0);
        label_wrapped(
            ui,
            &format!("Version: IdleDeck Desktop v{}  ·  © pannpanns", env!("CARGO_PKG_VERSION")),
            11.5,
            Weight::Regular,
            pal.secondary,
        );
        label_wrapped(
            ui,
            tr(
                lang,
                "Recommended Phone DPI: Developer Options -> Smallest width = 720–760 dp (~228 dpi)",
                "Rekomendasi DPI HP: Opsi Developer -> Lebar terkecil = 720–760 dp (~228 dpi)",
            ),
            11.0,
            Weight::Regular,
            pal.muted,
        );
        label_wrapped(
            ui,
            &format!("Config:  {}", AppConfig::config_path().display()),
            11.0,
            Weight::Regular,
            pal.faint,
        );
        label_wrapped(
            ui,
            &format!("Tools:   {}", bundled_scrcpy_dir().display()),
            11.0,
            Weight::Regular,
            pal.faint,
        );
    });
}
