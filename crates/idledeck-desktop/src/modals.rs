//! Glass modal dialogs for IdleDeck Desktop (called every frame for smooth spring close).

use idledeck_core::adb::AdbRequest;
use idledeck_core::client::ControllerAction;
use idledeck_core::config::{ConnectionKind, DeviceProfile};
use idledeck_proto::{ClientMessage, DEFAULT_PORT, base_slot_label, format_slot_alias};
use rust_glass::context::Cursor;
use rust_glass::prelude::*;

use crate::i18n::tr;
use crate::state::DeskApp;
use crate::theme::Palette;
use crate::widgets::{BtnVariant, deck_button, label_styled, label_wrapped, paint_dot, segmented_row};

pub fn draw_all(app: &mut DeskApp, ctx: &mut Context, pal: Palette) {
    draw_device_switcher(app, ctx, pal);
    draw_add_device(app, ctx, pal);
    draw_rename(app, ctx, pal);
    draw_guard(app, ctx, pal);
    draw_session(app, ctx, pal);
    draw_install_apk(app, ctx, pal);
}

fn draw_device_switcher(app: &mut DeskApp, ctx: &mut Context, pal: Palette) {
    let lang = app.lang();
    let mut open = app.switcher_open;
    let mut close_now = false;
    let mut edit_target: Option<DeviceProfile> = None;
    let mut open_new = false;

    modal(ctx, Id::new("modal_switcher"), &mut open, 440.0, |ui| {
        let w = ui.available_width();
        label_styled(ui, tr(lang, "Select Phone Device", "Pilih Perangkat HP"), 17.0, Weight::Bold, pal.text);
        label_wrapped(
            ui,
            tr(
                lang,
                "Switch between saved Android phones over Tailscale or local Wi-Fi.",
                "Pindah antar HP yang tersimpan lewat Tailscale atau Wi-Fi lokal.",
            ),
            12.0,
            Weight::Regular,
            pal.muted,
        );
        ui.space(10.0);

        let devices = app.config.devices.clone();
        let active_id = app.config.active_device_id.clone();

        if devices.is_empty() {
            let empty = ui.allocate(vec2(w, 60.0));
            ui.painter().fill(empty, Corner::Radius(10.0), pal.input);
            ui.painter().stroke(empty, Corner::Radius(10.0), 1.0, pal.border);
            let l = ui.layout_text(
                tr(lang, "No saved devices yet.", "Belum ada perangkat tersimpan."),
                &TextStyle::new(12.0),
            );
            ui.painter().text_centered(empty, &l, pal.muted, 1.0);
            ui.space(8.0);
        } else {
            for dev in &devices {
                let is_active = active_id.as_deref() == Some(dev.id.as_str());
                let row = ui.allocate(vec2(w, 56.0));
                ui.painter().fill(row, Corner::Radius(10.0), if is_active { pal.raised } else { pal.card });
                ui.painter().stroke(
                    row,
                    Corner::Radius(10.0),
                    if is_active { 1.5 } else { 1.0 },
                    if is_active { pal.accent } else { pal.border },
                );

                let click_r = Rect::from_min_size(row.min, vec2((w - 118.0).max(120.0), 56.0));
                let click_id = ui.make_id(("sw_pick", &dev.id));
                let resp = ui.interact(click_id, click_r, Sense::Click);
                if resp.hovered {
                    ui.ctx.cursor = Cursor::Pointer;
                }
                if resp.clicked {
                    app.config.active_device_id = Some(dev.id.clone());
                    app.save_config(ui.ctx);
                    app.send_action(ControllerAction::ConnectDevice(dev.clone()));
                    close_now = true;
                }

                let t1 = ui.layout_text(&dev.name, &TextStyle::new(13.0).weight(Weight::Semibold));
                let kind_lbl = match dev.kind {
                    ConnectionKind::Tailscale => "Tailscale",
                    ConnectionKind::LocalLan => tr(lang, "Local Wi-Fi", "Wi-Fi Lokal"),
                };
                let sub = format!("{}:{} · {kind_lbl}", dev.host, dev.port);
                let t2 = ui.layout_text(&sub, &TextStyle::new(11.0).mono());
                {
                    let mut p = ui.painter();
                    paint_dot(
                        &mut p,
                        row.min + vec2(14.0, 20.0),
                        3.5,
                        if is_active && app.is_connected() { pal.success } else { pal.faint },
                    );
                    p.text(row.min + vec2(26.0, 11.0), &t1, pal.text);
                    p.text(row.min + vec2(26.0, 31.0), &t2, pal.muted);
                }

                let act_r = Rect::from_min_size(vec2(row.max.x - 112.0, row.min.y + 12.0), vec2(104.0, 32.0));
                let act_id = ui.make_id(("sw_act", &dev.id));
                ui.in_rect(act_id, act_r, |ui| {
                    ui.horizontal(|ui| {
                        if deck_button(ui, pal, "Edit", BtnVariant::Secondary, Some(54.0), 30.0, None).clicked {
                            edit_target = Some(dev.clone());
                        }
                        if deck_button(ui, pal, "", BtnVariant::DangerSoft, Some(36.0), 30.0, Some(Icon::Trash))
                            .clicked
                        {
                            app.config.remove_device(&dev.id);
                            app.save_config(ui.ctx);
                            ui.ctx.toast(
                                Some(Icon::Info),
                                format!("{} '{}'", tr(lang, "Removed device", "Perangkat dihapus:"), dev.name),
                            );
                        }
                    });
                });
                ui.space(6.0);
            }
        }

        ui.space(6.0);
        ui.horizontal(|ui| {
            if deck_button(ui, pal, tr(lang, "Add Phone", "Tambah HP"), BtnVariant::Primary, None, 36.0, Some(Icon::Plus))
                .clicked
            {
                open_new = true;
            }
            if app.is_connected()
                && deck_button(ui, pal, tr(lang, "Disconnect", "Putuskan"), BtnVariant::DangerSoft, None, 36.0, None)
                    .clicked
            {
                app.send_action(ControllerAction::Disconnect);
                close_now = true;
            }
        });
        ui.space(6.0);
        ui.horizontal_right(|ui| {
            if deck_button(ui, pal, tr(lang, "Close", "Tutup"), BtnVariant::Ghost, Some(84.0), 32.0, None).clicked {
                close_now = true;
            }
        });
    });

    if close_now {
        open = false;
    }
    app.switcher_open = open;
    if let Some(dev) = edit_target {
        app.open_add_device_modal(Some(&dev));
    } else if open_new {
        app.open_add_device_modal(None);
    }
}

