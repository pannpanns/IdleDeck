//! Shared wire protocol between IdleDeck Desktop (Native Rust) and IdleDeck Android.

use serde::{Deserialize, Serialize};

pub const PROTOCOL_VERSION: u32 = 1;
pub const DEFAULT_PORT: u16 = 8765;
/// Special slot_id reserved for full Android main screen (Display 0) live control.
pub const PHONE_SCREEN_SLOT_ID: i32 = -100;

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum TouchAction {
    Down,
    Move,
    Up,
    Cancel,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum AfkMode {
    Jump,
    SafeTap,
}

impl Default for AfkMode {
    fn default() -> Self {
        Self::SafeTap
    }
}

#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
#[serde(default)]
pub struct SlotSnapshot {
    pub slot_id: i32,
    pub android_user_id: i32,
    pub pkg: String,
    pub default_name: String,
    pub alias: String,
    pub on_vd: bool,
    pub display_id: i32,
    pub live: bool,
    pub container_only: bool,
    pub fitting: bool,
    pub ram_kib: u32,
    pub frame_w: u32,
    pub frame_h: u32,
    pub status_text: String,
    pub last_trim_text: String,
    pub session_size_idx: usize,
    pub reconnect_delay_sec: u32,
    pub reconnect_limit: u32,
    pub paused: bool,
    pub game_link: String,
    pub reconnect_attempts: u32,
}

impl SlotSnapshot {
    pub fn display_title(&self) -> &str {
        let trimmed = self.alias.trim();
        if !trimmed.is_empty() {
            trimmed
        } else {
            &self.default_name
        }
    }

    pub fn ram_mib(&self) -> u32 {
        self.ram_kib / 1024
    }
}

#[derive(Clone, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(default)]
pub struct AplRaidRun {
    pub raid_number: u32,
    pub timestamp_hms: String,
    pub gems_earned: u64,
    pub item_id: String,
    pub item_name: String,
    pub rarity: String,
}

#[derive(Clone, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(default)]
pub struct AplDropLog {
    pub timestamp_hms: String,
    pub slot_id: i32,
    pub account_name: String,
    pub item_id: String,
    pub item_name: String,
    pub rarity: String,
    pub gems_earned: u64,
    pub raid_number: u32,
    pub source: String,
}

#[derive(Clone, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(default)]
pub struct AplSyncedAccount {
    pub slot_id: i32,
    pub account_name: String,
    pub blue_gems: Option<u64>,
    pub session_start_blue_gems: Option<u64>,
    pub raid_clears: u32,
    pub total_raid_gems: u64,
    pub last_raid_gems: Option<u64>,
    pub last_scan_hms: String,
    pub items: std::collections::BTreeMap<String, u32>,
    pub raid_runs: Vec<AplRaidRun>,
}

#[derive(Clone, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(default)]
pub struct AplSyncedState {
    pub accounts: Vec<AplSyncedAccount>,
    pub drop_log: Vec<AplDropLog>,
}

#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
#[serde(default)]
pub struct EngineState {
    pub device_name: String,
    pub android_version: String,
    pub app_version: String,
    pub service_version: u32,
    pub shizuku_ready: bool,
    pub slots: Vec<SlotSnapshot>,
    pub total_ram_kib: u64,
    pub device_ram_kib: u64,
    pub system_ram_used_kib: u64,
    pub system_ram_avail_kib: u64,
    pub cpu_temp_c: Option<f32>,
    pub cpu_usage_pct: Option<f32>,
    pub battery_temp_c: Option<f32>,
    pub battery_pct: Option<u8>,
    pub device_dpi: Option<u32>,
    pub device_sw_dp: Option<u32>,
    pub fps_cap: u32,
    pub trim_seconds: u32,
    pub afk_minutes: u32,
    pub afk_mode: AfkMode,
    pub webhook_url: String,
    pub webhook_minutes: u32,
    pub webhook_status: String,
    pub guard_active: bool,
    pub guard_vip_link: String,
    pub guard_usernames: String,
    pub auto_reconnect: bool,
    pub batch_fitting: bool,
    pub touch_locked: bool,
    pub start_on_boot: bool,
    pub history: Vec<String>,
    #[serde(default)]
    pub apl_tracker: Option<AplSyncedState>,
}

impl EngineState {
    pub fn active_count(&self) -> usize {
        self.slots.iter().filter(|s| s.on_vd && s.live).count()
    }
}

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(tag = "type", rename_all = "snake_case")]
pub enum ClientMessage {
    Hello {
        pin: String,
        client_version: String,
        protocol_version: u32,
    },
    Ping {
        nonce: u64,
    },
    RequestStatus,
    FitSlot {
        slot_id: i32,
    },
    FitAll,
    CancelFitAll,
    JoinAll,
    ShowSlot {
        slot_id: i32,
    },
    HideSlot {
        slot_id: i32,
    },
    StopSlot {
        slot_id: i32,
    },
    StopAll,
    SetAlias {
        slot_id: i32,
        alias: String,
    },
    SetSessionOptions {
        slot_id: i32,
        size_idx: usize,
        delay_sec: u32,
        retry_limit: u32,
        paused: bool,
        game_link: String,
    },
    SetGuard {
        enabled: bool,
        vip_link: String,
        usernames: String,
    },
    SetAutoReconnect {
        enabled: bool,
    },
    SetAntiAfk {
        minutes: u32,
        mode: AfkMode,
    },
    AntiAfkNow,
    SetWebhook {
        url: String,
        minutes: u32,
    },
    TestWebhook {
        url: String,
    },
    SetFpsCap {
        fps: u32,
    },
    SetTrimSeconds {
        seconds: u32,
    },
    TrimAll,
    Touch {
        slot_id: i32,
        display_id: i32,
        action: TouchAction,
        u: f32,
        v: f32,
    },
    Swipe {
        slot_id: i32,
        display_id: i32,
        u1: f32,
        v1: f32,
        u2: f32,
        v2: f32,
        duration_ms: u32,
    },
    SendInput {
        slot_id: i32,
        command: String,
    },
    AplAction {
        payload: String,
    },
    SetTouchLock {
        locked: bool,
    },
    SetStartOnBoot {
        enabled: bool,
    },
    SetLanguage {
        lang: String,
    },
    SetStreamFocus {
        focused_slot: Option<i32>,
        grid_fps: u8,
        focus_fps: u8,
        #[serde(default)]
        max_width: u16,
        #[serde(default)]
        quality: u8,
    },
}

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(tag = "type", rename_all = "snake_case")]
pub enum ServerMessage {
    Welcome {
        device_name: String,
        android_version: String,
        app_version: String,
        service_version: u32,
    },
    AuthFailed {
        reason: String,
    },
    Pong {
        nonce: u64,
    },
    State {
        state: Box<EngineState>,
    },
    Frame {
        slot_id: i32,
        width: u32,
        height: u32,
        jpeg_b64: String,
    },
    Toast {
        message: String,
        is_error: bool,
    },
}

