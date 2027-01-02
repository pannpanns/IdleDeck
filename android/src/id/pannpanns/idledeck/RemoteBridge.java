package id.pannpanns.idledeck;

import android.app.ActivityManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.IBinder;
import android.os.Parcel;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Shared in-process bridge between MainActivity, RemoteHostService, and RemoteServer.
 */
public final class RemoteBridge {
    private static final String TAG = "IdleDeckRemote";
    public static final String PREFS = "idledeck_prefs";
    public static final String KEY_REMOTE_ENABLED = "remote_server_enabled";
    public static final String KEY_REMOTE_PORT = "remote_server_port";
    public static final String KEY_REMOTE_PIN = "remote_server_pin";
    public static final int DEFAULT_PORT = 8765;

    public interface UiHooks {
        void onRemoteStateRefreshed(JSONObject rawState);
        void onRemoteJoinAll();
        void onRemoteGuardChanged();
        void onRemoteReconnectChanged();
        void onRemoteAliasChanged(int slotId, String alias);
        void onRemoteFitAll(boolean start);
        byte[] captureLiveTileJpeg(int slotId, int maxWidth, int quality, int[] outDims);
    }

    public interface StatusListener {
        void onRemoteStatusChanged();
    }

    private static volatile IBinder engineBinder;
    private static volatile IBinder queueBinder;
    private static volatile JSONObject lastRawState;
    private static volatile boolean batchFitting;
    private static volatile UiHooks uiHooks;
    private static volatile boolean serverRunning;
    private static volatile int connectedClients;
    private static volatile String serverError = "";
    private static final CopyOnWriteArrayList<StatusListener> listeners = new CopyOnWriteArrayList<>();

    private RemoteBridge() {}

    public static void setEngineBinder(IBinder b) {
        engineBinder = b;
    }

    public static IBinder getEngineBinder() {
        IBinder b = engineBinder;
        return (b != null && b.isBinderAlive()) ? b : null;
    }

    public static void setQueueBinder(IBinder b) {
        queueBinder = b;
    }

    public static IBinder getQueueBinder() {
        IBinder b = queueBinder;
        return (b != null && b.isBinderAlive()) ? b : null;
    }

    public static void setLastRawState(JSONObject raw) {
        if (raw != null) lastRawState = raw;
    }

    public static JSONObject getLastRawState() {
        return lastRawState;
    }

    public static void setBatchFitting(boolean fitting) {
        batchFitting = fitting;
    }

    public static boolean isBatchFitting() {
        return batchFitting;
    }

    public static void setUiHooks(UiHooks hooks) {
        uiHooks = hooks;
    }

    public static UiHooks getUiHooks() {
        return uiHooks;
    }

    public static void updateServerStatus(boolean running, int clients, String error) {
        serverRunning = running;
        connectedClients = Math.max(0, clients);
        serverError = error == null ? "" : error;
        notifyStatusChanged();
    }

    public static void notifyStatusChanged() {
        for (StatusListener l : listeners) {
            try { l.onRemoteStatusChanged(); } catch (Throwable ignored) {}
        }
    }

    public static void grantOverlayViaEngine(String pkg) {
        if (pkg == null || pkg.trim().isEmpty()) return;
        try {
            invokeEngineRaw(Protocol.OP_SEND_INPUT, Protocol.PHONE_SCREEN_SLOT_ID, "grant_overlay:" + pkg.trim());
        } catch (Throwable ignored) {}
    }

    public static void setSystemBarsLocked(boolean locked) {
        try {
            invokeEngineRaw(Protocol.OP_SEND_INPUT, Protocol.PHONE_SCREEN_SLOT_ID,
                    locked ? "touch_lock:on" : "touch_lock:off");
        } catch (Throwable ignored) {}
    }

    public static boolean isServerRunning() {
        return serverRunning;
    }

    public static int getConnectedClients() {
        return connectedClients;
    }

    public static String getServerError() {
        return serverError;
    }

    public static void addStatusListener(StatusListener l) {
        if (l != null && !listeners.contains(l)) listeners.add(l);
    }

    public static void removeStatusListener(StatusListener l) {
        listeners.remove(l);
    }