fn draw_add_device(app: &mut DeskApp, ctx: &mut Context, pal: Palette) {
    let lang = app.lang();
    let mut open = app.add_device.open;
    let mut close_now = false;
    let mut do_test = false;
    let mut do_save = false;

    modal(ctx, Id::new("modal_add_device"), &mut open, 470.0, |ui| {
        let w = ui.available_width();
        let is_edit = app.add_device.editing_id.is_some();
        label_styled(
            ui,
            if is_edit {
                tr(lang, "Edit Phone Device", "Edit Perangkat HP")
            } else {
                tr(lang, "Add Phone Device", "Tambah Perangkat HP")
            },
            17.5,
            Weight::Bold,
            pal.text,
        );
        label_wrapped(
            ui,
            tr(
                lang,
                "Enter your phone's Tailscale IP (remote) or local Wi-Fi IP along with the 6-digit PIN from IdleDeck Android.",
                "Masukkan alamat IP Tailscale (jarak jauh) atau IP Wi-Fi lokal beserta PIN 6 digit dari IdleDeck Android.",
            ),
            12.0,
            Weight::Regular,
            pal.muted,
        );
        ui.space(10.0);

        let kind_idx = match app.add_device.kind {
            ConnectionKind::Tailscale => 0,
            ConnectionKind::LocalLan => 1,
        };
        let kinds = [
            tr(lang, "Tailscale (Remote)", "Tailscale (Jarak Jauh)"),
            tr(lang, "Local Wi-Fi", "Wi-Fi Lokal"),
        ];
        if let Some(i) = segmented_row(ui, pal, &kinds, kind_idx, w, 36.0) {
            app.add_device.kind = if i == 0 {
                ConnectionKind::Tailscale
            } else {
                ConnectionKind::LocalLan
            };
        }

        ui.space(10.0);
        label_styled(ui, tr(lang, "Device Name", "Nama Perangkat"), 12.0, Weight::Semibold, pal.secondary);
        if ui
            .add(
                TextEdit::new(&mut app.add_device.name)
                    .hint(tr(lang, "e.g. Android Phone", "mis. HP Android"))
                    .width(w)
                    .corner(9.0),
            )
            .submitted
        {
            do_save = true;
        }

        ui.space(8.0);
        let port_w = 104.0;
        let host_w = (w - port_w - 8.0).max(160.0);
        ui.horizontal(|ui| {
            ui.vertical(host_w, |ui| {
                let host_hint = match app.add_device.kind {
                    ConnectionKind::Tailscale => "100.64.0.10",
                    ConnectionKind::LocalLan => "192.168.1.50",
                };
                label_styled(ui, tr(lang, "IP / Host", "IP / Host"), 12.0, Weight::Semibold, pal.secondary);
                if ui
                    .add(
                        TextEdit::new(&mut app.add_device.host)
                            .hint(host_hint)
                            .width(host_w)
                            .corner(9.0),
                    )
                    .submitted
                {
                    do_save = true;
                }
            });
            ui.vertical(port_w, |ui| {
                label_styled(ui, "Port", 12.0, Weight::Semibold, pal.secondary);
                if ui
                    .add(
                        TextEdit::new(&mut app.add_device.port_text)
                            .hint("8765")
                            .width(port_w)
                            .corner(9.0),
                    )
                    .submitted
                {
                    do_save = true;
                }
            });
        });

        ui.space(8.0);
        label_styled(
            ui,
            tr(lang, "Access PIN (6 digits from IdleDeck Android)", "PIN Akses (6 digit dari IdleDeck HP)"),
            12.0,
            Weight::Semibold,
            pal.secondary,
        );
        ui.horizontal(|ui| {
            let pw = (w - 46.0).max(140.0);
            let mut te = TextEdit::new(&mut app.add_device.pin)
                .hint("000000")
                .width(pw)
                .corner(9.0);
            if !app.add_device.show_pin {
                te = te.password();
            }
            if ui.add(te).submitted {
                do_save = true;
            }
            let eye_ic = if app.add_device.show_pin { Icon::EyeOff } else { Icon::Eye };
            if deck_button(ui, pal, "", BtnVariant::Secondary, Some(38.0), 36.0, Some(eye_ic)).clicked {
                app.add_device.show_pin = !app.add_device.show_pin;
            }
        });

        if let Some((ok, summary, detail)) = &app.add_device.test_status {
            ui.space(10.0);
            let box_r = ui.allocate(vec2(w, 54.0));
            let bg = if *ok { pal.success_bg } else { pal.danger_bg };
            let bc = if *ok { pal.success_border } else { pal.danger_border };
            let fg = if *ok { pal.success } else { pal.danger };
            ui.painter().fill(box_r, Corner::Radius(10.0), bg);
            ui.painter().stroke(box_r, Corner::Radius(10.0), 1.0, bc);
            let l1 = ui.layout_text(summary, &TextStyle::new(12.0).weight(Weight::Bold));
            let l2 = ui.layout_text(detail, &TextStyle::new(11.0).wrap((w - 24.0).max(100.0)));
            let mut p = ui.painter();
            p.text(box_r.min + vec2(12.0, 9.0), &l1, fg);
            p.text(box_r.min + vec2(12.0, 28.0), &l2, pal.secondary);
        }

        ui.space(14.0);
        ui.horizontal(|ui| {
            if deck_button(
                ui,
                pal,
                tr(lang, "Test Connection", "Tes Koneksi"),
                BtnVariant::Secondary,
                None,
                36.0,
                Some(Icon::Wifi),
            )
            .clicked
            {
                do_test = true;
            }
            let gap = (ui.available_width() - 252.0).max(8.0);
            ui.space(gap);
            if deck_button(ui, pal, tr(lang, "Cancel", "Batal"), BtnVariant::Ghost, Some(78.0), 36.0, None).clicked {
                close_now = true;
            }
            if deck_button(
                ui,
                pal,
                tr(lang, "Save & Connect", "Simpan & Hubungkan"),
                BtnVariant::Primary,
                Some(164.0),
                36.0,
                None,
            )
            .clicked
            {
                do_save = true;
            }
        });
    });

    if close_now {
        open = false;
    }

    if do_test || do_save {
        let host = app.add_device.host.trim().to_string();
        if host.is_empty() {
            app.add_device.test_status = Some((
                false,
                tr(lang, "IP / Host is required", "IP / Host belum diisi").into(),
                tr(lang, "Enter your phone's Tailscale or local Wi-Fi IP address.", "Masukkan IP Tailscale atau Wi-Fi lokal HP Anda.").into(),
            ));
        } else {
            let port = app
                .add_device
                .port_text
                .trim()
                .parse::<u16>()
                .unwrap_or(DEFAULT_PORT);
            let name = if app.add_device.name.trim().is_empty() {
                host.clone()
            } else {
                app.add_device.name.trim().to_string()
            };
            let profile = DeviceProfile {
                id: app.add_device.editing_id.clone().unwrap_or_default(),
                name,
                host,
                port,
                pin: app.add_device.pin.trim().to_string(),
                kind: app.add_device.kind,
            };
            if do_test {
                app.add_device.test_status = Some((
                    true,
                    tr(lang, "Testing connection...", "Menguji koneksi ke HP...").into(),
                    profile.ws_url(),
                ));
                app.send_action(ControllerAction::TestDevice(profile));
            } else {
                app.config.upsert_device(profile.clone());
                app.save_config(ctx);
                app.send_action(ControllerAction::ConnectDevice(profile));
                open = false;
            }
        }
    }

    app.add_device.open = open;
}

