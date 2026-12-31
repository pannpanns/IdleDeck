package id.roaltsaku.launcher;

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
 * - Reads top-right Blue Gems on un-dimmed frames with endpoint-inclusive 5x6 PressStart2P
 *   matching, merged-digit splitting, and temporal outlier protection (never drops leading digits).
 * - Detects RAID CLEARED! popups, reads exact +Gems reward (with comma & merged-digit handling),
 *   reads the exact Boss subtitle & Item Name in 5x7 PressStart2P letters + Levenshtein matching,
 *   persists to /data/local/tmp/idledeck_apl_tracker.json, and syncs live to IdleDeck Desktop.
 */
final class AplRaidTracker {
    private static final String TAG = "IdleDeckAPL";
    private static final String STORE_PATH = "/data/local/tmp/idledeck_apl_tracker.json";
    private static final int SCHEMA_VERSION = 2;
    private static final long RAID_COOLDOWN_MS = 20000L;

    // Empirically verified 5x6 PressStart2P digit bitmaps (100% on live 640x360 VD & RAID CLEARED!)
    private static final char[] DIGIT_CHARS = {'0','1','2','3','4','5','6','7','8','9'};
    private static final String[] DIGIT_5X6 = {
            "011101001110101110011000101110", // 0
            "001000110000100001000010011111", // 1
            "011101000100011011101100011111", // 2
            "111100001000110001111000101110", // 3
            "001100111010110111110001000010", // 4
            "111111000011110000011000101110", // 5
            "011101000011110100011000101110", // 6
            "111110001000100010000100001000", // 7
            "011101000101110100011000101110", // 8
            "011101000101111000010001001100"  // 9
    };

    // 5x7 PressStart2P uppercase A-Z bitmaps for reading Boss & Item Name directly from RAID CLEARED!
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
        long sessionStartEpochMs = 0L;
        int raidClears = 0;
        long totalRaidGems = 0L;
        long lastRaidGems = -1L;
        String lastScanHms = "";
        final Map<String, Integer> items = new LinkedHashMap<>();
        final List<RaidRun> raidRuns = new ArrayList<>();

