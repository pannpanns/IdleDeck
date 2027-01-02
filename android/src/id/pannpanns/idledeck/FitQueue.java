package id.pannpanns.idledeck;

import android.content.Context;
import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.os.SystemClock;
import android.util.Log;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import org.json.JSONArray;
import org.json.JSONObject;

/** Separate from the display owner so that MIUI can recreate the UI during a launch. */
public final class FitQueue extends Binder {
    static final String TOKEN = Protocol.TOKEN + ".fit";
    static final int STATUS = 1, START = 2, CANCEL = 3;
    private volatile boolean running, cancelled;
    private volatile String message = "";
    private long finished;
    public FitQueue() {}
    public FitQueue(Context ignored) {}

    @Override protected synchronized boolean onTransact(int code, Parcel data, Parcel reply, int flags)
            throws RemoteException {
        if (code == 16777115) { System.exit(0); return true; }
        if (code < STATUS || code > CANCEL) return super.onTransact(code, data, reply, flags);
        data.enforceInterface(TOKEN);
        if (code == START && !running) {
            IBinder engine = data.readStrongBinder();
            if (engine != null && engine.isBinderAlive()) {
                cancelled = false;
                running = true;
                message = "Memeriksa slot…";
                new Thread(() -> runQueue(engine), "FitAll").start();
            }
        } else if (code == CANCEL && running) {
            cancelled = true;
            message = "Menghentikan antrean…";
        }
        reply.writeNoException();
        reply.writeInt(running ? 1 : 0);
        reply.writeString(running || SystemClock.elapsedRealtime() - finished < 12000 ? message : "");
        return true;
    }

    private JSONArray call(IBinder service, int op, int id) throws Exception {
        Parcel req = Parcel.obtain(), rep = Parcel.obtain();
        try {
            req.writeInterfaceToken(Protocol.TOKEN);
            req.writeInt(op);
            req.writeInt(id);
            req.writeString("");
            if (!service.transact(1, req, rep, 0)) throw new RemoteException();
            rep.readException();
            String result = rep.readString();
            if (result == null || result.startsWith("!")) throw new IllegalStateException("Operasi slot gagal");
            return new JSONObject(result).getJSONArray("slots");
        } finally { req.recycle(); rep.recycle(); }
    }

    private static JSONObject find(JSONArray slots, int id) {
        for (int i = 0; i < slots.length(); i++) {
            JSONObject row = slots.optJSONObject(i);
            if (row != null && row.optInt("userId") == id) return row;
        }
        return null;
    }

    private static boolean ready(JSONObject slot) {
        return slot != null && slot.optBoolean("onVd") && !slot.optBoolean("containerOnly")
                && slot.optInt("pid", -1) > 0;
    }

