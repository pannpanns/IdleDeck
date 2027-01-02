package id.pannpanns.idledeck;

public final class ThemePalette {
    public final String id;
    public final String label;
    public final int surface;
    public final int card;
    public final int cardAlt;
    public final int border;
    public final int textPrimary;
    public final int textMuted;
    public final int accent;
    public final int accentText;
    public final int secondary;
    public final int secondaryText;
    public final int danger;
    public final int dangerBg;
    public final int success;
    public final int successBg;
    public final int successBorder;
    public final boolean isLight;

    private ThemePalette(
            String id, String label,
            int surface, int card, int cardAlt, int border,
            int textPrimary, int textMuted,
            int accent, int accentText,
            int secondary, int secondaryText,
            int danger, int dangerBg,
            int success, int successBg, int successBorder,
            boolean isLight) {
        this.id = id;
        this.label = label;
        this.surface = surface;
        this.card = card;
        this.cardAlt = cardAlt;
        this.border = border;
        this.textPrimary = textPrimary;
        this.textMuted = textMuted;
        this.accent = accent;
        this.accentText = accentText;
        this.secondary = secondary;
        this.secondaryText = secondaryText;
        this.danger = danger;
        this.dangerBg = dangerBg;
        this.success = success;
        this.successBg = successBg;
        this.successBorder = successBorder;
        this.isLight = isLight;
    }

    public static final ThemePalette MODERN_BLACK = new ThemePalette(
            "modern_black", "Modern Black",
            0xFF09090B, 0xFF0E0E11, 0xFF17171B, 0xFF222228,
            0xFFF4F4F5, 0xFFA1A1AA,
            0xFFF4F4F5, 0xFF09090B,
            0xFF17171B, 0xFFF4F4F5,
            0xFFE43F49, 0xFF261114,
            0xFF4ADE80, 0xFF102116, 0xFF1F422B, false);

    public static final ThemePalette TRUE_BLACK = new ThemePalette(
            "true_black", "True Black OLED",
            0xFF000000, 0xFF0A0A0C, 0xFF141417, 0xFF1F1F24,
            0xFFFFFFFF, 0xFF9CA3AF,
            0xFFFFFFFF, 0xFF000000,
            0xFF141417, 0xFFFFFFFF,
            0xFFF04D57, 0xFF220D10,
            0xFF4ADE80, 0xFF0B1B12, 0xFF183A26, false);

    public static final ThemePalette GRAPHITE_SLATE = new ThemePalette(
            "graphite_slate", "Graphite Slate",
            0xFF111318, 0xFF181C24, 0xFF212733, 0xFF2C3444,
            0xFFF1F5F9, 0xFF94A3B8,
            0xFF38BDF8, 0xFF061A26,
            0xFF212733, 0xFFF1F5F9,
            0xFFFB7185, 0xFF2C131A,
            0xFF34D399, 0xFF0D241E, 0xFF1B4A3D, false);

    public static final ThemePalette FOREST_MOSS = new ThemePalette(
            "forest_moss", "Forest Moss",
            0xFF0B110E, 0xFF121D17, 0xFF1A2921, 0xFF263B30,
            0xFFECFDF5, 0xFF8FB3A0,
            0xFF34D399, 0xFF052117,
            0xFF1A2921, 0xFFECFDF5,
            0xFFF87171, 0xFF2A1214,
            0xFF4ADE80, 0xFF0E2418, 0xFF1E4B32, false);

    public static final ThemePalette PAPER_LIGHT = new ThemePalette(
            "paper_light", "Paper Light",
            0xFFF4F6F8, 0xFFFFFFFF, 0xFFF1F5F9, 0xFFD9E2EC,
            0xFF0F172A, 0xFF475569,
            0xFF0F172A, 0xFFFFFFFF,
            0xFFF1F5F9, 0xFF0F172A,
            0xFFDC2626, 0xFFFEF2F2,
            0xFF059669, 0xFFECFDF5, 0xFFA7F3D0, true);

    public static final ThemePalette[] ALL = {
            MODERN_BLACK, TRUE_BLACK, GRAPHITE_SLATE, FOREST_MOSS, PAPER_LIGHT
    };

    public static ThemePalette byId(String id) {
        if (id != null) {
            if ("paper".equals(id)) return PAPER_LIGHT;
            if ("ocean".equals(id) || "midnight".equals(id)) return GRAPHITE_SLATE;
            if ("terminal".equals(id)) return FOREST_MOSS;
            for (ThemePalette t : ALL) {
                if (t.id.equals(id)) return t;
            }
        }
        return MODERN_BLACK;
    }
}
