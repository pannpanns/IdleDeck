//! Anime Pixel Legends — Per-Account 24/7 Phone-Synced Gems, Per-Raid Earnings & Visual Raid Loot view.

use std::collections::BTreeMap;

use idledeck_core::apl_tracker::{
    APL_RAID_CATALOG, ItemRarity, RaidBoss, find_item_def, format_commas, format_signed_commas,
};
use idledeck_proto::ClientMessage;
use rust_glass::context::Cursor;
use rust_glass::prelude::*;

use crate::i18n::tr;
use crate::state::DeskApp;
use crate::theme::Palette;
use crate::widgets::{
    BtnVariant, deck_button, label_styled, label_wrapped, matte_card, paint_dot, segmented_row, truncate_text,
    two_columns_top,
};

/// Strips clone-app prefixes like `"Multiverse Utama (kenzieklx5)"` -> `"kenzieklx5"` so Inventory & Gems stays clean.
fn clean_account_name(raw: &str) -> String {
    let trimmed = raw.trim();
    if let (Some(open), Some(close)) = (trimmed.rfind('('), trimmed.rfind(')'))
        && close > open + 1
    {
        let inner = trimmed[open + 1..close].trim();
        if !inner.is_empty() {
            return inner.to_string();
        }
    }
    trimmed.to_string()
}

fn item_monogram(name: &str) -> String {
    let mut out = String::new();
    for word in name.split_whitespace().take(2) {
        if let Some(ch) = word.chars().next() {
            out.push(ch.to_ascii_uppercase());
        }
    }
    if out.is_empty() { "IT".into() } else { out }
}

pub fn draw(ui: &mut Ui, app: &mut DeskApp, pal: Palette) {
    crate::apl_icons::ensure_loaded(&mut app.apl_icons, ui.ctx);
    let lang = app.lang();
    let total_w = ui.available_width().max(260.0);

    // Auto-sync Inventory & Gems strictly to active Live Grid slots
    if !app.engine.slots.is_empty() {
        let live_slots: Vec<(i32, &str)> = app
            .engine
            .slots
            .iter()
            .map(|s| (s.slot_id, s.display_title()))
            .collect();
        app.apl_store.retain_live_slots(&live_slots);
        if let Some(sel) = app.apl_selected_slot
            && !app.engine.slots.iter().any(|s| s.slot_id == sel)
        {
            app.apl_selected_slot = None;
        }
    }

    // Header Row (responsive 2-row wrap on narrow widths so Scan All / Reset Session never clip!)
    let draw_inv_actions = |app: &mut DeskApp, ui: &mut Ui, pal: Palette| {
        if deck_button(
            ui,
            pal,
            tr(lang, "Scan All", "Scan Semua"),
            BtnVariant::Primary,
            Some(114.0),
            34.0,
            Some(Icon::Refresh),
        )
        .clicked
        {
            let n = app.trigger_apl_scan_all();
            if n > 0 {
                ui.ctx.toast(
                    Some(Icon::Check),
                    tr(
                        lang,
                        "Phone scanning all active slots now...",
                        "HP sedang memindai seluruh slot aktif...",
                    ),
                );
            } else {
                ui.ctx.toast(
                    Some(Icon::Info),
                    tr(
                        lang,
                        "Connect your phone with active Roblox slots first.",
                        "Hubungkan HP dengan slot Roblox aktif terlebih dahulu.",
                    ),
                );
            }
        }

        if deck_button(
            ui,
            pal,
            tr(lang, "Reset Session", "Reset Sesi"),
            BtnVariant::Secondary,
            Some(114.0),
            34.0,
            None,
        )
        .clicked
        {
            app.apl_store.reset_session_baselines();
            if app.is_connected() {
                app.send_cmd(ClientMessage::AplAction {
                    payload: "reset".into(),
                });
            }
            ui.ctx.toast(
                Some(Icon::Check),
                tr(lang, "Session Gems & Raid counter reset", "Sesi Gems & hitungan Raid direset"),
            );
        }
    };

    if total_w >= 580.0 {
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
                ui.space(8.0);
                let sync_txt = if app.apl_phone_synced {
                    tr(lang, "· Phone 24/7 Sync", "· Sync HP 24/7")
                } else {
                    "· Anime Pixel Legends"
                };
                let btns_w = 114.0 + 114.0 + 8.0;
                let s_st = TextStyle::new(12.0).weight(Weight::Medium);
                let max_sync_w = (ui.available_width() - btns_w - 16.0).max(0.0);
                if max_sync_w >= 80.0 {
                    let sync_clipped = truncate_text(ui, sync_txt, &s_st, max_sync_w);
                    label_styled(
                        ui,
                        &sync_clipped,
                        12.0,
                        Weight::Medium,
                        if app.apl_phone_synced { pal.success } else { pal.muted },
                    );
                }

                let spacer = (ui.available_width() - btns_w).max(8.0);
                ui.space(spacer);
                draw_inv_actions(app, ui, pal);
            });
        });
    } else {
        label_styled(
            ui,
            tr(lang, "Inventory & Gems", "Inventaris & Gems"),
            19.0,
            Weight::Bold,
            pal.text,
        );
        ui.space(6.0);
        ui.horizontal(|ui| draw_inv_actions(app, ui, pal));
    }

    ui.space(10.0);

    // 4-Tile Combined Summary Strip (No Pink Gems!)
    draw_summary_strip(ui, app, pal, total_w);
    ui.space(12.0);

    // Clean Account Switcher Bar ("All Accounts" + active Live Grid slots in exact Live Grid order, auto-wrapping!)
    let ordered_accounts = ordered_live_accounts(app);
    let account_list: Vec<(i32, String)> = ordered_accounts
        .iter()
        .map(|a| (a.slot_id, clean_account_name(&a.account_name)))
        .collect();

    if !account_list.is_empty() {
        let mut tab_labels: Vec<String> = Vec::with_capacity(account_list.len() + 1);
        tab_labels.push(tr(lang, "All Accounts", "Semua Akun").to_string());
        for (_, name) in &account_list {
            tab_labels.push(name.clone());
        }
        let cur_idx = match app.apl_selected_slot {
            None => 0,
            Some(sid) => account_list
                .iter()
                .position(|(id, _)| *id == sid)
                .map(|p| p + 1)
                .unwrap_or(0),
        };
        if let Some(picked) = draw_wrapping_account_tabs(ui, pal, &tab_labels, cur_idx, total_w) {
            if picked == 0 {
                app.apl_selected_slot = None;
            } else if let Some((sid, _)) = account_list.get(picked - 1) {
                app.apl_selected_slot = Some(*sid);
                if let Some(acc) = app.apl_store.accounts.get(sid) {
                    app.apl_blue_draft = acc.blue_gems.map(|v| v.to_string()).unwrap_or_default();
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
                0.55,
                14.0,
                |ui, app, lw| {
                    draw_single_account_detail(ui, app, pal, selected_sid, lw);
                    ui.space(12.0);
                    draw_inventory_webhook_card(ui, app, pal, lw);
                },
                |ui, app, rw| draw_visual_loot_panel(ui, app, pal, Some(selected_sid), rw),
            );
        } else {
            draw_visual_loot_panel(ui, app, pal, Some(selected_sid), total_w);
            ui.space(12.0);
            draw_single_account_detail(ui, app, pal, selected_sid, total_w);
            ui.space(12.0);
            draw_inventory_webhook_card(ui, app, pal, total_w);
        }
    } else if total_w >= 860.0 {
        two_columns_top(
            ui,
            app,
            total_w,
            0.55,
            14.0,
            |ui, app, lw| {
                draw_all_accounts_list(ui, app, pal, lw);
                ui.space(12.0);
                draw_inventory_webhook_card(ui, app, pal, lw);
            },
            |ui, app, rw| draw_visual_loot_panel(ui, app, pal, None, rw),
        );
    } else {
        draw_visual_loot_panel(ui, app, pal, None, total_w);
        ui.space(12.0);
        draw_all_accounts_list(ui, app, pal, total_w);
        ui.space(12.0);
        draw_inventory_webhook_card(ui, app, pal, total_w);
    }
}

