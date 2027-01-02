//! USB & ADB (scrcpy) view: Auto-refreshing USB/Wireless ADB manager, bundled 1-click scrcpy & Interactive ADB Terminal.

use idledeck_core::adb::{AdbRequest, ConsoleKind};
use idledeck_core::config::ScrcpyPreset;
use rust_glass::context::Cursor;
use rust_glass::input::Key;
use rust_glass::prelude::*;

use crate::i18n::tr;
use crate::state::DeskApp;
use crate::theme::Palette;
use crate::widgets::{
    BtnVariant, deck_button, label_styled, label_wrapped, matte_card, paint_dot, segmented_row,
    two_columns_top,
};

pub fn draw(ui: &mut Ui, app: &mut DeskApp, pal: Palette) {
    let lang = app.lang();
    let total_w = ui.available_width().max(260.0);

    if total_w >= 640.0 {
        ui.horizontal(|ui| {
            label_styled(ui, "USB & ADB · scrcpy", 20.0, Weight::Bold, pal.text);
            let spacer = (ui.available_width() - 290.0).max(12.0);
            ui.space(spacer);
            if deck_button(
                ui,
                pal,
                tr(lang, "Rescan ADB", "Scan Ulang ADB"),
                BtnVariant::Primary,
                None,
                34.0,
                Some(Icon::Refresh),
            )
            .clicked
            {
                app.send_adb(AdbRequest::ScanDevices);
            }
            if deck_button(
                ui,
                pal,
                tr(lang, "Restart ADB Server", "Restart ADB Server"),
                BtnVariant::Secondary,
                None,
                34.0,
                None,
            )
            .clicked
            {
                app.send_adb(AdbRequest::RestartServer);
            }
        });
    } else {
        label_styled(ui, "USB & ADB · scrcpy", 20.0, Weight::Bold, pal.text);
        ui.space(6.0);
        ui.horizontal(|ui| {
            if deck_button(
                ui,
                pal,
                tr(lang, "Rescan ADB", "Scan Ulang ADB"),
                BtnVariant::Primary,
                None,
                32.0,
                Some(Icon::Refresh),
            )
            .clicked
            {
                app.send_adb(AdbRequest::ScanDevices);
            }
            if deck_button(
                ui,
                pal,
                tr(lang, "Restart ADB Server", "Restart ADB Server"),
                BtnVariant::Secondary,
                None,
                32.0,
                None,
            )
            .clicked
            {
                app.send_adb(AdbRequest::RestartServer);
            }
        });
    }
    label_wrapped(
        ui,
        tr(
            lang,
            "Screen mirroring over USB / Wireless ADB with bundled scrcpy & interactive ADB terminal",
            "Mirroring layar HP lewat USB / Wireless ADB dengan scrcpy & ADB bawaan + Terminal interaktif",
        ),
        12.5,
        Weight::Regular,
        pal.muted,
    );
    ui.space(12.0);

    if total_w >= 880.0 {
        two_columns_top(
            ui,
            app,
            total_w,
            0.46,
            16.0,
            |ui, app, lw| draw_left_panel(ui, app, pal, lw),
            |ui, app, rw| draw_terminal_panel(ui, app, pal, rw, 440.0),
        );
    } else {
        draw_left_panel(ui, app, pal, total_w);
        ui.space(14.0);
        draw_terminal_panel(ui, app, pal, total_w, 300.0);
    }
}