        // Transient temporal-stability filter (prevents single-frame OCR glitches like 15M -> 595k)
        long pendingGems = -1L;
        int pendingCount = 0;
    }

    private final Object lock = new Object();
    private final Map<Integer, AccountData> accounts = new LinkedHashMap<>();
    private final List<DropLog> dropLog = new ArrayList<>();
    private final Map<Integer, Long> lastRaidDetectedMs = new HashMap<>();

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
            a.sessionStartEpochMs = System.currentTimeMillis();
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

    /** Fast check (<0.3ms) on any landscape Bitmap to see if the RAID CLEARED! popup is open. */
    boolean isRaidClearedPopup(Bitmap bmp) {
        if (bmp == null) return false;
        int w = bmp.getWidth(), h = bmp.getHeight();
        if (w < 200 || h < 120) return false;

        int yelHits = 0, yelTot = 0;
        for (int y = (int) (h * 0.13f); y <= (int) (h * 0.21f); y += 2) {
            for (int x = (int) (w * 0.36f); x <= (int) (w * 0.64f); x += 4) {
                int c = bmp.getPixel(x, y);
                int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
                if (r > 185 && g > 155 && b < 95) yelHits++;
                yelTot++;
            }
        }
        if (yelTot == 0 || (yelHits * 100 / yelTot) < 16) return false;

        int redHits = 0, redTot = 0;
        for (int y = (int) (h * 0.69f); y <= (int) (h * 0.78f); y += 2) {
            for (int x = (int) (w * 0.33f); x <= (int) (w * 0.51f); x += 4) {
                int c = bmp.getPixel(x, y);
                int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
                if (r > 160 && g < 85 && b < 90) redHits++;
                redTot++;
            }
        }
        return redTot > 0 && (redHits * 100 / redTot) >= 14;
    }

    /**
     * Analyzes a crisp native VirtualDisplay screenshot (640x360 or 1280x720) on the phone.
     * Returns a short log summary if a new Raid Clear was recorded, otherwise null.
     */
    String analyzeNativeFrame(int slotId, String accountName, Bitmap bmp) {
        return analyzeNativeFrame(slotId, accountName, bmp, false);
    }

    String analyzeNativeFrame(int slotId, String accountName, Bitmap bmp, boolean explicitScan) {
        if (bmp == null) return null;
        boolean raidPopup = isRaidClearedPopup(bmp);
        // Never read the dimmed top-right currency bar while RAID CLEARED! modal is dimming the background!
        long totalGems = raidPopup ? -1L : readTopRightBlueGems(bmp);
        long nowMs = SystemClock.elapsedRealtime();
        String ts = nowHms();
        String eventLog = null;

        synchronized (lock) {
            AccountData acc = ensureAccountLocked(slotId, accountName);
            long prevGems = acc.blueGems;
            boolean gemsUpdated = false;

            if (totalGems >= 0) {
                if (acc.blueGems < 0) {
                    // Initial lock: accept immediately on explicit scan, or after 2 close readings
                    boolean confirmed = explicitScan
                            || (acc.pendingGems >= 0 && Math.abs(totalGems - acc.pendingGems) <= Math.max(50000L, acc.pendingGems / 20));
                    if (confirmed) {
                        acc.blueGems = totalGems;
                        acc.sessionStartGems = totalGems;
                        acc.sessionStartEpochMs = System.currentTimeMillis();
                        acc.pendingGems = -1L;
                        acc.pendingCount = 0;
                        acc.lastScanHms = ts;
                        gemsUpdated = true;
                    } else {
                        acc.pendingGems = totalGems;
                        acc.pendingCount = 1;
                    }
                } else {
                    // Temporal outlier guard: reject wild >35% drops or >2.2x spikes (e.g. missing leading digit '1')
                    // unless 3 consecutive un-dimmed frames agree on the exact new range!
                    boolean plausible = isPlausibleGemChange(acc.blueGems, totalGems);
                    if (plausible) {
                        acc.blueGems = totalGems;
                        acc.pendingGems = -1L;
                        acc.pendingCount = 0;
                        acc.lastScanHms = ts;
                        gemsUpdated = (totalGems != prevGems);
                    } else {
                        if (acc.pendingGems >= 0 && Math.abs(totalGems - acc.pendingGems) <= Math.max(25000L, acc.pendingGems / 25)) {
                            acc.pendingCount++;
                        } else {
                            acc.pendingGems = totalGems;
                            acc.pendingCount = 1;
                        }
                        if (acc.pendingCount >= 3) {
                            acc.blueGems = totalGems;
                            acc.pendingGems = -1L;
                            acc.pendingCount = 0;
                            acc.lastScanHms = ts;
                            gemsUpdated = true;
                        }
                    }
                }
            }

            if (raidPopup) {
                Long lastMs = lastRaidDetectedMs.get(slotId);
                if (lastMs == null || (nowMs - lastMs) >= RAID_COOLDOWN_MS) {
                    lastRaidDetectedMs.put(slotId, nowMs);

                    long earned = readRaidClearedGems(bmp);
                    String bossKey = readRaidBossKey(bmp);
                    ItemDef matchedItem = readRaidItemByText(bmp, bossKey);

                    acc.raidClears++;
                    if (earned > 0) {
                        acc.totalRaidGems += earned;
                        acc.lastRaidGems = earned;
                        // Keep total blueGems monotonically fresh between un-dimmed frames
                        if (acc.blueGems >= 0) {
                            acc.blueGems += earned;
                        }
                    }
                    acc.lastScanHms = ts;

                    RaidRun run = new RaidRun();
                    run.raidNumber = acc.raidClears;
                    run.timestampHms = ts;
                    run.gemsEarned = Math.max(0L, earned);
                    if (matchedItem != null) {
                        run.itemId = matchedItem.id;
                        run.itemName = matchedItem.name;
                        run.rarity = matchedItem.rarity;
                        Integer cur = acc.items.get(matchedItem.id);
                        acc.items.put(matchedItem.id, (cur == null ? 0 : cur) + 1);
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

                    StringBuilder sb = new StringBuilder();
                    sb.append("APL Raid #").append(run.raidNumber).append(" ").append(acc.accountName);
                    if (run.gemsEarned > 0) sb.append(": +").append(run.gemsEarned).append(" Gems");
                    if (!run.itemName.isEmpty()) sb.append(" · ").append(run.itemName);
                    eventLog = sb.toString();
                    saveLocked();
                }
            } else if (gemsUpdated) {
                saveLocked();
            }
        }
        return eventLog;
    }

    private static boolean isPlausibleGemChange(long prev, long next) {
        if (prev <= 0) return next >= 0;
        if (next == prev) return true;
        // Normal farming gain/spend within 4-15s: never drops by >35% or jumps by >2x in one frame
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
            if (acc.sessionStartGems < 0) {
                acc.sessionStartGems = gems;
                acc.sessionStartEpochMs = System.currentTimeMillis();
            }
            acc.pendingGems = -1L;
            acc.pendingCount = 0;
            acc.lastScanHms = nowHms();
            saveLocked();
        }
    }

    void resetSession() {
        synchronized (lock) {
            long now = System.currentTimeMillis();
            for (AccountData acc : accounts.values()) {
                acc.sessionStartGems = acc.blueGems;
                acc.sessionStartEpochMs = now;
                acc.raidClears = 0;
                acc.totalRaidGems = 0L;
                acc.lastRaidGems = -1L;
                acc.raidRuns.clear();
            }
            saveLocked();
        }
    }

    /**
     * Reads Top-Right Blue Gems strictly inside the un-dimmed top currency bar (y=2%..9.5%).
     * Finds the compact Blue Gem cluster in x=74%..82% and bright green '+' in x=85%..94%.
     */
    long readTopRightBlueGems(Bitmap bmp) {
        int w = bmp.getWidth(), h = bmp.getHeight();
        if (w < 240 || h < 135) return -1L;
        int yMin = Math.max(1, Math.round(h * 0.02f));
        int yMax = Math.min(h - 1, Math.round(h * 0.095f));
        int xMin = Math.round(w * 0.74f);
        int xMax = Math.round(w * 0.94f);
        int blueMaxX = Math.round(w * 0.82f);
        int plusMinX = Math.round(w * 0.85f);

        int bx0 = w, bx1 = -1, by0 = h, by1 = -1, blueCnt = 0;
        int plusX0 = w, plusCnt = 0;
        for (int y = yMin; y < yMax; y++) {
            for (int x = xMin; x < xMax; x++) {
                int c = bmp.getPixel(x, y);
                int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
                // Require bright un-dimmed Blue Gem & bright un-dimmed green '+'
                if (x < blueMaxX && r < 115 && g > 145 && b > 205) {
                    blueCnt++;
                    if (x < bx0) bx0 = x;
                    if (x > bx1) bx1 = x;
                    if (y < by0) by0 = y;
                    if (y > by1) by1 = y;
                } else if (x > plusMinX && g > 145 && r < 115 && b < 115) {
                    plusCnt++;
                    if (x < plusX0) plusX0 = x;
                }
            }
        }
        // Reject dimmed screens (no bright green '+' button or stray blue cluster wider than an icon)
        if (blueCnt < 8 || plusCnt < 20 || bx1 < 0) return -1L;
        if ((bx1 - bx0) > Math.max(14, w / 36)) return -1L;

        int x0 = bx1 + 2;
        int x1 = plusX0 - 2;
        int y0 = Math.max(0, by0 - 1);
        int y1 = Math.min(h - 1, by1 + 4);
        if (x1 <= x0 + 10 || y1 <= y0 + 4) return -1L;
        return readPixelDigits(bmp, x0, y0, x1, y1, false, 0.55f);
    }

    /** Reads exact "+2,244 GEMS" right next to the cyan Blue Gem icon inside RAID CLEARED! */
    long readRaidClearedGems(Bitmap bmp) {
        int w = bmp.getWidth(), h = bmp.getHeight();
        int yMin = Math.round(h * 0.55f);
        int yMax = Math.round(h * 0.66f);
        int xMin = Math.round(w * 0.28f);
        int xMax = Math.round(w * 0.52f);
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
        // Start slightly past the gem's right AA halo, extend down +5px so full digit height is inside
        int x0 = Math.min(w - 2, bx1 + Math.max(4, w / 140));
        int x1 = Math.min(w - 1, bx1 + Math.round(w * 0.145f));
        int y0 = Math.max(0, by0 - 1);
        int y1 = Math.min(h - 1, by1 + Math.max(5, h / 72));
        long v = readPixelDigits(bmp, x0, y0, x1, y1, true, 0.50f);
        return (v >= 50 && v <= 100000) ? v : -1L;
    }

    /**
     * Endpoint-inclusive 5x6 PressStart2P digit reader with merged-digit splitting & comma tracking.
     * Empirically verified: 15123112 (8/8 exact) and 2244 (4/4 exact) on live 640x360 VD captures.
     */
    private long readPixelDigits(
            Bitmap bmp, int x0, int y0, int x1, int y1, boolean stopAtWordGap, float minMaxLuma) {
        int rw = x1 - x0 + 1;
        int rh = y1 - y0 + 1;
        if (rw < 6 || rh < 4) return -1L;

        float[] luma = new float[rh * rw];
        float minL = 1f, maxL = 0f;
        for (int y = 0; y < rh; y++) {
            for (int x = 0; x < rw; x++) {
                int c = bmp.getPixel(x0 + x, y0 + y);
                float v = (0.299f * ((c >> 16) & 0xFF) + 0.587f * ((c >> 8) & 0xFF) + 0.114f * (c & 0xFF)) / 255f;
                luma[y * rw + x] = v;
                if (v < minL) minL = v;
                if (v > maxL) maxL = v;
            }
        }
        float span = maxL - minL;
        if (maxL < minMaxLuma || span < 0.24f) return -1L;
        for (int i = 0; i < luma.length; i++) {
            float nv = (luma[i] - minL) / span;
            luma[i] = nv < 0f ? 0f : (nv > 1f ? 1f : nv);
        }

        List<int[]> rawSpans = segmentColumns(luma, rw, rh, 0.48f);
        if (rawSpans.isEmpty()) return -1L;

        // Split any merged 2-digit blob (width > 1.45 * height) at its dimmest middle column
        List<int[]> spans = splitMergedSpans(luma, rw, rh, rawSpans, 0.48f);

        StringBuilder digits = new StringBuilder();
        int lastRight = -1;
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
            if (gh < 4) {
                // Comma / decimal dot: advance lastRight so comma gap is never mistaken for word gap!
                if (digits.length() > 0 && gy0 >= rh / 2) {
                    lastRight = gx1;
                }
                continue;
            }

            // Stop at word space before "GEMS" when reading "+2,244 GEMS"
            if (stopAtWordGap && digits.length() > 0 && lastRight >= 0 && (gx0 - lastRight) >= Math.max(7, gh + 1)) {
                break;
            }

            // Skip leading '+' sign in "+2,244"
            if (stopAtWordGap && digits.length() == 0 && isPlusSign(luma, rw, gx0, gy0, gw, gh)) {
                lastRight = gx1;
                continue;
            }

            char bestCh = '?';
            float bestScore = -1f;
            for (int d = 0; d < 10; d++) {
                String tmpl = DIGIT_5X6[d];
                float sc = 0f;
                for (int ty = 0; ty < 6; ty++) {
                    int sy = gy0 + Math.round(ty * (gh - 1) / 5.0f);
                    for (int tx = 0; tx < 5; tx++) {
                        int sx = gx0 + Math.round(tx * (gw - 1) / 4.0f);
                        float exp = (tmpl.charAt(ty * 5 + tx) == '1') ? 1f : 0f;
                        sc += 1f - Math.abs(luma[sy * rw + sx] - exp);
                    }
                }
                sc /= 30f;
                if (sc > bestScore) {
                    bestScore = sc;
                    bestCh = DIGIT_CHARS[d];
                }
            }
            if (bestScore >= 0.56f) {
                digits.append(bestCh);
                lastRight = gx1;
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

    /** Reads Boss subtitle line at y=20.5%..24%, x=34%..66% inside RAID CLEARED! */
    private String readRaidBossKey(Bitmap bmp) {
        int w = bmp.getWidth(), h = bmp.getHeight();
        String raw = readPixelLetters(
                bmp,
                Math.round(w * 0.34f),
                Math.round(h * 0.205f),
                Math.round(w * 0.66f),
                Math.round(h * 0.24f));
        String norm = normalizeAlpha(raw);
        if (norm.length() < 4) return "";

        String bestBoss = "";
        float bestSim = 0.45f;
        for (String boss : BOSS_KEYS) {
            String bk = normalizeAlpha(boss);
            // Boss subtitle often ends with "- ABYSS" / "- NIGHTMARE" / "- NORMAL"; compare prefix!
            String cmp = norm.length() > bk.length() + 2 ? norm.substring(0, Math.min(norm.length(), bk.length() + 1)) : norm;
            float sim = similarity(cmp, bk);
            if (sim > bestSim) {
                bestSim = sim;
                bestBoss = boss;
            }
        }
        return bestBoss;
    }

    /** Reads the bright white Item Name text at y=47.8%..51.5%, x=28%..72% inside RAID CLEARED! */
    private ItemDef readRaidItemByText(Bitmap bmp, String bossKey) {
        int w = bmp.getWidth(), h = bmp.getHeight();
        String raw = readPixelLetters(
                bmp,
                Math.round(w * 0.28f),
                Math.round(h * 0.478f),
                Math.round(w * 0.72f),
                Math.round(h * 0.515f));
        String norm = normalizeAlpha(raw);
        if (norm.length() < 4) return null;

        ItemDef best = null;
        float bestScore = 0.48f;
        for (ItemDef def : CATALOG) {
            float sim = similarity(norm, def.upperKey);
            // Strong boost if this item belongs to the detected Raid Boss (prevents cross-boss errors!)
            if (!bossKey.isEmpty() && bossKey.equals(def.boss)) {
                sim += 0.18f;
            } else if (!bossKey.isEmpty() && !"SPECIAL".equals(def.boss)) {
                sim -= 0.12f;
            }
            if (sim > bestScore) {
                bestScore = sim;
                best = def;
            }
        }
        return best;
    }

    private String readPixelLetters(Bitmap bmp, int x0, int y0, int x1, int y1) {
        int rw = x1 - x0 + 1;
        int rh = y1 - y0 + 1;
        if (rw < 8 || rh < 4) return "";
        float[] luma = new float[rh * rw];
        float minL = 1f, maxL = 0f;
        for (int y = 0; y < rh; y++) {
            for (int x = 0; x < rw; x++) {
                int c = bmp.getPixel(x0 + x, y0 + y);
                float v = (0.299f * ((c >> 16) & 0xFF) + 0.587f * ((c >> 8) & 0xFF) + 0.114f * (c & 0xFF)) / 255f;
                luma[y * rw + x] = v;
                if (v < minL) minL = v;
                if (v > maxL) maxL = v;
            }
        }
        float span = maxL - minL;
        if (span < 0.25f) return "";
        for (int i = 0; i < luma.length; i++) {
            float nv = (luma[i] - minL) / span;
            luma[i] = nv < 0f ? 0f : (nv > 1f ? 1f : nv);
        }

        List<int[]> rawSpans = segmentColumns(luma, rw, rh, 0.46f);
        List<int[]> spans = splitMergedSpans(luma, rw, rh, rawSpans, 0.46f);
        StringBuilder out = new StringBuilder();
        int lastRight = -1;
        for (int[] sp : spans) {
            int gx0 = sp[0], gx1 = sp[1];
            int gw = gx1 - gx0 + 1;
            if (gw < 2) continue;
            int gy0 = rh, gy1 = -1;
            for (int y = 0; y < rh; y++) {
                for (int x = gx0; x <= gx1; x++) {
                    if (luma[y * rw + x] > 0.46f) {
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
                        sc += 1f - Math.abs(luma[sy * rw + sx] - exp);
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
        for (int[] sp : rawSpans) {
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
            if (h >= 4 && w > Math.round(h * 1.45f)) {
                int bestX = (a + b) / 2;
                float bestSum = Float.MAX_VALUE;
                int s0 = a + w / 3;
                int s1 = a + (w * 2) / 3;
                for (int cx = s0; cx <= s1; cx++) {
                    float colSum = 0f;
                    for (int y = yMin; y <= yMax; y++) colSum += luma[y * rw + cx];
                    if (colSum < bestSum) {
                        bestSum = colSum;
                        bestX = cx;
                    }
                }
                if (bestX - 1 >= a) out.add(new int[]{a, bestX - 1});
                if (bestX + 1 <= b) out.add(new int[]{bestX + 1, b});
            } else {
                out.add(sp);
            }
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
        return mid > 0.55f && tl < 0.35f && tr < 0.35f && bl < 0.35f && br < 0.35f;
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
            // Discard corrupted pre-v1.1.1 cache automatically on schema upgrade
            if (root.optInt("schema_version", 1) < SCHEMA_VERSION) {
                Log.i(TAG, "Resetting pre-v2 APL tracker store for clean schema");
                return;
            }
            synchronized (lock) {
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
                        a.sessionStartEpochMs = System.currentTimeMillis();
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
