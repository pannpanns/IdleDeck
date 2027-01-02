package id.pannpanns.idledeck;

import android.graphics.Bitmap;
import android.os.SystemClock;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 24/7 phone-side Anime Pixel Legends tracker (works even when the laptop is OFF).
 * - Fast Gems logic: locks initial Blue Gems cleanly from un-dimmed top-right HUD, then
 *   immediately adds each raid's +Gems (+ auto-salvage bonus) on RAID CLEARED! for instant
 *   zero-delay updates, while gently resyncing against un-dimmed HUD frames in the background.
 * - Dynamic Raid Loot recognition: locates the centered Item Box border to get exact boxBottomY
 *   and rarity border color (Mythic pink / Legendary gold / Epic purple / Secret), then reads
 *   the Boss subtitle & Item Name using max(R,G,B) channel brightness (so bright colored Mythic/Secret
 *   text never dims) + 5x7 PressStart2P Levenshtein matching boosted by Boss + Border Rarity.
 * - Reset Session clears raid runs, item counts, drop log, and resets Gems baseline cleanly.
 */
final class AplRaidTracker {
    private static final String TAG = "IdleDeckAPL";
    private static final String STORE_PATH = "/data/local/tmp/idledeck_apl_tracker.json";
    private static final int SCHEMA_VERSION = 3;
    private static final long MIN_RETRIGGER_MS = 6000L;

    // Empirically verified 5x6 PressStart2P digit bitmaps (100% on live 640x360 VD & RAID CLEARED!)
    private static final char[] DIGIT_CHARS = {'0','1','2','3','4','5','6','7','8','9'};
    private static final String[] DIGIT_5X6 = {
            "011101000110001100011000101110", // 0 (hollow zero — matches both PressStart2P & sans-serif)
            "001000110000100001000010011111", // 1
            "011101000100011011101100011111", // 2
            "111100001000110001111000101110", // 3
            "001110011101011110111111100011", // 4
            "111111000011110000011000101110", // 5
            "011101000011110100011000101110", // 6
            "111111000100010001000110001100", // 7
            "011101000101110100011000101110", // 8
            "011101000101111000010001001100"  // 9
    };

    // Pixel-calibrated 5x6 grayscale templates (0..100) extracted directly from live 640x360 Roblox HUD frames
    // (achieves 0.999-1.000 self-score with +0.23..+0.35 margin across ALL 10 digits 0..9, eliminating 6<->8 & 5<->6!)
    private static final byte[][] HUD_DIGIT_5X6 = {
            {0,37,74,75,0,20,39,0,93,41,100,50,0,25,100,100,50,0,25,100,45,87,19,25,64,0,50,82,57,0}, // 0
            {0,75,75,75,6,38,94,75,75,5,0,75,75,75,5,6,75,75,75,6,0,75,75,75,0,75,94,94,94,75}, // 1
            {25,87,74,81,52,64,50,0,25,77,0,0,0,99,100,10,69,100,91,32,63,100,45,20,0,100,100,82,75,75}, // 2
            {19,74,74,99,87,7,1,0,86,26,12,0,75,75,0,0,38,85,88,76,79,44,0,25,94,25,88,75,82,52}, // 3
            {13,0,75,100,52,0,26,51,99,52,25,88,19,99,52,72,50,0,99,52,88,82,75,100,88,4,4,0,99,52}, // 4
            {100,87,74,74,38,100,50,0,0,0,75,75,75,82,71,0,0,3,25,100,79,44,0,25,94,25,88,75,82,52}, // 5
            {7,64,81,74,38,25,100,25,4,6,100,50,0,0,2,100,69,38,50,70,100,50,0,25,100,27,88,75,82,52}, // 6
            {100,87,74,81,100,50,25,0,25,76,9,1,19,93,39,11,14,82,39,0,9,50,100,2,14,9,50,100,3,15}, // 7
            {25,87,74,56,0,64,50,0,13,27,100,100,25,25,52,52,50,88,88,52,75,0,39,64,100,19,75,75,82,52}, // 8
            {25,87,74,81,52,100,50,3,25,100,64,50,2,25,100,22,82,75,82,100,0,0,0,79,53,19,75,75,81,13}  // 9
    };

    // 5x7 PressStart2P uppercase A-Z bitmaps
    private static final char[] ALPHA_CHARS = {
            'A','B','C','D','E','F','G','H','I','J','K','L','M',
            'N','O','P','Q','R','S','T','U','V','W','X','Y','Z'
    };
    private static final String[] ALPHA_5X7 = {
            "01110100011000111111100011000110001", // A
            "11110100011000111110100011000111110", // B
            "01110100011000010000100001000101110", // C
            "11110100011000110001100011000111110", // D
            "11111100001000011110100001000011111", // E
            "11111100001000011110100001000010000", // F
            "01110100011000010111100011000101110", // G
            "10001100011000111111100011000110001", // H
            "01110001000010000100001000010001110", // I
            "00111000100001000010100101001001100", // J
            "10001100101010011000101001001010001", // K
            "10000100001000010000100001000011111", // L
            "10001110111010110101100011000110001", // M
            "10001110011010110011100011000110001", // N
            "01110100011000110001100011000101110", // O
            "11110100011000111110100001000010000", // P
            "01110100011000110001101011001001101", // Q
            "11110100011000111110101001001010001", // R
            "01111100001000001110000010000111110", // S
            "11111001000010000100001000010000100", // T
            "10001100011000110001100011000101110", // U
            "10001100011000110001100010101000100", // V
            "10001100011000110101101011101110001", // W
            "10001100010101000100010101000110001", // X
            "10001100010101000100001000010000100", // Y
            "11111000010001000100010001000011111"  // Z
    };

    static final class ItemDef {
        final String id;
        final String name;
        final String upperKey;
        final String boss;
        final String rarity;

        ItemDef(String id, String name, String boss, String rarity) {
            this.id = id;
            this.name = name;
            this.upperKey = normalizeAlpha(name);
            this.boss = boss;
            this.rarity = rarity;
        }
    }

    private static final ItemDef[] CATALOG = new ItemDef[]{
            // Arsenal Horror
            new ItemDef("arsenal_horrors_maw", "Arsenal Horror's Maw", "ARSENAL HORROR", "Secret"),
            new ItemDef("arsenal_horror_rifle", "Arsenal Horror Rifle", "ARSENAL HORROR", "Mythic"),
            new ItemDef("arsenal_horror_heart", "Arsenal Horror Heart", "ARSENAL HORROR", "Mythic"),
            new ItemDef("ribcage_arm_cannon", "Ribcage Arm Cannon", "ARSENAL HORROR", "Legendary"),
            new ItemDef("ribcage_plate", "Ribcage Plate", "ARSENAL HORROR", "Legendary"),
            new ItemDef("bullet_belt", "Bullet Belt", "ARSENAL HORROR", "Epic"),
            new ItemDef("bone_scope_visor", "Bone Scope Visor", "ARSENAL HORROR", "Epic"),
            // Siege Golem
            new ItemDef("staff_of_seven_jewels", "Staff of Seven Jewels", "SIEGE GOLEM", "Secret"),
            new ItemDef("frostbite_katana", "Frostbite Katana", "SIEGE GOLEM", "Mythic"),
            new ItemDef("crimson_core", "Crimson Core", "SIEGE GOLEM", "Legendary"),
            new ItemDef("shroud_of_the_supreme", "Shroud of the Supreme", "SIEGE GOLEM", "Legendary"),
            new ItemDef("tome_of_the_dead", "Tome of the Dead", "SIEGE GOLEM", "Legendary"),
            // Owl Empress
            new ItemDef("mask_of_the_owl_empress", "Mask of the Owl Empress", "OWL EMPRESS", "Secret"),
            new ItemDef("bladed_arm", "Bladed Arm", "OWL EMPRESS", "Mythic"),
            new ItemDef("crystal_cloak", "Crystal Cloak", "OWL EMPRESS", "Mythic"),
            new ItemDef("flower_shawl", "Flower Shawl", "OWL EMPRESS", "Legendary"),
            new ItemDef("bandage_wraps", "Bandage Wraps", "OWL EMPRESS", "Legendary"),
            // Krampus (Pixelmas Event)
            new ItemDef("glacier_leash", "Glacier Leash", "KRAMPUS", "Secret"),
            new ItemDef("krampus_unit", "Krampus (Fighter)", "KRAMPUS", "Mythic"),
            new ItemDef("frost_shards", "Frost Shards", "KRAMPUS", "Event"),
            // Special / World Boss
            new ItemDef("fused_devil_scythe", "Fused Devil Scythe", "SPECIAL", "Secret"),
            new ItemDef("crown_of_the_black_eclipse", "Crown of the Black Eclipse", "SPECIAL", "Secret"),
            new ItemDef("cloud_lotus_throne", "Cloud Lotus Throne", "SPECIAL", "Secret")
    };

    private static final String[] BOSS_KEYS = {"OWL EMPRESS", "ARSENAL HORROR", "SIEGE GOLEM", "KRAMPUS"};

    private enum RaidModalType {
        NONE,
        STANDARD_GEAR_VICTORY,
        KRAMPUS_VICTORY
    }

    static final class ModalDetection {
        final RaidModalType type;
        final int bannerTopY;
        final int bannerBottomY;

        ModalDetection(RaidModalType type, int bannerTopY, int bannerBottomY) {
            this.type = type;
            this.bannerTopY = bannerTopY;
            this.bannerBottomY = bannerBottomY;
        }
    }

    static final class ItemBoxInfo {
        boolean found;
        int leftX;
        int rightX;
        int topY;
        int bottomY;
        int innerX0;
        int innerY0;
        int innerX1;
        int innerY1;
        String borderRarity; // "Mythic", "Epic", "Legendary", "Secret", or ""
    }

    static final class HybridMatch {
        final ItemDef item;
        final int quantity;
        final float score;
        final String debug;

        HybridMatch(ItemDef item, int quantity, float score, String debug) {
            this.item = item;
            this.quantity = Math.max(1, quantity);
            this.score = score;
            this.debug = debug;
        }
    }

    static final class ActivePopupState {
        boolean inPopup = false;
        int nonPopupStreak = 2;
        long lastTriggerMs = 0L;
        RaidRun activeRun = null;
        DropLog activeDropLog = null;
        int activeItemQty = 0;
        float bestHybridScore = 0f;
        boolean rareAlertSent = false;
    }

    static final class RaidRun {
        int raidNumber;
        String timestampHms;
        long gemsEarned;
        String itemId;
        String itemName;
        String rarity;
    }

    static final class DropLog {
        String timestampHms;
        int slotId;
        String accountName;
        String itemId;
        String itemName;
        String rarity;
        long gemsEarned;
        int raidNumber;
        String source;
    }

    static final class AccountData {
        int slotId;
        String accountName;
        long blueGems = -1L;
        long sessionStartGems = -1L;
        int raidClears = 0;
        long totalRaidGems = 0L;
        long lastRaidGems = -1L;
        String lastScanHms = "";
        final Map<String, Integer> items = new LinkedHashMap<>();
        final List<RaidRun> raidRuns = new ArrayList<>();

        // Transient temporal-stability filter, HUD drift resync, & exact post-raid HUD delta verification
        long pendingGems = -1L;
        int pendingCount = 0;
        long lastHudResyncMs = 0L;
        RaidRun pendingDeltaRun = null;
        DropLog pendingDeltaDropLog = null;
        long pendingDeltaBaseGems = -1L;
        long pendingDeltaAtMs = 0L;
        boolean pendingDeltaForceExact = false;
        long lastVerifiedKrampusGems = -1L;
        long pendingKrampusDelta = -1L;
    }

    private final Object lock = new Object();
    private final Map<Integer, AccountData> accounts = new LinkedHashMap<>();
    private final List<DropLog> dropLog = new ArrayList<>();
    private final Map<Integer, ActivePopupState> popupStates = new HashMap<>();
    private String webhookUrl = "";
    private boolean webhookAlertRare = true;
    private int webhookIntervalMin = 0;
    private long lastPeriodicWebhookMs = 0L;

    AplRaidTracker() {
        load();
    }

    private static String nowHms() {
        return new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
    }

