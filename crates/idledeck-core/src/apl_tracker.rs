//! Anime Pixel Legends — Per-Account Gems & Raid Loot Tracker with background Windows OCR.

use std::collections::{BTreeMap, HashMap};
use std::path::PathBuf;
use std::sync::Arc;
use std::time::{Instant, SystemTime, UNIX_EPOCH};

use idledeck_proto::{AplRaidRun, AplSyncedState};
use image::{ImageBuffer, Rgba};
use serde::{Deserialize, Serialize};
use tokio::sync::mpsc;

#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum ItemRarity {
    Secret,
    Mythic,
    Legendary,
    Epic,
    Material,
}

impl ItemRarity {
    pub fn label(self) -> &'static str {
        match self {
            ItemRarity::Secret => "Secret",
            ItemRarity::Mythic => "Mythic",
            ItemRarity::Legendary => "Legendary",
            ItemRarity::Epic => "Epic",
            ItemRarity::Material => "Event",
        }
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum RaidBoss {
    ArsenalHorror,
    SiegeGolem,
    OwlEmpress,
    Krampus,
    Special,
}

impl RaidBoss {
    pub const ALL: [RaidBoss; 5] = [
        RaidBoss::ArsenalHorror,
        RaidBoss::SiegeGolem,
        RaidBoss::OwlEmpress,
        RaidBoss::Krampus,
        RaidBoss::Special,
    ];

    pub fn label(self) -> &'static str {
        match self {
            RaidBoss::ArsenalHorror => "Arsenal Horror",
            RaidBoss::SiegeGolem => "Siege Golem",
            RaidBoss::OwlEmpress => "Owl Empress",
            RaidBoss::Krampus => "Krampus (Pixelmas)",
            RaidBoss::Special => "Special / Retired",
        }
    }

    pub fn element(self) -> &'static str {
        match self {
            RaidBoss::ArsenalHorror => "Fire",
            RaidBoss::SiegeGolem => "Nature",
            RaidBoss::OwlEmpress => "Dark",
            RaidBoss::Krampus => "Event",
            RaidBoss::Special => "Void / World",
        }
    }
}

#[derive(Clone, Copy, Debug)]
pub struct RaidItemDef {
    pub id: &'static str,
    pub name: &'static str,
    pub boss: RaidBoss,
    pub rarity: ItemRarity,
    pub keywords: &'static [&'static str],
}

