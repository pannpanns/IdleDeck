package id.pannpanns.idledeck;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.IBinder;
import android.os.Parcel;
import android.util.Base64;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Lightweight zero-dependency RFC 6455 WebSocket server speaking the exact `idledeck-proto` v1 protocol.
 */
public final class RemoteServer {
    private static final String TAG = "IdleDeckWS";
    private static final String WS_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";

    private final Context appCtx;
    private final int port;
    private volatile boolean running;
    private ServerSocket serverSocket;
    private Thread acceptThread;
    private Thread stateThread;
    private Thread streamThread;
    private final ExecutorService cmdExecutor = Executors.newSingleThreadExecutor();
    private final CopyOnWriteArrayList<ClientSession> clients = new CopyOnWriteArrayList<>();

    public RemoteServer(Context ctx, int port) {
        this.appCtx = ctx.getApplicationContext();
        this.port = port;
    }

    public synchronized void start() throws IOException {
        if (running) return;
        serverSocket = new ServerSocket();
        serverSocket.setReuseAddress(true);
        serverSocket.bind(new InetSocketAddress(port));
        running = true;
        RemoteBridge.updateServerStatus(true, 0, "");

        acceptThread = new Thread(this::acceptLoop, "IdleDeck-WS-Accept");
        acceptThread.start();

        stateThread = new Thread(this::stateBroadcastLoop, "IdleDeck-WS-State");
        stateThread.start();

        streamThread = new Thread(this::frameStreamLoop, "IdleDeck-WS-Stream");
        streamThread.start();
    }

    public synchronized void stop() {
        running = false;
        try { if (serverSocket != null) serverSocket.close(); } catch (IOException ignored) {}
        serverSocket = null;
        for (ClientSession c : clients) c.close();
        clients.clear();
        if (acceptThread != null) acceptThread.interrupt();
        if (stateThread != null) stateThread.interrupt();
        if (streamThread != null) streamThread.interrupt();
        cmdExecutor.shutdownNow();
        RemoteBridge.updateServerStatus(false, 0, "");
    }

    private void acceptLoop() {
        while (running) {
            try {
                Socket sock = serverSocket.accept();
                sock.setTcpNoDelay(true);
                sock.setSoTimeout(30000);
                ClientSession session = new ClientSession(sock);
                new Thread(session::run, "IdleDeck-WS-Client").start();
            } catch (IOException e) {
                if (running) Log.w(TAG, "Accept error", e);
            }
        }
    }

    private void notifyClientCount() {
        int authed = 0;
        for (ClientSession c : clients) {
            if (c.authenticated) authed++;
        }
        RemoteBridge.updateServerStatus(running, authed, "");
    }

    private void broadcastState(JSONObject rawState) {
        if (clients.isEmpty()) return;
        try {
            JSONObject msg = new JSONObject();
            msg.put("type", "state");
            msg.put("state", RemoteBridge.buildProtocolState(appCtx, rawState));
            String payload = msg.toString();
            for (ClientSession c : clients) {
                if (c.authenticated) c.sendText(payload);
            }
        } catch (Exception ignored) {}
    }

    private void stateBroadcastLoop() {
        while (running) {
            try {
                Thread.sleep(900L);
                if (!running) break;
                boolean anyAuthed = false;
                for (ClientSession c : clients) {
                    if (c.authenticated) { anyAuthed = true; break; }
                }
                if (!anyAuthed) continue;
                JSONObject raw = RemoteBridge.invokeEngineSync(Protocol.OP_STATUS, 0, "");
                if (raw == null) raw = RemoteBridge.getLastRawState();
                broadcastState(raw);
            } catch (InterruptedException e) {
                break;
            } catch (Throwable ignored) {}
        }
    }

