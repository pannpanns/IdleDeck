//! Honest offline Simulator engine for testing IdleDeck Desktop UI without an attached phone.

use std::collections::HashMap;

use idledeck_proto::{AfkMode, ClientMessage, EngineState, SlotSnapshot, TouchAction, clamp_uv};

#[derive(Clone, Debug)]
pub struct DecodedFrame {
    pub slot_id: i32,
    pub width: u32,
    pub height: u32,
    pub rgba: Vec<u8>,
}

pub struct SimulatorEngine {
    pub state: EngineState,
    tick: u32,
    last_touch: HashMap<i32, (f32, f32, u32)>,
}

impl Default for SimulatorEngine {
    fn default() -> Self {
        Self::new()
    }
}

impl SimulatorEngine {
    pub fn new() -> Self {
        let slots = vec![
            sim_slot(0, 0, "com.roblox.client", "Utama", "Utama (SIM)", 2, 290 * 1024),
            sim_slot(999, 999, "com.roblox.client", "XSpace", "XSpace (SIM)", 3, 267 * 1024),
            sim_slot(10001, 0, "multi.parallel.dualspace.cloner", "Cloner", "Cloner (SIM)", 4, 273 * 1024),
            sim_slot(10002, 0, "com.multiverseapp", "Multiverse (Utama)", "Multiverse Utama (SIM)", 5, 287 * 1024),
            sim_slot(10003, 999, "com.multiverseapp", "Multiverse (XSpace)", "Multiverse XSpace (SIM)", 6, 273 * 1024),
        ];

        let state = EngineState {
            device_name: "Mode Simulator (Offline)".into(),
            android_version: "Android 11 (SIM)".into(),
            app_version: "4.0.0-sim".into(),
            service_version: 80,
            shizuku_ready: true,
            total_ram_kib: slots.iter().map(|s| s.ram_kib as u64).sum(),
            device_ram_kib: 6 * 1024 * 1024,
            cpu_temp_c: Some(52.0),
            battery_temp_c: Some(31.0),
            battery_pct: Some(100),
            fps_cap: 10,
            trim_seconds: 10,
            afk_minutes: 15,
            afk_mode: AfkMode::SafeTap,
            webhook_url: String::new(),
            webhook_minutes: 0,
            webhook_status: "Simulator · tidak mengirim ke Discord".into(),
            guard_active: false,
            guard_vip_link: String::new(),
            guard_usernames: String::new(),
            auto_reconnect: true,
            batch_fitting: false,
            slots,
            history: vec![
                "[SIM] Mode Simulator offline aktif untuk uji UI IdleDeck Desktop".into(),
                "[SIM] Semua tombol, rename, Full View sentuh, & tema bisa diuji lokal".into(),
            ],
        };

        Self { state, tick: 0, last_touch: HashMap::new() }
    }

    fn log(&mut self, msg: impl Into<String>) {
        self.state.history.insert(0, format!("[SIM] {}", msg.into()));
        if self.state.history.len() > 80 {
            self.state.history.truncate(80);
        }
    }

    fn recompute_ram(&mut self) {
        self.state.total_ram_kib = self
            .state
            .slots
            .iter()
            .filter(|s| s.live)
            .map(|s| s.ram_kib as u64)
            .sum();
    }