/// Complete Anime Pixel Legends Raid drop catalog (verified against official wiki & in-game raid menus).
pub const APL_RAID_CATALOG: &[RaidItemDef] = &[
    // 1. Arsenal Horror (Fire)
    RaidItemDef {
        id: "arsenal_horrors_maw",
        name: "Arsenal Horror's Maw",
        boss: RaidBoss::ArsenalHorror,
        rarity: ItemRarity::Secret,
        keywords: &["arsenal horror's maw", "arsenal horrors maw", "horrors maw", "horror's maw"],
    },
    RaidItemDef {
        id: "arsenal_horror_rifle",
        name: "Arsenal Horror Rifle",
        boss: RaidBoss::ArsenalHorror,
        rarity: ItemRarity::Mythic,
        keywords: &["arsenal horror rifle", "horror rifle", "gun devil rifle"],
    },
    RaidItemDef {
        id: "arsenal_horror_heart",
        name: "Arsenal Horror Heart",
        boss: RaidBoss::ArsenalHorror,
        rarity: ItemRarity::Mythic,
        keywords: &["arsenal horror heart", "horror heart", "gun devil heart"],
    },
    RaidItemDef {
        id: "ribcage_arm_cannon",
        name: "Ribcage Arm Cannon",
        boss: RaidBoss::ArsenalHorror,
        rarity: ItemRarity::Legendary,
        keywords: &["ribcage arm cannon", "arm cannon"],
    },
    RaidItemDef {
        id: "ribcage_plate",
        name: "Ribcage Plate",
        boss: RaidBoss::ArsenalHorror,
        rarity: ItemRarity::Legendary,
        keywords: &["ribcage plate"],
    },
    RaidItemDef {
        id: "bullet_belt",
        name: "Bullet Belt",
        boss: RaidBoss::ArsenalHorror,
        rarity: ItemRarity::Epic,
        keywords: &["bullet belt"],
    },
    RaidItemDef {
        id: "bone_scope_visor",
        name: "Bone Scope Visor",
        boss: RaidBoss::ArsenalHorror,
        rarity: ItemRarity::Epic,
        keywords: &["bone scope visor", "bone scope"],
    },
    // 2. Siege Golem (Nature)
    RaidItemDef {
        id: "staff_of_seven_jewels",
        name: "Staff of Seven Jewels",
        boss: RaidBoss::SiegeGolem,
        rarity: ItemRarity::Secret,
        keywords: &["staff of seven jewels", "seven jewels"],
    },
    RaidItemDef {
        id: "frostbite_katana",
        name: "Frostbite Katana",
        boss: RaidBoss::SiegeGolem,
        rarity: ItemRarity::Mythic,
        keywords: &["frostbite katana", "frostbite"],
    },
    RaidItemDef {
        id: "crimson_core",
        name: "Crimson Core",
        boss: RaidBoss::SiegeGolem,
        rarity: ItemRarity::Legendary,
        keywords: &["crimson core"],
    },
    RaidItemDef {
        id: "shroud_of_the_supreme",
        name: "Shroud of the Supreme",
        boss: RaidBoss::SiegeGolem,
        rarity: ItemRarity::Legendary,
        keywords: &["shroud of the supreme", "shroud of supreme"],
    },
    RaidItemDef {
        id: "tome_of_the_dead",
        name: "Tome of the Dead",
        boss: RaidBoss::SiegeGolem,
        rarity: ItemRarity::Legendary,
        keywords: &["tome of the dead"],
    },
    // 3. Owl Empress (Dark)
    RaidItemDef {
        id: "mask_of_the_owl_empress",
        name: "Mask of the Owl Empress",
        boss: RaidBoss::OwlEmpress,
        rarity: ItemRarity::Secret,
        keywords: &["mask of the owl empress", "mask of owl empress", "mask of the ohl"],
    },
    RaidItemDef {
        id: "bladed_arm",
        name: "Bladed Arm",
        boss: RaidBoss::OwlEmpress,
        rarity: ItemRarity::Mythic,
        keywords: &["bladed arm"],
    },
    RaidItemDef {
        id: "crystal_cloak",
        name: "Crystal Cloak",
        boss: RaidBoss::OwlEmpress,
        rarity: ItemRarity::Mythic,
        keywords: &["crystal cloak"],
    },
    RaidItemDef {
        id: "flower_shawl",
        name: "Flower Shawl",
        boss: RaidBoss::OwlEmpress,
        rarity: ItemRarity::Legendary,
        keywords: &["flower shawl"],
    },
    RaidItemDef {
        id: "bandage_wraps",
        name: "Bandage Wraps",
        boss: RaidBoss::OwlEmpress,
        rarity: ItemRarity::Legendary,
        keywords: &["bandage wraps"],
    },
    // 4. Krampus (Pixelmas Event Raid)
    RaidItemDef {
        id: "glacier_leash",
        name: "Glacier Leash",
        boss: RaidBoss::Krampus,
        rarity: ItemRarity::Secret,
        keywords: &["glacier leash"],
    },
    RaidItemDef {
        id: "krampus_unit",
        name: "Krampus (Fighter)",
        boss: RaidBoss::Krampus,
        rarity: ItemRarity::Mythic,
        keywords: &["krampus unit", "obtained krampus", "new hero krampus"],
    },
    RaidItemDef {
        id: "frost_shards",
        name: "Frost Shards",
        boss: RaidBoss::Krampus,
        rarity: ItemRarity::Material,
        keywords: &["frost shard", "frost shards"],
    },
    // 5. Special / Retired Raids
    RaidItemDef {
        id: "fused_devil_scythe",
        name: "Fused Devil Scythe",
        boss: RaidBoss::Special,
        rarity: ItemRarity::Secret,
        keywords: &["fused devil scythe", "devil scythe"],
    },
    RaidItemDef {
        id: "crown_of_the_black_eclipse",
        name: "Crown of the Black Eclipse",
        boss: RaidBoss::Special,
        rarity: ItemRarity::Secret,
        keywords: &["crown of the black eclipse", "black eclipse"],
    },
    RaidItemDef {
        id: "cloud_lotus_throne",
        name: "Cloud Lotus Throne",
        boss: RaidBoss::Special,
        rarity: ItemRarity::Secret,
        keywords: &["cloud lotus throne", "lotus throne"],
    },
];