fn draw_summary_strip(ui: &mut Ui, app: &DeskApp, pal: Palette, total_w: f32) {
    let lang = app.lang();
    let has_any_blue = app.apl_store.accounts.values().any(|a| a.blue_gems.is_some());
    let gems_val = if has_any_blue {
        format_commas(app.apl_store.total_blue_gems())
    } else {
        "—".into()
    };
    let gems_sub = if has_any_blue {
        format!(
            "{}: {}",
            tr(lang, "Session", "Sesi"),
            format_signed_commas(app.apl_store.total_session_blue_gain())
        )
    } else {
        tr(lang, "Phone scans top-right HUD automatically", "HP memindai HUD pojok kanan otomatis").into()
    };

    let raid_clears = app.apl_store.total_raid_clears();
    let raid_gems = app.apl_store.total_raid_gems_all();
    let raid_gems_val = if raid_gems > 0 {
        format!("+{}", format_commas(raid_gems))
    } else {
        "0".into()
    };
    let raid_gems_sub = if raid_clears > 0 {
        let avg = raid_gems / raid_clears as u64;
        let all_ts: Vec<&str> = app
            .apl_store
            .accounts
            .values()
            .flat_map(|a| a.raid_runs.iter().map(|r| r.timestamp_hms.as_str()))
            .collect();
        if let Some(rate) = estimate_gems_per_hour(raid_gems, &all_ts) {
            format!("{raid_clears} {} · ~{}/hr", tr(lang, "raids", "raid"), format_compact_gems(rate))
        } else {
            format!("{raid_clears} {} · avg +{}", tr(lang, "raids", "raid"), format_commas(avg))
        }
    } else {
        tr(lang, "Tracks +Gems per raid 24/7 on phone", "Catat +Gems tiap raid 24/7 di HP").into()
    };

    let secret_cnt = app.apl_store.total_by_rarity(ItemRarity::Secret);
    let mythic_cnt = app.apl_store.total_by_rarity(ItemRarity::Mythic);
    let total_items = app.apl_store.total_items_all();
    let acct_count = app.apl_store.accounts.len();

    let tiles: [(&str, String, String, Color, Option<&'static str>); 4] = [
        (
            "TOTAL GEMS",
            gems_val,
            gems_sub,
            Color::hex(0x38BDF8),
            Some("gem_blue"),
        ),
        (
            tr(lang, "RAID GEMS EARNED", "GEMS DARI RAID"),
            raid_gems_val,
            raid_gems_sub,
            Color::hex(0x4ADE80),
            Some("gem_blue"),
        ),
        (
            "SECRET & MYTHIC",
            format!("{secret_cnt} / {mythic_cnt}"),
            tr(lang, "Secret / Mythic raid gear", "Gear raid Secret / Mythic").into(),
            Color::hex(0xFBBF24),
            None,
        ),
        (
            tr(lang, "TOTAL RAID DROPS", "TOTAL DROP RAID"),
            format!("{total_items}"),
            format!("{acct_count} {}", tr(lang, "tracked account(s)", "akun dipantau")),
            pal.success,
            None,
        ),
    ];

    let gap = 10.0;
    let cols: usize = if total_w >= 860.0 { 4 } else { 2 };
    let cw = ((total_w - gap * (cols as f32 - 1.0)) / cols as f32).max(140.0);
    let tile_h = 82.0;

    for row_tiles in tiles.chunks(cols) {
        let row = ui.allocate(vec2(total_w, tile_h));
        for (i, (lbl, val, sub, accent_col, icon_key)) in row_tiles.iter().enumerate() {
            let r = Rect::from_min_size(vec2(row.min.x + i as f32 * (cw + gap), row.min.y), vec2(cw, tile_h));
            let s1 = TextStyle::new(9.5).weight(Weight::Bold);
            let s2 = TextStyle::new(18.5).weight(Weight::Bold);
            let s3 = TextStyle::new(10.5).weight(Weight::Medium);
            let lbl_c = truncate_text(ui, lbl, &s1, (cw - 38.0).max(40.0));
            let val_c = truncate_text(ui, val, &s2, (cw - 26.0).max(40.0));
            let sub_c = truncate_text(ui, sub, &s3, (cw - 26.0).max(40.0));
            let l1 = ui.layout_text(&lbl_c, &s1);
            let l2 = ui.layout_text(&val_c, &s2);
            let l3 = ui.layout_text(&sub_c, &s3);
            let mut p = ui.painter();
            p.fill(r, Corner::Radius(12.0), pal.card);
            p.stroke(r, Corner::Radius(12.0), 1.0, pal.border);
            if let Some(k) = icon_key
                && let Some(&img_id) = app.apl_icons.get(k)
            {
                p.image(
                    Rect::from_min_size(r.min + vec2(12.0, 10.0), vec2(15.0, 15.0)),
                    Corner::Radius(3.0),
                    img_id,
                    rect(0.0, 0.0, 1.0, 1.0),
                    Color::WHITE,
                );
                p.text(vec2((r.min.x + 32.0).round(), (r.min.y + 11.0).round()), &l1, pal.muted);
            } else {
                paint_dot(&mut p, r.min + vec2(14.0, 16.5), 3.0, *accent_col);
                p.text(vec2((r.min.x + 23.0).round(), (r.min.y + 11.0).round()), &l1, pal.muted);
            }
            p.text(vec2((r.min.x + 14.0).round(), (r.min.y + 30.0).round()), &l2, pal.text);
            p.text(vec2((r.min.x + 14.0).round(), (r.min.y + 58.0).round()), &l3, pal.faint);
        }
        if cols == 2 {
            ui.space(gap);
        }
    }
}

fn draw_all_accounts_list(ui: &mut Ui, app: &mut DeskApp, pal: Palette, col_w: f32) {
    let lang = app.lang();
    let accounts = ordered_live_accounts(app);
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
                    "Connect your Android phone (v1.1.0+) so each account syncs its Gems, per-raid earnings, and raid drops automatically 24/7.",
                    "Hubungkan HP Android (v1.1.0+) agar setiap akun menyinkronkan Gems, penghasilan tiap raid, dan drop raid secara otomatis 24/7.",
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
        let short_name = clean_account_name(&acc.account_name);
        let is_live = app.engine.slots.iter().any(|s| s.slot_id == sid && s.on_vd && s.live);
        matte_card(ui, pal, col_w, 14.0, |ui| {
            let iw = ui.available_width();
            let hdr = ui.allocate(vec2(iw, 32.0));
            let btn_w_total = 72.0 + 100.0 + 8.0;
            let left_r = Rect::from_min_size(hdr.min, vec2((iw - btn_w_total - 8.0).max(80.0), 32.0));
            let right_r = Rect::from_min_size(vec2(hdr.max.x - btn_w_total, hdr.min.y), vec2(btn_w_total, 32.0));

            {
                let mut p = ui.painter();
                paint_dot(
                    &mut p,
                    vec2(left_r.min.x + 5.0, left_r.center().y),
                    3.5,
                    if is_live { pal.success } else { pal.faint },
                );
                let t_st = TextStyle::new(14.5).weight(Weight::Bold);
                let title_c = truncate_text(ui, &short_name, &t_st, (left_r.width() - 20.0).max(40.0));
                let title_l = ui.layout_text(&title_c, &t_st);
                ui.painter().text(
                    vec2((left_r.min.x + 16.0).round(), (left_r.center().y - title_l.size.y * 0.5).round()),
                    &title_l,
                    pal.text,
                );
                if !acc.last_scan_hms.is_empty() && left_r.width() > title_l.size.x + 86.0 {
                    let ts_l = ui.layout_text(&format!("· {}", acc.last_scan_hms), &TextStyle::new(11.0));
                    ui.painter().text(
                        vec2((left_r.min.x + 24.0 + title_l.size.x).round(), (left_r.center().y - ts_l.size.y * 0.5).round()),
                        &ts_l,
                        pal.faint,
                    );
                }
            }

            let rid = ui.make_id(("apl_acc_btns", sid));
            ui.in_rect(rid, right_r, |ui| {
                ui.horizontal(|ui| {
                    if deck_button(ui, pal, tr(lang, "Scan", "Scan"), BtnVariant::Secondary, Some(72.0), 30.0, None)
                        .clicked
                    {
                        if app.trigger_apl_scan_slot(sid) {
                            ui.ctx.toast(Some(Icon::Check), format!("Scanning {short_name}..."));
                        } else {
                            ui.ctx.toast(
                                Some(Icon::Info),
                                tr(lang, "Connect phone with active slot first", "Hubungkan HP dengan slot aktif"),
                            );
                        }
                    }
                    if deck_button(
                        ui,
                        pal,
                        tr(lang, "Details", "Detail"),
                        BtnVariant::Primary,
                        Some(100.0),
                        30.0,
                        None,
                    )
                    .clicked
                    {
                        app.apl_selected_slot = Some(sid);
                        app.apl_blue_draft = acc.blue_gems.map(|v| v.to_string()).unwrap_or_default();
                    }
                });
            });

            ui.space(8.0);

            // Per-Account Gems + Raid Earnings Row (No Pink Gems!)
            let blue_txt = acc.blue_gems.map(format_commas).unwrap_or_else(|| "—".into());
            let delta_txt = acc
                .blue_gems_delta()
                .map(|d| format!(" ({})", format_signed_commas(d)))
                .unwrap_or_default();

            ui.horizontal(|ui| {
                draw_inline_icon(ui, app, "gem_blue", 16.0, Color::hex(0x38BDF8));
                label_styled(ui, &format!("{blue_txt}{delta_txt}"), 13.0, Weight::Bold, pal.text);
                ui.space(16.0);
                let raid_info = if acc.raid_clears > 0 {
                    format!(
                        "{} {} · +{} Gems",
                        acc.raid_clears,
                        tr(lang, "raids", "raid"),
                        format_commas(acc.total_raid_gems)
                    )
                } else {
                    tr(lang, "0 raids cleared", "0 raid selesai").into()
                };
                label_styled(
                    ui,
                    &raid_info,
                    12.0,
                    Weight::Semibold,
                    if acc.raid_clears > 0 { pal.success } else { pal.faint },
                );
            });

            ui.space(8.0);

            let obtained = collect_sorted_drops(&acc.items);
            if obtained.is_empty() {
                label_styled(
                    ui,
                    tr(
                        lang,
                        "No raid drops yet — phone tracks raid clears 24/7 automatically.",
                        "Belum ada drop raid — HP mencatat raid clear 24/7 otomatis.",
                    ),
                    11.5,
                    Weight::Regular,
                    pal.faint,
                );
            } else {
                draw_mini_loot_strip(ui, app, pal, &obtained, iw);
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
    let short_name = clean_account_name(&acc.account_name);

    // 1. Account Controls & Manual Gem Override (clean pinned right button — NO Pink Gems!)
    matte_card(ui, pal, col_w, 14.0, |ui| {
        let iw = ui.available_width();
        let hdr = ui.allocate(vec2(iw, 34.0));
        let btn_w = 118.0;
        let title_l = ui.layout_text(&short_name, &TextStyle::new(16.0).weight(Weight::Bold));
        ui.painter().text(
            vec2(hdr.min.x, hdr.center().y - title_l.size.y * 0.5),
            &title_l,
            pal.text,
        );
        let btn_r = Rect::from_min_size(vec2(hdr.max.x - btn_w, hdr.min.y + 1.0), vec2(btn_w, 32.0));
        ui.in_rect(ui.make_id(("apl_scan_single", slot_id)), btn_r, |ui| {
            if deck_button(
                ui,
                pal,
                tr(lang, "Scan Now", "Scan"),
                BtnVariant::Primary,
                Some(btn_w),
                32.0,
                Some(Icon::Refresh),
            )
            .clicked
            {
                if app.trigger_apl_scan_slot(slot_id) {
                    ui.ctx.toast(Some(Icon::Check), format!("Phone scanning {short_name}..."));
                } else {
                    ui.ctx.toast(
                        Some(Icon::Info),
                        tr(lang, "Connect phone first", "Hubungkan HP terlebih dahulu"),
                    );
                }
            }
        });

        ui.space(8.0);
        label_styled(
            ui,
            tr(
                lang,
                "Manual Gems Override (syncs to phone):",
                "Koreksi Gems Manual (tersinkron ke HP):",
            ),
            11.5,
            Weight::Regular,
            pal.muted,
        );
        ui.space(6.0);
        ui.horizontal(|ui| {
            let enter_save = ui
                .add(
                    TextEdit::new(&mut app.apl_blue_draft)
                        .hint("Gems (e.g. 15123112)")
                        .width(176.0)
                        .corner(9.0),
                )
                .submitted;
            if enter_save
                || deck_button(ui, pal, tr(lang, "Save Gems", "Simpan"), BtnVariant::Secondary, None, 34.0, None).clicked
            {
                if let Some(b) = idledeck_core::apl_tracker::parse_gem_number(&app.apl_blue_draft) {
                    app.apl_store.set_manual_gems(slot_id, &acc.account_name, Some(b));
                    if app.is_connected() {
                        app.send_cmd(ClientMessage::AplAction {
                            payload: format!("gems:{slot_id}:{b}"),
                        });
                    }
                    ui.ctx.toast(Some(Icon::Check), tr(lang, "Gems saved & synced to phone", "Gems disimpan & disinkron ke HP"));
                }
            }
        });
    });

    ui.space(12.0);

    // 2. Complete Anime Pixel Legends Raid Drops Catalog (Real Official Wiki PNG Icons!)
    matte_card(ui, pal, col_w, 14.0, |ui| {
        let iw = ui.available_width();
        label_styled(
            ui,
            tr(lang, "Raid Drops Catalog", "Daftar Drop Raid"),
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
            let row_r = ui.allocate(vec2(iw, 44.0));
            let rar_col = rarity_color(item.rarity);
            let row_bg = if count > 0 { pal.raised } else { pal.input };
            ui.painter().fill(row_r, Corner::Radius(10.0), row_bg);
            ui.painter().stroke(
                row_r,
                Corner::Radius(10.0),
                1.0,
                if count > 0 { rar_col.fade(0.55) } else { pal.border },
            );

            // Real official pixel-art icon (or clean monogram badge for unreleased wiki icons)
            let ic_rect = Rect::from_min_size(row_r.min + vec2(8.0, 6.0), vec2(32.0, 32.0));
            draw_item_icon_box(ui, app, pal, ic_rect, item.id, item.name, rar_col);

            let name_l = ui.layout_text(item.name, &TextStyle::new(12.5).weight(Weight::Semibold));
            let sub_l = ui.layout_text(
                &format!("{} · {}", item.rarity.label(), item.boss.label()),
                &TextStyle::new(10.0).weight(Weight::Medium),
            );
            {
                let mut p = ui.painter();
                p.text(row_r.min + vec2(48.0, 7.0), &name_l, pal.text);
                p.text(row_r.min + vec2(48.0, 24.0), &sub_l, rar_col);
            }

            let ctrl_w = 104.0;
            let ctrl_r = Rect::from_min_size(vec2(row_r.max.x - ctrl_w - 8.0, row_r.min.y + 8.0), vec2(ctrl_w, 28.0));
            let rid = ui.make_id(("apl_item_ctrl", slot_id, item.id));
            ui.in_rect(rid, ctrl_r, |ui| {
                ui.horizontal(|ui| {
                    let cnt_str = format!("×{count}");
                    let cnt_r = ui.allocate(vec2(34.0, 26.0));
                    let cnt_l = ui.layout_text(&cnt_str, &TextStyle::new(12.5).weight(Weight::Bold));
                    ui.painter().text_centered(
                        cnt_r,
                        &cnt_l,
                        if count > 0 { pal.success } else { pal.faint },
                        1.0,
                    );
                    if deck_button(ui, pal, "-", BtnVariant::Secondary, Some(28.0), 26.0, None).clicked && count > 0 {
                        app.apl_store.record_drop(slot_id, &acc.account_name, item.id, -1, "Manual");
                        if app.is_connected() {
                            app.send_cmd(ClientMessage::AplAction {
                                payload: format!("item:{slot_id}:{}:-1", item.id),
                            });
                        }
                    }
                    if deck_button(ui, pal, "+", BtnVariant::Secondary, Some(28.0), 26.0, None).clicked {
                        app.apl_store.record_drop(slot_id, &acc.account_name, item.id, 1, "Manual");
                        if app.is_connected() {
                            app.send_cmd(ClientMessage::AplAction {
                                payload: format!("item:{slot_id}:{}:1", item.id),
                            });
                        }
                    }
                });
            });
            ui.space(5.0);
        }
    });
}

/// Right-side visual showcase panel:
/// 1. TOP: Gems + Raid Gems Earned banner (NO Pink Gems!)
/// 2. MIDDLE: Visual Raid Loot Grid with real official images & `×1` / `×2` count badges
/// 3. BOTTOM: Per-Raid Gems & Drop History (`Raid #1 +1,800`, `Raid #2 +2,244`, `Raid #3 ...`)
fn draw_visual_loot_panel(ui: &mut Ui, app: &mut DeskApp, pal: Palette, filter_slot: Option<i32>, col_w: f32) {
    let lang = app.lang();

    let (panel_title, total_gems, gems_delta, raid_clears, total_raid_gems, items_map, raid_runs_view) =
        if let Some(sid) = filter_slot {
            if let Some(acc) = app.apl_store.accounts.get(&sid) {
                let runs: Vec<(String, u32, String, u64, String, String, String)> = acc
                    .raid_runs
                    .iter()
                    .map(|r| {
                        (
                            clean_account_name(&acc.account_name),
                            r.raid_number,
                            r.timestamp_hms.clone(),
                            r.gems_earned,
                            r.item_id.clone(),
                            r.item_name.clone(),
                            r.rarity.clone(),
                        )
                    })
                    .collect();
                (
                    format!("{} — Gems & Loot", clean_account_name(&acc.account_name)),
                    acc.blue_gems,
                    acc.blue_gems_delta(),
                    acc.raid_clears,
                    acc.total_raid_gems,
                    acc.items.clone(),
                    runs,
                )
            } else {
                ("Gems & Loot".into(), None, None, 0, 0, BTreeMap::new(), Vec::new())
            }
        } else {
            let mut combined: BTreeMap<String, u32> = BTreeMap::new();
            let mut all_runs: Vec<(String, u32, String, u64, String, String, String)> = Vec::new();
            for acc in app.apl_store.accounts.values() {
                let short = clean_account_name(&acc.account_name);
                for (k, &v) in &acc.items {
                    if v > 0 {
                        *combined.entry(k.clone()).or_insert(0) += v;
                    }
                }
                for r in &acc.raid_runs {
                    all_runs.push((
                        short.clone(),
                        r.raid_number,
                        r.timestamp_hms.clone(),
                        r.gems_earned,
                        r.item_id.clone(),
                        r.item_name.clone(),
                        r.rarity.clone(),
                    ));
                }
            }
            all_runs.sort_by(|a, b| b.2.cmp(&a.2));
            let has_b = app.apl_store.accounts.values().any(|a| a.blue_gems.is_some());
            (
                tr(lang, "All Accounts — Gems & Loot", "Semua Akun — Gems & Loot").to_string(),
                has_b.then(|| app.apl_store.total_blue_gems()),
                has_b.then(|| app.apl_store.total_session_blue_gain()),
                app.apl_store.total_raid_clears(),
                app.apl_store.total_raid_gems_all(),
                combined,
                all_runs,
            )
        };

    matte_card(ui, pal, col_w, 14.0, |ui| {
        let iw = ui.available_width();
        let hdr = ui.allocate(vec2(iw, 32.0));
        let title_l = ui.layout_text(&panel_title, &TextStyle::new(14.5).weight(Weight::Bold));
        ui.painter().text(
            vec2(hdr.min.x, hdr.center().y - title_l.size.y * 0.5),
            &title_l,
            pal.text,
        );
        let copy_w = 114.0;
        let copy_r = Rect::from_min_size(vec2(hdr.max.x - copy_w, hdr.min.y + 1.0), vec2(copy_w, 30.0));
        ui.in_rect("apl_copy_report_btn", copy_r, |ui| {
            if deck_button(
                ui,
                pal,
                tr(lang, "Copy Report", "Salin"),
                BtnVariant::Secondary,
                Some(copy_w),
                30.0,
                Some(Icon::Copy),
            )
            .clicked
            {
                let mut lines = Vec::new();
                for acc in app.apl_store.accounts.values() {
                    let short = clean_account_name(&acc.account_name);
                    let b = acc.blue_gems.map(format_commas).unwrap_or_else(|| "—".into());
                    let mut items = Vec::new();
                    for (id, &c) in &acc.items {
                        if c > 0 {
                            let n = find_item_def(id).map(|d| d.name).unwrap_or(id.as_str());
                            items.push(format!("{n} x{c}"));
                        }
                    }
                    lines.push(format!(
                        "{short} | Gems: {b} | Raids: {} (+{} Gems) | Drops: {}",
                        acc.raid_clears,
                        format_commas(acc.total_raid_gems),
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

        ui.space(10.0);

        // 1. TOP GEMS & RAID EARNINGS BANNER (NO Pink Gems!)
        let gem_gap = 10.0;
        let half_w = ((iw - gem_gap) * 0.5).max(120.0);
        let gems_row = ui.allocate(vec2(iw, 68.0));
        let total_box = Rect::from_min_size(gems_row.min, vec2(half_w, 68.0));
        let raid_box = Rect::from_min_size(gems_row.min + vec2(half_w + gem_gap, 0.0), vec2(half_w, 68.0));

        // Left: Total Gems
        {
            let b_val = total_gems.map(format_commas).unwrap_or_else(|| "—".into());
            let b_sub = gems_delta
                .map(|d| format!("{} {}", tr(lang, "Session", "Sesi"), format_signed_commas(d)))
                .unwrap_or_else(|| tr(lang, "Synced from phone", "Sinkron dari HP").into());
            let max_tw = (half_w - 58.0).max(40.0);
            let s_lbl = TextStyle::new(9.5).weight(Weight::Bold);
            let s_val = TextStyle::new(17.5).weight(Weight::Bold);
            let s_sub = TextStyle::new(10.0).weight(Weight::Medium);
            let t_lbl = truncate_text(ui, "TOTAL GEMS", &s_lbl, max_tw);
            let t_val = truncate_text(ui, &b_val, &s_val, max_tw);
            let t_sub = truncate_text(ui, &b_sub, &s_sub, max_tw);
            let l_lbl = ui.layout_text(&t_lbl, &s_lbl);
            let l_val = ui.layout_text(&t_val, &s_val);
            let l_sub = ui.layout_text(&t_sub, &s_sub);
            let mut p = ui.painter();
            p.fill(total_box, Corner::Radius(11.0), pal.input);
            p.stroke(total_box, Corner::Radius(11.0), 1.0, Color::hex(0x38BDF8).fade(0.45));
            if let Some(&img_id) = app.apl_icons.get("gem_blue") {
                p.image(
                    Rect::from_min_size(total_box.min + vec2(12.0, 18.0), vec2(30.0, 30.0)),
                    Corner::Radius(6.0),
                    img_id,
                    rect(0.0, 0.0, 1.0, 1.0),
                    Color::WHITE,
                );
            }
            p.text(total_box.min + vec2(50.0, 9.0), &l_lbl, Color::hex(0x38BDF8));
            p.text(total_box.min + vec2(50.0, 23.0), &l_val, pal.text);
            p.text(total_box.min + vec2(50.0, 47.0), &l_sub, pal.muted);
        }

        // Right: Cumulative Raid Gems Earned + Clears + live Gems/hr rate
        {
            let r_val = if total_raid_gems > 0 {
                format!("+{}", format_commas(total_raid_gems))
            } else {
                "0".into()
            };
            let run_ts: Vec<&str> = raid_runs_view.iter().map(|r| r.2.as_str()).collect();
            let r_sub = if raid_clears > 0 {
                let avg = total_raid_gems / raid_clears as u64;
                if let Some(rate) = estimate_gems_per_hour(total_raid_gems, &run_ts) {
                    format!(
                        "{raid_clears} {} · ~{}/hr · avg +{}",
                        tr(lang, "raids", "raid"),
                        format_compact_gems(rate),
                        format_commas(avg)
                    )
                } else {
                    format!("{raid_clears} {} · avg +{}", tr(lang, "raids", "raid"), format_commas(avg))
                }
            } else {
                tr(lang, "Waiting for RAID CLEARED!", "Menunggu RAID CLEARED!").into()
            };
            let max_tw = (half_w - 58.0).max(40.0);
            let s_lbl = TextStyle::new(9.5).weight(Weight::Bold);
            let s_val = TextStyle::new(17.5).weight(Weight::Bold);
            let s_sub = TextStyle::new(10.0).weight(Weight::Medium);
            let t_lbl = truncate_text(ui, tr(lang, "RAID GEMS EARNED", "GEMS DARI RAID"), &s_lbl, max_tw);
            let t_val = truncate_text(ui, &r_val, &s_val, max_tw);
            let t_sub = truncate_text(ui, &r_sub, &s_sub, max_tw);
            let l_lbl = ui.layout_text(&t_lbl, &s_lbl);
            let l_val = ui.layout_text(&t_val, &s_val);
            let l_sub = ui.layout_text(&t_sub, &s_sub);
            let mut p = ui.painter();
            p.fill(raid_box, Corner::Radius(11.0), pal.input);
            p.stroke(raid_box, Corner::Radius(11.0), 1.0, pal.success.fade(0.45));
            if let Some(&img_id) = app.apl_icons.get("gem_blue") {
                p.image(
                    Rect::from_min_size(raid_box.min + vec2(12.0, 18.0), vec2(30.0, 30.0)),
                    Corner::Radius(6.0),
                    img_id,
                    rect(0.0, 0.0, 1.0, 1.0),
                    Color::WHITE,
                );
            }
            p.text(raid_box.min + vec2(50.0, 9.0), &l_lbl, pal.success);
            p.text(raid_box.min + vec2(50.0, 23.0), &l_val, pal.text);
            p.text(raid_box.min + vec2(50.0, 47.0), &l_sub, pal.muted);
        }

        ui.space(14.0);

        // 2. VISUAL OBTAINED RAID LOOT GRID (Search Bar + Exact Rarity Filters + Official HD Icons)
        let obtained_all = collect_sorted_drops(&items_map);
        let query = app.apl_loot_search.trim().to_ascii_lowercase();
        let obtained: Vec<(String, u32)> = obtained_all
            .iter()
            .filter(|(id, _)| {
                matches_rarity_filter(id, app.apl_rarity_filter) && matches_loot_search(id, &query)
            })
            .cloned()
            .collect();
        let total_cnt: u32 = obtained.iter().map(|(_, c)| *c).sum();
        ui.horizontal(|ui| {
            label_styled(
                ui,
                tr(lang, "Obtained Raid Loot", "Item Raid Didapat"),
                13.0,
                Weight::Bold,
                pal.text,
            );
            ui.space(6.0);
            label_styled(
                ui,
                &format!("·  {total_cnt} {}", tr(lang, "item(s)", "item")),
                11.5,
                Weight::Medium,
                pal.muted,
            );
        });
        ui.space(6.0);

        // Search bar inside Obtained Raid Loot
        ui.horizontal(|ui| {
            let has_q = !app.apl_loot_search.is_empty();
            let search_w = if has_q { (iw - 70.0).max(140.0) } else { iw };
            ui.add(
                TextEdit::new(&mut app.apl_loot_search)
                    .hint(tr(
                        lang,
                        "Search loot by name, boss, or rarity...",
                        "Cari loot dari nama item, boss, atau rarity...",
                    ))
                    .width(search_w)
                    .corner(9.0),
            );
            if has_q
                && deck_button(
                    ui,
                    pal,
                    tr(lang, "Clear", "Hapus"),
                    BtnVariant::Secondary,
                    Some(62.0),
                    32.0,
                    None,
                )
                .clicked
            {
                app.apl_loot_search.clear();
            }
        });
        ui.space(6.0);

        let rar_tabs = [tr(lang, "All", "Semua"), "Secret", "Mythic", "Legendary", "Epic"];
        if let Some(rf) = segmented_row(ui, pal, &rar_tabs, app.apl_rarity_filter, iw, 28.0) {
            app.apl_rarity_filter = rf;
        }
        ui.space(8.0);

        if obtained.is_empty() {
            let empty_r = ui.allocate(vec2(iw, 86.0));
            ui.painter().fill(empty_r, Corner::Radius(11.0), pal.input);
            ui.painter().stroke(empty_r, Corner::Radius(11.0), 1.0, pal.border);
            let msg = if !query.is_empty() || app.apl_rarity_filter != 0 {
                tr(
                    lang,
                    "No obtained loot matches your current search or rarity filter.",
                    "Tidak ada item raid yang cocok dengan pencarian atau filter rarity saat ini.",
                )
            } else {
                tr(
                    lang,
                    "No raid drops yet. Phone records each RAID CLEARED! drop 24/7 automatically, or tap '+' in the catalog.",
                    "Belum ada drop raid. HP mencatat tiap drop RAID CLEARED! 24/7 otomatis, atau tekan '+' di katalog.",
                )
            };
            let ml = ui.layout_text(msg, &TextStyle::new(11.5).wrap((iw - 28.0).max(120.0)));
            ui.painter().text_centered(empty_r, &ml, pal.faint, 1.0);
        } else {
            let gap = 8.0;
            let cols = ((iw + gap) / 96.0).floor().clamp(2.0, 6.0) as usize;
            let tile_w = ((iw - gap * (cols as f32 - 1.0)) / cols as f32).max(80.0);
            let tile_h = 114.0;

            let mut idx = 0usize;
            while idx < obtained.len() {
                let row_n = (obtained.len() - idx).min(cols);
                let row_r = ui.allocate(vec2(iw, tile_h));
                for c in 0..row_n {
                    let (item_id, count) = &obtained[idx + c];
                    let card_r = Rect::from_min_size(
                        vec2(row_r.min.x + c as f32 * (tile_w + gap), row_r.min.y),
                        vec2(tile_w, tile_h),
                    );
                    let def = find_item_def(item_id);
                    let rar_col = def.map(|d| rarity_color(d.rarity)).unwrap_or(pal.border_strong);
                    let name = def.map(|d| d.name).unwrap_or(item_id.as_str());
                    let badge_txt = format!("×{count}");

                    let name_l = ui.layout_text(name, &TextStyle::new(10.0).weight(Weight::Semibold).wrap(tile_w - 12.0));
                    let badge_st = TextStyle::new(10.0).weight(Weight::Bold);
                    let badge_clipped = truncate_text(ui, &badge_txt, &badge_st, (tile_w - 18.0).max(26.0));
                    let badge_l = ui.layout_text(&badge_clipped, &badge_st);

                    ui.painter().fill(card_r, Corner::Radius(10.0), pal.input);
                    ui.painter().stroke(card_r, Corner::Radius(10.0), 1.3, rar_col.fade(0.75));

                    // Clean top-right count pill with guaranteed separation above the icon box
                    let bw = (badge_l.size.x + 12.0).clamp(26.0, tile_w - 10.0);
                    let badge_r = Rect::from_min_size(vec2(card_r.max.x - bw - 5.0, card_r.min.y + 5.0), vec2(bw, 17.0));
                    {
                        let mut p = ui.painter();
                        p.fill(badge_r, Corner::Radius(6.0), rar_col);
                        p.text_centered(badge_r, &badge_l, Color::hex(0x090D16), 1.0);
                    }

                    let ic_sz = 44.0;
                    let ic_r = Rect::from_min_size(
                        vec2(card_r.center().x - ic_sz * 0.5, card_r.min.y + 27.0),
                        vec2(ic_sz, ic_sz),
                    );
                    draw_item_icon_box(ui, app, pal, ic_r, item_id, name, rar_col);

                    let nx = card_r.min.x + ((tile_w - name_l.size.x) * 0.5).max(5.0);
                    ui.painter().text(vec2(nx.round(), (ic_r.max.y + 6.0).round()), &name_l, pal.text);
                }
                idx += row_n;
                if idx < obtained.len() {
                    ui.space(gap);
                }
            }
        }

        ui.space(14.0);

        // 3. PER-RAID GEMS & DROP HISTORY (Raid #1 +1,800, Raid #2 +2,244, Raid #3 ...)
        ui.horizontal(|ui| {
            label_styled(
                ui,
                tr(lang, "Per-Raid Gems & Drop History", "Riwayat Gems & Drop Tiap Raid"),
                12.5,
                Weight::Bold,
                pal.text,
            );
            ui.space(6.0);
            label_styled(
                ui,
                &format!("·  {} {}", raid_runs_view.len(), tr(lang, "clear(s)", "kali")),
                11.0,
                Weight::Medium,
                pal.muted,
            );
        });
        ui.space(6.0);

        let log_h = 240.0;
        let log_rect = ui.allocate(vec2(iw, log_h));
        ui.painter().fill(log_rect, Corner::Radius(10.0), pal.input);
        ui.painter().stroke(log_rect, Corner::Radius(10.0), 1.0, pal.border);

        ui.in_rect("apl_raid_runs_box", log_rect.shrink(8.0), |ui| {
            ScrollArea::new().id("apl_raid_runs_scroll").height(log_h - 16.0).show(ui, |ui| {
                if raid_runs_view.is_empty() {
                    label_wrapped(
                        ui,
                        tr(
                            lang,
                            "No raids recorded yet. Each time RAID CLEARED! appears on your phone (even while laptop is OFF), Raid #1, #2, #3... with exact +Gems and item drop will sync here.",
                            "Belum ada raid tercatat. Tiap kali RAID CLEARED! muncul di HP (meski laptop mati), Raid #1, #2, #3... beserta +Gems dan item drop akan otomatis tersinkron ke sini.",
                        ),
                        11.5,
                        Weight::Regular,
                        pal.faint,
                    );
                } else {
                    let row_w = ui.available_width().max(160.0);
                    for (acc_short, raid_no, ts, gems_gained, item_id, item_name, rarity) in &raid_runs_view {
                        let r = ui.allocate(vec2(row_w, 30.0));
                        ui.painter().fill(r, Corner::Radius(7.0), pal.card);
                        ui.painter().stroke(r, Corner::Radius(7.0), 1.0, pal.border);

                        let badge_txt = format!("Raid #{raid_no}");
                        let bl = ui.layout_text(&badge_txt, &TextStyle::new(10.5).weight(Weight::Bold));
                        let b_rect = Rect::from_min_size(r.min + vec2(6.0, 5.0), vec2((bl.size.x + 12.0).max(52.0), 20.0));
                        ui.painter().fill(b_rect, Corner::Radius(5.0), pal.raised);
                        ui.painter().text_centered(b_rect, &bl, Color::hex(0x38BDF8), 1.0);

                        let mut cx = b_rect.max.x + 8.0;
                        let gems_txt = if *gems_gained > 0 {
                            format!("+{} Gems", format_commas(*gems_gained))
                        } else {
                            "Cleared".into()
                        };
                        let gl = ui.layout_text(&gems_txt, &TextStyle::new(11.5).weight(Weight::Bold));
                        ui.painter().text(
                            vec2(cx, r.center().y - gl.size.y * 0.5),
                            &gl,
                            if *gems_gained > 0 { pal.success } else { pal.muted },
                        );
                        cx += gl.size.x + 10.0;

                        // Right-aligned timestamp (+ short account name in All Accounts mode)
                        let meta_txt = if filter_slot.is_none() {
                            format!("{acc_short} · {ts}")
                        } else {
                            ts.clone()
                        };
                        let ml = ui.layout_text(&meta_txt, &TextStyle::new(10.0).mono());
                        let meta_x = (r.max.x - ml.size.x - 8.0).max(cx + 8.0);

                        if !item_id.is_empty() {
                            if let Some(&img_id) = app.apl_icons.get(item_id.as_str()) {
                                ui.painter().image(
                                    Rect::from_min_size(vec2(cx, r.min.y + 4.0), vec2(22.0, 22.0)),
                                    Corner::Radius(4.0),
                                    img_id,
                                    rect(0.0, 0.0, 1.0, 1.0),
                                    Color::WHITE,
                                );
                                cx += 26.0;
                            }
                            let item_col = match rarity.as_str() {
                                "Secret" => Color::hex(0xFBBF24),
                                "Mythic" => Color::hex(0xFB7185),
                                "Legendary" => Color::hex(0xF59E0B),
                                "Epic" => Color::hex(0xC084FC),
                                _ => pal.secondary,
                            };
                            let i_st = TextStyle::new(11.0).weight(Weight::Semibold);
                            let avail_item_w = (meta_x - cx - 8.0).max(24.0);
                            let item_c = truncate_text(ui, item_name, &i_st, avail_item_w);
                            let il = ui.layout_text(&item_c, &i_st);
                            ui.painter().text(vec2(cx.round(), (r.center().y - il.size.y * 0.5).round()), &il, item_col);
                        }

                        ui.painter().text(
                            vec2(meta_x.round(), (r.center().y - ml.size.y * 0.5).round()),
                            &ml,
                            pal.faint,
                        );
                        ui.space(4.0);
                    }
                }
            });
        });
    });
}

fn draw_item_icon_box(
    ui: &mut Ui,
    app: &DeskApp,
    pal: Palette,
    rect_box: Rect,
    item_id: &str,
    item_name: &str,
    rar_col: Color,
) {
    if let Some(&img_id) = app.apl_icons.get(item_id) {
        ui.painter()
            .image(rect_box, Corner::Radius(6.0), img_id, rect(0.0, 0.0, 1.0, 1.0), Color::WHITE);
    } else {
        let mono = item_monogram(item_name);
        let ml = ui.layout_text(&mono, &TextStyle::new((rect_box.height() * 0.34).clamp(10.0, 14.0)).weight(Weight::Bold));
        let mut p = ui.painter();
        p.fill(rect_box, Corner::Radius(6.0), pal.raised);
        p.stroke(rect_box, Corner::Radius(6.0), 1.0, rar_col.fade(0.6));
        p.text_centered(rect_box, &ml, rar_col, 1.0);
    }
}

fn draw_inline_icon(ui: &mut Ui, app: &DeskApp, key: &str, size: f32, fallback_col: Color) {
    let r = ui.allocate(vec2(size, size));
    if let Some(&img_id) = app.apl_icons.get(key) {
        ui.painter()
            .image(r, Corner::Radius(3.0), img_id, rect(0.0, 0.0, 1.0, 1.0), Color::WHITE);
    } else {
        paint_dot(&mut ui.painter(), r.center(), size * 0.25, fallback_col);
    }
}

/// Returns tracked accounts ordered strictly like Live Grid slots (auto-detected from phone).
fn ordered_live_accounts(app: &DeskApp) -> Vec<idledeck_core::apl_tracker::AccountInventory> {
    if !app.engine.slots.is_empty() {
        let mut out = Vec::with_capacity(app.engine.slots.len());
        for slot in &app.engine.slots {
            if let Some(acc) = app.apl_store.accounts.get(&slot.slot_id) {
                let mut cloned = acc.clone();
                cloned.account_name = slot.display_title().to_string();
                out.push(cloned);
            }
        }
        return out;
    }
    app.apl_store.accounts.values().cloned().collect()
}

/// Multi-row wrapping account switcher bar so 6..12+ Live Grid accounts never clip or collide.
fn draw_wrapping_account_tabs(
    ui: &mut Ui,
    pal: Palette,
    labels: &[String],
    selected: usize,
    total_w: f32,
) -> Option<usize> {
    let pad_x = 12.0;
    let gap_x = 6.0;
    let gap_y = 6.0;
    let pill_h = 30.0;
    let inner_pad = 5.0;
    let inner_w = (total_w - inner_pad * 2.0).max(160.0);
    let st_sel = TextStyle::new(12.0).weight(Weight::Bold);
    let st_def = TextStyle::new(12.0).weight(Weight::Medium);

    // Pre-lay out tabs into wrapped rows
    let mut rows: Vec<Vec<(usize, String, f32)>> = vec![Vec::new()];
    let mut row_x = 0.0f32;
    for (idx, lbl) in labels.iter().enumerate() {
        let st = if idx == selected { &st_sel } else { &st_def };
        let clipped = truncate_text(ui, lbl, st, (inner_w - pad_x * 2.0).max(60.0));
        let measured = ui.layout_text(&clipped, st);
        let w = (measured.size.x + pad_x * 2.0).clamp(58.0, inner_w);
        if !rows.last().unwrap().is_empty() && row_x + gap_x + w > inner_w {
            rows.push(Vec::new());
            row_x = 0.0;
        }
        if !rows.last().unwrap().is_empty() {
            row_x += gap_x;
        }
        rows.last_mut().unwrap().push((idx, clipped, w));
        row_x += w;
    }

    let box_h = inner_pad * 2.0 + rows.len() as f32 * pill_h + (rows.len().saturating_sub(1) as f32) * gap_y;
    let outer = ui.allocate(vec2(total_w, box_h));
    {
        let mut p = ui.painter();
        p.fill(outer, Corner::Radius(11.0), pal.card);
        p.stroke(outer, Corner::Radius(11.0), 1.0, pal.border);
    }

    let mut picked = None;
    let mut y = outer.min.y + inner_pad;
    for row in &rows {
        let mut x = outer.min.x + inner_pad;
        for (idx, lbl, w) in row {
            let r = Rect::from_min_size(vec2(x, y), vec2(*w, pill_h));
            let id = ui.make_id(("inv_acc_tab", *idx));
            let resp = ui.interact(id, r, Sense::Click);
            if resp.hovered {
                ui.ctx.cursor = Cursor::Pointer;
            }
            if resp.clicked {
                picked = Some(*idx);
            }
            let active = *idx == selected;
            let st = if active { &st_sel } else { &st_def };
            let lay = ui.layout_text(lbl, st);
            let mut p = ui.painter();
            if active {
                p.fill(r, Corner::Radius(8.0), pal.accent);
            } else if resp.hovered {
                p.fill(r, Corner::Radius(8.0), pal.raised);
            }
            p.text_centered(
                r,
                &lay,
                if active { pal.accent_ink } else { pal.muted },
                1.0,
            );
            x += *w + gap_x;
        }
        y += pill_h + gap_y;
    }
    picked
}

fn draw_mini_loot_strip(ui: &mut Ui, app: &DeskApp, pal: Palette, obtained: &[(String, u32)], max_w: f32) {
    let chip_h = 34.0;
    let gap = 6.0;
    let cnt_st = TextStyle::new(11.0).weight(Weight::Bold);

    // Dynamically measure each chip width so large counts like ×575 or ×2833 never overflow the pill border!
    let mut rows: Vec<Vec<(usize, f32)>> = vec![Vec::new()];
    let mut cur_x = 0.0f32;
    for (idx, (_, count)) in obtained.iter().enumerate() {
        let cnt_l = ui.layout_text(&format!("×{count}"), &cnt_st);
        let chip_w = (36.0 + cnt_l.size.x + 10.0).clamp(60.0, max_w);
        if !rows.last().unwrap().is_empty() && cur_x + gap + chip_w > max_w {
            rows.push(Vec::new());
            cur_x = 0.0;
        }
        if !rows.last().unwrap().is_empty() {
            cur_x += gap;
        }
        rows.last_mut().unwrap().push((idx, chip_w));
        cur_x += chip_w;
    }

    for (ri, row) in rows.iter().enumerate() {
        let row_r = ui.allocate(vec2(max_w, chip_h));
        let mut cx = row_r.min.x;
        for &(idx, chip_w) in row {
            let (item_id, count) = &obtained[idx];
            let r = Rect::from_min_size(vec2(cx, row_r.min.y), vec2(chip_w, chip_h));
            let def = find_item_def(item_id);
            let rar_col = def.map(|d| rarity_color(d.rarity)).unwrap_or(pal.border);
            let name = def.map(|d| d.name).unwrap_or(item_id.as_str());
            let cnt_l = ui.layout_text(&format!("×{count}"), &cnt_st);
            ui.painter().fill(r, Corner::Radius(8.0), pal.input);
            ui.painter().stroke(r, Corner::Radius(8.0), 1.0, rar_col.fade(0.65));
            draw_item_icon_box(
                ui,
                app,
                pal,
                Rect::from_min_size(r.min + vec2(4.0, 4.0), vec2(26.0, 26.0)),
                item_id,
                name,
                rar_col,
            );
            ui.painter()
                .text(vec2((r.min.x + 35.0).round(), (r.center().y - cnt_l.size.y * 0.5).round()), &cnt_l, pal.text);
            cx += chip_w + gap;
        }
        if ri + 1 < rows.len() {
            ui.space(gap);
        }
    }
}

fn collect_sorted_drops(items: &BTreeMap<String, u32>) -> Vec<(String, u32)> {
    let mut out: Vec<(String, u32)> = items
        .iter()
        .filter(|&(_, &c)| c > 0)
        .map(|(k, &c)| (k.clone(), c))
        .collect();
    out.sort_by(|a, b| {
        let ra = find_item_def(&a.0).map(|d| rarity_rank(d.rarity)).unwrap_or(99);
        let rb = find_item_def(&b.0).map(|d| rarity_rank(d.rarity)).unwrap_or(99);
        ra.cmp(&rb).then_with(|| b.1.cmp(&a.1)).then_with(|| a.0.cmp(&b.0))
    });
    out
}

fn matches_rarity_filter(item_id: &str, filter_idx: usize) -> bool {
    if filter_idx == 0 {
        return true;
    }
    let Some(def) = find_item_def(item_id) else {
        return false;
    };
    match filter_idx {
        1 => def.rarity == ItemRarity::Secret,
        2 => def.rarity == ItemRarity::Mythic,
        3 => def.rarity == ItemRarity::Legendary,
        4 => def.rarity == ItemRarity::Epic,
        _ => true,
    }
}

fn matches_loot_search(item_id: &str, query_lower: &str) -> bool {
    if query_lower.is_empty() {
        return true;
    }
    if item_id.to_ascii_lowercase().contains(query_lower) {
        return true;
    }
    if let Some(def) = find_item_def(item_id) {
        return def.name.to_ascii_lowercase().contains(query_lower)
            || def.boss.label().to_ascii_lowercase().contains(query_lower)
            || def.rarity.label().to_ascii_lowercase().contains(query_lower);
    }
    false
}

/// Dedicated Discord Webhook card for Inventory & Gems (instant report + 24/7 phone Secret/Mythic alerts & periodic summary).
fn draw_inventory_webhook_card(ui: &mut Ui, app: &mut DeskApp, pal: Palette, col_w: f32) {
    let lang = app.lang();
    matte_card(ui, pal, col_w, 14.0, |ui| {
        let iw = ui.available_width().max(220.0);
        ui.horizontal(|ui| {
            label_styled(
                ui,
                tr(lang, "Discord Webhook · Inventory & Gems", "Discord Webhook · Inventaris & Gems"),
                14.0,
                Weight::Bold,
                pal.text,
            );
            ui.space(8.0);
            let active = !app.config.apl_webhook_url.trim().is_empty();
            label_styled(
                ui,
                if active { tr(lang, "· Configured", "· Aktif") } else { tr(lang, "· Not set", "· Belum diisi") },
                11.0,
                Weight::Semibold,
                if active { pal.success } else { pal.faint },
            );
        });
        ui.space(4.0);
        label_wrapped(
            ui,
            tr(
                lang,
                "Send rich Gems & Raid Loot summaries to Discord, plus automatic 24/7 phone alerts for Secret/Mythic drops and scheduled reports.",
                "Kirim ringkasan Gems & Loot Raid ke Discord, plus notifikasi otomatis 24/7 dari HP saat drop Secret/Mythic dan laporan berkala.",
            ),
            11.5,
            Weight::Regular,
            pal.muted,
        );
        ui.space(10.0);

        let enter_save_wh = ui
            .add(
                TextEdit::new(&mut app.apl_webhook_url_draft)
                    .hint("https://discord.com/api/webhooks/...")
                    .width(iw)
                    .corner(9.0),
            )
            .submitted;
        ui.space(8.0);

        ui.horizontal(|ui| {
            if enter_save_wh
                || deck_button(
                    ui,
                    pal,
                    tr(lang, "Save Webhook", "Simpan Webhook"),
                    BtnVariant::Primary,
                    None,
                    32.0,
                    Some(Icon::Check),
                )
                .clicked
            {
                app.config.apl_webhook_url = app.apl_webhook_url_draft.trim().to_string();
                app.save_config(ui.ctx);
                app.sync_apl_webhook_to_phone();
                ui.ctx.toast(
                    Some(Icon::Check),
                    tr(
                        lang,
                        "Inventory webhook saved & synced to phone (24/7)",
                        "Webhook Inventaris disimpan & disinkron ke HP (24/7)",
                    ),
                );
            }

            if deck_button(
                ui,
                pal,
                tr(lang, "Send Report Now", "Kirim Laporan Sekarang"),
                BtnVariant::Secondary,
                None,
                32.0,
                Some(Icon::Play),
            )
            .clicked
            {
                if app.apl_webhook_url_draft.trim().is_empty() {
                    ui.ctx.toast(
                        Some(Icon::Warning),
                        tr(lang, "Paste a Discord Webhook URL first", "Tempel URL Discord Webhook terlebih dahulu"),
                    );
                } else {
                    app.config.apl_webhook_url = app.apl_webhook_url_draft.trim().to_string();
                    app.save_config(ui.ctx);
                    app.sync_apl_webhook_to_phone();
                    app.send_apl_webhook_now();
                    ui.ctx.toast(
                        Some(Icon::Info),
                        tr(lang, "Sending Inventory & Gems report to Discord...", "Mengirim laporan Inventaris & Gems ke Discord..."),
                    );
                }
            }
        });

        ui.space(10.0);

        ui.horizontal(|ui| {
            let alert_on = app.config.apl_webhook_alert_rare;
            let alert_lbl = if alert_on {
                tr(lang, "Secret / Mythic Drop Alert: ON", "Alert Drop Secret / Mythic: ON")
            } else {
                tr(lang, "Secret / Mythic Drop Alert: OFF", "Alert Drop Secret / Mythic: OFF")
            };
            if deck_button(
                ui,
                pal,
                alert_lbl,
                if alert_on { BtnVariant::Success } else { BtnVariant::Secondary },
                None,
                30.0,
                None,
            )
            .clicked
            {
                app.config.apl_webhook_alert_rare = !app.config.apl_webhook_alert_rare;
                app.save_config(ui.ctx);
                app.sync_apl_webhook_to_phone();
                ui.ctx.toast(
                    Some(Icon::Check),
                    if app.config.apl_webhook_alert_rare {
                        tr(lang, "24/7 Secret/Mythic Discord alert enabled", "Alert Discord Secret/Mythic 24/7 diaktifkan")
                    } else {
                        tr(lang, "Secret/Mythic Discord alert disabled", "Alert Discord Secret/Mythic dimatikan")
                    },
                );
            }
        });

        ui.space(8.0);
        label_styled(
            ui,
            tr(lang, "Auto Summary Interval (24/7 Phone)", "Interval Laporan Otomatis (HP 24/7)"),
            11.5,
            Weight::Semibold,
            pal.secondary,
        );
        ui.space(4.0);
        const INTERVALS: [u32; 4] = [0, 15, 30, 60];
        let labels = [tr(lang, "Off", "Mati"), "15m", "30m", "60m"];
        let cur_idx = INTERVALS
            .iter()
            .position(|&m| m == app.config.apl_webhook_interval_min)
            .unwrap_or(0);
        if let Some(picked) = segmented_row(ui, pal, &labels, cur_idx, iw.min(360.0), 30.0) {
            app.config.apl_webhook_interval_min = INTERVALS[picked];
            app.save_config(ui.ctx);
            app.sync_apl_webhook_to_phone();
            let note = if INTERVALS[picked] == 0 {
                tr(lang, "Scheduled Inventory webhook disabled", "Laporan berkala Inventaris dimatikan").into()
            } else {
                format!(
                    "{} {}m",
                    tr(lang, "Inventory Discord report every", "Laporan Discord Inventaris tiap"),
                    INTERVALS[picked]
                )
            };
            ui.ctx.toast(Some(Icon::Check), note);
        }
    });
}

fn parse_hms_seconds(hms: &str) -> Option<i64> {
    let mut parts = hms.split(':');
    let h: i64 = parts.next()?.parse().ok()?;
    let m: i64 = parts.next()?.parse().ok()?;
    let s: i64 = parts.next()?.parse().ok()?;
    Some(h * 3600 + m * 60 + s)
}

fn estimate_gems_per_hour(total_raid_gems: u64, timestamps: &[&str]) -> Option<u64> {
    if total_raid_gems == 0 || timestamps.len() < 2 {
        return None;
    }
    let mut secs: Vec<i64> = timestamps.iter().filter_map(|t| parse_hms_seconds(t)).collect();
    if secs.len() < 2 {
        return None;
    }
    secs.sort_unstable();
    let mut span = *secs.last()? - secs[0];
    if span < 0 {
        span += 86_400;
    }
    if span < 20 {
        return None;
    }
    Some(((total_raid_gems as f64) * 3600.0 / (span as f64)).round() as u64)
}

fn format_compact_gems(n: u64) -> String {
    if n >= 1_000_000 {
        format!("{:.2}M", n as f64 / 1_000_000.0)
    } else if n >= 1_000 {
        format!("{:.1}k", n as f64 / 1_000.0)
    } else {
        n.to_string()
    }
}

fn rarity_rank(r: ItemRarity) -> u8 {
    match r {
        ItemRarity::Secret => 0,
        ItemRarity::Mythic => 1,
        ItemRarity::Legendary => 2,
        ItemRarity::Epic => 3,
        ItemRarity::Material => 4,
    }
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
