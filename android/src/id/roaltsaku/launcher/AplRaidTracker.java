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
 * Reads top-right Blue Gems via PressStart2P 5x6 bitmap matching, detects the RAID CLEARED!
 * popup, extracts per-raid Gems (+2,244, +1,800, ...) & dropped raid item via 4x4 RGB icon
 * fingerprints, persists to /data/local/tmp/idledeck_apl_tracker.json, and syncs to Desktop.
 */
final class AplRaidTracker {
    private static final String TAG = "IdleDeckAPL";
    private static final String STORE_PATH = "/data/local/tmp/idledeck_apl_tracker.json";
    private static final long RAID_COOLDOWN_MS = 20000L;

    // Exact 5x6 PressStart2P digit bitmaps (verified 8/8 = 100% on live 640x360 Anime Pixel Legends VD)
    private static final char[] DIGIT_CHARS = {'0','1','2','3','4','5','6','7','8','9'};
    private static final String[] DIGIT_5X6 = {
            "011101001110101110011000101110", // 0
            "011000110001100011000110011110", // 1
            "011101000100011011101100011111", // 2
            "111100001000110001111000101110", // 3
            "001100101010010111110001000010", // 4
            "111101000011111000011000101110", // 5
            "011101000011110100011000101110", // 6
            "111110001000100010000100001000", // 7
            "011101000101110100011000101110", // 8
            "011101000101111000010001001100"  // 9
    };

    static final class ItemSig {
        final String id;
        final String name;
        final String rarity;
        final int[] rgb4x4;

        ItemSig(String id, String name, String rarity, int[] rgb4x4) {
            this.id = id;
            this.name = name;
            this.rarity = rarity;
            this.rgb4x4 = rgb4x4;
        }
    }