pub fn find_item_def(id: &str) -> Option<&'static RaidItemDef> {
    APL_RAID_CATALOG.iter().find(|d| d.id == id)
}

#[derive(Clone, Debug, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(default)]
pub struct DropLogEntry {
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

#[derive(Clone, Debug, Default, Serialize, Deserialize)]
#[serde(default)]
pub struct AccountInventory {
    pub slot_id: i32,
    pub account_name: String,
    pub blue_gems: Option<u64>,
    pub session_start_blue_gems: Option<u64>,
    pub raid_clears: u32,
    pub total_raid_gems: u64,
    pub last_raid_gems: Option<u64>,
    pub items: BTreeMap<String, u32>,
    pub raid_runs: Vec<AplRaidRun>,
    pub last_scan_hms: String,
    pub last_ocr_raw: String,
}

impl AccountInventory {
    pub fn blue_gems_delta(&self) -> Option<i64> {
        let cur = self.blue_gems?;
        let start = self.session_start_blue_gems?;
        Some(cur as i64 - start as i64)
    }

    pub fn total_items(&self) -> u32 {
        self.items.values().copied().sum()
    }

    pub fn count_by_rarity(&self, rarity: ItemRarity) -> u32 {
        self.items
            .iter()
            .filter_map(|(id, &cnt)| {
                find_item_def(id).and_then(|d| if d.rarity == rarity { Some(cnt) } else { None })
            })
            .sum()
    }
}

#[derive(Clone, Debug, Default, Serialize, Deserialize)]
#[serde(default)]
pub struct AplInventoryStore {
    pub accounts: BTreeMap<i32, AccountInventory>,
    pub drop_log: Vec<DropLogEntry>,
}

impl AplInventoryStore {
    pub fn store_path() -> PathBuf {
        Self::store_path_for_device(None)
    }

    pub fn store_path_for_device(device_id: Option<&str>) -> PathBuf {
        let filename = match device_id {
            Some(id) if !id.trim().is_empty() => {
                let safe: String = id
                    .trim()
                    .chars()
                    .map(|c| if c.is_ascii_alphanumeric() || c == '-' || c == '_' { c } else { '_' })
                    .collect();
                format!("apl_inventory_{safe}.json")
            }
            _ => "apl_inventory.json".to_string(),
        };
        if let Some(appdata) = std::env::var_os("APPDATA") {
            return PathBuf::from(appdata).join("IdleDeck").join(filename);
        }
        if let Some(home) = std::env::var_os("HOME") {
            return PathBuf::from(home).join(".config").join("idledeck").join(filename);
        }
        PathBuf::from(filename)
    }

    pub fn load() -> Self {
        Self::load_for_device(None)
    }

    pub fn load_for_device(device_id: Option<&str>) -> Self {
        let path = Self::store_path_for_device(device_id);
        match std::fs::read_to_string(&path) {
            Ok(raw) => serde_json::from_str(&raw).unwrap_or_default(),
            Err(_) => Self::default(),
        }
    }

    pub fn save(&self) {
        self.save_for_device(None);
    }

    pub fn save_for_device(&self, device_id: Option<&str>) {
        let path = Self::store_path_for_device(device_id);
        if let Some(parent) = path.parent() {
            let _ = std::fs::create_dir_all(parent);
        }
        if let Ok(body) = serde_json::to_string_pretty(self) {
            let tmp = path.with_extension("json.tmp");
            if std::fs::write(&tmp, body).is_ok() && std::fs::rename(&tmp, &path).is_err() {
                let _ = std::fs::copy(&tmp, &path);
                let _ = std::fs::remove_file(&tmp);
            }
        }
    }

    pub fn ensure_account(&mut self, slot_id: i32, account_name: &str) -> &mut AccountInventory {
        let acc = self.accounts.entry(slot_id).or_insert_with(|| AccountInventory {
            slot_id,
            account_name: account_name.to_string(),
            ..Default::default()
        });
        if !account_name.trim().is_empty() {
            acc.account_name = account_name.trim().to_string();
        }
        acc
    }