    public static boolean isRemoteEnabled(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_REMOTE_ENABLED, false);
    }

    public static void setRemoteEnabled(Context ctx, boolean enabled) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_REMOTE_ENABLED, enabled).apply();
    }

    public static int getPort(Context ctx) {
        int p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getInt(KEY_REMOTE_PORT, DEFAULT_PORT);
        return (p >= 1024 && p <= 65535) ? p : DEFAULT_PORT;
    }

    public static void setPort(Context ctx, int port) {
        if (port >= 1024 && port <= 65535) {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().putInt(KEY_REMOTE_PORT, port).apply();
        }
    }

    public static String getOrCreatePin(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String pin = sp.getString(KEY_REMOTE_PIN, "");
        if (pin == null || pin.trim().length() < 4) {
            pin = generatePin();
            sp.edit().putString(KEY_REMOTE_PIN, pin).apply();
        }
        return pin.trim();
    }

    public static String regeneratePin(Context ctx) {
        String pin = generatePin();
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY_REMOTE_PIN, pin).apply();
        return pin;
    }

    private static String generatePin() {
        int n = 100000 + new SecureRandom().nextInt(900000);
        return String.valueOf(n);
    }

    public static final class NetworkInfoSummary {
        public String tailscaleIp = "";
        public String wifiIp = "";
        public final List<String> otherIps = new ArrayList<>();
    }

    public static NetworkInfoSummary detectLocalIps() {
        NetworkInfoSummary out = new NetworkInfoSummary();
        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            if (ifaces == null) return out;
            for (NetworkInterface nif : Collections.list(ifaces)) {
                if (!nif.isUp() || nif.isLoopback()) continue;
                String name = nif.getName() == null ? "" : nif.getName().toLowerCase(Locale.US);
                for (InetAddress addr : Collections.list(nif.getInetAddresses())) {
                    if (!(addr instanceof Inet4Address) || addr.isLoopbackAddress()) continue;
                    String ip = addr.getHostAddress();
                    if (ip == null || ip.isEmpty()) continue;
                    if (isTailscaleIp(ip) || name.contains("tailscale") || name.contains("tun")) {
                        if (isTailscaleIp(ip) && out.tailscaleIp.isEmpty()) {
                            out.tailscaleIp = ip;
                        } else if (!isTailscaleIp(ip) && out.wifiIp.isEmpty() && name.startsWith("wlan")) {
                            out.wifiIp = ip;
                        }
                    } else if (name.startsWith("wlan") || name.startsWith("ap") || name.startsWith("eth")) {
                        if (out.wifiIp.isEmpty()) out.wifiIp = ip;
                        else out.otherIps.add(ip);
                    } else if (ip.startsWith("192.168.") || ip.startsWith("10.") || ip.startsWith("172.")) {
                        if (out.wifiIp.isEmpty()) out.wifiIp = ip;
                        else out.otherIps.add(ip);
                    }
                }
            }
        } catch (Throwable ignored) {}
        return out;
    }

    private static boolean isTailscaleIp(String ip) {
        String[] parts = ip.split("\\.");
        if (parts.length != 4) return false;
        try {
            int a = Integer.parseInt(parts[0]);
            int b = Integer.parseInt(parts[1]);
            return a == 100 && b >= 64 && b <= 127;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    public static String deviceDisplayName() {
        String m = Build.MANUFACTURER == null ? "" : Build.MANUFACTURER.trim();
        String model = Build.MODEL == null ? "Android" : Build.MODEL.trim();
        if (!m.isEmpty() && !model.toLowerCase(Locale.US).startsWith(m.toLowerCase(Locale.US))) {
            return Character.toUpperCase(m.charAt(0)) + m.substring(1) + " " + model;
        }
        return model;
    }

    public static String appVersionName(Context ctx) {
        try {
            return ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionName;
        } catch (Throwable ignored) {
            return "1.0.0";
        }
    }

    public static synchronized JSONObject invokeEngineSync(int op, int arg1, String payload) {
        IBinder target = getEngineBinder();
        if (target == null) return null;
        Parcel req = Parcel.obtain();
        Parcel rep = Parcel.obtain();
        try {
            req.writeInterfaceToken(Protocol.TOKEN);
            req.writeInt(op);
            req.writeInt(arg1);
            req.writeString(payload == null ? "" : payload);
            if (!target.transact(1, req, rep, 0)) return null;
            rep.readException();
            String res = rep.readString();
            if (res == null || res.startsWith("!")) return null;
            JSONObject obj = new JSONObject(res);
            lastRawState = obj;
            UiHooks hooks = uiHooks;
            if (hooks != null) hooks.onRemoteStateRefreshed(obj);
            return obj;
        } catch (Throwable t) {
            Log.w(TAG, "invokeEngineSync op=" + op + " failed", t);
            return null;
        } finally {
            req.recycle();
            rep.recycle();
        }
    }

    public static String invokeEngineRaw(int op, int arg1, String payload) {
        IBinder target = getEngineBinder();
        if (target == null) return "!Shizuku engine not connected";
        Parcel req = Parcel.obtain();
        Parcel rep = Parcel.obtain();
        try {
            req.writeInterfaceToken(Protocol.TOKEN);
            req.writeInt(op);
            req.writeInt(arg1);
            req.writeString(payload == null ? "" : payload);
            if (!target.transact(1, req, rep, 0)) return "!Binder transaction failed";
            rep.readException();
            String res = rep.readString();
            if (res != null && !res.startsWith("!")) {
                try {
                    JSONObject obj = new JSONObject(res);
                    lastRawState = obj;
                    UiHooks hooks = uiHooks;
                    if (hooks != null) hooks.onRemoteStateRefreshed(obj);
                } catch (Exception ignored) {}
            }
            return res == null ? "!Empty response" : res;
        } catch (Throwable t) {
            return "!" + (t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName());
        } finally {
            req.recycle();
            rep.recycle();
        }
    }

    public static boolean injectTouchUv(int slotId, int displayId, int actionCode, float u, float v) {
        IBinder target = getEngineBinder();
        if (target == null) return false;
        boolean passThrough = (slotId == Protocol.PHONE_SCREEN_SLOT_ID || displayId == 0) && TouchLockManager.isLocked();
        if (passThrough) {
            // Keep pass-through smoothly open from ACTION_DOWN (0) through ACTION_MOVE (1) until ACTION_UP (2)
            // so single clicks & drags never get interrupted mid-gesture by the shield!
            TouchLockManager.beginRemotePassThrough(1800L);
        }
        Parcel req = Parcel.obtain();
        Parcel rep = Parcel.obtain();
        try {
            req.writeInterfaceToken(Protocol.TOKEN);
            req.writeInt(slotId);
            req.writeInt(displayId);
            req.writeInt(actionCode);
            req.writeFloat(u);
            req.writeFloat(v);
            if (target.transact(Protocol.TRANSACTION_TOUCH_UV, req, rep, 0)) {
                rep.readException();
                return rep.readInt() == 1;
            }
        } catch (Throwable ignored) {
        } finally {
            if (passThrough && (actionCode == 2 || actionCode == 3)) {
                // Allow InputDispatcher 35ms to finish delivering ACTION_UP, then immediately re-lock!
                TouchLockManager.endRemotePassThroughDelayed(35L);
            }
            req.recycle();
            rep.recycle();
        }
        return false;
    }

    public static boolean injectSwipeUv(int slotId, int displayId, float u1, float v1, float u2, float v2, int durationMs) {
        IBinder target = getEngineBinder();
        if (target == null) return false;
        boolean passThrough = (slotId == Protocol.PHONE_SCREEN_SLOT_ID || displayId == 0) && TouchLockManager.isLocked();
        if (passThrough) {
            TouchLockManager.beginRemotePassThrough(Math.max(300L, durationMs + 350L));
        }
        Parcel req = Parcel.obtain();
        Parcel rep = Parcel.obtain();
        try {
            req.writeInterfaceToken(Protocol.TOKEN);
            req.writeInt(slotId);
            req.writeInt(displayId);
            req.writeFloat(u1);
            req.writeFloat(v1);
            req.writeFloat(u2);
            req.writeFloat(v2);
            req.writeInt(durationMs);
            if (target.transact(Protocol.TRANSACTION_SWIPE_UV, req, rep, 0)) {
                rep.readException();
                return rep.readInt() == 1;
            }
        } catch (Throwable ignored) {
        } finally {
            if (passThrough) {
                TouchLockManager.endRemotePassThrough();
            }
            req.recycle();
            rep.recycle();
        }
        return false;
    }

    public static byte[] captureSlotFrameJpeg(int slotId, int maxWidth, int quality, int[] outDims) {
        UiHooks hooks = uiHooks;
        if (hooks != null) {
            try {
                byte[] fast = hooks.captureLiveTileJpeg(slotId, maxWidth, quality, outDims);
                if (fast != null && fast.length > 0) return fast;
            } catch (Throwable ignored) {}
        }
        IBinder target = getEngineBinder();
        if (target == null) return null;
        Parcel req = Parcel.obtain();
        Parcel rep = Parcel.obtain();
        try {
            req.writeInterfaceToken(Protocol.TOKEN);
            req.writeInt(slotId);
            req.writeInt(maxWidth);
            req.writeInt(quality);
            if (target.transact(Protocol.TRANSACTION_CAPTURE_FRAME, req, rep, 0)) {
                rep.readException();
                int w = rep.readInt();
                int h = rep.readInt();
                if (outDims != null && outDims.length >= 2) {
                    outDims[0] = w;
                    outDims[1] = h;
                }
                return rep.createByteArray();
            }
        } catch (Throwable ignored) {
        } finally {
            req.recycle();
            rep.recycle();
        }
        return null;
    }

    public static JSONObject buildProtocolState(Context ctx, JSONObject raw) {
        JSONObject out = new JSONObject();
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        try {
            out.put("device_name", deviceDisplayName());
            out.put("android_version", Build.VERSION.RELEASE == null ? "" : Build.VERSION.RELEASE);
            out.put("app_version", appVersionName(ctx));
            out.put("service_version", Protocol.SERVICE_VERSION);
            out.put("shizuku_ready", getEngineBinder() != null);

            long deviceRamKib = 0L;
            long availRamKib = 0L;
            try {
                ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
                if (am != null) {
                    ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
                    am.getMemoryInfo(mi);
                    deviceRamKib = mi.totalMem / 1024L;
                    availRamKib = mi.availMem / 1024L;
                }
            } catch (Throwable ignored) {}
            if (raw != null && raw.optLong("sysRamTotalKib", 0L) > 0L) {
                deviceRamKib = raw.optLong("sysRamTotalKib", deviceRamKib);
                availRamKib = raw.optLong("sysRamAvailKib", availRamKib);
            }
            long usedRamKib = Math.max(0L, deviceRamKib - availRamKib);
            out.put("device_ram_kib", deviceRamKib);
            out.put("system_ram_used_kib", usedRamKib);
            out.put("system_ram_avail_kib", availRamKib);
            try {
                out.put("device_dpi", ctx.getResources().getDisplayMetrics().densityDpi);
                out.put("device_sw_dp", ctx.getResources().getConfiguration().smallestScreenWidthDp);
            } catch (Throwable ignored) {}

            JSONObject sessionsAll;
            try {
                sessionsAll = new JSONObject(sp.getString("sessionOptions", "{}"));
            } catch (Exception e) {
                sessionsAll = new JSONObject();
            }

            long totalRamKib = 0L;
            JSONArray protoSlots = new JSONArray();
            if (raw != null) {
                JSONArray rawSlots = raw.optJSONArray("slots");
                if (rawSlots != null) {
                    for (int i = 0; i < rawSlots.length(); i++) {
                        JSONObject s = rawSlots.optJSONObject(i);
                        if (s == null) continue;
                        int slotId = s.optInt("userId");
                        int ramKib = Math.max(0, s.optInt("ramKib", 0));
                        totalRamKib += ramKib;
                        boolean containerOnly = s.optBoolean("containerOnly", false);
                        boolean live = s.optInt("pid", -1) > 0 && !containerOnly;
                        String defaultName = s.optString("defaultName", "Slot " + slotId);
                        String alias = sp.getString("alias_" + slotId, "");
                        JSONObject scfg = sessionsAll.optJSONObject(String.valueOf(slotId));
                        if (scfg == null) scfg = new JSONObject();

                        JSONObject ps = new JSONObject();
                        ps.put("slot_id", slotId);
                        ps.put("android_user_id", s.optInt("androidUserId", 0));
                        ps.put("pkg", s.optString("pkg", ""));
                        ps.put("default_name", defaultName);
                        ps.put("alias", alias == null ? "" : alias.trim());
                        ps.put("on_vd", s.optBoolean("onVd", false));
                        ps.put("display_id", s.optInt("displayId", -1));
                        ps.put("live", live);
                        ps.put("container_only", containerOnly);
                        ps.put("fitting", s.optBoolean("fitting", false));
                        ps.put("ram_kib", ramKib);
                        int fw = s.optInt("frameW", 640);
                        int fh = s.optInt("frameH", 360);
                        ps.put("frame_w", Math.max(fw, fh));
                        ps.put("frame_h", Math.min(fw, fh));
                        ps.put("status_text", s.optString("displayKind", ""));
                        ps.put("last_trim_text", s.optString("lastTrim", ""));
                        ps.put("session_size_idx", scfg.optInt("size", 0));
                        ps.put("reconnect_delay_sec", scfg.optInt("delay", 45));
                        ps.put("reconnect_limit", scfg.optInt("limit", 3));
                        ps.put("paused", scfg.optBoolean("paused", false));
                        ps.put("game_link", scfg.optString("game", ""));
                        ps.put("reconnect_attempts", sp.getInt("attempts_" + slotId, 0));
                        protoSlots.put(ps);
                    }
                }
            }
            out.put("slots", protoSlots);
            out.put("total_ram_kib", totalRamKib);

            double cpuC = raw != null ? raw.optDouble("cpuTempC", -1.0) : -1.0;
            double cpuPct = raw != null ? raw.optDouble("cpuUsagePct", -1.0) : -1.0;
            double batC = raw != null ? raw.optDouble("batTempC", -1.0) : -1.0;
            int batPct = raw != null ? raw.optInt("batteryPct", -1) : -1;
            out.put("cpu_temp_c", cpuC > 0 ? cpuC : JSONObject.NULL);
            out.put("cpu_usage_pct", cpuPct >= 0 ? cpuPct : JSONObject.NULL);
            out.put("battery_temp_c", batC > 0 ? batC : JSONObject.NULL);
            out.put("battery_pct", (batPct >= 0 && batPct <= 100) ? batPct : JSONObject.NULL);

            out.put("fps_cap", raw != null ? raw.optInt("fpsCap", sp.getInt("fps_cap", 60)) : sp.getInt("fps_cap", 60));
            int trimSec = raw != null
                    ? (raw.has("trimSeconds") ? raw.optInt("trimSeconds", 0) : raw.optInt("trimMinutes", 0) * 60)
                    : sp.getInt("trim_sec", 0);
            out.put("trim_seconds", Math.max(0, trimSec));
            int afkMin = raw != null ? raw.optInt("antiAfkMinutes", sp.getInt("afk_minutes", 0)) : sp.getInt("afk_minutes", 0);
            int afkMode = raw != null ? raw.optInt("antiAfkMode", sp.getInt("afk_mode", Protocol.AFK_MODE_TAP)) : sp.getInt("afk_mode", Protocol.AFK_MODE_TAP);
            out.put("afk_minutes", Math.max(0, afkMin));
            out.put("afk_mode", afkMode == Protocol.AFK_MODE_JUMP ? "jump" : "safe_tap");

            out.put("webhook_url", sp.getString("webhook_url", ""));
            out.put("webhook_minutes", raw != null ? raw.optInt("webhookMinutes", sp.getInt("webhook_minutes", 0)) : sp.getInt("webhook_minutes", 0));
            out.put("webhook_status", raw != null ? raw.optString("lastWebhookStatus", "Inactive") : "Inactive");

            String guardLink = sp.getString("guardLink", "");
            out.put("guard_active", guardLink != null && !guardLink.trim().isEmpty());
            out.put("guard_vip_link", guardLink == null ? "" : guardLink);
            out.put("guard_usernames", sp.getString("guardUsernames", ""));
            out.put("auto_reconnect", sp.getBoolean("grid_reconnect", true));
            out.put("batch_fitting", batchFitting);
            out.put("touch_locked", TouchLockManager.isLocked());
            out.put("start_on_boot", TouchLockManager.isStartOnBootEnabled(ctx));

            JSONArray hist = new JSONArray();
            if (raw != null && raw.optJSONArray("history") != null) {
                JSONArray src = raw.optJSONArray("history");
                for (int i = src.length() - 1; i >= 0; i--) {
                    hist.put(src.optString(i, ""));
                }
            }
            out.put("history", hist);
            if (raw != null && raw.optJSONObject("aplTracker") != null) {
                out.put("apl_tracker", raw.optJSONObject("aplTracker"));
            }
        } catch (Exception e) {
            Log.w(TAG, "buildProtocolState failed", e);
        }
        return out;
    }
}
