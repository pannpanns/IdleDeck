//! Persistent configuration for IdleDeck Desktop (%APPDATA%\IdleDeck\config.json).

use std::path::PathBuf;

use idledeck_proto::DEFAULT_PORT;
use serde::{Deserialize, Serialize};

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "snake_case")]
pub enum Language {
    #[default]
    En,
    Id,
}

impl Language {
    pub fn label(self) -> &'static str {
        match self {
            Language::En => "English",
            Language::Id => "Bahasa Indonesia",
        }
    }
}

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
            StreamPreset::Low => "540p Saver",
            StreamPreset::Balanced => "720p HD",
            StreamPreset::Smooth => "1080p Full HD",
            StreamPreset::UltraHd => "Ultra HD (Q96)",
        }
    }

    pub fn fps_pair(self) -> (u8, u8) {
        let (gf, ff, _, _) = self.stream_params();
        (gf, ff)
    }

    /// Returns `(grid_fps, focus_fps, max_width, jpeg_quality)`.
    pub fn stream_params(self) -> (u8, u8, u16, u8) {
        match self {
            StreamPreset::Low => (4, 12, 720, 72),
            StreamPreset::Balanced => (6, 18, 960, 82),
            StreamPreset::Smooth => (8, 24, 1280, 88),
            StreamPreset::UltraHd => (10, 30, 1920, 94),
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
            ScrcpyPreset::Low => "Saver (720p · 15)",
            ScrcpyPreset::Balanced => "Balanced (1080p · 30)",
            ScrcpyPreset::Sharp => "Sharp (Native · 60)",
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
            name: "Android Phone".to_string(),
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
    /// Tracks migration from v0.3 defaults so scrcpy flags default cleanly to unchecked.
    pub scrcpy_flags_v4: bool,
}

impl Default for ScrcpySettings {
    fn default() -> Self {
        Self {
            adb_path: detect_default_bin("adb.exe"),
            scrcpy_path: detect_default_bin("scrcpy.exe"),
            preset: ScrcpyPreset::Balanced,
            turn_screen_off: false,
            stay_awake: false,
            no_audio: false,
            last_apk_path: String::new(),
            clean_install: true,
            auto_start_shizuku: true,
            scrcpy_flags_v4: true,
        }
    }
}

fn default_live_grid_fps() -> u8 {
    5
}

fn default_focus_fps() -> u8 {
    15
}

fn default_true() -> bool {
    true
}

fn default_split_ratio() -> f32 {
    0.5
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "snake_case")]
pub enum SplitPaneMode {
    #[default]
    LiveGrid,
    PhoneScreen,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "snake_case")]
pub enum TileSize {
    Small,
    #[default]
    Medium,
    Large,
}

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(default)]
pub struct AppConfig {
    pub devices: Vec<DeviceProfile>,
    pub active_device_id: Option<String>,
    pub language: Language,
    pub theme: ThemeId,
    pub glass_accent: bool,
    pub sync_theme_to_phone: bool,
    pub reduce_motion: bool,
    pub stream_preset: StreamPreset,
    #[serde(default = "default_live_grid_fps")]
    pub live_grid_fps: u8,
    #[serde(default = "default_focus_fps")]
    pub focus_fps: u8,
    pub tile_size: TileSize,
    pub large_tiles: bool,
    pub direct_grid_control: bool,
    pub auto_scan_apl: bool,
    pub apl_webhook_url: String,
    #[serde(default = "default_true")]
    pub apl_webhook_alert_rare: bool,
    pub apl_webhook_interval_min: u32,
    pub auto_check_updates: bool,
    pub sidebar_hidden: bool,
    pub split_view: bool,
    pub split_right_device_id: Option<String>,
    pub split_left_mode: SplitPaneMode,
    pub split_right_mode: SplitPaneMode,
    #[serde(default = "default_split_ratio")]
    pub split_ratio: f32,
    pub scrcpy: ScrcpySettings,
}