    pub fn record_drop(&mut self, slot_id: i32, account_name: &str, item_id: &str, delta: i32, source: &str) {
        let Some(def) = find_item_def(item_id) else {
            return;
        };
        let resolved_name = {
            let acc = self.ensure_account(slot_id, account_name);
            let entry = acc.items.entry(item_id.to_string()).or_insert(0);
            if delta >= 0 {
                *entry = entry.saturating_add(delta as u32);
            } else {
                let sub = (-delta) as u32;
                *entry = entry.saturating_sub(sub);
                if *entry == 0 {
                    acc.items.remove(item_id);
                }
            }
            acc.account_name.clone()
        };
        if delta >= 0 {
            self.drop_log.insert(
                0,
                DropLogEntry {
                    timestamp_hms: now_hms(),
                    slot_id,
                    account_name: resolved_name,
                    item_id: def.id.to_string(),
                    item_name: def.name.to_string(),
                    rarity: def.rarity.label().to_string(),
                    gems_earned: 0,
                    raid_number: 0,
                    source: source.to_string(),
                },
            );
            if self.drop_log.len() > 120 {
                self.drop_log.truncate(120);
            }
        }
        self.save();
    }

    pub fn set_manual_gems(&mut self, slot_id: i32, account_name: &str, blue: Option<u64>) {
        let acc = self.ensure_account(slot_id, account_name);
        if let Some(b) = blue {
            acc.blue_gems = Some(b);
            if acc.session_start_blue_gems.is_none() {
                acc.session_start_blue_gems = Some(b);
            }
        }
        acc.last_scan_hms = now_hms();
        self.save();
    }

    pub fn reset_session_baselines(&mut self) {
        for acc in self.accounts.values_mut() {
            acc.session_start_blue_gems = acc.blue_gems;
            acc.raid_clears = 0;
            acc.total_raid_gems = 0;
            acc.last_raid_gems = None;
            acc.items.clear();
            acc.raid_runs.clear();
        }
        self.drop_log.clear();
        self.save();
    }

    /// Syncs 24/7 phone-side Anime Pixel Legends Gems, per-raid earnings, and item drops into Desktop state.
    /// Returns `true` when state changed so the caller can persist asynchronously off the UI thread.
    pub fn sync_from_phone(&mut self, synced: &AplSyncedState) -> bool {
        let mut changed = false;
        for sa in &synced.accounts {
            let acc = self.ensure_account(sa.slot_id, &sa.account_name);
            if sa.blue_gems.is_some() && acc.blue_gems != sa.blue_gems {
                acc.blue_gems = sa.blue_gems;
                changed = true;
            }
            if sa.session_start_blue_gems.is_some() && acc.session_start_blue_gems != sa.session_start_blue_gems {
                acc.session_start_blue_gems = sa.session_start_blue_gems;
                changed = true;
            }
            if acc.raid_clears != sa.raid_clears
                || acc.total_raid_gems != sa.total_raid_gems
                || acc.last_raid_gems != sa.last_raid_gems
                || acc.items != sa.items
                || acc.raid_runs != sa.raid_runs
            {
                acc.raid_clears = sa.raid_clears;
                acc.total_raid_gems = sa.total_raid_gems;
                acc.last_raid_gems = sa.last_raid_gems;
                acc.items = sa.items.clone();
                acc.raid_runs = sa.raid_runs.clone();
                changed = true;
            }
            if !sa.last_scan_hms.is_empty() && acc.last_scan_hms != sa.last_scan_hms {
                acc.last_scan_hms = sa.last_scan_hms.clone();
            }
        }
        let next_log: Vec<DropLogEntry> = synced
            .drop_log
            .iter()
            .map(|d| DropLogEntry {
                timestamp_hms: d.timestamp_hms.clone(),
                slot_id: d.slot_id,
                account_name: d.account_name.clone(),
                item_id: d.item_id.clone(),
                item_name: d.item_name.clone(),
                rarity: d.rarity.clone(),
                gems_earned: d.gems_earned,
                raid_number: d.raid_number,
                source: d.source.clone(),
            })
            .collect();
        if self.drop_log != next_log {
            self.drop_log = next_log;
            changed = true;
        }
        changed
    }

