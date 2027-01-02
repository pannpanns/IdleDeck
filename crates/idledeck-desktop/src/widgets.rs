//! Reusable IdleDeck UI widgets built cleanly on rust-glass primitives.

use rust_glass::Painter;
use rust_glass::context::Cursor;
use rust_glass::prelude::*;

use crate::theme::Palette;

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum BtnVariant {
    Primary,
    Secondary,
    Success,
    Danger,
    DangerSoft,
    Ghost,
}

/// Uses the same RGBA artwork as the native window icon.
pub fn paint_brand_mark(p: &mut Painter<'_>, top_left: Vec2, size: f32, image: rust_glass::ImageId) {
    let bounds = Rect::from_min_size(top_left, vec2(size, size));
    p.image(bounds, Corner::Radius(0.0), image, rect(0.0, 0.0, 1.0, 1.0), Color::WHITE);
}

/// Upgrades thin Regular text to Medium for crisper HD readability on Windows DPI displays.
fn crisp_weight(weight: Weight) -> Weight {
    match weight {
        Weight::Regular => Weight::Medium,
        Weight::Medium => Weight::Semibold,
        other => other,
    }
}

/// Truncates single-line text with an ellipsis (`…`) so its rendered width never exceeds `max_w`.
pub fn truncate_text(ui: &mut Ui, text: &str, style: &TextStyle, max_w: f32) -> String {
    let max_w = max_w.max(12.0);
    if ui.layout_text(text, style).size.x <= max_w {
        return text.to_string();
    }
    let chars: Vec<char> = text.chars().collect();
    let mut lo = 0usize;
    let mut hi = chars.len();
    while lo < hi {
        let mid = (lo + hi).div_ceil(2);
        let mut cand: String = chars[..mid].iter().collect();
        cand.push('…');
        if ui.layout_text(&cand, style).size.x <= max_w {
            lo = mid;
        } else {
            hi = mid - 1;
        }
    }
    if lo == 0 {
        return "…".into();
    }
    let mut out: String = chars[..lo].iter().collect();
    while out.ends_with(' ') || out.ends_with('·') || out.ends_with('(') {
        out.pop();
    }
    out.push('…');
    out
}

/// Paints single-line text at top-left snapped to integer pixels for crisp HD rendering.
pub fn label_styled(ui: &mut Ui, text: &str, size: f32, weight: Weight, color: Color) -> Rect {
    let st = TextStyle::new(size).weight(crisp_weight(weight));
    let layout = ui.layout_text(text, &st);
    let r = ui.allocate(layout.size);
    ui.painter().text(vec2(r.min.x.round(), r.min.y.round()), &layout, color);
    r
}

/// Paints wrapped text constrained to the available width, pixel-snapped for crisp HD legibility.
pub fn label_wrapped(ui: &mut Ui, text: &str, size: f32, weight: Weight, color: Color) -> Rect {
    let w = ui.available_width().max(40.0);
    let st = TextStyle::new(size).weight(crisp_weight(weight)).wrap(w);
    let layout = ui.layout_text(text, &st);
    let r = ui.allocate(vec2(w, layout.size.y));
    ui.painter().text(vec2(r.min.x.round(), r.min.y.round()), &layout, color);
    r
}

/// Moves a float smoothly on a spring, seeding directly at `target` on first frame
/// so sliding pills never fly in from 0 on initial mount.
pub fn animate_seeded(ctx: &mut Context, id: Id, target: f32, tuning: Tuning) -> f32 {
    if ctx.try_get::<Spring>(id).is_none() {
        ctx.set(id, Spring::new(target));
        return target;
    }
    ctx.animate(id, target, tuning)
}

