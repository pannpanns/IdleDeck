//! Anime Pixel Legends — Per-Account Inventory, Gems & Raid Loot Tracker view.

use idledeck_core::apl_tracker::{
    APL_RAID_CATALOG, ItemRarity, RaidBoss, find_item_def, format_commas, format_signed_commas,
};
use rust_glass::prelude::*;

use crate::i18n::tr;
use crate::state::DeskApp;
use crate::theme::Palette;
use crate::widgets::{
    BtnVariant, deck_button, label_styled, label_wrapped, matte_card, paint_dot, segmented_row, two_columns_top,
};

pub fn draw(ui: &mut Ui, app: &mut DeskApp, pal: Palette) {
    let lang = app.lang();
    let total_w = ui.available_width().max(420.0);

    // Sync any connected slots into apl_store so every account appears cleanly by alias
    for slot in &app.engine.slots {
        app.apl_store.ensure_account(slot.slot_id, slot.display_title());
    }

    // Header Row
    let hdr = ui.allocate(vec2(total_w, 42.0));
    let hdr_id = ui.make_id("inv_hdr");
    ui.in_rect(hdr_id, hdr, |ui| {
        ui.horizontal(|ui| {
            label_styled(
                ui,
                tr(lang, "Inventory & Gems", "Inventaris & Gems"),
                20.0,
                Weight::Bold,
                pal.text,
            );
            ui.space(6.0);
            label_styled(ui, "·  Anime Pixel Legends", 12.5, Weight::Medium, pal.muted);

            let btns_w = 136.0 + 124.0 + 122.0 + 2.0 * 8.0;
            let spacer = (ui.available_width() - btns_w).max(12.0);
            ui.space(spacer);

            let auto_var = if app.config.auto_scan_apl {
                BtnVariant::Success
            } else {
                BtnVariant::Secondary
            };
            let auto_lbl = if app.config.auto_scan_apl {
                tr(lang, "Auto-Scan: ON", "Auto-Scan: ON")
            } else {
                tr(lang, "Auto-Scan: OFF", "Auto-Scan: OFF")
            };
            if deck_button(ui, pal, auto_lbl, auto_var, Some(136.0), 34.0, None).clicked {
                app.config.auto_scan_apl = !app.config.auto_scan_apl;
                app.save_config(ui.ctx);
            }

            if deck_button(
                ui,
                pal,
                tr(lang, "Scan All Now", "Scan Semua"),
                BtnVariant::Primary,
                Some(124.0),
                34.0,
                Some(Icon::Refresh),
            )
            .clicked
            {
                let n = app.trigger_apl_scan_all();
                if n > 0 {
                    ui.ctx.toast(
                        Some(Icon::Check),
                        format!(
                            "{} {n} {}",
                            tr(lang, "Scanning", "Memindai"),
                            tr(lang, "active slot(s)...", "slot aktif...")
                        ),
                    );
                } else {
                    ui.ctx.toast(
                        Some(Icon::Info),
                        tr(
                            lang,
                            "No live slot frames received yet. Open Live Grid with active slots first.",
                            "Belum ada frame slot aktif. Buka Live Grid dengan slot berjalan terlebih dahulu.",
                        ),
                    );
                }
            }

            if deck_button(
                ui,
                pal,
                tr(lang, "Reset Gain", "Reset Sesi"),
                BtnVariant::Secondary,
                Some(122.0),
                34.0,
                None,
            )
            .clicked
            {
                app.apl_store.reset_session_baselines();
                ui.ctx.toast(
                    Some(Icon::Check),
                    tr(lang, "Session gem gain baseline reset", "Baseline kenaikan gems sesi direset"),
                );
            }
        });
    });

    ui.space(10.0);

    // 4-Tile Combined Summary Strip (All Accounts)
    draw_summary_strip(ui, app, pal, total_w);
    ui.space(12.0);

    // Account Switcher Bar ("All Accounts" + one tab per account)
    let account_list: Vec<(i32, String)> = app
        .apl_store
        .accounts
        .values()
        .map(|a| (a.slot_id, a.account_name.clone()))
        .collect();

    if !account_list.is_empty() {
        let mut tab_labels: Vec<String> = Vec::with_capacity(account_list.len() + 1);
        tab_labels.push(tr(lang, "All Accounts", "Semua Akun").to_string());
        for (_, name) in &account_list {
            tab_labels.push(name.clone());
        }
        let label_refs: Vec<&str> = tab_labels.iter().map(|s| s.as_str()).collect();
        let cur_idx = match app.apl_selected_slot {
            None => 0,
            Some(sid) => account_list
                .iter()
                .position(|(id, _)| *id == sid)
                .map(|p| p + 1)
                .unwrap_or(0),
        };
        if let Some(picked) = segmented_row(ui, pal, &label_refs, cur_idx, total_w, 36.0) {
            if picked == 0 {
                app.apl_selected_slot = None;
            } else if let Some((sid, _)) = account_list.get(picked - 1) {
                app.apl_selected_slot = Some(*sid);
                if let Some(acc) = app.apl_store.accounts.get(sid) {
                    app.apl_blue_draft = acc.blue_gems.map(|v| v.to_string()).unwrap_or_default();
                    app.apl_pink_draft = acc.pink_gems.map(|v| v.to_string()).unwrap_or_default();
                }
            }
        }
        ui.space(12.0);
    }

    if let Some(selected_sid) = app.apl_selected_slot {
        if total_w >= 860.0 {
            two_columns_top(
                ui,
                app,
                total_w,
                0.62,
                14.0,
                |ui, app, lw| draw_single_account_detail(ui, app, pal, selected_sid, lw),
                |ui, app, rw| draw_drop_feed_card(ui, app, pal, Some(selected_sid), rw, 520.0),
            );
        } else {
            draw_single_account_detail(ui, app, pal, selected_sid, total_w);
            ui.space(12.0);
            draw_drop_feed_card(ui, app, pal, Some(selected_sid), total_w, 300.0);
        }
    } else if total_w >= 860.0 {
        two_columns_top(
            ui,
            app,
            total_w,
            0.62,
            14.0,
            |ui, app, lw| draw_all_accounts_list(ui, app, pal, lw),
            |ui, app, rw| draw_drop_feed_card(ui, app, pal, None, rw, 520.0),
        );
    } else {
        draw_all_accounts_list(ui, app, pal, total_w);
        ui.space(12.0);
        draw_drop_feed_card(ui, app, pal, None, total_w, 300.0);
    }
}

