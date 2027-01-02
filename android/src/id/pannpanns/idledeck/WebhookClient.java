package id.pannpanns.idledeck;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

public final class WebhookClient {
    private static final int MAX_RAW_PNG_BYTES = 7 * 1024 * 1024;
    private static final int HD_MAX_DIM_PX = 2400;
    private static final int HD_JPEG_QUALITY = 95;

    public static final class CapturedScreen {
        public final byte[] bytes;
        public final String filename;
        public final String contentType;

        public CapturedScreen(byte[] bytes, String filename, String contentType) {
            this.bytes = bytes;
            this.filename = filename;
            this.contentType = contentType;
        }
    }

    private WebhookClient() {}

    public static CapturedScreen captureScreenHd() throws IOException {
        ProcessBuilder pb = new ProcessBuilder("/system/bin/screencap", "-p");
        pb.environment().remove("CLASSPATH");
        Process p = pb.start();

        ByteArrayOutputStream rawPng = new ByteArrayOutputStream();
        try (InputStream is = p.getInputStream()) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = is.read(buf)) != -1) {
                rawPng.write(buf, 0, n);
            }
        }
        int exit;
        try {
            exit = p.waitFor();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Screencap terhenti");
        }
        byte[] pngBytes = rawPng.toByteArray();
        if (exit != 0 || pngBytes.length < 100) {
            throw new IOException("Gagal mengambil screenshot layar (exit=" + exit + ")");
        }

        if (pngBytes.length <= MAX_RAW_PNG_BYTES) {
            return new CapturedScreen(pngBytes, "screen.png", "image/png");
        }

        Bitmap bmp = BitmapFactory.decodeByteArray(pngBytes, 0, pngBytes.length);
        if (bmp == null) {
            throw new IOException("Screenshot tidak valid untuk didekode");
        }

        Bitmap scaled = bmp;
        try {
            int w = bmp.getWidth();
            int h = bmp.getHeight();
            int maxDim = Math.max(w, h);
            if (maxDim > HD_MAX_DIM_PX) {
                float ratio = (float) HD_MAX_DIM_PX / (float) maxDim;
                int nw = Math.max(1, Math.round(w * ratio));
                int nh = Math.max(1, Math.round(h * ratio));
                scaled = Bitmap.createScaledBitmap(bmp, nw, nh, true);
            }
            ByteArrayOutputStream jpegOut = new ByteArrayOutputStream();
            scaled.compress(Bitmap.CompressFormat.JPEG, HD_JPEG_QUALITY, jpegOut);
            return new CapturedScreen(jpegOut.toByteArray(), "screen.jpg", "image/jpeg");
        } finally {
            if (scaled != bmp) {
                scaled.recycle();
            }
            bmp.recycle();
        }
    }

    public static void sendDiscordReport(String webhookUrl, JSONObject embedJson, CapturedScreen shot) throws Exception {
        if (webhookUrl == null) throw new IOException("URL Webhook kosong");
        String urlStr = webhookUrl.trim();
        if (!urlStr.startsWith("https://") && !urlStr.startsWith("http://")) {
            throw new IOException("URL Webhook harus diawali https:// atau http://");
        }

        boolean hasShot = shot != null && shot.bytes != null && shot.bytes.length > 0;
        if (hasShot) {
            JSONObject img = new JSONObject();
            img.put("url", "attachment://" + shot.filename);
            embedJson.put("image", img);
        }

        JSONObject payload = new JSONObject();
        payload.put("username", "IdleDeck");
        JSONArray embeds = new JSONArray();
        embeds.put(embedJson);
        payload.put("embeds", embeds);

        String boundary = "----IdleDeckBoundary" + System.currentTimeMillis();
        URL url = new URL(urlStr);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod("POST");
        conn.setDoOutput(true);
        conn.setDoInput(true);
        conn.setUseCaches(false);
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(30000);
        conn.setRequestProperty("User-Agent", "IdleDeck/1.0");
        conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);

        try {
            try (DataOutputStream dos = new DataOutputStream(conn.getOutputStream())) {
                // Part 1: payload_json
                dos.writeBytes("--" + boundary + "\r\n");
                dos.writeBytes("Content-Disposition: form-data; name=\"payload_json\"\r\n");
                dos.writeBytes("Content-Type: application/json; charset=UTF-8\r\n\r\n");
                dos.write(payload.toString().getBytes(StandardCharsets.UTF_8));
                dos.writeBytes("\r\n");

                // Part 2: screenshot HD attachment
                if (hasShot) {
                    dos.writeBytes("--" + boundary + "\r\n");
                    dos.writeBytes("Content-Disposition: form-data; name=\"files[0]\"; filename=\"" + shot.filename + "\"\r\n");
                    dos.writeBytes("Content-Type: " + shot.contentType + "\r\n\r\n");
                    dos.write(shot.bytes);
                    dos.writeBytes("\r\n");
                }

                dos.writeBytes("--" + boundary + "--\r\n");
                dos.flush();
            }

            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                String errBody = readStream(conn.getErrorStream());
                if (errBody.length() > 140) errBody = errBody.substring(0, 140);
                throw new IOException("HTTP " + code + (errBody.isEmpty() ? "" : " · " + errBody));
            }
        } finally {
            conn.disconnect();
        }
    }

    private static String readStream(InputStream is) {
        if (is == null) return "";
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                sb.append(line).append(' ');
            }
        } catch (IOException ignored) {}
        return sb.toString().trim();
    }
}