fn draw_rename(app: &mut DeskApp, ctx: &mut Context, pal: Palette) {
    let lang = app.lang();
    let mut open = app.rename.open;
    let mut close_now = false;
    let mut do_reset = false;
    let mut do_save = false;

    modal(ctx, Id::new("modal_rename"), &mut open, 440.0, |ui| {
        let w = ui.available_width();
        let title = format!("{} · {}", tr(lang, "Rename Slot", "Ubah Nama"), app.rename.default_name);
        label_styled(ui, &title, 17.0, Weight::Bold, pal.text);
        label_wrapped(
            ui,
            tr(
                lang,
                "The account label appears in Live Grid, Slots & Accounts, and Discord Webhook reports.",
                "Nama akun akan tampil di Live Grid, Slot & Akun, serta laporan Discord Webhook.",
            ),
            12.0,
            Weight::Regular,
            pal.muted,
        );
        ui.space(10.0);

        label_styled(ui, tr(lang, "Account Name", "Nama Akun"), 12.0, Weight::Semibold, pal.secondary);
        if ui
            .add(
                TextEdit::new(&mut app.rename.account_input)
                    .hint(tr(lang, "e.g. AccountName", "mis. NamaAkun"))
                    .width(w)
                    .corner(9.0),
            )
            .submitted
        {
            do_save = true;
        }

        ui.space(8.0);
        let base = base_slot_label(&app.rename.default_name);
        let cb_lbl = format!("{}: {base} ({})", tr(lang, "Auto-format", "Format otomatis"), tr(lang, "name", "nama"));
        ui.add(Checkbox::new(&mut app.rename.keep_prefix, &cb_lbl).width(w));

        ui.space(8.0);
        let preview = format_slot_alias(
            &app.rename.default_name,
            &app.rename.account_input,
            app.rename.keep_prefix,
        );
        let shown = if preview.is_empty() {
            app.rename.default_name.clone()
        } else {
            preview
        };
        let pv_r = ui.allocate(vec2(w, 40.0));
        ui.painter().fill(pv_r, Corner::Radius(9.0), pal.input);
        ui.painter().stroke(pv_r, Corner::Radius(9.0), 1.0, pal.border);
        let pv_l = ui.layout_text(
            &format!("{}:  {shown}", tr(lang, "Preview", "Tampil sebagai")),
            &TextStyle::new(12.5).weight(Weight::Semibold),
        );
        ui.painter().text(
            vec2(pv_r.min.x + 12.0, pv_r.center().y - pv_l.size.y * 0.5),
            &pv_l,
            pal.text,
        );

        ui.space(14.0);
        ui.horizontal(|ui| {
            if deck_button(ui, pal, tr(lang, "Reset", "Reset Default"), BtnVariant::DangerSoft, None, 36.0, None).clicked
            {
                do_reset = true;
            }
            let gap = (ui.available_width() - 180.0).max(8.0);
            ui.space(gap);
            if deck_button(ui, pal, tr(lang, "Cancel", "Batal"), BtnVariant::Ghost, Some(76.0), 36.0, None).clicked {
                close_now = true;
            }
            if deck_button(ui, pal, tr(lang, "Save", "Simpan"), BtnVariant::Primary, Some(92.0), 36.0, None).clicked {
                do_save = true;
            }
        });
    });

    if close_now {
        open = false;
    }

    if do_reset {
        app.send_cmd(ClientMessage::SetAlias {
            slot_id: app.rename.slot_id,
            alias: String::new(),
        });
        ctx.toast(Some(Icon::Check), tr(lang, "Slot name reset to default", "Nama slot dikembalikan ke default"));
        open = false;
    } else if do_save {
        let alias = format_slot_alias(
            &app.rename.default_name,
            &app.rename.account_input,
            app.rename.keep_prefix,
        );
        app.send_cmd(ClientMessage::SetAlias {
            slot_id: app.rename.slot_id,
            alias,
        });
        ctx.toast(Some(Icon::Check), tr(lang, "Slot name updated", "Nama slot diperbarui"));
        open = false;
    }

    app.rename.open = open;
}