fn draw_summary_strip(ui: &mut Ui, app: &DeskApp, pal: Palette, total_w: f32) {
    let lang = app.lang();
    let has_any_blue = app.apl_store.accounts.values().any(|a| a.blue_gems.is_some());
    let has_any_pink = app.apl_store.accounts.values().any(|a| a.pink_gems.is_some());
    let blue_val = if has_any_blue {
        format_commas(app.apl_store.total_blue_gems())
    } else {
        "—".into()
    };
    let blue_sub = if has_any_blue {
        format!(
            "{}: {}",
            tr(lang, "Session", "Sesi"),
            format_signed_commas(app.apl_store.total_session_blue_gain())
        )
    } else {
        tr(lang, "Waiting for top-right HUD scan", "Menunggu scan HUD pojok kanan").into()
    };
    let pink_val = if has_any_pink {
        format_commas(app.apl_store.total_pink_gems())
    } else {
        "—".into()
    };
    let secret_cnt = app.apl_store.total_by_rarity(ItemRarity::Secret);
    let mythic_cnt = app.apl_store.total_by_rarity(ItemRarity::Mythic);
    let total_items = app.apl_store.total_items_all();
    let acct_count = app.apl_store.accounts.len();

    let tiles = [
        (
            tr(lang, "TOTAL BLUE GEMS", "TOTAL BLUE GEMS"),
            blue_val,
            blue_sub,
            Color::hex(0x38BDF8),
        ),
        (
            tr(lang, "TOTAL PINK GEMS", "TOTAL PINK GEMS"),
            pink_val,
            tr(lang, "Paid Gems across accounts", "Paid Gems seluruh akun").into(),
            Color::hex(0xF472B6),
        ),
        (
            tr(lang, "SECRET & MYTHIC", "SECRET & MYTHIC"),
            format!("{secret_cnt} / {mythic_cnt}"),
            tr(lang, "Secret / Mythic raid gear", "Gear raid Secret / Mythic").into(),
            Color::hex(0xFBBF24),
        ),
        (
            tr(lang, "TOTAL RAID DROPS", "TOTAL DROP RAID"),
            format!("{total_items}"),
            format!("{acct_count} {}", tr(lang, "tracked account(s)", "akun dipantau")),
            pal.success,
        ),
    ];

    let gap = 10.0;
    let cw = ((total_w - gap * 3.0) / 4.0).max(130.0);
    let row = ui.allocate(vec2(total_w, 82.0));
    for (i, (lbl, val, sub, accent_col)) in tiles.iter().enumerate() {
        let r = Rect::from_min_size(vec2(row.min.x + i as f32 * (cw + gap), row.min.y), vec2(cw, 82.0));
        let l1 = ui.layout_text(lbl, &TextStyle::new(9.5).weight(Weight::Bold));
        let l2 = ui.layout_text(val, &TextStyle::new(19.0).weight(Weight::Bold));
        let l3 = ui.layout_text(sub, &TextStyle::new(10.5).weight(Weight::Medium));
        let mut p = ui.painter();
        p.fill(r, Corner::Radius(12.0), pal.card);
        p.stroke(r, Corner::Radius(12.0), 1.0, pal.border);
        paint_dot(&mut p, r.min + vec2(14.0, 16.5), 3.0, *accent_col);
        p.text(r.min + vec2(23.0, 11.0), &l1, pal.muted);
        p.text(r.min + vec2(14.0, 30.0), &l2, pal.text);
        p.text(r.min + vec2(14.0, 58.0), &l3, pal.faint);
    }
}