    // 20 official Anime Pixel Legends raid drop visual signatures (4x4 RGB averaged over inner icon art)
    private static final ItemSig[] ITEM_SIGS = new ItemSig[]{
            new ItemSig("arsenal_horrors_maw", "Arsenal Horror's Maw", "Secret", new int[]{53,45,58,72,61,72,84,71,79,47,36,59,59,50,60,129,113,103,133,116,102,51,42,56,57,46,64,98,81,69,94,75,63,85,71,70,45,34,59,56,40,47,55,42,47,56,46,62}),
            new ItemSig("arsenal_horror_rifle", "Arsenal Horror Rifle", "Mythic", new int[]{45,34,59,45,34,59,53,42,63,47,37,55,45,34,59,77,64,78,114,99,95,44,37,46,55,47,62,74,63,62,77,63,61,50,38,52,46,37,54,44,33,58,46,36,56,49,37,58}),
            new ItemSig("arsenal_horror_heart", "Arsenal Horror Heart", "Mythic", new int[]{44,33,57,61,47,53,62,48,54,46,35,58,49,39,54,105,79,80,106,80,81,47,38,52,67,52,63,103,75,73,111,78,78,65,52,61,44,33,55,61,48,58,66,53,62,45,35,57}),
            new ItemSig("ribcage_arm_cannon", "Ribcage Arm Cannon", "Legendary", new int[]{45,34,59,53,43,63,77,66,71,76,60,69,49,38,61,105,93,91,83,68,63,54,46,51,69,59,70,83,69,70,79,67,65,41,32,50,38,32,41,51,42,46,47,35,58,45,34,59}),
            new ItemSig("ribcage_plate", "Ribcage Plate", "Legendary", new int[]{71,59,69,65,57,62,65,58,61,71,59,68,72,60,65,125,111,102,130,115,106,72,62,63,68,56,66,117,104,97,118,102,96,69,58,65,43,34,54,63,53,56,62,53,55,45,35,54}),
            new ItemSig("bullet_belt", "Bullet Belt", "Epic", new int[]{45,34,58,45,37,46,43,37,45,67,51,58,44,35,49,38,31,43,55,47,54,86,67,58,47,40,49,50,42,53,88,69,56,66,51,56,50,43,53,66,51,46,72,56,55,45,34,58}),
            new ItemSig("bone_scope_visor", "Bone Scope Visor", "Epic", new int[]{45,34,59,45,36,55,61,51,64,59,48,66,80,68,78,74,64,68,98,86,84,82,71,73,77,55,61,84,74,75,52,43,49,55,47,49,44,34,55,41,32,52,42,33,52,43,33,54}),
            new ItemSig("staff_of_seven_jewels", "Staff of Seven Jewels", "Secret", new int[]{45,34,59,93,67,57,110,74,44,45,34,58,52,39,57,124,82,49,122,93,50,51,43,57,45,34,59,55,40,58,56,40,54,45,34,59,45,34,59,56,39,54,60,42,55,45,34,59}),
            new ItemSig("frostbite_katana", "Frostbite Katana", "Mythic", new int[]{45,34,59,45,34,59,45,34,59,70,71,93,45,34,59,45,34,59,65,63,86,71,75,98,49,42,67,70,84,111,61,65,93,45,34,59,38,44,78,49,48,74,45,34,59,45,34,59}),
            new ItemSig("crimson_core", "Crimson Core", "Legendary", new int[]{51,39,58,84,65,45,86,64,43,54,42,57,61,44,50,150,48,45,131,26,22,60,43,48,54,39,51,151,34,26,147,33,25,53,36,47,45,34,59,80,37,38,79,37,35,44,34,58}),
            new ItemSig("shroud_of_the_supreme", "Shroud of the Supreme", "Legendary", new int[]{45,33,58,46,28,47,47,28,49,45,33,58,42,27,52,49,34,40,49,33,39,41,28,53,37,26,46,40,12,51,40,12,51,38,26,47,42,28,52,54,19,70,53,18,69,40,27,51}),
            new ItemSig("tome_of_the_dead", "Tome of the Dead", "Legendary", new int[]{80,62,74,95,51,69,103,47,84,69,50,53,113,95,98,110,34,123,141,34,154,58,29,71,84,70,80,120,77,73,87,26,96,109,80,58,56,42,65,106,60,88,109,81,90,84,64,60}),
            new ItemSig("mask_of_the_owl_empress", "Mask of the Owl Empress", "Secret", new int[]{58,34,77,66,51,94,62,55,93,33,25,63,86,55,89,116,70,87,117,78,97,35,21,49,55,27,63,116,75,84,88,53,67,23,10,45,24,12,46,29,14,32,17,4,21,14,7,37}),
            new ItemSig("bladed_arm", "Bladed Arm", "Mythic", new int[]{44,12,20,44,12,19,45,11,19,98,68,76,49,13,23,58,14,26,139,32,68,161,123,130,70,31,42,151,27,69,106,10,45,60,11,28,108,84,94,99,58,74,50,10,24,47,12,19}),
            new ItemSig("crystal_cloak", "Crystal Cloak", "Mythic", new int[]{48,14,22,101,67,80,110,47,67,71,39,49,78,29,46,127,81,100,122,71,88,117,58,78,93,15,44,142,18,56,112,9,49,122,16,52,77,14,36,113,14,49,105,8,45,99,12,40}),
            new ItemSig("flower_shawl", "Flower Shawl", "Legendary", new int[]{66,28,31,102,32,61,98,29,62,79,34,39,119,27,56,149,28,50,151,34,57,127,28,50,95,34,61,135,38,71,138,29,66,102,28,54,57,30,24,71,23,36,76,30,40,60,28,22}),
            new ItemSig("bandage_wraps", "Bandage Wraps", "Legendary", new int[]{49,31,21,98,65,72,93,56,64,78,54,49,112,84,80,201,167,170,191,152,151,116,83,82,117,88,92,161,125,130,179,140,141,147,108,109,61,44,37,119,98,97,120,95,92,121,95,88}),
            new ItemSig("fused_devil_scythe", "Fused Devil Scythe", "Secret", new int[]{44,33,58,69,80,104,75,60,90,54,27,57,84,97,113,128,76,54,114,50,56,66,37,67,58,51,68,50,33,61,56,26,60,45,33,58,47,33,59,79,32,49,71,37,51,45,34,59}),
            new ItemSig("crown_of_the_black_eclipse", "Crown of the Black Eclipse", "Secret", new int[]{45,34,59,57,36,64,45,32,57,45,35,59,53,31,57,80,52,71,48,31,56,54,33,61,54,30,57,111,81,93,60,30,60,55,29,56,40,26,48,46,32,54,44,29,52,46,31,55}),
            new ItemSig("cloud_lotus_throne", "Cloud Lotus Throne", "Secret", new int[]{45,34,59,58,43,56,85,59,42,46,34,57,70,56,76,138,99,68,135,88,35,98,75,68,146,120,106,126,78,53,118,69,44,159,134,132,62,43,51,137,117,123,106,81,75,47,35,60})
    };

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

