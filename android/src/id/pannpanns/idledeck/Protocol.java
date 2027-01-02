package id.pannpanns.idledeck;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class Protocol {
    public static final String TOKEN = "id.pannpanns.idledeck.engine.v1";
    public static final int SERVICE_VERSION = 112;
    public static final int MAX_SLOTS = 12;
    public static final int PHONE_SCREEN_SLOT_ID = -100;
    public static final int TRANSACTION_TOUCH = 3;
    public static final int TRANSACTION_SURFACE = 4;
    public static final int TRANSACTION_CAPTURE_FRAME = 5;
    public static final int TRANSACTION_TOUCH_UV = 6;
    public static final int TRANSACTION_SWIPE_UV = 7;
    public static final int OP_FIT = 35;

    public static final int OP_STATUS = 0;
    public static final int OP_SHOW = 1;
    public static final int OP_HIDE = 2;
    public static final int OP_HIDE_ALL = 3;
    public static final int OP_RELEASE_ALL = 4;
    public static final int OP_STOP = 5;
    public static final int OP_STOP_ALL = 6;
    public static final int OP_TRIM_ONE = 7;
    public static final int OP_TRIM_ALL = 8;
    public static final int OP_SET_TRIM_INTERVAL = 9;
    public static final int OP_BATCH_LAUNCH = 10;
    public static final int OP_SET_VD_PROFILE = 11;
    public static final int OP_TOGGLE_OVERLAY = 12;
    public static final int OP_SET_WATCHDOG = 13;
    public static final int OP_QUICK_SWITCH = 14;
    public static final int OP_SET_OVERLAY_PRESET = 15;
    public static final int OP_SET_ANTI_AFK = 16;
    public static final int OP_ANTI_AFK_NOW = 17;
    public static final int OP_SET_WEBHOOK = 18;
    public static final int OP_WEBHOOK_TEST = 19;
    public static final int OP_CREATE_SLOT = 20;
    public static final int OP_STOP_USER = 21;
    public static final int OP_REMOVE_SLOT = 22;
    public static final int OP_SET_FPS_CAP = 23;
    public static final int OP_RESTORE_CONFIG = 24;
    public static final int OP_FINISH_AFK = 25;
    public static final int OP_FLOAT_SLOT = 26;
    public static final int OP_SEND_INPUT = 27;
    public static final int OP_SET_AUTO_DOCK = 28;
    public static final int OP_AUTO_DOCK_NOW = 29;
    public static final int OP_SPLIT_LAUNCH = 30;
    public static final int OP_TRIO_LAUNCH = 31;
    public static final int OP_DUO_FLOAT_LAUNCH = 32;
    public static final int OP_SET_CUSTOM_PKGS = 33;
    public static final int OP_LIST_INSTALLED_PKGS = 34;

    public static final int OP_SESSION_SETTINGS = 37;
    public static final int OP_JOIN_SLOT = 36;
    public static final int OP_SET_ALIASES = 38;
    public static final int OP_APL_ACTION = 39;
    static final String[] SESSION_NAMES = {"Tablet 640×360", "Hemat 480×270", "Tajam 1280×720"};
    static final int[] SHORT = {360,270,720}, LONG = {640,480,1280}, DENSITY = {96,72,192};
    public static final int VD_COMPACT = 0;
    // Portrait backing buffer rotated 90 degrees on the virtual display only.
    public static final int[] VD_WIDTH = {360};
    public static final int[] VD_HEIGHT = {640};
    public static final int[] VD_DPI = {96};
    public static final String[] VD_SHORT_LABELS = {"Tablet 640×360 · 96 DPI"};

    public static final int OVERLAY_SMALL = 0;
    public static final int OVERLAY_MEDIUM = 1;
    public static final int OVERLAY_LANDSCAPE = 2;

    public static final String[] OVERLAY_SPECS = {"540x960/200", "720x1280/240", "960x540/200"};
    public static final String[] OVERLAY_LABELS = {"Sedang 540", "Besar 720", "Land 960"};

    public static final int AFK_MODE_JUMP = 0;
    public static final int AFK_MODE_TAP = 1;

    private static final Pattern GAMES_URL_PATTERN =
            Pattern.compile("https?://(?:www\\.|web\\.|m\\.)?roblox\\.com/games/(\\d+)(?:[/?#].*)?", Pattern.CASE_INSENSITIVE);
    private static final Pattern LINK_CODE_PATTERN =
            Pattern.compile("[?&]privateServerLinkCode=([A-Za-z0-9_-]+)", Pattern.CASE_INSENSITIVE);

    private Protocol() {}

    public static int clampVdProfile(int p) {
        if (p < 0) return 0;
        if (p >= VD_WIDTH.length) return VD_WIDTH.length - 1;
        return p;
    }

    public static int clampOverlayPreset(int p) {
        if (p < 0) return 0;
        if (p >= OVERLAY_SPECS.length) return OVERLAY_SPECS.length - 1;
        return p;
    }

    public static String normalizeJoinUri(String raw) {
        if (raw == null) return "";
        String s = raw.trim().replaceAll("[\\r\\n\\t]+", "");
        if (s.isEmpty()) return "";

        if (s.matches("\\d{4,20}")) {
            return "roblox://experiences/start?placeId=" + s;
        }
        if (s.regionMatches(true, 0, "roblox://", 0, 9)) {
            return s;
        }
        Matcher m = GAMES_URL_PATTERN.matcher(s);
        if (m.matches()) {
            String placeId = m.group(1);
            Matcher code = LINK_CODE_PATTERN.matcher(s);
            if (code.find()) {
                return "roblox://experiences/start?placeId=" + placeId + "&linkCode=" + code.group(1);
            }
            return "roblox://experiences/start?placeId=" + placeId;
        }
        if (s.regionMatches(true, 0, "https://", 0, 8) || s.regionMatches(true, 0, "http://", 0, 7)) {
            return s;
        }
        return "";
    }
}