fn draw_all_accounts_list(ui: &mut Ui, app: &mut DeskApp, pal: Palette, col_w: f32) {
    let lang = app.lang();
    let accounts: Vec<_> = app.apl_store.accounts.values().cloned().collect();
    if accounts.is_empty() {
        matte_card(ui, pal, col_w, 14.0, |ui| {
            label_styled(
                ui,
                tr(lang, "No Accounts Tracked Yet", "Belum Ada Akun Terdeteksi"),
                15.0,
                Weight::Bold,
                pal.text,
            );
            ui.space(6.0);
            label_wrapped(
                ui,
                tr(
                    lang,
                    "Connect your Android phone and open Live Grid so each account slot (with its custom alias) appears here automatically with separate Gems and Raid Drops.",
                    "Hubungkan HP Android dan buka Live Grid agar setiap akun (sesuai nama aliasnya) muncul terpisah di sini lengkap dengan Gems dan drop Raid.",
                ),
                12.5,
                Weight::Regular,
                pal.muted,
            );
        });
        return;
    }

    for acc in accounts {
        let sid = acc.slot_id;
        let is_live = app.engine.slots.iter().any(|s| s.slot_id == sid && s.on_vd && s.live);
        matte_card(ui, pal, col_w, 14.0, |ui| {
            let iw = ui.available_width();
            let hdr = ui.allocate(vec2(iw, 32.0));
            let hid = ui.make_id(("apl_acc_hdr", sid));
            ui.in_rect(hid, hdr, |ui| {
                ui.horizontal(|ui| {
                    let dot_box = ui.allocate(vec2(10.0, 20.0));
                    paint_dot(&mut ui.painter(), dot_box.center(), 3.5, if is_live { pal.success } else { pal.faint });
                    label_styled(ui, &acc.account_name, 14.5, Weight::Bold, pal.text);
                    if !acc.last_scan_hms.is_empty() {
                        ui.space(6.0);
                        label_styled(ui, &format!("· {}", acc.last_scan_hms), 11.0, Weight::Regular, pal.faint);
                    }
                    let btns_w = 78.0 + 106.0 + 8.0;
                    let sp = (ui.available_width() - btns_w).max(8.0);
                    ui.space(sp);

                    if deck_button(ui, pal, tr(lang, "Scan", "Scan"), BtnVariant::Secondary, Some(78.0), 30.0, None)
                        .clicked
                    {
                        if app.trigger_apl_scan_slot(sid) {
                            ui.ctx.toast(Some(Icon::Check), format!("Scanning {}...", acc.account_name));
                        } else {
                            ui.ctx.toast(
                                Some(Icon::Info),
                                tr(lang, "Slot has no live frame yet", "Slot belum memiliki frame live"),
                            );
                        }
                    }
                    if deck_button(
                        ui,
                        pal,
                        tr(lang, "Manage Loot", "Kelola Item"),
                        BtnVariant::Primary,
                        Some(106.0),
                        30.0,
                        None,
                    )
                    .clicked
                    {
                        app.apl_selected_slot = Some(sid);
                        app.apl_blue_draft = acc.blue_gems.map(|v| v.to_string()).unwrap_or_default();
                        app.apl_pink_draft = acc.pink_gems.map(|v| v.to_string()).unwrap_or_default();
                    }
                });
            });

            ui.space(8.0);

            // Per-Account Gems Row
            let blue_txt = acc
                .blue_gems
                .map(format_commas)
                .unwrap_or_else(|| "—".into());
            let delta_txt = acc
                .blue_gems_delta()
                .map(|d| format!(" ({})", format_signed_commas(d)))
                .unwrap_or_default();
            let pink_txt = acc
                .pink_gems
                .map(format_commas)
                .unwrap_or_else(|| "—".into());

            ui.horizontal(|ui| {
                let b_dot = ui.allocate(vec2(10.0, 18.0));
                paint_dot(&mut ui.painter(), b_dot.center(), 3.5, Color::hex(0x38BDF8));
                label_styled(ui, &format!("Blue Gems: {blue_txt}{delta_txt}"), 12.5, Weight::Semibold, pal.text);
                ui.space(18.0);
                let p_dot = ui.allocate(vec2(10.0, 18.0));
                paint_dot(&mut ui.painter(), p_dot.center(), 3.5, Color::hex(0xF472B6));
                label_styled(ui, &format!("Pink Gems: {pink_txt}"), 12.5, Weight::Semibold, pal.secondary);
            });

            ui.space(8.0);

            // Obtained Raid Items summary for this account
            if acc.items.is_empty() {
                label_styled(
                    ui,
                    tr(
                        lang,
                        "No raid items recorded for this account yet. Auto-Scan detects raid drop popups, or click Manage Loot to adjust.",
                        "Belum ada item raid tercatat di akun ini. Auto-Scan mendeteksi drop raid otomatis, atau klik Kelola Item.",
                    ),
                    11.5,
                    Weight::Regular,
                    pal.faint,
                );
            } else {
                let mut summary_parts = Vec::new();
                for (item_id, &count) in &acc.items {
                    if count == 0 {
                        continue;
                    }
                    let name = find_item_def(item_id).map(|d| d.name).unwrap_or(item_id.as_str());
                    let rar = find_item_def(item_id).map(|d| d.rarity.label()).unwrap_or("");
                    summary_parts.push(format!("{name} [{rar}] ×{count}"));
                }
                label_wrapped(ui, &summary_parts.join("   ·   "), 12.0, Weight::Medium, pal.secondary);
            }
        });
        ui.space(10.0);
    }
}

