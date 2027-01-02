package id.pannpanns.idledeck;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.util.Log;

import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Lightweight zero-dependency RFC 6455 WebSocket client for IdleDeck Android Remote Mode.
 * Speaks the exact same protocol v1 JSON messages as IdleDeck Desktop and RemoteServer.
 */
public final class RemoteClient {
    private static final String TAG = "IdleDeckRemoteClient";

    public interface Listener {
        void onConnectionState(boolean connected, boolean connecting, String statusText, long latencyMs);
        void onStateUpdate(JSONObject state);
        void onFrameReceived(int slotId, Bitmap bitmap, int width, int height);
        void onToast(String message, boolean isError);
    }

    private final Listener listener;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService writeExec = Executors.newSingleThreadExecutor();
    private final SecureRandom rng = new SecureRandom();

    private volatile boolean active = false;
    private volatile boolean connected = false;
    private volatile Socket socket;
    private volatile OutputStream out;
    private Thread ioThread;
    private Thread pingThread;
    private volatile long lastPingSentMs = 0L;
    private volatile long lastLatencyMs = -1L;

    private String targetHost = "";
    private int targetPort = RemoteBridge.DEFAULT_PORT;
    private String targetPin = "";
    private String appVersion = "1.1.2";

    private volatile Integer currentFocusSlot = null;
    private volatile int gridFps = 4;
    private volatile int focusFps = 12;
    private volatile int maxWidth = 720;
    private volatile int quality = 76;

    public RemoteClient(Listener listener) {
        this.listener = listener;
    }

    public boolean isConnected() {
        return connected;
    }

    public boolean isActive() {
        return active;
    }

    public synchronized void connect(String host, int port, String pin, String version) {
        disconnect();
        this.targetHost = host != null ? host.trim() : "";
        this.targetPort = port > 0 ? port : RemoteBridge.DEFAULT_PORT;
        this.targetPin = pin != null ? pin.trim() : "";
        this.appVersion = version != null ? version : "1.1.2";
        if (this.targetHost.isEmpty()) {
            notifyState(false, false, I18n.tr("Enter Host / IP first", "Isi Host / IP terlebih dahulu"), -1L);
            return;
        }
        this.active = true;
        this.connected = false;
        this.lastLatencyMs = -1L;
        notifyState(false, true, I18n.tr("Connecting to ", "Menyambung ke ") + targetHost + ":" + targetPort + "...", -1L);

        ioThread = new Thread(this::connectionLoop, "IdleDeck-Remote-IO");
        ioThread.start();
    }

    public synchronized void disconnect() {
        active = false;
        connected = false;
        closeSocket();
        if (ioThread != null) {
            ioThread.interrupt();
            ioThread = null;
        }
        if (pingThread != null) {
            pingThread.interrupt();
            pingThread = null;
        }
        notifyState(false, false, I18n.tr("Disconnected", "Terputus"), -1L);
    }

    public void destroy() {
        disconnect();
        writeExec.shutdownNow();
    }

    private void closeSocket() {
        Socket s = socket;
        socket = null;
        out = null;
        if (s != null) {
            try { s.close(); } catch (IOException ignored) {}
        }
    }