/// Strips parenthetical suffix from default clone names so `"Multiverse (Utama)"`
/// formats cleanly into `"Multiverse Utama (NamaAkun)"` without double parentheses.
pub fn base_slot_label(default_name: &str) -> String {
    let clean = default_name.trim();
    if clean.ends_with(')') && clean.contains(" (") {
        let stripped = clean.replace(" (", " ").replace(')', "");
        let trimmed = stripped.trim();
        if !trimmed.is_empty() {
            return trimmed.to_string();
        }
    }
    if clean.is_empty() {
        "Slot".to_string()
    } else {
        clean.to_string()
    }
}

/// Formats an account label using the `"Cloner (nama akun)"` rule shared with IdleDeck Android.
pub fn format_slot_alias(default_name: &str, raw_input: &str, keep_prefix: bool) -> String {
    let trimmed = raw_input.trim();
    if trimmed.is_empty() {
        return String::new();
    }
    if !keep_prefix {
        return trimmed.to_string();
    }
    let base = base_slot_label(default_name);
    let low = trimmed.to_ascii_lowercase();
    if trimmed.contains('(')
        || low.starts_with(&base.to_ascii_lowercase())
        || low.starts_with(&default_name.trim().to_ascii_lowercase())
    {
        return trimmed.to_string();
    }
    format!("{base} ({trimmed})")
}