fn draw_left_panel(ui: &mut Ui, app: &mut DeskApp, pal: Palette, col_w: f32) {
    let lang = app.lang();
    let devices = app.adb_devices.clone();
    let selected_serial = app.selected_adb();

    // 1. Detected ADB devices
    matte_card(ui, pal, col_w, 14.0, |ui| {
        let iw = ui.available_width();
        ui.horizontal(|ui| {
            label_styled(ui, tr(lang, "Detected ADB Devices", "Perangkat ADB Terdeteksi"), 14.5, Weight::Bold, pal.text);
            ui.space(8.0);
            let cnt = format!(
                "{} {} · auto-detect",
                devices.len(),
                tr(lang, "device(s)", "perangkat")
            );
            label_styled(
                ui,
                &cnt,
                11.5,
                Weight::Medium,
                if devices.is_empty() { pal.muted } else { pal.success },
            );
        });
        ui.space(6.0);

        if devices.is_empty() {
            let empty = ui.allocate(vec2(iw, 78.0));
            ui.painter().fill(empty, Corner::Radius(10.0), pal.input);
            ui.painter().stroke(empty, Corner::Radius(10.0), 1.0, pal.border);
            ui.in_rect("adb_empty", empty.shrink(12.0), |ui| {
                label_wrapped(
                    ui,
                    tr(
                        lang,
                        "No ADB devices detected yet. Plug in a USB cable or run 'adb connect <IP>' in the terminal — devices appear automatically.",
                        "Belum ada perangkat ADB terdeteksi. Colok kabel USB atau jalankan 'adb connect <IP>' di Terminal — perangkat muncul otomatis.",
                    ),
                    12.0,
                    Weight::Regular,
                    pal.muted,
                );
            });
        } else {
            for dev in &devices {
                let is_sel = selected_serial.as_deref() == Some(dev.serial.as_str());
                let row = ui.allocate_response(vec2(iw, 56.0), Sense::Click);
                if row.hovered {
                    ui.ctx.cursor = Cursor::Pointer;
                }
                if row.clicked {
                    app.selected_adb_serial = Some(dev.serial.clone());
                }
                let bg = if is_sel {
                    pal.raised
                } else if row.hovered {
                    pal.raised.fade(0.6)
                } else {
                    pal.input
                };
                let bc = if is_sel { pal.accent } else { pal.border };
                let mut p = ui.painter();
                p.fill(row.rect, Corner::Radius(10.0), bg);
                p.stroke(row.rect, Corner::Radius(10.0), if is_sel { 1.5 } else { 1.0 }, bc);

                let dot_col = if dev.state == "device" { pal.success } else { pal.danger };
                paint_dot(&mut p, vec2(row.rect.min.x + 14.0, row.rect.min.y + 20.0), 4.0, dot_col);

                let title = if dev.model.is_empty() { &dev.serial } else { &dev.model };
                let t_st = TextStyle::new(13.0).weight(Weight::Semibold);
                let t_l = ui.layout_text(title, &t_st);
                ui.painter().text(vec2(row.rect.min.x + 26.0, row.rect.min.y + 11.0), &t_l, pal.text);

                let transport = if dev.is_wireless { "Wireless ADB" } else { "USB" };
                let sub = format!("{} · {} · {}", dev.serial, transport, dev.state);
                let s_st = TextStyle::new(11.0).mono();
                let s_l = ui.layout_text(&sub, &s_st);
                ui.painter().text(vec2(row.rect.min.x + 26.0, row.rect.min.y + 31.0), &s_l, pal.muted);
            }
        }

        ui.space(8.0);
        let sel_dev = devices
            .iter()
            .find(|d| selected_serial.as_deref() == Some(d.serial.as_str()));
        let has_ready = sel_dev.is_some_and(|d| d.state == "device");
        let sel_serial = sel_dev.map(|d| d.serial.clone()).unwrap_or_default();
        let sel_wireless = sel_dev.is_some_and(|d| d.is_wireless);

        ui.add_enabled(has_ready, |ui| {
            ui.horizontal(|ui| {
                if deck_button(
                    ui,
                    pal,
                    tr(lang, "Open scrcpy", "Buka scrcpy"),
                    BtnVariant::Primary,
                    None,
                    34.0,
                    Some(Icon::Desktop),
                )
                .clicked
                {
                    app.send_adb(AdbRequest::LaunchScrcpy {
                        serial: sel_serial.clone(),
                        settings: app.config.scrcpy.clone(),
                    });
                }
                if deck_button(ui, pal, "Start Shizuku", BtnVariant::Secondary, None, 34.0, Some(Icon::Flash))
                    .clicked
                {
                    app.send_adb(AdbRequest::StartShizuku {
                        serial: sel_serial.clone(),
                    });
                }
            });
            ui.space(6.0);
            ui.horizontal(|ui| {
                if sel_wireless {
                    if deck_button(
                        ui,
                        pal,
                        tr(lang, "Disconnect Wireless", "Putuskan Wireless"),
                        BtnVariant::DangerSoft,
                        None,
                        32.0,
                        None,
                    )
                    .clicked
                    {
                        app.send_adb(AdbRequest::DisconnectWireless {
                            serial: sel_serial.clone(),
                        });
                    }
                } else if deck_button(
                    ui,
                    pal,
                    tr(lang, "Enable Wireless :5555", "Aktifkan Wireless :5555"),
                    BtnVariant::Secondary,
                    None,
                    32.0,
                    Some(Icon::Wifi),
                )
                .clicked
                {
                    app.send_adb(AdbRequest::EnableWireless {
                        serial: sel_serial.clone(),
                    });
                }
                if deck_button(
                    ui,
                    pal,
                    "Install APK",
                    BtnVariant::Secondary,
                    None,
                    32.0,
                    Some(Icon::Download),
                )
                .clicked
                {
                    app.open_install_apk_modal(sel_serial.clone());
                }
            });
        });
    });

    ui.space(12.0);

    // 2. scrcpy settings
    matte_card(ui, pal, col_w, 14.0, |ui| {
        let iw = ui.available_width();
        ui.horizontal(|ui| {
            label_styled(ui, tr(lang, "scrcpy Settings", "Pengaturan scrcpy"), 14.5, Weight::Bold, pal.text);
            ui.space(8.0);
            if app.scrcpy_running
                && deck_button(ui, pal, "Stop scrcpy", BtnVariant::DangerSoft, None, 28.0, None).clicked
            {
                app.send_adb(AdbRequest::StopScrcpy);
            }
        });
        label_styled(
            ui,
            &format!("Status: {}", app.scrcpy_summary),
            11.5,
            Weight::Medium,
            if app.scrcpy_running { pal.success } else { pal.muted },
        );

        let bundle_row = ui.allocate(vec2(iw, 20.0));
        let b_col = if app.bundled_scrcpy_ready { pal.success } else { pal.faint };
        paint_dot(&mut ui.painter(), vec2(bundle_row.min.x + 5.0, bundle_row.center().y), 3.5, b_col);
        let b_txt = if app.bundled_scrcpy_ready {
            tr(
                lang,
                "Bundled scrcpy & ADB ready — no path setup needed",
                "scrcpy & ADB bawaan siap pakai — tanpa isi path",
            )
        } else {
            tr(
                lang,
                "Using system or custom ADB / scrcpy path",
                "Memakai path ADB / scrcpy dari sistem atau path manual",
            )
        };
        let b_l = ui.layout_text(b_txt, &TextStyle::new(11.5).weight(Weight::Medium));
        ui.painter().text(
            vec2(bundle_row.min.x + 15.0, bundle_row.center().y - b_l.size.y * 0.5),
            &b_l,
            if app.bundled_scrcpy_ready { pal.success } else { pal.muted },
        );

        ui.space(6.0);
        let p_idx = match app.config.scrcpy.preset {
            ScrcpyPreset::Low => 0,
            ScrcpyPreset::Balanced => 1,
            ScrcpyPreset::Sharp => 2,
        };
        let presets = [
            tr(lang, "Saver 720p", "Hemat 720p"),
            tr(lang, "Balanced 1080p", "Seimbang 1080p"),
            tr(lang, "Sharp Native", "Tajam Native"),
        ];
        if let Some(i) = segmented_row(ui, pal, &presets, p_idx, iw, 34.0) {
            app.config.scrcpy.preset = match i {
                0 => ScrcpyPreset::Low,
                2 => ScrcpyPreset::Sharp,
                _ => ScrcpyPreset::Balanced,
            };
            app.save_config(ui.ctx);
        }

        ui.space(8.0);
        if ui
            .add(Checkbox::new(
                &mut app.config.scrcpy.turn_screen_off,
                tr(lang, "Turn phone screen off while mirroring (-S)", "Matikan layar HP saat mirror (-S)"),
            ))
            .changed
        {
            app.save_config(ui.ctx);
        }
        if ui
            .add(Checkbox::new(
                &mut app.config.scrcpy.stay_awake,
                tr(lang, "Keep phone awake while plugged in (-w)", "Cegah HP sleep saat USB tersambung (-w)"),
            ))
            .changed
        {
            app.save_config(ui.ctx);
        }
        if ui
            .add(Checkbox::new(
                &mut app.config.scrcpy.no_audio,
                tr(lang, "Disable audio forwarding (--no-audio)", "Nonaktifkan audio mirror (--no-audio)"),
            ))
            .changed
        {
            app.save_config(ui.ctx);
        }

        ui.space(6.0);
        let toggle_lbl = if app.show_manual_paths {
            tr(lang, "Hide Custom Paths", "Sembunyikan Path Manual")
        } else {
            tr(lang, "Custom Binary Paths (Optional)", "Ubah Path Manual (Opsional)")
        };
        if deck_button(ui, pal, toggle_lbl, BtnVariant::Ghost, None, 30.0, None).clicked {
            app.show_manual_paths = !app.show_manual_paths;
        }

        if app.show_manual_paths {
            ui.space(6.0);
            label_styled(ui, "adb.exe path", 11.5, Weight::Semibold, pal.secondary);
            ui.add(
                TextEdit::new(&mut app.config.scrcpy.adb_path)
                    .hint(tr(lang, "Automatic from bundled tools", "Otomatis dari tools bawaan"))
                    .width(iw)
                    .corner(9.0),
            );
            ui.space(4.0);
            label_styled(ui, "scrcpy.exe path", 11.5, Weight::Semibold, pal.secondary);
            ui.add(
                TextEdit::new(&mut app.config.scrcpy.scrcpy_path)
                    .hint(tr(lang, "Automatic from bundled tools", "Otomatis dari tools bawaan"))
                    .width(iw)
                    .corner(9.0),
            );
            ui.space(6.0);
            if deck_button(ui, pal, tr(lang, "Save Paths", "Simpan Path"), BtnVariant::Secondary, None, 32.0, Some(Icon::Check))
                .clicked
            {
                app.save_config(ui.ctx);
                app.send_adb(AdbRequest::UpdateBinaries {
                    adb_path: app.config.scrcpy.adb_path.clone(),
                    scrcpy_path: app.config.scrcpy.scrcpy_path.clone(),
                });
                ui.ctx.toast(Some(Icon::Check), tr(lang, "Paths saved", "Path ADB & scrcpy disimpan"));
            }
        }
    });
}