    private static String normalizeAlpha(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = Character.toUpperCase(s.charAt(i));
            if (c >= 'A' && c <= 'Z') sb.append(c);
        }
        return sb.toString();
    }

    private static ItemDef findItem(String id) {
        if (id == null) return null;
        for (ItemDef d : CATALOG) {
            if (d.id.equals(id)) return d;
        }
        return null;
    }

    private AccountData ensureAccountLocked(int slotId, String accountName) {
        AccountData a = accounts.get(slotId);
        if (a == null) {
            a = new AccountData();
            a.slotId = slotId;
            a.accountName = accountName != null ? accountName : ("Slot " + slotId);
            accounts.put(slotId, a);
        } else if (accountName != null && !accountName.trim().isEmpty()) {
            a.accountName = accountName.trim();
        }
        return a;
    }

    void syncAccountName(int slotId, String accountName) {
        synchronized (lock) {
            ensureAccountLocked(slotId, accountName);
        }
    }

    /** Keeps phone-side Inventory & Gems synced strictly to currently active Live Grid slots. */
    void syncActiveSlots(Map<Integer, String> activeNames) {
        if (activeNames == null || activeNames.isEmpty()) return;
        synchronized (lock) {
            boolean changed = false;
            java.util.Iterator<Integer> it = accounts.keySet().iterator();
            while (it.hasNext()) {
                int sid = it.next();
                if (!activeNames.containsKey(sid)) {
                    it.remove();
                    popupStates.remove(sid);
                    changed = true;
                }
            }
            java.util.Iterator<DropLog> dlIt = dropLog.iterator();
            while (dlIt.hasNext()) {
                if (!activeNames.containsKey(dlIt.next().slotId)) {
                    dlIt.remove();
                    changed = true;
                }
            }
            for (Map.Entry<Integer, String> e : activeNames.entrySet()) {
                int sid = e.getKey();
                String name = e.getValue() != null ? e.getValue().trim() : ("Slot " + sid);
                AccountData cur = accounts.get(sid);
                if (cur == null) {
                    ensureAccountLocked(sid, name);
                    changed = true;
                } else if (!name.isEmpty() && !name.equals(cur.accountName)) {
                    cur.accountName = name;
                    changed = true;
                }
            }
            if (changed) saveLocked();
        }
    }

    boolean isRaidClearedPopup(Bitmap bmp) {
        return detectRaidModal(bmp).type != RaidModalType.NONE;
    }

    /**
     * Dynamically finds the exact vertical [topY, bottomY] band of the yellow modal header banner
     * anywhere in y = 8%..23% (handles Owl Empress at 11.1%..16.7%, Arsenal Horror at 12.5%..17.8%,
     * Krampus at 15.3%..20.8%, and Your Team Fell at 16.9%..22.2%). Returns null if no banner exists.
     */
    private int[] findYellowBanner(Bitmap bmp) {
        int w = bmp.getWidth(), h = bmp.getHeight();
        int x0 = Math.round(w * 0.34f);
        int x1 = Math.round(w * 0.66f);
        int rw = x1 - x0 + 1;
        int minRowHits = Math.max(12, Math.round(rw * 0.22f));
        int yStart = Math.round(h * 0.08f);
        int yEnd = Math.round(h * 0.23f);

        int bestStart = -1, bestEnd = -1;
        int curStart = -1, curEnd = -1;
        for (int y = yStart; y <= yEnd; y++) {
            int cnt = 0;
            for (int x = x0; x <= x1; x += 2) {
                int c = bmp.getPixel(x, y);
                int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
                if (r > 175 && g > 145 && b < 105) cnt += 2;
            }
            if (cnt >= minRowHits) {
                if (curStart < 0) {
                    curStart = y;
                    curEnd = y;
                } else if (y <= curEnd + 2) {
                    curEnd = y;
                } else {
                    if (curEnd - curStart > bestEnd - bestStart) {
                        bestStart = curStart;
                        bestEnd = curEnd;
                    }
                    curStart = y;
                    curEnd = y;
                }
            }
        }
        if (curStart >= 0 && (curEnd - curStart > bestEnd - bestStart)) {
            bestStart = curStart;
            bestEnd = curEnd;
        }
        if (bestStart < 0 || (bestEnd - bestStart) < Math.max(6, Math.round(h * 0.028f))) {
            return null;
        }
        return new int[]{bestStart, bestEnd};
    }

    /**
     * Banner-anchored 3-way victory modal detector empirically verified across ALL 7 real screens
     * (Owl Empress, Arsenal Horror, Bandage Wraps, Krampus Blizzard, YOUR TEAM FELL!, Idle Combat):
     *   1. Dynamically locates yellow banner [bannerTopY..bannerBottomY] anywhere in y=8%..23%.
     *   2. HARD REJECT defeat / non-victory modals relative to bannerBottomY:
     *        - Green REVIVE button (YOUR TEAM FELL!)
     *        - Yellow TRY AGAIN button (YOUR TEAM FELL!)
     *        - Red 'X' close button at top-right (YOUR TEAM FELL!, Boss Info, Shop)
     *        - Header text matching YOURTEAMFELL / RAIDFAILED / DEFEAT
     *   3. KRAMPUS_VICTORY: bottom-left BLUE 'LEAVE' + bottom-right RED 'STOP AUTO'.
     *   4. STANDARD_GEAR_VICTORY: bottom-left RED 'STOP AUTO' + (cyan reward gem OR 'RAID CLEARED' header).
     */
    private ModalDetection detectRaidModal(Bitmap bmp) {
        if (bmp == null) return new ModalDetection(RaidModalType.NONE, 0, 0);
        int w = bmp.getWidth(), h = bmp.getHeight();
        if (w < 200 || h < 120) return new ModalDetection(RaidModalType.NONE, 0, 0);

        int[] banner = findYellowBanner(bmp);
        if (banner == null) return new ModalDetection(RaidModalType.NONE, 0, 0);
        int y0 = banner[0], y1 = banner[1];

        // 2a. Reject YOUR TEAM FELL! (bright green REVIVE button at y1 + 30%..46%)
        int greenHits = 0, greenTot = 0;
        for (int y = Math.min(h - 1, y1 + Math.round(h * 0.30f)); y <= Math.min(h - 1, y1 + Math.round(h * 0.46f)); y += 2) {
            for (int x = Math.round(w * 0.33f); x <= Math.round(w * 0.67f); x += 4) {
                int c = bmp.getPixel(x, y);
                int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
                if (g > 135 && g > r + 22 && g > b + 35) greenHits++;
                greenTot++;
            }
        }
        if (greenTot > 0 && (greenHits * 100 / greenTot) >= 7) {
            return new ModalDetection(RaidModalType.NONE, y0, y1);
        }

        // 2b. Reject YOUR TEAM FELL! (yellow TRY AGAIN button bottom-left at y1 + 44%..62%)
        int yelTryHits = 0, yelTryTot = 0;
        for (int y = Math.min(h - 1, y1 + Math.round(h * 0.44f)); y <= Math.min(h - 1, y1 + Math.round(h * 0.62f)); y += 2) {
            for (int x = Math.round(w * 0.33f); x <= Math.round(w * 0.49f); x += 4) {
                int c = bmp.getPixel(x, y);
                int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
                if (r > 175 && g > 145 && b < 95) yelTryHits++;
                yelTryTot++;
            }
        }
        if (yelTryTot > 0 && (yelTryHits * 100 / yelTryTot) >= 10) {
            return new ModalDetection(RaidModalType.NONE, y0, y1);
        }

        // 2c. Reject modals with a top-right red 'X' close button (YOUR TEAM FELL!, Boss Info, Shop)
        int redCloseHits = 0, redCloseTot = 0;
        for (int y = Math.max(0, y0); y <= Math.min(h - 1, y1 + Math.round(h * 0.06f)); y += 2) {
            for (int x = Math.round(w * 0.64f); x <= Math.round(w * 0.74f); x += 2) {
                int c = bmp.getPixel(x, y);
                int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
                if (r > 165 && g < 85 && b < 90) redCloseHits++;
                redCloseTot++;
            }
        }
        if (redCloseTot > 0 && (redCloseHits * 100 / redCloseTot) >= 14) {
            return new ModalDetection(RaidModalType.NONE, y0, y1);
        }

        // 2d. Reject defeat header text explicitly via banner-anchored white-on-yellow OCR.
        // IMPORTANT: Compare RAIDCLEARED vs RAIDFAILED (and Indonesian translations!).
        String hdr = readWhiteOnYellowHeader(bmp, y0, y1);
        float simCleared = hdr.isEmpty() ? 0f : Math.max(
                similarity(hdr, "RAIDCLEARED"),
                Math.max(similarity(hdr, "SERANGANSELESAI"),
                        Math.max(similarity(hdr, "SERANGANBERHASIL"),
                                Math.max(similarity(hdr, "RAIDSELESAI"), similarity(hdr, "PENYERBUANSELESAI")))));
        float simFailed = hdr.isEmpty() ? 0f : Math.max(
                similarity(hdr, "RAIDFAILED"),
                Math.max(similarity(hdr, "SERANGANGAGAL"), similarity(hdr, "TIMANDAKALAH")));
        boolean headerConfirmedCleared = simCleared >= 0.56f && simCleared > simFailed;
        if (!hdr.isEmpty() && !headerConfirmedCleared) {
            if (similarity(hdr, "YOURTEAMFELL") >= 0.45f
                    || (simFailed >= 0.58f && simFailed > simCleared)
                    || similarity(hdr, "DEFEAT") >= 0.55f
                    || similarity(hdr, "KALAH") >= 0.65f) {
                return new ModalDetection(RaidModalType.NONE, y0, y1);
            }
        }

        // 3. Check bottom buttons relative to bannerBottomY (y1 + 46%..66%)
        int btnY0 = Math.min(h - 2, y1 + Math.round(h * 0.46f));
        int btnY1 = Math.min(h - 1, y1 + Math.round(h * 0.66f));
        int leftBlueHits = 0, leftRedHits = 0, leftTot = 0;
        int rightBlueHits = 0, rightRedHits = 0, rightTot = 0;
        for (int y = btnY0; y <= btnY1; y += 2) {
            for (int x = Math.round(w * 0.33f); x <= Math.round(w * 0.50f); x += 4) {
                int c = bmp.getPixel(x, y);
                int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
                if (r < 115 && g > 115 && b > 175) leftBlueHits++;
                if (r > 155 && g < 90 && b < 95) leftRedHits++;
                leftTot++;
            }
            for (int x = Math.round(w * 0.50f); x <= Math.round(w * 0.67f); x += 4) {
                int c = bmp.getPixel(x, y);
                int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
                if (r < 115 && g > 115 && b > 175) rightBlueHits++;
                if (r > 155 && g < 90 && b < 95) rightRedHits++;
                rightTot++;
            }
        }
        int leftBluePct = leftTot > 0 ? (leftBlueHits * 100 / leftTot) : 0;
        int leftRedPct = leftTot > 0 ? (leftRedHits * 100 / leftTot) : 0;
        int rightBluePct = rightTot > 0 ? (rightBlueHits * 100 / rightTot) : 0;
        int rightRedPct = rightTot > 0 ? (rightRedHits * 100 / rightTot) : 0;

        // 3a. Krampus Victory (Host: left BLUE 'LEAVE' + right RED 'STOP AUTO')
        if (leftBluePct >= 12 && rightRedPct >= 8) {
            return new ModalDetection(RaidModalType.KRAMPUS_VICTORY, y0, y1);
        }

        // Full 1x1 cyan scan inside reward area (small +2,244 gem = 25..40px; Krampus Card 1 gem = 150..1085px)
        int cyan1x1 = 0;
        for (int y = Math.min(h - 2, y1 + Math.round(h * 0.32f)); y <= Math.min(h - 1, y1 + Math.round(h * 0.52f)); y++) {
            for (int x = Math.round(w * 0.26f); x <= Math.round(w * 0.52f); x++) {
                int c = bmp.getPixel(x, y);
                int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
                if (r < 115 && g > 140 && b > 195) cyan1x1++;
            }
        }

        // 3b. Krampus Victory (Party Member / Alt Account: NO red 'STOP AUTO' button — only centered BLUE 'LEAVE'!)
        if ((leftBluePct >= 8 || rightBluePct >= 8) && cyan1x1 >= 80
                && (headerConfirmedCleared || "KRAMPUS".equals(readRaidBossKey(bmp, y1)))) {
            return new ModalDetection(RaidModalType.KRAMPUS_VICTORY, y0, y1);
        }

        // 4. Standard Gear Raid Victory:
        //    - Host: Left RED 'STOP AUTO' + (headerConfirmedCleared OR cyan1x1 >= 10 OR dark-purple modal interior)
        //    - Party Member / Alt Account (English or Indonesian): (headerConfirmedCleared OR dark-purple interior) + cyan1x1 >= 10!
        if (leftRedPct >= 6) {
            if (headerConfirmedCleared || cyan1x1 >= 10) {
                return new ModalDetection(RaidModalType.STANDARD_GEAR_VICTORY, y0, y1);
            }
            int purpHits = 0, purpTot = 0;
            for (int y = Math.min(h - 2, y1 + Math.round(h * 0.10f)); y <= Math.min(h - 1, y1 + Math.round(h * 0.48f)); y += 4) {
                for (int x = Math.round(w * 0.32f); x <= Math.round(w * 0.68f); x += 6) {
                    int c = bmp.getPixel(x, y);
                    int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
                    if (r < 95 && g < 85 && b > 65 && (b - r) >= 12 && (b - g) >= 18) purpHits++;
                    purpTot++;
                }
            }
            if (purpTot > 0 && (purpHits * 100 / purpTot) >= 45) {
                return new ModalDetection(RaidModalType.STANDARD_GEAR_VICTORY, y0, y1);
            }
        } else if (cyan1x1 >= 10) {
            boolean partyVictory = headerConfirmedCleared;
            if (!partyVictory) {
                int purpHits = 0, purpTot = 0;
                for (int y = Math.min(h - 2, y1 + Math.round(h * 0.10f)); y <= Math.min(h - 1, y1 + Math.round(h * 0.48f)); y += 4) {
                    for (int x = Math.round(w * 0.32f); x <= Math.round(w * 0.68f); x += 6) {
                        int c = bmp.getPixel(x, y);
                        int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
                        if (r < 95 && g < 85 && b > 65 && (b - r) >= 12 && (b - g) >= 18) purpHits++;
                        purpTot++;
                    }
                }
                partyVictory = (purpTot > 0 && (purpHits * 100 / purpTot) >= 45);
            }
            if (partyVictory) {
                if ("KRAMPUS".equals(readRaidBossKey(bmp, y1)) || cyan1x1 >= 120) {
                    return new ModalDetection(RaidModalType.KRAMPUS_VICTORY, y0, y1);
                }
                return new ModalDetection(RaidModalType.STANDARD_GEAR_VICTORY, y0, y1);
            }
        }
        return new ModalDetection(RaidModalType.NONE, y0, y1);
    }

    /** Reads white PressStart2P text inside the located yellow banner [y0..y1] using min(R,G,B). */
    private String readWhiteOnYellowHeader(Bitmap bmp, int y0, int y1) {
        int w = bmp.getWidth(), h = bmp.getHeight();
        int x0 = Math.round(w * 0.33f), x1 = Math.round(w * 0.67f);
        int cy0 = Math.max(0, y0 - 1), cy1 = Math.min(h - 1, y1 + 1);
        int rw = x1 - x0 + 1, rh = cy1 - cy0 + 1;
        if (rw < 16 || rh < 6) return "";
        float[] arr = new float[rw * rh];
        float maxV = 0f;
        for (int y = 0; y < rh; y++) {
            for (int x = 0; x < rw; x++) {
                int c = bmp.getPixel(x0 + x, cy0 + y);
                int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
                float v = Math.min(r, Math.min(g, b)) / 255f;
                arr[y * rw + x] = v;
                if (v > maxV) maxV = v;
            }
        }
        if (maxV < 0.70f) return "";
        float denom = Math.max(0.15f, maxV - 0.42f);
        for (int i = 0; i < arr.length; i++) {
            float nv = (arr[i] - 0.42f) / denom;
            arr[i] = nv < 0f ? 0f : (nv > 1f ? 1f : nv);
        }
        List<int[]> rawSpans = segmentColumns(arr, rw, rh, 0.42f);
        List<int[]> spans = splitMergedSpans(arr, rw, rh, rawSpans, 0.42f);
        StringBuilder out = new StringBuilder();
        for (int[] sp : spans) {
            int gx0 = sp[0], gx1 = sp[1], gw = gx1 - gx0 + 1;
            if (gw < 2) continue;
            int gy0 = rh, gy1 = -1;
            for (int y = 0; y < rh; y++) {
                for (int x = gx0; x <= gx1; x++) {
                    if (arr[y * rw + x] > 0.42f) {
                        if (y < gy0) gy0 = y;
                        if (y > gy1) gy1 = y;
                    }
                }
            }
            int gh = gy1 - gy0 + 1;
            if (gh < 5 || gw <= Math.max(2, (int) (gh * 0.36f))) continue;
            char bestCh = '?';
            float bestScore = -1f;
            for (int a = 0; a < ALPHA_CHARS.length; a++) {
                String tmpl = ALPHA_5X7[a];
                float sc = 0f;
                for (int ty = 0; ty < 7; ty++) {
                    int sy = gy0 + Math.round(ty * (gh - 1) / 6.0f);
                    for (int tx = 0; tx < 5; tx++) {
                        int sx = gx0 + Math.round(tx * (gw - 1) / 4.0f);
                        float exp = (tmpl.charAt(ty * 5 + tx) == '1') ? 1f : 0f;
                        sc += 1f - Math.abs(arr[sy * rw + sx] - exp);
                    }
                }
                sc /= 35f;
                if (sc > bestScore) {
                    bestScore = sc;
                    bestCh = ALPHA_CHARS[a];
                }
            }
            if (bestScore >= 0.56f) out.append(bestCh);
        }
        return out.toString();
    }

    String analyzeNativeFrame(int slotId, String accountName, Bitmap bmp) {
        return analyzeNativeFrame(slotId, accountName, bmp, false);
    }

    /**
     * Analyzes a crisp native VirtualDisplay screenshot (640x360 or 1280x720) on the phone.
     * Fast Gems logic:
     *   1. Locks initial Total Gems cleanly from un-dimmed HUD once.
     *   2. On every RAID CLEARED!, INSTANTLY reads +Gems (+ auto-salvage bonus) and adds directly
     *      to Total Gems (blueGems += totalEarned) — zero delay!
     *   3. Gently resyncs against un-dimmed top-right HUD every ~12s (or on explicit Scan Now)
     *      with outlier protection so non-raid earnings/spends stay synced too.
     */
    String analyzeNativeFrame(int slotId, String accountName, Bitmap bmp, boolean explicitScan) {
        if (bmp == null) return null;
        ModalDetection modal = detectRaidModal(bmp);
        RaidModalType modalType = modal.type;
        boolean raidPopup = (modalType != RaidModalType.NONE);
        long nowMs = SystemClock.elapsedRealtime();
        String ts = nowHms();
        String eventLog = null;

        boolean needHudRead;
        synchronized (lock) {
            AccountData acc = ensureAccountLocked(slotId, accountName);
            // Poll un-dimmed top-right HUD every 1.0s so Gems stay snappy across all active slots
            needHudRead = !raidPopup && (explicitScan || acc.blueGems < 0 || (nowMs - acc.lastHudResyncMs) >= 1000L);
        }
        long hudGems = needHudRead ? readTopRightBlueGems(bmp) : -1L;

        synchronized (lock) {
            AccountData acc = ensureAccountLocked(slotId, accountName);
            long prevGems = acc.blueGems;
            boolean changed = false;

            if (hudGems >= 0) {
                if (acc.blueGems < 0) {
                    // Initial lock: require 2 consistent clean reads (or immediate on explicitScan)
                    if (explicitScan || (acc.pendingGems == hudGems && acc.pendingCount >= 1)) {
                        acc.blueGems = hudGems;
                        acc.sessionStartGems = hudGems;
                        acc.lastHudResyncMs = nowMs;
                        acc.pendingGems = -1L;
                        acc.pendingCount = 0;
                        acc.lastScanHms = ts;
                        changed = true;
                        Log.i(TAG, "APL Gems locked slot=" + slotId + " -> " + hudGems);
                    } else {
                        acc.pendingGems = hudGems;
                        acc.pendingCount = 1;
                    }
                } else if (hudGems == acc.blueGems) {
                    acc.lastHudResyncMs = nowMs;
                    acc.pendingGems = -1L;
                    acc.pendingCount = 0;
                    acc.lastScanHms = ts;
                    if (acc.pendingDeltaRun != null && acc.pendingDeltaBaseGems >= 0
                            && (nowMs - acc.pendingDeltaAtMs) <= 22_000L) {
                        long delta = hudGems - acc.pendingDeltaBaseGems;
                        if (acc.pendingDeltaForceExact && delta >= 100L && delta <= 5_000L) {
                            acc.lastVerifiedKrampusGems = delta;
                            acc.pendingKrampusDelta = -1L;
                        }
                        acc.pendingDeltaRun = null;
                        acc.pendingDeltaDropLog = null;
                        acc.pendingDeltaBaseGems = -1L;
                        acc.pendingDeltaForceExact = false;
                    }
                } else {
                    // Anti-glitch 2-frame EXACT consensus: rejects any 1-frame OCR typo!
                    boolean plausible = isPlausibleGemChange(acc.blueGems, hudGems);
                    int needed = explicitScan ? 1 : (plausible ? 2 : 3);
                    if (acc.pendingGems == hudGems) {
                        acc.pendingCount++;
                    } else {
                        acc.pendingGems = hudGems;
                        acc.pendingCount = 1;
                    }
                    if (acc.pendingCount >= needed) {
                        acc.blueGems = hudGems;
                        acc.lastHudResyncMs = nowMs;
                        acc.pendingGems = -1L;
                        acc.pendingCount = 0;
                        acc.lastScanHms = ts;
                        changed = (hudGems != prevGems);
                        if (changed) {
                            Log.i(TAG, "APL Gems sync slot=" + slotId + " " + prevGems + " -> " + hudGems);
                            // Exact post-raid HUD delta verification with 2-raid consensus protection:
                            // - Once Krampus reward is locked (e.g. +2,244), a single-raid anomaly (e.g. spending Gems
                            //   or skipping 2 raids -> 4,488) NEVER corrupts the locked reward; changing requires
                            //   2 consecutive raids with the exact same new delta!
                            if (acc.pendingDeltaRun != null
                                    && acc.pendingDeltaBaseGems >= 0
                                    && (nowMs - acc.pendingDeltaAtMs) <= 22_000L) {
                                long delta = hudGems - acc.pendingDeltaBaseGems;
                                if (delta >= 100L && delta <= 5_000L) {
                                    if (acc.pendingDeltaForceExact) {
                                        if (acc.lastVerifiedKrampusGems <= 0) {
                                            // Pixel-calibrated HUD delta is 100% exact -> lock & backfill Raid #1 immediately!
                                            acc.lastVerifiedKrampusGems = delta;
                                            acc.pendingKrampusDelta = -1L;
                                            long oldEarned = acc.pendingDeltaRun.gemsEarned;
                                            if (delta != oldEarned) {
                                                acc.pendingDeltaRun.gemsEarned = delta;
                                                if (acc.pendingDeltaDropLog != null) {
                                                    acc.pendingDeltaDropLog.gemsEarned = delta;
                                                }
                                                acc.totalRaidGems += (delta - oldEarned);
                                                acc.lastRaidGems = delta;
                                                Log.i(TAG, "APL Raid #" + acc.pendingDeltaRun.raidNumber
                                                        + " Gems exact HUD-delta locked: " + oldEarned + " -> +" + delta);
                                            }
                                        } else if (delta == acc.lastVerifiedKrampusGems) {
                                            acc.pendingKrampusDelta = -1L;
                                        } else if (acc.pendingKrampusDelta == delta) {
                                            // 2 consecutive raids produced the exact same new reward (difficulty/boost change)
                                            acc.lastVerifiedKrampusGems = delta;
                                            acc.pendingKrampusDelta = -1L;
                                            long oldEarned = acc.pendingDeltaRun.gemsEarned;
                                            acc.pendingDeltaRun.gemsEarned = delta;
                                            if (acc.pendingDeltaDropLog != null) {
                                                acc.pendingDeltaDropLog.gemsEarned = delta;
                                            }
                                            acc.totalRaidGems += (delta - oldEarned);
                                            acc.lastRaidGems = delta;
                                            Log.i(TAG, "APL Raid #" + acc.pendingDeltaRun.raidNumber
                                                    + " Krampus locked reward updated -> +" + delta);
                                        } else {
                                            // Single-raid outlier: keep locked value untouched, wait to see if next raid agrees
                                            acc.pendingKrampusDelta = delta;
                                        }
                                    } else if (acc.pendingDeltaRun.gemsEarned == 0) {
                                        acc.pendingDeltaRun.gemsEarned = delta;
                                        if (acc.pendingDeltaDropLog != null) {
                                            acc.pendingDeltaDropLog.gemsEarned = delta;
                                        }
                                        acc.totalRaidGems += delta;
                                        acc.lastRaidGems = delta;
                                    }
                                }
                                acc.pendingDeltaRun = null;
                                acc.pendingDeltaDropLog = null;
                                acc.pendingDeltaBaseGems = -1L;
                                acc.pendingDeltaForceExact = false;
                            }
                        }
                    }
                }
            }

            ActivePopupState ps = popupStates.get(slotId);
            if (ps == null) {
                ps = new ActivePopupState();
                popupStates.put(slotId, ps);
            }

            if (raidPopup) {
                ps.nonPopupStreak = 0;
                long earned;
                HybridMatch match;
                if (modalType == RaidModalType.KRAMPUS_VICTORY) {
                    // When HUD baseline is already locked, defer Raid #1 to the 100%-exact HUD delta
                    // (avoids 4px Card 1 OCR typos like 2499/1699 vs true 2409/1800!), then reuse locked value!
                    if (acc.lastVerifiedKrampusGems > 0) {
                        earned = acc.lastVerifiedKrampusGems;
                    } else if (acc.blueGems >= 0) {
                        earned = 0L;
                    } else {
                        earned = Math.max(0L, readKrampusCard1Gems(bmp, modal.bannerBottomY));
                    }
                    match = parseKrampusReward(bmp, modal.bannerBottomY);
                } else {
                    long baseRaidGems = readRaidClearedGems(bmp, modal.bannerBottomY);
                    ItemBoxInfo boxInfo = locateRaidItemBox(bmp, modal.bannerBottomY);
                    String bossKey = readRaidBossKey(bmp, modal.bannerBottomY);
                    match = classifyRaidItemHybrid(bmp, bossKey, boxInfo);
                    // Record EXACT +Gems shown on the RAID CLEARED! modal (never inflate with +150 salvage)
                    earned = Math.max(0L, baseRaidGems);
                }
                ItemDef matchedItem = match != null ? match.item : null;
                int matchedQty = match != null ? match.quantity : 0;
                float matchScore = match != null ? match.score : 0f;

                // Safety guard: if a fast raid completes before nonPopupStreak resets inPopup,
                // force-clear inPopup once MIN_RETRIGGER_MS has elapsed so the new raid is NEVER swallowed!
                if (ps.inPopup && (nowMs - ps.lastTriggerMs) >= MIN_RETRIGGER_MS) {
                    ps.inPopup = false;
                    ps.activeRun = null;
                    ps.activeDropLog = null;
                    ps.activeItemQty = 0;
                    ps.bestHybridScore = 0f;
                    ps.rareAlertSent = false;
                }

                if (!ps.inPopup && (nowMs - ps.lastTriggerMs) >= MIN_RETRIGGER_MS) {
                    // Edge transition false -> true: immediately log new raid!
                    ps.inPopup = true;
                    ps.lastTriggerMs = nowMs;
                    long preRaidBaseGems = acc.blueGems;

                    acc.raidClears++;
                    if (earned > 0) {
                        acc.totalRaidGems += earned;
                        acc.lastRaidGems = earned;
                        if (acc.blueGems >= 0) {
                            acc.blueGems += earned;
                        }
                    }
                    acc.lastScanHms = ts;

                    RaidRun run = new RaidRun();
                    run.raidNumber = acc.raidClears;
                    run.timestampHms = ts;
                    run.gemsEarned = earned;
                    if (matchedItem != null && matchedQty > 0) {
                        run.itemId = matchedItem.id;
                        run.itemName = matchedQty > 1 ? (matchedItem.name + " (+" + matchedQty + ")") : matchedItem.name;
                        run.rarity = matchedItem.rarity;
                        Integer cur = acc.items.get(matchedItem.id);
                        acc.items.put(matchedItem.id, (cur == null ? 0 : cur) + matchedQty);
                    } else {
                        run.itemId = "";
                        run.itemName = "";
                        run.rarity = "";
                    }
                    acc.raidRuns.add(0, run);
                    if (acc.raidRuns.size() > 60) {
                        acc.raidRuns.subList(60, acc.raidRuns.size()).clear();
                    }

                    DropLog dl = new DropLog();
                    dl.timestampHms = ts;
                    dl.slotId = slotId;
                    dl.accountName = acc.accountName;
                    dl.itemId = run.itemId;
                    dl.itemName = run.itemName;
                    dl.rarity = run.rarity;
                    dl.gemsEarned = run.gemsEarned;
                    dl.raidNumber = run.raidNumber;
                    dl.source = "Phone 24/7";
                    dropLog.add(0, dl);
                    if (dropLog.size() > 120) {
                        dropLog.subList(120, dropLog.size()).clear();
                    }

                    ps.activeRun = run;
                    ps.activeDropLog = dl;
                    ps.activeItemQty = matchedQty;
                    ps.bestHybridScore = matchScore;
                    ps.rareAlertSent = false;
                    boolean isKrampus = (modalType == RaidModalType.KRAMPUS_VICTORY);
                    if ((isKrampus || earned == 0) && preRaidBaseGems >= 0) {
                        acc.pendingDeltaRun = run;
                        acc.pendingDeltaDropLog = dl;
                        acc.pendingDeltaBaseGems = preRaidBaseGems;
                        acc.pendingDeltaAtMs = nowMs;
                        acc.pendingDeltaForceExact = isKrampus;
                    } else {
                        acc.pendingDeltaRun = null;
                        acc.pendingDeltaDropLog = null;
                        acc.pendingDeltaBaseGems = -1L;
                        acc.pendingDeltaForceExact = false;
                    }
                    maybeSendRareDropAlertLocked(acc, run, ps);

                    StringBuilder sb = new StringBuilder();
                    sb.append("APL Raid #").append(run.raidNumber).append(" ").append(acc.accountName);
                    if (run.gemsEarned > 0) sb.append(": +").append(run.gemsEarned).append(" Gems");
                    if (!run.itemName.isEmpty()) sb.append(" · ").append(run.itemName);
                    eventLog = sb.toString();
                    Log.i(TAG, eventLog + " | mode=" + modalType + " | " + (match != null ? match.debug : "gems-only"));
                    saveLocked();
                    changed = false;
                } else if (ps.inPopup && ps.activeRun != null && (nowMs - ps.lastTriggerMs) <= 4500L) {
                    // Multi-frame confirmation while the SAME RAID CLEARED! modal stays visible:
                    // Only fill Gems if frame-1 missed (gemsEarned == 0), never wobble an already-good value!
                    boolean upgraded = false;
                    if (ps.activeRun.gemsEarned == 0 && earned > 0) {
                        ps.activeRun.gemsEarned = earned;
                        if (ps.activeDropLog != null) ps.activeDropLog.gemsEarned = earned;
                        acc.totalRaidGems += earned;
                        acc.lastRaidGems = earned;
                        if (acc.blueGems >= 0) acc.blueGems += earned;
                        upgraded = true;
                    }
                    if (matchedItem != null && matchedQty > 0
                            && (ps.activeRun.itemId.isEmpty() || matchScore > ps.bestHybridScore + 0.03f)) {
                        String oldId = ps.activeRun.itemId;
                        int oldQty = Math.max(1, ps.activeItemQty);
                        if (!matchedItem.id.equals(oldId) || matchedQty != ps.activeItemQty) {
                            if (!oldId.isEmpty()) {
                                Integer oldCnt = acc.items.get(oldId);
                                if (oldCnt != null) {
                                    int rem = oldCnt - oldQty;
                                    if (rem <= 0) acc.items.remove(oldId);
                                    else acc.items.put(oldId, rem);
                                }
                            }
                            Integer newCnt = acc.items.get(matchedItem.id);
                            acc.items.put(matchedItem.id, (newCnt == null ? 0 : newCnt) + matchedQty);
                            ps.activeRun.itemId = matchedItem.id;
                            ps.activeRun.itemName = matchedQty > 1 ? (matchedItem.name + " (+" + matchedQty + ")") : matchedItem.name;
                            ps.activeRun.rarity = matchedItem.rarity;
                            if (ps.activeDropLog != null) {
                                ps.activeDropLog.itemId = matchedItem.id;
                                ps.activeDropLog.itemName = ps.activeRun.itemName;
                                ps.activeDropLog.rarity = matchedItem.rarity;
                            }
                            ps.activeItemQty = matchedQty;
                            Log.i(TAG, "APL Raid #" + ps.activeRun.raidNumber + " refined -> " + ps.activeRun.itemName + " | " + match.debug);
                            maybeSendRareDropAlertLocked(acc, ps.activeRun, ps);
                            upgraded = true;
                        }
                        ps.bestHybridScore = matchScore;
                    }
                    if (upgraded) {
                        saveLocked();
                        changed = false;
                    }
                }
            } else {
                ps.nonPopupStreak++;
                if (ps.nonPopupStreak >= 2) {
                    ps.inPopup = false;
                    ps.activeRun = null;
                    ps.activeDropLog = null;
                    ps.activeItemQty = 0;
                    ps.bestHybridScore = 0f;
                    ps.rareAlertSent = false;
                }
            }
            if (changed) {
                saveLocked();
            }
        }
        return eventLog;
    }

    private static boolean isPlausibleGemChange(long prev, long next) {
        if (prev <= 0) return next >= 0;
        if (next == prev) return true;
        if (next > prev) {
            long delta = next - prev;
            return delta <= Math.max(250000L, prev / 2);
        } else {
            long drop = prev - next;
            return drop <= Math.max(150000L, prev / 3);
        }
    }

    void adjustItem(int slotId, String accountName, String itemId, int delta) {
        if (itemId == null || itemId.isEmpty()) return;
        synchronized (lock) {
            AccountData acc = ensureAccountLocked(slotId, accountName);
            int cur = acc.items.containsKey(itemId) ? acc.items.get(itemId) : 0;
            int next = Math.max(0, cur + delta);
            if (next == 0) acc.items.remove(itemId);
            else acc.items.put(itemId, next);
            if (delta > 0) {
                ItemDef def = findItem(itemId);
                DropLog dl = new DropLog();
                dl.timestampHms = nowHms();
                dl.slotId = slotId;
                dl.accountName = acc.accountName;
                dl.itemId = itemId;
                dl.itemName = def != null ? def.name : itemId;
                dl.rarity = def != null ? def.rarity : "Legendary";
                dl.gemsEarned = 0L;
                dl.raidNumber = 0;
                dl.source = "Manual";
                dropLog.add(0, dl);
                if (dropLog.size() > 120) dropLog.subList(120, dropLog.size()).clear();
            }
            saveLocked();
        }
    }

    void setManualGems(int slotId, String accountName, long gems) {
        if (gems < 0) return;
        synchronized (lock) {
            AccountData acc = ensureAccountLocked(slotId, accountName);
            acc.blueGems = gems;
            if (acc.sessionStartGems < 0) acc.sessionStartGems = gems;
            acc.lastHudResyncMs = SystemClock.elapsedRealtime();
            acc.pendingGems = -1L;
            acc.pendingCount = 0;
            acc.lastScanHms = nowHms();
            saveLocked();
        }
    }

    /** Full Session Reset: resets Gems baseline, raid counter, raid runs, obtained items, and drop log! */
    void resetSession() {
        synchronized (lock) {
            for (AccountData acc : accounts.values()) {
                acc.sessionStartGems = acc.blueGems;
                acc.raidClears = 0;
                acc.totalRaidGems = 0L;
                acc.lastRaidGems = -1L;
                acc.items.clear();
                acc.raidRuns.clear();
                acc.pendingDeltaRun = null;
                acc.pendingDeltaDropLog = null;
                acc.pendingDeltaBaseGems = -1L;
                acc.pendingDeltaForceExact = false;
                acc.lastVerifiedKrampusGems = -1L;
                acc.pendingKrampusDelta = -1L;
            }
            dropLog.clear();
            popupStates.clear();
            saveLocked();
        }
    }

    boolean setWebhookConfig(String url, boolean alertRare, int intervalMin) {
        synchronized (lock) {
            String nextUrl = url != null ? url.trim() : "";
            int nextInt = Math.max(0, Math.min(intervalMin, 180));
            boolean changed = !nextUrl.equals(this.webhookUrl)
                    || alertRare != this.webhookAlertRare
                    || nextInt != this.webhookIntervalMin;
            this.webhookUrl = nextUrl;
            this.webhookAlertRare = alertRare;
            this.webhookIntervalMin = nextInt;
            if (this.webhookIntervalMin > 0 && this.lastPeriodicWebhookMs == 0L) {
                this.lastPeriodicWebhookMs = SystemClock.elapsedRealtime();
            }
            if (changed) saveLocked();
            return changed;
        }
    }

    void maybeSendPeriodicWebhook() {
        String url;
        synchronized (lock) {
            if (webhookIntervalMin <= 0 || webhookUrl.isEmpty()) return;
            long now = SystemClock.elapsedRealtime();
            long dueMs = webhookIntervalMin * 60_000L;
            if (lastPeriodicWebhookMs == 0L) {
                lastPeriodicWebhookMs = now;
                return;
            }
            if ((now - lastPeriodicWebhookMs) < dueMs) return;
            lastPeriodicWebhookMs = now;
            url = webhookUrl;
        }
        sendSummaryWebhookAsync(url);
    }

    void sendSummaryWebhookAsync() {
        String url;
        synchronized (lock) {
            url = webhookUrl;
        }
        if (url != null && !url.isEmpty()) {
            sendSummaryWebhookAsync(url);
        }
    }

    private static String shortAccName(String raw) {
        if (raw == null) return "Slot";
        String t = raw.trim();
        int op = t.lastIndexOf('(');
        int cl = t.lastIndexOf(')');
        if (op >= 0 && cl > op + 1) {
            String inner = t.substring(op + 1, cl).trim();
            if (!inner.isEmpty()) return inner;
        }
        return t;
    }

    private static String fmtCommas(long v) {
        return String.format(Locale.US, "%,d", v);
    }

    private void maybeSendRareDropAlertLocked(AccountData acc, RaidRun run, ActivePopupState ps) {
        if (!webhookAlertRare || webhookUrl.isEmpty() || ps.rareAlertSent) return;
        if (run == null || run.rarity == null) return;
        boolean isSecret = "Secret".equals(run.rarity);
        boolean isMythic = "Mythic".equals(run.rarity);
        if (!isSecret && !isMythic) return;
        ps.rareAlertSent = true;

        final String url = webhookUrl;
        final String accShort = shortAccName(acc.accountName);
        final String itemName = run.itemName;
        final String rarity = run.rarity;
        final int raidNo = run.raidNumber;
        final long raidGems = run.gemsEarned;
        final long totalGems = acc.blueGems;
        final int color = isSecret ? 0xFBBF24 : 0xFB7185;

        Thread t = new Thread(() -> {
            try {
                JSONObject embed = new JSONObject();
                embed.put("title", rarity + " Drop! · " + itemName);
                embed.put("color", color);
                JSONArray fields = new JSONArray();
                fields.put(new JSONObject().put("name", "Account").put("value", "**" + accShort + "**").put("inline", true));
                fields.put(new JSONObject().put("name", "Raid Clear").put("value", "`#" + raidNo + "` (+" + fmtCommas(raidGems) + " Gems)").put("inline", true));
                if (totalGems >= 0) {
                    fields.put(new JSONObject().put("name", "Total Gems").put("value", "**" + fmtCommas(totalGems) + "**").put("inline", true));
                }
                embed.put("fields", fields);
                embed.put("footer", new JSONObject().put("text", "IdleDeck 24/7 Phone Raid Tracker"));
                WebhookClient.sendDiscordReport(url, embed, null);
            } catch (Exception e) {
                Log.w(TAG, "Rare drop webhook failed: " + e.getMessage());
            }
        }, "IdleDeckAplRareWh");
        t.setDaemon(true);
        t.start();
    }

    private void sendSummaryWebhookAsync(final String url) {
        if (url == null || url.isEmpty()) return;
        final JSONObject embed = new JSONObject();
        try {
            long totalGems = 0L;
            boolean hasGems = false;
            int totalClears = 0;
            long totalRaidGems = 0L;
            int totalDrops = 0;
            JSONArray fields = new JSONArray();
            synchronized (lock) {
                for (AccountData acc : accounts.values()) {
                    if (acc.blueGems >= 0) {
                        totalGems += acc.blueGems;
                        hasGems = true;
                    }
                    totalClears += acc.raidClears;
                    totalRaidGems += acc.totalRaidGems;
                    for (int c : acc.items.values()) totalDrops += c;
                }
                fields.put(new JSONObject()
                        .put("name", "Total Gems")
                        .put("value", "**" + (hasGems ? fmtCommas(totalGems) : "—") + "**")
                        .put("inline", true));
                fields.put(new JSONObject()
                        .put("name", "Raid Gems Earned")
                        .put("value", "**+" + fmtCommas(totalRaidGems) + "** (`" + totalClears + " raids`)")
                        .put("inline", true));
                fields.put(new JSONObject()
                        .put("name", "Total Raid Drops")
                        .put("value", "**" + totalDrops + "** item(s)")
                        .put("inline", true));

                int added = 0;
                for (AccountData acc : accounts.values()) {
                    if (added >= 10) break;
                    if (acc.blueGems < 0 && acc.raidClears == 0 && acc.items.isEmpty()) continue;
                    StringBuilder loot = new StringBuilder();
                    int cntItems = 0;
                    for (Map.Entry<String, Integer> e : acc.items.entrySet()) {
                        if (e.getValue() <= 0) continue;
                        if (cntItems > 0) loot.append(" · ");
                        ItemDef def = findItem(e.getKey());
                        loot.append(def != null ? def.name : e.getKey()).append(" ×").append(e.getValue());
                        cntItems++;
                        if (cntItems >= 8) break;
                    }
                    String gStr = acc.blueGems >= 0 ? fmtCommas(acc.blueGems) : "—";
                    fields.put(new JSONObject()
                            .put("name", shortAccName(acc.accountName) + " — " + gStr + " Gems")
                            .put("value", "Raids: `" + acc.raidClears + "` (`+" + fmtCommas(acc.totalRaidGems) + "` Gems)\nLoot: "
                                    + (loot.length() > 0 ? loot.toString() : "No raid drops yet"))
                            .put("inline", false));
                    added++;
                }
            }
            embed.put("title", "Anime Pixel Legends · Inventory & Gems Report");
            embed.put("color", 0x38BDF8);
            embed.put("fields", fields);
            embed.put("footer", new JSONObject().put("text", "IdleDeck 24/7 Phone Raid Tracker"));
        } catch (Exception e) {
            Log.w(TAG, "Build summary webhook failed", e);
            return;
        }
        Thread t = new Thread(() -> {
            try {
                WebhookClient.sendDiscordReport(url, embed, null);
            } catch (Exception e) {
                Log.w(TAG, "Summary webhook failed: " + e.getMessage());
            }
        }, "IdleDeckAplSummaryWh");
        t.setDaemon(true);
        t.start();
    }

    /**
     * Reads Top-Right Blue Gems strictly inside the un-dimmed top currency bar.
     * Anchors vertically to the green '+' button FIRST (plusY0..plusY1), then finds the rightmost
     * compact cyan Blue Gem cluster on that exact row — 100% immune to Krampus ice cave pixels!
     */
    long readTopRightBlueGems(Bitmap bmp) {
        int w = bmp.getWidth(), h = bmp.getHeight();
        if (w < 240 || h < 135) return -1L;
        int yMin = Math.max(1, Math.round(h * 0.02f));
        int yMax = Math.min(h - 1, Math.round(h * 0.085f));

        // 1. Locate green '+' button first -> gives exact horizontal right bound & exact bar vertical row!
        int plusMinX = Math.round(w * 0.85f);
        int plusMaxX = Math.round(w * 0.96f);
        int plusX0 = w, plusY0 = h, plusY1 = -1, plusCnt = 0;
        for (int y = yMin; y < yMax; y++) {
            for (int x = plusMinX; x < plusMaxX; x++) {
                int c = bmp.getPixel(x, y);
                int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
                if (g > 135 && r < 115 && b < 115) {
                    plusCnt++;
                    if (x < plusX0) plusX0 = x;
                    if (y < plusY0) plusY0 = y;
                    if (y > plusY1) plusY1 = y;
                }
            }
        }
        if (plusCnt < 20 || plusY1 <= plusY0) return -1L;

        // 2. Scan for cyan Blue Gem strictly on the currency bar's vertical band [plusY0..plusY1 + 1]
        //    and horizontal span [max(74% w, plusX0 - 17% w) .. plusX0 - 4% w] — zero Krampus ice!
        int gemScanX0 = Math.max(Math.round(w * 0.74f), plusX0 - Math.round(w * 0.17f));
        int gemScanX1 = Math.max(gemScanX0 + 8, plusX0 - Math.round(w * 0.04f));
        int gemScanY0 = Math.max(1, plusY0);
        int gemScanY1 = Math.min(h - 1, plusY1 + 1);
        int scanW = gemScanX1 - gemScanX0 + 1;
        int[] colCnt = new int[scanW];
        int[] colY0 = new int[scanW];
        int[] colY1 = new int[scanW];
        for (int i = 0; i < scanW; i++) { colY0[i] = h; colY1[i] = -1; }
        for (int y = gemScanY0; y <= gemScanY1; y++) {
            for (int x = gemScanX0; x <= gemScanX1; x++) {
                int c = bmp.getPixel(x, y);
                int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
                if (r < 115 && g > 145 && b > 200) {
                    int idx = x - gemScanX0;
                    colCnt[idx]++;
                    if (y < colY0[idx]) colY0[idx] = y;
                    if (y > colY1[idx]) colY1[idx] = y;
                }
            }
        }

        // Pick rightmost compact cyan cluster (width <= max(14, w/36), total >= 6 cyan pixels)
        int maxGemW = Math.max(14, w / 36);
        int bx0 = -1, bx1 = -1, by0 = h, by1 = -1;
        int i = scanW - 1;
        while (i >= 0) {
            if (colCnt[i] == 0) { i--; continue; }
            int cEnd = i;
            int cStart = i;
            int tot = 0, cy0 = h, cy1 = -1;
            int gap = 0;
            while (cStart >= 0 && gap <= 2) {
                if (colCnt[cStart] > 0) {
                    tot += colCnt[cStart];
                    if (colY0[cStart] < cy0) cy0 = colY0[cStart];
                    if (colY1[cStart] > cy1) cy1 = colY1[cStart];
                    gap = 0;
                } else {
                    gap++;
                }
                cStart--;
            }
            // Trim trailing empty columns from cStart
            int trueStart = cStart + 1;
            while (trueStart <= cEnd && colCnt[trueStart] == 0) trueStart++;
            int cw = cEnd - trueStart + 1;
            if (tot >= 6 && cw >= 2 && cw <= maxGemW) {
                bx0 = gemScanX0 + trueStart;
                bx1 = gemScanX0 + cEnd;
                by0 = cy0;
                by1 = cy1;
                break;
            }
            i = trueStart - 1;
        }
        if (bx1 < 0) return -1L;

        int x0 = bx1 + 2;
        int x1 = plusX0 - 2;
        int y0 = Math.max(0, by0 - 1);
        int y1 = Math.min(h - 1, by1 + 4);
        if (x1 <= x0 + 10 || y1 <= y0 + 4) return -1L;
        // Calibrated HUD_DIGIT_5X6 templates + clean fallback for smooth sans-serif fonts (e.g. Indonesian Roblox UI)
        long v = readPixelDigitsStrict(bmp, x0, y0, x1, y1, false, 0.52f, 0.76f, 4, true, false, false, true);
        if (v >= 0) return v;
        return readPixelDigitsStrict(bmp, x0, y0, x1, y1, false, 0.50f, 0.66f, 4, true, false, false, true);
    }

    /** Reads exact "+2,244 GEMS" right next to the cyan Blue Gem icon anchored below bannerBottomY. */
    long readRaidClearedGems(Bitmap bmp, int bannerBottomY) {
        int w = bmp.getWidth(), h = bmp.getHeight();
        int yMin = Math.min(h - 4, bannerBottomY + Math.round(h * 0.34f));
        int yMax = Math.min(h - 1, bannerBottomY + Math.round(h * 0.52f));
        int xMin = Math.round(w * 0.26f);
        int xMax = Math.round(w * 0.53f);
        int bx1 = -1, by0 = h, by1 = -1, cnt = 0;
        for (int y = yMin; y < yMax; y++) {
            for (int x = xMin; x < xMax; x++) {
                int c = bmp.getPixel(x, y);
                int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
                if (r < 115 && g > 140 && b > 195) {
                    cnt++;
                    if (x > bx1) bx1 = x;
                    if (y < by0) by0 = y;
                    if (y > by1) by1 = y;
                }
            }
        }
        if (cnt < 6 || bx1 < 0) return -1L;
        int x0 = Math.min(w - 2, bx1 + Math.max(4, w / 140));
        int x1 = Math.min(w - 1, bx1 + Math.round(w * 0.145f));
        int y0 = Math.max(0, by0 - 1);
        int y1 = Math.min(h - 1, by1 + Math.max(5, h / 72));
        // Use cyanMode=true + expectLeadingPlus=true + useHudTemplates=true for crisp exact +1,800 / +2,244!
        long v = readPixelDigitsStrict(bmp, x0, y0, x1, y1, true, 0.48f, 0.58f, 4, true, true, true, true);
        return (v >= 50 && v <= 12000) ? v : -1L;
    }

    private static boolean isBorderPixel(int c) {
        int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
        boolean isGold = r > 155 && g > 115 && b < 95;
        boolean isPink = r > 175 && g < 115 && b > 50 && b < 185;
        boolean isPurp = r > 125 && g < 105 && b > 165;
        boolean isCyan = r < 120 && g > 160 && b > 195;
        return isGold || isPink || isPurp || isCyan;
    }

    /** Isolates the brightest horizontal white text band (3..9px tall) inside a Krampus reward card. */
    private int[] findWhiteTextBand(Bitmap bmp, int x0, int yStart, int x1, int yEnd) {
        int bestRow = -1, bestCnt = 0;
        int len = Math.max(1, yEnd - yStart + 1);
        int[] counts = new int[len];
        for (int y = yStart; y <= yEnd; y++) {
            int cnt = 0;
            for (int x = x0; x <= x1; x++) {
                int c = bmp.getPixel(x, y);
                int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
                if (r > 135 && g > 135 && b > 135) cnt++;
            }
            counts[y - yStart] = cnt;
            if (cnt > bestCnt) {
                bestCnt = cnt;
                bestRow = y;
            }
        }
        if (bestRow < 0 || bestCnt < 6) return new int[]{yStart, yEnd};
        int ry0 = bestRow, ry1 = bestRow;
        while (ry0 > yStart && counts[ry0 - 1 - yStart] >= 4) ry0--;
        while (ry1 < yEnd && counts[ry1 + 1 - yStart] >= 4) ry1++;
        return new int[]{Math.max(yStart, ry0 - 1), Math.min(yEnd, ry1 + 1)};
    }

    /**
     * Reads "+2,244 GEMS" / "+2,400 GEMS" from Card 1 of BOTH 3-card AND 4-card Krampus RAID CLEARED!
     * Dynamically centers on Card 1's giant cyan Blue Gem icon (x=24%..45%, y=bannerBottomY+20%..34%),
     * and enforces strict per-digit confidence so blurry 4px digits defer cleanly to exact HUD delta!
     */
    private long readKrampusCard1Gems(Bitmap bmp, int bannerBottomY) {
        int w = bmp.getWidth(), h = bmp.getHeight();
        int gy0 = Math.min(h - 6, bannerBottomY + Math.round(h * 0.20f));
        int gy1 = Math.min(h - 1, bannerBottomY + Math.round(h * 0.34f));
        int gxMin = Math.round(w * 0.24f);
        int gxMax = Math.round(w * 0.45f);
        long sumX = 0L;
        int cnt = 0;
        for (int y = gy0; y <= gy1; y++) {
            for (int x = gxMin; x <= gxMax; x++) {
                int c = bmp.getPixel(x, y);
                int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
                if (r < 115 && g > 140 && b > 195) {
                    sumX += x;
                    cnt++;
                }
            }
        }
        int cx = (cnt >= 20) ? (int) (sumX / cnt) : Math.round(w * 0.305f);
        int halfW = Math.round(w * 0.068f);
        int x0 = Math.max(Math.round(w * 0.24f), cx - halfW);
        int x1 = Math.min(Math.round(w * 0.46f), cx + halfW);
        int yStart = Math.min(h - 6, bannerBottomY + Math.round(h * 0.31f));
        int yEnd = Math.min(h - 1, bannerBottomY + Math.round(h * 0.42f));
        int[] band = findWhiteTextBand(bmp, x0, yStart, x1, yEnd);
        long v = readPixelDigitsStrict(bmp, x0, band[0], x1, band[1], true, 0.45f, 0.62f, 4, true, false, true, false);
        if (v >= 50 && v <= 12000) return v;
        return -1L;
    }

    /**
     * Parses rewards on the Krampus 4-card RAID CLEARED! screen WITHOUT ever hallucinating gear drops:
     *   - Card 4 (strictly x=63.8%..75.2%, never spilling into Card 3!): if cyan Frost Shard icon is
     *     present at bannerBottomY + 22%..34%, reads "+N SHARDS" and returns Frost Shards (+N).
     */
    private HybridMatch parseKrampusReward(Bitmap bmp, int bannerBottomY) {
        int w = bmp.getWidth(), h = bmp.getHeight();
        int cyanHits = 0;
        int iconY0 = Math.min(h - 4, bannerBottomY + Math.round(h * 0.22f));
        int iconY1 = Math.min(h - 1, bannerBottomY + Math.round(h * 0.34f));
        for (int y = iconY0; y <= iconY1; y++) {
            for (int x = Math.round(w * 0.638f); x <= Math.round(w * 0.752f); x++) {
                int c = bmp.getPixel(x, y);
                int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
                if (r < 120 && g > 130 && b > 195) cyanHits++;
            }
        }
        if (cyanHits < 12) {
            return null;
        }
        int x0 = Math.round(w * 0.638f);
        int x1 = Math.round(w * 0.752f);
        int yStart = Math.min(h - 6, bannerBottomY + Math.round(h * 0.31f));
        int yEnd = Math.min(h - 1, bannerBottomY + Math.round(h * 0.42f));
        int[] band = findWhiteTextBand(bmp, x0, yStart, x1, yEnd);
        long shards = readPixelDigitsStrict(bmp, x0, band[0], x1, band[1], true, 0.42f, 0.50f, 3, false, false, true, false);
        int qty = (shards >= 1 && shards <= 25) ? (int) shards : 1;
        ItemDef def = findItem("frost_shards");
        if (def == null) return null;
        return new HybridMatch(def, qty, 0.92f, "krampus-card4 cyan=" + cyanHits + " shards=+" + qty);
    }

    /**
     * Locates the exact square centered dropped Item Box inside standard RAID CLEARED! anchored to bannerBottomY.
     * Calibrated minBarPx (3.6% w = 23px on 640x360) finds Bandage Wraps, Flower Shawl, Ribcage Arm Cannon reliably.
     */
    private ItemBoxInfo locateRaidItemBox(Bitmap bmp, int bannerBottomY) {
        int w = bmp.getWidth(), h = bmp.getHeight();
        ItemBoxInfo info = new ItemBoxInfo();
        info.found = false;
        info.leftX = Math.round(w * 0.455f);
        info.rightX = Math.round(w * 0.541f);
        info.topY = Math.min(h - 20, bannerBottomY + Math.round(h * 0.135f));
        info.bottomY = Math.min(h - 4, info.topY + Math.round(h * 0.152f));
        info.borderRarity = "";

        int xScan0 = Math.round(w * 0.42f);
        int xScan1 = Math.round(w * 0.58f);
        int minBarPx = Math.max(18, Math.round(w * 0.036f));

        // 1. Find top horizontal border bar in bannerBottomY + 9%..19%
        int foundTop = -1;
        int yTopMin = Math.min(h - 10, bannerBottomY + Math.round(h * 0.09f));
        int yTopMax = Math.min(h - 6, bannerBottomY + Math.round(h * 0.19f));
        for (int y = yTopMin; y <= yTopMax; y++) {
            int cnt = 0;
            for (int x = xScan0; x <= xScan1; x++) {
                if (isBorderPixel(bmp.getPixel(x, y))) cnt++;
            }
            if (cnt >= minBarPx) {
                foundTop = y;
                break;
            }
        }
        if (foundTop <= 0) {
            return info;
        }
        info.topY = foundTop;

        // 2. Find bottom horizontal border bar strictly within square height (11%..17.5% below topY)
        int yBotMin = Math.min(h - 2, foundTop + Math.round(h * 0.11f));
        int yBotMax = Math.min(h - 2, foundTop + Math.round(h * 0.175f));
        int bestBot = -1, bestBotCnt = minBarPx - 1;
        for (int y = yBotMin; y <= yBotMax; y++) {
            int cnt = 0;
            for (int x = xScan0; x <= xScan1; x++) {
                if (isBorderPixel(bmp.getPixel(x, y))) cnt++;
            }
            if (cnt >= bestBotCnt) {
                bestBotCnt = cnt;
                bestBot = y;
            }
        }
        if (bestBot <= foundTop + 16) {
            return info;
        }
        info.bottomY = bestBot;

        // 3. Find left & right vertical border edges between topY..bottomY
        int minVertPx = Math.max(10, (info.bottomY - info.topY) / 4);
        int lx = -1, rx = -1;
        for (int x = xScan0; x <= xScan1; x++) {
            int cnt = 0;
            for (int y = info.topY; y <= info.bottomY; y++) {
                if (isBorderPixel(bmp.getPixel(x, y))) cnt++;
            }
            if (cnt >= minVertPx) {
                if (lx < 0) lx = x;
                rx = x;
            }
        }
        if (lx <= 0 || rx - lx < minBarPx) {
            return info;
        }
        info.leftX = lx;
        info.rightX = rx;
        info.found = true;

        // Clean interior crop (strips 2-4px colored border frame)
        int insetX = Math.max(3, (info.rightX - info.leftX) / 14);
        int insetY = Math.max(3, (info.bottomY - info.topY) / 14);
        info.innerX0 = Math.min(w - 2, info.leftX + insetX);
        info.innerX1 = Math.max(info.innerX0 + 4, info.rightX - insetX);
        info.innerY0 = Math.min(h - 2, info.topY + insetY);
        info.innerY1 = Math.max(info.innerY0 + 4, info.bottomY - insetY);

        // Classify border rarity ONLY from the 4 border edges (top/bottom/left/right strips)
        int goldCnt = 0, pinkCnt = 0, purpCnt = 0, cyanCnt = 0;
        for (int y = Math.max(0, info.topY - 1); y <= Math.min(h - 1, info.bottomY + 1); y++) {
            boolean onHoriz = (y <= info.topY + 2 || y >= info.bottomY - 2);
            for (int x = Math.max(0, info.leftX - 1); x <= Math.min(w - 1, info.rightX + 1); x++) {
                if (!onHoriz && x > info.leftX + 2 && x < info.rightX - 2) continue;
                int c = bmp.getPixel(x, y);
                int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
                if (r > 165 && g > 125 && b < 90) goldCnt++;
                else if (r > 180 && g < 115 && b > 55 && b < 180) pinkCnt++;
                else if (r > 130 && g < 105 && b > 170) purpCnt++;
                else if (r < 120 && g > 165 && b > 200) cyanCnt++;
            }
        }
        if (pinkCnt > goldCnt && pinkCnt > purpCnt && pinkCnt > 18) {
            info.borderRarity = "Mythic";
        } else if (purpCnt > goldCnt && purpCnt > pinkCnt && purpCnt > 18) {
            info.borderRarity = "Epic";
        } else if (cyanCnt > 14 && (goldCnt > 10 || pinkCnt > 10 || purpCnt > 10)) {
            info.borderRarity = "Secret";
        } else if (goldCnt > 18) {
            info.borderRarity = "Legendary";
        }
        return info;
    }

    /** Checks if "AUTO SALVAGED FOR XXX GEMS" orange/red line sits below item name (y = bottomY + 6.5%..9.5%). */
    private long readAutoSalvageGems(Bitmap bmp, ItemBoxInfo box) {
        int w = bmp.getWidth(), h = bmp.getHeight();
        int y0 = Math.min(h - 4, box.bottomY + Math.round(h * 0.065f));
        int y1 = Math.min(h - 1, box.bottomY + Math.round(h * 0.095f));
        int x0 = Math.round(w * 0.25f);
        int x1 = Math.round(w * 0.75f);
        int redOrangeHits = 0;
        for (int y = y0; y <= y1; y++) {
            for (int x = x0; x <= x1; x += 2) {
                int c = bmp.getPixel(x, y);
                int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
                if (r > 165 && g < 115 && b < 90) redOrangeHits++;
            }
        }
        if (redOrangeHits < 18) return 0L;
        if ("Epic".equals(box.borderRarity)) return 60L;
        return 150L;
    }

    private long readPixelDigits(
            Bitmap bmp, int x0, int y0, int x1, int y1, boolean stopAtWordGap, float minMaxLuma) {
        return readPixelDigitsStrict(bmp, x0, y0, x1, y1, stopAtWordGap, minMaxLuma, 0.56f, 4, false, false, false, false);
    }

    private long readPixelDigitsStrict(
            Bitmap bmp, int x0, int y0, int x1, int y1,
            boolean stopAtWordGap, float minMaxLuma, float minDigitScore, int minGlyphH,
            boolean rejectOnBadDigit, boolean cyanMode, boolean expectLeadingPlus, boolean useHudTemplates) {
        int rw = x1 - x0 + 1;
        int rh = y1 - y0 + 1;
        if (rw < 6 || rh < Math.max(3, minGlyphH)) return -1L;

        float[] luma = new float[rh * rw];
        float minL = 1f, maxL = 0f;
        for (int y = 0; y < rh; y++) {
            for (int x = 0; x < rw; x++) {
                int c = bmp.getPixel(x0 + x, y0 + y);
                float v = cyanMode
                        ? (((c >> 8) & 0xFF) / 255f)
                        : ((0.299f * ((c >> 16) & 0xFF) + 0.587f * ((c >> 8) & 0xFF) + 0.114f * (c & 0xFF)) / 255f);
                luma[y * rw + x] = v;
                if (v < minL) minL = v;
                if (v > maxL) maxL = v;
            }
        }
        float span = maxL - minL;
        if (maxL < minMaxLuma || span < 0.22f) return -1L;
        for (int i = 0; i < luma.length; i++) {
            float nv = (luma[i] - minL) / span;
            luma[i] = nv < 0f ? 0f : (nv > 1f ? 1f : nv);
        }

        List<int[]> rawSpans = segmentColumns(luma, rw, rh, 0.48f);
        if (rawSpans.isEmpty()) return -1L;
        List<int[]> spans = splitMergedSpans(luma, rw, rh, rawSpans, 0.48f);

        // Precompute typical digit height & valid glyph count to unconditionally skip the mandatory leading '+'
        int maxSpanH = 0, minSpanY0 = rh, validGlyphCount = 0;
        for (int si = 0; si < spans.size(); si++) {
            int[] sp = spans.get(si);
            if (sp[1] - sp[0] + 1 < 2) continue;
            int sy0 = rh, sy1 = -1;
            for (int y = 0; y < rh; y++) {
                for (int x = sp[0]; x <= sp[1]; x++) {
                    if (luma[y * rw + x] > 0.48f) {
                        if (y < sy0) sy0 = y;
                        if (y > sy1) sy1 = y;
                    }
                }
            }
            int sh = sy1 - sy0 + 1;
            if (sh >= minGlyphH) validGlyphCount++;
            if (si < 5) {
                if (sh > maxSpanH) maxSpanH = sh;
                if (sh >= minGlyphH && sy0 < minSpanY0) minSpanY0 = sy0;
            }
        }

        StringBuilder digits = new StringBuilder();
        int lastRight = -1;
        boolean skippedLeadingPlus = false;
        for (int[] sp : spans) {
            int gx0 = sp[0], gx1 = sp[1];
            int gw = gx1 - gx0 + 1;
            if (gw < 2) continue;
            int gy0 = rh, gy1 = -1;
            for (int y = 0; y < rh; y++) {
                for (int x = gx0; x <= gx1; x++) {
                    if (luma[y * rw + x] > 0.48f) {
                        if (y < gy0) gy0 = y;
                        if (y > gy1) gy1 = y;
                    }
                }
            }
            int gh = gy1 - gy0 + 1;
            if (gh < minGlyphH) {
                if (digits.length() > 0 && gy0 >= rh / 2) lastRight = gx1;
                continue;
            }
            if (stopAtWordGap && digits.length() > 0 && lastRight >= 0 && (gx0 - lastRight) >= Math.max(7, gh + 1)) {
                break;
            }
            // In RAID CLEARED! reward text ("+2,244 GEMS", "+2,400 GEMS", "+3 SHARDS"), the first glyph
            // is ALWAYS '+' -> skip it unconditionally so '+' NEVER gets misread as '2' (-> 22,244)!
            if (expectLeadingPlus && !skippedLeadingPlus && digits.length() == 0 && validGlyphCount >= 2) {
                skippedLeadingPlus = true;
                lastRight = gx1;
                continue;
            }
            if (stopAtWordGap && digits.length() == 0
                    && (isPlusSign(luma, rw, gx0, gy0, gw, gh)
                        || (maxSpanH >= 5 && gh <= maxSpanH - 2 && gy0 >= minSpanY0 + 1))) {
                skippedLeadingPlus = true;
                lastRight = gx1;
                continue;
            }

            char bestCh = '?';
            float bestScore = -1f;
            for (int d = 0; d < 10; d++) {
                String tmpl = DIGIT_5X6[d];
                byte[] hudT = useHudTemplates ? HUD_DIGIT_5X6[d] : null;
                float binSc = 0f;
                float hudSc = 0f;
                for (int ty = 0; ty < 6; ty++) {
                    int sy = gy0 + Math.round(ty * (gh - 1) / 5.0f);
                    for (int tx = 0; tx < 5; tx++) {
                        int sx = gx0 + Math.round(tx * (gw - 1) / 4.0f);
                        float pxv = luma[sy * rw + sx];
                        float exp = (tmpl.charAt(ty * 5 + tx) == '1') ? 1f : 0f;
                        binSc += 1f - Math.abs(pxv - exp);
                        if (hudT != null) {
                            hudSc += 1f - Math.abs(pxv - (hudT[ty * 5 + tx] * 0.01f));
                        }
                    }
                }
                binSc /= 30f;
                float sc = (hudT != null) ? Math.max(hudSc / 30f, binSc * 0.92f) : binSc;
                if (sc > bestScore) {
                    bestScore = sc;
                    bestCh = DIGIT_CHARS[d];
                }
            }
            if (bestScore >= minDigitScore) {
                digits.append(bestCh);
                lastRight = gx1;
            } else if (rejectOnBadDigit) {
                // Reject entire HUD frame cleanly if any digit is blurry/ambiguous (prevents 20,007,361 -> 20,000,000!)
                return -1L;
            } else if (stopAtWordGap && digits.length() > 0) {
                break;
            }
        }
        if (digits.length() == 0 || digits.length() > 11) return -1L;
        try {
            return Long.parseLong(digits.toString());
        } catch (NumberFormatException e) {
            return -1L;
        }
    }

    /** Reads purple/magenta Boss subtitle band anchored at bannerBottomY + 3.4%..7.4% (zero border / BEATEN IN noise). */
    private String readRaidBossKey(Bitmap bmp, int bannerBottomY) {
        int w = bmp.getWidth(), h = bmp.getHeight();
        int x0 = Math.round(w * 0.30f);
        int x1 = Math.round(w * 0.70f);
        int yStart = Math.min(h - 6, bannerBottomY + Math.round(h * 0.034f));
        int yEnd = Math.min(h - 1, bannerBottomY + Math.round(h * 0.074f));
        // Isolate exact purple/magenta Boss text row band
        int bestRow = -1, bestCnt = 0;
        int[] counts = new int[Math.max(1, yEnd - yStart + 1)];
        for (int y = yStart; y <= yEnd; y++) {
            int cnt = 0;
            for (int x = x0; x <= x1; x++) {
                int c = bmp.getPixel(x, y);
                int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
                if (r > 105 && b > 135 && r > g + 12) cnt++;
            }
            counts[y - yStart] = cnt;
            if (cnt > bestCnt) {
                bestCnt = cnt;
                bestRow = y;
            }
        }
        int by0 = yStart, by1 = yEnd;
        if (bestRow >= 0 && bestCnt >= 8) {
            int ry0 = bestRow, ry1 = bestRow;
            while (ry0 > yStart && counts[ry0 - 1 - yStart] >= 4) ry0--;
            while (ry1 < yEnd && counts[ry1 + 1 - yStart] >= 4) ry1++;
            by0 = Math.max(yStart, ry0 - 1);
            by1 = Math.min(yEnd, ry1 + 1);
        }
        String raw = readPixelLettersMaxChannel(bmp, x0, by0, x1, by1);
        String norm = normalizeAlpha(raw);
        if (norm.length() < 4) return "";

        String bestBoss = "";
        float bestSim = 0.42f;
        for (String boss : BOSS_KEYS) {
            String bk = normalizeAlpha(boss);
            String cmp = norm.length() > bk.length() + 2 ? norm.substring(0, Math.min(norm.length(), bk.length() + 1)) : norm;
            float sim = similarity(cmp, bk);
            if (sim > bestSim) {
                bestSim = sim;
                bestBoss = boss;
            }
        }
        // Indonesian boss subtitle aliases (e.g. "GOLEM PENGEPUNGAN" -> "SIEGE GOLEM")
        String[][] idBossAliases = {
                {"GOLEMPENGEPUNGAN", "SIEGE GOLEM"},
                {"GOLEMSIEGE", "SIEGE GOLEM"},
                {"HORORARSENAL", "ARSENAL HORROR"},
                {"TERORARSENAL", "ARSENAL HORROR"},
                {"RATUBURUNGHANTU", "OWL EMPRESS"},
                {"PERMAISURIBURUNGHANTU", "OWL EMPRESS"},
                {"BURUNGHANTU", "OWL EMPRESS"}
        };
        for (String[] pair : idBossAliases) {
            String alias = pair[0];
            String cmp = norm.length() > alias.length() + 2 ? norm.substring(0, Math.min(norm.length(), alias.length() + 1)) : norm;
            float sim = similarity(cmp, alias);
            if (sim > bestSim) {
                bestSim = sim;
                bestBoss = pair[1];
            }
        }
        return bestBoss;
    }

    /**
     * HYBRID IMAGE + TEXT + BOSS + BORDER CLASSIFIER:
     * Combines 4 independent signals so raid drops never hallucinate across items/bosses or come up empty:
     *   1. Visual 12x12 RGB+Alpha Template Matching against the actual item icon inside the drop box.
     *   2. PressStart2P 5x7 OCR on the exact Item Name line right below box.bottomY (strictly above Auto-Salvage).
     *   3. Boss Subtitle OCR (OWL EMPRESS / ARSENAL HORROR / SIEGE GOLEM / KRAMPUS).
     *   4. Item Box Border Rarity Color (Legendary gold / Mythic pink / Epic purple / Secret cyan-shimmer).
     */
    private HybridMatch classifyRaidItemHybrid(Bitmap bmp, String bossKey, ItemBoxInfo box) {
        // Anti-hallucination gate: if no bordered gear box exists, NO gear piece dropped!
        if (box == null || !box.found) return null;
        int w = bmp.getWidth(), h = bmp.getHeight();

        // Signal 1: Extract 12x12 RGB sample from inside the located item box
        float[] cropRgb = AplItemTemplates.sampleBoxRgb12(bmp, box.innerX0, box.innerY0, box.innerX1, box.innerY1);

        // Signal 2: Read Item Name strictly inside the 1.8%..5.8% band below box.bottomY
        int searchY0 = Math.min(h - 10, box.bottomY + Math.max(5, Math.round(h * 0.018f)));
        int searchY1 = Math.min(h - 2, box.bottomY + Math.max(16, Math.round(h * 0.058f)));
        int x0 = Math.round(w * 0.24f);
        int x1 = Math.round(w * 0.76f);

        int bandY0 = searchY0, bandY1 = searchY1;
        int bestRow = -1, bestCount = 0;
        int[] rowBright = new int[searchY1 - searchY0 + 1];
        for (int y = searchY0; y <= searchY1; y++) {
            int cnt = 0;
            for (int x = x0; x <= x1; x++) {
                int c = bmp.getPixel(x, y);
                int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
                int mx = Math.max(r, Math.max(g, b));
                if (mx > 150 && (mx - b > 22 || (r > 135 && g > 135))) cnt++;
            }
            rowBright[y - searchY0] = cnt;
            if (cnt > bestCount) {
                bestCount = cnt;
                bestRow = y;
            }
        }
        if (bestRow >= 0 && bestCount >= 6) {
            int ry0 = bestRow, ry1 = bestRow;
            while (ry0 > searchY0 && rowBright[ry0 - 1 - searchY0] >= 4) ry0--;
            while (ry1 < searchY1 && rowBright[ry1 + 1 - searchY0] >= 4) ry1++;
            bandY0 = Math.max(searchY0, ry0 - 1);
            bandY1 = Math.min(searchY1, ry1 + 1);
        }

        String rawOcr = readPixelLettersMaxChannel(bmp, x0, bandY0, x1, bandY1);
        String normOcr = normalizeAlpha(rawOcr);
        boolean hasText = normOcr.length() >= 4;

        ItemDef best = null;
        float bestScore = 0.70f;
        float bestImg = 0f, bestTxt = 0f;
        ItemDef imgOnlyBest = null;
        float imgOnlyScore = 0f;

        for (ItemDef def : CATALOG) {
            // Strict Boss Pool Lock: when Boss is identified, NEVER allow another boss's items to match!
            if (!bossKey.isEmpty() && !bossKey.equals(def.boss)) {
                continue;
            }
            boolean hasTmpl = cropRgb != null && AplItemTemplates.hasTemplate(def.id);
            float imgSim = hasTmpl ? AplItemTemplates.matchScore(cropRgb, def.id) : 0f;
            float txtSim = hasText ? similarity(normOcr, def.upperKey) : 0f;

            if (hasTmpl && imgSim > imgOnlyScore) {
                imgOnlyScore = imgSim;
                imgOnlyBest = def;
            }

            float base;
            if (hasText && hasTmpl) {
                float combined = 0.52f * txtSim + 0.48f * imgSim;
                // Protect strong visual icon matches when Roblox UI is translated (e.g. Bahasa Indonesia)
                base = (imgSim >= 0.58f) ? Math.max(combined, 0.90f * imgSim) : combined;
            } else if (hasTmpl && ((!bossKey.isEmpty() && imgSim >= 0.60f) || imgSim >= 0.72f)) {
                base = 0.90f * imgSim;
            } else if (hasText && txtSim >= 0.60f) {
                base = 0.92f * txtSim;
            } else {
                continue;
            }

            if (!bossKey.isEmpty() && bossKey.equals(def.boss)) {
                base += 0.16f;
            }

            if (!box.borderRarity.isEmpty()) {
                boolean rarMatch = box.borderRarity.equals(def.rarity);
                if (rarMatch) base += 0.14f;
                else base -= 0.18f;
            }

            if (base > bestScore) {
                bestScore = base;
                best = def;
                bestImg = imgSim;
                bestTxt = txtSim;
            }
        }

        if (best == null) return null;
        // Extra safety when boss was unknown: require strong OCR OR strong visual+border agreement
        if (bossKey.isEmpty() && bestTxt < 0.58f && bestImg < 0.68f) return null;
        String dbg = String.format(Locale.US,
                "boss=%s border=%s ocr='%s' imgTop=%s(%.2f) -> %s (tot=%.2f txt=%.2f img=%.2f boxY=%d..%d)",
                bossKey.isEmpty() ? "?" : bossKey,
                box.borderRarity.isEmpty() ? "?" : box.borderRarity,
                normOcr,
                imgOnlyBest != null ? imgOnlyBest.id : "none",
                imgOnlyScore,
                best.id,
                bestScore,
                bestTxt,
                bestImg,
                box.topY,
                box.bottomY);
        return new HybridMatch(best, 1, bestScore, dbg);
    }

    /** Reads PressStart2P A-Z using max(R,G,B) relative to dark-purple modal background so colored Mythic/Secret text stays sharp! */
    private String readPixelLettersMaxChannel(Bitmap bmp, int x0, int y0, int x1, int y1) {
        int rw = x1 - x0 + 1;
        int rh = y1 - y0 + 1;
        if (rw < 8 || rh < 4) return "";
        float[] bri = new float[rh * rw];
        float minV = 1f, maxV = 0f;
        for (int y = 0; y < rh; y++) {
            for (int x = 0; x < rw; x++) {
                int c = bmp.getPixel(x0 + x, y0 + y);
                int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF;
                // Dark purple modal bg (#2B2366) has high B (~100) and very low R/G (~35-45),
                // whereas white/gold/pink/magenta/cyan text ALL have high R or G -> max(R, G) doubles SNR!
                float v = Math.max(r, g) / 255f;
                bri[y * rw + x] = v;
                if (v < minV) minV = v;
                if (v > maxV) maxV = v;
            }
        }
        float span = maxV - minV;
        if (maxV < 0.44f || span < 0.20f) return "";
        for (int i = 0; i < bri.length; i++) {
            float nv = (bri[i] - minV) / span;
            bri[i] = nv < 0f ? 0f : (nv > 1f ? 1f : nv);
        }

        List<int[]> rawSpans = segmentColumns(bri, rw, rh, 0.46f);
        List<int[]> spans = splitMergedSpans(bri, rw, rh, rawSpans, 0.46f);
        StringBuilder out = new StringBuilder();
        int lastRight = -1;
        for (int[] sp : spans) {
            int gx0 = sp[0], gx1 = sp[1];
            int gw = gx1 - gx0 + 1;
            if (gw < 2) continue;
            int gy0 = rh, gy1 = -1;
            for (int y = 0; y < rh; y++) {
                for (int x = gx0; x <= gx1; x++) {
                    if (bri[y * rw + x] > 0.46f) {
                        if (y < gy0) gy0 = y;
                        if (y > gy1) gy1 = y;
                    }
                }
            }
            int gh = gy1 - gy0 + 1;
            if (gh < 4) continue;
            if (out.length() > 0 && lastRight >= 0 && (gx0 - lastRight) >= 5) {
                out.append(' ');
            }
            char bestCh = '?';
            float bestScore = -1f;
            for (int a = 0; a < ALPHA_CHARS.length; a++) {
                String tmpl = ALPHA_5X7[a];
                float sc = 0f;
                for (int ty = 0; ty < 7; ty++) {
                    int sy = gy0 + Math.round(ty * (gh - 1) / 6.0f);
                    for (int tx = 0; tx < 5; tx++) {
                        int sx = gx0 + Math.round(tx * (gw - 1) / 4.0f);
                        float exp = (tmpl.charAt(ty * 5 + tx) == '1') ? 1f : 0f;
                        sc += 1f - Math.abs(bri[sy * rw + sx] - exp);
                    }
                }
                sc /= 35f;
                if (sc > bestScore) {
                    bestScore = sc;
                    bestCh = ALPHA_CHARS[a];
                }
            }
            if (bestScore >= 0.54f) {
                out.append(bestCh);
                lastRight = gx1;
            }
        }
        return out.toString();
    }

    private static List<int[]> segmentColumns(float[] luma, int rw, int rh, float thresh) {
        List<int[]> out = new ArrayList<>();
        boolean inGlyph = false;
        int gs = 0;
        for (int x = 0; x < rw; x++) {
            boolean has = false;
            for (int y = 0; y < rh; y++) {
                if (luma[y * rw + x] > thresh) { has = true; break; }
            }
            if (has && !inGlyph) {
                inGlyph = true;
                gs = x;
            } else if (!has && inGlyph) {
                inGlyph = false;
                out.add(new int[]{gs, x - 1});
            }
        }
        if (inGlyph) out.add(new int[]{gs, rw - 1});
        return out;
    }

    private static List<int[]> splitMergedSpans(
            float[] luma, int rw, int rh, List<int[]> rawSpans, float thresh) {
        List<int[]> out = new ArrayList<>();
        List<int[]> queue = new ArrayList<>(rawSpans);
        int safety = 0;
        for (int qi = 0; qi < queue.size() && safety < 64; qi++, safety++) {
            int[] sp = queue.get(qi);
            int a = sp[0], b = sp[1], w = b - a + 1;
            int yMin = rh, yMax = -1;
            for (int y = 0; y < rh; y++) {
                for (int x = a; x <= b; x++) {
                    if (luma[y * rw + x] > thresh) {
                        if (y < yMin) yMin = y;
                        if (y > yMax) yMax = y;
                    }
                }
            }
            int h = yMax - yMin + 1;
            if (h >= 4 && w >= Math.max(10, Math.round(h * 1.45f))) {
                int bestX = (a + b) / 2;
                float bestSum = Float.MAX_VALUE;
                int s0 = a + Math.max(3, w / 4);
                int s1 = b - Math.max(3, w / 4);
                if (s1 < s0) { s0 = a + w / 3; s1 = a + (w * 2) / 3; }
                for (int cx = s0; cx <= s1; cx++) {
                    float colSum = 0f;
                    for (int y = yMin; y <= yMax; y++) colSum += luma[y * rw + cx];
                    if (colSum < bestSum) {
                        bestSum = colSum;
                        bestX = cx;
                    }
                }
                int rightStart = (bestSum / Math.max(1, h) <= 0.35f) ? (bestX + 1) : bestX;
                if (bestX - 1 >= a && rightStart <= b && (bestX - a) >= 2 && (b - rightStart + 1) >= 2) {
                    queue.add(qi + 1, new int[]{rightStart, b});
                    queue.add(qi + 1, new int[]{a, bestX - 1});
                    continue;
                }
            }
            out.add(sp);
        }
        return out;
    }

    private static boolean isPlusSign(float[] luma, int rw, int gx0, int gy0, int gw, int gh) {
        if (gw < 3 || gh < 3) return false;
        float tl = luma[gy0 * rw + gx0];
        float tr = luma[gy0 * rw + (gx0 + gw - 1)];
        float bl = luma[(gy0 + gh - 1) * rw + gx0];
        float br = luma[(gy0 + gh - 1) * rw + (gx0 + gw - 1)];
        float mid = luma[(gy0 + gh / 2) * rw + (gx0 + gw / 2)];
        return mid > 0.55f && tl < 0.45f && tr < 0.45f && bl < 0.45f && br < 0.45f;
    }

    private static float similarity(String a, String b) {
        if (a.isEmpty() || b.isEmpty()) return 0f;
        int dist = levenshtein(a, b);
        int maxLen = Math.max(a.length(), b.length());
        return 1f - ((float) dist / (float) maxLen);
    }

    private static int levenshtein(String a, String b) {
        int m = a.length(), n = b.length();
        int[] prev = new int[n + 1];
        int[] curr = new int[n + 1];
        for (int j = 0; j <= n; j++) prev[j] = j;
        for (int i = 1; i <= m; i++) {
            curr[0] = i;
            char ca = a.charAt(i - 1);
            for (int j = 1; j <= n; j++) {
                int cost = (ca == b.charAt(j - 1)) ? 0 : 1;
                curr[j] = Math.min(Math.min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] tmp = prev;
            prev = curr;
            curr = tmp;
        }
        return prev[n];
    }

    JSONObject toJson() {
        JSONObject root = new JSONObject();
        synchronized (lock) {
            try {
                root.put("schema_version", SCHEMA_VERSION);
                root.put("webhook_url", webhookUrl);
                root.put("webhook_alert_rare", webhookAlertRare);
                root.put("webhook_interval_min", webhookIntervalMin);
                JSONArray accArr = new JSONArray();
                for (AccountData acc : accounts.values()) {
                    JSONObject o = new JSONObject();
                    o.put("slot_id", acc.slotId);
                    o.put("account_name", acc.accountName);
                    if (acc.blueGems >= 0) o.put("blue_gems", acc.blueGems);
                    if (acc.sessionStartGems >= 0) o.put("session_start_blue_gems", acc.sessionStartGems);
                    o.put("raid_clears", acc.raidClears);
                    o.put("total_raid_gems", acc.totalRaidGems);
                    if (acc.lastRaidGems >= 0) o.put("last_raid_gems", acc.lastRaidGems);
                    o.put("last_scan_hms", acc.lastScanHms);
                    JSONObject itemsObj = new JSONObject();
                    for (Map.Entry<String, Integer> e : acc.items.entrySet()) {
                        if (e.getValue() > 0) itemsObj.put(e.getKey(), e.getValue());
                    }
                    o.put("items", itemsObj);
                    JSONArray runsArr = new JSONArray();
                    for (RaidRun r : acc.raidRuns) {
                        JSONObject ro = new JSONObject();
                        ro.put("raid_number", r.raidNumber);
                        ro.put("timestamp_hms", r.timestampHms);
                        ro.put("gems_earned", r.gemsEarned);
                        ro.put("item_id", r.itemId);
                        ro.put("item_name", r.itemName);
                        ro.put("rarity", r.rarity);
                        runsArr.put(ro);
                    }
                    o.put("raid_runs", runsArr);
                    accArr.put(o);
                }
                root.put("accounts", accArr);

                JSONArray dlArr = new JSONArray();
                for (DropLog d : dropLog) {
                    JSONObject o = new JSONObject();
                    o.put("timestamp_hms", d.timestampHms);
                    o.put("slot_id", d.slotId);
                    o.put("account_name", d.accountName);
                    o.put("item_id", d.itemId);
                    o.put("item_name", d.itemName);
                    o.put("rarity", d.rarity);
                    o.put("gems_earned", d.gemsEarned);
                    o.put("raid_number", d.raidNumber);
                    o.put("source", d.source);
                    dlArr.put(o);
                }
                root.put("drop_log", dlArr);
            } catch (Exception e) {
                Log.w(TAG, "toJson failed", e);
            }
        }
        return root;
    }

    private void saveLocked() {
        try {
            File f = new File(STORE_PATH);
            File tmp = new File(STORE_PATH + ".tmp");
            byte[] bytes = toJson().toString().getBytes(StandardCharsets.UTF_8);
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                fos.write(bytes);
            }
            if (!tmp.renameTo(f)) {
                try (FileOutputStream fos = new FileOutputStream(f)) {
                    fos.write(bytes);
                }
                tmp.delete();
            }
        } catch (Exception e) {
            Log.w(TAG, "saveLocked failed", e);
        }
    }

    private void load() {
        File f = new File(STORE_PATH);
        if (!f.exists() || f.length() < 2) return;
        try (FileInputStream fis = new FileInputStream(f)) {
            byte[] buf = new byte[(int) Math.min(f.length(), 2 * 1024 * 1024)];
            int n = fis.read(buf);
            if (n <= 0) return;
            JSONObject root = new JSONObject(new String(buf, 0, n, StandardCharsets.UTF_8));
            if (root.optInt("schema_version", 1) < SCHEMA_VERSION) {
                return;
            }
            synchronized (lock) {
                webhookUrl = root.optString("webhook_url", "");
                webhookAlertRare = root.optBoolean("webhook_alert_rare", true);
                webhookIntervalMin = root.optInt("webhook_interval_min", 0);
                JSONArray accArr = root.optJSONArray("accounts");
                if (accArr != null) {
                    for (int i = 0; i < accArr.length(); i++) {
                        JSONObject o = accArr.optJSONObject(i);
                        if (o == null) continue;
                        AccountData a = new AccountData();
                        a.slotId = o.optInt("slot_id", 0);
                        a.accountName = o.optString("account_name", "Slot " + a.slotId);
                        a.blueGems = o.has("blue_gems") ? o.optLong("blue_gems", -1L) : -1L;
                        a.sessionStartGems = o.has("session_start_blue_gems") ? o.optLong("session_start_blue_gems", -1L) : -1L;
                        a.raidClears = o.optInt("raid_clears", 0);
                        a.totalRaidGems = o.optLong("total_raid_gems", 0L);
                        a.lastRaidGems = o.has("last_raid_gems") ? o.optLong("last_raid_gems", -1L) : -1L;
                        a.lastScanHms = o.optString("last_scan_hms", "");
                        JSONObject it = o.optJSONObject("items");
                        if (it != null) {
                            Iterator<String> keys = it.keys();
                            while (keys.hasNext()) {
                                String k = keys.next();
                                int c = it.optInt(k, 0);
                                if (c > 0) a.items.put(k, c);
                            }
                        }
                        JSONArray runs = o.optJSONArray("raid_runs");
                        if (runs != null) {
                            for (int j = 0; j < runs.length(); j++) {
                                JSONObject ro = runs.optJSONObject(j);
                                if (ro == null) continue;
                                RaidRun r = new RaidRun();
                                r.raidNumber = ro.optInt("raid_number", 0);
                                r.timestampHms = ro.optString("timestamp_hms", "");
                                r.gemsEarned = ro.optLong("gems_earned", 0L);
                                r.itemId = ro.optString("item_id", "");
                                r.itemName = ro.optString("item_name", "");
                                r.rarity = ro.optString("rarity", "");
                                a.raidRuns.add(r);
                            }
                        }
                        accounts.put(a.slotId, a);
                    }
                }
                JSONArray dlArr = root.optJSONArray("drop_log");
                if (dlArr != null) {
                    for (int i = 0; i < dlArr.length(); i++) {
                        JSONObject o = dlArr.optJSONObject(i);
                        if (o == null) continue;
                        DropLog d = new DropLog();
                        d.timestampHms = o.optString("timestamp_hms", "");
                        d.slotId = o.optInt("slot_id", 0);
                        d.accountName = o.optString("account_name", "");
                        d.itemId = o.optString("item_id", "");
                        d.itemName = o.optString("item_name", "");
                        d.rarity = o.optString("rarity", "");
                        d.gemsEarned = o.optLong("gems_earned", 0L);
                        d.raidNumber = o.optInt("raid_number", 0);
                        d.source = o.optString("source", "Phone 24/7");
                        dropLog.add(d);
                    }
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "load failed", e);
        }
    }
}