fn draw_single_account_detail(ui: &mut Ui, app: &mut DeskApp, pal: Palette, slot_id: i32, col_w: f32) {
    let lang = app.lang();
    let Some(acc) = app.apl_store.accounts.get(&slot_id).cloned() else {
        app.apl_selected_slot = None;
        return;
    };

    // 1. Account Gems Card (Auto OCR + quick manual baseline override)
    matte_card(ui, pal, col_w, 14.0, |ui| {
        let iw = ui.available_width();
        ui.horizontal(|ui| {
            label_styled(ui, &acc.account_name, 16.0, Weight::Bold, pal.text);
            ui.space((iw - 290.0).max(8.0));
            if deck_button(
                ui,
                pal,
                tr(lang, "Scan Account Now", "Scan Akun Ini"),
                BtnVariant::Primary,
                Some(142.0),
                32.0,
                Some(Icon::Refresh),
            )
            .clicked
            {
                if app.trigger_apl_scan_slot(slot_id) {
                    ui.ctx.toast(Some(Icon::Check), format!("Scanning {}...", acc.account_name));
                } else {
                    ui.ctx.toast(
                        Some(Icon::Info),
                        tr(lang, "No live frame for this slot yet", "Belum ada frame live untuk slot ini"),
                    );
                }
            }
        });
        ui.space(8.0);

        let blue_str = acc.blue_gems.map(format_commas).unwrap_or_else(|| "—".into());
        let delta_str = acc
            .blue_gems_delta()
            .map(|d| format!(" ({})", format_signed_commas(d)))
            .unwrap_or_default();
        let pink_str = acc.pink_gems.map(format_commas).unwrap_or_else(|| "—".into());

        ui.horizontal(|ui| {
            let d1 = ui.allocate(vec2(10.0, 20.0));
            paint_dot(&mut ui.painter(), d1.center(), 4.0, Color::hex(0x38BDF8));
            label_styled(ui, &format!("Blue Gems: {blue_str}{delta_str}"), 14.0, Weight::Bold, pal.text);
            ui.space(22.0);
            let d2 = ui.allocate(vec2(10.0, 20.0));
            paint_dot(&mut ui.painter(), d2.center(), 4.0, Color::hex(0xF472B6));
            label_styled(ui, &format!("Pink Gems: {pink_str}"), 14.0, Weight::Bold, pal.secondary);
        });
        ui.space(10.0);

        label_styled(
            ui,
            tr(
                lang,
                "Manual / Baseline Gem Override (optional if stream resolution is low):",
                "Koreksi / Baseline Gems Manual (opsional jika resolusi stream rendah):",
            ),
            11.5,
            Weight::Regular,
            pal.muted,
        );
        ui.space(6.0);
        ui.horizontal(|ui| {
            ui.add(
                TextEdit::new(&mut app.apl_blue_draft)
                    .hint("Blue Gems")
                    .width(136.0)
                    .corner(9.0),
            );
            ui.add(
                TextEdit::new(&mut app.apl_pink_draft)
                    .hint("Pink Gems")
                    .width(114.0)
                    .corner(9.0),
            );
            if deck_button(ui, pal, tr(lang, "Save Gems", "Simpan"), BtnVariant::Secondary, None, 34.0, None).clicked {
                let b = idledeck_core::apl_tracker::parse_gem_number(&app.apl_blue_draft);
                let p = idledeck_core::apl_tracker::parse_gem_number(&app.apl_pink_draft);
                app.apl_store.set_manual_gems(slot_id, &acc.account_name, b, p);
                ui.ctx.toast(Some(Icon::Check), tr(lang, "Account gems saved", "Gems akun disimpan"));
            }
        });
    });

    ui.space(12.0);

    // 2. Complete Anime Pixel Legends Raid Drops Card (Filterable by Raid Boss)
    matte_card(ui, pal, col_w, 14.0, |ui| {
        let iw = ui.available_width();
        label_styled(
            ui,
            tr(lang, "Raid Drops Catalog (Per Account)", "Daftar Drop Raid (Per Akun)"),
            14.5,
            Weight::Bold,
            pal.text,
        );
        ui.space(8.0);

        let boss_labels = [
            tr(lang, "All Raids", "Semua"),
            "Arsenal Horror",
            "Siege Golem",
            "Owl Empress",
            "Krampus",
            "Special",
        ];
        if let Some(idx) = segmented_row(ui, pal, &boss_labels, app.apl_boss_filter, iw, 32.0) {
            app.apl_boss_filter = idx;
        }
        ui.space(10.0);

        let selected_boss: Option<RaidBoss> = match app.apl_boss_filter {
            1 => Some(RaidBoss::ArsenalHorror),
            2 => Some(RaidBoss::SiegeGolem),
            3 => Some(RaidBoss::OwlEmpress),
            4 => Some(RaidBoss::Krampus),
            5 => Some(RaidBoss::Special),
            _ => None,
        };

        for item in APL_RAID_CATALOG {
            if let Some(b) = selected_boss
                && item.boss != b
            {
                continue;
            }
            let count = acc.items.get(item.id).copied().unwrap_or(0);
            let row_r = ui.allocate(vec2(iw, 38.0));
            let row_bg = if count > 0 { pal.raised } else { pal.input };
            ui.painter().fill(row_r, Corner::Radius(9.0), row_bg);
            ui.painter().stroke(row_r, Corner::Radius(9.0), 1.0, pal.border);

            let rid = ui.make_id(("apl_item_row", slot_id, item.id));
            ui.in_rect(rid, row_r.shrink2(vec2(10.0, 4.0)), |ui| {
                ui.horizontal(|ui| {
                    let rar_col = rarity_color(item.rarity);
                    let dot_r = ui.allocate(vec2(10.0, 22.0));
                    paint_dot(&mut ui.painter(), dot_r.center(), 3.5, rar_col);

                    label_styled(ui, item.name, 12.5, Weight::Semibold, pal.text);
                    ui.space(6.0);
                    label_styled(
                        ui,
                        &format!("[{} · {}]", item.rarity.label(), item.boss.label()),
                        10.5,
                        Weight::Medium,
                        rar_col,
                    );

                    let ctrl_w = 34.0 + 30.0 + 30.0 + 16.0;
                    let sp = (ui.available_width() - ctrl_w).max(8.0);
                    ui.space(sp);

                    let cnt_str = format!("×{count}");
                    label_styled(
                        ui,
                        &cnt_str,
                        12.5,
                        Weight::Bold,
                        if count > 0 { pal.success } else { pal.faint },
                    );
                    if deck_button(ui, pal, "-", BtnVariant::Secondary, Some(30.0), 26.0, None).clicked && count > 0 {
                        app.apl_store.record_drop(slot_id, &acc.account_name, item.id, -1, "Manual");
                    }
                    if deck_button(ui, pal, "+", BtnVariant::Secondary, Some(30.0), 26.0, None).clicked {
                        app.apl_store.record_drop(slot_id, &acc.account_name, item.id, 1, "Manual");
                    }
                });
            });
            ui.space(5.0);
        }
    });
}

