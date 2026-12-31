//! Discord Webhook reporter for Anime Pixel Legends Inventory & Gems.

use idledeck_core_helpers::clean_account_name;
use serde_json::json;

use crate::apl_tracker::{AplInventoryStore, ItemRarity, find_item_def, format_commas, format_signed_commas};

mod idledeck_core_helpers {
    pub fn clean_account_name(raw: &str) -> String {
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
}

/// Sends a formatted rich Discord Embed summarizing Total Gems, Raid Gems Earned,
/// and per-account Obtained Raid Loot to the configured Inventory & Gems webhook URL.
pub async fn send_inventory_report(webhook_url: String, store: AplInventoryStore) -> Result<String, String> {
    let url = webhook_url.trim().to_string();
    if !url.starts_with("https://") && !url.starts_with("http://") {
        return Err("Webhook URL must start with https:// or http://".into());
    }

    let has_gems = store.accounts.values().any(|a| a.blue_gems.is_some());
    let total_gems = if has_gems {
        format_commas(store.total_blue_gems())
    } else {
        "—".into()
    };
    let session_delta = if has_gems {
        format_signed_commas(store.total_session_blue_gain())
    } else {
        "—".into()
    };
    let raid_clears = store.total_raid_clears();
    let raid_gems = store.total_raid_gems_all();
    let secret_cnt = store.total_by_rarity(ItemRarity::Secret);
    let mythic_cnt = store.total_by_rarity(ItemRarity::Mythic);
    let total_drops = store.total_items_all();

    let mut fields = vec![
        json!({
            "name": "Total Gems",
            "value": format!("**{total_gems}**\nSession: `{session_delta}`"),
            "inline": true,
        }),
        json!({
            "name": "Raid Gems Earned",
            "value": format!("**+{}**\n`{raid_clears} raids`", format_commas(raid_gems)),
            "inline": true,
        }),
        json!({
            "name": "Raid Drops",
            "value": format!("**{total_drops}** total\nSecret `{secret_cnt}` · Mythic `{mythic_cnt}`"),
            "inline": true,
        }),
    ];

    for acc in store.accounts.values().take(12) {
        let short = clean_account_name(&acc.account_name);
        let gems_str = acc.blue_gems.map(format_commas).unwrap_or_else(|| "—".into());
        let mut drops: Vec<(&str, u32)> = acc
            .items
            .iter()
            .filter(|&(_, &c)| c > 0)
            .map(|(id, &c)| {
                let name = find_item_def(id).map(|d| d.name).unwrap_or(id.as_str());
                (name, c)
            })
            .collect();
        drops.sort_by(|a, b| b.1.cmp(&a.1).then_with(|| a.0.cmp(b.0)));

        let loot_line = if drops.is_empty() {
            "No raid drops yet".to_string()
        } else {
            drops
                .iter()
                .take(8)
                .map(|(n, c)| format!("{n} ×{c}"))
                .collect::<Vec<_>>()
                .join(" · ")
        };

        fields.push(json!({
            "name": format!("{short} — {gems_str} Gems"),
            "value": format!(
                "Raids: `{}` (`+{}` Gems)\nLoot: {}",
                acc.raid_clears,
                format_commas(acc.total_raid_gems),
                loot_line
            ),
            "inline": false,
        }));
    }

    let payload = json!({
        "username": "IdleDeck · Inventory & Gems",
        "embeds": [{
            "title": "Anime Pixel Legends · Inventory & Gems Report",
            "color": 0x38BDF8u32,
            "fields": fields,
            "footer": {
                "text": "IdleDeck 24/7 Raid & Gems Tracker"
            }
        }]
    });

    let client = reqwest::Client::builder()
        .timeout(std::time::Duration::from_secs(15))
        .user_agent("IdleDeck/0.12")
        .build()
        .map_err(|e| format!("HTTP client error: {e}"))?;

    let resp = client
        .post(&url)
        .json(&payload)
        .send()
        .await
        .map_err(|e| format!("Webhook send failed: {e}"))?;

    if !resp.status().is_success() {
        let code = resp.status().as_u16();
        let body = resp.text().await.unwrap_or_default();
        let trimmed: String = body.chars().take(120).collect();
        return Err(format!("Discord HTTP {code}: {trimmed}"));
    }
    Ok("Inventory & Gems report sent to Discord".into())
}