    /// Syncs tracked accounts strictly to the active Live Grid slots so stale/removed slots
    /// (old XSpace, Work Profile, Multiverse, etc.) never clutter Inventory & Gems.
    pub fn retain_live_slots(&mut self, live_slots: &[(i32, &str)]) -> bool {
        if live_slots.is_empty() {
            return false;
        }
        let mut changed = false;
        let active_ids: std::collections::HashSet<i32> = live_slots.iter().map(|(id, _)| *id).collect();
        let before_acc = self.accounts.len();
        self.accounts.retain(|sid, _| active_ids.contains(sid));
        if self.accounts.len() != before_acc {
            changed = true;
        }
        let before_log = self.drop_log.len();
        self.drop_log.retain(|d| active_ids.contains(&d.slot_id));
        if self.drop_log.len() != before_log {
            changed = true;
        }
        for &(sid, name) in live_slots {
            let trimmed = name.trim();
            if let Some(existing) = self.accounts.get_mut(&sid) {
                if !trimmed.is_empty() && existing.account_name != trimmed {
                    existing.account_name = trimmed.to_string();
                    changed = true;
                }
            } else {
                self.ensure_account(sid, trimmed);
                changed = true;
            }
        }
        changed
    }

    pub fn total_blue_gems(&self) -> u64 {
        self.accounts.values().filter_map(|a| a.blue_gems).sum()
    }

    pub fn total_raid_clears(&self) -> u32 {
        self.accounts.values().map(|a| a.raid_clears).sum()
    }

    pub fn total_raid_gems_all(&self) -> u64 {
        self.accounts.values().map(|a| a.total_raid_gems).sum()
    }

    pub fn total_session_blue_gain(&self) -> i64 {
        self.accounts.values().filter_map(|a| a.blue_gems_delta()).sum()
    }

    pub fn total_items_all(&self) -> u32 {
        self.accounts.values().map(|a| a.total_items()).sum()
    }

    pub fn total_by_rarity(&self, rarity: ItemRarity) -> u32 {
        self.accounts.values().map(|a| a.count_by_rarity(rarity)).sum()
    }
}

pub fn format_commas(n: u64) -> String {
    let s = n.to_string();
    let bytes = s.as_bytes();
    let mut out = String::with_capacity(s.len() + s.len() / 3);
    for (i, &b) in bytes.iter().enumerate() {
        if i > 0 && (bytes.len() - i) % 3 == 0 {
            out.push(',');
        }
        out.push(b as char);
    }
    out
}

pub fn format_signed_commas(n: i64) -> String {
    if n >= 0 {
        format!("+{}", format_commas(n as u64))
    } else {
        format!("-{}", format_commas(n.unsigned_abs()))
    }
}

/// Parses an OCR currency string such as `"15,071,456"` or `"1,300"` (tolerant of minor pixel-font OCR noise).
pub fn parse_gem_number(raw: &str) -> Option<u64> {
    let mut digits = String::new();
    for ch in raw.chars() {
        match ch {
            '0'..='9' => digits.push(ch),
            'O' | 'o' | 'Q' | 'D' => digits.push('0'),
            'l' | 'I' | '|' | 'i' => digits.push('1'),
            'Z' | 'z' => digits.push('2'),
            'S' | 's' => digits.push('5'),
            'B' => digits.push('8'),
            ',' | '.' | ' ' | '\t' | '\r' | '\n' => {}
            _ => {}
        }
    }
    if digits.is_empty() || digits.len() > 12 {
        return None;
    }
    digits.parse::<u64>().ok()
}

/// Matches known Anime Pixel Legends raid drop items in OCR text while ignoring the raid boss info preview modal.
pub fn detect_raid_drops_in_text(raw: &str) -> Vec<&'static RaidItemDef> {
    let norm = raw.to_ascii_lowercase();
    // Never false-trigger on the Raid Boss drop-preview screen ("DROPS - ONE PIECE FOR EVERY PLAYER ON A WIN / TAP A PIECE FOR ITS STATS")
    if norm.contains("tap a piece")
        || norm.contains("every player")
        || norm.contains("chance of a piece")
        || norm.contains("secret drop:")
    {
        return Vec::new();
    }
    let mut found = Vec::new();
    for def in APL_RAID_CATALOG {
        if def.keywords.iter().any(|kw| norm.contains(kw)) {
            found.push(def);
        }
    }
    found
}

#[derive(Clone, Debug)]
pub struct AplScanRequest {
    pub slot_id: i32,
    pub account_name: String,
    pub width: u32,
    pub height: u32,
    pub rgba: Vec<u8>,
}

#[derive(Clone, Debug)]
pub struct AplScanResult {
    pub slot_id: i32,
    pub account_name: String,
    pub blue_gems: Option<u64>,
    pub pink_gems: Option<u64>,
    pub detected_item_ids: Vec<String>,
    pub raw_text: String,
    pub timestamp_hms: String,
}

