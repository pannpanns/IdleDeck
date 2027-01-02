//! All 8 IdleDeck Desktop views plus the shared Glass Sidebar / collapsed Rail.

pub mod adb_scrcpy;
pub mod automation;
pub mod full_view;
pub mod inventory;
pub mod live_grid;
pub mod performance;
pub mod phone_screen;
pub mod settings;
pub mod slots;

use idledeck_core::client::ConnectionPhase;
use idledeck_core::updater::UpdateStatus;
use rust_glass::context::Cursor;
use rust_glass::prelude::*;

use crate::i18n::tr;
use crate::state::{DeskApp, SettingsTab, Tab};
use crate::theme::Palette;
use crate::widgets::{animate_seeded, paint_brand_mark, paint_dot};

pub const SIDEBAR_FULL_W: f32 = 232.0;
pub const SIDEBAR_RAIL_W: f32 = 64.0;

pub fn draw_sidebar(app: &mut DeskApp, ctx: &mut Context, pal: Palette, rect: Rect, collapsed: bool) {
    if app.brand_image.is_none()
        && let Some(icon) = crate::load_window_icon()
    {
        app.brand_image = Some(ctx.add_image(icon.width, icon.height, icon.rgba));
    }
    Panel::new("idledeck_sidebar", rect)
        .corner(Corner::Radius(16.0))
        .padding(if collapsed { 10.0 } else { 14.0 })
        .show(ctx, |ui| {
            if collapsed {
                draw_rail_contents(app, ui, pal);
            } else {
                draw_full_sidebar_contents(app, ui, pal);
            }
        });
}

fn draw_rail_contents(app: &mut DeskApp, ui: &mut Ui, pal: Palette) {
    let lang = app.lang();
    let top = ui.allocate(vec2(ui.available_width(), 34.0));
    let mark_pos = vec2(top.center().x - 16.0, top.min.y + 1.0);
    if let Some(image) = app.brand_image {
        paint_brand_mark(&mut ui.painter(), mark_pos, 32.0, image);
    }

    ui.space(8.0);
    let div = ui.allocate(vec2(ui.available_width(), 1.0));
    ui.painter().fill(div, 0.0, pal.border);
    ui.space(10.0);

    let items = [
        (Tab::LiveGrid, Icon::Grid, tr(lang, "Live Grid", "Live Grid")),
        (Tab::PhoneScreen, Icon::Smartphone, tr(lang, "Phone Screen", "Layar HP")),
        (Tab::Inventory, Icon::Layers, tr(lang, "Inventory & Gems", "Inventaris & Gems")),
        (Tab::Slots, Icon::User, tr(lang, "Slots & Accounts", "Slot & Akun")),
        (Tab::Automation, Icon::Repeat, tr(lang, "Automation", "Otomasi")),
        (Tab::Performance, Icon::Sliders, tr(lang, "Performance", "Performa")),
        (Tab::AdbScrcpy, Icon::Flash, "USB & ADB (scrcpy)"),
        (Tab::Settings, Icon::Gear, tr(lang, "Settings", "Pengaturan")),
    ];
    let w = ui.available_width();
    let list_origin = ui.next_pos();
    let item_h = 40.0;
    let stride = item_h + ui.spacing + 4.0;
    let active_idx = items.iter().position(|(t, _, _)| *t == app.tab).unwrap_or(0);
    let target_y = list_origin.y + active_idx as f32 * stride;
    let anim_y = animate_seeded(ui.ctx, Id::new("rail_pill_y"), target_y, Tuning::new(0.26, 0.86));
    let pill_r = Rect::from_min_size(vec2(list_origin.x, anim_y), vec2(w, item_h));
    {
        let mut p = ui.painter();
        p.fill(pill_r, Corner::Radius(10.0), pal.raised);
        p.stroke(pill_r, Corner::Radius(10.0), 1.0, pal.border_strong);
        let accent_bar = Rect::from_min_size(vec2(pill_r.min.x + 2.0, pill_r.min.y + 9.0), vec2(3.0, item_h - 18.0));
        p.fill(accent_bar, Corner::Capsule, Color::hex(0x4ADE80));
    }

    for (tab, ic, tip) in items {
        let active = app.tab == tab;
        let r = ui.allocate_response(vec2(w, item_h), Sense::Press);
        ui.focusable(r.id);
        if r.hovered {
            ui.ctx.cursor = Cursor::Pointer;
        }
        if r.pressed || r.clicked {
            app.select_tab(tab);
            ui.ctx.request_relayout();
        }
        let hov = ui.ctx.animate_bool(r.id.with("hov"), r.hovered && !active, Tuning::new(0.16, 1.0));
        let mut p = ui.painter();
        if hov > 0.01 && !active {
            p.fill(r.rect, Corner::Radius(10.0), pal.raised.fade(0.55 * hov));
        }
        let ic_col = if active { pal.text } else { pal.muted.lerp(pal.text, hov * 0.5) };
        p.icon(r.rect.center(), 18.0, ic, ic_col);
        if r.hovered {
            tooltip(ui.ctx, r.id, r.rect, tip);
        }
        ui.space(4.0);
    }

    let rem = (ui.available_height() - 34.0).max(8.0);
    ui.space(rem);
    let dot_box = ui.allocate(vec2(ui.available_width(), 14.0));
    let dot_color = match &app.phase {
        ConnectionPhase::Connected { .. } => pal.success,
        ConnectionPhase::Error { .. } => pal.danger,
        _ => pal.faint,
    };
    paint_dot(&mut ui.painter(), dot_box.center(), 4.5, dot_color);
    let copy_r = ui.allocate(vec2(ui.available_width(), 14.0));
    let copy_l = ui.layout_text("© pannpanns", &TextStyle::new(8.0).weight(Weight::Medium));
    ui.painter().text_centered(copy_r, &copy_l, pal.faint, 0.75);
}