fn draw_guard(app: &mut DeskApp, ctx: &mut Context, pal: Palette) {
    let lang = app.lang();
    let mut open = app.guard_modal.open;
    let mut close_now = false;
    let mut submit_enabled: Option<bool> = None;

    modal(ctx, Id::new("modal_guard"), &mut open, 500.0, |ui| {
        let w = ui.available_width();
        label_styled(
            ui,
            tr(lang, "Auto-Recovery & Server Rejoin", "Pulih & Auto-Rejoin Server"),
            17.5,
            Weight::Bold,
            pal.text,
        );
        label_wrapped(
            ui,
            tr(
                lang,
                "Primary slots recover first via the Private Server link, then secondary clone slots follow via target usernames.",
                "Slot utama dipulihkan lebih dulu via Link Private Server, lalu slot klon mengikuti via daftar username target.",
            ),
            12.0,
            Weight::Regular,
            pal.muted,
        );
        ui.space(10.0);

        label_styled(ui, tr(lang, "Private Server Link (VIP)", "Link Private Server (VIP)"), 12.0, Weight::Semibold, pal.secondary);
        if ui
            .add(
                TextEdit::new(&mut app.guard_modal.vip_link)
                    .hint("https://www.roblox.com/share?code=...")
                    .width(w)
                    .corner(9.0),
            )
            .submitted
        {
            submit_enabled = Some(true);
        }

        ui.space(8.0);
        label_styled(
            ui,
            tr(
                lang,
                "Target Usernames / Display Names (comma separated for backups)",
                "Username / Display Name Target (pisahkan koma untuk cadangan)",
            ),
            12.0,
            Weight::Semibold,
            pal.secondary,
        );
        if ui
            .add(
                TextEdit::new(&mut app.guard_modal.usernames)
                    .hint("e.g. PlayerOne, PlayerTwo")
                    .width(w)
                    .corner(9.0),
            )
            .submitted
        {
            submit_enabled = Some(true);
        }

        ui.space(10.0);
        ui.add(
            Toggle::new(&mut app.guard_modal.enabled)
                .label(tr(lang, "Enable automatic recovery monitoring", "Aktifkan pemantauan Pulih otomatis"))
                .tint(pal.success),
        );

        ui.space(14.0);
        ui.horizontal(|ui| {
            if deck_button(ui, pal, tr(lang, "Disable", "Matikan"), BtnVariant::DangerSoft, None, 36.0, None).clicked {
                submit_enabled = Some(false);
            }
            let gap = (ui.available_width() - 242.0).max(8.0);
            ui.space(gap);
            if deck_button(ui, pal, tr(lang, "Cancel", "Batal"), BtnVariant::Ghost, Some(74.0), 36.0, None).clicked {
                close_now = true;
            }
            if deck_button(
                ui,
                pal,
                tr(lang, "Save & Enable", "Simpan & Aktifkan"),
                BtnVariant::Primary,
                Some(156.0),
                36.0,
                None,
            )
            .clicked
            {
                submit_enabled = Some(true);
            }
        });
    });

    if close_now {
        open = false;
    }

    if let Some(en) = submit_enabled {
        app.send_cmd(ClientMessage::SetGuard {
            enabled: en,
            vip_link: app.guard_modal.vip_link.trim().to_string(),
            usernames: app.guard_modal.usernames.trim().to_string(),
        });
        ctx.toast(
            Some(Icon::Check),
            if en {
                tr(lang, "Auto-Recovery enabled", "Sistem Pulih diaktifkan")
            } else {
                tr(lang, "Auto-Recovery disabled", "Sistem Pulih dimatikan")
            },
        );
        open = false;
    }

    app.guard_modal.open = open;
}