fn draw_drop_feed_card(
    ui: &mut Ui,
    app: &mut DeskApp,
    pal: Palette,
    filter_slot: Option<i32>,
    col_w: f32,
    box_h: f32,
) {
    let lang = app.lang();
    let filter_name = filter_slot
        .and_then(|sid| app.apl_store.accounts.get(&sid))
        .map(|a| a.account_name.clone());

    matte_card(ui, pal, col_w, 14.0, |ui| {
        let iw = ui.available_width();
        ui.horizontal(|ui| {
            label_styled(
                ui,
                tr(lang, "Raid Drop History", "Riwayat Drop Raid"),
                14.5,
                Weight::Bold,
                pal.text,
            );
            ui.space((iw - 250.0).max(8.0));
            if deck_button(
                ui,
                pal,
                tr(lang, "Copy Report", "Salin Laporan"),
                BtnVariant::Secondary,
                None,
                30.0,
                Some(Icon::Copy),
            )
            .clicked
            {
                let mut lines = Vec::new();
                for acc in app.apl_store.accounts.values() {
                    let b = acc.blue_gems.map(format_commas).unwrap_or_else(|| "—".into());
                    let p = acc.pink_gems.map(format_commas).unwrap_or_else(|| "—".into());
                    let mut items = Vec::new();
                    for (id, &c) in &acc.items {
                        if c > 0 {
                            let n = find_item_def(id).map(|d| d.name).unwrap_or(id.as_str());
                            items.push(format!("{n} x{c}"));
                        }
                    }
                    lines.push(format!(
                        "{} | Blue Gems: {} | Pink Gems: {} | Drops: {}",
                        acc.account_name,
                        b,
                        p,
                        if items.is_empty() { "None".into() } else { items.join(", ") }
                    ));
                }
                ui.ctx.copy_text(lines.join("\n"));
                ui.ctx.toast(
                    Some(Icon::Check),
                    tr(lang, "Inventory & Gems report copied", "Laporan Inventaris & Gems disalin"),
                );
            }
        });
        ui.space(8.0);

        let log_rect = ui.allocate(vec2(iw, box_h));
        ui.painter().fill(log_rect, Corner::Radius(10.0), pal.input);
        ui.painter().stroke(log_rect, Corner::Radius(10.0), 1.0, pal.border);

        let entries: Vec<_> = app
            .apl_store
            .drop_log
            .iter()
            .filter(|e| filter_name.as_deref().is_none_or(|n| e.account_name == n))
            .cloned()
            .collect();

        ui.in_rect("apl_drop_feed_box", log_rect.shrink(10.0), |ui| {
            ScrollArea::new().id("apl_drop_feed_scroll").height(box_h - 20.0).show(ui, |ui| {
                if entries.is_empty() {
                    label_wrapped(
                        ui,
                        tr(
                            lang,
                            "No raid drops logged yet. Auto-Scan monitors victory screens automatically, or tap '+' next to any raid drop item.",
                            "Belum ada drop raid tercatat. Auto-Scan memantau layar kemenangan otomatis, atau tekan '+' di item raid.",
                        ),
                        12.0,
                        Weight::Regular,
                        pal.faint,
                    );
                } else {
                    let line_w = ui.available_width().max(80.0);
                    let st = TextStyle::new(11.5).mono().wrap(line_w);
                    for entry in &entries {
                        let txt = format!(
                            "[{}] {} -> {} [{}] ({})",
                            entry.timestamp_hms, entry.account_name, entry.item_name, entry.rarity, entry.source
                        );
                        let col = match entry.rarity.as_str() {
                            "Secret" => Color::hex(0xFBBF24),
                            "Mythic" => Color::hex(0xFB7185),
                            "Legendary" => Color::hex(0xF59E0B),
                            "Epic" => Color::hex(0xC084FC),
                            _ => pal.secondary,
                        };
                        let l = ui.layout_text(&txt, &st);
                        let r = ui.allocate(vec2(line_w, l.size.y + 2.0));
                        ui.painter().text(r.min, &l, col);
                    }
                }
            });
        });
    });
}

fn rarity_color(r: ItemRarity) -> Color {
    match r {
        ItemRarity::Secret => Color::hex(0xFBBF24),
        ItemRarity::Mythic => Color::hex(0xFB7185),
        ItemRarity::Legendary => Color::hex(0xF59E0B),
        ItemRarity::Epic => Color::hex(0xC084FC),
        ItemRarity::Material => Color::hex(0x38BDF8),
    }
}