    private static String command(String... args) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(args).redirectErrorStream(true);
        pb.environment().remove("CLASSPATH");
        Process child = pb.start();
        String top = "";
        boolean main = false;
        try (BufferedReader in = new BufferedReader(new InputStreamReader(child.getInputStream()))) {
            String line;
            while ((line = in.readLine()) != null) {
                if (line.startsWith("Display #")) main = line.startsWith("Display #0 ");
                if (main && line.contains("mResumedActivity:")) top = line.trim();
            }
        }
        child.waitFor();
        return top;
    }

    private static String foreground() throws Exception {
        return command("/system/bin/dumpsys", "activity", "activities");
    }

    private static boolean own(String top) { return top.contains(" id.pannpanns.idledeck/"); }

    private void returnGrid() throws Exception {
        command("/system/bin/am", "start", "--user", "0", "--display", "0", "-n",
                "id.pannpanns.idledeck/.MainActivity", "--ez", "liveGrid", "true");
    }

    private void fit(IBinder service, int id) throws Exception {
        for (int attempt = 0; attempt < 2 && !cancelled; attempt++) {
            JSONObject s = find(call(service, Protocol.OP_STATUS, 0), id);
            if (s == null || ready(s) || cancelled) return;
            String prefix = " u" + s.optInt("androidUserId") + " " + s.optString("pkg") + "/";
            String start = foreground();
            if (!own(start) && !start.contains(prefix)) { cancelled = true; return; }
            if (!s.optBoolean("fitting")) call(service, Protocol.OP_FIT, id);
            long started = SystemClock.elapsedRealtime(), splashSince = 0;
            boolean dismissed = false;
            while (!cancelled && SystemClock.elapsedRealtime() - started < 65000) {
                Thread.sleep(1350);
                if (cancelled) return;
                s = find(call(service, Protocol.OP_STATUS, 0), id);
                if (s == null) return;
                String top = foreground();
                if (ready(s) && !s.optBoolean("fitting")) {
                    if (top.contains(prefix) && !cancelled) returnGrid();
                    return;
                }
                // Only close the named MA launch screen with normal Back after its countdown.
                if (!dismissed && top.contains(prefix) && top.contains("com.excelliance.kxqp.ui.LocalSplashActivity")) {
                    if (splashSince == 0) splashSince = SystemClock.elapsedRealtime();
                    if (SystemClock.elapsedRealtime() - splashSince > 9000
                            && !cancelled && top.equals(foreground())) {
                        command("/system/bin/input", "-d", "0", "keyevent", "4");
                        dismissed = true;
                    }
                } else splashSince = 0;
                if (s.optBoolean("fitting") || SystemClock.elapsedRealtime() - started < 4000) continue;
                // A slow cold launch can outlive the engine's single-slot timeout.
                if (!s.optBoolean("containerOnly") && s.optInt("pid", -1) > 0 && s.optInt("taskId", -1) >= 0) {
                    if (cancelled) return;
                    call(service, Protocol.OP_FIT, id);
                    if (top.contains(prefix) && !cancelled) returnGrid();
                    Thread.sleep(1200);
                    return;
                }
                if (own(top)) break;
                if (top.contains(prefix) && !s.optBoolean("fitting") && !cancelled) {
                    returnGrid();
                    Thread.sleep(1600);
                    break;
                }
                if (!top.isEmpty() && !top.contains("android/com.android.internal.app.ResolverActivity")) {
                    cancelled = true;
                    return;
                }
            }
        }
    }

    // Allow the previous process to finish its startup allocations before launching another.
    private void settle() throws InterruptedException {
        for (int i = 0; i < 10 && !cancelled; i++) {
            Thread.sleep(500);
            if (i < 5) continue;
            try (BufferedReader r = new BufferedReader(new java.io.FileReader("/proc/meminfo"))) {
                String line;
                while ((line = r.readLine()) != null) {
                    if (!line.startsWith("MemAvailable:")) continue;
                    long kib = Long.parseLong(line.replaceAll("[^0-9]", ""));
                    if (kib >= 768 * 1024) return;
                    break;
                }
            } catch (Exception unavailable) { return; }
        }
    }

    private void runQueue(IBinder service) {
        try {
            JSONArray initial = call(service, Protocol.OP_STATUS, 0);
            int count = Math.min(Protocol.MAX_SLOTS, initial.length());
            for (int i = 0; i < count && !cancelled; i++) {
                JSONObject slot = initial.getJSONObject(i);
                if (ready(slot)) continue;
                message = "Fit All  " + (i + 1) + "/" + count + "  ·  " + slot.optString("defaultName");
                Log.i("IdleDeckFit", message);
                fit(service, slot.getInt("userId"));
                if (!cancelled && i + 1 < count) settle();
            }
            JSONArray last = call(service, Protocol.OP_STATUS, 0);
            int active = 0;
            for (int i = 0; i < count; i++)
                if (ready(find(last, initial.getJSONObject(i).getInt("userId")))) active++;
            message = "Fit All  ·  " + active + "/" + count + " aktif"
                    + (active == count ? "" : "  ·  Periksa slot tersisa");
        } catch (Exception error) {
            Log.w("IdleDeckFit", "Antrean berhenti", error);
            message = "Fit All terhenti. Coba lagi.";
        } finally {
            synchronized (this) {
                if (cancelled) message = "Antrean dihentikan";
                Log.i("IdleDeckFit", message);
                finished = SystemClock.elapsedRealtime();
                running = false;
            }
        }
    }
}
