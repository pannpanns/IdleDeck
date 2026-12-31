//! Embedded Anime Pixel Legends pixel-art icons (gems & all 23 raid drops).

use std::collections::HashMap;

use rust_glass::prelude::*;

const ICON_ASSETS: &[(&str, &[u8])] = &[
    ("gem_blue", include_bytes!("../assets/apl_icons/gem_blue.png")),
    ("gem_pink", include_bytes!("../assets/apl_icons/gem_pink.png")),
    // Arsenal Horror
    ("arsenal_horrors_maw", include_bytes!("../assets/apl_icons/arsenal_horror_maw.png")),
    ("arsenal_horror_rifle", include_bytes!("../assets/apl_icons/arsenal_horror_rifle.png")),
    ("arsenal_horror_heart", include_bytes!("../assets/apl_icons/arsenal_horror_heart.png")),
    ("ribcage_arm_cannon", include_bytes!("../assets/apl_icons/ribcage_arm_cannon.png")),
    ("ribcage_plate", include_bytes!("../assets/apl_icons/ribcage_plate.png")),
    ("bullet_belt", include_bytes!("../assets/apl_icons/bullet_belt.png")),
    ("bone_scope_visor", include_bytes!("../assets/apl_icons/bone_scope_visor.png")),
    // Siege Golem
    ("staff_of_seven_jewels", include_bytes!("../assets/apl_icons/staff_of_seven_jewels.png")),
    ("frostbite_katana", include_bytes!("../assets/apl_icons/frostbite_katana.png")),
    ("crimson_core", include_bytes!("../assets/apl_icons/crimson_core.png")),
    ("shroud_of_the_supreme", include_bytes!("../assets/apl_icons/shroud_of_the_supreme.png")),
    ("tome_of_the_dead", include_bytes!("../assets/apl_icons/tome_of_the_dead.png")),
    // Owl Empress
    ("mask_of_the_owl_empress", include_bytes!("../assets/apl_icons/mask_of_the_owl_empress.png")),
    ("bladed_arm", include_bytes!("../assets/apl_icons/bladed_arm.png")),
    ("crystal_cloak", include_bytes!("../assets/apl_icons/crystal_cloak.png")),
    ("flower_shawl", include_bytes!("../assets/apl_icons/flower_shawl.png")),
    ("bandage_wraps", include_bytes!("../assets/apl_icons/bandage_wraps.png")),
    // Krampus (Pixelmas)
    ("glacier_leash", include_bytes!("../assets/apl_icons/glacier_leash.png")),
    ("krampus_unit", include_bytes!("../assets/apl_icons/krampus_fighter.png")),
    ("frost_shards", include_bytes!("../assets/apl_icons/frost_shards.png")),
    // Special / Retired
    ("fused_devil_scythe", include_bytes!("../assets/apl_icons/fused_devil_scythe.png")),
    ("crown_of_the_black_eclipse", include_bytes!("../assets/apl_icons/crown_of_the_black_eclipse.png")),
    ("cloud_lotus_throne", include_bytes!("../assets/apl_icons/cloud_lotus_throne.png")),
];

pub fn ensure_loaded(cache: &mut HashMap<&'static str, ImageId>, ctx: &mut Context) {
    if !cache.is_empty() {
        return;
    }
    for &(key, bytes) in ICON_ASSETS {
        if let Ok(img) = image::load_from_memory(bytes) {
            let rgba = img.to_rgba8();
            let (w, h) = rgba.dimensions();
            let id = ctx.add_image(w, h, rgba.into_raw());
            cache.insert(key, id);
        }
    }
}