    private void frameStreamLoop() {
        int gridCursor = 0;
        while (running) {
            try {
                List<ClientSession> authed = new ArrayList<>();
                Integer focusedSlot = null;
                int gridFps = 6;
                int focusFps = 15;
                int maxWidth = 960;
                int quality = 80;

                for (ClientSession c : clients) {
                    if (!c.authenticated) continue;
                    authed.add(c);
                    if (c.focusedSlot != null) focusedSlot = c.focusedSlot;
                    gridFps = Math.max(gridFps, c.gridFps);
                    focusFps = Math.max(focusFps, c.focusFps);
                    if (c.maxWidth > 0) maxWidth = Math.max(maxWidth, c.maxWidth);
                    if (c.quality > 0) quality = Math.max(quality, c.quality);
                }

                if (authed.isEmpty()) {
                    Thread.sleep(350L);
                    continue;
                }

                // Live Phone Screen (Display 0) works anytime, even with 0 Roblox slots open
                if (focusedSlot != null && focusedSlot == Protocol.PHONE_SCREEN_SLOT_ID) {
                    long startMs = System.currentTimeMillis();
                    int targetWidth = Math.min(1280, Math.max(640, maxWidth));
                    int targetQuality = Math.min(92, Math.max(55, quality));
                    int fps = Math.max(1, Math.min(60, focusFps));
                    long frameIntervalMs = Math.max(16L, 1000L / fps);
                    int[] dims = new int[2];
                    byte[] jpeg = RemoteBridge.captureSlotFrameJpeg(
                            Protocol.PHONE_SCREEN_SLOT_ID, targetWidth, targetQuality, dims);
                    if (jpeg != null && jpeg.length > 0 && dims[0] > 0 && dims[1] > 0) {
                        JSONObject frameMsg = new JSONObject();
                        frameMsg.put("type", "frame");
                        frameMsg.put("slot_id", Protocol.PHONE_SCREEN_SLOT_ID);
                        frameMsg.put("width", dims[0]);
                        frameMsg.put("height", dims[1]);
                        frameMsg.put("jpeg_b64", Base64.encodeToString(jpeg, Base64.NO_WRAP));
                        String text = frameMsg.toString();
                        for (ClientSession c : authed) {
                            if (c.focusedSlot != null && c.focusedSlot == Protocol.PHONE_SCREEN_SLOT_ID) {
                                c.sendText(text);
                            }
                        }
                    }
                    long elapsed = System.currentTimeMillis() - startMs;
                    long waitMs = frameIntervalMs - elapsed;
                    if (waitMs > 4L) Thread.sleep(waitMs);
                    continue;
                }

                JSONObject raw = RemoteBridge.getLastRawState();
                if (raw == null) {
                    Thread.sleep(300L);
                    continue;
                }
                JSONArray slots = raw.optJSONArray("slots");
                if (slots == null || slots.length() == 0) {
                    Thread.sleep(300L);
                    continue;
                }

                List<Integer> activeVdSlots = new ArrayList<>();
                for (int i = 0; i < slots.length(); i++) {
                    JSONObject s = slots.optJSONObject(i);
                    if (s != null && s.optBoolean("onVd", false)) {
                        activeVdSlots.add(s.optInt("userId"));
                    }
                }
                if (activeVdSlots.isEmpty()) {
                    Thread.sleep(400L);
                    continue;
                }

                long startMs = System.currentTimeMillis();
                int targetSlot;
                int targetWidth;
                int targetQuality;
                long frameIntervalMs;

                if (focusedSlot != null && activeVdSlots.contains(focusedSlot)) {
                    targetSlot = focusedSlot;
                    targetWidth = Math.min(1920, Math.max(640, maxWidth));
                    targetQuality = Math.min(96, Math.max(55, quality));
                    int fps = Math.max(1, Math.min(60, focusFps));
                    frameIntervalMs = Math.max(16L, 1000L / fps);
                } else {
                    targetSlot = activeVdSlots.get(gridCursor % activeVdSlots.size());
                    gridCursor = (gridCursor + 1) % Math.max(1, activeVdSlots.size());
                    // Keep grid tiles crisp at 540px / q74 for ultra-fast smooth streaming & low RAM
                    targetWidth = Math.min(540, Math.max(360, maxWidth));
                    targetQuality = Math.min(78, Math.max(55, quality - 10));
                    int totalGridFps = Math.max(1, Math.min(60, gridFps * Math.max(1, activeVdSlots.size())));
                    frameIntervalMs = Math.max(16L, 1000L / totalGridFps);
                }

                int[] dims = new int[2];
                byte[] jpeg = RemoteBridge.captureSlotFrameJpeg(targetSlot, targetWidth, targetQuality, dims);
                if (jpeg != null && jpeg.length > 0 && dims[0] > 0 && dims[1] > 0) {
                    JSONObject frameMsg = new JSONObject();
                    frameMsg.put("type", "frame");
                    frameMsg.put("slot_id", targetSlot);
                    frameMsg.put("width", dims[0]);
                    frameMsg.put("height", dims[1]);
                    frameMsg.put("jpeg_b64", Base64.encodeToString(jpeg, Base64.NO_WRAP));
                    String text = frameMsg.toString();
                    for (ClientSession c : authed) {
                        if (c.focusedSlot == null || c.focusedSlot == targetSlot) {
                            c.sendText(text);
                        }
                    }
                }

                long elapsed = System.currentTimeMillis() - startMs;
                long waitMs = frameIntervalMs - elapsed;
                if (waitMs > 2L) Thread.sleep(waitMs);
            } catch (InterruptedException e) {
                break;
            } catch (Throwable ignored) {
                try { Thread.sleep(250L); } catch (InterruptedException ie) { break; }
            }
        }
    }

