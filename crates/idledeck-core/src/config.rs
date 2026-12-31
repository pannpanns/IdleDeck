//! Persistent configuration for IdleDeck Desktop (%APPDATA%\IdleDeck\config.json).

use std::path::PathBuf;

use idledeck_proto::DEFAULT_PORT;
use serde::{Deserialize, Serialize};

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "snake_case")]
pub enum ThemeId {
    #[default]
    ModernBlackGlass,
    TrueBlackOled,
    GraphiteSlate,
    ForestMoss,
    PaperLight,
}

impl ThemeId {
    pub const ALL: [ThemeId; 5] = [
        ThemeId::ModernBlackGlass,
        ThemeId::TrueBlackOled,
        ThemeId::GraphiteSlate,
        ThemeId::ForestMoss,
        ThemeId::PaperLight,
    ];

    pub fn label(self) -> &'static str {
        match self {
            ThemeId::ModernBlackGlass => "Modern Black Glass",
            ThemeId::TrueBlackOled => "True Black OLED",
            ThemeId::GraphiteSlate => "Graphite Slate",
            ThemeId::ForestMoss => "Forest Moss",
            ThemeId::PaperLight => "Paper Light",
        }
    }

    pub fn tag(self) -> &'static str {
        match self {
            ThemeId::ModernBlackGlass => "DEFAULT · GLASS",
            ThemeId::TrueBlackOled => "OLED · 0 BLUR",
            ThemeId::GraphiteSlate => "STUDIO · COOL",
            ThemeId::ForestMoss => "CALM · EMERALD",
            ThemeId::PaperLight => "TERANG · WCAG AA",
        }
    }

    pub fn description(self) -> &'static str {
        match self {
            ThemeId::ModernBlackGlass => "Dasar dark zinc matte dengan aksen kaca tipis di sidebar & modal.",
            ThemeId::TrueBlackOled => "Hitam pekat murni tanpa efek blur, paling hemat GPU laptop.",
            ThemeId::GraphiteSlate => "Abu grafit workstation dengan aksen biru es tajam & nyaman di mata.",
            ThemeId::ForestMoss => "Gelap kehijauan tenang ala monitor operasi 24 jam tanpa silau.",
            ThemeId::PaperLight => "Mode terang bersih kontras tinggi untuk pemakaian di ruangan cerah.",
        }
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "snake_case")]
pub enum StreamPreset {
    Low,
    #[default]
    Balanced,
    Smooth,
    UltraHd,
}

impl StreamPreset {
    pub const ALL: [StreamPreset; 4] = [
        StreamPreset::Low,
        StreamPreset::Balanced,
        StreamPreset::Smooth,
        StreamPreset::UltraHd,
    ];

    pub fn label(self) -> &'static str {
        match self {
            StreamPreset::Low => "Hemat (540p · 2/8 FPS)",
            StreamPreset::Balanced => "HD 720p (3/15 FPS)",
            StreamPreset::Smooth => "Full HD 1080p (4/24 FPS)",
            StreamPreset::UltraHd => "Ultra HD (5/30 FPS)",
        }
    }

    pub fn fps_pair(self) -> (u8, u8) {
        let (gf, ff, _, _) = self.stream_params();
        (gf, ff)
    }

    /// Returns `(grid_fps, focus_fps, max_width, jpeg_quality)`.
    pub fn stream_params(self) -> (u8, u8, u16, u8) {
        match self {
            StreamPreset::Low => (2, 8, 960, 74),
            StreamPreset::Balanced => (3, 15, 1280, 86),
            StreamPreset::Smooth => (4, 24, 1920, 92),
            StreamPreset::UltraHd => (5, 30, 1920, 96),
        }
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "snake_case")]
pub enum ScrcpyPreset {
    Low,
    #[default]
    Balanced,
    Sharp,
}

impl ScrcpyPreset {
    pub const ALL: [ScrcpyPreset; 3] = [
        ScrcpyPreset::Low,
        ScrcpyPreset::Balanced,
        ScrcpyPreset::Sharp,
    ];

    pub fn label(self) -> &'static str {
        match self {
            ScrcpyPreset::Low => "Hemat (720p · 15)",
            ScrcpyPreset::Balanced => "Seimbang (1080p · 30)",
            ScrcpyPreset::Sharp => "Tajam (Native · 60)",
        }
    }

    pub fn args(self) -> &'static [&'static str] {
        match self {
            ScrcpyPreset::Low => &["--max-size=720", "--max-fps=15", "--video-bit-rate=2M"],
            ScrcpyPreset::Balanced => &["--max-size=1080", "--max-fps=30", "--video-bit-rate=4M"],
            ScrcpyPreset::Sharp => &["--max-fps=60", "--video-bit-rate=8M"],
        }
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "snake_case")]
pub enum ConnectionKind {
    #[default]
    Tailscale,
    LocalLan,
}

#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(default)]
pub struct DeviceProfile {
    pub id: String,
    pub name: String,
    pub host: String,
    pub port: u16,
    pub pin: String,
    pub kind: ConnectionKind,
}

impl Default for DeviceProfile {
    fn default() -> Self {
        Self {
            id: "dev_1".to_string(),
            name: "POCO X3 NFC".to_string(),
            host: String::new(),
            port: DEFAULT_PORT,
            pin: String::new(),
            kind: ConnectionKind::Tailscale,
        }
    }
}