/// Paints a crisp clickable button with smooth spring hover and tactile press feedback.
pub fn deck_button(
    ui: &mut Ui,
    pal: Palette,
    label: &str,
    variant: BtnVariant,
    width: Option<f32>,
    height: f32,
    icon: Option<Icon>,
) -> Response {
    let st = TextStyle::new(12.5).weight(Weight::Semibold);
    let icon_w = if icon.is_some() { 18.0 } else { 0.0 };
    let shown = match width {
        Some(fixed_w) if !label.is_empty() => truncate_text(ui, label, &st, (fixed_w - icon_w - 14.0).max(16.0)),
        _ => label.to_string(),
    };
    let layout = ui.layout_text(&shown, &st);
    let w = width.unwrap_or_else(|| (layout.size.x + icon_w + 24.0).max(64.0));
    let r = ui.allocate_response(vec2(w, height), Sense::Click);
    ui.focusable(r.id);

    if r.hovered {
        ui.ctx.cursor = Cursor::Pointer;
    }

    let hov = ui.ctx.animate_bool(r.id.with("hov"), r.hovered, Tuning::new(0.16, 1.0));
    let prs = ui.ctx.animate_bool(r.id.with("prs"), r.held, Tuning::new(0.13, 1.0));

    let (base_bg, border, fg) = match variant {
        BtnVariant::Primary => (pal.accent, None, pal.accent_ink),
        BtnVariant::Secondary => (pal.raised, Some(pal.border), pal.text),
        BtnVariant::Success => (pal.success_bg, Some(pal.success_border), pal.success),
        BtnVariant::Danger => (pal.danger_bg, Some(pal.danger), pal.danger),
        BtnVariant::DangerSoft => (pal.danger_bg, Some(pal.danger_border), pal.danger),
        BtnVariant::Ghost => (pal.card, Some(pal.border), pal.muted),
    };

    let hover_bg = match variant {
        BtnVariant::Primary => pal.accent.fade(0.88),
        _ => base_bg.lerp(pal.text, 0.07),
    };
    let bg = base_bg.lerp(hover_bg, hov).fade(1.0 - prs * 0.14);
    let draw_rect = r.rect.shrink(prs * 0.9);
    let border_col = border.map(|bc| bc.lerp(pal.border_strong, hov * 0.8));

    let corner = Corner::Radius(9.0);
    let mut p = ui.painter();
    p.fill(draw_rect, corner, bg);
    if let Some(bc) = border_col {
        p.stroke(draw_rect, corner, 1.0, bc);
    }
    if let Some(ic) = icon {
        if label.is_empty() {
            p.icon(draw_rect.center(), 14.0, ic, fg);
        } else {
            let total = 14.0 + 6.0 + layout.size.x;
            let x0 = draw_rect.center().x - total * 0.5;
            p.icon(vec2(x0 + 7.0, draw_rect.center().y), 14.0, ic, fg);
            p.text(vec2(x0 + 20.0, draw_rect.center().y - layout.size.y * 0.5), &layout, fg);
        }
    } else {
        p.text_centered(draw_rect, &layout, fg, 1.0);
    }
    r
}

/// Hold-to-confirm state machine (1.2s hold for Stop Semua, cancels safely on early release).
#[derive(Clone, Copy, Debug, Default)]
pub struct HoldState {
    pub elapsed: f32,
    pub fired: bool,
}

impl HoldState {
    pub const DURATION_SEC: f32 = 1.2;

    /// Advances the hold progress by `dt`. Returns `true` on the exact tick confirmation triggers.
    pub fn step(&mut self, held: bool, dt: f32) -> bool {
        if held {
            if !self.fired {
                self.elapsed = (self.elapsed + dt.max(0.0)).min(Self::DURATION_SEC);
                if self.elapsed >= Self::DURATION_SEC {
                    self.fired = true;
                    return true;
                }
            }
        } else {
            self.elapsed = 0.0;
            self.fired = false;
        }
        false
    }

    pub fn progress(&self) -> f32 {
        (self.elapsed / Self::DURATION_SEC).clamp(0.0, 1.0)
    }
}

