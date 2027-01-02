package id.pannpanns.idledeck;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.view.Surface;
import android.os.IBinder;
import android.view.MotionEvent;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import android.os.Binder;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Parcel;
import android.os.RemoteException;
import android.os.SystemClock;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.Timer;
import java.util.TimerTask;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class IdleDeckEngine extends Binder {
    private static final String TAG = "IdleDeckEngine";
    private static final String ROBLOX_PKG = "com.roblox.client";
    private static final String ROBLOX_LAUNCHER = "com.roblox.client/.startup.LauncherAliasMain";
    private static final String OUR_OVERLAY_REGEX =
            "^(300x534/130|400x712/168|480x270/130|540x960/200|720x1280/240|960x540/200)(;(300x534/130|400x712/168|480x270/130|540x960/200|720x1280/240|960x540/200))*$";
    private static final int MAX_HISTORY = 40;

    private static final Pattern USER_INFO_PAT =
            Pattern.compile("UserInfo\\{(\\d+):([^:}]+):[^}]+\\}(.*)");
    private static final Pattern TASK_MIUI_PAT =
            Pattern.compile("^    \\* Task.*[:=]([a-zA-Z0-9._]+)(?:/[^\\s}]*)?\\s+U=(\\d+)\\s+StackId=(\\d+)\\b");
    private static final Pattern RESUMED_PAT =
            Pattern.compile("mResumedActivity:.*\\bu(\\d+)\\s+([a-zA-Z0-9._]+)/");
    private static final Pattern ACT_RECORD_PAT =
            Pattern.compile("ActivityRecord\\{[0-9a-f]+\\s+u(\\d+)\\s+([a-zA-Z0-9._]+)/([^\\s}]+)\\s+t(\\d+)\\}");
    private static final Pattern PS_PAT =
            Pattern.compile("^(\\d+)\\s+(\\d+)\\s+(\\d+)\\s+([a-zA-Z0-9._]+)(:[a-zA-Z0-9._]+)?$");
    private static final Pattern MEM_PAT =
            Pattern.compile("TOTAL PSS:\\s+(\\d+).*TOTAL SWAP PSS:\\s+(\\d+)");
    private static final Pattern OVERLAY_DISPLAY_ID_PAT =
            Pattern.compile("mDisplayId=(\\d+)");
    private static final Pattern OVERLAY_NUM_PAT =
            Pattern.compile("mPrimaryDisplayDevice=Overlay #(\\d+)");

    private static final class SlotInfo {
        final int slotId;
        final int userId;
        final String pkg;
        final String defaultName;
        final boolean userRunning;
        final boolean isCustom;
        int taskId = -1;
        int displayId = -1;
        boolean resumed = false;
        int pid = -1;
        boolean hasRoblox;

        SlotInfo(int slotId, int userId, String pkg, String defaultName, boolean userRunning, boolean isCustom) {
            this.slotId = slotId;
            this.userId = userId;
            this.pkg = pkg;
            this.defaultName = defaultName;
            this.userRunning = userRunning;
            this.isCustom = isCustom;
        }
    }

    private Context ctx;
    private HandlerThread frameThread;
    private Handler frameHandler;
    private final Random random = new Random();

    private final List<SlotInfo> slots = new ArrayList<>();
    private final List<SlotInfo> cachedBaseSlots = new ArrayList<>();
    private final Map<Integer, SlotInfo> slotById = new HashMap<>();
    private final Map<Integer, String> packageByUid = new HashMap<>();
    private final Map<String, SlotInfo> slotByKey = new HashMap<>();
    private final Set<String> trackedPackages = ConcurrentHashMap.newKeySet();
    private final Set<String> customPackages = new LinkedHashSet<>();
    private final Map<String, String> resolvedLauncherCache = new HashMap<>();

    private final Map<Integer, VirtualDisplay> vdMap = new HashMap<>();
    private final Map<Integer, ImageReader> sinkMap = new HashMap<>();
    private final Map<Integer, Integer> overlayDisplayIds = new HashMap<>();
    private final Map<Integer, String> slotAliases = new HashMap<>();
    private final Map<Integer, int[]> ramCache = new HashMap<>();
    private final Map<Integer, Long> ramCacheTime = new HashMap<>();

    private final Map<Integer, String> lastTrimMap = new HashMap<>();
    private final Map<Integer, Long> nextTrimAllowed = new HashMap<>();
    private final ArrayDeque<String> history = new ArrayDeque<>();

    private long lastDiscoverMs = 0L;
    private boolean overlayExpectedActive = true;

    private int vdProfile = Protocol.VD_COMPACT;
    private int overlayPreset = Protocol.OVERLAY_MEDIUM;
    private volatile int currentFpsCap = 120;
    private boolean fpsLoaded = false;
    private double cachedCpuTempC = -1.0;
    private double cachedCpuUsagePct = -1.0;
    private double cachedBatTempC = -1.0;
    private int cachedBatteryPct = -1;
    private long cachedMemTotalKib = 0L;
    private long cachedMemAvailKib = 0L;
    private long prevCpuTotal = -1L;
    private long prevCpuIdle = -1L;
    private long lastTempReadMs = 0L;
    private long lastCpuMemReadMs = 0L;
    private boolean configRestored = false;
    private final Map<Integer, Long> remoteDownTimes = new ConcurrentHashMap<>();


    private int trimSeconds = 0;
    private int trimRound = 0;
    private Timer trimTimer;

    private static String formatTrim(int sec) {
        if (sec <= 0) return "Mati";
        if (sec < 60) return sec + "d";
        return (sec % 60 == 0) ? (sec / 60) + "m" : sec + "d";
    }

    private boolean watchdogEnabled = false;
    private final List<Integer> watchdogSlots = new ArrayList<>();
    private String watchdogUri = "";
    private Timer watchdogTimer;
    private final Map<Integer, Long> watchdogLastAttempt = new HashMap<>();
    private final Map<Integer, Integer> watchdogRetries = new HashMap<>();

    private int antiAfkMinutes = 0;
    private int antiAfkMode = Protocol.AFK_MODE_JUMP;
    private Timer antiAfkTimer;

    private String webhookUrl = "";
    private int webhookMinutes = 0;
    private Timer webhookTimer;
    private volatile String lastWebhookStatus = "Belum aktif";
    private volatile boolean webhookBusy = false;

    private boolean autoDockEnabled = false;
    private Timer autoDockTimer;
    private final Map<Integer, Long> showGraceUntilMs = new HashMap<>();
    private volatile long watchdogPausedUntilMs = 0L;

    private final AplRaidTracker aplTracker = new AplRaidTracker();
    private Timer aplTimer;
    private final Map<Integer, Long> aplLastNativeScanMs = new ConcurrentHashMap<>();
    private final Set<Integer> aplInFlight = ConcurrentHashMap.newKeySet();
    private final ExecutorService aplScanPool = Executors.newFixedThreadPool(4);

    public IdleDeckEngine() {
        trackedPackages.add(ROBLOX_PKG);
        startAplTrackerTimer();
    }

    private Bitmap captureAplCrispBitmap(Preview p) {
        if (p == null || p.display <= 0) return null;
        if (p.source != null && p.source.getWidth() >= 560 && p.source.getHeight() >= 300) {
            p.aplInterestUntilMs = SystemClock.uptimeMillis() + 4000L;
            Bitmap ram = capturePreviewRamBitmap(p);
            if (ram != null) return ram;
        }
        return captureDisplayBitmap(String.valueOf(p.display));
    }

    private void startAplTrackerTimer() {
        if (aplTimer != null) return;
        aplTimer = new Timer("IdleDeckApl24x7", true);
        aplTimer.scheduleAtFixedRate(new TimerTask() {
            @Override
            public void run() {
                try {
                    if (previews.isEmpty()) return;
                    long now = SystemClock.elapsedRealtime();
                    for (Map.Entry<Integer, Preview> entry : previews.entrySet()) {
                        final int sid = entry.getKey();
                        final Preview p = entry.getValue();
                        if (p == null || p.display <= 0) continue;
                        final String acctName = displayNameFor(sid);
                        aplTracker.syncAccountName(sid, acctName);
                        Long last = aplLastNativeScanMs.get(sid);
                        boolean periodicDue = (last == null || (now - last) >= 700L);
                        if (!periodicDue) continue;
                        if (!aplInFlight.add(sid)) continue;
                        aplLastNativeScanMs.put(sid, now);
                        aplScanPool.execute(new Runnable() {
                            @Override
                            public void run() {
                                try {
                                    Bitmap bmp = captureAplCrispBitmap(p);
                                    if (bmp != null) {
                                        try {
                                            String logLine = aplTracker.analyzeNativeFrame(sid, acctName, bmp);
                                            if (logLine != null) record(logLine);
                                        } finally {
                                            bmp.recycle();
                                        }
                                    }
                                } catch (Throwable t) {
                                    Log.e("IdleDeckAPL", "APL scan worker error slot=" + sid, t);
                                } finally {
                                    aplInFlight.remove(sid);
                                }
                            }
                        });
                    }
                    aplTracker.maybeSendPeriodicWebhook();
                } catch (Throwable t) {
                    Log.e("IdleDeckAPL", "startAplTrackerTimer error", t);
                }
            }
        }, 1200L, 700L);
    }

    private void handleAplAction(String payload) {
        if (payload == null) return;
        String p = payload.trim();
        if (p.equals("scan")) {
            for (Map.Entry<Integer, Preview> entry : previews.entrySet()) {
                final int sid = entry.getKey();
                final Preview pv = entry.getValue();
                if (pv == null || pv.display <= 0) continue;
                final String acctName = displayNameFor(sid);
                aplScanPool.execute(new Runnable() {
                    @Override
                    public void run() {
                        Bitmap bmp = captureAplCrispBitmap(pv);
                        if (bmp != null) {
                            try {
                                String logLine = aplTracker.analyzeNativeFrame(sid, acctName, bmp, true);
                                if (logLine != null) record(logLine);
                            } finally {
                                bmp.recycle();
                            }
                        }
                    }
                });
            }
        } else if (p.startsWith("scan:")) {
            try {
                final int sid = Integer.parseInt(p.substring(5).trim());
                final Preview pv = previews.get(sid);
                if (pv != null && pv.display > 0) {
                    final String acctName = displayNameFor(sid);
                    aplScanPool.execute(new Runnable() {
                        @Override
                        public void run() {
                            Bitmap bmp = captureAplCrispBitmap(pv);
                            if (bmp != null) {
                                try {
                                    String logLine = aplTracker.analyzeNativeFrame(sid, acctName, bmp, true);
                                    if (logLine != null) record(logLine);
                                } finally {
                                    bmp.recycle();
                                }
                            }
                        }
                    });
                }
            } catch (Exception ignored) {}
        } else if (p.startsWith("item:")) {
            String[] parts = p.split(":");
            if (parts.length >= 4) {
                try {
                    int sid = Integer.parseInt(parts[1]);
                    String itemId = parts[2];
                    int delta = Integer.parseInt(parts[3]);
                    aplTracker.adjustItem(sid, displayNameFor(sid), itemId, delta);
                } catch (Exception ignored) {}
            }
        } else if (p.startsWith("gems:")) {
            String[] parts = p.split(":");
            if (parts.length >= 3) {
                try {
                    int sid = Integer.parseInt(parts[1]);
                    long gems = Long.parseLong(parts[2]);
                    aplTracker.setManualGems(sid, displayNameFor(sid), gems);
                } catch (Exception ignored) {}
            }
        } else if (p.equals("reset")) {
            aplTracker.resetSession();
            record("APL raid & gems session reset");
        } else if (p.startsWith("wh_cfg:")) {
            // Format: wh_cfg:<intervalMin>:<alertRare01>:<url>
            String rest = p.substring(7);
            int c1 = rest.indexOf(':');
            int c2 = c1 >= 0 ? rest.indexOf(':', c1 + 1) : -1;
            if (c1 > 0 && c2 > c1) {
                try {
                    int mins = Integer.parseInt(rest.substring(0, c1).trim());
                    boolean alert = "1".equals(rest.substring(c1 + 1, c2).trim());
                    String url = rest.substring(c2 + 1).trim();
                    boolean changed = aplTracker.setWebhookConfig(url, alert, mins);
                    if (changed) {
                        record("APL webhook synced (alert=" + (alert ? "ON" : "OFF") + ", interval=" + mins + "m)");
                    }
                } catch (Exception ignored) {}
            }
        } else if (p.equals("wh_send")) {
            aplTracker.sendSummaryWebhookAsync();
            record("APL inventory webhook report sent");
        }
    }

    public IdleDeckEngine(Context context) {
        this();
        this.ctx = context;
    }

    private static int computeSlotId(int userId, String pkg) {
        if (ROBLOX_PKG.equals(pkg)) {
            return userId;
        }
        return 10000 + ((userId + ":" + pkg).hashCode() & 0x0FFFFFFF);
    }

    private static String slotKey(int userId, String pkg) {
        return userId + ":" + pkg;
    }

    private Context shellContext() throws Exception {
        if (ctx == null) {
            Class<?> atClass = Class.forName("android.app.ActivityThread");
            Object at = atClass.getMethod("currentActivityThread").invoke(null);
            if (at == null) {
                at = atClass.getMethod("systemMain").invoke(null);
            }
            ctx = (Context) atClass.getMethod("getSystemContext").invoke(at);
        }
        return ctx.createPackageContext("com.android.shell", 0);
    }

    private void ensureFrameHandler() {
        if (frameThread == null) {
            frameThread = new HandlerThread("IdleDeckFrames");
            frameThread.start();
            frameHandler = new Handler(frameThread.getLooper());
        }
    }

    private String cmd(String... argv) throws IOException {
        ProcessBuilder pb = new ProcessBuilder(argv).redirectErrorStream(true);
        pb.environment().remove("CLASSPATH");
        Process p = pb.start();
        StringBuilder sb = new StringBuilder();
        boolean isDumpsys = argv.length >= 2 && "/system/bin/dumpsys".equals(argv[0]);
        String dumpTarget = isDumpsys ? argv[1] : "";

        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (!isDumpsys || keepDumpsysLine(dumpTarget, line)) {
                    sb.append(line).append('\n');
                }
            }
        }
        int code;
        try {
            code = p.waitFor();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Perintah terhenti");
        }
        if (code != 0) {
            String msg = sb.toString().trim();
            if (msg.length() > 280) msg = msg.substring(0, 280);
            throw new IOException("Perintah Android gagal (" + code + "): " + msg);
        }
        return sb.toString();
    }

    private boolean keepDumpsysLine(String target, String line) {
        if ("activity".equals(target)) {
            if (line.startsWith("Display #") || line.contains("mResumedActivity:")) return true;
            if (!line.contains("* Hist #") && !line.contains("Activities=[") && !line.contains("* Task")) return false;
            for (String pkg : trackedPackages) {
                if (line.contains(pkg)) return true;
            }
            return false;
        }
        if ("meminfo".equals(target)) {
            return line.contains("TOTAL PSS:");
        }
        if ("usb".equals(target)) {
            return line.trim().startsWith("connected=");
        }
        if ("display".equals(target)) {
            return line.contains("mDisplayId=")
                    || line.contains("mPrimaryDisplayDevice=")
                    || line.contains("DisplayDeviceInfo");
        }
        if ("battery".equals(target)) {
            String t = line.trim();
            return t.startsWith("level:")
                    || t.startsWith("temperature:")
                    || t.startsWith("AC powered:")
                    || t.startsWith("USB powered:");
        }
        return true;
    }

    private static final String MV = "com.multiverseapp";
    private static final String BB64 = "top.niunaijun.blackboxa64";
    private static final String BB = "top.niunaijun.blackboxa";

    private static int blackBoxIndex(String pkg) {
        if (pkg == null || pkg.length() != 25) return -1;
        if (!pkg.startsWith("top.niunaijun.blackbox") || !pkg.endsWith("64")) return -1;
        char c = pkg.charAt(22);
        return (c >= 'a' && c <= 'j') ? (c - 'a') + 1 : -1;
    }

    private static boolean isBlackBox(String pkg) {
        return blackBoxIndex(pkg) > 0 || BB.equals(pkg);
    }

    private String defaultSlotName(int userId, String pkg) {
        if (ROBLOX_PKG.equals(pkg)) {
            if (userId == 0) return "Utama";
            if (userId == 999) return "XSpace";
            return "Roblox u" + userId;
        }
        if ("multi.parallel.dualspace.cloner".equals(pkg)) {
            return userId == 999 ? "Multi Parallel (XSpace)" : "Multi Parallel";
        }
        int bbIdx = blackBoxIndex(pkg);
        if (bbIdx > 0) return "BlackBox " + bbIdx;
        if (BB.equals(pkg)) return userId == 999 ? "BlackBox (XSpace)" : "BlackBox";
        if (MV.equals(pkg)) return userId == 999 ? "Multiverse (XSpace)" : "Multiverse (Utama)";
        if ("com.excelliance.multiaccounts".equals(pkg)) {
            return userId == 999 ? "MA (XSpace)" : "MA (Utama)";
        }
        String last = pkg;
        int dot = pkg.lastIndexOf('.');
        if (dot >= 0 && dot < pkg.length() - 1) {
            last = pkg.substring(dot + 1);
        }
        if (last.length() > 1) {
            last = Character.toUpperCase(last.charAt(0)) + last.substring(1);
        }
        return userId == 999 ? (last + " (XSpace)") : last;
    }

    private String displayNameFor(int slotId) {
        String custom = slotAliases.get(slotId);
        if (custom != null && !custom.trim().isEmpty()) return custom.trim();
        SlotInfo s = slotById.get(slotId);
        return s != null ? s.defaultName : ("Slot " + slotId);
    }

    private void discoverSlots(boolean force) throws IOException {
        long now = SystemClock.elapsedRealtime();
        if (!force && !cachedBaseSlots.isEmpty() && (now - lastDiscoverMs) < 60000L) {
            slots.clear();
            slotById.clear();
            slotByKey.clear();
            for (SlotInfo base : cachedBaseSlots) {
                SlotInfo copy = new SlotInfo(base.slotId, base.userId, base.pkg, base.defaultName, base.userRunning, base.isCustom);
                slots.add(copy);
                slotById.put(copy.slotId, copy);
                slotByKey.put(slotKey(copy.userId, copy.pkg), copy);
            }
            return;
        }

        String usersOut = cmd("/system/bin/pm", "list", "users");
        List<int[]> users = new ArrayList<>();
        for (String line : usersOut.split("\n")) {
            Matcher m = USER_INFO_PAT.matcher(line);
            if (!m.find()) continue;
            int uid = Integer.parseInt(m.group(1));
            boolean isRunning = m.group(3) != null && m.group(3).contains("running");
            users.add(new int[]{uid, isRunning ? 1 : 0});
        }

        List<SlotInfo> found = new ArrayList<>();
        Set<String> seenKeys = new HashSet<>();
        trackedPackages.clear();
        packageByUid.clear();
        trackedPackages.add(ROBLOX_PKG);

        for (int[] u : users) {
            int uid = u[0];
            boolean isRunning = u[1] == 1;
            String pkgOut;
            try {
                pkgOut = cmd("/system/bin/pm", "list", "packages", "-U", "--user", String.valueOf(uid));
            } catch (IOException ignored) {
                continue;
            }
            Set<String> installedForUser = new HashSet<>();
            for (String pl : pkgOut.split("\n")) {
                String t = pl.trim();
                if (t.startsWith("package:")) {
                    String[] fields = t.substring(8).trim().split(" uid:", 2);
                    String name = fields[0].trim();
                    installedForUser.add(name);
                    if (fields.length == 2 && (customPackages.contains(name) || name.contains("roblox"))) {
                        try { packageByUid.put(Integer.parseInt(fields[1].trim()), name); }
                        catch (NumberFormatException ignored) {}
                    }
                }
            }

            // 1. Auto-detect all packages containing "roblox" (official + any cloned Roblox APK)
            List<String> matched = new ArrayList<>();
            for (String p : installedForUser) {
                String low = p.toLowerCase(Locale.US);
                if (low.contains("roblox") && !p.equals("id.pannpanns.idledeck")) {
                    matched.add(p);
                }
            }
            Collections.sort(matched);
            for (String p : matched) {
                String k = slotKey(uid, p);
                if (seenKeys.add(k)) {
                    int sid = computeSlotId(uid, p);
                    boolean isCustom = customPackages.contains(p);
                    found.add(new SlotInfo(sid, uid, p, defaultSlotName(uid, p), isRunning, isCustom));
                    trackedPackages.add(p);
                }
            }

            // 2. Add user-selected custom clone/container apps on Owner, MIUI XSpace, and Work Profile
            if (uid == 0 || uid == 999 || isRunning) {
                for (String cp : customPackages) {
                    // BlackBox64 hardcodes user 0 inside registerReceiver hook and crashes on uid != 0 (XSpace).
                    if (isBlackBox(cp) && uid != 0) continue;
                    if (installedForUser.contains(cp)) {
                        String k = slotKey(uid, cp);
                        if (seenKeys.add(k)) {
                            int sid = computeSlotId(uid, cp);
                            found.add(new SlotInfo(sid, uid, cp, defaultSlotName(uid, cp), isRunning, true));
                            trackedPackages.add(cp);
                        }
                    }
                }
            }
        }

        boolean hasBlackBoxPack = false;
        for (SlotInfo s : found) {
            if (blackBoxIndex(s.pkg) > 0 && s.userId == 0) { hasBlackBoxPack = true; break; }
        }
        if (hasBlackBoxPack) {
            // Replace MIUI XSpace (u999) slots when BlackBox64 clones are active so Fit All stays uniform with zero chooser popups.
            List<SlotInfo> filtered = new ArrayList<>();
            for (SlotInfo s : found) {
                if (s.userId == 999) continue;
                filtered.add(s);
            }
            found = filtered;
        }

        Collections.sort(found, new Comparator<SlotInfo>() {
            @Override
            public int compare(SlotInfo a, SlotInfo b) {
                int oa = slotOrder(a);
                int ob = slotOrder(b);
                if (oa != ob) return Integer.compare(oa, ob);
                return a.pkg.compareTo(b.pkg);
            }

            private int slotOrder(SlotInfo s) {
                if (s.userId == 0 && ROBLOX_PKG.equals(s.pkg)) return 0;
                int bbIdx = blackBoxIndex(s.pkg);
                if (bbIdx > 0 && s.userId == 0) return bbIdx; // 1..10
                if (s.userId == 999 && ROBLOX_PKG.equals(s.pkg)) return 11;
                if (MV.equals(s.pkg) || "com.excelliance.multiaccounts".equals(s.pkg)) return s.userId == 0 ? 12 : 13;
                if (BB.equals(s.pkg)) return s.userId == 0 ? 14 : 15;
                if ("multi.parallel.dualspace.cloner".equals(s.pkg)) return s.userId == 0 ? 16 : 17;
                if (s.userId == 0) return 20;
                return 21 + s.userId;
            }
        });

        if (found.size() > Protocol.MAX_SLOTS)
            found.subList(Protocol.MAX_SLOTS, found.size()).clear();
        lastDiscoverMs = now;
        cachedBaseSlots.clear();
        slots.clear();
        slotById.clear();
        slotByKey.clear();
        for (SlotInfo s : found) {
            cachedBaseSlots.add(new SlotInfo(s.slotId, s.userId, s.pkg, s.defaultName, s.userRunning, s.isCustom));
            slots.add(s);
            slotById.put(s.slotId, s);
            slotByKey.put(slotKey(s.userId, s.pkg), s);
        }
    }

    private String listInstalledThirdPartyPackages() throws IOException {
        String out = cmd("/system/bin/pm", "list", "packages", "-3", "--user", "0");
        List<String> pkgs = new ArrayList<>();
        for (String line : out.split("\n")) {
            String t = line.trim();
            if (!t.startsWith("package:")) continue;
            String pkg = t.substring(8).trim();
            if (pkg.isEmpty() || pkg.equals("id.pannpanns.idledeck") || pkg.equals(ROBLOX_PKG)
                    || pkg.equals("moe.shizuku.privileged.api")) continue;
            pkgs.add(pkg);
        }
        Collections.sort(pkgs);
        JSONArray arr = new JSONArray();
        for (String p : pkgs) arr.put(p);
        return arr.toString();
    }

    private void setCustomPackages(String payloadJson) throws Exception {
        customPackages.clear();
        if (payloadJson != null && !payloadJson.trim().isEmpty()) {
            JSONArray arr = new JSONArray(payloadJson);
            for (int i = 0; i < arr.length(); i++) {
                String p = arr.optString(i, "").trim();
                if (!p.isEmpty() && !p.equals(ROBLOX_PKG) && !p.equals("id.pannpanns.idledeck")) {
                    customPackages.add(p);
                }
            }
        }
        lastDiscoverMs = 0L;
        record("Daftar App Klon diperbarui (" + customPackages.size() + " kustom)");
    }

    private String resolveLauncherComponent(int userId, String pkg) {
        if (ROBLOX_PKG.equals(pkg)) return ROBLOX_LAUNCHER;
        String key = userId + ":" + pkg;
        String cached = resolvedLauncherCache.get(key);
        if (cached != null) return cached;
        try {
            String out = cmd("/system/bin/cmd", "package", "resolve-activity", "--brief",
                    "--user", String.valueOf(userId),
                    "-a", "android.intent.action.MAIN",
                    "-c", "android.intent.category.LAUNCHER",
                    pkg);
            for (String line : out.split("\n")) {
                String t = line.trim();
                if (t.contains("/") && t.startsWith(pkg)) {
                    resolvedLauncherCache.put(key, t);
                    return t;
                }
            }
        } catch (Exception ignored) {}
        return "";
    }

    private void loadFpsCapIfNeeded() {
        if (fpsLoaded) return;
        try {
            String peak = cmd("/system/bin/settings", "get", "system", "peak_refresh_rate").trim();
            if (peak.matches("\\d+(\\.\\d+)?")) {
                currentFpsCap = Math.round(Float.parseFloat(peak));
            } else {
                String user = cmd("/system/bin/settings", "get", "system", "user_refresh_rate").trim();
                if (user.matches("\\d+(\\.\\d+)?")) {
                    currentFpsCap = Math.round(Float.parseFloat(user));
                }
            }
            fpsLoaded = true;
        } catch (Exception ignored) {}
    }

    private void setFpsCap(int fps) throws IOException {
        if (fps < 5 || fps > 120) {
            throw new IOException("Masukkan nilai FPS antara 5 sampai 120.");
        }
        int hwFps;
        if (fps <= 30) hwFps = 30;
        else if (fps <= 50) hwFps = 50;
        else if (fps <= 60) hwFps = 60;
        else if (fps <= 90) hwFps = 90;
        else hwFps = 120;

        String hwVal = String.valueOf(hwFps);
        cmd("/system/bin/settings", "put", "system", "peak_refresh_rate", hwVal);
        cmd("/system/bin/settings", "put", "system", "user_refresh_rate", hwVal);
        if (hwFps <= 60) {
            cmd("/system/bin/settings", "put", "system", "min_refresh_rate", hwVal);
        } else {
            try { cmd("/system/bin/settings", "delete", "system", "min_refresh_rate"); } catch (Exception ignored) {}
        }
        currentFpsCap = fps;
        fpsLoaded = true;
        if (fps < 30) {
            record("Cap FPS: VD " + fps + " FPS · Layar " + hwFps + " Hz (batas min panel)");
        } else {
            record("Cap FPS / Refresh Rate diatur ke " + fps + " FPS");
        }
    }

    // Route the existing VD directly to a viewer. Restore its sink on detach or client death.
    private static final class Preview implements IBinder.DeathRecipient {
        final ImageReader source;
        final VirtualDisplay vd;
        final int display;
        final android.view.Display screen;
        private IBinder owner;
        private Surface output;
        private boolean closed;
        boolean drainPending;
        long nextDrain;
        final Object frameLock = new Object();
        byte[] latestRgba;
        int latestW, latestH, latestStride;
        volatile long latestFrameMs;
        volatile long streamInterestUntilMs;
        volatile long aplInterestUntilMs;

        Preview(ImageReader source, VirtualDisplay vd) {
            this.source = source;
            this.vd = vd;
            this.screen = vd.getDisplay();
            this.display = screen.getDisplayId();
        }

        synchronized boolean route(IBinder client, Surface next) {
            if (closed || client == null) return false;
            if (next == null && owner != client) return true;
            try {
                if (next != null) {
                    if (!next.isValid()) return false;
                    client.linkToDeath(this, 0);
                }
                vd.setSurface(next != null ? next : source.getSurface());
            } catch (Exception ex) {
                if (next != null) try { client.unlinkToDeath(this, 0); } catch (Exception ignored) {}
                Log.w(TAG, "Surface switch failed", ex);
                return false;
            }
            dropOwner();
            // The preview now owns the output. Release idle fallback graphics buffers.
            if (next != null && android.os.Build.VERSION.SDK_INT >= 28) {
                try { source.discardFreeBuffers(); } catch (IllegalStateException ignored) {}
            }
            output = next;
            owner = next == null ? null : client;
            return true;
        }

        private void dropOwner() {
            if (owner != null) try { owner.unlinkToDeath(this, 0); } catch (Exception ignored) {}
            if (output != null) output.release();
            output = null;
            owner = null;
        }
        synchronized void close() { closed = true; dropOwner(); }
        @Override public synchronized void binderDied() {
            if (owner != null && !owner.isBinderAlive()) route(owner, null);
        }

        // MIUI letterboxes a portrait logical display inside the landscape ImageReader.
        // Rebuild events so both raw and local coordinates refer to the target screen.
        MotionEvent mapTouch(MotionEvent original) {
            android.graphics.Point size = new android.graphics.Point();
            screen.getRealSize(size);
            if (!screen.isValid() || size.x <= 0 || size.y <= 0) return null;
            float scale = Math.min((float) source.getWidth() / size.x, (float) source.getHeight() / size.y);
            float dx = (source.getWidth() - size.x * scale) / 2f;
            float dy = (source.getHeight() - size.y * scale) / 2f;
            int n = original.getPointerCount();
            MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[n];
            MotionEvent.PointerProperties[] props = new MotionEvent.PointerProperties[n];
            for (int i = 0; i < n; ++i) {
                coords[i] = new MotionEvent.PointerCoords();
                props[i] = new MotionEvent.PointerProperties();
                original.getPointerCoords(i, coords[i]);
                original.getPointerProperties(i, props[i]);
                coords[i].x = (coords[i].x - dx) / scale;
                coords[i].y = (coords[i].y - dy) / scale;
            }
            return MotionEvent.obtain(original.getDownTime(), original.getEventTime(), original.getAction(),
                    n, props, coords, original.getMetaState(), 0, 1f, 1f, 0, 0,
                    android.view.InputDevice.SOURCE_TOUCHSCREEN, 0);
        }
    }
    private final Map<Integer, Preview> previews = new ConcurrentHashMap<>();

    // Drain VirtualDisplay frames immediately without artificial FPS cap, and cache latest RGBA in RAM when Desktop is streaming.
    private void paceVdFrame(int slotId, ImageReader r) {
        Preview p = previews.get(slotId);
        if (p == null || p.source != r || p.drainPending) return;
        long now = SystemClock.uptimeMillis();
        try (Image img = r.acquireLatestImage()) {
            boolean streamActive = (now < p.streamInterestUntilMs);
            boolean aplActive = (now < p.aplInterestUntilMs);
            if (img != null && (streamActive || aplActive)) {
                // Throttle RAM copy to max 25 FPS (38ms) when streaming, or ~3 FPS (300ms) for 24/7 APL tracker
                long minIntervalMs = streamActive ? 38L : 300L;
                if ((now - p.latestFrameMs) < minIntervalMs && p.latestRgba != null) {
                    return;
                }
                Image.Plane[] planes = img.getPlanes();
                if (planes != null && planes.length > 0) {
                    Image.Plane plane = planes[0];
                    ByteBuffer buf = plane.getBuffer();
                    int w = img.getWidth();
                    int h = img.getHeight();
                    int rowStride = plane.getRowStride();
                    int pixelStride = plane.getPixelStride();
                    if (pixelStride == 4 && buf != null && w > 0 && h > 0) {
                        int need = rowStride * h;
                        synchronized (p.frameLock) {
                            if (p.latestRgba == null || p.latestRgba.length < need) {
                                p.latestRgba = new byte[need];
                            }
                            buf.rewind();
                            int toCopy = Math.min(buf.remaining(), need);
                            buf.get(p.latestRgba, 0, toCopy);
                            p.latestW = w;
                            p.latestH = h;
                            p.latestStride = rowStride;
                            p.latestFrameMs = now;
                        }
                    }
                }
            } else if (now > Math.max(p.streamInterestUntilMs, p.aplInterestUntilMs) + 6000L && p.latestRgba != null) {
                // Release cached RGBA frame buffer when no remote viewer is active to save RAM
                synchronized (p.frameLock) {
                    p.latestRgba = null;
                    p.latestW = 0;
                    p.latestH = 0;
                }
            }
        } catch (IllegalStateException ignored) {}
    }

    private synchronized void restoreConfig(String payloadJson) {
        if (configRestored || payloadJson == null || payloadJson.isEmpty()) return;
        configRestored = true;
        try {
            JSONObject obj = new JSONObject(payloadJson);
            if (obj.has("customPackages")) {
                JSONArray cp = obj.optJSONArray("customPackages");
                if (cp != null) setCustomPackages(cp.toString());
            }
            discoverSlots(true);
            updateAliasesFromJson(obj);
            if (obj.optJSONObject("sessions") != null) sessions = obj.optJSONObject("sessions");
            if (obj.has("vdProfile")) {
                vdProfile = Protocol.clampVdProfile(obj.optInt("vdProfile", vdProfile));
            }
            if (obj.has("overlayPreset")) {
                overlayPreset = Protocol.clampOverlayPreset(obj.optInt("overlayPreset", overlayPreset));
            }
            if (obj.has("fpsCap")) {
                int fps = obj.optInt("fpsCap", 0);
                if (fps >= 5 && fps <= 120) {
                    try { setFpsCap(fps); } catch (Exception ignored) {}
                }
            }
            int trimSec = obj.has("trimSeconds")
                    ? obj.optInt("trimSeconds", 0)
                    : obj.optInt("trimMinutes", 0) * 60;
            if (trimSec > 0) scheduleTrim(trimSec);

            int afkMin = obj.optInt("antiAfkMinutes", 0);
            int afkMode = obj.optInt("antiAfkMode", Protocol.AFK_MODE_JUMP);
            if (afkMin > 0 || afkMode != Protocol.AFK_MODE_JUMP) {
                JSONObject afk = new JSONObject();
                afk.put("minutes", afkMin);
                afk.put("mode", afkMode);
                configureAntiAfk(afk.toString());
            }

            String whUrl = obj.optString("webhookUrl", "").trim();
            int whMin = obj.optInt("webhookMinutes", 0);
            if (!whUrl.isEmpty()) {
                JSONObject wh = new JSONObject();
                wh.put("url", whUrl);
                wh.put("minutes", whMin);
                if (obj.has("aliases")) wh.put("aliases", obj.optJSONObject("aliases"));
                configureWebhook(wh.toString());
            }

            boolean wdEn = obj.optBoolean("watchdogEnabled", false);
            if (wdEn && obj.has("watchdogUsers")) {
                JSONObject wd = new JSONObject();
                wd.put("enabled", true);
                wd.put("users", obj.optJSONArray("watchdogUsers"));
                wd.put("uri", obj.optString("watchdogUri", ""));
                configureWatchdog(wd.toString());
            }
            if (obj.has("autoDockEnabled")) {
                setAutoDock(obj.optBoolean("autoDockEnabled", false));
            }
            record("Pengaturan tersimpan dipulihkan otomatis");
        } catch (Exception ex) {
            Log.w(TAG, "restoreConfig partial error", ex);
        }
    }

    private void scanOverlays() {
        overlayDisplayIds.clear();
        try {
            String out = cmd("/system/bin/dumpsys", "display");
            int currentDisplayId = -1;
            for (String line : out.split("\n")) {
                Matcher idM = OVERLAY_DISPLAY_ID_PAT.matcher(line);
                if (idM.find()) {
                    currentDisplayId = Integer.parseInt(idM.group(1));
                }
                Matcher ovM = OVERLAY_NUM_PAT.matcher(line);
                if (ovM.find() && currentDisplayId > 0) {
                    int ovNum = Integer.parseInt(ovM.group(1));
                    overlayDisplayIds.put(ovNum, currentDisplayId);
                }
            }
            overlayExpectedActive = !overlayDisplayIds.isEmpty();
        } catch (Exception ignored) {}
    }

    private void scan() throws IOException {
        scan(false);
    }

    private void scan(boolean forceFull) throws IOException {
        discoverSlots(forceFull);
        if (forceFull || overlayExpectedActive) {
            scanOverlays();
        }

        String actOut = cmd("/system/bin/dumpsys", "activity", "activities");
        int currentDisplay = -1;
        for (String line : actOut.split("\n")) {
            if (line.startsWith("Display #")) {
                String[] parts = line.trim().split("\\s+");
                if (parts.length >= 2 && parts[1].startsWith("#")) {
                    try {
                        currentDisplay = Integer.parseInt(parts[1].substring(1).replaceAll("[^0-9]", ""));
                    } catch (NumberFormatException ignored) {}
                }
            }

            boolean isInvalidTask = line.contains("sz=0") || line.contains("type=undefined");
            if (!isInvalidTask) {
                Matcher m1 = TASK_MIUI_PAT.matcher(line);
                if (android.os.Build.VERSION.SDK_INT >= 30 && m1.find()) {
                    String pkg = m1.group(1);
                    int uid = Integer.parseInt(m1.group(2));
                    int tid = Integer.parseInt(m1.group(3));
                    SlotInfo slot = slotByKey.get(slotKey(uid, pkg));
                    if (slot != null && !MV.equals(pkg) && !isBlackBox(pkg) && slot.taskId < 0) {
                        slot.taskId = tid;
                        slot.displayId = currentDisplay;
                    }
                }
            }

            // The orientation and window summaries repeat records outside their display.
            if (line.contains("ActivityRecord{") && (line.contains("* Hist #")
                    || line.contains("mResumedActivity:") || line.contains("Activities=["))) {
                Matcher am = ACT_RECORD_PAT.matcher(line);
                if (am.find()) {
                    int uid = Integer.parseInt(am.group(1));
                    String pkg = am.group(2);
                    String cls = am.group(3);
                    int tid = Integer.parseInt(am.group(4));
                    SlotInfo slot = slotByKey.get(slotKey(uid, pkg));
                    // Multiverse & BlackBox keep their dashboard alive behind a separate guest task.
                    if (MV.equals(pkg) && (!cls.contains(".engine.stubs.") || cls.endsWith(".A000"))) continue;
                    if (isBlackBox(pkg) && !cls.contains(".proxy.ProxyActivity")) continue;
                    if (slot != null && tid > 0) {
                        if (isBlackBox(pkg)) slot.hasRoblox = true;
                        boolean isVirtualStub = cls.contains("StubActivity") || cls.contains("Virtual") || cls.contains("Proxy");
                        if (isVirtualStub || slot.taskId < 0) {
                            if ("multi.parallel.dualspace.cloner".equals(pkg) && slot.taskId > tid) continue;
                            slot.taskId = tid;
                            slot.displayId = currentDisplay;
                        }
                    }
                }
            }

            if (line.contains("mResumedActivity:")) {
                Matcher rm = RESUMED_PAT.matcher(line);
                if (rm.find()) {
                    int uid = Integer.parseInt(rm.group(1));
                    String pkg = rm.group(2);
                    SlotInfo slot = slotByKey.get(slotKey(uid, pkg));
                    if (slot != null
                            && (!MV.equals(pkg) || line.contains(".engine.stubs."))
                            && (!isBlackBox(pkg) || line.contains(".proxy.ProxyActivity"))) {
                        slot.resumed = true;
                    }
                }
            }
        }

        try {
            String psOut = cmd("/system/bin/ps", "-A", "-o", "UID,PID,RSS,NAME");
            // Track best (tier, rss) per slot so a real guest Roblox process (tier 3) is NEVER
            // overwritten by an idle BlackBox :p0/:p1 stub (tier 2, ~8 MiB) or dashboard (tier 1).
            Map<Integer, Integer> bestTier = new HashMap<>();
            Map<Integer, Long> bestRss = new HashMap<>();
            for (String line : psOut.split("\n")) {
                Matcher pm = PS_PAT.matcher(line.trim());
                if (pm.find()) {
                    int appUid = Integer.parseInt(pm.group(1));
                    int uid = appUid / 100000;
                    int pid = Integer.parseInt(pm.group(2));
                    long rss = 0L;
                    try { rss = Long.parseLong(pm.group(3)); } catch (NumberFormatException ignored) {}
                    String pkg = pm.group(4);
                    String suffix = pm.group(5);
                    // BlackBox & Multi Parallel rename their guest process argv0 to com.roblox.client.
                    // Match the sandbox UID before using the process name.
                    String owner = packageByUid.get(appUid);
                    boolean guest = ROBLOX_PKG.equals(pkg) && owner != null && customPackages.contains(owner)
                            && !owner.equals(pkg);
                    if (guest) pkg = owner;
                    if (owner != null && !owner.equals(pkg)) continue;
                    SlotInfo slot = slotByKey.get(slotKey(uid, pkg));
                    if (slot != null) {
                        boolean isSandboxChild = suffix != null && suffix.matches(":p\\d+");
                        if (guest || ROBLOX_PKG.equals(pkg) || (isBlackBox(pkg) && isSandboxChild)) {
                            slot.hasRoblox = true;
                        }
                        int tier = (guest || (ROBLOX_PKG.equals(pkg) && suffix == null)) ? 3
                                : isSandboxChild ? 2
                                : (suffix == null ? 1 : 0);
                        if (tier == 0) continue;
                        int prevTier = bestTier.containsKey(slot.slotId) ? bestTier.get(slot.slotId) : -1;
                        long prevRss = bestRss.containsKey(slot.slotId) ? bestRss.get(slot.slotId) : -1L;
                        if (tier > prevTier || (tier == prevTier && rss > prevRss)) {
                            slot.pid = pid;
                            bestTier.put(slot.slotId, tier);
                            bestRss.put(slot.slotId, rss);
                        }
                    }
                }
            }
        } catch (IOException ignored) {}
    }

    private int readRamKib(int pid) {
        if (pid < 1) return -1;
        try {
            String out = cmd("/system/bin/dumpsys", "meminfo", String.valueOf(pid));
            Matcher m = MEM_PAT.matcher(out);
            if (!m.find()) return -1;
            int totalPss = Integer.parseInt(m.group(1));
            int swapPss = Integer.parseInt(m.group(2));
            return Math.max(0, totalPss - swapPss);
        } catch (Exception ignored) {
            return -1;
        }
    }

    private int readRamKibCached(int slotId, int pid, boolean force) {
        if (pid < 1) {
            ramCache.remove(slotId);
            ramCacheTime.remove(slotId);
            return -1;
        }
        long now = SystemClock.elapsedRealtime();
        int[] cached = ramCache.get(slotId);
        Long ts = ramCacheTime.get(slotId);
        if (!force && cached != null && ts != null && cached[0] == pid && (now - ts) < 12000L) {
            return cached[1];
        }
        if (pendingRam.add(slotId)) {
            metricsWorker.execute(() -> {
                try {
                    int kib = readRamKib(pid);
                    synchronized (IdleDeckEngine.this) {
                        SlotInfo live = slotById.get(slotId);
                        if (kib >= 0 && live != null && live.pid == pid) {
                            ramCache.put(slotId, new int[]{pid, kib});
                            ramCacheTime.put(slotId, SystemClock.elapsedRealtime());
                        }
                    }
                } finally { pendingRam.remove(slotId); }
            });
        }
        return cached != null && cached[0] == pid ? cached[1] : -1;
    }

    private final Set<Integer> pendingRam = ConcurrentHashMap.newKeySet();
    private final java.util.concurrent.ScheduledExecutorService metricsWorker =
            java.util.concurrent.Executors.newSingleThreadScheduledExecutor();

    private double readCpuTempC() {
        double maxC = -1.0;
        // 1. Fast sysfs read (works directly on Qualcomm / unlocked sysfs)
        try {
            File dir = new File("/sys/class/thermal");
            File[] zones = dir.listFiles();
            if (zones != null) {
                for (File z : zones) {
                    if (!z.getName().startsWith("thermal_zone")) continue;
                    String type = readFirstLine(new File(z, "type"));
                    if (type == null) continue;
                    String low = type.toLowerCase(Locale.US);
                    if (low.startsWith("cpu-") || low.startsWith("cpuss-")
                            || low.contains("mtktscpu") || low.equals("cpu_thermal")
                            || low.equals("soc_thermal") || low.startsWith("tsens_tz_sensor")
                            || low.equals("ap_ntc")) {
                        String raw = readFirstLine(new File(z, "temp"));
                        if (raw != null && raw.matches("-?\\d+")) {
                            double v = Double.parseDouble(raw);
                            if (v > 1000.0) v /= 1000.0;
                            else if (v > 200.0) v /= 10.0;
                            if (v > 15.0 && v < 105.0 && v > maxC) {
                                maxC = v;
                            }
                        }
                    }
                }
            }
        } catch (Exception ignored) {}
        if (maxC > 0) return maxC;

        // 2. Universal Android 10+ Thermal HAL 2.0 via dumpsys thermalservice
        // Works on MediaTek (Helio/Dimensity), Exynos, Tensor, and SELinux-restricted MIUI/HyperOS!
        try {
            String out = cmd("/system/bin/dumpsys", "thermalservice");
            double halCpu = parseThermalServiceCpu(out, true);
            if (halCpu > 0) return halCpu;
            double cachedCpu = parseThermalServiceCpu(out, false);
            if (cachedCpu > 0) return cachedCpu;
        } catch (Exception ignored) {}
        return -1.0;
    }

    private static double parseThermalServiceCpu(String out, boolean halOnly) {
        if (out == null || out.isEmpty()) return -1.0;
        boolean inHal = false;
        double best = -1.0;
        for (String rawLine : out.split("\n")) {
            String line = rawLine.trim();
            if (line.startsWith("Current temperatures from HAL")) {
                inHal = true;
                continue;
            }
            if (line.startsWith("Current cooling devices")) {
                inHal = false;
                continue;
            }
            if (halOnly && !inHal) continue;
            if (!line.startsWith("Temperature{")) continue;
            boolean isCpu = line.contains("mType=0,")
                    || line.contains("mName=CPU,")
                    || line.toLowerCase(Locale.US).contains("mname=cpu")
                    || line.toLowerCase(Locale.US).contains("mtktscpu")
                    || line.toLowerCase(Locale.US).contains("soc");
            if (!isCpu) continue;
            int idx = line.indexOf("mValue=");
            if (idx < 0) continue;
            int end = line.indexOf(',', idx + 7);
            if (end < 0) end = line.indexOf('}', idx + 7);
            if (end <= idx + 7) continue;
            try {
                double v = Double.parseDouble(line.substring(idx + 7, end).trim());
                if (v > 1000.0) v /= 1000.0;
                if (v > 15.0 && v < 110.0 && v > best) {
                    best = v;
                }
            } catch (NumberFormatException ignored) {}
        }
        return best;
    }

    private String readFirstLine(File f) {
        try (BufferedReader br = new BufferedReader(new java.io.FileReader(f))) {
            String line = br.readLine();
            return line != null ? line.trim() : null;
        } catch (Exception ignored) {
            return null;
        }
    }

    private long[] readProcStatSample() {
        try (BufferedReader br = new BufferedReader(new java.io.FileReader("/proc/stat"))) {
            String line = br.readLine();
            if (line == null || !line.startsWith("cpu ")) return null;
            String[] parts = line.trim().split("\\s+");
            if (parts.length < 5) return null;
            long total = 0L;
            for (int i = 1; i < parts.length; i++) {
                total += Long.parseLong(parts[i]);
            }
            long idle = Long.parseLong(parts[4]);
            if (parts.length > 5) idle += Long.parseLong(parts[5]); // iowait
            return new long[]{total, idle};
        } catch (Exception ignored) {
            return null;
        }
    }

    private void refreshCpuAndMemCached(boolean force) {
        long now = SystemClock.elapsedRealtime();
        if (!force && (now - lastCpuMemReadMs) < 2500L && cachedMemTotalKib > 0L) return;
        lastCpuMemReadMs = now;

        // 1. CPU usage % via /proc/stat delta
        long[] s = readProcStatSample();
        if (s != null) {
            if (prevCpuTotal < 0L) {
                prevCpuTotal = s[0];
                prevCpuIdle = s[1];
                try { Thread.sleep(100L); } catch (InterruptedException ignored) {}
                long[] s2 = readProcStatSample();
                if (s2 != null) {
                    long dt = s2[0] - prevCpuTotal;
                    long di = s2[1] - prevCpuIdle;
                    if (dt > 0L) {
                        cachedCpuUsagePct = Math.max(0.0, Math.min(100.0, ((dt - di) * 100.0) / dt));
                    }
                    prevCpuTotal = s2[0];
                    prevCpuIdle = s2[1];
                }
            } else {
                long dt = s[0] - prevCpuTotal;
                long di = s[1] - prevCpuIdle;
                if (dt > 0L) {
                    cachedCpuUsagePct = Math.max(0.0, Math.min(100.0, ((dt - di) * 100.0) / dt));
                    prevCpuTotal = s[0];
                    prevCpuIdle = s[1];
                }
            }
        }

        // 2. System RAM total & available from /proc/meminfo
        try (BufferedReader br = new BufferedReader(new java.io.FileReader("/proc/meminfo"))) {
            long total = 0L, avail = 0L, free = 0L, buffers = 0L, cached = 0L;
            String line;
            while ((line = br.readLine()) != null) {
                if (line.startsWith("MemTotal:")) total = parseMemInfoKib(line);
                else if (line.startsWith("MemAvailable:")) avail = parseMemInfoKib(line);
                else if (line.startsWith("MemFree:")) free = parseMemInfoKib(line);
                else if (line.startsWith("Buffers:")) buffers = parseMemInfoKib(line);
                else if (line.startsWith("Cached:")) cached = parseMemInfoKib(line);
                if (total > 0L && avail > 0L) break;
            }
            if (total > 0L) {
                cachedMemTotalKib = total;
                cachedMemAvailKib = avail > 0L ? avail : Math.min(total, free + buffers + cached);
            }
        } catch (Exception ignored) {}
    }

    private static long parseMemInfoKib(String line) {
        String digits = line.replaceAll("[^0-9]", "");
        if (digits.isEmpty()) return 0L;
        try { return Long.parseLong(digits); } catch (NumberFormatException ignored) { return 0L; }
    }

    private void refreshTempsCached(boolean force) {
        refreshCpuAndMemCached(force);
        long now = SystemClock.elapsedRealtime();
        if (!force && (now - lastTempReadMs) < 8000L && cachedCpuTempC > 0) return;
        lastTempReadMs = now;
        cachedCpuTempC = readCpuTempC();
        try {
            String out = cmd("/system/bin/dumpsys", "battery");
            for (String line : out.split("\n")) {
                String t = line.trim();
                if (t.startsWith("level:")) {
                    cachedBatteryPct = Integer.parseInt(t.substring(6).trim());
                } else if (t.startsWith("temperature:")) {
                    cachedBatTempC = Integer.parseInt(t.substring(12).trim()) / 10.0;
                }
            }
        } catch (Exception ignored) {}
    }

    private String readBatterySummary() {
        try {
            String out = cmd("/system/bin/dumpsys", "battery");
            int level = -1;
            int tempTenths = -1;
            boolean ac = false;
            boolean usb = false;
            for (String line : out.split("\n")) {
                String t = line.trim();
                if (t.startsWith("level:")) level = Integer.parseInt(t.substring(6).trim());
                else if (t.startsWith("temperature:")) tempTenths = Integer.parseInt(t.substring(12).trim());
                else if (t.startsWith("AC powered:")) ac = t.endsWith("true");
                else if (t.startsWith("USB powered:")) usb = t.endsWith("true");
            }
            String power = ac ? "Charger AC" : (usb ? "USB" : "Baterai");
            String lvl = level >= 0 ? (level + "%") : "?%";
            String tmp;
            if (tempTenths >= 0) {
                double c = tempTenths / 10.0;
                cachedBatTempC = c;
                String status = c >= 44.0 ? "PANAS!" : (c >= 40.0 ? "Hangat" : "Normal");
                tmp = String.format(Locale.US, "%.1f°C (%s)", c, status);
            } else {
                tmp = "?°C";
            }
            double cpuC = readCpuTempC();
            cachedCpuTempC = cpuC;
            String cpuStr;
            if (cpuC > 0) {
                String cStat = cpuC >= 70.0 ? "PANAS!" : (cpuC >= 55.0 ? "Hangat" : "Normal");
                cpuStr = String.format(Locale.US, "%.1f°C (%s)", cpuC, cStat);
            } else {
                cpuStr = "?°C";
            }
            return lvl + " (" + power + ")\n**Suhu Baterai:** " + tmp + "\n**Suhu Processor (CPU):** " + cpuStr;
        } catch (Exception ignored) {
            return "Baterai ?";
        }
    }

    // Multiverse recreates its guest activity on rotation during Join.
    // Start in landscape with >=600dp shortest side, without changing the phone display.
    private JSONObject sessions = new JSONObject();
    private JSONObject options(int id) {
        JSONObject o = sessions.optJSONObject(Integer.toString(id));
        return o == null ? new JSONObject() : o;
    }
    private String gameFor(int id, String fallback) {
        SlotInfo slot = slotById.get(id);
        if (slot == null || !ROBLOX_PKG.equals(slot.pkg)) return "";
        String link = options(id).optString("game", "");
        return link.isEmpty() ? fallback : Protocol.normalizeJoinUri(link);
    }
    private final class VdSpec {
        final int w, h, dpi;
        VdSpec(SlotInfo slot, int profile) {
            int idx = slot == null ? 0 : options(slot.slotId).optInt("size",0);
            if (idx < 0 || idx >= Protocol.SHORT.length) idx = 0;
            w = Protocol.SHORT[idx]; h = Protocol.LONG[idx]; dpi = Protocol.DENSITY[idx];
        }
    }

    private void landscapeForGrid(SlotInfo slot, VirtualDisplay vd) {
        if (vd.getDisplay() == null) return;
        int id = vd.getDisplay().getDisplayId();
        if (id <= 0) return;
        // Never change the default display. Android 11 uses the older wm spelling.
        try {
            String op = android.os.Build.VERSION.SDK_INT <= 30 ? "set-user-rotation" : "user-rotation";
            String result = cmd("/system/bin/wm", op, "lock", "-d", Integer.toString(id), "1");
            if (!result.trim().isEmpty()) Log.w(TAG, "Rotation VD " + id + ": " + result.trim());
        } catch (IOException ex) {
            Log.w(TAG, "Rotasi layar virtual tidak tersedia", ex);
        }
    }

    private int ensureVd(int slotId) throws Exception {
        VirtualDisplay existing = vdMap.get(slotId);
        if (existing != null && existing.getDisplay() != null && existing.getDisplay().isValid()) {
            return existing.getDisplay().getDisplayId();
        }
        releaseVd(slotId);
        ensureFrameHandler();

        VdSpec spec = new VdSpec(slotById.get(slotId), vdProfile);
        int w = spec.w, h = spec.h, dpi = spec.dpi;

        DisplayManager dm = shellContext().getSystemService(DisplayManager.class);
        ImageReader reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2);
        final int targetSid = slotId;
        reader.setOnImageAvailableListener(new ImageReader.OnImageAvailableListener() {
            @Override
            public void onImageAvailable(ImageReader r) {
                paceVdFrame(targetSid, r);
            }
        }, frameHandler);

        try {
            VirtualDisplay vd = dm.createVirtualDisplay(
                    "IdleDeck-" + slotId,
                    w, h, dpi,
                    reader.getSurface(),
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC | DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY);
            if (vd == null || vd.getDisplay() == null) {
                throw new IOException("Layar virtual tidak tersedia");
            }
            landscapeForGrid(slotById.get(slotId), vd);
            vdMap.put(slotId, vd);
            sinkMap.put(slotId, reader);
            previews.put(slotId, new Preview(reader, vd));
            return vd.getDisplay().getDisplayId();
        } catch (Exception e) {
            reader.close();
            throw e;
        }
    }

    private void releaseVd(int slotId) {
        Preview old = previews.remove(slotId);
        if (old != null) old.close();
        VirtualDisplay vd = vdMap.remove(slotId);
        if (vd != null) {
            try { vd.release(); } catch (Exception ignored) {}
        }
        ImageReader ir = sinkMap.remove(slotId);
        if (ir != null) {
            try { ir.close(); } catch (Exception ignored) {}
        }
    }

    private void setVdProfile(int newProfile) throws Exception {
        int clamped = Protocol.clampVdProfile(newProfile);
        if (clamped == vdProfile) return;
        vdProfile = clamped;

        refreshDisplays(null);
    }

    private void refreshDisplays(Integer only) throws Exception {
        List<Integer> activeVdSlots = new ArrayList<>(vdMap.keySet());
        for (int sid : activeVdSlots) {
            if (only != null && only.intValue() != sid) continue;
            VirtualDisplay oldVd = vdMap.get(sid);
            ImageReader oldSink = sinkMap.get(sid);
            int oldDisplayId = (oldVd != null && oldVd.getDisplay() != null)
                    ? oldVd.getDisplay().getDisplayId() : -1;

            SlotInfo slot = slotById.get(sid);
            VdSpec desired = new VdSpec(slot,vdProfile);
            if (only != null && oldSink != null && oldSink.getWidth()==desired.w && oldSink.getHeight()==desired.h) continue;
            boolean occupiedBySlot = slot != null && slot.taskId >= 0 && slot.displayId == oldDisplayId;

            if (occupiedBySlot) {
                VdSpec spec = new VdSpec(slot, vdProfile);
                int w = spec.w, h = spec.h, dpi = spec.dpi;
                ensureFrameHandler();
                DisplayManager dm = shellContext().getSystemService(DisplayManager.class);
                ImageReader newReader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2);
                final int targetSid = sid;
                newReader.setOnImageAvailableListener(new ImageReader.OnImageAvailableListener() {
                    @Override
                    public void onImageAvailable(ImageReader r) {
                        paceVdFrame(targetSid, r);
                    }
                }, frameHandler);
                VirtualDisplay newVd = null;
                try {
                    newVd = dm.createVirtualDisplay(
                            "IdleDeck-" + sid,
                            w, h, dpi,
                            newReader.getSurface(),
                            DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC | DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY);
                    if (newVd == null || newVd.getDisplay() == null) {
                        newReader.close();
                        throw new IOException("Gagal membuat layar virtual baru");
                    }
                    int newDisplayId = newVd.getDisplay().getDisplayId();
                    landscapeForGrid(slot, newVd);
                    moveSlot(slot, newDisplayId);
                    vdMap.put(sid, newVd);
                    sinkMap.put(sid, newReader);
                    Preview old = previews.put(sid, new Preview(newReader, newVd));
                    if (old != null) old.close();
                    if (oldVd != null) try { oldVd.release(); } catch (Exception ignored) {}
                    if (oldSink != null) try { oldSink.close(); } catch (Exception ignored) {}
                } catch (Exception e) {
                    if (newVd!=null && vdMap.get(sid)!=newVd) newVd.release();
                    newReader.close();
                    throw e;
                }
            } else {
                releaseVd(sid);
            }
        }
        if (only==null) record("Profil VD diubah ke " + Protocol.VD_SHORT_LABELS[vdProfile]);
    }

    // Android 10 assigns distinct stack and task ids. Never move an unrelated stack.
    private int stackForMove(SlotInfo slot) throws IOException {
        if (android.os.Build.VERSION.SDK_INT >= 30) return slot.taskId;
        int stack = -1;
        for (String line : cmd("/system/bin/am", "stack", "list").split("\n")) {
            line = line.trim();
            if (line.startsWith("Stack id=")) {
                Matcher match = Pattern.compile("^Stack id=([0-9]+) ").matcher(line);
                stack = match.find() ? Integer.parseInt(match.group(1)) : -1;
            } else if (stack >= 0 && line.startsWith("taskId=" + slot.taskId + ": ")
                    && line.contains(slot.pkg + "/") && line.contains("userId=" + slot.userId + " ")) {
                return stack;
            }
        }
        throw new IOException("Jendela slot belum siap. Coba Fit clone lagi.");
    }

    private void moveSlot(SlotInfo slot, int destDisplay) throws IOException {
        if (slot == null || slot.taskId < 0 || slot.displayId == destDisplay) return;
        String out;
        try {
            out = cmd("/system/bin/am", "display", "move-stack",
                    String.valueOf(stackForMove(slot)), String.valueOf(destDisplay));
        } catch (IOException ex) {
            String msg = ex.getMessage();
            if (msg != null && (msg.contains("to its current taskDisplayArea") || msg.contains("already on display"))) {
                slot.displayId = destDisplay;
                return;
            }
            throw ex;
        }
        if (out.contains("Exception") || out.contains("Error")) {
            if (out.contains("to its current taskDisplayArea") || out.contains("already on display")) {
                slot.displayId = destDisplay;
                return;
            }
            throw new IOException("Perpindahan layar ditolak Android/MIUI");
        }
        if (android.os.Build.VERSION.SDK_INT == 29 && destDisplay > 0) {
            VirtualDisplay vd = vdMap.get(slot.slotId);
            if (vd != null && vd.getDisplay() != null && vd.getDisplay().getDisplayId() == destDisplay) {
                final VdSpec dims = new VdSpec(slot,vdProfile);
                final String width = Integer.toString(dims.h), height = Integer.toString(dims.w);
                // Wait for the display rotation before fitting the Android 10 freeform task.
                for (int i=0; i<15; i++) {
                    android.graphics.Point bounds = new android.graphics.Point();
                    vd.getDisplay().getRealSize(bounds);
                    if (bounds.x == dims.h && bounds.y == dims.w) break;
                    SystemClock.sleep(100);
                }
                final int task = slot.taskId;
                new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
                    if (vd.getDisplay() == null || !vd.getDisplay().isValid()) return;
                    new Thread(() -> {
                        try {
                            boolean mine = false;
                            for (String line : cmd("/system/bin/am","stack","list").split("\n")) {
                                line = line.trim();
                                if (line.startsWith("Stack id=")) mine = line.contains("displayId=" + destDisplay + " ");
                                if (mine && line.startsWith("taskId="+task+": "+slot.pkg+"/") &&
                                        !line.contains("bounds=[0,0]["+width+","+height+"]") && vd.getDisplay().isValid()) {
                                    cmd("/system/bin/am","task","resize",Integer.toString(task),"0","0",width,height);
                                    break;
                                }
                            }
                        } catch (Exception ignored) {}
                    },"IdleDeckFitBounds").start();
                }, 4500);
                try {
                    cmd("/system/bin/am", "task", "resize", Integer.toString(slot.taskId), "0", "0", width, height);
                } catch (IOException ignored) {}
            }
        }
        slot.displayId = destDisplay;
    }

    private Integer overlayIdForSlot(int slotId) {
        if (overlayDisplayIds.isEmpty()) return null;
        for (int i = 0; i < slots.size(); i++) {
            if (slots.get(i).slotId == slotId) {
                return overlayDisplayIds.get(i + 1);
            }
        }
        return null;
    }

    private void hideSlot(int slotId) throws Exception {
        SlotInfo slot = slotById.get(slotId);
        if (slot == null || slot.taskId < 0 || slot.pid <= 0) return;
        Integer ovId = overlayIdForSlot(slotId);
        if (ovId != null) {
            moveSlot(slot, ovId);
            releaseVd(slotId);
            return;
        }
        int vdId = ensureVd(slotId);
        moveSlot(slot, vdId);
    }

    private void launchSlot(int slotId, String rawUri, int targetDisplayId, int windowingMode) throws IOException {
        SlotInfo slot = slotById.get(slotId);
        if (slot == null) {
            throw new IOException("Slot tidak ditemukan.");
        }
        if (slot.userId == 999 && !slot.userRunning) {
            throw new IOException("XSpace belum aktif di MIUI. Buka Dual App Roblox sekali terlebih dahulu.");
        }
        if (slot.userId != 0 && !slot.userRunning) {
            cmd("/system/bin/am", "start-user", "-w", String.valueOf(slot.userId));
        }

        String uri = Protocol.normalizeJoinUri(rawUri);
        List<String> argv = new ArrayList<>();
        argv.add("/system/bin/am");
        argv.add("start");
        argv.add("--user");
        argv.add(String.valueOf(slot.userId));
        if (targetDisplayId >= 0) {
            argv.add("--display");
            argv.add(String.valueOf(targetDisplayId));
        }
        if (windowingMode > 0) {
            argv.add("--windowingMode");
            argv.add(String.valueOf(windowingMode));
        }
        if (!uri.isEmpty() && slot.pkg.toLowerCase(Locale.US).contains("roblox")) {
            argv.add("-a");
            argv.add("android.intent.action.VIEW");
            argv.add("-p");
            argv.add(slot.pkg);
            argv.add("-d");
            argv.add(uri);
        } else {
            String comp = resolveLauncherComponent(slot.userId, slot.pkg);
            argv.add("-a");
            argv.add("android.intent.action.MAIN");
            argv.add("-c");
            argv.add("android.intent.category.LAUNCHER");
            if (!comp.isEmpty()) {
                argv.add("-n");
                argv.add(comp);
            } else {
                argv.add("-p");
                argv.add(slot.pkg);
            }
        }
        cmd(argv.toArray(new String[0]));
    }

    private void showSlot(int slotId) throws Exception {
        SlotInfo target = slotById.get(slotId);
        if (target == null) {
            throw new IOException("Slot tidak ditemukan.");
        }
        if (target.taskId < 0 || target.pid <= 0) {
            releaseVd(slotId);
            showGraceUntilMs.put(slotId, SystemClock.elapsedRealtime() + 5000L);
            Integer ovId = overlayIdForSlot(slotId);
            if (ovId != null) {
                launchSlot(slotId, "", ovId, -1);
                record("Buka " + displayNameFor(slotId) + " langsung ke Mini Monitor");
                return;
            }
            for (SlotInfo s : slots) {
                if (s.slotId != slotId && s.taskId >= 0 && s.pid > 0) {
                    hideSlot(s.slotId);
                }
            }
            launchSlot(slotId, "", -1, -1);
        } else {
            for (SlotInfo s : slots) {
                if (s.slotId != slotId && s.taskId >= 0 && s.pid > 0) {
                    hideSlot(s.slotId);
                }
            }
            showGraceUntilMs.put(slotId, SystemClock.elapsedRealtime() + 4500L);
            if (target.displayId == 0) {
                hideSlot(slotId);
            }
            moveSlot(target, 0);
        }
    }

    private int findStackIdByMode(String modeNeedle) {
        try {
            String out = cmd("/system/bin/am", "stack", "list");
            int currentStack = -1;
            Pattern stackPat = Pattern.compile("Stack id=(\\d+)");
            for (String line : out.split("\n")) {
                Matcher m = stackPat.matcher(line);
                if (m.find()) {
                    currentStack = Integer.parseInt(m.group(1));
                }
                if (line.contains("mWindowingMode=" + modeNeedle) && currentStack > 0) {
                    return currentStack;
                }
            }
        } catch (Exception ignored) {}
        return -1;
    }

    private int findSplitPrimaryStackId() {
        int id = findStackIdByMode("split-screen-primary");
        return id > 0 ? id : 3;
    }

    private int findOrCreateFreeformStackId() throws IOException {
        int ff = findStackIdByMode("freeform");
        if (ff > 0) return ff;
        cmd("/system/bin/am", "start",
                "--user", "0",
                "--windowingMode", "5",
                "-n", "id.pannpanns.idledeck/.MainActivity");
        try { Thread.sleep(700); } catch (InterruptedException ignored) {}
        ff = findStackIdByMode("freeform");
        return ff;
    }

    private boolean isScreenLandscape() {
        try {
            String out = cmd("/system/bin/am", "stack", "list");
            if (out.contains("mRotation=ROTATION_90") || out.contains("mRotation=ROTATION_270")) {
                return true;
            }
        } catch (Exception ignored) {}
        return false;
    }

    private void floatRunningSlot(int slotId) throws IOException {
        scan(false);
        SlotInfo slot = slotById.get(slotId);
        if (slot == null || slot.taskId < 0) return;
        int ffStack = findOrCreateFreeformStackId();
        if (ffStack > 0) {
            cmd("/system/bin/am", "stack", "move-task",
                    String.valueOf(slot.taskId), String.valueOf(ffStack), "true");
            try { Thread.sleep(400); } catch (InterruptedException ignored) {}
            if (isScreenLandscape()) {
                cmd("/system/bin/am", "task", "resize", String.valueOf(slot.taskId),
                        "120", "40", "1150", "740");
            } else {
                cmd("/system/bin/am", "task", "resize", String.valueOf(slot.taskId),
                        "140", "160", "940", "960");
            }
            return;
        }
        if (ROBLOX_PKG.equals(slot.pkg)) {
            cmd("/system/bin/am", "start",
                    "--user", String.valueOf(slot.userId),
                    "--windowingMode", "5",
                    "--activity-reorder-to-front",
                    "-n", "com.roblox.client/.ActivityNativeMain");
        }
    }

    private void splitLaunch(List<Integer> slotIds, String rawUri) throws Exception {
        if (slots.size() < 2 && slotIds.size() < 2) {
            throw new IOException("Butuh minimal 2 slot untuk Split Screen.");
        }
        int sTop = slotIds.size() >= 1 ? slotIds.get(0) : slots.get(0).slotId;
        int sBot = slotIds.size() >= 2 ? slotIds.get(1) : slots.get(1).slotId;
        String uri = Protocol.normalizeJoinUri(rawUri);

        watchdogPausedUntilMs = SystemClock.elapsedRealtime() + 25000L;
        if (autoDockEnabled) setAutoDock(false);
        disableOverlayInternal();
        for (SlotInfo s : slots) releaseVd(s.slotId);

        SlotInfo topSlot = slotById.get(sTop);
        if (!uri.isEmpty() || topSlot == null || topSlot.taskId < 0 || topSlot.pid <= 0) {
            launchSlot(sTop, uri, 0, -1);
        }

        for (int w = 0; w < 14; w++) {
            scan(false);
            SlotInfo r = slotById.get(sTop);
            if (r != null && r.taskId >= 0 && r.pid > 0) break;
            try { Thread.sleep(500); } catch (InterruptedException ignored) {}
        }
        try { Thread.sleep(2500); } catch (InterruptedException ignored) {}

        int finalTopTaskId = -1;
        for (int w = 0; w < 10; w++) {
            scan(false);
            SlotInfo r = slotById.get(sTop);
            if (r != null && r.taskId >= 0) {
                finalTopTaskId = r.taskId;
                break;
            }
            try { Thread.sleep(500); } catch (InterruptedException ignored) {}
        }
        if (finalTopTaskId < 0) {
            throw new IOException("Jendela " + displayNameFor(sTop) + " tidak ditemukan setelah loading.");
        }

        int primaryStackId = findSplitPrimaryStackId();
        cmd("/system/bin/am", "stack", "move-task", String.valueOf(finalTopTaskId), String.valueOf(primaryStackId), "true");
        try { Thread.sleep(2200); } catch (InterruptedException ignored) {}

        launchSlot(sBot, uri, 0, -1);
        watchdogPausedUntilMs = SystemClock.elapsedRealtime() + 15000L;
        record("Split Screen: " + displayNameFor(sTop) + " + " + displayNameFor(sBot));
    }

    private void duoFloatLaunch(List<Integer> slotIds, String rawUri) throws Exception {
        if (slots.size() < 2 && slotIds.size() < 2) {
            throw new IOException("Butuh minimal 2 slot.");
        }
        watchdogPausedUntilMs = SystemClock.elapsedRealtime() + 25000L;
        int sMain = slotIds.size() >= 1 ? slotIds.get(0) : slots.get(0).slotId;
        int sFloat = slotIds.size() >= 2 ? slotIds.get(1) : slots.get(1).slotId;
        String uri = Protocol.normalizeJoinUri(rawUri);

        if (autoDockEnabled) setAutoDock(false);
        disableOverlayInternal();
        for (SlotInfo s : slots) releaseVd(s.slotId);

        launchSlot(sMain, uri, 0, -1);
        for (int w = 0; w < 12; w++) {
            scan(false);
            SlotInfo r = slotById.get(sMain);
            if (r != null && r.taskId >= 0 && r.pid > 0) break;
            try { Thread.sleep(500); } catch (InterruptedException ignored) {}
        }
        try { Thread.sleep(2500); } catch (InterruptedException ignored) {}

        launchSlot(sFloat, uri, 0, -1);
        for (int w = 0; w < 12; w++) {
            scan(false);
            SlotInfo r = slotById.get(sFloat);
            if (r != null && r.taskId >= 0 && r.pid > 0) break;
            try { Thread.sleep(500); } catch (InterruptedException ignored) {}
        }
        try { Thread.sleep(2800); } catch (InterruptedException ignored) {}

        floatRunningSlot(sFloat);
        watchdogPausedUntilMs = SystemClock.elapsedRealtime() + 15000L;
        record("Full + Float: " + displayNameFor(sMain) + " + " + displayNameFor(sFloat));
    }

    private void trioLaunch(List<Integer> slotIds, String rawUri) throws Exception {
        discoverSlots(true);
        if (slots.size() < 3) {
            throw new IOException("Baru ada " + slots.size() + " slot. Pasang 1 aplikasi Roblox Clone / Parallel lalu tambahkan lewat tombol '+ App Klon' (tanpa Work Profile!).");
        }
        watchdogPausedUntilMs = SystemClock.elapsedRealtime() + 35000L;

        int sTop = (slotIds != null && slotIds.size() >= 3) ? slotIds.get(0) : slots.get(0).slotId;
        int sBot = (slotIds != null && slotIds.size() >= 3) ? slotIds.get(1) : slots.get(1).slotId;
        int sFloat = (slotIds != null && slotIds.size() >= 3) ? slotIds.get(2) : slots.get(2).slotId;

        // If sFloat is a virtual container (non-Roblox pkg), swap it with sBot so native Roblox floats cleanly!
        SlotInfo floatSlotObj = slotById.get(sFloat);
        SlotInfo botSlotObj = slotById.get(sBot);
        if (floatSlotObj != null && !ROBLOX_PKG.equals(floatSlotObj.pkg)
                && botSlotObj != null && ROBLOX_PKG.equals(botSlotObj.pkg)) {
            int tmp = sBot;
            sBot = sFloat;
            sFloat = tmp;
        }
        String uri = Protocol.normalizeJoinUri(rawUri);

        if (autoDockEnabled) setAutoDock(false);
        disableOverlayInternal();
        for (SlotInfo s : slots) releaseVd(s.slotId);

        // 1. Slot #1 -> Split Primary
        SlotInfo topNow = slotById.get(sTop);
        if (!uri.isEmpty() || topNow == null || topNow.taskId < 0 || topNow.pid <= 0) {
            launchSlot(sTop, uri, 0, -1);
            for (int w = 0; w < 14; w++) {
                scan(false);
                SlotInfo r = slotById.get(sTop);
                if (r != null && r.taskId >= 0 && r.pid > 0) break;
                try { Thread.sleep(500); } catch (InterruptedException ignored) {}
            }
            try { Thread.sleep(2200); } catch (InterruptedException ignored) {}
        }

        int finalTopTaskId = -1;
        for (int w = 0; w < 10; w++) {
            scan(false);
            SlotInfo r = slotById.get(sTop);
            if (r != null && r.taskId >= 0) {
                finalTopTaskId = r.taskId;
                break;
            }
            try { Thread.sleep(500); } catch (InterruptedException ignored) {}
        }
        if (finalTopTaskId < 0) {
            throw new IOException("Jendela " + displayNameFor(sTop) + " tidak ditemukan setelah loading.");
        }

        int primaryStackId = findSplitPrimaryStackId();
        cmd("/system/bin/am", "stack", "move-task", String.valueOf(finalTopTaskId), String.valueOf(primaryStackId), "true");
        try { Thread.sleep(1500); } catch (InterruptedException ignored) {}

        // 2. Slot #2 -> Split Secondary
        SlotInfo botNow = slotById.get(sBot);
        if (!uri.isEmpty() || botNow == null || botNow.taskId < 0 || botNow.pid <= 0) {
            launchSlot(sBot, uri, 0, -1);
            for (int w = 0; w < 14; w++) {
                scan(false);
                SlotInfo r = slotById.get(sBot);
                if (r != null && r.taskId >= 0 && r.pid > 0) break;
                try { Thread.sleep(500); } catch (InterruptedException ignored) {}
            }
            try { Thread.sleep(2200); } catch (InterruptedException ignored) {}
        }
        scan(false);
        SlotInfo botAfter = slotById.get(sBot);
        int secondaryStackId = findStackIdByMode("split-screen-secondary");
        if (botAfter != null && botAfter.taskId >= 0 && secondaryStackId > 0) {
            cmd("/system/bin/am", "stack", "move-task", String.valueOf(botAfter.taskId), String.valueOf(secondaryStackId), "true");
            try { Thread.sleep(1000); } catch (InterruptedException ignored) {}
        }

        // 3. Slot #3 -> Freeform Floating Window (zero ResolverActivity!)
        SlotInfo flNow = slotById.get(sFloat);
        if (!uri.isEmpty() || flNow == null || flNow.taskId < 0 || flNow.pid <= 0) {
            launchSlot(sFloat, uri, 0, -1);
            for (int w = 0; w < 12; w++) {
                scan(false);
                SlotInfo r = slotById.get(sFloat);
                if (r != null && r.taskId >= 0 && r.pid > 0) break;
                try { Thread.sleep(500); } catch (InterruptedException ignored) {}
            }
            try { Thread.sleep(2200); } catch (InterruptedException ignored) {}
        }
        floatRunningSlot(sFloat);

        watchdogPausedUntilMs = SystemClock.elapsedRealtime() + 18000L;
        record("Trio Split+Float: " + displayNameFor(sTop) + " + " + displayNameFor(sBot) + " + " + displayNameFor(sFloat));
    }

    private void batchLaunch(List<Integer> slotIds, String rawUri) throws Exception {
        if (slotIds.isEmpty()) {
            throw new IOException("Pilih minimal satu slot.");
        }
        String uri = Protocol.normalizeJoinUri(rawUri);
        boolean overlayOn = !overlayDisplayIds.isEmpty();
        record("Batch Launch " + slotIds.size() + " slot");

        if (overlayOn) {
            for (int idx = 0; idx < slotIds.size(); idx++) {
                int sid = slotIds.get(idx);
                Integer ovId = overlayIdForSlot(sid);
                releaseVd(sid);
                launchSlot(sid, gameFor(sid,uri), ovId != null ? ovId : -1, -1);
                if (idx < slotIds.size() - 1) {
                    try { Thread.sleep(900); } catch (InterruptedException ignored) {}
                }
            }
            return;
        }

        Set<Integer> targetSet = new HashSet<>(slotIds);
        for (SlotInfo s : slots) {
            if (!targetSet.contains(s.slotId) && s.taskId >= 0 && s.pid > 0) {
                hideSlot(s.slotId);
            }
        }
        for (int idx = 0; idx < slotIds.size(); idx++) {
            int sid = slotIds.get(idx);
            if (idx > 0) {
                int prevSid = slotIds.get(idx - 1);
                for (int w = 0; w < 9; w++) {
                    scan();
                    SlotInfo prev = slotById.get(prevSid);
                    if (prev != null && prev.taskId >= 0 && prev.pid > 0) {
                        hideSlot(prevSid);
                        break;
                    }
                    try { Thread.sleep(400); } catch (InterruptedException ignored) {}
                }
            }
            launchSlot(sid, gameFor(sid,uri), -1, -1);
            if (idx < slotIds.size() - 1) {
                try { Thread.sleep(1000); } catch (InterruptedException ignored) {}
            }
        }
    }

    private void sendSlotInput(int slotId, String action) throws IOException {
        if (slotId == Protocol.PHONE_SCREEN_SLOT_ID) {
            sendMainDisplayInput(action);
            return;
        }
        SlotInfo slot = slotById.get(slotId);
        if (slot == null || slot.taskId < 0 || slot.displayId < 0 || slot.pid <= 0) {
            throw new IOException("Aplikasi belum berjalan pada slot ini.");
        }
        String d = String.valueOf(slot.displayId);
        if (action != null && action.startsWith("search:")) {
            String safe = action.substring(7).replaceAll("[^A-Za-z0-9_]", "");
            if (!safe.isEmpty()) {
                int idx = options(slot.slotId).optInt("size", 0);
                if (idx < 0 || idx >= Protocol.LONG.length) idx = 0;
                int sx = Protocol.LONG[idx] / 2;
                int sy = Protocol.SHORT[idx] * 7 / 180;
                cmd("/system/bin/input", "-d", d, "tap", String.valueOf(sx), String.valueOf(sy));
                try { Thread.sleep(700); } catch (InterruptedException ignored) {}
                cmd("/system/bin/input", "-d", d, "text", safe);
                try { Thread.sleep(400); } catch (InterruptedException ignored) {}
                cmd("/system/bin/input", "-d", d, "keyevent", "66");
            }
        }
        else if (action != null && action.startsWith("key:")) {
            String code = action.substring(4).trim();
            if (code.matches("\\d{1,3}")) {
                cmd("/system/bin/input", "-d", d, "keyevent", code);
            }
        }
        else if (action != null && action.startsWith("typeenter:")) {
            String safe = action.substring(10).replaceAll("[^A-Za-z0-9_@.\\-!? ]", "").trim();
            if (!safe.isEmpty()) {
                cmd("/system/bin/input", "-d", d, "text", safe.replace(" ", "%s"));
                try { Thread.sleep(320); } catch (InterruptedException ignored) {}
                cmd("/system/bin/input", "-d", d, "keyevent", "66");
            }
        }
        else if (action != null && action.startsWith("text:")) {
            String safe = action.substring(5).replaceAll("[^A-Za-z0-9_@.\\-!? ]", "").trim();
            if (!safe.isEmpty()) cmd("/system/bin/input", "-d", d, "text", safe.replace(" ", "%s"));
        }
        else if ("enter".equals(action)) cmd("/system/bin/input", "-d", d, "keyevent", "66");
        else if ("back".equals(action)) cmd("/system/bin/input", "-d", d, "keyevent", "4");
        else if ("clear".equals(action)) {
            cmd("/system/bin/input", "-d", d, "keyevent", "123");
            cmd("/system/bin/input", "-d", d, "keyevent", "--longpress", "67");
        }
        else if ("jump".equals(action)) cmd("/system/bin/input", "-d", d, "keyevent", "62");
        else if ("up".equals(action)) cmd("/system/bin/input", "-d", d, "keyevent", "--longpress", "51");
        else if ("down".equals(action)) cmd("/system/bin/input", "-d", d, "keyevent", "--longpress", "47");
        else if ("left".equals(action)) cmd("/system/bin/input", "-d", d, "keyevent", "--longpress", "29");
        else if ("right".equals(action)) cmd("/system/bin/input", "-d", d, "keyevent", "--longpress", "32");
        else cmd("/system/bin/input", "-d", d, "tap", "270", "480");
    }

    private volatile boolean systemBarsLocked = false;
    private String savedFsgNavBar = null;
    private String savedBrightnessMode = null;
    private String savedBrightness = null;

    private void applySystemBarsLock(boolean lock) {
        systemBarsLocked = lock;
        try {
            if (lock) {
                if (savedFsgNavBar == null) {
                    String fsg = cmd("/system/bin/settings", "get", "global", "force_fsg_nav_bar").trim();
                    if ("0".equals(fsg) || "1".equals(fsg)) savedFsgNavBar = fsg;
                }
                if (savedBrightnessMode == null) {
                    String bm = cmd("/system/bin/settings", "get", "system", "screen_brightness_mode").trim();
                    if ("0".equals(bm) || "1".equals(bm)) savedBrightnessMode = bm;
                }
                if (savedBrightness == null) {
                    String br = cmd("/system/bin/settings", "get", "system", "screen_brightness").trim();
                    if (br.matches("\\d{1,4}")) savedBrightness = br;
                }
                // Disable MIUI fullscreen edge gesture stubs (GestureStubLeft/Right/Home) that sit above overlays
                if ("1".equals(savedFsgNavBar)) {
                    cmd("/system/bin/settings", "put", "global", "force_fsg_nav_bar", "0");
                }
                // Dim physical LCD backlight to minimum to stop white-screen hardware ghost touch
                // (Desktop Phone Screen & Live Grid remain 100% full brightness!)
                cmd("/system/bin/settings", "put", "system", "screen_brightness_mode", "0");
                cmd("/system/bin/settings", "put", "system", "screen_brightness", "1");
                cmd("/system/bin/cmd", "statusbar", "collapse");
                cmd("/system/bin/cmd", "statusbar", "send-disable-flag",
                        "statusbar-expansion", "home", "recents", "search", "notification-peek");
            } else {
                cmd("/system/bin/cmd", "statusbar", "send-disable-flag", "none");
                if (savedFsgNavBar != null) {
                    cmd("/system/bin/settings", "put", "global", "force_fsg_nav_bar", savedFsgNavBar);
                    savedFsgNavBar = null;
                }
                if (savedBrightnessMode != null) {
                    cmd("/system/bin/settings", "put", "system", "screen_brightness_mode", savedBrightnessMode);
                    savedBrightnessMode = null;
                }
                if (savedBrightness != null) {
                    cmd("/system/bin/settings", "put", "system", "screen_brightness", savedBrightness);
                    savedBrightness = null;
                }
            }
        } catch (Exception ignored) {}
    }

    private void sendMainDisplayInput(String action) throws IOException {
        if (action == null || action.isEmpty()) return;
        if ("touch_lock:on".equals(action)) {
            applySystemBarsLock(true);
            return;
        } else if ("touch_lock:off".equals(action)) {
            applySystemBarsLock(false);
            return;
        }
        if ("home".equals(action)) {
            if (systemBarsLocked) {
                cmd("/system/bin/cmd", "statusbar", "send-disable-flag", "none");
                cmd("/system/bin/input", "keyevent", "3");
                try { Thread.sleep(120); } catch (InterruptedException ignored) {}
                applySystemBarsLock(true);
            } else {
                cmd("/system/bin/input", "keyevent", "3");
            }
        } else if ("back".equals(action)) {
            cmd("/system/bin/input", "keyevent", "4");
        } else if ("recents".equals(action)) {
            if (systemBarsLocked) {
                cmd("/system/bin/cmd", "statusbar", "send-disable-flag", "none");
                cmd("/system/bin/input", "keyevent", "187");
                try { Thread.sleep(160); } catch (InterruptedException ignored) {}
                applySystemBarsLock(true);
            } else {
                cmd("/system/bin/input", "keyevent", "187");
            }
        } else if ("wake".equals(action)) {
            cmd("/system/bin/input", "keyevent", "224");
        } else if ("power".equals(action)) {
            cmd("/system/bin/input", "keyevent", "26");
        } else if ("vol_up".equals(action)) {
            cmd("/system/bin/input", "keyevent", "24");
        } else if ("vol_down".equals(action)) {
            cmd("/system/bin/input", "keyevent", "25");
        } else if ("notif".equals(action)) {
            if (systemBarsLocked) {
                cmd("/system/bin/cmd", "statusbar", "send-disable-flag", "none");
                cmd("/system/bin/cmd", "statusbar", "expand-notifications");
            } else {
                cmd("/system/bin/cmd", "statusbar", "expand-notifications");
            }
        } else if ("open_play".equals(action)) {
            cmd("/system/bin/am", "start", "-a", "android.intent.action.VIEW",
                    "-d", "market://details?id=" + ROBLOX_PKG);
        } else if ("open_idledeck".equals(action)) {
            cmd("/system/bin/am", "start", "-n", "id.pannpanns.idledeck/.MainActivity");
        } else if ("open_tailscale".equals(action)) {
            cmd("/system/bin/monkey", "-p", "com.tailscale.ipn", "-c", "android.intent.category.LAUNCHER", "1");
        } else if ("open_shizuku".equals(action)) {
            cmd("/system/bin/monkey", "-p", "moe.shizuku.privileged.api", "-c", "android.intent.category.LAUNCHER", "1");
        } else if ("open_settings".equals(action)) {
            cmd("/system/bin/am", "start", "-a", "android.settings.SETTINGS");
        } else if (action.startsWith("grant_overlay:")) {
            String pkg = action.substring(14).replaceAll("[^A-Za-z0-9_.]", "");
            if (!pkg.isEmpty()) {
                cmd("/system/bin/appops", "set", pkg, "SYSTEM_ALERT_WINDOW", "allow");
            }
        } else if (action.startsWith("key:")) {
            String code = action.substring(4).trim();
            if (code.matches("\\d{1,3}")) {
                cmd("/system/bin/input", "keyevent", code);
            }
        } else if (action.startsWith("typeenter:")) {
            String safe = action.substring(10).replaceAll("[^A-Za-z0-9_@.\\-!? ]", "").trim();
            if (!safe.isEmpty()) {
                cmd("/system/bin/input", "text", safe.replace(" ", "%s"));
                try { Thread.sleep(240); } catch (InterruptedException ignored) {}
                cmd("/system/bin/input", "keyevent", "66");
            }
        } else if (action.startsWith("text:")) {
            String safe = action.substring(5).replaceAll("[^A-Za-z0-9_@.\\-!? ]", "").trim();
            if (!safe.isEmpty()) cmd("/system/bin/input", "text", safe.replace(" ", "%s"));
        } else if ("enter".equals(action)) {
            cmd("/system/bin/input", "keyevent", "66");
        } else if ("clear".equals(action)) {
            cmd("/system/bin/input", "keyevent", "123");
            cmd("/system/bin/input", "keyevent", "--longpress", "67");
        }
    }

    private synchronized void setAutoDock(boolean enabled) {
        autoDockEnabled = enabled;
        if (autoDockTimer != null) {
            autoDockTimer.cancel();
            autoDockTimer = null;
        }
        if (!autoDockEnabled) {
            record("Auto-Ke Mini dimatikan");
            return;
        }
        autoDockTimer = new Timer("IdleDeckAutoDock", true);
        final Timer current = autoDockTimer;
        autoDockTimer.schedule(new TimerTask() {
            @Override
            public void run() {
                synchronized (IdleDeckEngine.this) {
                    if (autoDockTimer != current || !autoDockEnabled) return;
                    try { runAutoDockCheck(); } catch (Exception ignored) {}
                }
            }
        }, 2500L, 2500L);
    }

    private void runAutoDockCheck() throws Exception {
        if (!autoDockEnabled) return;
        scan(false);
        dockScannedSlots();
    }

    private void dockScannedSlots() throws Exception {
        if (!autoDockEnabled) return;
        long now = SystemClock.elapsedRealtime();
        for (SlotInfo s : slots) {
            if (s.slotId != fitting && s.taskId >= 0 && s.pid > 0 && s.displayId == 0 && !s.resumed
                    && (s.hasRoblox || (!MV.equals(s.pkg) && !isBlackBox(s.pkg) && !s.pkg.equals("multi.parallel.dualspace.cloner")))) {
                Long grace = showGraceUntilMs.get(s.slotId);
                if (grace != null && now < grace) continue;
                hideSlot(s.slotId);
                record("Auto-Ke Mini: " + displayNameFor(s.slotId));
            }
        }
    }

    private void setOverlayPreset(int preset) throws Exception {
        int clamped = Protocol.clampOverlayPreset(preset);
        boolean wasActive = !overlayDisplayIds.isEmpty();
        overlayPreset = clamped;
        record("Ukuran Mini Monitor: " + Protocol.OVERLAY_LABELS[overlayPreset]);
        if (wasActive) toggleOverlay(true);
    }

    private void toggleOverlay(boolean enable) throws Exception {
        String current = cmd("/system/bin/settings", "get", "global", "overlay_display_devices").trim();
        boolean isNullOrEmpty = current.isEmpty() || "null".equals(current);
        boolean isOurs = current.matches(OUR_OVERLAY_REGEX);

        if (!isNullOrEmpty && !isOurs) {
            throw new IOException("Pengaturan overlay display lain aktif (" + current + "). Tidak diubah.");
        }
        if (!enable) {
            disableOverlayInternal();
            record("Mini Monitor dimatikan");
            return;
        }

        int tileCount = Math.max(2, Math.min(4, slots.size()));
        String tileSpec = Protocol.OVERLAY_SPECS[overlayPreset];
        StringBuilder layout = new StringBuilder();
        for (int i = 0; i < tileCount; i++) {
            if (i > 0) layout.append(';');
            layout.append(tileSpec);
        }

        if (!layout.toString().equals(current)) {
            cmd("/system/bin/settings", "put", "global", "overlay_display_devices", layout.toString());
            try { Thread.sleep(1600); } catch (InterruptedException ignored) {}
        }

        overlayExpectedActive = true;
        scan(true);
        int moved = 0;
        for (int i = 0; i < slots.size() && i < tileCount; i++) {
            SlotInfo s = slots.get(i);
            if (s.taskId < 0 || s.pid <= 0) continue;
            Integer ovDisplayId = overlayDisplayIds.get(i + 1);
            if (ovDisplayId == null) {
                throw new IOException("Overlay #" + (i + 1) + " tidak terdeteksi.");
            }
            moveSlot(s, ovDisplayId);
            releaseVd(s.slotId);
            moved++;
        }
        record("Mini Monitor aktif (" + moved + " slot · " + Protocol.OVERLAY_LABELS[overlayPreset] + ")");
    }

    private void disableOverlayInternal() {
        try {
            scanOverlays();
            Set<Integer> ovIds = new HashSet<>(overlayDisplayIds.values());
            for (SlotInfo s : slots) {
                if (s.taskId >= 0 && ovIds.contains(s.displayId)) {
                    try { moveSlot(s, 0); } catch (Exception ignored) {}
                }
            }
            try { Thread.sleep(450); } catch (InterruptedException ignored) {}
            String current = cmd("/system/bin/settings", "get", "global", "overlay_display_devices").trim();
            if (current.matches(OUR_OVERLAY_REGEX)) {
                cmd("/system/bin/settings", "delete", "global", "overlay_display_devices");
            }
        } catch (Exception ignored) {} finally {
            overlayDisplayIds.clear();
            overlayExpectedActive = false;
        }
    }

    private void quickSwitch(int dir) throws Exception {
        List<SlotInfo> running = new ArrayList<>();
        for (SlotInfo s : slots) {
            if (s.taskId >= 0 && s.pid > 0) running.add(s);
        }
        if (running.isEmpty()) throw new IOException("Belum ada Roblox yang berjalan.");
        int curIdx = -1;
        for (int i = 0; i < running.size(); i++) {
            if (running.get(i).displayId == 0) { curIdx = i; break; }
        }
        int targetIdx = curIdx < 0 ? 0 : (curIdx + (dir >= 0 ? 1 : -1) + running.size()) % running.size();
        SlotInfo target = running.get(targetIdx);
        for (SlotInfo s : running) {
            if (s.slotId != target.slotId) hideSlot(s.slotId);
        }
        moveSlot(target, 0);
    }

    private void finishAfkMode() throws Exception {
        disableOverlayInternal();
        if (autoDockEnabled) setAutoDock(false);
        scheduleTrim(0);
        if (antiAfkTimer != null) { antiAfkTimer.cancel(); antiAfkTimer = null; }
        antiAfkMinutes = 0;
        if (watchdogTimer != null) { watchdogTimer.cancel(); watchdogTimer = null; }
        watchdogEnabled = false;
        if (webhookTimer != null) { webhookTimer.cancel(); webhookTimer = null; }
        webhookMinutes = 0;

        discoverSlots(true);
        for (SlotInfo s : slots) {
            try { cmd("/system/bin/am", "force-stop", "--user", String.valueOf(s.userId), s.pkg); } catch (Exception ignored) {}
            releaseVd(s.slotId);
            ramCache.remove(s.slotId);
        }
        try { setFpsCap(120); } catch (Exception ignored) {}
        record("Selesai AFK: semua Roblox & jadwal dimatikan, layar balik 120 Hz");
    }

    private String usbState() {
        try {
            String out = cmd("/system/bin/dumpsys", "usb");
            for (String line : out.split("\n")) {
                String t = line.trim();
                if ("connected=false".equals(t)) return "USB lepas";
                if ("connected=true".equals(t)) return "USB terhubung";
            }
        } catch (Exception ignored) {}
        return "USB ?";
    }

    private synchronized void record(String message) {
        String ts = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
        String entry = ts + "  " + message;
        if (history.size() >= MAX_HISTORY) history.removeFirst();
        history.addLast(entry);
        Log.i(TAG, entry);
    }

    private String formatMib(int kib) {
        if (kib < 0) return "-";
        return String.format(Locale.US, "%.1f MiB", kib / 1024.0);
    }

    private void trimSlot(int slotId, boolean auto) throws Exception {
        SlotInfo slot = slotById.get(slotId);
        if (slot == null || slot.pid < 1) {
            if (!auto) throw new IOException("Aplikasi belum berjalan.");
            return;
        }
        int pid = slot.pid;
        if (auto && (!slot.resumed || fitting >= 0)) return;
        int before = auto ? readRamKibCached(slotId, pid, false) : readRamKib(pid);
        if (auto && before < 0) return;
        if (before < 0) throw new IOException("RAM belum terbaca");
        Long allowedAt = nextTrimAllowed.get(slotId);
        long now = SystemClock.elapsedRealtime();

        if (auto && (!slot.resumed || ((trimSeconds <= 0 || trimSeconds > 60) && (before < 512 * 1024 || (allowedAt != null && now < allowedAt))))) {
            record("#" + trimRound + " " + usbState() + " " + displayNameFor(slotId) + " dijeda");
            return;
        }

        String out;
        try {
            // Target the exact running Roblox guest PID directly so BlackBox64 (:p0/:p1), Multiverse,
            // and native Roblox all trim reliably even when the cloner's dashboard process is closed.
            out = cmd("/system/bin/am", "send-trim-memory", String.valueOf(pid), "RUNNING_CRITICAL");
        } catch (IOException ex) {
            if (ex.getMessage() != null && ex.getMessage().contains("trim level")) {
                lastTrimMap.put(slotId, "Dilewati · trim masih aktif");
                record("#" + trimRound + " " + usbState() + " " + displayNameFor(slotId) + " dilewati (trim aktif)");
                return;
            }
            // Fallback to package name if PID-based trim is unsupported on a specific ROM
            try {
                out = cmd("/system/bin/am", "send-trim-memory", "--user", String.valueOf(slot.userId), slot.pkg, "RUNNING_CRITICAL");
            } catch (IOException ex2) {
                if (ex2.getMessage() != null && ex2.getMessage().contains("trim level")) {
                    lastTrimMap.put(slotId, "Dilewati · trim masih aktif");
                    record("#" + trimRound + " " + usbState() + " " + displayNameFor(slotId) + " dilewati (trim aktif)");
                    return;
                }
                throw ex2;
            }
        }
        if (out.contains("Error") || out.contains("Exception")) throw new IOException("Trim ditolak Android");

        nextTrimAllowed.put(slotId, SystemClock.elapsedRealtime() + 300000L);
        // Never wait for all post-trim measurements under the service lock.
        lastTrimMap.put(slotId, "Mengukur hasil trim…");
        final int round = trimRound;
        int delaySec = (trimSeconds > 0 && trimSeconds <= 15) ? 2 : 3;
        metricsWorker.schedule(() -> {
            int after = readRamKib(pid);
            synchronized (IdleDeckEngine.this) {
                SlotInfo live = slotById.get(slotId);
                if (after < 0 || live == null || live.pid != pid) {
                    lastTrimMap.put(slotId, "Proses berubah");
                    return;
                }
                ramCache.put(slotId, new int[]{pid, after});
                ramCacheTime.put(slotId, SystemClock.elapsedRealtime());
                record((auto ? "#" + round + " " : "Manual trim ") + displayNameFor(slotId) + " "
                        + Math.round(before / 1024f) + " -> " + Math.round(after / 1024f) + " MiB");
                String dir = after <= before ? "turun " : "naik ";
                String hhmm = new SimpleDateFormat("HH:mm", Locale.US).format(new Date());
                lastTrimMap.put(slotId, (auto ? "Auto " : "Manual ") + hhmm + " · " + dir + formatMib(Math.abs(before - after)));
                if (auto && (trimSeconds <= 0 || trimSeconds > 60) && (before - after) < 8192)
                    nextTrimAllowed.put(slotId, SystemClock.elapsedRealtime() + 1800000L);
            }
        }, delaySec, java.util.concurrent.TimeUnit.SECONDS);
    }

    private synchronized void scheduleTrim(int intervalSeconds) {
        if (trimTimer != null) { trimTimer.cancel(); trimTimer = null; }
        if (intervalSeconds > 0 && intervalSeconds < 5) intervalSeconds = 5;
        trimSeconds = Math.max(0, intervalSeconds);
        trimRound = 0;
        if (trimSeconds <= 0) { record("Auto Trim dimatikan"); return; }
        record("Auto Trim aktif: setiap " + formatTrim(trimSeconds));
        trimTimer = new Timer("IdleDeckAutoTrim", true);
        final Timer current = trimTimer;
        long periodMs = trimSeconds * 1000L;
        trimTimer.schedule(new TimerTask() {
            @Override
            public void run() {
                List<Integer> active = new ArrayList<>();
                synchronized (IdleDeckEngine.this) {
                    if (trimTimer != current) return;
                    trimRound++;
                    try { scan(); } catch (IOException ignored) { return; }
                    for (SlotInfo s : slots) if (s.resumed && s.pid > 0) active.add(s.slotId);
                }
                for (int id : active) {
                    synchronized (IdleDeckEngine.this) {
                        if (trimTimer != current) return;
                        try { trimSlot(id, true); } catch (Exception ex) {
                            record("#" + trimRound + " Gagal trim " + displayNameFor(id));
                        }
                    }
                }
            }
        }, periodMs, periodMs);
    }

    private synchronized void configureAntiAfk(String payloadJson) throws Exception {
        JSONObject obj = payloadJson != null && !payloadJson.isEmpty() ? new JSONObject(payloadJson) : new JSONObject();
        int minutes = obj.optInt("minutes", antiAfkMinutes);
        int mode = obj.optInt("mode", antiAfkMode);
        if (mode != Protocol.AFK_MODE_JUMP && mode != Protocol.AFK_MODE_TAP) mode = Protocol.AFK_MODE_JUMP;

        if (antiAfkTimer != null) { antiAfkTimer.cancel(); antiAfkTimer = null; }
        antiAfkMinutes = Math.max(0, minutes);
        antiAfkMode = mode;
        if (antiAfkMinutes <= 0) { record("Anti-AFK dimatikan"); return; }

        String modeLabel = antiAfkMode == Protocol.AFK_MODE_JUMP ? "Loncat" : "Tap Aman";
        record("Anti-AFK aktif: tiap " + antiAfkMinutes + " menit (" + modeLabel + ")");
        antiAfkTimer = new Timer("IdleDeckAntiAfk", true);
        final Timer current = antiAfkTimer;
        long periodMs = antiAfkMinutes * 60000L;
        antiAfkTimer.schedule(new TimerTask() {
            @Override
            public void run() {
                synchronized (IdleDeckEngine.this) {
                    if (antiAfkTimer != current) return;
                    try { runAntiAfkCycle(true); } catch (Exception ignored) {}
                }
            }
        }, periodMs, periodMs);
    }

    private int runAntiAfkCycle(boolean auto) throws IOException {
        scan();
        int sent = 0;
        String modeLabel = antiAfkMode == Protocol.AFK_MODE_JUMP ? "Loncat" : "Tap";

        int onMainCount = 0;
        for (SlotInfo s : slots) {
            if (s.taskId >= 0 && s.pid > 0 && s.displayId == 0) onMainCount++;
        }
        if (onMainCount >= 2) {
            int[] yCoords = onMainCount >= 3
                    ? new int[]{520 + random.nextInt(40), 1140 + random.nextInt(40), 1820 + random.nextInt(40)}
                    : new int[]{560 + random.nextInt(40), 1780 + random.nextInt(40)};
            for (int y : yCoords) {
                try {
                    int x = 520 + random.nextInt(40);
                    cmd("/system/bin/input", "-d", "0", "tap", String.valueOf(x), String.valueOf(y));
                    if (antiAfkMode == Protocol.AFK_MODE_JUMP) {
                        try { Thread.sleep(150); } catch (InterruptedException ignored) {}
                        cmd("/system/bin/input", "-d", "0", "keyevent", "62");
                    }
                    sent++;
                    try { Thread.sleep(400); } catch (InterruptedException ignored) {}
                } catch (Exception ignored) {}
            }
            if (sent > 0) record((auto ? "Anti-AFK Split: " : "Tes Anti-AFK Split: ") + sent + " layar (" + modeLabel + ")");
            return sent;
        }

        for (SlotInfo s : slots) {
            if (s.taskId < 0 || s.displayId < 0 || s.pid <= 0) continue;
            try {
                if (antiAfkMode == Protocol.AFK_MODE_JUMP) {
                    cmd("/system/bin/input", "-d", String.valueOf(s.displayId), "keyevent", "62");
                } else {
                    int idx = options(s.slotId).optInt("size", 0);
                    if (idx < 0 || idx >= Protocol.LONG.length) idx = 0;
                    int cx = Protocol.LONG[idx] / 2 + random.nextInt(21) - 10;
                    int cy = Protocol.SHORT[idx] / 2 + random.nextInt(21) - 10;
                    cmd("/system/bin/input", "-d", String.valueOf(s.displayId), "tap",
                            String.valueOf(cx), String.valueOf(cy));
                }
                sent++;
            } catch (Exception ignored) {}
        }
        if (sent > 0) record((auto ? "Anti-AFK: " : "Tes Anti-AFK: ") + sent + " slot (" + modeLabel + ")");
        else if (!auto) throw new IOException("Tidak ada game aktif untuk dikirim input Anti-AFK.");
        return sent;
    }

    private synchronized void configureWatchdog(String payloadJson) throws Exception {
        JSONObject obj = payloadJson != null && !payloadJson.isEmpty() ? new JSONObject(payloadJson) : new JSONObject();
        boolean enable = obj.optBoolean("enabled", false);
        String uri = Protocol.normalizeJoinUri(obj.optString("uri", ""));
        List<Integer> sids = new ArrayList<>();
        JSONArray arr = obj.optJSONArray("users");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                int sid = arr.getInt(i);
                if (slotById.containsKey(sid) && !sids.contains(sid)) sids.add(sid);
            }
        }
        if (watchdogTimer != null) { watchdogTimer.cancel(); watchdogTimer = null; }
        watchdogEnabled = enable && !sids.isEmpty();
        watchdogSlots.clear();
        watchdogSlots.addAll(sids);
        watchdogUri = uri;
        watchdogRetries.clear();
        watchdogLastAttempt.clear();

        if (!watchdogEnabled) { record("Watchdog Auto-Rejoin dimatikan"); return; }
        record("Watchdog aktif untuk " + watchdogSlots.size() + " slot (cek tiap 30 detik)");
        watchdogTimer = new Timer("IdleDeckWatchdog", true);
        final Timer current = watchdogTimer;
        watchdogTimer.schedule(new TimerTask() {
            @Override
            public void run() {
                synchronized (IdleDeckEngine.this) {
                    if (watchdogTimer != current || !watchdogEnabled) return;
                    runWatchdogTick();
                }
            }
        }, 30000L, 30000L);
    }

    private void runWatchdogTick() {
        if (fitting >= 0 || SystemClock.elapsedRealtime() < watchdogPausedUntilMs) return;
        try {
            scan();
            long now = SystemClock.elapsedRealtime();
            for (int sid : watchdogSlots) {
                SlotInfo slot = slotById.get(sid);
                if (slot == null || sid == fitting || options(sid).optBoolean("paused")) continue;
                if (slot.pid > 0) { watchdogRetries.put(sid, 0); continue; }
                int retries = watchdogRetries.containsKey(sid) ? watchdogRetries.get(sid) : 0;
                if (retries >= options(sid).optInt("limit",3)) continue;
                Long lastTry = watchdogLastAttempt.get(sid);
                if (lastTry != null && (now - lastTry) < options(sid).optInt("delay",60)*1000L) continue;

                watchdogLastAttempt.put(sid, now);
                watchdogRetries.put(sid, retries + 1);
                String name = displayNameFor(sid);
                record("Watchdog: " + name + " mati -> buka ulang (#" + (retries + 1) + ")");
                if (webhookUrl != null && !webhookUrl.isEmpty()) {
                    triggerWebhookAsync("Peringatan Watchdog: " + name + " terhenti (#" + (retries + 1) + ")", true);
                }
                try {
                    if (ROBLOX_PKG.equals(slot.pkg)) {
                        VirtualDisplay old = vdMap.get(sid);
                        launchSlot(sid,gameFor(sid,watchdogUri),old!=null && old.getDisplay()!=null ? old.getDisplay().getDisplayId() : 0,-1);
                    } else beginFit(slot, "multi.parallel.dualspace.cloner".equals(slot.pkg),
                            "com.excelliance.multiaccounts".equals(slot.pkg));
                } catch (Exception ex) {
                    record("Watchdog gagal " + name + ": " + ex.getMessage());
                }
                break;
            }
        } catch (Exception ignored) {}
    }

    private void updateAliasesFromJson(JSONObject obj) {
        JSONObject aliases = obj.optJSONObject("aliases");
        if (aliases == null) return;
        Iterator<String> keys = aliases.keys();
        while (keys.hasNext()) {
            String k = keys.next();
            if (k.matches("\\d+")) {
                String v = aliases.optString(k, "").trim();
                int sid = Integer.parseInt(k);
                if (v.isEmpty()) slotAliases.remove(sid);
                else slotAliases.put(sid, v);
            }
        }
    }

    private synchronized void configureWebhook(String payloadJson) throws Exception {
        JSONObject obj = payloadJson != null && !payloadJson.isEmpty() ? new JSONObject(payloadJson) : new JSONObject();
        updateAliasesFromJson(obj);
        String url = obj.optString("url", webhookUrl).trim();
        int minutes = obj.optInt("minutes", webhookMinutes);
        if (webhookTimer != null) { webhookTimer.cancel(); webhookTimer = null; }
        if (minutes > 0 && url.isEmpty()) throw new IOException("Isi URL Discord Webhook terlebih dahulu.");
        if (!url.isEmpty() && !url.startsWith("https://") && !url.startsWith("http://")) {
            throw new IOException("URL Webhook harus diawali https://");
        }
        webhookUrl = url;
        webhookMinutes = Math.max(0, minutes);
        if (webhookMinutes <= 0) {
            lastWebhookStatus = webhookUrl.isEmpty() ? "Belum aktif" : "Tersimpan · jadwal mati";
            record("Webhook otomatis dimatikan");
            return;
        }
        lastWebhookStatus = "Aktif · setiap " + webhookMinutes + " menit";
        record("Webhook aktif: screenshot tiap " + webhookMinutes + " menit");
        webhookTimer = new Timer("IdleDeckWebhook", true);
        final Timer current = webhookTimer;
        long periodMs = webhookMinutes * 60000L;
        webhookTimer.schedule(new TimerTask() {
            @Override
            public void run() {
                if (webhookTimer != current || webhookMinutes <= 0) return;
                triggerWebhookAsync("IdleDeck Periodic AFK Report", true);
            }
        }, 3000L, periodMs);
    }

    private void testWebhook(String payloadJson) throws Exception {
        JSONObject obj = payloadJson != null && !payloadJson.isEmpty() ? new JSONObject(payloadJson) : new JSONObject();
        updateAliasesFromJson(obj);
        String url = obj.optString("url", webhookUrl).trim();
        if (url.isEmpty() || (!url.startsWith("https://") && !url.startsWith("http://"))) {
            throw new IOException("Isi URL Discord Webhook yang valid (https://...) terlebih dahulu.");
        }
        webhookUrl = url;
        triggerWebhookAsync("IdleDeck Connection & Screenshot Test", true);
    }

    private JSONObject buildWebhookEmbed(String title) throws Exception {
        int running = 0;
        int resumed = 0;
        long totalRamKib = 0;
        StringBuilder desc = new StringBuilder();
        for (int i = 0; i < slots.size(); i++) {
            SlotInfo s = slots.get(i);
            int ramKib = readRamKibCached(s.slotId, s.pid, false);
            if (s.pid > 0) running++;
            if (s.resumed) resumed++;
            if (ramKib > 0) totalRamKib += ramKib;
            String stateTag = s.resumed ? "AKTIF" : (s.pid > 0 ? "JALAN" : "MATI");
            desc.append("**").append(displayNameFor(s.slotId)).append("** (`Slot #").append(i + 1).append("`) — ")
                    .append(stateTag).append(" · ").append(formatMib(ramKib)).append("\n");
        }
        desc.append("\n**HP:** ").append(readBatterySummary());
        desc.append("\n**Total RAM:** ").append(totalRamKib > 0 ? formatMib((int) totalRamKib) : "-");
        desc.append("\n**Fitur:** Trim=").append(formatTrim(trimSeconds))
                .append(" · Anti-AFK=").append(antiAfkMinutes > 0 ? antiAfkMinutes + "m" : "Mati")
                .append(" · Watchdog=").append(watchdogEnabled ? "ON" : "OFF");

        int color = (title.startsWith("Peringatan") || running == 0) ? 0xEF4444
                : (running >= slots.size() && slots.size() > 0 ? 0x2DD4BF : 0xF59E0B);

        String ts = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date());
        JSONObject embed = new JSONObject();
        embed.put("title", title + " (" + running + "/" + slots.size() + " jalan)");
        embed.put("description", desc.toString());
        embed.put("color", color);
        JSONObject footer = new JSONObject();
        footer.put("text", "IdleDeck Android v1.0.0 · " + ts);
        embed.put("footer", footer);
        return embed;
    }

    private void triggerWebhookAsync(final String title, final boolean includeScreenshot) {
        final String targetUrl = webhookUrl;
        if (targetUrl == null || targetUrl.isEmpty() || webhookBusy) return;
        webhookBusy = true;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    JSONObject embed;
                    synchronized (IdleDeckEngine.this) {
                        scan();
                        embed = buildWebhookEmbed(title);
                    }
                    WebhookClient.CapturedScreen shot = null;
                    try {
                        if (includeScreenshot) {
                            try { shot = WebhookClient.captureScreenHd(); } catch (Exception ignored) {}
                        }
                        WebhookClient.sendDiscordReport(targetUrl, embed, shot);
                        String hhmm = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
                        String kb = (shot != null && shot.bytes != null)
                                ? (" · HD " + Math.max(1, shot.bytes.length / 1024) + " KB · dihapus") : "";
                        lastWebhookStatus = "Terkirim " + hhmm + kb;
                        record("Webhook terkirim (" + title + kb + ")");
                    } finally {
                        shot = null;
                    }
                } catch (Exception ex) {
                    String msg = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
                    lastWebhookStatus = "Gagal: " + msg;
                    record("Webhook gagal: " + msg);
                } finally {
                    webhookBusy = false;
                }
            }
        }, "IdleDeckWebhookWorker").start();
    }

    private List<Integer> parseIntArray(String payloadJson, String field) throws Exception {
        List<Integer> list = new ArrayList<>();
        JSONObject obj = payloadJson != null && !payloadJson.isEmpty() ? new JSONObject(payloadJson) : new JSONObject();
        JSONArray arr = obj.optJSONArray(field);
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) list.add(arr.getInt(i));
        }
        return list;
    }

    private volatile int fitting = -1;
    private static final String CHOOSER = "android/com.android.internal.app.ResolverActivity";

    private String foreground() throws IOException {
        String output = cmd("/system/bin/dumpsys", "activity", "activities");
        boolean main = false;
        for (String line : output.split("\n")) {
            if (line.startsWith("Display #")) main = line.startsWith("Display #0 ");
            if (main && line.contains("mResumedActivity:")) return line.trim();
        }
        return "";
    }

    // Read only the active chooser or cloner in memory. Verify the same task again before tapping.
    private String verifiedClonePage;
    private boolean tapFitItem(SlotInfo slot, String top, boolean chooser) throws Exception {
        String xml = cmd("/system/bin/uiautomator", "dump", "/dev/stdout");
        int start = xml.indexOf("<hierarchy");
        int end = xml.indexOf("</hierarchy>");
        if (start < 0 || end < start) return false;
        org.xmlpull.v1.XmlPullParser parser = android.util.Xml.newPullParser();
        parser.setInput(new java.io.StringReader(xml.substring(start, end + 12)));
        boolean mv = MV.equals(slot.pkg);
        String label = mv ? "Multiverse App Cloner" : slot.pkg.equals(ROBLOX_PKG) ? "Roblox" :
                isBlackBox(slot.pkg) ? defaultSlotName(slot.userId, slot.pkg) :
                (slot.pkg.equals("multi.parallel.dualspace.cloner") ? "Multi Parallel" : "Multiple Accounts");
        boolean verified = !chooser;
        String id = "android.miui:id/app" + (slot.userId == 999 ? "2" : "1");
        String bounds = null, open = null;
        boolean dashboard = false, cloned = false;
        String scroll = null;
        while (parser.next() != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
            if (parser.getEventType() != org.xmlpull.v1.XmlPullParser.START_TAG ||
                    !"node".equals(parser.getName())) continue;
            String text = parser.getAttributeValue(null, "text");
            String pkg = parser.getAttributeValue(null, "package");
            if (mv && !chooser && slot.pkg.equals(pkg)) {
                if ("Open in Multiverse".equals(text)) open = parser.getAttributeValue(null, "bounds");
                if ("Add App".equals(text)) dashboard = true;
                if ("Cloned".equals(text)) cloned = true;
                if ("true".equals(parser.getAttributeValue(null,"scrollable")))
                    scroll = parser.getAttributeValue(null,"bounds");
            }
            if (chooser && "android".equals(pkg) && label.equals(text)) verified = true;
            boolean match = chooser ? "android".equals(pkg) && id.equals(parser.getAttributeValue(null,"resource-id"))
                    : slot.pkg.equals(pkg) && "Roblox".equals(text);
            if (match) {
                if (bounds != null) return false;
                bounds = parser.getAttributeValue(null,"bounds");
            }
        }
        if (!verified) return false;
        if (mv && !chooser) {
            if (dashboard) verifiedClonePage = null;
            if (open != null && (bounds != null || top.equals(verifiedClonePage))) {
                bounds = open;
                verifiedClonePage = null;
            } else if (open == null && cloned && bounds != null && scroll != null && !dashboard) {
                Matcher region = Pattern.compile("[0-9]+").matcher(scroll);
                int[] xy = new int[4];
                for (int i=0; i<4; i++) {
                    if (!region.find()) return false;
                    xy[i] = Integer.parseInt(region.group());
                }
                if (!top.equals(foreground())) return false;
                verifiedClonePage = top;
                String center = String.valueOf((xy[0]+xy[2])/2);
                int inset = (xy[3]-xy[1])/6;
                cmd("/system/bin/input","-d","0","swipe",center,String.valueOf(xy[3]-inset),
                        center,String.valueOf(xy[1]+inset),"400");
                return true;
            } else if (!dashboard) return false;
        }
        if (bounds == null) return false;
        Matcher b = Pattern.compile("\\[(\\d+),(\\d+)\\]\\[(\\d+),(\\d+)\\]").matcher(bounds);
        if (!b.matches() || !top.equals(foreground())) return false;
        int x = (Integer.parseInt(b.group(1)) + Integer.parseInt(b.group(3))) / 2;
        int y = (Integer.parseInt(b.group(2)) + Integer.parseInt(b.group(4))) / 2;
        cmd("/system/bin/input", "-d", "0", "tap", String.valueOf(x), String.valueOf(y));
        return true;
    }

    private void beginFit(SlotInfo slot, boolean mp, boolean ma) throws Exception {
        if (fitting >= 0) throw new IOException("Tunggu slot sebelumnya selesai dibuka.");
        if (slot.userId < 0) throw new IOException("Slot ini tidak mendukung Fit otomatis.");
        boolean mv = MV.equals(slot.pkg);
        boolean bb = isBlackBox(slot.pkg);
        if ((mp || mv || bb) && !slot.hasRoblox) {
            try { cmd("/system/bin/am", "force-stop", "--user", String.valueOf(slot.userId), slot.pkg); } catch (Exception ignored) {}
            try { Thread.sleep(500); } catch (InterruptedException ignored) {}
        }
        if (mp) {
            cmd("/system/bin/am", "start", "--user", String.valueOf(slot.userId), "--display", "0",
                    "-a", "android.intent.action.VIEW", "-n", slot.pkg + "/.components.ui.AppLoadingActivity",
                    "--es", "app_packagename", ROBLOX_PKG, "--ei", "app_userid", "0");
        } else {
            if (ma && slot.taskId >= 0 && slot.pid > 0 && slot.displayId > 0) moveSlot(slot, 0);
            else launchSlot(slot.slotId, "", 0, -1);
        }
        verifiedClonePage = null;
        fitting = slot.slotId;
        new Thread(() -> {
            boolean picked = false, tapped = false;
            long deadline = SystemClock.elapsedRealtime() + (mv ? 65000 : 50000);
            try {
                while (SystemClock.elapsedRealtime() < deadline) {
                    watchdogPausedUntilMs = SystemClock.elapsedRealtime() + 15000L;
                    Thread.sleep(650);
                    String top = foreground();
                    if (!picked && top.contains(CHOOSER)) {
                        picked = tapFitItem(slot, top, true);
                        if (!picked) record("Fit: pilih salinan MIUI secara manual.");
                        continue;
                    }
                    if (!top.contains(" u" + slot.userId + " " + slot.pkg + "/")) {
                        if (!top.isEmpty() && !top.contains(CHOOSER) && !top.contains("id.pannpanns.idledeck/")) break;
                        continue;
                    }
                    if (mv) {
                        if (top.contains("/.Launcher") || top.contains("/com.multiverseapp.Launcher")) {
                            tapFitItem(slot, top, false);
                            continue;
                        }
                        if (!top.contains(".engine.stubs.") || top.contains(".A000 ")) continue;
                    }
                    if (bb) {
                        if (!tapped && top.contains(".view.main.MainActivity")) {
                            tapped = tapFitItem(slot, top, false);
                            if (tapped) continue;
                        }
                        if (!top.contains(".proxy.ProxyActivity")) continue;
                    }
                    if (ma && !tapped && !top.contains("ActivityProxy") && !top.contains("Splash")
                            && !top.contains("BlockActivity") && !top.contains("LauncherAlias")) {
                        tapped = tapFitItem(slot, top, false);
                        if (tapped) continue;
                    }
                    if ((mp && !top.contains("StubActivity")) || (ma && !top.contains("ActivityProxy"))) continue;
                    if (slot.pkg.equals(ROBLOX_PKG) && !top.contains("ActivityNativeMain")) continue;
                    // Multi Parallel reuses the splash stub for ActivityNativeMain; BlackBox draws in ~1.8s.
                    Thread.sleep(mp ? 6500 : (bb ? 2200 : 650));
                    if ((mp || bb) && !foreground().contains(" u" + slot.userId + " " + slot.pkg + "/")) continue;
                    synchronized (IdleDeckEngine.this) {
                        scan(false);
                        SlotInfo live = slotById.get(slot.slotId);
                        if (live == null) break;
                        if (live.pid <= 0 || live.taskId < 0 || ((ma || mp || mv || bb) && !live.hasRoblox)) continue;
                        boolean returnToGrid = live.displayId == 0 && foreground().contains(" t" + live.taskId + "}");
                        moveSlot(live, ensureVd(live.slotId));
                        if (returnToGrid) cmd("/system/bin/am", "start", "--user", "0", "--display", "0",
                                "-n", "id.pannpanns.idledeck/.MainActivity", "--ez", "liveGrid", "true");
                        record("Fit selesai: " + slot.defaultName);
                        return;
                    }
                }
                record("Fit tertunda: cek pilihan aplikasi atau iklan di " + slot.defaultName);
                if (mp || mv || bb) {
                    try { cmd("/system/bin/am", "force-stop", "--user", String.valueOf(slot.userId), slot.pkg); } catch (Exception ignored) {}
                }
                try {
                    cmd("/system/bin/am", "start", "--user", "0", "--display", "0",
                            "-n", "id.pannpanns.idledeck/.MainActivity", "--ez", "liveGrid", "true");
                } catch (Exception ignored) {}
            } catch (Exception ex) {
                Log.w(TAG, "Fit failed for " + slot.slotId, ex);
                record("Fit gagal: " + slot.defaultName);
            } finally { watchdogPausedUntilMs = SystemClock.elapsedRealtime() + 12000L; fitting = -1; }
        }, "IdleDeckFit").start();
    }

    private synchronized String execute(int op, int arg1, String payload) throws Exception {
        if (op == Protocol.OP_LIST_INSTALLED_PKGS) {
            return listInstalledThirdPartyPackages();
        }

        boolean isConfigOnly = (op == Protocol.OP_SET_TRIM_INTERVAL
                || op == Protocol.OP_SET_ANTI_AFK
                || op == Protocol.OP_SET_WATCHDOG
                || op == Protocol.OP_SET_WEBHOOK
                || op == Protocol.OP_WEBHOOK_TEST
                || op == Protocol.OP_SET_FPS_CAP
                || op == Protocol.OP_SEND_INPUT
                || op == Protocol.OP_SET_ALIASES
                || op == Protocol.OP_APL_ACTION);
        boolean forceFull = (op == Protocol.OP_STATUS && arg1 == 1)
                || op == Protocol.OP_SET_CUSTOM_PKGS
                || op == Protocol.OP_TOGGLE_OVERLAY;
        boolean forceRam = forceFull || op == Protocol.OP_TRIM_ONE || op == Protocol.OP_TRIM_ALL;

        if (op != Protocol.OP_RESTORE_CONFIG && (!isConfigOnly || slots.isEmpty())) {
            scan(forceFull);
        }

        switch (op) {
            case Protocol.OP_SESSION_SETTINGS:
                sessions = new JSONObject(payload);
                if (arg1 >= 0 && fitting != arg1) refreshDisplays(arg1);
                break;
            case Protocol.OP_SET_ALIASES:
                if (payload != null && !payload.isEmpty()) {
                    updateAliasesFromJson(new JSONObject(payload));
                }
                break;
            case Protocol.OP_APL_ACTION:
                handleAplAction(payload);
                break;
            case Protocol.OP_JOIN_SLOT: {
                SlotInfo target = slotById.get(arg1);
                if (target == null || !ROBLOX_PKG.equals(target.pkg)) throw new IOException("Gunakan Play di klon.");
                String link = gameFor(arg1,payload);
                if (link.isEmpty()) throw new IOException("Isi tautan game dahulu.");
                launchSlot(arg1,link,Math.max(0,target.displayId),-1);
                record("Permintaan masuk game: " + displayNameFor(arg1));
                break;
            }
            case Protocol.OP_STATUS: break;
            case Protocol.OP_FIT: {
                watchdogPausedUntilMs = SystemClock.elapsedRealtime() + 15000L;
                SlotInfo slot = slotById.get(arg1);
                if (slot == null) throw new IOException("Slot tidak ditemukan.");
                boolean mp = slot.pkg.equals("multi.parallel.dualspace.cloner");
                boolean ma = slot.pkg.equals("com.excelliance.multiaccounts");
                boolean bb = isBlackBox(slot.pkg);
                if (slot.taskId >= 0 && slot.pid > 0 && (!(mp || ma || MV.equals(slot.pkg) || bb) || slot.hasRoblox)) {
                    moveSlot(slot, ensureVd(arg1));
                } else {
                    beginFit(slot, mp, ma);
                }
                break;
            }
            case Protocol.OP_SHOW: showSlot(arg1); break;
            case Protocol.OP_HIDE: hideSlot(arg1); break;
            case Protocol.OP_HIDE_ALL:
                for (SlotInfo s : slots) { if (s.taskId >= 0 && s.pid > 0) hideSlot(s.slotId); }
                break;
            case Protocol.OP_RELEASE_ALL:
                disableOverlayInternal();
                for (int i = slots.size() - 1; i >= 0; i--) {
                    SlotInfo s = slots.get(i);
                    if (s.taskId >= 0) { try { moveSlot(s, 0); } catch (Exception ignored) {} }
                    releaseVd(s.slotId);
                }
                record("Semua layar virtual dilepas");
                break;
            case Protocol.OP_STOP: {
                SlotInfo s = slotById.get(arg1);
                if (s != null) {
                    cmd("/system/bin/am", "force-stop", "--user", String.valueOf(s.userId), s.pkg);
                    releaseVd(s.slotId);
                    ramCache.remove(s.slotId);
                    record("Stop " + displayNameFor(s.slotId));
                }
                break;
            }
            case Protocol.OP_STOP_ALL:
                disableOverlayInternal();
                for (SlotInfo s : slots) {
                    try { cmd("/system/bin/am", "force-stop", "--user", String.valueOf(s.userId), s.pkg); } catch (Exception ignored) {}
                    releaseVd(s.slotId);
                    ramCache.remove(s.slotId);
                }
                record("Stop Semua (" + slots.size() + " slot)");
                break;
            case Protocol.OP_TRIM_ONE: trimSlot(arg1, false); break;
            case Protocol.OP_TRIM_ALL: {
                int trimmed = 0;
                for (SlotInfo s : slots) {
                    if (s.pid > 0) {
                        try { trimSlot(s.slotId, false); trimmed++; } catch (Exception ignored) {}
                    }
                }
                if (trimmed == 0) throw new IOException("Tidak ada game aktif untuk di-trim.");
                break;
            }
            case Protocol.OP_SET_TRIM_INTERVAL: scheduleTrim(arg1); break;
            case Protocol.OP_BATCH_LAUNCH: {
                JSONObject obj = payload != null && !payload.isEmpty() ? new JSONObject(payload) : new JSONObject();
                batchLaunch(parseIntArray(payload, "users"), obj.optString("uri", ""));
                break;
            }
            case Protocol.OP_SET_VD_PROFILE: setVdProfile(arg1); break;
            case Protocol.OP_TOGGLE_OVERLAY: toggleOverlay(arg1 != 0); break;
            case Protocol.OP_SET_WATCHDOG: configureWatchdog(payload); break;
            case Protocol.OP_QUICK_SWITCH: quickSwitch(arg1); break;
            case Protocol.OP_SET_OVERLAY_PRESET: setOverlayPreset(arg1); break;
            case Protocol.OP_SET_ANTI_AFK: configureAntiAfk(payload); break;
            case Protocol.OP_ANTI_AFK_NOW: runAntiAfkCycle(false); break;
            case Protocol.OP_SET_WEBHOOK: configureWebhook(payload); break;
            case Protocol.OP_WEBHOOK_TEST: testWebhook(payload); break;
            case Protocol.OP_SET_FPS_CAP: setFpsCap(arg1); break;
            case Protocol.OP_RESTORE_CONFIG: restoreConfig(payload); scan(false); break;
            case Protocol.OP_FINISH_AFK: finishAfkMode(); break;
            case Protocol.OP_SEND_INPUT: sendSlotInput(arg1, payload); break;
            case Protocol.OP_SET_AUTO_DOCK: setAutoDock(arg1 != 0); break;
            case Protocol.OP_AUTO_DOCK_NOW: dockScannedSlots(); break;
            case Protocol.OP_SPLIT_LAUNCH: {
                JSONObject obj = payload != null && !payload.isEmpty() ? new JSONObject(payload) : new JSONObject();
                splitLaunch(parseIntArray(payload, "users"), obj.optString("uri", ""));
                break;
            }
            case Protocol.OP_TRIO_LAUNCH: {
                JSONObject obj = payload != null && !payload.isEmpty() ? new JSONObject(payload) : new JSONObject();
                trioLaunch(parseIntArray(payload, "users"), obj.optString("uri", ""));
                break;
            }
            case Protocol.OP_DUO_FLOAT_LAUNCH: {
                JSONObject obj = payload != null && !payload.isEmpty() ? new JSONObject(payload) : new JSONObject();
                duoFloatLaunch(parseIntArray(payload, "users"), obj.optString("uri", ""));
                break;
            }
            case Protocol.OP_SET_CUSTOM_PKGS:
                setCustomPackages(payload);
                break;
            default:
                throw new IllegalArgumentException("Operasi tidak dikenal: " + op);
        }

        boolean needsPostScan = (op == Protocol.OP_SHOW
                || op == Protocol.OP_HIDE
                || op == Protocol.OP_HIDE_ALL
                || op == Protocol.OP_RELEASE_ALL
                || op == Protocol.OP_STOP
                || op == Protocol.OP_STOP_ALL
                || op == Protocol.OP_BATCH_LAUNCH
                || op == Protocol.OP_TOGGLE_OVERLAY
                || op == Protocol.OP_SET_OVERLAY_PRESET
                || op == Protocol.OP_QUICK_SWITCH
                || op == Protocol.OP_FINISH_AFK
                || op == Protocol.OP_SPLIT_LAUNCH
                || op == Protocol.OP_TRIO_LAUNCH
                || op == Protocol.OP_DUO_FLOAT_LAUNCH
                || op == Protocol.OP_SET_CUSTOM_PKGS);
        if (needsPostScan) {
            try { Thread.sleep(220); } catch (InterruptedException ignored) {}
            scan(op == Protocol.OP_SET_CUSTOM_PKGS || op == Protocol.OP_FINISH_AFK);
        }
        return buildStateJson(forceRam);
    }

    private String buildStateJson(boolean forceRam) throws Exception {
        JSONObject root = new JSONObject();
        JSONArray slotArr = new JSONArray();

        Map<Integer, Integer> displayIdToOverlayNum = new HashMap<>();
        for (Map.Entry<Integer, Integer> e : overlayDisplayIds.entrySet()) {
            displayIdToOverlayNum.put(e.getValue(), e.getKey());
        }

        for (SlotInfo s : slots) {
            JSONObject item = new JSONObject();
            item.put("userId", s.slotId);
            item.put("androidUserId", s.userId);
            item.put("pkg", s.pkg);
            item.put("isCustom", s.isCustom);
            item.put("defaultName", s.defaultName);
            item.put("userRunning", s.userRunning);
            item.put("taskId", s.taskId);
            item.put("displayId", s.displayId);
            item.put("resumed", s.resumed);
            item.put("pid", s.pid);
            item.put("fitting", fitting == s.slotId);
            boolean knownContainer = MV.equals(s.pkg) || isBlackBox(s.pkg)
                    || s.pkg.equals("com.excelliance.multiaccounts")
                    || s.pkg.equals("multi.parallel.dualspace.cloner");
            item.put("containerOnly", knownContainer && !s.hasRoblox);
            item.put("ramKib", readRamKibCached(s.slotId, s.pid, forceRam));

            VirtualDisplay vd = vdMap.get(s.slotId);
            boolean onVd = vd != null && vd.getDisplay() != null && vd.getDisplay().getDisplayId() == s.displayId;
            Integer ovNum = displayIdToOverlayNum.get(s.displayId);

            VdSpec spec = new VdSpec(s, vdProfile);
            String displayKind;
            if (s.taskId < 0) displayKind = s.pid > 0 ? "Latar belakang" : "Belum dibuka";
            else if (s.displayId == 0) displayKind = s.resumed ? "Layar utama" : "Di HP";
            else if (onVd) {
                android.graphics.Point size = new android.graphics.Point();
                vd.getDisplay().getRealSize(size);
                displayKind = "Virtual " + size.x + "x" + size.y;
            }
            else if (ovNum != null) displayKind = "Mini Monitor #" + ovNum;
            else displayKind = "Layar #" + s.displayId;

            Preview live = previews.get(s.slotId);
            item.put("frameW", live == null ? spec.w : live.source.getWidth());
            item.put("frameH", live == null ? spec.h : live.source.getHeight());
            item.put("onVd", onVd && s.taskId >= 0 && s.pid > 0);
            item.put("displayKind", displayKind);
            item.put("lastTrim", lastTrimMap.containsKey(s.slotId) ? lastTrimMap.get(s.slotId) : "Belum diukur");
            slotArr.put(item);
        }

        loadFpsCapIfNeeded();
        refreshTempsCached(forceRam);
        root.put("slots", slotArr);
        root.put("cpuTempC", cachedCpuTempC);
        root.put("cpuUsagePct", cachedCpuUsagePct);
        root.put("batTempC", cachedBatTempC);
        root.put("batteryPct", cachedBatteryPct);
        root.put("sysRamTotalKib", cachedMemTotalKib);
        root.put("sysRamAvailKib", cachedMemAvailKib);
        root.put("sysRamUsedKib", Math.max(0L, cachedMemTotalKib - cachedMemAvailKib));
        root.put("vdProfile", vdProfile);
        root.put("overlayPreset", overlayPreset);
        root.put("fpsCap", currentFpsCap);
        root.put("overlayActive", !overlayDisplayIds.isEmpty());
        root.put("autoDockEnabled", autoDockEnabled);
        root.put("trimSeconds", trimSeconds);
        root.put("trimMinutes", trimSeconds / 60);
        root.put("watchdogEnabled", watchdogEnabled);
        root.put("watchdogUri", watchdogUri);
        root.put("antiAfkMinutes", antiAfkMinutes);
        root.put("antiAfkMode", antiAfkMode);
        root.put("webhookMinutes", webhookMinutes);
        root.put("webhookConfigured", webhookUrl != null && !webhookUrl.isEmpty());
        root.put("lastWebhookStatus", lastWebhookStatus);

        JSONArray wdUsers = new JSONArray();
        for (int sid : watchdogSlots) wdUsers.put(sid);
        root.put("watchdogUsers", wdUsers);

        JSONArray cpArr = new JSONArray();
        for (String cp : customPackages) cpArr.put(cp);
        root.put("customPackages", cpArr);

        JSONArray histArr = new JSONArray();
        for (String h : history) histArr.put(h);
        root.put("history", histArr);
        java.util.LinkedHashMap<Integer, String> activeNames = new java.util.LinkedHashMap<>();
        for (SlotInfo s : slots) {
            activeNames.put(s.slotId, displayNameFor(s.slotId));
        }
        if (!activeNames.isEmpty()) {
            aplTracker.syncActiveSlots(activeNames);
        }
        root.put("aplTracker", aplTracker.toJson());
        return root.toString();
    }

    private Bitmap captureDisplayBitmap(String displayArg) {
        Process proc = null;
        try {
            ProcessBuilder pb = displayArg == null
                    ? new ProcessBuilder("/system/bin/screencap")
                    : new ProcessBuilder("/system/bin/screencap", "-d", displayArg);
            pb.environment().remove("CLASSPATH");
            proc = pb.start();
            ByteArrayOutputStream rawOut = new ByteArrayOutputStream(512 * 1024);
            try (InputStream is = proc.getInputStream()) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = is.read(buf)) != -1) rawOut.write(buf, 0, n);
            }
            if (proc.waitFor() == 0 && rawOut.size() >= 16) {
                byte[] raw = rawOut.toByteArray();
                int w = readLeInt(raw, 0);
                int h = readLeInt(raw, 4);
                int fmt = readLeInt(raw, 8);
                if (fmt == 1 && w > 0 && h > 0 && w <= 4096 && h <= 4096) {
                    long pixelBytes = (long) w * (long) h * 4L;
                    int hdr = (raw.length == 16 + pixelBytes) ? 16
                            : (raw.length == 12 + pixelBytes) ? 12 : -1;
                    if (hdr > 0) {
                        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                        bmp.copyPixelsFromBuffer(ByteBuffer.wrap(raw, hdr, (int) pixelBytes));
                        return bmp;
                    }
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (proc != null) proc.destroy();
        }
        return null;
    }

    private static int readLeInt(byte[] b, int off) {
        return (b[off] & 0xFF)
                | ((b[off + 1] & 0xFF) << 8)
                | ((b[off + 2] & 0xFF) << 16)
                | ((b[off + 3] & 0xFF) << 24);
    }

    private byte[] encodeBitmapScaledJpeg(Bitmap bmp, int maxDimLimit, int quality, int[] outDims) {
        Bitmap scaled = bmp;
        try {
            int w = bmp.getWidth();
            int h = bmp.getHeight();
            int maxDim = Math.max(w, h);
            if (maxDimLimit > 0 && maxDim > maxDimLimit) {
                float ratio = (float) maxDimLimit / (float) maxDim;
                int nw = Math.max(1, Math.round(w * ratio));
                int nh = Math.max(1, Math.round(h * ratio));
                scaled = Bitmap.createScaledBitmap(bmp, nw, nh, true);
                w = nw;
                h = nh;
            }
            if (outDims != null && outDims.length >= 2) {
                outDims[0] = w;
                outDims[1] = h;
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream(49152);
            scaled.compress(Bitmap.CompressFormat.JPEG, quality, out);
            return out.toByteArray();
        } finally {
            if (scaled != bmp) scaled.recycle();
            bmp.recycle();
        }
    }

    private byte[] captureDisplayRawOrPngJpeg(String displayArg, int maxDimLimit, int quality, int[] outDims) {
        int q = Math.max(40, Math.min(96, quality <= 0 ? 78 : quality));
        int capMax = maxDimLimit <= 0 ? 960 : Math.min(1920, Math.max(360, maxDimLimit));

        // Fast path: raw RGBA screencap (avoids PNG encode + decode overhead -> 2-3x faster Live Grid & Phone Screen)
        Process proc = null;
        try {
            ProcessBuilder pb = displayArg == null
                    ? new ProcessBuilder("/system/bin/screencap")
                    : new ProcessBuilder("/system/bin/screencap", "-d", displayArg);
            pb.environment().remove("CLASSPATH");
            proc = pb.start();
            ByteArrayOutputStream rawOut = new ByteArrayOutputStream(512 * 1024);
            try (InputStream is = proc.getInputStream()) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = is.read(buf)) != -1) rawOut.write(buf, 0, n);
            }
            if (proc.waitFor() == 0 && rawOut.size() >= 16) {
                byte[] raw = rawOut.toByteArray();
                int w = readLeInt(raw, 0);
                int h = readLeInt(raw, 4);
                int fmt = readLeInt(raw, 8);
                if (fmt == 1 && w > 0 && h > 0 && w <= 4096 && h <= 4096) {
                    long pixelBytes = (long) w * (long) h * 4L;
                    int hdr = (raw.length == 16 + pixelBytes) ? 16
                            : (raw.length == 12 + pixelBytes) ? 12 : -1;
                    if (hdr > 0) {
                        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                        bmp.copyPixelsFromBuffer(ByteBuffer.wrap(raw, hdr, (int) pixelBytes));
                        return encodeBitmapScaledJpeg(bmp, capMax, q, outDims);
                    }
                }
            }
        } catch (Exception ex) {
            Log.w(TAG, "Raw screencap failed, falling back to PNG", ex);
        } finally {
            if (proc != null) proc.destroy();
        }

        // Fallback: screencap -p
        Process pngProc = null;
        try {
            ProcessBuilder pb = displayArg == null
                    ? new ProcessBuilder("/system/bin/screencap", "-p")
                    : new ProcessBuilder("/system/bin/screencap", "-p", "-d", displayArg);
            pb.environment().remove("CLASSPATH");
            pngProc = pb.start();
            ByteArrayOutputStream raw = new ByteArrayOutputStream(131072);
            try (InputStream is = pngProc.getInputStream()) {
                byte[] buf = new byte[32768];
                int n;
                while ((n = is.read(buf)) != -1) raw.write(buf, 0, n);
            }
            if (pngProc.waitFor() != 0 || raw.size() < 128) return null;
            byte[] png = raw.toByteArray();
            Bitmap bmp = BitmapFactory.decodeByteArray(png, 0, png.length);
            if (bmp == null) return null;
            return encodeBitmapScaledJpeg(bmp, capMax, q, outDims);
        } catch (Exception ex) {
            Log.w(TAG, "PNG screencap fallback failed", ex);
            return null;
        } finally {
            if (pngProc != null) pngProc.destroy();
        }
    }

    private Bitmap capturePreviewRamBitmap(Preview p) {
        if (p == null) return null;
        byte[] copy;
        int w, h, stride;
        synchronized (p.frameLock) {
            if (p.latestRgba == null || p.latestW <= 0 || p.latestH <= 0) return null;
            if ((SystemClock.uptimeMillis() - p.latestFrameMs) > 12000L) return null;
            w = p.latestW;
            h = p.latestH;
            stride = p.latestStride;
            int need = stride * h;
            if (p.latestRgba.length < need) return null;
            copy = new byte[need];
            System.arraycopy(p.latestRgba, 0, copy, 0, need);
        }
        int rowPixels = stride / 4;
        if (rowPixels < w) return null;
        Bitmap rawBmp = Bitmap.createBitmap(rowPixels, h, Bitmap.Config.ARGB_8888);
        rawBmp.copyPixelsFromBuffer(ByteBuffer.wrap(copy));
        try {
            int cx = 0, cy = 0, cw = w, ch = h;
            android.graphics.Point realSize = new android.graphics.Point();
            if (p.screen != null && p.screen.isValid()) {
                p.screen.getRealSize(realSize);
                if (realSize.x > 0 && realSize.y > 0) {
                    float scale = Math.min((float) w / realSize.x, (float) h / realSize.y);
                    int contentW = Math.max(1, Math.min(w, Math.round(realSize.x * scale)));
                    int contentH = Math.max(1, Math.min(h, Math.round(realSize.y * scale)));
                    cx = Math.max(0, (w - contentW) / 2);
                    cy = Math.max(0, (h - contentH) / 2);
                    cw = Math.min(contentW, w - cx);
                    ch = Math.min(contentH, h - cy);
                }
            }
            if (cw < 560 || ch < 300) {
                rawBmp.recycle();
                return null;
            }
            if (cx != 0 || cy != 0 || cw != rowPixels || ch != h) {
                Bitmap cropped = Bitmap.createBitmap(rawBmp, cx, cy, cw, ch);
                rawBmp.recycle();
                return cropped;
            }
            return rawBmp;
        } catch (Throwable t) {
            if (!rawBmp.isRecycled()) rawBmp.recycle();
            return null;
        }
    }

    private byte[] captureFromPreviewRam(Preview p, int maxDimLimit, int quality, int[] outDims) {
        byte[] copy;
        int w, h, stride;
        synchronized (p.frameLock) {
            if (p.latestRgba == null || p.latestW <= 0 || p.latestH <= 0) return null;
            // Reuse RAM frame up to 12s so static/AFK slots never stall by spawning slow /system/bin/screencap
            if ((SystemClock.uptimeMillis() - p.latestFrameMs) > 12000L) return null;
            w = p.latestW;
            h = p.latestH;
            stride = p.latestStride;
            copy = new byte[stride * h];
            System.arraycopy(p.latestRgba, 0, copy, 0, Math.min(copy.length, p.latestRgba.length));
        }
        int rowPixels = stride / 4;
        if (rowPixels < w) return null;
        Bitmap rawBmp = Bitmap.createBitmap(rowPixels, h, Bitmap.Config.ARGB_8888);
        rawBmp.copyPixelsFromBuffer(ByteBuffer.wrap(copy));
        Bitmap cropped = rawBmp;
        try {
            // Crop stride padding & MIUI letterbox so remote stream is always crisp 16:9 upright
            int cx = 0, cy = 0, cw = w, ch = h;
            android.graphics.Point realSize = new android.graphics.Point();
            if (p.screen != null && p.screen.isValid()) {
                p.screen.getRealSize(realSize);
                if (realSize.x > 0 && realSize.y > 0) {
                    float scale = Math.min((float) w / realSize.x, (float) h / realSize.y);
                    int contentW = Math.max(1, Math.min(w, Math.round(realSize.x * scale)));
                    int contentH = Math.max(1, Math.min(h, Math.round(realSize.y * scale)));
                    cx = Math.max(0, (w - contentW) / 2);
                    cy = Math.max(0, (h - contentH) / 2);
                    cw = Math.min(contentW, w - cx);
                    ch = Math.min(contentH, h - cy);
                }
            }
            if (cx != 0 || cy != 0 || cw != rowPixels || ch != h) {
                cropped = Bitmap.createBitmap(rawBmp, cx, cy, cw, ch);
                rawBmp.recycle();
            }
            int q = Math.max(40, Math.min(96, quality <= 0 ? 78 : quality));
            return encodeBitmapScaledJpeg(cropped, maxDimLimit, q, outDims);
        } catch (Throwable t) {
            if (cropped != rawBmp) cropped.recycle();
            if (!rawBmp.isRecycled()) rawBmp.recycle();
            return null;
        }
    }

    private byte[] captureDisplayJpeg(int slotId, int maxWidth, int quality, int[] outDims) {
        if (slotId == Protocol.PHONE_SCREEN_SLOT_ID) {
            return captureDisplayRawOrPngJpeg(null, maxWidth, quality, outDims);
        }
        Preview p = previews.get(slotId);
        if (p == null || p.display <= 0) return null;
        p.streamInterestUntilMs = SystemClock.uptimeMillis() + 3500L;
        byte[] fastRam = captureFromPreviewRam(p, maxWidth, quality, outDims);
        if (fastRam != null && fastRam.length > 0) {
            return fastRam;
        }
        return captureDisplayRawOrPngJpeg(String.valueOf(p.display), maxWidth, quality, outDims);
    }

    private boolean injectNormalizedTouch(int slotId, int displayId, int actionCode, float u, float v) {
        int disp;
        android.graphics.Point size = new android.graphics.Point();
        if (slotId == Protocol.PHONE_SCREEN_SLOT_ID) {
            disp = android.view.Display.DEFAULT_DISPLAY;
            try {
                DisplayManager dm = shellContext().getSystemService(DisplayManager.class);
                android.view.Display d0 = dm != null ? dm.getDisplay(android.view.Display.DEFAULT_DISPLAY) : null;
                if (d0 == null || !d0.isValid()) return false;
                d0.getRealSize(size);
            } catch (Exception ex) {
                return false;
            }
        } else {
            Preview target = previews.get(slotId);
            if (target == null || target.display <= 0) return false;
            disp = (displayId > 0 && target.display == displayId) ? displayId : target.display;
            target.screen.getRealSize(size);
            if (!target.screen.isValid()) return false;
        }
        if (size.x <= 0 || size.y <= 0) return false;
        float cu = Float.isFinite(u) ? Math.max(0f, Math.min(1f, u)) : 0.5f;
        float cv = Float.isFinite(v) ? Math.max(0f, Math.min(1f, v)) : 0.5f;
        float x = cu * size.x;
        float y = cv * size.y;

        long now = SystemClock.uptimeMillis();
        int motionAction;
        long downTime;
        switch (actionCode) {
            case 0:
                motionAction = MotionEvent.ACTION_DOWN;
                downTime = now;
                remoteDownTimes.put(slotId, downTime);
                break;
            case 1:
                motionAction = MotionEvent.ACTION_MOVE;
                downTime = remoteDownTimes.getOrDefault(slotId, now);
                break;
            case 2:
                motionAction = MotionEvent.ACTION_UP;
                downTime = remoteDownTimes.getOrDefault(slotId, now);
                remoteDownTimes.remove(slotId);
                break;
            default:
                motionAction = MotionEvent.ACTION_CANCEL;
                downTime = remoteDownTimes.getOrDefault(slotId, now);
                remoteDownTimes.remove(slotId);
                break;
        }

        MotionEvent event = MotionEvent.obtain(downTime, now, motionAction, x, y, 0);
        event.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
        try {
            android.view.InputEvent.class.getMethod("setDisplayId", int.class).invoke(event, disp);
            Object manager = shellContext().getSystemService(Context.INPUT_SERVICE);
            return Boolean.TRUE.equals(manager.getClass().getMethod("injectInputEvent",
                    android.view.InputEvent.class, int.class).invoke(manager, event, 0));
        } catch (Exception ex) {
            Log.w(TAG, "injectNormalizedTouch failed", ex);
            return false;
        } finally {
            event.recycle();
        }
    }

    private boolean injectNormalizedSwipe(int slotId, int displayId, float u1, float v1, float u2, float v2, int durationMs) {
        int disp;
        android.graphics.Point size = new android.graphics.Point();
        if (slotId == Protocol.PHONE_SCREEN_SLOT_ID) {
            disp = android.view.Display.DEFAULT_DISPLAY;
            try {
                DisplayManager dm = shellContext().getSystemService(DisplayManager.class);
                android.view.Display d0 = dm != null ? dm.getDisplay(android.view.Display.DEFAULT_DISPLAY) : null;
                if (d0 == null || !d0.isValid()) return false;
                d0.getRealSize(size);
            } catch (Exception ex) {
                return false;
            }
        } else {
            Preview target = previews.get(slotId);
            if (target == null || target.display <= 0) return false;
            disp = (displayId > 0 && target.display == displayId) ? displayId : target.display;
            target.screen.getRealSize(size);
            if (!target.screen.isValid()) return false;
        }
        if (size.x <= 0 || size.y <= 0) return false;
        int x1 = Math.round(Math.max(0f, Math.min(1f, u1)) * size.x);
        int y1 = Math.round(Math.max(0f, Math.min(1f, v1)) * size.y);
        int x2 = Math.round(Math.max(0f, Math.min(1f, u2)) * size.x);
        int y2 = Math.round(Math.max(0f, Math.min(1f, v2)) * size.y);
        int dur = Math.max(40, Math.min(1500, durationMs <= 0 ? 180 : durationMs));
        try {
            if (disp == android.view.Display.DEFAULT_DISPLAY) {
                cmd("/system/bin/input", "swipe",
                        String.valueOf(x1), String.valueOf(y1),
                        String.valueOf(x2), String.valueOf(y2),
                        String.valueOf(dur));
            } else {
                cmd("/system/bin/input", "-d", String.valueOf(disp), "swipe",
                        String.valueOf(x1), String.valueOf(y1),
                        String.valueOf(x2), String.valueOf(y2),
                        String.valueOf(dur));
            }
            return true;
        } catch (Exception ex) {
            Log.w(TAG, "injectNormalizedSwipe failed", ex);
            return false;
        }
    }

    @Override
    protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
        if (code == 16777115) {
            System.exit(0);
            return true;
        }
        if (code == Protocol.TRANSACTION_CAPTURE_FRAME) {
            data.enforceInterface(Protocol.TOKEN);
            int slotId = data.readInt();
            int maxWidth = data.readInt();
            int quality = data.readInt();
            long identity = Binder.clearCallingIdentity();
            int[] dims = new int[2];
            byte[] jpeg = null;
            try {
                jpeg = captureDisplayJpeg(slotId, maxWidth, quality, dims);
            } finally {
                Binder.restoreCallingIdentity(identity);
            }
            reply.writeNoException();
            reply.writeInt(dims[0]);
            reply.writeInt(dims[1]);
            reply.writeByteArray(jpeg);
            return true;
        }
        if (code == Protocol.TRANSACTION_TOUCH_UV) {
            data.enforceInterface(Protocol.TOKEN);
            int slotId = data.readInt();
            int displayId = data.readInt();
            int actionCode = data.readInt();
            float u = data.readFloat();
            float v = data.readFloat();
            long identity = Binder.clearCallingIdentity();
            boolean ok = false;
            try {
                ok = injectNormalizedTouch(slotId, displayId, actionCode, u, v);
            } finally {
                Binder.restoreCallingIdentity(identity);
            }
            reply.writeNoException();
            reply.writeInt(ok ? 1 : 0);
            return true;
        }
        if (code == Protocol.TRANSACTION_SWIPE_UV) {
            data.enforceInterface(Protocol.TOKEN);
            int slotId = data.readInt();
            int displayId = data.readInt();
            float u1 = data.readFloat();
            float v1 = data.readFloat();
            float u2 = data.readFloat();
            float v2 = data.readFloat();
            int durationMs = data.readInt();
            long identity = Binder.clearCallingIdentity();
            boolean ok = false;
            try {
                ok = injectNormalizedSwipe(slotId, displayId, u1, v1, u2, v2, durationMs);
            } finally {
                Binder.restoreCallingIdentity(identity);
            }
            reply.writeNoException();
            reply.writeInt(ok ? 1 : 0);
            return true;
        }
        if (code == Protocol.TRANSACTION_TOUCH) {
            data.enforceInterface(Protocol.TOKEN);
            Preview target = previews.get(data.readInt());
            int display = data.readInt();
            boolean sent = false;
            if (target != null && target.display == display && display > 0) {
                MotionEvent original = MotionEvent.CREATOR.createFromParcel(data);
                MotionEvent event = null;
                long identity = Binder.clearCallingIdentity();
                try {
                    event = target.mapTouch(original);
                    if (event == null) throw new IllegalStateException("Display released");
                    android.view.InputEvent.class.getMethod("setDisplayId", int.class).invoke(event, display);
                    Object manager = shellContext().getSystemService(Context.INPUT_SERVICE);
                    sent = Boolean.TRUE.equals(manager.getClass().getMethod("injectInputEvent",
                            android.view.InputEvent.class, int.class).invoke(manager, event, 0));
                } catch (Exception ex) {
                    Log.w(TAG, "Virtual display touch failed", ex);
                } finally {
                    Binder.restoreCallingIdentity(identity);
                    original.recycle();
                    if (event != null) event.recycle();
                }
            }
            reply.writeNoException();
            reply.writeInt(sent ? 1 : 0);
            return true;
        }
        if (code == Protocol.TRANSACTION_SURFACE) {
            data.enforceInterface(Protocol.TOKEN);
            Preview p = previews.get(data.readInt());
            int display = data.readInt();
            IBinder client = data.readStrongBinder();
            Surface surface = data.readInt() == 0 ? null : Surface.CREATOR.createFromParcel(data);
            long identity = Binder.clearCallingIdentity();
            boolean ok = false;
            try {
                ok = p != null && p.display == display && p.route(client, surface);
            } finally {
                Binder.restoreCallingIdentity(identity);
                if (!ok && surface != null) surface.release();
            }
            reply.writeNoException();
            reply.writeInt(ok ? 1 : 0);
            return true;
        }
        if (code != 1) return super.onTransact(code, data, reply, flags);
        data.enforceInterface(Protocol.TOKEN);
        int op = data.readInt();
        int arg1 = data.readInt();
        String payload = data.readString();

        long ident = Binder.clearCallingIdentity();
        try {
            String result = execute(op, arg1, payload);
            reply.writeNoException();
            reply.writeString(result);
        } catch (Throwable e) {
            Log.e(TAG, "Execute op=" + op + " failed", e);
            reply.writeNoException();
            String msg = e.getMessage();
            if (msg == null || msg.trim().isEmpty()) msg = e.getClass().getSimpleName();
            reply.writeString("!" + msg);
        } finally {
            Binder.restoreCallingIdentity(ident);
        }
        return true;
    }
}