pub fn spawn_apl_scanner(
    ev_tx: mpsc::UnboundedSender<AplScanResult>,
    wake: Arc<dyn Fn() + Send + Sync>,
) -> mpsc::UnboundedSender<AplScanRequest> {
    let (req_tx, mut req_rx) = mpsc::unbounded_channel::<AplScanRequest>();

    tokio::spawn(async move {
        let mut drop_cooldowns: HashMap<(i32, String), Instant> = HashMap::new();
        while let Some(req) = req_rx.recv().await {
            let res = tokio::task::spawn_blocking(move || run_frame_ocr(req)).await;
            if let Ok(Some(mut parsed)) = res {
                let now = Instant::now();
                parsed.detected_item_ids.retain(|item_id| {
                    let key = (parsed.slot_id, item_id.clone());
                    let allowed = drop_cooldowns
                        .get(&key)
                        .is_none_or(|prev| now.duration_since(*prev).as_secs() >= 25);
                    if allowed {
                        drop_cooldowns.insert(key, now);
                    }
                    allowed
                });
                let _ = ev_tx.send(parsed);
                (wake)();
            }
        }
    });

    req_tx
}

struct HudAnchors {
    pink_x_end: u32,
    blue_x_start: u32,
    blue_x_end: u32,
    plus_x_start: u32,
    band_y0: u32,
    band_y1: u32,
}

/// Detects the Blue Gem icon and Green '+' button strictly inside the top currency bar (y=2%..9.5%).
fn locate_gems_hud(rgba: &[u8], w: u32, h: u32) -> Option<HudAnchors> {
    if w < 160 || h < 90 || rgba.len() < (w * h * 4) as usize {
        return None;
    }
    let x_min = (w as f32 * 0.70) as u32;
    let x_max = (w as f32 * 0.94) as u32;
    let blue_x_cap = (w as f32 * 0.84) as u32;
    let plus_x_floor = (w as f32 * 0.85) as u32;
    let y_min = (h as f32 * 0.02) as u32;
    let y_max = (h as f32 * 0.095) as u32;

    let mut blue_xs = Vec::new();
    let mut blue_ys = Vec::new();
    let mut plus_xs = Vec::new();

    for y in y_min..y_max {
        for x in x_min..x_max {
            let idx = ((y * w + x) * 4) as usize;
            let r = rgba[idx];
            let g = rgba[idx + 1];
            let b = rgba[idx + 2];
            if x < blue_x_cap && r < 115 && g > 140 && b > 200 {
                blue_xs.push(x);
                blue_ys.push(y);
            } else if x > plus_x_floor && g > 145 && r < 120 && b < 120 {
                plus_xs.push(x);
            }
        }
    }

    if blue_xs.len() < 4 {
        return None;
    }
    blue_xs.sort_unstable();
    blue_ys.sort_unstable();
    let blue_start = blue_xs[0];
    let blue_end = *blue_xs.last().unwrap_or(&blue_start);
    let mid_y = blue_ys[blue_ys.len() / 2];

    let plus_start = if plus_xs.len() >= 4 {
        plus_xs.sort_unstable();
        let ps = plus_xs[0];
        if ps > blue_end + 8 {
            ps
        } else {
            (w as f32 * 0.91) as u32
        }
    } else {
        (w as f32 * 0.91) as u32
    };

    let half_h = ((h as f32 * 0.024).round() as u32).max(5);
    Some(HudAnchors {
        pink_x_end: 0,
        blue_x_start: blue_start,
        blue_x_end: blue_end,
        plus_x_start: plus_start,
        band_y0: mid_y.saturating_sub(half_h),
        band_y1: (mid_y + half_h + 1).min(h),
    })
}