fn draw_session(app: &mut DeskApp, ctx: &mut Context, pal: Palette) {
    let lang = app.lang();
    let mut open = app.session_modal.open;
    let mut close_now = false;
    let mut do_save = false;

    modal(ctx, Id::new("modal_session"), &mut open, 510.0, |ui| {
        let w = ui.available_width();
        let title = format!("{} · {}", tr(lang, "Session Options", "Opsi Sesi"), app.session_modal.default_name);
        label_styled(ui, &title, 17.0, Weight::Bold, pal.text);
        ui.space(8.0);

        label_styled(ui, tr(lang, "Account Name", "Nama Akun Slot"), 12.0, Weight::Semibold, pal.secondary);
        if ui
            .add(
                TextEdit::new(&mut app.session_modal.account_input)
                    .hint(tr(lang, "Leave blank for default name", "Kosongkan untuk nama default"))
                    .width(w)
                    .corner(9.0),
            )
            .submitted
        {
            do_save = true;
        }
        let base = base_slot_label(&app.session_modal.default_name);
        ui.add(
            Checkbox::new(
                &mut app.session_modal.keep_prefix,
                &format!("Format: {base} ({})", tr(lang, "name", "nama")),
            )
            .width(w),
        );

        ui.space(8.0);
        label_styled(ui, tr(lang, "Virtual Display Resolution", "Resolusi Virtual Display"), 12.0, Weight::Semibold, pal.secondary);
        if let Some(i) = segmented_row(
            ui,
            pal,
            &["640×360", "480×270", "1280×720 HD"],
            app.session_modal.size_idx.min(2),
            w,
            34.0,
        ) {
            app.session_modal.size_idx = i;
        }

        ui.space(8.0);
        label_styled(ui, tr(lang, "Auto-Reconnect Delay", "Jeda Auto-Reconnect"), 12.0, Weight::Semibold, pal.secondary);
        if let Some(i) = segmented_row(
            ui,
            pal,
            &["30s", "45s", "1m", "2m", "5m"],
            app.session_modal.delay_idx.min(4),
            w,
            34.0,
        ) {
            app.session_modal.delay_idx = i;
        }

        ui.space(8.0);
        label_styled(ui, tr(lang, "Reconnect Retry Limit", "Batas Percobaan Reconnect"), 12.0, Weight::Semibold, pal.secondary);
        let r_idx = app.session_modal.retry_limit.clamp(1, 5) as usize - 1;
        if let Some(i) = segmented_row(ui, pal, &["1×", "2×", "3×", "4×", "5×"], r_idx, w, 34.0) {
            app.session_modal.retry_limit = (i + 1) as u32;
        }

        ui.space(8.0);
        ui.add(
            Checkbox::new(
                &mut app.session_modal.paused,
                tr(lang, "Pause auto-reconnect for this slot", "Jeda auto-reconnect khusus slot ini"),
            )
            .width(w),
        );

        if app.session_modal.is_native {
            ui.space(8.0);
            label_styled(
                ui,
                tr(lang, "Custom Game / Private Server Link (Optional)", "Link Game / Private Server Khusus (Opsional)"),
                12.0,
                Weight::Semibold,
                pal.secondary,
            );
            if ui
                .add(
                    TextEdit::new(&mut app.session_modal.game_link)
                        .hint("https://www.roblox.com/share?code=...")
                        .width(w)
                        .corner(9.0),
                )
                .submitted
            {
                do_save = true;
            }
        }

        ui.space(14.0);
        ui.horizontal_right(|ui| {
            if deck_button(ui, pal, tr(lang, "Cancel", "Batal"), BtnVariant::Ghost, Some(80.0), 36.0, None).clicked {
                close_now = true;
            }
            if deck_button(ui, pal, tr(lang, "Save Options", "Simpan Opsi"), BtnVariant::Primary, Some(122.0), 36.0, None)
                .clicked
            {
                do_save = true;
            }
        });
    });

    if close_now {
        open = false;
    }

    if do_save {
        let waits = [30u32, 45, 60, 120, 300];
        let delay_sec = waits[app.session_modal.delay_idx.min(waits.len() - 1)];
        let alias = format_slot_alias(
            &app.session_modal.default_name,
            &app.session_modal.account_input,
            app.session_modal.keep_prefix,
        );
        app.send_cmd(ClientMessage::SetAlias {
            slot_id: app.session_modal.slot_id,
            alias,
        });
        app.send_cmd(ClientMessage::SetSessionOptions {
            slot_id: app.session_modal.slot_id,
            size_idx: app.session_modal.size_idx.min(2),
            delay_sec,
            retry_limit: app.session_modal.retry_limit.clamp(1, 5),
            paused: app.session_modal.paused,
            game_link: app.session_modal.game_link.trim().to_string(),
        });
        ctx.toast(Some(Icon::Check), tr(lang, "Session options saved", "Opsi sesi disimpan"));
        open = false;
    }

    app.session_modal.open = open;
}