    private static ItemSig findItem(String id) {
        if (id == null) return null;
        for (ItemSig s : ITEM_SIGS) {
            if (s.id.equals(id)) return s;
        }
        return null;
    }

    private static String fallbackItemName(String id) {
        if ("glacier_leash".equals(id)) return "Glacier Leash";
        if ("krampus_unit".equals(id)) return "Krampus (Fighter)";
        if ("frost_shards".equals(id)) return "Frost Shards";
        ItemSig s = findItem(id);
        return s != null ? s.name : id;
    }

    private static String fallbackItemRarity(String id) {
        if ("glacier_leash".equals(id)) return "Secret";
        if ("krampus_unit".equals(id)) return "Mythic";
        if ("frost_shards".equals(id)) return "Event";
        ItemSig s = findItem(id);
        return s != null ? s.rarity : "Legendary";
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

    /** Fast check (<0.3ms) on any landscape Bitmap to see if the RAID CLEARED! popup is open. */
    boolean isRaidClearedPopup(Bitmap bmp) {
        if (bmp == null) return false;
        int w = bmp.getWidth(), h = bmp.getHeight();
        if (w < 200 || h < 120) return false;

        // 1. Yellow gold RAID CLEARED! banner at x=36%..64%, y=13%..21%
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

        // 2. Red STOP AUTO button at x=33%..51%, y=69%..78%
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
     * Analyzes a crisp native VirtualDisplay screenshot (e.g. 640x360 or 1280x720) on the phone.
     * Returns a short log summary if a new Raid Clear was recorded, otherwise null.
     */
    String analyzeNativeFrame(int slotId, String accountName, Bitmap bmp) {
        if (bmp == null) return null;
        long totalGems = readTopRightBlueGems(bmp);
        boolean raidPopup = isRaidClearedPopup(bmp);
        long nowMs = SystemClock.elapsedRealtime();
        String ts = nowHms();
        String eventLog = null;

        synchronized (lock) {
            AccountData acc = ensureAccountLocked(slotId, accountName);
            long prevGems = acc.blueGems;
            if (totalGems >= 0) {
                acc.blueGems = totalGems;
                if (acc.sessionStartGems < 0) {
                    acc.sessionStartGems = totalGems;
                }
                acc.lastScanHms = ts;
            }

            if (raidPopup) {
                Long lastMs = lastRaidDetectedMs.get(slotId);
                if (lastMs == null || (nowMs - lastMs) >= RAID_COOLDOWN_MS) {
                    lastRaidDetectedMs.put(slotId, nowMs);
                    long popupGems = readRaidClearedGems(bmp);
                    long earned = popupGems;
                    if (earned <= 0 && totalGems >= 0 && prevGems >= 0) {
                        long delta = totalGems - prevGems;
                        if (delta >= 50 && delta <= 60000) {
                            earned = delta;
                        }
                    }
                    ItemSig matchedItem = matchRaidClearedItem(bmp);

                    acc.raidClears++;
                    if (earned > 0) {
                        acc.totalRaidGems += earned;
                        acc.lastRaidGems = earned;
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
            } else if (totalGems >= 0 && totalGems != prevGems) {
                saveLocked();
            }
        }
        return eventLog;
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
                DropLog dl = new DropLog();
                dl.timestampHms = nowHms();
                dl.slotId = slotId;
                dl.accountName = acc.accountName;
                dl.itemId = itemId;
                dl.itemName = fallbackItemName(itemId);
                dl.rarity = fallbackItemRarity(itemId);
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
            acc.lastScanHms = nowHms();
            saveLocked();
        }
    }

    void resetSession() {
        synchronized (lock) {
            for (AccountData acc : accounts.values()) {
                acc.sessionStartGems = acc.blueGems;
                acc.raidClears = 0;
                acc.totalRaidGems = 0L;
                acc.lastRaidGems = -1L;
                acc.raidRuns.clear();
            }
            saveLocked();
        }
    }

    /** Reads Top-Right Blue Gems strictly inside the top currency bar (y=2%..9.5%, x=70%..94%). */
    long readTopRightBlueGems(Bitmap bmp) {
        int w = bmp.getWidth(), h = bmp.getHeight();
        if (w < 240 || h < 135) return -1L;
        int yMin = Math.max(1, Math.round(h * 0.02f));
        int yMax = Math.min(h - 1, Math.round(h * 0.095f));
        int xMin = Math.round(w * 0.70f);
        int xMax = Math.round(w * 0.94f);
        int blueMaxX = Math.round(w * 0.84f);
        int plusMinX = Math.round(w * 0.85f);

        int bx1 = -1, by0 = h, by1 = -1, blueCnt = 0;
        int plusX0 = w, plusCnt = 0;
        for (int y = yMin; y < yMax; y++) {
            for (int x = xMin; x < xMax; x++) {
                int c = bmp.getPixel(x, y);
                int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
                if (x < blueMaxX && r < 115 && g > 140 && b > 200) {
                    blueCnt++;
                    if (x > bx1) bx1 = x;
                    if (y < by0) by0 = y;
                    if (y > by1) by1 = y;
                } else if (x > plusMinX && g > 145 && r < 120 && b < 120) {
                    plusCnt++;
                    if (x < plusX0) plusX0 = x;
                }
            }
        }
        if (blueCnt < 4 || bx1 < 0) return -1L;
        int x0 = bx1 + 2;
        int x1 = (plusCnt >= 4 && plusX0 > x0 + 10) ? (plusX0 - 2) : Math.min(w - 1, Math.round(w * 0.91f));
        int y0 = Math.max(0, by0 - 2);
        int y1 = Math.min(h - 1, by1 + 3);
        if (x1 <= x0 + 6 || y1 <= y0 + 3) return -1L;
        return readPixelDigits(bmp, x0, y0, x1, y1, false);
    }

    /** Reads "+2,244 GEMS" right next to the cyan Blue Gem icon inside the RAID CLEARED! modal. */
    long readRaidClearedGems(Bitmap bmp) {
        int w = bmp.getWidth(), h = bmp.getHeight();
        int yMin = Math.round(h * 0.53f);
        int yMax = Math.round(h * 0.65f);
        int xMin = Math.round(w * 0.30f);
        int xMax = Math.round(w * 0.52f);
        int bx1 = -1, by0 = h, by1 = -1, cnt = 0;
        for (int y = yMin; y < yMax; y++) {
            for (int x = xMin; x < xMax; x++) {
                int c = bmp.getPixel(x, y);
                int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
                if (r < 110 && g > 145 && b > 200) {
                    cnt++;
                    if (x > bx1) bx1 = x;
                    if (y < by0) by0 = y;
                    if (y > by1) by1 = y;
                }
            }
        }
        if (cnt < 4 || bx1 < 0) return -1L;
        int x0 = bx1 + 2;
        int x1 = Math.min(w - 1, bx1 + Math.round(w * 0.14f));
        int y0 = Math.max(0, by0 - 3);
        int y1 = Math.min(h - 1, by1 + 3);
        long v = readPixelDigits(bmp, x0, y0, x1, y1, true);
        return (v >= 20 && v <= 100000) ? v : -1L;
    }

    /**
     * Exact PressStart2P 5x6 normalized grayscale digit reader.
     * If stopAtWordGap is true, stops reading as soon as a word space (before "GEMS") is encountered.
     */
    private long readPixelDigits(Bitmap bmp, int x0, int y0, int x1, int y1, boolean stopAtWordGap) {
        int rw = x1 - x0 + 1;
        int rh = y1 - y0 + 1;
        if (rw < 6 || rh < 4) return -1L;

        float[][] luma = new float[rh][rw];
        float minL = 1f, maxL = 0f;
        for (int y = 0; y < rh; y++) {
            for (int x = 0; x < rw; x++) {
                int c = bmp.getPixel(x0 + x, y0 + y);
                float v = (0.299f * ((c >> 16) & 0xFF) + 0.587f * ((c >> 8) & 0xFF) + 0.114f * (c & 0xFF)) / 255f;
                luma[y][x] = v;
                if (v < minL) minL = v;
                if (v > maxL) maxL = v;
            }
        }
        float span = maxL - minL;
        if (span < 0.22f) return -1L;
        for (int y = 0; y < rh; y++) {
            for (int x = 0; x < rw; x++) {
                float nv = (luma[y][x] - minL) / span;
                luma[y][x] = nv < 0f ? 0f : (nv > 1f ? 1f : nv);
            }
        }

        // Segment vertical columns with normalized brightness > 0.48
        List<int[]> spans = new ArrayList<>();
        boolean inGlyph = false;
        int gs = 0;
        for (int x = 0; x < rw; x++) {
            boolean has = false;
            for (int y = 0; y < rh; y++) {
                if (luma[y][x] > 0.48f) { has = true; break; }
            }
            if (has && !inGlyph) {
                inGlyph = true;
                gs = x;
            } else if (!has && inGlyph) {
                inGlyph = false;
                spans.add(new int[]{gs, x - 1});
            }
        }
        if (inGlyph) spans.add(new int[]{gs, rw - 1});
        if (spans.isEmpty()) return -1L;

        StringBuilder digits = new StringBuilder();
        int lastRight = -1;
        for (int[] sp : spans) {
            int gx0 = sp[0], gx1 = sp[1];
            int gw = gx1 - gx0 + 1;
            int gy0 = rh, gy1 = -1;
            for (int y = 0; y < rh; y++) {
                for (int x = gx0; x <= gx1; x++) {
                    if (luma[y][x] > 0.48f) {
                        if (y < gy0) gy0 = y;
                        if (y > gy1) gy1 = y;
                    }
                }
            }
            int gh = gy1 - gy0 + 1;
            if (gh < 4) continue; // skip commas & stray dots

            // Stop at word space before "GEMS" when reading "+2,244 GEMS"
            if (stopAtWordGap && digits.length() > 0 && lastRight >= 0 && (gx0 - lastRight) > Math.max(5, gh)) {
                break;
            }

            // Skip leading '+' glyph in "+2,244" (centered cross with empty corners)
            if (stopAtWordGap && digits.length() == 0 && isPlusSign(luma, gx0, gy0, gw, gh)) {
                lastRight = gx1;
                continue;
            }

            char bestCh = '?';
            float bestScore = -1f;
            for (int d = 0; d < 10; d++) {
                String tmpl = DIGIT_5X6[d];
                float sc = 0f;
                for (int ty = 0; ty < 6; ty++) {
                    int sy = gy0 + (ty * gh) / 6;
                    if (sy > gy1) sy = gy1;
                    for (int tx = 0; tx < 5; tx++) {
                        int sx = gx0 + (tx * gw) / 5;
                        if (sx > gx1) sx = gx1;
                        float exp = (tmpl.charAt(ty * 5 + tx) == '1') ? 1f : 0f;
                        sc += 1f - Math.abs(luma[sy][sx] - exp);
                    }
                }
                sc /= 30f;
                if (sc > bestScore) {
                    bestScore = sc;
                    bestCh = DIGIT_CHARS[d];
                }
            }
            if (bestScore >= 0.62f) {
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

    private boolean isPlusSign(float[][] luma, int gx0, int gy0, int gw, int gh) {
        if (gw < 3 || gh < 3) return false;
        float tl = luma[gy0][gx0];
        float tr = luma[gy0][gx0 + gw - 1];
        float bl = luma[gy0 + gh - 1][gx0];
        float br = luma[gy0 + gh - 1][gx0 + gw - 1];
        float mid = luma[gy0 + gh / 2][gx0 + gw / 2];
        return mid > 0.6f && tl < 0.35f && tr < 0.35f && bl < 0.35f && br < 0.35f;
    }

    /** Matches the centered dropped item icon inside RAID CLEARED! using 4x4 RGB color fingerprint + border rarity. */
    private ItemSig matchRaidClearedItem(Bitmap bmp) {
        int w = bmp.getWidth(), h = bmp.getHeight();
        // Locate bright rarity border around the centered item square (x=42%..58%, y=27%..47%)
        int bx0 = w, bx1 = -1, by0 = h, by1 = -1;
        int goldCnt = 0, pinkCnt = 0, purpCnt = 0;
        for (int y = Math.round(h * 0.27f); y <= Math.round(h * 0.47f); y++) {
            for (int x = Math.round(w * 0.42f); x <= Math.round(w * 0.58f); x++) {
                int c = bmp.getPixel(x, y);
                int r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
                boolean isGold = r > 175 && g > 135 && b < 85;
                boolean isPink = r > 190 && g < 105 && b > 65 && b < 165;
                boolean isPurp = r > 135 && g < 100 && b > 170;
                if (isGold || isPink || isPurp) {
                    if (isGold) goldCnt++;
                    if (isPink) pinkCnt++;
                    if (isPurp) purpCnt++;
                    if (x < bx0) bx0 = x;
                    if (x > bx1) bx1 = x;
                    if (y < by0) by0 = y;
                    if (y > by1) by1 = y;
                }
            }
        }
        if (bx1 - bx0 < 14 || by1 - by0 < 14) return null;

        String detectedRarity = "";
        if (pinkCnt > goldCnt && pinkCnt > purpCnt && pinkCnt > 12) detectedRarity = "Mythic";
        else if (purpCnt > goldCnt && purpCnt > pinkCnt && purpCnt > 12) detectedRarity = "Epic";
        else if (goldCnt > 12) detectedRarity = "Gold"; // Legendary or Secret

        // Inset past the border to sample the inner artwork on a 4x4 grid
        int inset = Math.max(2, (bx1 - bx0) / 10);
        int ix0 = bx0 + inset, iy0 = by0 + inset;
        int iw = Math.max(4, (bx1 - bx0) - inset * 2);
        int ih = Math.max(4, (by1 - by0) - inset * 2);
        int[] sample = new int[48];
        for (int gy = 0; gy < 4; gy++) {
            for (int gx = 0; gx < 4; gx++) {
                long sr = 0, sg = 0, sb = 0;
                int cnt = 0;
                int sx0 = ix0 + (gx * iw) / 4;
                int sx1 = ix0 + ((gx + 1) * iw) / 4;
                int sy0 = iy0 + (gy * ih) / 4;
                int sy1 = iy0 + ((gy + 1) * ih) / 4;
                for (int y = sy0; y < Math.max(sy0 + 1, sy1); y++) {
                    for (int x = sx0; x < Math.max(sx0 + 1, sx1); x++) {
                        int c = bmp.getPixel(x, y);
                        sr += (c >> 16) & 0xFF;
                        sg += (c >> 8) & 0xFF;
                        sb += c & 0xFF;
                        cnt++;
                    }
                }
                int idx = (gy * 4 + gx) * 3;
                sample[idx] = (int) (sr / Math.max(1, cnt));
                sample[idx + 1] = (int) (sg / Math.max(1, cnt));
                sample[idx + 2] = (int) (sb / Math.max(1, cnt));
            }
        }

        ItemSig best = null;
        long bestDist = Long.MAX_VALUE;
        for (ItemSig sig : ITEM_SIGS) {
            if ("Mythic".equals(detectedRarity) && !"Mythic".equals(sig.rarity)) continue;
            if ("Epic".equals(detectedRarity) && !"Epic".equals(sig.rarity)) continue;
            if ("Gold".equals(detectedRarity) && !("Legendary".equals(sig.rarity) || "Secret".equals(sig.rarity))) continue;
            long dist = 0;
            for (int i = 0; i < 48; i++) {
                long d = sample[i] - sig.rgb4x4[i];
                dist += d * d;
            }
            if (dist < bestDist) {
                bestDist = dist;
                best = sig;
            }
        }
        return best;
    }

    JSONObject toJson() {
        JSONObject root = new JSONObject();
        synchronized (lock) {
            try {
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