    private final class ClientSession {
        private final Socket socket;
        private InputStream in;
        private OutputStream out;
        private final Object writeLock = new Object();
        volatile boolean open = true;
        volatile boolean authenticated = false;
        volatile Integer focusedSlot = null;
        volatile int gridFps = 6;
        volatile int focusFps = 15;
        volatile int maxWidth = 960;
        volatile int quality = 80;

        ClientSession(Socket socket) {
            this.socket = socket;
        }

        void run() {
            try {
                in = new BufferedInputStream(socket.getInputStream(), 16384);
                out = socket.getOutputStream();
                if (!performHandshake()) {
                    close();
                    return;
                }
                clients.add(this);
                while (running && open) {
                    WsFrame frame = readFrame();
                    if (frame == null) break;
                    if (frame.opcode == 0x8) {
                        sendControl(0x8, new byte[0]);
                        break;
                    } else if (frame.opcode == 0x9) {
                        sendControl(0xA, frame.payload);
                    } else if (frame.opcode == 0x1) {
                        String text = new String(frame.payload, StandardCharsets.UTF_8);
                        handleClientJson(text);
                    }
                }
            } catch (IOException ignored) {
            } finally {
                clients.remove(this);
                close();
                notifyClientCount();
            }
        }

        private boolean performHandshake() throws IOException {
            StringBuilder header = new StringBuilder();
            int prev = -1;
            int crlfCount = 0;
            while (header.length() < 8192) {
                int b = in.read();
                if (b == -1) return false;
                header.append((char) b);
                if (prev == '\r' && b == '\n') {
                    crlfCount++;
                    if (crlfCount == 2) break;
                } else if (b != '\r') {
                    crlfCount = 0;
                }
                prev = b;
            }
            String wsKey = null;
            for (String line : header.toString().split("\r\n")) {
                int colon = line.indexOf(':');
                if (colon > 0) {
                    String k = line.substring(0, colon).trim().toLowerCase(Locale.US);
                    if ("sec-websocket-key".equals(k)) {
                        wsKey = line.substring(colon + 1).trim();
                        break;
                    }
                }
            }
            if (wsKey == null || wsKey.isEmpty()) return false;
            String accept;
            try {
                MessageDigest md = MessageDigest.getInstance("SHA-1");
                byte[] hash = md.digest((wsKey + WS_GUID).getBytes(StandardCharsets.US_ASCII));
                accept = Base64.encodeToString(hash, Base64.NO_WRAP);
            } catch (Exception e) {
                return false;
            }
            String resp = "HTTP/1.1 101 Switching Protocols\r\n"
                    + "Upgrade: websocket\r\n"
                    + "Connection: Upgrade\r\n"
                    + "Sec-WebSocket-Accept: " + accept + "\r\n\r\n";
            synchronized (writeLock) {
                out.write(resp.getBytes(StandardCharsets.US_ASCII));
                out.flush();
            }
            return true;
        }

        private WsFrame readFrame() throws IOException {
            int b1 = in.read();
            if (b1 == -1) return null;
            int b2 = in.read();
            if (b2 == -1) return null;
            int opcode = b1 & 0x0F;
            boolean masked = (b2 & 0x80) != 0;
            long len = b2 & 0x7F;
            if (len == 126) {
                int h = in.read(), l = in.read();
                if (h == -1 || l == -1) throw new EOFException();
                len = ((h & 0xFF) << 8) | (l & 0xFF);
            } else if (len == 127) {
                len = 0;
                for (int i = 0; i < 8; i++) {
                    int x = in.read();
                    if (x == -1) throw new EOFException();
                    len = (len << 8) | (x & 0xFF);
                }
            }
            if (len < 0 || len > 4 * 1024 * 1024) throw new IOException("Frame too large");
            byte[] mask = new byte[4];
            if (masked) readFully(mask);
            byte[] payload = new byte[(int) len];
            readFully(payload);
            if (masked) {
                for (int i = 0; i < payload.length; i++) {
                    payload[i] = (byte) (payload[i] ^ mask[i & 3]);
                }
            }
            return new WsFrame(opcode, payload);
        }