fn draw_install_apk(app: &mut DeskApp, ctx: &mut Context, pal: Palette) {
    let lang = app.lang();
    let mut open = app.install_apk.open;
    let mut close_now = false;
    let mut do_install = false;

    modal(ctx, Id::new("modal_install_apk"), &mut open, 480.0, |ui| {
        let w = ui.available_width();
        label_styled(ui, "Install APK via ADB", 17.0, Weight::Bold, pal.text);
        label_styled(
            ui,
            &format!("{}: {}", tr(lang, "Target device", "Perangkat target"), app.install_apk.serial),
            12.0,
            Weight::Medium,
            pal.muted,
        );
        ui.space(10.0);

        label_styled(ui, tr(lang, "APK File Path", "Path File APK"), 12.0, Weight::Semibold, pal.secondary);
        if ui
            .add(
                TextEdit::new(&mut app.install_apk.apk_path)
                    .hint(r"C:\path\to\app-release.apk")
                    .width(w)
                    .corner(9.0),
            )
            .submitted
        {
            do_install = true;
        }

        ui.space(8.0);
        ui.add(
            Checkbox::new(
                &mut app.install_apk.clean_install,
                tr(lang, "Clean install (close running sessions before installing)", "Clean Install (tutup sesi lama sebelum pasang)"),
            )
            .width(w),
        );
        ui.add(
            Checkbox::new(
                &mut app.install_apk.auto_shizuku,
                tr(lang, "Auto-start Shizuku after installation", "Jalankan Shizuku otomatis setelah install"),
            )
            .width(w),
        );

        ui.space(14.0);
        ui.horizontal_right(|ui| {
            if deck_button(ui, pal, tr(lang, "Cancel", "Batal"), BtnVariant::Ghost, Some(80.0), 36.0, None).clicked {
                close_now = true;
            }
            if deck_button(
                ui,
                pal,
                tr(lang, "Install Now", "Install Sekarang"),
                BtnVariant::Primary,
                Some(144.0),
                36.0,
                Some(Icon::Download),
            )
            .clicked
            {
                do_install = true;
            }
        });
    });

    if close_now {
        open = false;
    }

    if do_install {
        let path = app.install_apk.apk_path.trim().to_string();
        if path.is_empty() {
            ctx.toast(
                Some(Icon::Warning),
                tr(lang, "Enter an .apk file path first", "Masukkan path file .apk terlebih dahulu"),
            );
        } else {
            app.config.scrcpy.last_apk_path = path.clone();
            app.config.scrcpy.clean_install = app.install_apk.clean_install;
            app.config.scrcpy.auto_start_shizuku = app.install_apk.auto_shizuku;
            app.save_config(ctx);
            app.send_adb(AdbRequest::InstallApk {
                serial: app.install_apk.serial.clone(),
                apk_path: path,
                clean_install: app.install_apk.clean_install,
                auto_shizuku: app.install_apk.auto_shizuku,
            });
            ctx.toast(
                Some(Icon::Info),
                tr(lang, "APK installation started — check ADB Terminal", "Install APK dimulai — pantau di Terminal ADB"),
            );
            open = false;
        }
    }

    app.install_apk.open = open;
}