    pub fn handle_command(&mut self, cmd: ClientMessage) -> Option<(String, bool)> {
        match cmd {
            ClientMessage::FitSlot { slot_id } => {
                let mut name = None;
                for s in &mut self.state.slots {
                    if s.slot_id == slot_id {
                        s.on_vd = true;
                        s.live = true;
                        s.fitting = false;
                        s.ram_kib = s.ram_kib.max(240 * 1024);
                        s.status_text = format!("Layar virtual #{} · Simulasi aktif", s.display_id);
                        name = Some(s.display_title().to_string());
                    }
                }
                self.recompute_ram();
                if let Some(n) = name {
                    self.log(format!("Fit clone selesai: {n}"));
                    return Some((format!("Simulasi: {n} aktif di Live Grid"), false));
                }
            }
            ClientMessage::FitAll => {
                for s in &mut self.state.slots {
                    s.on_vd = true;
                    s.live = true;
                    s.fitting = false;
                    s.ram_kib = s.ram_kib.max(245 * 1024);
                    s.status_text = format!("Layar virtual #{} · Simulasi aktif", s.display_id);
                }
                self.state.batch_fitting = false;
                self.recompute_ram();
                self.log("Fit All selesai · 5/5 slot simulasi aktif");
                return Some(("Simulasi: Fit All selesai (5/5 aktif)".into(), false));
            }
            ClientMessage::CancelFitAll => {
                self.state.batch_fitting = false;
                self.log("Fit All dibatalkan");
            }
            ClientMessage::JoinAll => {
                self.log("Join All dimulai (Utama & XSpace: VIP · Cloner & Multiverse: Username)");
                return Some(("Simulasi: Join All dikirim ke 5 slot".into(), false));
            }
            ClientMessage::ShowSlot { slot_id } => {
                if let Some(s) = self.state.slots.iter_mut().find(|s| s.slot_id == slot_id) {
                    s.on_vd = true;
                    s.live = true;
                    s.status_text = "Aktif di layar utama (SIM)".into();
                    let n = s.display_title().to_string();
                    self.recompute_ram();
                    self.log(format!("Show slot: {n}"));
                }
            }
            ClientMessage::HideSlot { slot_id } => {
                if let Some(s) = self.state.slots.iter_mut().find(|s| s.slot_id == slot_id) {
                    s.status_text = "Latar belakang (SIM)".into();
                    let n = s.display_title().to_string();
                    self.log(format!("Hide slot: {n}"));
                }
            }
            ClientMessage::StopSlot { slot_id } => {
                let mut name = None;
                for s in &mut self.state.slots {
                    if s.slot_id == slot_id {
                        s.on_vd = false;
                        s.live = false;
                        s.ram_kib = 0;
                        s.status_text = "Belum dibuka".into();
                        name = Some(s.display_title().to_string());
                    }
                }
                self.recompute_ram();
                if let Some(n) = name {
                    self.log(format!("Stop slot: {n}"));
                    return Some((format!("Simulasi: {n} dihentikan"), false));
                }
            }
            ClientMessage::StopAll => {
                self.state.guard_active = false;
                for s in &mut self.state.slots {
                    s.on_vd = false;
                    s.live = false;
                    s.ram_kib = 0;
                    s.status_text = "Belum dibuka".into();
                }
                self.recompute_ram();
                self.log("Stop Semua dijalankan — seluruh 5 slot dihentikan");
                return Some(("Semua 5 sesi simulasi berhasil dihentikan".into(), false));
            }
            ClientMessage::SetAlias { slot_id, alias } => {
                if let Some(s) = self.state.slots.iter_mut().find(|s| s.slot_id == slot_id) {
                    s.alias = alias.trim().to_string();
                    let shown = s.display_title().to_string();
                    self.log(format!("Alias disimpan: {shown}"));
                    return Some((format!("Nama slot diperbarui: {shown}"), false));
                }
            }
            ClientMessage::SetSessionOptions {
                slot_id,
                size_idx,
                delay_sec,
                retry_limit,
                paused,
                game_link,
            } => {
                if let Some(s) = self.state.slots.iter_mut().find(|s| s.slot_id == slot_id) {
                    s.session_size_idx = size_idx.min(2);
                    let (w, h) = match s.session_size_idx {
                        1 => (480, 270),
                        2 => (1280, 720),
                        _ => (640, 360),
                    };
                    s.frame_w = w;
                    s.frame_h = h;
                    s.reconnect_delay_sec = delay_sec;
                    s.reconnect_limit = retry_limit;
                    s.paused = paused;
                    s.game_link = game_link;
                    let shown = s.display_title().to_string();
                    self.log(format!("Opsi sesi disimpan untuk {shown} ({w}x{h})"));
                    return Some((format!("Opsi sesi {shown} disimpan"), false));
                }
            }
            ClientMessage::SetGuard { enabled, vip_link, usernames } => {
                self.state.guard_active = enabled;
                self.state.guard_vip_link = vip_link;
                self.state.guard_usernames = usernames;
                self.log(if enabled { "Pulih otomatis diaktifkan" } else { "Pulih otomatis dimatikan" });
                return Some((
                    if enabled { "Pulih otomatis aktif" } else { "Pulih otomatis dimatikan" }.into(),
                    false,
                ));
            }
            ClientMessage::SetAutoReconnect { enabled } => {
                self.state.auto_reconnect = enabled;
                self.log(if enabled { "Auto-Reconnect aktif" } else { "Auto-Reconnect mati" });
            }
            ClientMessage::SetAntiAfk { minutes, mode } => {
                self.state.afk_minutes = minutes;
                self.state.afk_mode = mode;
                self.log(format!("Anti-AFK: {}m ({mode:?})", minutes));
            }
            ClientMessage::AntiAfkNow => {
                self.log("Anti-AFK Tap Aman dikirim ke seluruh slot aktif");
                return Some(("Simulasi: Anti-AFK dikirim sekarang".into(), false));
            }
            ClientMessage::SetWebhook { url, minutes } => {
                self.state.webhook_url = url;
                self.state.webhook_minutes = minutes;
                self.state.webhook_status = if minutes == 0 {
                    "Tersimpan · jadwal mati (SIM)".into()
                } else {
                    format!("Aktif tiap {minutes}m · Mode Simulator")
                };
                self.log(format!("Pengaturan Webhook diperbarui ({minutes}m)"));
            }
            ClientMessage::TestWebhook { url } => {
                self.state.webhook_url = url;
                self.state.webhook_status = "Simulasi tes HD (tidak mengirim keluar)".into();
                self.log("Tes Webhook HD (Simulator)");
                return Some(("Simulasi: Tes Webhook HD siap (hubungkan HP asli untuk kirim ke Discord)".into(), false));
            }
            ClientMessage::SetFpsCap { fps } => {
                self.state.fps_cap = fps.clamp(5, 120);
                self.log(format!("Batas FPS diatur ke {} FPS", self.state.fps_cap));
                return Some((format!("Batas FPS: {} FPS", self.state.fps_cap), false));
            }
            ClientMessage::SetTrimSeconds { seconds } => {
                self.state.trim_seconds = seconds;
                self.log(if seconds == 0 {
                    "Auto Trim RAM dimatikan".into()
                } else {
                    format!("Auto Trim RAM diatur tiap {seconds} detik")
                });
            }
            ClientMessage::TrimAll => {
                for s in &mut self.state.slots {
                    if s.live {
                        s.ram_kib = s.ram_kib.saturating_sub(4 * 1024).max(160 * 1024);
                        s.last_trim_text = "Trim baru saja · turun 4.0 MiB".into();
                    }
                }
                self.recompute_ram();
                self.log("Trim Semua selesai di 5 slot");
                return Some(("Simulasi: Trim RAM semua slot selesai".into(), false));
            }
            ClientMessage::Touch { slot_id, action, u, v, .. } => {
                let (cu, cv) = clamp_uv(u, v);
                match action {
                    TouchAction::Down | TouchAction::Move => {
                        self.last_touch.insert(slot_id, (cu, cv, 16));
                    }
                    TouchAction::Up | TouchAction::Cancel => {
                        self.last_touch.insert(slot_id, (cu, cv, 8));
                    }
                }
                if action == TouchAction::Down {
                    self.log(format!(
                        "Touch slot #{slot_id} ({}, {})",
                        (cu * 640.0).round() as i32,
                        (cv * 360.0).round() as i32
                    ));
                }
            }
            ClientMessage::Swipe { slot_id, u1, v1, u2, v2, duration_ms, .. } => {
                let (cu, cv) = clamp_uv(u2, v2);
                self.last_touch.insert(slot_id, (cu, cv, 14));
                self.log(format!(
                    "Swipe slot #{slot_id} ({:.0}%,{:.0}%) -> ({:.0}%,{:.0}%) {duration_ms}ms",
                    u1 * 100.0,
                    v1 * 100.0,
                    cu * 100.0,
                    cv * 100.0
                ));
            }
            ClientMessage::SendInput { slot_id, command } => {
                self.log(format!("Input ke slot #{slot_id}: {command}"));
                return Some((format!("Terkirim ke slot #{slot_id}: {command}"), false));
            }
            ClientMessage::Hello { .. }
            | ClientMessage::Ping { .. }
            | ClientMessage::RequestStatus
            | ClientMessage::SetStreamFocus { .. } => {}
        }
        None
    }