fn save_upscaled_crop(
    rgba: &[u8],
    w: u32,
    h: u32,
    x0: u32,
    y0: u32,
    x1: u32,
    y1: u32,
    scale: u32,
    invert_text: bool,
    out_path: &std::path::Path,
) -> bool {
    let x0 = x0.min(w.saturating_sub(1));
    let y0 = y0.min(h.saturating_sub(1));
    let x1 = x1.min(w);
    let y1 = y1.min(h);
    if x1 <= x0 + 2 || y1 <= y0 + 2 {
        return false;
    }
    let cw = x1 - x0;
    let ch = y1 - y0;
    let pad = 16u32;
    let out_w = cw * scale + pad * 2;
    let out_h = ch * scale + pad * 2;
    let bg = if invert_text {
        Rgba([255, 255, 255, 255])
    } else {
        Rgba([18, 14, 34, 255])
    };
    let mut img = ImageBuffer::from_pixel(out_w, out_h, bg);

    for y in 0..ch {
        for x in 0..cw {
            let idx = (((y0 + y) * w + (x0 + x)) * 4) as usize;
            let r = rgba[idx];
            let g = rgba[idx + 1];
            let b = rgba[idx + 2];
            let px = if invert_text {
                let luma = 0.299 * r as f32 + 0.587 * g as f32 + 0.114 * b as f32;
                let v = (255.0 - ((luma - 60.0) * 2.3)).clamp(0.0, 255.0) as u8;
                Rgba([v, v, v, 255])
            } else {
                Rgba([r, g, b, 255])
            };
            for dy in 0..scale {
                for dx in 0..scale {
                    img.put_pixel(pad + x * scale + dx, pad + y * scale + dy, px);
                }
            }
        }
    }
    img.save(out_path).is_ok()
}

