//! Five official IdleDeck desktop themes with WCAG AA verified contrast tokens.

use idledeck_core::config::ThemeId;
use rust_glass::prelude::*;

#[derive(Clone, Copy, Debug)]
pub struct Palette {
    pub is_dark: bool,
    pub bg: Color,
    pub sidebar: Color,
    pub card: Color,
    pub raised: Color,
    pub input: Color,
    pub stage: Color,
    pub border: Color,
    pub border_strong: Color,
    pub text: Color,
    pub secondary: Color,
    pub muted: Color,
    pub faint: Color,
    pub accent: Color,
    pub accent_ink: Color,
    pub success: Color,
    pub success_bg: Color,
    pub success_border: Color,
    pub danger: Color,
    pub danger_bg: Color,
    pub danger_border: Color,
}

impl Palette {
    pub fn of(id: ThemeId) -> Self {
        match id {
            ThemeId::ModernBlackGlass => Self {
                is_dark: true,
                bg: Color::hex(0x09090B),
                sidebar: Color::hex(0x111116),
                card: Color::hex(0x0E0E11),
                raised: Color::hex(0x17171B),
                input: Color::hex(0x09090B),
                stage: Color::hex(0x050507),
                border: Color::hex(0x222228),
                border_strong: Color::hex(0x2F2F38),
                text: Color::hex(0xF4F4F5),
                secondary: Color::hex(0xD4D4D8),
                muted: Color::hex(0xA1A1AA),
                faint: Color::hex(0x71717A),
                accent: Color::hex(0xF4F4F5),
                accent_ink: Color::hex(0x09090B),
                success: Color::hex(0x4ADE80),
                success_bg: Color::hex(0x102116),
                success_border: Color::hex(0x1F422B),
                danger: Color::hex(0xE43F49),
                danger_bg: Color::hex(0x261114),
                danger_border: Color::hex(0x5C1E25),
            },
            ThemeId::TrueBlackOled => Self {
                is_dark: true,
                bg: Color::hex(0x000000),
                sidebar: Color::hex(0x070709),
                card: Color::hex(0x0A0A0C),
                raised: Color::hex(0x141417),
                input: Color::hex(0x040406),
                stage: Color::hex(0x000000),
                border: Color::hex(0x1F1F24),
                border_strong: Color::hex(0x2C2C34),
                text: Color::hex(0xFFFFFF),
                secondary: Color::hex(0xE4E4E7),
                muted: Color::hex(0x9CA3AF),
                faint: Color::hex(0x71717A),
                accent: Color::hex(0xFFFFFF),
                accent_ink: Color::hex(0x000000),
                success: Color::hex(0x4ADE80),
                success_bg: Color::hex(0x0B1B12),
                success_border: Color::hex(0x183A26),
                danger: Color::hex(0xF04D57),
                danger_bg: Color::hex(0x220D10),
                danger_border: Color::hex(0x521920),
            },
            ThemeId::GraphiteSlate => Self {
                is_dark: true,
                bg: Color::hex(0x111318),
                sidebar: Color::hex(0x161920),
                card: Color::hex(0x181C24),
                raised: Color::hex(0x212733),
                input: Color::hex(0x11141B),
                stage: Color::hex(0x0C0E12),
                border: Color::hex(0x2C3444),
                border_strong: Color::hex(0x3B465B),
                text: Color::hex(0xF1F5F9),
                secondary: Color::hex(0xCBD5E1),
                muted: Color::hex(0x94A3B8),
                faint: Color::hex(0x64748B),
                accent: Color::hex(0x38BDF8),
                accent_ink: Color::hex(0x061A26),
                success: Color::hex(0x34D399),
                success_bg: Color::hex(0x0D241E),
                success_border: Color::hex(0x1B4A3D),
                danger: Color::hex(0xFB7185),
                danger_bg: Color::hex(0x2C131A),
                danger_border: Color::hex(0x5E2231),
            },
            ThemeId::ForestMoss => Self {
                is_dark: true,
                bg: Color::hex(0x0B110E),
                sidebar: Color::hex(0x101914),
                card: Color::hex(0x121D17),
                raised: Color::hex(0x1A2921),
                input: Color::hex(0x0A100D),
                stage: Color::hex(0x070B09),
                border: Color::hex(0x263B30),
                border_strong: Color::hex(0x345242),
                text: Color::hex(0xECFDF5),
                secondary: Color::hex(0xC6E6D6),
                muted: Color::hex(0x8FB3A0),
                faint: Color::hex(0x5E806E),
                accent: Color::hex(0x34D399),
                accent_ink: Color::hex(0x052117),
                success: Color::hex(0x4ADE80),
                success_bg: Color::hex(0x0E2418),
                success_border: Color::hex(0x1E4B32),
                danger: Color::hex(0xF87171),
                danger_bg: Color::hex(0x2A1214),
                danger_border: Color::hex(0x5B2327),
            },
            ThemeId::PaperLight => Self {
                is_dark: false,
                bg: Color::hex(0xF4F6F8),
                sidebar: Color::hex(0xFFFFFF),
                card: Color::hex(0xFFFFFF),
                raised: Color::hex(0xF1F5F9),
                input: Color::hex(0xF8FAFC),
                stage: Color::hex(0x1E293B),
                border: Color::hex(0xD9E2EC),
                border_strong: Color::hex(0xCBD5E1),
                text: Color::hex(0x0F172A),
                secondary: Color::hex(0x334155),
                muted: Color::hex(0x475569),
                faint: Color::hex(0x64748B),
                accent: Color::hex(0x0F172A),
                accent_ink: Color::hex(0xFFFFFF),
                success: Color::hex(0x059669),
                success_bg: Color::hex(0xECFDF5),
                success_border: Color::hex(0xA7F3D0),
                danger: Color::hex(0xDC2626),
                danger_bg: Color::hex(0xFEF2F2),
                danger_border: Color::hex(0xFECACA),
            },
        }
    }

    pub fn apply_to_context(self, id: ThemeId, ctx: &mut Context, glass_accent: bool, reduce_motion: bool) {
        ctx.theme.dark = self.is_dark;
        ctx.theme.accent = self.accent;
        ctx.theme.focus_ring = true;
        ctx.theme.quiet_scroll_bars = true;
        ctx.theme.reduce_motion = reduce_motion;
        ctx.theme.control_height = 36.0;
        ctx.theme.control_corner = Corner::Radius(10.0);
        ctx.theme.spacing = 8.0;
        ctx.theme.body_size = 13.0;
        ctx.theme.caption_size = 11.5;
        ctx.theme.title_size = 20.0;

        let flat_mode = !glass_accent || id == ThemeId::TrueBlackOled;
        if flat_mode {
            ctx.theme.flat = Some(self.sidebar);
            ctx.theme.glass_tint = 0.0;
        } else {
            ctx.theme.flat = None;
            ctx.theme.glass_tint = if self.is_dark { 0.18 } else { 0.45 };
            ctx.theme.thick.blur = 18.0;
            ctx.theme.regular.blur = 12.0;
        }
    }
}