    private void connectionLoop() {
        int attempt = 0;
        while (active) {
            attempt++;
            try {
                if (attempt > 1) {
                    notifyState(false, true,
                            I18n.tr("Reconnecting (#" + attempt + ")...", "Menyambung ulang (#" + attempt + ")..."), -1L);
                }
                Socket s = new Socket();
                s.setTcpNoDelay(true);
                s.connect(new InetSocketAddress(targetHost, targetPort), 7000);
                s.setSoTimeout(25000);
                socket = s;

                BufferedInputStream in = new BufferedInputStream(s.getInputStream(), 32768);
                OutputStream os = s.getOutputStream();
                out = os;

                performClientHandshake(in, os);

                // Send hello handshake
                JSONObject hello = new JSONObject();
                hello.put("type", "hello");
                hello.put("pin", targetPin);
                hello.put("client_version", appVersion);
                hello.put("protocol_version", 1);
                sendFrameSync(os, 0x1, hello.toString().getBytes(StandardCharsets.UTF_8));

                boolean authed = false;
                startPingLoop();

                while (active && socket == s && !s.isClosed()) {
                    WsFrame frame = readServerFrame(in);
                    if (frame == null) break;
                    if (frame.opcode == 0x8) {
                        break;
                    } else if (frame.opcode == 0x9) {
                        sendFrameSync(os, 0xA, frame.payload);
                    } else if (frame.opcode == 0x1) {
                        String text = new String(frame.payload, StandardCharsets.UTF_8);
                        JSONObject msg = new JSONObject(text);
                        String type = msg.optString("type", "");
                        if ("welcome".equals(type)) {
                            authed = true;
                            connected = true;
                            attempt = 0;
                            String devName = msg.optString("device_name", targetHost);
                            notifyState(true, false, devName, lastLatencyMs);
                            pushStreamFocus();
                            sendSimple("request_status");
                        } else if ("auth_failed".equals(type) || "auth_error".equals(type)) {
                            String reason = msg.optString("reason", msg.optString("message", I18n.tr("Invalid PIN", "PIN salah")));
                            notifyToast(reason, true);
                            active = false;
                            notifyState(false, false, reason, -1L);
                            break;
                        } else if ("pong".equals(type)) {
                            if (lastPingSentMs > 0L) {
                                lastLatencyMs = Math.max(1L, System.currentTimeMillis() - lastPingSentMs);
                                notifyState(true, false, null, lastLatencyMs);
                            }
                        } else if ("state".equals(type)) {
                            JSONObject st = msg.optJSONObject("state");
                            if (st != null) {
                                final JSONObject snap = st;
                                mainHandler.post(() -> listener.onStateUpdate(snap));
                            }
                        } else if ("frame".equals(type)) {
                            int sid = msg.optInt("slot_id", -1);
                            int fw = msg.optInt("width", 0);
                            int fh = msg.optInt("height", 0);
                            String b64 = msg.optString("jpeg_b64", "");
                            if (!b64.isEmpty()) {
                                byte[] jpeg = Base64.decode(b64, Base64.DEFAULT);
                                Bitmap bmp = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length);
                                if (bmp != null) {
                                    mainHandler.post(() -> listener.onFrameReceived(sid, bmp, fw, fh));
                                }
                            }
                        } else if ("toast".equals(type)) {
                            String m = msg.optString("message", "");
                            boolean err = msg.optBoolean("is_error", false);
                            if (!m.isEmpty()) notifyToast(m, err);
                        }
                    }
                }
                if (!authed && active) {
                    notifyState(false, true, I18n.tr("Connection closed, retrying...", "Koneksi terputus, mencoba lagi..."), -1L);
                }
            } catch (Exception e) {
                Log.w(TAG, "Remote connection error: " + e.getMessage());
                if (active) {
                    notifyState(false, true,
                            I18n.tr("Retrying: ", "Mencoba lagi: ") + (e.getMessage() != null ? e.getMessage() : "timeout"),
                            -1L);
                }
            } finally {
                connected = false;
                stopPingLoop();
                closeSocket();
            }

            if (active) {
                try { Thread.sleep(2500L); } catch (InterruptedException ie) { break; }
            }
        }
    }

    private void startPingLoop() {
        stopPingLoop();
        pingThread = new Thread(() -> {
            long nonce = 1L;
            while (active && connected) {
                try {
                    Thread.sleep(4000L);
                    if (!active || !connected) break;
                    lastPingSentMs = System.currentTimeMillis();
                    JSONObject ping = new JSONObject();
                    ping.put("type", "ping");
                    ping.put("nonce", nonce++);
                    sendJson(ping);
                } catch (InterruptedException e) {
                    break;
                } catch (Exception ignored) {}
            }
        }, "IdleDeck-Remote-Ping");
        pingThread.start();
    }

    private void stopPingLoop() {
        Thread t = pingThread;
        pingThread = null;
        if (t != null) t.interrupt();
    }

    private void performClientHandshake(InputStream in, OutputStream os) throws IOException {
        byte[] keyBytes = new byte[16];
        rng.nextBytes(keyBytes);
        String wsKey = Base64.encodeToString(keyBytes, Base64.NO_WRAP);
        String req = "GET /ws HTTP/1.1\r\n"
                + "Host: " + targetHost + ":" + targetPort + "\r\n"
                + "Upgrade: websocket\r\n"
                + "Connection: Upgrade\r\n"
                + "Sec-WebSocket-Key: " + wsKey + "\r\n"
                + "Sec-WebSocket-Version: 13\r\n\r\n";
        os.write(req.getBytes(StandardCharsets.US_ASCII));
        os.flush();

        ByteArrayOutputStream hdr = new ByteArrayOutputStream();
        int prev3 = 0, prev2 = 0, prev1 = 0, cur;
        while ((cur = in.read()) != -1) {
            hdr.write(cur);
            if (prev3 == '\r' && prev2 == '\n' && prev1 == '\r' && cur == '\n') break;
            if (hdr.size() > 8192) throw new IOException("Handshake header too large");
            prev3 = prev2; prev2 = prev1; prev1 = cur;
        }
        String resp = new String(hdr.toByteArray(), StandardCharsets.US_ASCII);
        if (!resp.contains("101")) {
            throw new IOException("WebSocket upgrade failed");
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

    private WsFrame readServerFrame(InputStream in) throws IOException {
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
                int v = in.read();
                if (v == -1) throw new EOFException();
                len = (len << 8) | (v & 0xFF);
            }
        }
        if (len > 12 * 1024 * 1024) throw new IOException("Frame too large: " + len);
        byte[] mask = null;
        if (masked) {
            mask = new byte[4];
            readFully(in, mask);
        }
        byte[] payload = new byte[(int) len];
        readFully(in, payload);
        if (masked && mask != null) {
            for (int i = 0; i < payload.length; i++) {
                payload[i] ^= mask[i & 3];
            }
        }
        return new WsFrame(opcode, payload);
    }

    private static void readFully(InputStream in, byte[] buf) throws IOException {
        int off = 0;
        while (off < buf.length) {
            int r = in.read(buf, off, buf.length - off);
            if (r == -1) throw new EOFException();
            off += r;
        }
    }

    private synchronized void sendFrameSync(OutputStream os, int opcode, byte[] payload) throws IOException {
        if (os == null) return;
        byte[] mask = new byte[4];
        rng.nextBytes(mask);
        ByteArrayOutputStream frame = new ByteArrayOutputStream(payload.length + 14);
        frame.write(0x80 | (opcode & 0x0F));
        if (payload.length <= 125) {
            frame.write(0x80 | payload.length);
        } else if (payload.length <= 65535) {
            frame.write(0x80 | 126);
            frame.write((payload.length >>> 8) & 0xFF);
            frame.write(payload.length & 0xFF);
        } else {
            frame.write(0x80 | 127);
            long l = payload.length;
            for (int i = 7; i >= 0; i--) frame.write((int) ((l >>> (i * 8)) & 0xFF));
        }
        frame.write(mask);
        byte[] masked = new byte[payload.length];
        for (int i = 0; i < payload.length; i++) {
            masked[i] = (byte) (payload[i] ^ mask[i & 3]);
        }
        frame.write(masked);
        os.write(frame.toByteArray());
        os.flush();
    }

    public void sendJson(JSONObject obj) {
        final String text = obj.toString();
        writeExec.execute(() -> {
            OutputStream os = out;
            if (os == null) return;
            try {
                sendFrameSync(os, 0x1, text.getBytes(StandardCharsets.UTF_8));
            } catch (IOException ignored) {}
        });
    }

    public void sendSimple(String type) {
        try {
            JSONObject o = new JSONObject();
            o.put("type", type);
            sendJson(o);
        } catch (Exception ignored) {}
    }

    public void sendSlotAction(String type, int slotId) {
        try {
            JSONObject o = new JSONObject();
            o.put("type", type);
            o.put("slot_id", slotId);
            sendJson(o);
        } catch (Exception ignored) {}
    }

    public void sendFocusSlot(Integer slotId) {
        this.currentFocusSlot = slotId;
        pushStreamFocus();
    }

    public void setStreamQuality(int gFps, int fFps, int maxW, int q) {
        this.gridFps = gFps;
        this.focusFps = fFps;
        this.maxWidth = maxW;
        this.quality = q;
        pushStreamFocus();
    }

    public void pushStreamFocus() {
        if (!connected) return;
        try {
            JSONObject o = new JSONObject();
            o.put("type", "set_stream_focus");
            o.put("focused_slot", currentFocusSlot == null ? JSONObject.NULL : currentFocusSlot);
            o.put("grid_fps", gridFps);
            o.put("focus_fps", focusFps);
            o.put("max_width", maxWidth);
            o.put("quality", quality);
            sendJson(o);
        } catch (Exception ignored) {}
    }

    public void sendTouchLock(boolean locked) {
        if (!connected) return;
        try {
            JSONObject o = new JSONObject();
            o.put("type", "set_touch_lock");
            o.put("locked", locked);
            sendJson(o);
        } catch (Exception ignored) {}
    }

    public void sendStartOnBoot(boolean enabled) {
        if (!connected) return;
        try {
            JSONObject o = new JSONObject();
            o.put("type", "set_start_on_boot");
            o.put("enabled", enabled);
            sendJson(o);
        } catch (Exception ignored) {}
    }

    public void sendTouch(int slotId, int displayId, String action, float u, float v) {
        if (!connected) return;
        try {
            JSONObject o = new JSONObject();
            o.put("type", "touch");
            o.put("slot_id", slotId);
            o.put("display_id", displayId);
            o.put("action", action);
            o.put("u", Math.max(0f, Math.min(1f, u)));
            o.put("v", Math.max(0f, Math.min(1f, v)));
            sendJson(o);
        } catch (Exception ignored) {}
    }

    public void sendInput(int slotId, String command) {
        if (!connected) return;
        try {
            JSONObject o = new JSONObject();
            o.put("type", "send_input");
            o.put("slot_id", slotId);
            o.put("command", command);
            sendJson(o);
        } catch (Exception ignored) {}
    }

    public void sendAlias(int slotId, String alias) {
        if (!connected) return;
        try {
            JSONObject o = new JSONObject();
            o.put("type", "set_alias");
            o.put("slot_id", slotId);
            o.put("alias", alias);
            sendJson(o);
        } catch (Exception ignored) {}
    }

    public void sendTrimSeconds(int seconds) {
        if (!connected) return;
        try {
            JSONObject o = new JSONObject();
            o.put("type", "set_trim_seconds");
            o.put("seconds", Math.max(0, seconds));
            sendJson(o);
        } catch (Exception ignored) {}
    }

    public void sendAplAction(String payload) {
        if (!connected) return;
        try {
            JSONObject o = new JSONObject();
            o.put("type", "apl_action");
            o.put("payload", payload);
            sendJson(o);
        } catch (Exception ignored) {}
    }

    private void notifyState(boolean isConn, boolean isConnecting, String text, long latMs) {
        mainHandler.post(() -> listener.onConnectionState(isConn, isConnecting, text, latMs));
    }

    private void notifyToast(String msg, boolean isErr) {
        mainHandler.post(() -> listener.onToast(msg, isErr));
    }
}