        private void readFully(byte[] buf) throws IOException {
            int off = 0;
            while (off < buf.length) {
                int n = in.read(buf, off, buf.length - off);
                if (n < 0) throw new EOFException();
                off += n;
            }
        }

        void sendText(String text) {
            if (!open || out == null) return;
            byte[] data = text.getBytes(StandardCharsets.UTF_8);
            sendRawFrame(0x1, data);
        }

        void sendControl(int opcode, byte[] data) {
            if (!open || out == null) return;
            sendRawFrame(opcode, data);
        }

        private void sendRawFrame(int opcode, byte[] data) {
            synchronized (writeLock) {
                if (!open || out == null) return;
                try {
                    ByteArrayOutputStream hdr = new ByteArrayOutputStream(10);
                    hdr.write(0x80 | (opcode & 0x0F));
                    int len = data.length;
                    if (len <= 125) {
                        hdr.write(len);
                    } else if (len <= 65535) {
                        hdr.write(126);
                        hdr.write((len >>> 8) & 0xFF);
                        hdr.write(len & 0xFF);
                    } else {
                        hdr.write(127);
                        for (int shift = 56; shift >= 0; shift -= 8) {
                            hdr.write((int) (((long) len >>> shift) & 0xFF));
                        }
                    }
                    out.write(hdr.toByteArray());
                    out.write(data);
                    out.flush();
                } catch (IOException e) {
                    close();
                }
            }
        }

        void sendToast(String message, boolean isError) {
            try {
                JSONObject t = new JSONObject();
                t.put("type", "toast");
                t.put("message", message);
                t.put("is_error", isError);
                sendText(t.toString());
            } catch (Exception ignored) {}
        }

        void close() {
            open = false;
            try { socket.close(); } catch (IOException ignored) {}
        }

        private void handleClientJson(String rawText) {
            try {
                JSONObject msg = new JSONObject(rawText);
                String type = msg.optString("type", "");

                if ("hello".equals(type)) {
                    String suppliedPin = msg.optString("pin", "").trim();
                    String expectedPin = RemoteBridge.getOrCreatePin(appCtx);
                    if (!expectedPin.equals(suppliedPin)) {
                        JSONObject fail = new JSONObject();
                        fail.put("type", "auth_failed");
                        fail.put("reason", "PIN does not match IdleDeck Android.");
                        sendText(fail.toString());
                        close();
                        return;
                    }
                    authenticated = true;
                    notifyClientCount();
                    JSONObject welcome = new JSONObject();
                    welcome.put("type", "welcome");
                    welcome.put("device_name", RemoteBridge.deviceDisplayName());
                    welcome.put("android_version", Build.VERSION.RELEASE == null ? "" : Build.VERSION.RELEASE);
                    welcome.put("app_version", RemoteBridge.appVersionName(appCtx));
                    welcome.put("service_version", Protocol.SERVICE_VERSION);
                    sendText(welcome.toString());
                    pushFreshState();
                    return;
                }

                if (!authenticated) {
                    JSONObject fail = new JSONObject();
                    fail.put("type", "auth_failed");
                    fail.put("reason", "Handshake required.");
                    sendText(fail.toString());
                    close();
                    return;
                }

                if ("ping".equals(type)) {
                    JSONObject pong = new JSONObject();
                    pong.put("type", "pong");
                    pong.put("nonce", msg.optLong("nonce", 0));
                    sendText(pong.toString());
                    return;
                }

                if ("set_stream_focus".equals(type)) {
                    focusedSlot = msg.isNull("focused_slot") ? null : msg.optInt("focused_slot");
                    gridFps = Math.max(1, Math.min(60, msg.optInt("grid_fps", 5)));
                    focusFps = Math.max(1, Math.min(60, msg.optInt("focus_fps", 15)));
                    int mw = msg.optInt("max_width", 0);
                    int q = msg.optInt("quality", 0);
                    if (mw > 0) maxWidth = mw;
                    if (q > 0) quality = q;
                    return;
                }

                if ("touch".equals(type)) {
                    final int slotId = msg.optInt("slot_id");
                    final int displayId = msg.optInt("display_id", -1);
                    final String act = msg.optString("action", "down");
                    final float u = (float) msg.optDouble("u", 0.5);
                    final float v = (float) msg.optDouble("v", 0.5);
                    final int actCode = "down".equals(act) ? 0
                            : "move".equals(act) ? 1
                            : "up".equals(act) ? 2 : 3;
                    cmdExecutor.execute(() -> RemoteBridge.injectTouchUv(slotId, displayId, actCode, u, v));
                    return;
                }

                if ("swipe".equals(type)) {
                    final int slotId = msg.optInt("slot_id");
                    final int displayId = msg.optInt("display_id", -1);
                    final float u1 = (float) msg.optDouble("u1", 0.5);
                    final float v1 = (float) msg.optDouble("v1", 0.5);
                    final float u2 = (float) msg.optDouble("u2", 0.5);
                    final float v2 = (float) msg.optDouble("v2", 0.5);
                    final int dur = msg.optInt("duration_ms", 180);
                    cmdExecutor.execute(() -> RemoteBridge.injectSwipeUv(slotId, displayId, u1, v1, u2, v2, dur));
                    return;
                }

                cmdExecutor.execute(() -> dispatchCommand(type, msg));
            } catch (Exception e) {
                Log.w(TAG, "Failed handling WS message", e);
            }
        }