/// Danger HoldButton ("Stop All" / "Stop Semua" — hold 1.2s with red fill progress).
pub fn hold_stop_button(
    ui: &mut Ui,
    pal: Palette,
    lang: idledeck_core::config::Language,
    state: &mut HoldState,
    width: f32,
    height: f32,
) -> bool {
    let r = ui.allocate_response(vec2(width, height), Sense::Drag);
    ui.focusable(r.id);
    if r.hovered {
        ui.ctx.cursor = Cursor::Pointer;
    }

    let dt = ui.ctx.dt.min(0.1);
    let confirmed = state.step(r.held, dt);
    if r.held && !state.fired {
        ui.ctx.request_repaint();
    }

    let frac = state.progress();
    let label = if r.held && !state.fired {
        crate::i18n::tr(lang, "Hold 1.2s...", "Tahan 1.2d...")
    } else {
        crate::i18n::tr(lang, "Stop All", "Stop Semua")
    };
    let st = TextStyle::new(12.0).weight(Weight::Semibold);
    let layout = ui.layout_text(label, &st);

    let corner = Corner::Radius(9.0);
    let mut p = ui.painter();
    p.fill(r.rect, corner, pal.danger_bg);
    if frac > 0.005 {
        let fill_w = (r.rect.width() * frac).max(6.0);
        let fill_rect = Rect::from_min_size(r.rect.min, vec2(fill_w, r.rect.height()));
        p.fill(fill_rect, corner, pal.danger);
    }
    p.stroke(r.rect, corner, 1.0, pal.danger);
    let txt_col = if frac > 0.45 { Color::WHITE } else { pal.danger };
    p.text_centered(r.rect, &layout, txt_col, 1.0);
    confirmed
}

/// Clean text-only segmented switcher with smooth sliding spring active thumb.
pub fn segmented_row(
    ui: &mut Ui,
    pal: Palette,
    options: &[&str],
    selected: usize,
    total_width: f32,
    height: f32,
) -> Option<usize> {
    let track = ui.allocate(vec2(total_width, height));
    let track_id = ui.next_id();
    ui.painter().fill(track, Corner::Radius(10.0), pal.input);
    ui.painter().stroke(track, Corner::Radius(10.0), 1.0, pal.border);

    let n = options.len().max(1);
    let pad = 4.0;
    let gap = 4.0;
    let item_w = ((total_width - pad * 2.0 - gap * (n as f32 - 1.0)) / n as f32).max(24.0);
    let item_h = (height - pad * 2.0).max(20.0);

    if selected < n {
        let target_x = track.min.x + pad + selected as f32 * (item_w + gap);
        let anim_x = animate_seeded(ui.ctx, track_id.with("seg_x"), target_x, Tuning::new(0.24, 0.88));
        let thumb_r = Rect::from_min_size(vec2(anim_x, track.min.y + pad), vec2(item_w, item_h));
        ui.painter().fill(thumb_r, Corner::Radius(7.0), pal.accent);
    }

    let mut picked = None;
    for (i, lbl) in options.iter().enumerate() {
        let r = Rect::from_min_size(
            vec2(track.min.x + pad + i as f32 * (item_w + gap), track.min.y + pad),
            vec2(item_w, item_h),
        );
        let id = track_id.with(i);
        let resp = ui.interact(id, r, Sense::Click);
        if resp.hovered {
            ui.ctx.cursor = Cursor::Pointer;
        }
        if resp.clicked {
            picked = Some(i);
        }
        let active = i == selected;
        let hov = ui.ctx.animate_bool(id.with("hov"), resp.hovered && !active, Tuning::new(0.16, 1.0));
        let st = TextStyle::new(12.0).weight(if active { Weight::Bold } else { Weight::Medium });
        let shown = truncate_text(ui, lbl, &st, (item_w - 8.0).max(16.0));
        let layout = ui.layout_text(&shown, &st);
        let mut p = ui.painter();
        if hov > 0.01 && !active {
            p.fill(r, Corner::Radius(7.0), pal.raised.fade(0.65 * hov));
        }
        p.text_centered(
            r,
            &layout,
            if active { pal.accent_ink } else { pal.muted.lerp(pal.text, hov * 0.5) },
            1.0,
        );
    }
    picked
}

