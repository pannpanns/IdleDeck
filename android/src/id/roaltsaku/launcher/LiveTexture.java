package id.roaltsaku.launcher;

import android.content.Context;
import android.graphics.Matrix;
import android.graphics.Point;
import android.hardware.display.DisplayManager;
import android.view.Display;
import android.graphics.RectF;
import android.graphics.SurfaceTexture;
import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.view.Surface;
import android.view.TextureView;
import java.util.concurrent.ExecutorService;

final class LiveTexture extends TextureView implements TextureView.SurfaceTextureListener {
    private final ExecutorService worker;
    private IBinder target;
    private Binder lease;
    private int slot, display, w, h;
    private boolean ready;
    private final DisplayManager displays;
    private final RectF content = new RectF();
    private final DisplayManager.DisplayListener rotation = new DisplayManager.DisplayListener() {
        public void onDisplayChanged(int id) { if (id == display) layoutFrame(); }
        public void onDisplayAdded(int id) { if (id == display) layoutFrame(); }
        public void onDisplayRemoved(int id) { if (id == display) stop(); }
    };
    private int retries;
    private final Runnable retry = () -> {
        if (target == null || ready || !isAvailable() || retries >= 2) return;
        retries++;
        detachOutput();
        attachOutput();
    };

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        displays.registerDisplayListener(rotation, null);
    }
    @Override protected void onDetachedFromWindow() {
        displays.unregisterDisplayListener(rotation);
        super.onDetachedFromWindow();
    }
    private final Matrix fit = new Matrix();
    private final Runnable firstFrame;

    LiveTexture(Context context, ExecutorService worker, Runnable firstFrame) {
        super(context);
        this.worker = worker;
        displays = context.getSystemService(DisplayManager.class);
        this.firstFrame = firstFrame;
        setOpaque(false);
        setSurfaceTextureListener(this);
    }

    void show(IBinder binder, int id, int screen, int width, int height) {
        if (target != binder || slot != id || display != screen || w != width || h != height) {
            stop();
            retries = 0;
            target = binder;
            slot = id;
            display = screen;
            w = width;
            h = height;
        }
        attachOutput();
    }

    void stop() {
        detachOutput();
        target = null;
    }

    private void attachOutput() {
        if (target == null || lease != null || !isAvailable() || worker.isShutdown()) return;
        layoutFrame();
        SurfaceTexture texture = getSurfaceTexture();
        texture.setDefaultBufferSize(w, h);
        lease = new Binder();
        route(lease, new Surface(texture));
        postDelayed(retry, 2000);
    }

    private void detachOutput() {
        removeCallbacks(retry);
        if (lease != null && !worker.isShutdown()) route(lease, null);
        ready = false;
        lease = null;
    }

    private void route(Binder token, Surface surface) {
        final IBinder binder = target;
        final int id = slot, screen = display;
        worker.execute(() -> {
            Parcel in = Parcel.obtain(), out = Parcel.obtain();
            boolean ok = false;
            try {
                in.writeInterfaceToken(Protocol.TOKEN);
                in.writeInt(id);
                in.writeInt(screen);
                in.writeStrongBinder(token);
                in.writeInt(surface == null ? 0 : 1);
                if (surface != null) surface.writeToParcel(in, 0);
                if (binder.transact(Protocol.TRANSACTION_SURFACE, in, out, 0)) {
                    out.readException();
                    ok = out.readInt() == 1;
                }
            } catch (Exception ignored) {
            } finally {
                in.recycle();
                out.recycle();
                if (surface != null) surface.release();
            }
            if (!ok && surface != null) post(() -> {
                if (token == lease) lease = null;
            });
        });
    }

    private void layoutFrame() {
        if (w <= 0 || h <= 0 || getWidth() == 0 || getHeight() == 0) return;
        RectF dest = new RectF(0, 0, getWidth(), getHeight());
        // Android centers the rotated logical screen in the fixed VD buffer.
        // Fit only the occupied rectangle, preserving its inverse for touch.
        content.set(0, 0, w, h);
        Display screen = displays.getDisplay(display);
        if (screen != null && screen.isValid()) {
            Point size = new Point();
            screen.getRealSize(size);
            if (size.x > 0 && size.y > 0) {
                float scale = Math.min((float) w / size.x, (float) h / size.y);
                content.inset((w - size.x * scale) * .5f, (h - size.y * scale) * .5f);
            }
        }
        fit.setRectToRect(content, dest, Matrix.ScaleToFit.CENTER);
        Matrix transform = new Matrix();
        transform.setScale((float) w / getWidth(), (float) h / getHeight());
        transform.postConcat(fit);
        setTransform(transform);
    }

    android.graphics.Bitmap captureCroppedBitmap(int maxDimLimit) {
        if (!ready || !isAvailable() || w <= 0 || h <= 0) return null;
        // Refresh content rect in raw (w x h) buffer coordinates before grabbing bitmap
        RectF crop = new RectF(0, 0, w, h);
        Display screen = displays.getDisplay(display);
        if (screen != null && screen.isValid()) {
            Point size = new Point();
            screen.getRealSize(size);
            if (size.x > 0 && size.y > 0) {
                float scale = Math.min((float) w / size.x, (float) h / size.y);
                crop.inset((w - size.x * scale) * 0.5f, (h - size.y * scale) * 0.5f);
            }
        } else if (content.width() > 1f && content.height() > 1f) {
            crop.set(content);
        }
        // Request the raw SurfaceTexture buffer at its native (w x h) size so TextureView.getBitmap does NOT squash it
        android.graphics.Bitmap raw = getBitmap(w, h);
        if (raw == null) return null;
        try {
            int cx = Math.max(0, Math.min(w - 1, Math.round(crop.left)));
            int cy = Math.max(0, Math.min(h - 1, Math.round(crop.top)));
            int cw = Math.max(1, Math.min(w - cx, Math.round(crop.width())));
            int ch = Math.max(1, Math.min(h - cy, Math.round(crop.height())));
            android.graphics.Bitmap cropped = raw;
            if (cx != 0 || cy != 0 || cw != w || ch != h) {
                cropped = android.graphics.Bitmap.createBitmap(raw, cx, cy, cw, ch);
                raw.recycle();
            }
            if (maxDimLimit > 0 && Math.max(cropped.getWidth(), cropped.getHeight()) > maxDimLimit) {
                float s = (float) maxDimLimit / (float) Math.max(cropped.getWidth(), cropped.getHeight());
                int nw = Math.max(1, Math.round(cropped.getWidth() * s));
                int nh = Math.max(1, Math.round(cropped.getHeight() * s));
                android.graphics.Bitmap scaled = android.graphics.Bitmap.createScaledBitmap(cropped, nw, nh, true);
                cropped.recycle();
                return scaled;
            }
            return cropped;
        } catch (Throwable ex) {
            if (!raw.isRecycled()) raw.recycle();
            return null;
        }
    }

    android.graphics.Rect captureBounds(int expected) {
        if (!ready || !isAvailable() || display != expected || !isShown() || getWidth()<1 || getHeight()<1) return null;
        RectF area = new RectF(content);
        fit.mapRect(area);
        if (Math.abs(area.width()/area.height()-16f/9f) > .05f) return null;
        android.graphics.Rect rect = new android.graphics.Rect(), visible = new android.graphics.Rect();
        area.round(rect);
        rect.inset(1,1);
        if (!getLocalVisibleRect(visible) || !visible.contains(rect)) return null;
        int[] pos = new int[2];
        getLocationInWindow(pos);
        rect.offset(pos[0],pos[1]);
        return rect;
    }

    boolean mapDown(float x, float y, Matrix inverse) {
        if (!ready || !fit.invert(inverse)) return false;
        float[] point = {x, y};
        inverse.mapPoints(point);
        return content.contains(point[0], point[1]);
    }

    @Override public void onSurfaceTextureAvailable(SurfaceTexture t, int x, int y) { attachOutput(); }
    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture t, int x, int y) {
        if (lease != null) t.setDefaultBufferSize(w, h);
        layoutFrame();
    }
    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture t) { detachOutput(); return true; }
    @Override public void onSurfaceTextureUpdated(SurfaceTexture t) {
        if (!ready && lease != null) {
            removeCallbacks(retry);
            ready = true;
            firstFrame.run();
        }
    }
}