        private void pushFreshState() {
            cmdExecutor.execute(() -> {
                JSONObject raw = RemoteBridge.invokeEngineSync(Protocol.OP_STATUS, 0, "");
                if (raw == null) raw = RemoteBridge.getLastRawState();
                broadcastState(raw);
            });
        }

        private void dispatchCommand(String type, JSONObject msg) {
            SharedPreferences sp = appCtx.getSharedPreferences(RemoteBridge.PREFS, Context.MODE_PRIVATE);
            try {
                switch (type) {
                    case "request_status": {
                        JSONObject raw = RemoteBridge.invokeEngineSync(Protocol.OP_STATUS, 0, "");
                        broadcastState(raw != null ? raw : RemoteBridge.getLastRawState());
                        break;
                    }
                    case "fit_slot":
                        runEngineAndBroadcast(Protocol.OP_FIT, msg.optInt("slot_id"), "");
                        break;
                    case "fit_all":
                    case "cancel_fit_all": {
                        boolean start = "fit_all".equals(type);
                        RemoteBridge.UiHooks hooks = RemoteBridge.getUiHooks();
                        if (hooks != null) {
                            hooks.onRemoteFitAll(start);
                        } else {
                            IBinder qb = RemoteBridge.getQueueBinder();
                            IBinder eb = RemoteBridge.getEngineBinder();
                            if (qb != null && eb != null) {
                                Parcel req = Parcel.obtain(), rep = Parcel.obtain();
                                try {
                                    req.writeInterfaceToken(FitQueue.TOKEN);
                                    if (start) req.writeStrongBinder(eb);
                                    qb.transact(start ? FitQueue.START : FitQueue.CANCEL, req, rep, 0);
                                    rep.readException();
                                    RemoteBridge.setBatchFitting(rep.readInt() == 1);
                                } finally {
                                    req.recycle();
                                    rep.recycle();
                                }
                            } else {
                                sendToast(I18n.tr(appCtx, "FitQueue service not ready on phone", "Layanan FitQueue belum siap di HP"), true);
                            }
                        }
                        pushFreshState();
                        break;
                    }
                    case "join_all": {
                        RemoteBridge.UiHooks hooks = RemoteBridge.getUiHooks();
                        if (hooks != null) {
                            hooks.onRemoteJoinAll();
                            sendToast(I18n.tr(appCtx, "Join All started on device", "Join All dimulai di perangkat"), false);
                        } else {
                            sendToast(I18n.tr(appCtx, "Open IdleDeck Live Grid on phone to run visual Join All", "Buka Live Grid IdleDeck di HP untuk menjalankan Join All"), true);
                        }
                        break;
                    }
                    case "show_slot":
                        runEngineAndBroadcast(Protocol.OP_SHOW, msg.optInt("slot_id"), "");
                        break;
                    case "hide_slot":
                        runEngineAndBroadcast(Protocol.OP_HIDE, msg.optInt("slot_id"), "");
                        break;
                    case "stop_slot":
                        runEngineAndBroadcast(Protocol.OP_STOP, msg.optInt("slot_id"), "");
                        break;
                    case "stop_all":
                        sp.edit().remove("guardLink").apply();
                        runEngineAndBroadcast(Protocol.OP_STOP_ALL, 0, "");
                        break;
                    case "set_alias": {
                        int sid = msg.optInt("slot_id");
                        String alias = msg.optString("alias", "").trim();
                        sp.edit().putString("alias_" + sid, alias).apply();
                        JSONObject aliases = new JSONObject();
                        aliases.put(String.valueOf(sid), alias);
                        JSONObject payload = new JSONObject();
                        payload.put("aliases", aliases);
                        runEngineAndBroadcast(Protocol.OP_SET_ALIASES, sid, payload.toString());
                        RemoteBridge.UiHooks hooks = RemoteBridge.getUiHooks();
                        if (hooks != null) hooks.onRemoteAliasChanged(sid, alias);
                        break;
                    }
                    case "set_session_options": {
                        int sid = msg.optInt("slot_id");
                        JSONObject all;
                        try { all = new JSONObject(sp.getString("sessionOptions", "{}")); }
                        catch (Exception e) { all = new JSONObject(); }
                        JSONObject cfg = new JSONObject();
                        cfg.put("size", msg.optInt("size_idx", 0));
                        cfg.put("delay", msg.optInt("delay_sec", 45));
                        cfg.put("limit", msg.optInt("retry_limit", 3));
                        cfg.put("paused", msg.optBoolean("paused", false));
                        cfg.put("game", msg.optString("game_link", ""));
                        all.put(String.valueOf(sid), cfg);
                        sp.edit().putString("sessionOptions", all.toString()).apply();
                        runEngineAndBroadcast(Protocol.OP_SESSION_SETTINGS, sid, all.toString());
                        break;
                    }
                    case "set_guard": {
                        boolean enabled = msg.optBoolean("enabled", false);
                        String vip = msg.optString("vip_link", "").trim();
                        String users = msg.optString("usernames", "").trim();
                        SharedPreferences.Editor ed = sp.edit();
                        if (enabled) {
                            String norm = Protocol.normalizeJoinUri(vip);
                            ed.putString("guardLink", norm.isEmpty() ? vip : norm);
                            ed.putString("last_join_input", norm.isEmpty() ? vip : norm);
                            ed.putString("guardUsernames", users);
                            ed.putBoolean("guardV2", true);
                        } else {
                            ed.remove("guardLink");
                        }
                        ed.apply();
                        RemoteBridge.UiHooks hooks = RemoteBridge.getUiHooks();
                        if (hooks != null) hooks.onRemoteGuardChanged();
                        pushFreshState();
                        break;
                    }
                    case "set_auto_reconnect": {
                        sp.edit().putBoolean("grid_reconnect", msg.optBoolean("enabled", true)).apply();
                        RemoteBridge.UiHooks hooks = RemoteBridge.getUiHooks();
                        if (hooks != null) hooks.onRemoteReconnectChanged();
                        pushFreshState();
                        break;
                    }
                    case "set_anti_afk": {
                        int mins = Math.max(0, msg.optInt("minutes", 0));
                        int mode = "jump".equals(msg.optString("mode", "safe_tap"))
                                ? Protocol.AFK_MODE_JUMP : Protocol.AFK_MODE_TAP;
                        sp.edit().putInt("afk_minutes", mins).putInt("afk_mode", mode).apply();
                        JSONObject p = new JSONObject();
                        p.put("minutes", mins);
                        p.put("mode", mode);
                        runEngineAndBroadcast(Protocol.OP_SET_ANTI_AFK, 0, p.toString());
                        break;
                    }
                    case "anti_afk_now":
                        runEngineAndBroadcast(Protocol.OP_ANTI_AFK_NOW, 0, "");
                        sendToast(I18n.tr(appCtx, "Anti-AFK input sent", "Input Anti-AFK terkirim"), false);
                        break;
                    case "set_webhook": {
                        String url = msg.optString("url", "").trim();
                        int mins = Math.max(0, msg.optInt("minutes", 0));
                        sp.edit().putString("webhook_url", url).putInt("webhook_minutes", mins).apply();
                        JSONObject p = new JSONObject();
                        p.put("url", url);
                        p.put("minutes", mins);
                        runEngineAndBroadcast(Protocol.OP_SET_WEBHOOK, 0, p.toString());
                        break;
                    }
                    case "test_webhook": {
                        String url = msg.optString("url", "").trim();
                        if (url.isEmpty()) url = sp.getString("webhook_url", "");
                        JSONObject p = new JSONObject();
                        p.put("url", url);
                        runEngineAndBroadcast(Protocol.OP_WEBHOOK_TEST, 0, p.toString());
                        sendToast(I18n.tr(appCtx, "HD Webhook screenshot queued", "Screenshot HD Webhook dalam antrean"), false);
                        break;
                    }
                    case "set_fps_cap": {
                        int fps = msg.optInt("fps", 60);
                        sp.edit().putInt("fps_cap", fps).apply();
                        runEngineAndBroadcast(Protocol.OP_SET_FPS_CAP, fps, "");
                        break;
                    }
                    case "set_trim_seconds": {
                        int sec = Math.max(0, msg.optInt("seconds", 0));
                        sp.edit().putInt("trim_sec", sec).putInt("trim_minutes", sec / 60).apply();
                        runEngineAndBroadcast(Protocol.OP_SET_TRIM_INTERVAL, sec, "");
                        break;
                    }
                    case "trim_all":
                        runEngineAndBroadcast(Protocol.OP_TRIM_ALL, 0, "");
                        sendToast(I18n.tr(appCtx, "RAM trim completed", "Trim RAM selesai"), false);
                        break;
                    case "send_input":
                        runEngineAndBroadcast(Protocol.OP_SEND_INPUT, msg.optInt("slot_id"), msg.optString("command", ""));
                        break;
                    case "apl_action":
                        runEngineAndBroadcast(Protocol.OP_APL_ACTION, 0, msg.optString("payload", ""));
                        break;
                    case "set_touch_lock": {
                        boolean locked = msg.optBoolean("locked", false);
                        boolean ok = TouchLockManager.setLocked(appCtx, locked);
                        if (!ok && locked) {
                            sendToast(I18n.tr(appCtx,
                                    "Grant 'Display over other apps' on phone to enable Touch Lock.",
                                    "Izinkan 'Tampilkan di atas aplikasi lain' di HP untuk mengaktifkan Kunci Layar."), true);
                        } else {
                            sendToast(locked
                                    ? I18n.tr(appCtx, "Touchscreen locked (anti-ghost-touch ON)", "Touchscreen dikunci (anti-ghost-touch AKTIF)")
                                    : I18n.tr(appCtx, "Touchscreen unlocked", "Kunci touchscreen dibuka"), false);
                        }
                        pushFreshState();
                        break;
                    }
                    case "set_start_on_boot": {
                        boolean enabled = msg.optBoolean("enabled", true);
                        TouchLockManager.setStartOnBootEnabled(appCtx, enabled);
                        sendToast(enabled
                                ? I18n.tr(appCtx, "Auto-start on boot enabled", "Auto-start saat boot diaktifkan")
                                : I18n.tr(appCtx, "Auto-start on boot disabled", "Auto-start saat boot dimatikan"), false);
                        pushFreshState();
                        break;
                    }
                    case "set_language": {
                        String lang = msg.optString("lang", "en");
                        I18n.set(sp, lang);
                        RemoteBridge.notifyStatusChanged();
                        break;
                    }
                    default:
                        break;
                }
            } catch (Exception e) {
                sendToast(I18n.tr(appCtx, "Command failed: ", "Perintah gagal: ") + e.getMessage(), true);
            }
        }

        private void runEngineAndBroadcast(int op, int arg1, String payload) {
            String res = RemoteBridge.invokeEngineRaw(op, arg1, payload);
            if (res.startsWith("!")) {
                sendToast(res.substring(1), true);
            } else {
                try {
                    broadcastState(new JSONObject(res));
                } catch (Exception ignored) {}
            }
        }
    }

    private static final class WsFrame {
        final int opcode;
        final byte[] payload;

        WsFrame(int opcode, byte[] payload) {
            this.opcode = opcode;
            this.payload = payload;
        }
    }
}