impl DeviceProfile {
    pub fn ws_url(&self) -> String {
        let host = self.host.trim();
        if host.starts_with("ws://") || host.starts_with("wss://") {
            host.to_string()
        } else {
            format!("ws://{host}:{}/ws", self.port)
        }
    }
}

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(default)]
pub struct ScrcpySettings {
    pub adb_path: String,
    pub scrcpy_path: String,
    pub preset: ScrcpyPreset,
    pub turn_screen_off: bool,
    pub stay_awake: bool,
    pub no_audio: bool,
    pub last_apk_path: String,
    pub clean_install: bool,
    pub auto_start_shizuku: bool,
}

impl Default for ScrcpySettings {
    fn default() -> Self {
        Self {
            adb_path: detect_default_bin("adb.exe", &[r"D:\AndroidSDK\platform-tools\adb.exe"]),
            scrcpy_path: detect_default_bin("scrcpy.exe", &[r"C:\Tools\scrcpy\scrcpy.exe"]),
            preset: ScrcpyPreset::Balanced,
            turn_screen_off: true,
            stay_awake: true,
            no_audio: true,
            last_apk_path: String::new(),
            clean_install: true,
            auto_start_shizuku: true,
        }
    }
}

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(default)]
pub struct AppConfig {
    pub devices: Vec<DeviceProfile>,
    pub active_device_id: Option<String>,
    pub theme: ThemeId,
    pub glass_accent: bool,
    pub sync_theme_to_phone: bool,
    pub reduce_motion: bool,
    pub stream_preset: StreamPreset,
    pub large_tiles: bool,
    pub direct_grid_control: bool,
    pub auto_check_updates: bool,
    pub scrcpy: ScrcpySettings,
}

impl Default for AppConfig {
    fn default() -> Self {
        Self {
            devices: Vec::new(),
            active_device_id: None,
            theme: ThemeId::ModernBlackGlass,
            glass_accent: true,
            sync_theme_to_phone: true,
            reduce_motion: false,
            stream_preset: StreamPreset::Balanced,
            large_tiles: false,
            direct_grid_control: true,
            auto_check_updates: true,
            scrcpy: ScrcpySettings::default(),
        }
    }
}

impl AppConfig {
    pub fn config_path() -> PathBuf {
        if let Some(appdata) = std::env::var_os("APPDATA") {
            return PathBuf::from(appdata).join("IdleDeck").join("config.json");
        }
        if let Some(home) = std::env::var_os("HOME") {
            return PathBuf::from(home).join(".config").join("idledeck").join("config.json");
        }
        PathBuf::from("idledeck-config.json")
    }

    pub fn load() -> Self {
        Self::load_from(&Self::config_path())
    }

    pub fn load_from(path: &PathBuf) -> Self {
        match std::fs::read_to_string(path) {
            Ok(raw) => serde_json::from_str(&raw).unwrap_or_default(),
            Err(_) => Self::default(),
        }
    }

    pub fn save(&self) -> Result<(), String> {
        self.save_to(&Self::config_path())
    }

    pub fn save_to(&self, path: &PathBuf) -> Result<(), String> {
        if let Some(parent) = path.parent() {
            std::fs::create_dir_all(parent).map_err(|e| format!("Gagal membuat folder config: {e}"))?;
        }
        let body = serde_json::to_string_pretty(self)
            .map_err(|e| format!("Gagal serialisasi config: {e}"))?;
        let tmp = path.with_extension("json.tmp");
        std::fs::write(&tmp, body).map_err(|e| format!("Gagal menulis config: {e}"))?;
        if let Err(_) = std::fs::rename(&tmp, path) {
            let _ = std::fs::copy(&tmp, path);
            let _ = std::fs::remove_file(&tmp);
        }
        Ok(())
    }

    pub fn active_device(&self) -> Option<&DeviceProfile> {
        let id = self.active_device_id.as_deref()?;
        self.devices.iter().find(|d| d.id == id)
    }

    pub fn upsert_device(&mut self, mut dev: DeviceProfile) -> String {
        if dev.id.trim().is_empty() {
            let next = self.devices.len() + 1;
            dev.id = format!("dev_{next}_{}", dev.host.replace('.', "_"));
        }
        let id = dev.id.clone();
        if let Some(existing) = self.devices.iter_mut().find(|d| d.id == id) {
            *existing = dev;
        } else {
            self.devices.push(dev);
        }
        self.active_device_id = Some(id.clone());
        id
    }

    pub fn remove_device(&mut self, id: &str) {
        self.devices.retain(|d| d.id != id);
        if self.active_device_id.as_deref() == Some(id) {
            self.active_device_id = self.devices.first().map(|d| d.id.clone());
        }
    }
}

fn detect_default_bin(name: &str, fallbacks: &[&str]) -> String {
    for p in fallbacks {
        if std::path::Path::new(p).exists() {
            return (*p).to_string();
        }
    }
    name.to_string()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn config_round_trip_preserves_devices_and_theme() {
        let mut cfg = AppConfig::default();
        cfg.theme = ThemeId::GraphiteSlate;
        cfg.stream_preset = StreamPreset::Smooth;
        let id = cfg.upsert_device(DeviceProfile {
            id: "poco_1".into(),
            name: "POCO X3 NFC".into(),
            host: "100.64.0.12".into(),
            port: 8765,
            pin: "482910".into(),
            kind: ConnectionKind::Tailscale,
        });
        assert_eq!(cfg.active_device().unwrap().ws_url(), "ws://100.64.0.12:8765/ws");

        let path = std::env::temp_dir().join("idledeck_test_config.json");
        cfg.save_to(&path).unwrap();
        let loaded = AppConfig::load_from(&path);
        let _ = std::fs::remove_file(&path);

        assert_eq!(loaded.theme, ThemeId::GraphiteSlate);
        assert_eq!(loaded.active_device_id.as_deref(), Some(id.as_str()));
        assert_eq!(loaded.devices.len(), 1);
    }
}