/// Paints a bordered matte container card that automatically measures its exact content
/// height so inner buttons, toggles, and captions never spill outside the border.
pub fn matte_card(ui: &mut Ui, pal: Palette, width: f32, radius: f32, f: impl FnOnce(&mut Ui)) {
    let id = ui.next_id();
    let h_key = id.with("card_h");
    let pad = 18.0;
    let prev_h = ui.ctx.try_get::<f32>(h_key).unwrap_or(120.0);
    let start = ui.next_pos();
    let rect = Rect::from_min_size(start, vec2(width, prev_h));
    ui.painter().fill(rect, Corner::Radius(radius), pal.card);
    ui.painter().stroke(rect, Corner::Radius(radius), 1.0, pal.border);

    let inner = Rect::from_min_size(
        start + vec2(pad, pad),
        vec2((width - pad * 2.0).max(20.0), 1.0e5),
    );
    let (_, used) = ui.in_rect_sized(id, inner, f);
    let needed_h = (used.y + pad * 2.0).max(56.0);
    if (needed_h - prev_h).abs() > 0.5 {
        ui.ctx.set(h_key, needed_h);
        ui.ctx.request_relayout();
    }
    ui.allocate(vec2(width, needed_h));
}

/// Top-aligned 2-column layout (unlike `Ui::horizontal`, both columns always start at the exact same top Y).
pub fn two_columns_top<T>(
    ui: &mut Ui,
    state: &mut T,
    total_w: f32,
    left_frac: f32,
    gap: f32,
    left_fn: impl FnOnce(&mut Ui, &mut T, f32),
    right_fn: impl FnOnce(&mut Ui, &mut T, f32),
) {
    let id = ui.next_id();
    let left_w = ((total_w - gap) * left_frac).floor().max(240.0);
    let right_w = (total_w - gap - left_w).floor().max(240.0);
    let start = ui.next_pos();

    let (_, used_l) = ui.in_rect_sized(
        id.with("col_l"),
        Rect::from_min_size(start, vec2(left_w, 1.0e5)),
        |ui| left_fn(ui, state, left_w),
    );
    let (_, used_r) = ui.in_rect_sized(
        id.with("col_r"),
        Rect::from_min_size(start + vec2(left_w + gap, 0.0), vec2(right_w, 1.0e5)),
        |ui| right_fn(ui, state, right_w),
    );
    ui.allocate(vec2(total_w, used_l.y.max(used_r.y)));
}

/// Paints a crisp status dot (only for real live/offline state, zero glow or pulse).
pub fn paint_dot(p: &mut Painter<'_>, center: Vec2, radius: f32, color: Color) {
    let r = Rect::from_center_size(center, Vec2::splat(radius * 2.0));
    p.fill(r, Corner::Capsule, color);
}

/// Computes responsive Live Grid column count for a given available width and tile size (`Small`, `Medium`, `Large`).
pub fn grid_columns(width: f32, size: idledeck_core::config::TileSize, count: usize) -> usize {
    use idledeck_core::config::TileSize;
    match size {
        TileSize::Small => {
            if count >= 5 && width >= 1040.0 {
                5
            } else if count >= 4 && width >= 860.0 {
                4
            } else if width >= 660.0 {
                3
            } else if width >= 440.0 {
                2
            } else {
                1
            }
        }
        TileSize::Medium => {
            if count > 4 && width >= 940.0 {
                3
            } else if width >= 600.0 {
                2
            } else {
                1
            }
        }
        TileSize::Large => {
            if width >= 720.0 { 2 } else { 1 }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn hold_button_cancels_early_and_fires_at_1200ms() {
        let mut h = HoldState::default();
        assert!(!h.step(true, 0.5));
        assert!(h.progress() > 0.4 && h.progress() < 0.5);
        // Release early resets progress
        assert!(!h.step(false, 0.016));
        assert_eq!(h.progress(), 0.0);

        // Hold continuously to completion
        assert!(!h.step(true, 0.6));
        assert!(!h.step(true, 0.5));
        assert!(h.step(true, 0.15));
        // Does not double-fire while still held
        assert!(!h.step(true, 0.2));
    }

    #[test]
    fn responsive_grid_columns_scale_cleanly() {
        use idledeck_core::config::TileSize;
        assert_eq!(grid_columns(1120.0, TileSize::Small, 5), 5);
        assert_eq!(grid_columns(1020.0, TileSize::Medium, 5), 3);
        assert_eq!(grid_columns(760.0, TileSize::Medium, 5), 2);
        assert_eq!(grid_columns(500.0, TileSize::Medium, 5), 1);
        assert_eq!(grid_columns(1020.0, TileSize::Large, 5), 2);
    }
}