impl Default for AppConfig {
    fn default() -> Self {
        Self {
            devices: Vec::new(),
            active_device_id: None,
            language: Language::En,
            theme: ThemeId::ModernBlackGlass,
            glass_accent: true,
            sync_theme_to_phone: true,
            reduce_motion: false,
            stream_preset: StreamPreset::Balanced,
            live_grid_fps: default_live_grid_fps(),
            focus_fps: default_focus_fps(),
            tile_size: TileSize::Medium,
            large_tiles: false,
            direct_grid_control: true,
            auto_scan_apl: true,
            apl_webhook_url: String::new(),
            apl_webhook_alert_rare: true,
            apl_webhook_interval_min: 0,
            auto_check_updates: true,
            sidebar_hidden: false,
            split_view: false,
            split_right_device_id: None,
            split_left_mode: SplitPaneMode::LiveGrid,
            split_right_mode: SplitPaneMode::LiveGrid,
            split_ratio: default_split_ratio(),
            scrcpy: ScrcpySettings::default(),
        }
    }
}

impl AppConfig {
    /// Returns `(live_grid_fps, focus_fps, max_width, jpeg_quality)` honoring the user's custom FPS settings.
    pub fn effective_stream_params(&self) -> (u8, u8, u16, u8) {
        let (_, _, max_width, quality) = self.stream_preset.stream_params();
        (
            self.live_grid_fps.clamp(1, 60),
            self.focus_fps.clamp(1, 60),
            max_width,
            quality,
        )
    }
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
        let mut cfg: Self = match std::fs::read_to_string(path) {
            Ok(raw) => serde_json::from_str(&raw).unwrap_or_default(),
            Err(_) => Self::default(),
        };
        if !cfg.scrcpy.scrcpy_flags_v4 {
            cfg.scrcpy.turn_screen_off = false;
            cfg.scrcpy.stay_awake = false;
            cfg.scrcpy.no_audio = false;
            cfg.scrcpy.scrcpy_flags_v4 = true;
        }
        cfg.resolve_bundled_tools();
        cfg
    }

    /// Resolves `adb_path` and `scrcpy_path` to bundled `%LOCALAPPDATA%\IdleDeck\tools\scrcpy`
    /// whenever bundled binaries exist and the configured path is default or missing.
    pub fn resolve_bundled_tools(&mut self) {
        let dir = bundled_scrcpy_dir();
        let bundled_adb = dir.join("adb.exe");
        let bundled_scrcpy = dir.join("scrcpy.exe");
        let needs_adb = self.scrcpy.adb_path.trim().is_empty()
            || self.scrcpy.adb_path.eq_ignore_ascii_case("adb")
            || self.scrcpy.adb_path.eq_ignore_ascii_case("adb.exe")
            || !std::path::Path::new(&self.scrcpy.adb_path).exists();
        if needs_adb && bundled_adb.exists() {
            self.scrcpy.adb_path = bundled_adb.to_string_lossy().into_owned();
        }
        let needs_scrcpy = self.scrcpy.scrcpy_path.trim().is_empty()
            || self.scrcpy.scrcpy_path.eq_ignore_ascii_case("scrcpy")
            || self.scrcpy.scrcpy_path.eq_ignore_ascii_case("scrcpy.exe")
            || !std::path::Path::new(&self.scrcpy.scrcpy_path).exists();
        if needs_scrcpy && bundled_scrcpy.exists() {
            self.scrcpy.scrcpy_path = bundled_scrcpy.to_string_lossy().into_owned();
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

    pub fn secondary_device(&self) -> Option<&DeviceProfile> {
        let active_id = self.active_device_id.as_deref();
        if let Some(rid) = self.split_right_device_id.as_deref()
            && Some(rid) != active_id
            && let Some(d) = self.devices.iter().find(|d| d.id == rid)
        {
            return Some(d);
        }
        self.devices
            .iter()
            .find(|d| active_id.is_none_or(|aid| d.id != aid))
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
        if self.split_right_device_id.as_deref() == Some(id) {
            self.split_right_device_id = self.secondary_device().map(|d| d.id.clone());
        }
        if self.devices.len() < 2 {
            self.split_view = false;
        }
    }
}

/// Folder in LocalAppData where embedded scrcpy + adb binaries are extracted once,
/// keeping the `Programs\IdleDeck` install folder to a single clean `IdleDeck.exe`.
pub fn bundled_scrcpy_dir() -> PathBuf {
    if let Some(local) = std::env::var_os("LOCALAPPDATA") {
        return PathBuf::from(local).join("IdleDeck").join("tools").join("scrcpy");
    }
    if let Some(appdata) = std::env::var_os("APPDATA") {
        return PathBuf::from(appdata).join("IdleDeck").join("tools").join("scrcpy");
    }
    PathBuf::from("tools").join("scrcpy")
}

/// Extracts an embedded official `scrcpy-win64.zip` archive into `bundled_scrcpy_dir()`
/// if `scrcpy.exe` or `adb.exe` is not already extracted.
pub fn ensure_bundled_scrcpy_extracted(zip_bytes: &[u8]) -> Result<(PathBuf, PathBuf), String> {
    let dir = bundled_scrcpy_dir();
    let adb = dir.join("adb.exe");
    let scrcpy = dir.join("scrcpy.exe");
    if adb.exists() && scrcpy.exists() {
        return Ok((adb, scrcpy));
    }
    std::fs::create_dir_all(&dir).map_err(|e| format!("Gagal membuat folder tools scrcpy: {e}"))?;
    let cursor = std::io::Cursor::new(zip_bytes);
    let mut archive = zip::ZipArchive::new(cursor)
        .map_err(|e| format!("Gagal membaca paket scrcpy bawaan: {e}"))?;
    for i in 0..archive.len() {
        let mut entry = archive.by_index(i).map_err(|e| format!("Gagal ekstrak entry scrcpy: {e}"))?;
        if entry.is_dir() {
            continue;
        }
        // Flatten the top-level `scrcpy-win64-vX.Y/` folder inside the official zip
        let Some(fname) = std::path::Path::new(entry.name()).file_name() else {
            continue;
        };
        let out_path = dir.join(fname);
        let mut out_file = std::fs::File::create(&out_path)
            .map_err(|e| format!("Gagal menulis {}: {e}", out_path.display()))?;
        std::io::copy(&mut entry, &mut out_file)
            .map_err(|e| format!("Gagal menyalin {}: {e}", out_path.display()))?;
    }
    if adb.exists() && scrcpy.exists() {
        Ok((adb, scrcpy))
    } else {
        Err("Paket scrcpy bawaan tidak berisi adb.exe dan scrcpy.exe".into())
    }
}

fn detect_default_bin(name: &str) -> String {
    let bundled = bundled_scrcpy_dir().join(name);
    if bundled.exists() {
        return bundled.to_string_lossy().into_owned();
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
            id: "phone_1".into(),
            name: "Android Phone".into(),
            host: "100.64.0.10".into(),
            port: 8765,
            pin: "482910".into(),
            kind: ConnectionKind::Tailscale,
        });
        assert_eq!(cfg.active_device().unwrap().ws_url(), "ws://100.64.0.10:8765/ws");

        let path = std::env::temp_dir().join("idledeck_test_config.json");
        cfg.save_to(&path).unwrap();
        let loaded = AppConfig::load_from(&path);
        let _ = std::fs::remove_file(&path);

        assert_eq!(loaded.theme, ThemeId::GraphiteSlate);
        assert_eq!(loaded.active_device_id.as_deref(), Some(id.as_str()));
        assert_eq!(loaded.devices.len(), 1);
    }
}