fn draw_full_sidebar_contents(app: &mut DeskApp, ui: &mut Ui, pal: Palette) {
    let lang = app.lang();
    let w = ui.available_width();

    // Brand Row
    let brand_rect = ui.allocate(vec2(w, 42.0));
    {
        let title_st = TextStyle::new(17.5).weight(Weight::Bold);
        let title_lay = ui.layout_text("IdleDeck", &title_st);
        let ver_st = TextStyle::new(10.0).weight(Weight::Semibold);
        let ver_lay = ui.layout_text(concat!("v", env!("CARGO_PKG_VERSION")), &ver_st);
        let sub_st = TextStyle::new(9.5).weight(Weight::Semibold);
        let sub_lay = ui.layout_text("DESKTOP CONTROLLER", &sub_st);

        let mut p = ui.painter();
        if let Some(image) = app.brand_image {
            paint_brand_mark(&mut p, brand_rect.min + vec2(0.0, 3.0), 36.0, image);
        }
        p.text(brand_rect.min + vec2(43.0, 1.0), &title_lay, pal.text);
        let tag_r = Rect::from_min_size(vec2(brand_rect.max.x - 48.0, brand_rect.min.y + 2.0), vec2(48.0, 19.0));
        p.fill(tag_r, Corner::Radius(6.0), pal.raised);
        p.stroke(tag_r, Corner::Radius(6.0), 1.0, pal.border);
        p.text_centered(tag_r, &ver_lay, pal.muted, 1.0);
        p.text(brand_rect.min + vec2(43.0, 25.0), &sub_lay, pal.faint);
    }

    ui.space(10.0);

    // Device Switcher Card
    let dev_r = ui.allocate_response(vec2(w, 72.0), Sense::Click);
    ui.focusable(dev_r.id);
    if dev_r.hovered {
        ui.ctx.cursor = Cursor::Pointer;
    }
    if dev_r.clicked {
        app.switcher_open = !app.switcher_open;
    }

    let (dev_title, dev_status, dev_sub, dot_color) = match &app.phase {
        ConnectionPhase::Connected { device_name, latency_ms } => {
            let lat = latency_ms
                .map(|m| format!("{} · {m} ms", tr(lang, "Connected", "Terhubung")))
                .unwrap_or_else(|| tr(lang, "Connected", "Terhubung").into());
            let sub = app
                .config
                .active_device()
                .map(|d| format!("{}:{}", d.host, d.port))
                .unwrap_or_else(|| "IdleDeck Android".into());
            (device_name.clone(), lat, sub, pal.success)
        }
        ConnectionPhase::Connecting { attempt, .. } => (
            app.config
                .active_device()
                .map(|d| d.name.clone())
                .unwrap_or_else(|| tr(lang, "Connecting...", "Menyambung...").into()),
            format!("{} (#{attempt})...", tr(lang, "Connecting", "Menyambung")),
            tr(lang, "Waiting for PIN handshake", "Menunggu handshake PIN").into(),
            pal.muted,
        ),
        ConnectionPhase::Error { .. } => (
            app.config
                .active_device()
                .map(|d| d.name.clone())
                .unwrap_or_else(|| tr(lang, "Connection Failed", "Koneksi Gagal").into()),
            tr(lang, "Disconnected · Click to edit", "Terputus · Klik untuk ubah").into(),
            tr(lang, "Check Tailscale / PIN", "Cek Tailscale / PIN").into(),
            pal.danger,
        ),
        ConnectionPhase::Disconnected => (
            tr(lang, "No Device", "Belum ada perangkat").into(),
            tr(lang, "Not connected", "Tidak terhubung").into(),
            tr(lang, "Click to add a phone", "Klik untuk tambah HP").into(),
            pal.faint,
        ),
    };

    {
        let t1 = ui.layout_text(&dev_title, &TextStyle::new(13.0).weight(Weight::Bold));
        let t2 = ui.layout_text(&dev_status, &TextStyle::new(11.0).weight(Weight::Medium));
        let t3 = ui.layout_text(&dev_sub, &TextStyle::new(10.0).weight(Weight::Regular));
        let mut p = ui.painter();
        let bg = if dev_r.hovered { pal.raised.lerp(pal.text, 0.04) } else { pal.raised };
        p.fill(dev_r.rect, Corner::Radius(11.0), bg);
        p.stroke(dev_r.rect, Corner::Radius(11.0), 1.0, pal.border_strong);
        p.text(dev_r.rect.min + vec2(12.0, 10.0), &t1, pal.text);
        p.icon(vec2(dev_r.rect.max.x - 16.0, dev_r.rect.min.y + 18.0), 13.0, Icon::ChevronDown, pal.muted);
        paint_dot(&mut p, dev_r.rect.min + vec2(15.5, 36.5), 3.5, dot_color);
        p.text(dev_r.rect.min + vec2(25.0, 30.0), &t2, dot_color);
        p.text(dev_r.rect.min + vec2(12.0, 50.0), &t3, pal.faint);
    }

    ui.space(10.0);
    let div = ui.allocate(vec2(w, 1.0));
    ui.painter().fill(div, 0.0, pal.border);
    ui.space(10.0);

    // 8 Navigation Items with smooth sliding spring active indicator
    let nav_items = [
        (Tab::LiveGrid, Icon::Grid, tr(lang, "Live Grid", "Live Grid")),
        (Tab::PhoneScreen, Icon::Smartphone, tr(lang, "Phone Screen", "Layar HP")),
        (Tab::Inventory, Icon::Layers, tr(lang, "Inventory & Gems", "Inventaris & Gems")),
        (Tab::Slots, Icon::User, tr(lang, "Slots & Accounts", "Slot & Akun")),
        (Tab::Automation, Icon::Repeat, tr(lang, "Automation", "Otomasi")),
        (Tab::Performance, Icon::Sliders, tr(lang, "Performance", "Performa")),
        (Tab::AdbScrcpy, Icon::Flash, "USB & ADB (scrcpy)"),
        (Tab::Settings, Icon::Gear, tr(lang, "Settings", "Pengaturan")),
    ];
    let nav_origin = ui.next_pos();
    let item_h = 36.0;
    let stride = item_h + ui.spacing + 3.0;
    let active_idx = nav_items.iter().position(|(t, _, _)| *t == app.tab).unwrap_or(0);
    let target_y = nav_origin.y + active_idx as f32 * stride;
    let anim_y = animate_seeded(ui.ctx, Id::new("sb_pill_y"), target_y, Tuning::new(0.26, 0.86));
    let pill_r = Rect::from_min_size(vec2(nav_origin.x, anim_y), vec2(w, item_h));
    {
        let mut p = ui.painter();
        p.fill(pill_r, Corner::Radius(10.0), pal.raised);
        p.stroke(pill_r, Corner::Radius(10.0), 1.0, pal.border_strong);
        let accent_bar = Rect::from_min_size(vec2(pill_r.min.x + 2.5, pill_r.min.y + 8.0), vec2(3.0, item_h - 16.0));
        p.fill(accent_bar, Corner::Capsule, Color::hex(0x4ADE80));
    }

    for (tab, ic, label) in nav_items {
        let active = app.tab == tab;
        let r = ui.allocate_response(vec2(w, item_h), Sense::Press);
        ui.focusable(r.id);
        if r.hovered {
            ui.ctx.cursor = Cursor::Pointer;
        }
        if r.pressed || r.clicked {
            app.select_tab(tab);
            ui.ctx.request_relayout();
        }
        let hov = ui.ctx.animate_bool(r.id.with("hov"), r.hovered && !active, Tuning::new(0.16, 1.0));
        let st = TextStyle::new(12.5).weight(if active { Weight::Semibold } else { Weight::Medium });
        let lay = ui.layout_text(label, &st);
        let fg = if active { pal.text } else { pal.muted.lerp(pal.text, hov * 0.55) };
        let mut p = ui.painter();
        if hov > 0.01 && !active {
            p.fill(r.rect, Corner::Radius(10.0), pal.raised.fade(0.55 * hov));
        }
        p.icon(vec2(r.rect.min.x + 19.0, r.rect.center().y), 15.0, ic, fg);
        p.text(vec2(r.rect.min.x + 37.0, r.rect.center().y - lay.size.y * 0.5), &lay, fg);
        ui.space(3.0);
    }

    ui.space(6.0);
    let add_r = ui.allocate_response(vec2(w, 34.0), Sense::Click);
    ui.focusable(add_r.id);
    if add_r.hovered {
        ui.ctx.cursor = Cursor::Pointer;
    }
    if add_r.clicked {
        app.open_add_device_modal(None);
    }
    {
        let lay = ui.layout_text(
            tr(lang, "Add Phone Device", "Tambah Perangkat HP"),
            &TextStyle::new(11.5).weight(Weight::Semibold),
        );
        let mut p = ui.painter();
        let bg = if add_r.hovered { pal.raised } else { pal.card };
        p.fill(add_r.rect, Corner::Radius(9.0), bg);
        p.stroke(add_r.rect, Corner::Radius(9.0), 1.0, pal.border);
        p.icon(vec2(add_r.rect.min.x + 16.0, add_r.rect.center().y), 13.0, Icon::Plus, pal.muted);
        p.text(vec2(add_r.rect.min.x + 32.0, add_r.rect.center().y - lay.size.y * 0.5), &lay, pal.muted);
    }

    // Compact update pill when a new release is available
    let update_pill_lbl = match &app.update_status {
        UpdateStatus::Available { latest, .. } => Some(format!(
            "{} v{latest}",
            tr(lang, "Update available:", "Update tersedia:")
        )),
        UpdateStatus::ReadyToInstall { latest, .. } => Some(format!(
            "{} v{latest}",
            tr(lang, "Install & Restart", "Pasang & Restart")
        )),
        _ => None,
    };
    let upd_h = if update_pill_lbl.is_some() { 38.0 } else { 0.0 };

    let tel_h = 136.0;
    let copy_h = 16.0;
    let spacer = (ui.available_height() - tel_h - upd_h - copy_h - 10.0).max(10.0);
    ui.space(spacer);

    if let Some(lbl) = update_pill_lbl {
        let ur = ui.allocate_response(vec2(w, 32.0), Sense::Click);
        ui.focusable(ur.id);
        if ur.hovered {
            ui.ctx.cursor = Cursor::Pointer;
        }
        if ur.clicked {
            app.settings_tab = SettingsTab::Updates;
            app.select_tab(Tab::Settings);
        }
        let lay = ui.layout_text(&lbl, &TextStyle::new(11.5).weight(Weight::Semibold));
        let mut p = ui.painter();
        p.fill(ur.rect, Corner::Radius(9.0), pal.success_bg);
        p.stroke(ur.rect, Corner::Radius(9.0), 1.0, pal.success_border);
        p.icon(vec2(ur.rect.min.x + 15.0, ur.rect.center().y), 13.0, Icon::Download, pal.success);
        p.text(vec2(ur.rect.min.x + 29.0, ur.rect.center().y - lay.size.y * 0.5), &lay, pal.success);
        ui.space(6.0);
    }

    let tel_r = ui.allocate(vec2(w, tel_h));
    let connected = app.is_connected();
    let has_sys_ram = connected && app.engine.device_ram_kib > 0 && (app.engine.system_ram_used_kib > 0 || app.engine.system_ram_avail_kib > 0);
    let ram_str = if has_sys_ram {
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
    let ram_sub = if has_sys_ram {
        format!(
            "{:.2} GiB {} · {} {:.2} GiB",
            app.engine.system_ram_avail_kib as f64 / (1024.0 * 1024.0),
            tr(lang, "free", "tersedia"),
            tr(lang, "Slots", "Slot"),
            app.engine.total_ram_kib as f64 / (1024.0 * 1024.0),
        )
    } else {
        String::new()
    };
    let ram_frac = if has_sys_ram {
        (app.engine.system_ram_used_kib as f32 / app.engine.device_ram_kib as f32).clamp(0.0, 1.0)
    } else if connected && app.engine.device_ram_kib > 0 {
        (app.engine.total_ram_kib as f32 / app.engine.device_ram_kib as f32).clamp(0.0, 1.0)
    } else {
        0.0
    };
    let smooth_ram = animate_seeded(ui.ctx, Id::new("sb_ram_bar"), ram_frac, Tuning::new(0.45, 0.95));
    let cpu_str = if connected {
        let t = app.engine.cpu_temp_c.map(|v| format!("{v:.0}°C")).unwrap_or_else(|| "—".into());
        match app.engine.cpu_usage_pct {
            Some(u) => format!("{t} · {u:.0}%"),
            None => t,
        }
    } else {
        "—".into()
    };
    let bat_str = if connected {
        let b = app.engine.battery_temp_c.map(|v| format!("{v:.0}°C")).unwrap_or_else(|| "—".into());
        match app.engine.battery_pct {
            Some(pct) => format!("{b} · {pct}%"),
            None => b,
        }
    } else {
        "—".into()
    };
    let adb_str = if app.adb_devices.is_empty() {
        tr(lang, "None", "Tidak ada").into()
    } else {
        format!("{} {}", app.adb_devices.len(), tr(lang, "ready", "aktif"))
    };

    {
        let hdr = ui.layout_text(tr(lang, "DEVICE TELEMETRY", "TELEMETRI HP"), &TextStyle::new(9.5).weight(Weight::Bold));
        let k1 = ui.layout_text("RAM", &TextStyle::new(10.5));
        let v1 = ui.layout_text(&ram_str, &TextStyle::new(10.5).weight(Weight::Semibold));
        let v1_sub = if !ram_sub.is_empty() {
            Some(ui.layout_text(&ram_sub, &TextStyle::new(9.2).weight(Weight::Medium)))
        } else {
            None
        };
        let k2 = ui.layout_text("CPU", &TextStyle::new(10.5));
        let v2 = ui.layout_text(&cpu_str, &TextStyle::new(10.5).weight(Weight::Semibold));
        let k3 = ui.layout_text(tr(lang, "Battery", "Baterai"), &TextStyle::new(10.5));
        let v3 = ui.layout_text(&bat_str, &TextStyle::new(10.5).weight(Weight::Semibold));
        let k4 = ui.layout_text("USB / ADB", &TextStyle::new(10.5));
        let v4 = ui.layout_text(&adb_str, &TextStyle::new(10.5).weight(Weight::Semibold));

        let bar_col = if smooth_ram >= 0.88 {
            pal.danger
        } else if smooth_ram >= 0.72 {
            Color::hex(0xF59E0B)
        } else {
            pal.accent
        };

        let mut p = ui.painter();
        p.fill(tel_r, Corner::Radius(12.0), pal.card);
        p.stroke(tel_r, Corner::Radius(12.0), 1.0, pal.border);
        let x0 = tel_r.min.x + 11.0;
        let xr = tel_r.max.x - 11.0;
        p.text(vec2(x0, tel_r.min.y + 8.0), &hdr, pal.faint);

        p.text(vec2(x0, tel_r.min.y + 25.0), &k1, pal.muted);
        p.text(vec2(xr - v1.size.x, tel_r.min.y + 25.0), &v1, pal.text);

        let bar = Rect::from_min_size(vec2(x0, tel_r.min.y + 42.0), vec2(xr - x0, 4.5));
        p.fill(bar, Corner::Radius(3.0), pal.raised);
        if smooth_ram > 0.01 {
            p.fill(Rect::from_min_size(bar.min, vec2(bar.width() * smooth_ram, 4.5)), Corner::Radius(3.0), bar_col);
        }
        if let Some(sub) = &v1_sub {
            p.text(vec2(x0, tel_r.min.y + 50.0), sub, pal.faint);
        }

        let cpu_y = if v1_sub.is_some() { 68.0 } else { 58.0 };
        p.text(vec2(x0, tel_r.min.y + cpu_y), &k2, pal.muted);
        p.text(vec2(xr - v2.size.x, tel_r.min.y + cpu_y), &v2, pal.text);

        p.text(vec2(x0, tel_r.min.y + cpu_y + 20.0), &k3, pal.muted);
        p.text(vec2(xr - v3.size.x, tel_r.min.y + cpu_y + 20.0), &v3, pal.text);

        p.text(vec2(x0, tel_r.min.y + cpu_y + 40.0), &k4, pal.muted);
        p.text(
            vec2(xr - v4.size.x, tel_r.min.y + cpu_y + 40.0),
            &v4,
            if app.adb_devices.is_empty() { pal.faint } else { pal.success },
        );
    }

    ui.space(4.0);
    let copy_r = ui.allocate(vec2(w, copy_h));
    let copy_l = ui.layout_text("© pannpanns", &TextStyle::new(9.5).weight(Weight::Medium));
    ui.painter().text_centered(copy_r, &copy_l, pal.faint, 0.72);
}