    /// Generates clean, restrained procedural 16:9 RGBA frames for active Simulator slots.
    pub fn render_frames(&mut self, focused_slot: Option<i32>) -> Vec<DecodedFrame> {
        self.tick = self.tick.wrapping_add(1);
        for (_, ttl) in self.last_touch.values_mut().map(|(u, v, t)| ((u, v), t)) {
            if *ttl > 0 {
                *ttl -= 1;
            }
        }

        let mut out = Vec::new();
        for (idx, s) in self.state.slots.iter().enumerate() {
            if !(s.on_vd && s.live) {
                continue;
            }
            let is_focus = focused_slot == Some(s.slot_id);
            let (w, h) = if is_focus { (1280u32, 720u32) } else { (640u32, 360u32) };
            let mut rgba = vec![0u8; (w * h * 4) as usize];

            // Calm dark neutral slate stage with subtle horizontal horizon & moving progress pulse
            let accent = match idx % 5 {
                0 => [74u8, 222, 128],  // emerald
                1 => [56, 189, 248],    // sky
                2 => [244, 244, 245],   // crisp zinc
                3 => [251, 191, 36],    // amber
                _ => [167, 139, 250],   // soft violet
            };

            let horizon_y = (h * 68) / 100;
            let bar_y0 = (h * 76) / 100;
            let bar_y1 = (h * 90) / 100;
            let sweep_x = ((self.tick.wrapping_mul(7) + (idx as u32) * 43) % w.max(1)) as i32;

            for y in 0..h {
                for x in 0..w {
                    let off = ((y * w + x) * 4) as usize;
                    let mut r = 8u8;
                    let mut g = 9u8;
                    let mut b = 12u8;

                    if y == horizon_y {
                        r = 34;
                        g = 36;
                        b = 46;
                    } else if y > bar_y0 && y < bar_y1 && x > 14 && x + 14 < w {
                        r = 16;
                        g = 17;
                        b = 22;
                        if (x - 14) % 44 < 34 && y > bar_y0 + 4 && y + 4 < bar_y1 {
                            r = 25;
                            g = 27;
                            b = 34;
                        }
                    } else if y >= 10 && y <= 24 && x >= 12 && x <= 104 {
                        // Top-left HUD pill
                        r = 20;
                        g = 22;
                        b = 28;
                        if y >= 15 && y <= 19 && x >= 18 && x <= 32 {
                            r = accent[0];
                            g = accent[1];
                            b = accent[2];
                        }
                    } else if y == horizon_y.saturating_sub(2) && (x as i32 - sweep_x).abs() < 18 {
                        r = accent[0] / 2;
                        g = accent[1] / 2;
                        b = accent[2] / 2;
                    }

                    rgba[off] = r;
                    rgba[off + 1] = g;
                    rgba[off + 2] = b;
                    rgba[off + 3] = 255;
                }
            }

            // Draw interactive touch crosshair when user clicks/drags in Full View
            if let Some(&(tu, tv, ttl)) = self.last_touch.get(&s.slot_id)
                && ttl > 0
            {
                let cx = (tu * w as f32).round() as i32;
                let cy = (tv * h as f32).round() as i32;
                for dy in -14..=14 {
                    for dx in -14..=14 {
                        let d2 = dx * dx + dy * dy;
                        if (d2 >= 120 && d2 <= 196) || d2 <= 16 {
                            let px = cx + dx;
                            let py = cy + dy;
                            if px >= 0 && py >= 0 && (px as u32) < w && (py as u32) < h {
                                let off = ((py as u32 * w + px as u32) * 4) as usize;
                                rgba[off] = 244;
                                rgba[off + 1] = 244;
                                rgba[off + 2] = 245;
                                rgba[off + 3] = 255;
                            }
                        }
                    }
                }
            }

            out.push(DecodedFrame { slot_id: s.slot_id, width: w, height: h, rgba });
        }
        out
    }
}