fn draw_terminal_panel(ui: &mut Ui, app: &mut DeskApp, pal: Palette, col_w: f32, term_h: f32) {
    let lang = app.lang();
    matte_card(ui, pal, col_w, 14.0, |ui| {
        let iw = ui.available_width();
        let target_serial = app.selected_adb();

        ui.horizontal(|ui| {
            label_styled(ui, tr(lang, "Interactive ADB Terminal", "Terminal ADB Interaktif"), 14.5, Weight::Bold, pal.text);
            ui.space(8.0);
            let tgt = target_serial
                .as_deref()
                .map(|s| format!("-s {s}"))
                .unwrap_or_else(|| "global".into());
            label_styled(ui, &tgt, 11.5, Weight::Medium, pal.muted);
            let sp = (ui.available_width() - 146.0).max(8.0);
            ui.space(sp);
            if deck_button(ui, pal, tr(lang, "Copy", "Salin"), BtnVariant::Ghost, Some(72.0), 28.0, Some(Icon::Copy)).clicked
            {
                let dump: String = app
                    .adb_console
                    .iter()
                    .map(|l| l.text.as_str())
                    .collect::<Vec<_>>()
                    .join("\n");
                if dump.is_empty() {
                    ui.ctx.toast(Some(Icon::Info), tr(lang, "Terminal output is empty", "Output terminal masih kosong"));
                } else {
                    ui.ctx.copy_text(dump);
                    ui.ctx.toast(Some(Icon::Check), tr(lang, "Terminal output copied", "Output terminal disalin"));
                }
            }
            if deck_button(ui, pal, "Clear", BtnVariant::Ghost, Some(62.0), 28.0, None).clicked {
                app.adb_console.clear();
                app.adb_console_seq = app.adb_console_seq.wrapping_add(1);
            }
        });

        ui.space(6.0);
        ui.horizontal(|ui| {
            let run_quick = |app: &DeskApp, cmd: &str, use_serial: bool| {
                app.send_adb(AdbRequest::RunShell {
                    serial: if use_serial { app.selected_adb() } else { None },
                    raw_command: cmd.into(),
                });
            };
            if deck_button(ui, pal, "adb devices", BtnVariant::Secondary, None, 28.0, None).clicked {
                run_quick(app, "devices -l", false);
            }
            if deck_button(ui, pal, "Start Shizuku", BtnVariant::Secondary, None, 28.0, None).clicked {
                if let Some(s) = app.selected_adb() {
                    app.send_adb(AdbRequest::StartShizuku { serial: s });
                } else {
                    ui.ctx.toast(
                        Some(Icon::Warning),
                        tr(lang, "Select an ADB device first", "Pilih perangkat ADB terlebih dahulu"),
                    );
                }
            }
            if deck_button(ui, pal, tr(lang, "Battery Info", "Cek Baterai"), BtnVariant::Secondary, None, 28.0, None)
                .clicked
            {
                run_quick(app, "shell dumpsys battery", true);
            }
        });

        ui.space(8.0);
        let term_rect = ui.allocate(vec2(iw, term_h));
        ui.painter().fill(term_rect, Corner::Radius(10.0), pal.stage);
        ui.painter().stroke(term_rect, Corner::Radius(10.0), 1.0, pal.border);

        let lines = app.adb_console.clone();
        let jumped = app.adb_console_seq != app.adb_console_seen_seq;
        app.adb_console_seen_seq = app.adb_console_seq;
        ui.in_rect("adb_console_inner", term_rect.shrink(10.0), |ui| {
            let lw = ui.available_width().max(80.0);
            let st = TextStyle::new(11.5).mono().wrap(lw);
            let mut laid_out = Vec::with_capacity(lines.len());
            let mut total_h = 0.0f32;
            for (i, entry) in lines.iter().enumerate() {
                let col = match entry.kind {
                    ConsoleKind::Error => pal.danger,
                    ConsoleKind::Success => pal.success,
                    ConsoleKind::Command => pal.accent,
                    ConsoleKind::Output => pal.secondary,
                };
                let l = ui.layout_text(&entry.text, &st);
                if i > 0 {
                    total_h += ui.spacing;
                }
                total_h += l.size.y;
                laid_out.push((l, col));
            }
            ScrollArea::new()
                .id("adb_console_scroll")
                .height(term_h - 20.0)
                .follow_bottom(total_h, jumped)
                .show(ui, |ui| {
                    if laid_out.is_empty() {
                        label_wrapped(
                            ui,
                            tr(
                                lang,
                                "Ready for ADB commands. Type a command and press Enter (e.g. adb connect 192.168.1.50, devices -l, shell dumpsys battery).",
                                "Siap menjalankan perintah ADB. Ketik perintah lalu tekan Enter (mis. adb connect 192.168.1.50, devices -l, shell dumpsys battery).",
                            ),
                            11.5,
                            Weight::Regular,
                            pal.faint,
                        );
                    } else {
                        for (l, col) in &laid_out {
                            let r = ui.allocate(vec2(lw, l.size.y));
                            ui.painter().text(r.min, l, *col);
                        }
                    }
                });
        });

        ui.space(8.0);
        let run_w = if iw < 320.0 { 76.0 } else { 98.0 };
        let input_w = (iw - run_w - 10.0).max(90.0);
        let enter_pressed = app.adb_input_focused && ui.ctx.input.key(Key::Enter);
        let mut submit = enter_pressed;
        let mut te_id = None;
        ui.horizontal(|ui| {
            let te = ui.add(
                TextEdit::new(&mut app.adb_cmd_input)
                    .hint(tr(
                        lang,
                        "Type an adb command and press Enter (e.g. adb connect 192.168.1.50)",
                        "Ketik perintah adb lalu tekan Enter (mis. adb connect 192.168.1.50)",
                    ))
                    .width(input_w)
                    .corner(9.0),
            );
            te_id = Some(te.id);
            app.adb_input_focused = te.focused;
            if deck_button(ui, pal, tr(lang, "Run", "Jalankan"), BtnVariant::Primary, Some(run_w), 36.0, Some(Icon::Play))
                .clicked
            {
                submit = true;
            }
        });
        if submit {
            let cmd = app.adb_cmd_input.trim().to_string();
            if !cmd.is_empty() {
                app.adb_cmd_input.clear();
                app.send_adb(AdbRequest::RunShell {
                    serial: app.selected_adb(),
                    raw_command: cmd,
                });
            }
            if enter_pressed
                && let Some(id) = te_id
            {
                ui.ctx.set_focus(Some(id));
                app.adb_input_focused = true;
            }
        }
    });
}