pub fn is_prefixed_alias(default_name: &str, saved_alias: &str) -> bool {
    let trimmed = saved_alias.trim();
    if trimmed.is_empty() || trimmed == default_name.trim() {
        return true;
    }
    let base = base_slot_label(default_name);
    trimmed.starts_with(&format!("{base} (")) && trimmed.ends_with(')')
}

pub fn extract_account_input(default_name: &str, saved_alias: &str) -> String {
    let trimmed = saved_alias.trim();
    if trimmed.is_empty() || trimmed == default_name.trim() {
        return String::new();
    }
    let base = base_slot_label(default_name);
    let prefix = format!("{base} (");
    if let Some(rest) = trimmed.strip_prefix(&prefix)
        && let Some(inner) = rest.strip_suffix(')')
    {
        return inner.trim().to_string();
    }
    trimmed.to_string()
}

/// Clamps normalized touch coordinates safely into `[0.0, 1.0]`.
pub fn clamp_uv(u: f32, v: f32) -> (f32, f32) {
    (
        if u.is_finite() { u.clamp(0.0, 1.0) } else { 0.5 },
        if v.is_finite() { v.clamp(0.0, 1.0) } else { 0.5 },
    )
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn alias_formatting_matches_android_rules() {
        assert_eq!(format_slot_alias("Cloner", "AccountOne", true), "Cloner (AccountOne)");
        assert_eq!(format_slot_alias("Cloner", "Cloner (AccountOne)", true), "Cloner (AccountOne)");
        assert_eq!(format_slot_alias("Main", "PlayerOne", true), "Main (PlayerOne)");
        assert_eq!(
            format_slot_alias("Clone (Main)", "AccountTwo", true),
            "Clone Main (AccountTwo)"
        );
        assert_eq!(
            format_slot_alias("Clone (Alt)", "AccountThree", true),
            "Clone Alt (AccountThree)"
        );
        assert_eq!(format_slot_alias("Cloner", "CustomOnly", false), "CustomOnly");
        assert_eq!(format_slot_alias("Cloner", "   ", true), "");
    }

    #[test]
    fn extract_round_trip() {
        assert!(is_prefixed_alias("Cloner", "Cloner (AccountOne)"));
        assert_eq!(extract_account_input("Cloner", "Cloner (AccountOne)"), "AccountOne");
        assert_eq!(
            extract_account_input("Clone (Main)", "Clone Main (AccountTwo)"),
            "AccountTwo"
        );
        assert!(!is_prefixed_alias("Cloner", "CustomOnly"));
        assert_eq!(extract_account_input("Cloner", "CustomOnly"), "CustomOnly");
    }

    #[test]
    fn message_json_round_trip() {
        let cmd = ClientMessage::Touch {
            slot_id: 0,
            display_id: 2,
            action: TouchAction::Down,
            u: 0.5,
            v: 0.25,
        };
        let encoded = serde_json::to_string(&cmd).unwrap();
        let decoded: ClientMessage = serde_json::from_str(&encoded).unwrap();
        assert_eq!(cmd, decoded);
    }

    #[test]
    fn clamp_uv_handles_bounds_and_nan() {
        assert_eq!(clamp_uv(-0.5, 1.8), (0.0, 1.0));
        assert_eq!(clamp_uv(f32::NAN, f32::INFINITY), (0.5, 0.5));
    }
}