fn run_frame_ocr(req: AplScanRequest) -> Option<AplScanResult> {
    #[cfg(not(windows))]
    {
        let _ = req;
        return None;
    }
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        const CREATE_NO_WINDOW: u32 = 0x0800_0000;

        let dir = std::env::temp_dir().join("idledeck_apl_ocr");
        let _ = std::fs::create_dir_all(&dir);
        let stamp = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .map(|d| d.as_millis())
            .unwrap_or(0);
        let blue_path = dir.join(format!("b_{}_{}.png", req.slot_id, stamp));
        let pink_path = dir.join(format!("p_{}_{}.png", req.slot_id, stamp));
        let raid_path = dir.join(format!("r_{}_{}.png", req.slot_id, stamp));

        let mut has_blue = false;
        let mut has_pink = false;
        if let Some(hud) = locate_gems_hud(&req.rgba, req.width, req.height) {
            has_blue = save_upscaled_crop(
                &req.rgba,
                req.width,
                req.height,
                hud.blue_x_end + 2,
                hud.band_y0,
                hud.plus_x_start.saturating_sub(2),
                hud.band_y1,
                4,
                true,
                &blue_path,
            );
            if hud.pink_x_end > 0 && hud.blue_x_start > hud.pink_x_end + 4 {
                has_pink = save_upscaled_crop(
                    &req.rgba,
                    req.width,
                    req.height,
                    hud.pink_x_end + 2,
                    hud.band_y0,
                    hud.blue_x_start.saturating_sub(2),
                    hud.band_y1,
                    4,
                    true,
                    &pink_path,
                );
            }
        }
        let has_raid = save_upscaled_crop(
            &req.rgba,
            req.width,
            req.height,
            (req.width as f32 * 0.14) as u32,
            (req.height as f32 * 0.14) as u32,
            (req.width as f32 * 0.86) as u32,
            (req.height as f32 * 0.84) as u32,
            2,
            false,
            &raid_path,
        );

        let ps_script = format!(
            r#"$ErrorActionPreference='SilentlyContinue'
Add-Type -AssemblyName System.Runtime.WindowsRuntime
$null = [Windows.Storage.StorageFile, Windows.Storage, ContentType=WindowsRuntime]
$null = [Windows.Graphics.Imaging.BitmapDecoder, Windows.Graphics.Imaging, ContentType=WindowsRuntime]
$null = [Windows.Media.Ocr.OcrEngine, Windows.Foundation, ContentType=WindowsRuntime]
$m = ([System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {{ $_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1' }})[0]
function W($t,$r){{ $x=$m.MakeGenericMethod($r).Invoke($null,@($t)); $x.Wait(-1)|Out-Null; $x.Result }}
$eng = [Windows.Media.Ocr.OcrEngine]::TryCreateFromUserProfileLanguages()
function R($p){{
  if(-not $p -or -not (Test-Path $p)){{ return '' }}
  $f = W ([Windows.Storage.StorageFile]::GetFileFromPathAsync($p)) ([Windows.Storage.StorageFile])
  $s = W ($f.OpenAsync([Windows.Storage.FileAccessMode]::Read)) ([Windows.Storage.Streams.IRandomAccessStream])
  $d = W ([Windows.Graphics.Imaging.BitmapDecoder]::CreateAsync($s)) ([Windows.Graphics.Imaging.BitmapDecoder])
  $b = W ($d.GetSoftwareBitmapAsync()) ([Windows.Graphics.Imaging.SoftwareBitmap])
  $o = W ($eng.RecognizeAsync($b)) ([Windows.Media.Ocr.OcrResult])
  $s.Dispose()
  return $o.Text
}}
Write-Output ("BLUE=" + (R '{blue}'))
Write-Output ("PINK=" + (R '{pink}'))
Write-Output ("RAID=" + (R '{raid}'))"#,
            blue = if has_blue { blue_path.to_string_lossy().replace('\'', "''") } else { String::new() },
            pink = if has_pink { pink_path.to_string_lossy().replace('\'', "''") } else { String::new() },
            raid = if has_raid { raid_path.to_string_lossy().replace('\'', "''") } else { String::new() },
        );

        let output = std::process::Command::new("powershell.exe")
            .args(["-NoProfile", "-NonInteractive", "-Command", &ps_script])
            .creation_flags(CREATE_NO_WINDOW)
            .output()
            .ok();

        let _ = std::fs::remove_file(&blue_path);
        let _ = std::fs::remove_file(&pink_path);
        let _ = std::fs::remove_file(&raid_path);

        let out = output?;
        let stdout = String::from_utf8_lossy(&out.stdout);
        let mut blue_raw = String::new();
        let mut pink_raw = String::new();
        let mut raid_raw = String::new();
        for line in stdout.lines() {
            if let Some(rest) = line.strip_prefix("BLUE=") {
                blue_raw = rest.trim().to_string();
            } else if let Some(rest) = line.strip_prefix("PINK=") {
                pink_raw = rest.trim().to_string();
            } else if let Some(rest) = line.strip_prefix("RAID=") {
                raid_raw = rest.trim().to_string();
            }
        }

        let blue_gems = parse_gem_number(&blue_raw);
        let pink_gems = parse_gem_number(&pink_raw);
        let detected_items = detect_raid_drops_in_text(&raid_raw);
        let detected_item_ids: Vec<String> = detected_items.iter().map(|d| d.id.to_string()).collect();
        let raw_text = format!("B:{blue_raw} | P:{pink_raw} | R:{raid_raw}");

        Some(AplScanResult {
            slot_id: req.slot_id,
            account_name: req.account_name,
            blue_gems,
            pink_gems,
            detected_item_ids,
            raw_text,
            timestamp_hms: now_hms(),
        })
    }
}

pub fn now_hms() -> String {
    let secs = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_secs())
        .unwrap_or(0);
    // Display compact UTC+8/local-friendly HH:MM:SS fallback
    let h = (secs / 3600) % 24;
    let m = (secs / 60) % 60;
    let s = secs % 60;
    format!("{h:02}:{m:02}:{s:02}")
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_gems_with_commas_and_ocr_noise() {
        assert_eq!(parse_gem_number("15,071,456"), Some(15_071_456));
        assert_eq!(parse_gem_number("1,300"), Some(1_300));
        assert_eq!(parse_gem_number("1S,O7l"), Some(15_071));
        assert_eq!(parse_gem_number(""), None);
    }

    #[test]
    fn raid_drop_matcher_detects_items_and_ignores_preview_popup() {
        let preview = "ARSENAL HORROR DROPS - ONE PIECE FOR EVERY PLAYER ON A WIN TAP A PIECE FOR ITS STATS SECRET DROP: ARSENAL HORROR'S MAW";
        assert!(detect_raid_drops_in_text(preview).is_empty());

        let win = "RAID VICTORY! Obtained: Staff of Seven Jewels and Frostbite Katana";
        let hits = detect_raid_drops_in_text(win);
        assert_eq!(hits.len(), 2);
        assert_eq!(hits[0].id, "staff_of_seven_jewels");
        assert_eq!(hits[1].id, "frostbite_katana");
    }

    #[test]
    fn formats_commas_cleanly() {
        assert_eq!(format_commas(15_071_456), "15,071,456");
        assert_eq!(format_commas(1_300), "1,300");
        assert_eq!(format_signed_commas(1500), "+1,500");
        assert_eq!(format_signed_commas(-500), "-500");
    }
}