fn sim_slot(
    slot_id: i32,
    android_user_id: i32,
    pkg: &str,
    default_name: &str,
    alias: &str,
    display_id: i32,
    ram_kib: u32,
) -> SlotSnapshot {
    SlotSnapshot {
        slot_id,
        android_user_id,
        pkg: pkg.into(),
        default_name: default_name.into(),
        alias: alias.into(),
        on_vd: true,
        display_id,
        live: true,
        container_only: false,
        fitting: false,
        ram_kib,
        frame_w: 640,
        frame_h: 360,
        status_text: format!("Layar virtual #{display_id} · Simulasi aktif"),
        last_trim_text: "Auto trim 10d · stabil".into(),
        session_size_idx: 0,
        reconnect_delay_sec: 45,
        reconnect_limit: 3,
        paused: false,
        game_link: String::new(),
        reconnect_attempts: 0,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn simulator_stop_all_and_fit_all_work() {
        let mut sim = SimulatorEngine::new();
        assert_eq!(sim.state.active_count(), 5);

        sim.handle_command(ClientMessage::StopAll);
        assert_eq!(sim.state.active_count(), 0);
        assert_eq!(sim.state.total_ram_kib, 0);

        sim.handle_command(ClientMessage::FitAll);
        assert_eq!(sim.state.active_count(), 5);
        assert!(sim.state.total_ram_kib > 0);
    }

    #[test]
    fn simulator_alias_and_frames() {
        let mut sim = SimulatorEngine::new();
        sim.handle_command(ClientMessage::SetAlias { slot_id: 10001, alias: "Cloner (Pann)".into() });
        let cloner = sim.state.slots.iter().find(|s| s.slot_id == 10001).unwrap();
        assert_eq!(cloner.display_title(), "Cloner (Pann)");

        let frames = sim.render_frames(Some(0));
        assert_eq!(frames.len(), 5);
        assert_eq!(frames[0].width, 1280);
        assert_eq!(frames[1].width, 640);
    }
}
