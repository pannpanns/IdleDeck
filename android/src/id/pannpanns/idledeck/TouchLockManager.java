package id.pannpanns.idledeck;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Full-screen physical touchscreen lock (Anti-Ghost-Touch Shield) for Display 0.
 *
 * Consumes 100% of physical/ghost touches on the phone screen while keeping all Virtual Displays
 * (Live Grid Roblox slots) completely unaffected and allowing Desktop/Remote Android input to pass
 * through automatically during remote Display 0 interaction.
 */
public final class TouchLockManager {
    private static final String TAG = "IdleDeckTouchLock";
    public static final String KEY_TOUCH_LOCKED = "touch_locked";
    public static final String KEY_START_ON_BOOT = "start_on_boot";

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile boolean locked = false;
    private static FrameLayout shieldView;
    private static WindowManager.LayoutParams shieldParams;
    private static WindowManager windowManager;
    private static final Runnable RESTORE_BLOCK_TASK = TouchLockManager::restoreBlockingOnMain;

    private TouchLockManager() {}

    public static boolean isLocked() {
        return locked;
    }

    public static boolean isSavedLocked(Context ctx) {
        return ctx.getSharedPreferences(RemoteBridge.PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_TOUCH_LOCKED, false);
    }

    public static boolean isStartOnBootEnabled(Context ctx) {
        return ctx.getSharedPreferences(RemoteBridge.PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_START_ON_BOOT, true);
    }

    public static void setStartOnBootEnabled(Context ctx, boolean enabled) {
        ctx.getSharedPreferences(RemoteBridge.PREFS, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_START_ON_BOOT, enabled)
                .apply();
    }

    public static boolean setLocked(Context ctx, boolean enable) {
        final Context app = ctx.getApplicationContext();
        SharedPreferences sp = app.getSharedPreferences(RemoteBridge.PREFS, Context.MODE_PRIVATE);
        if (!enable) {
            locked = false;
            sp.edit().putBoolean(KEY_TOUCH_LOCKED, false).apply();
            MAIN.post(TouchLockManager::removeShieldOnMain);
            RemoteBridge.setSystemBarsLocked(false);
            RemoteBridge.notifyStatusChanged();
            return true;
        }

        // Auto-grant SYSTEM_ALERT_WINDOW via Shizuku if available so user never fights ghost touch in Settings
        if (!canDrawOverlays(app)) {
            RemoteBridge.grantOverlayViaEngine(app.getPackageName());
            try { Thread.sleep(150L); } catch (InterruptedException ignored) {}
        }
        if (!canDrawOverlays(app)) {
            try {
                Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + app.getPackageName()));
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                app.startActivity(intent);
            } catch (Throwable ignored) {}
            return false;
        }

        locked = true;
        sp.edit().putBoolean(KEY_TOUCH_LOCKED, true).apply();
        MAIN.post(() -> attachShieldOnMain(app));
        RemoteBridge.setSystemBarsLocked(true);
        RemoteBridge.notifyStatusChanged();
        return true;
    }

    public static boolean canDrawOverlays(Context ctx) {
        return Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(ctx);
    }

    /**
     * Opens an exact-duration pass-through window for an authenticated IdleDeck Desktop / Remote
     * touch or swipe on Display 0, with a short safety watchdog auto-relock.
     */
    public static void beginRemotePassThrough(long maxHoldMs) {
        if (!locked) return;
        final long dur = Math.max(120L, Math.min(2500L, maxHoldMs));
        if (Looper.myLooper() == Looper.getMainLooper()) {
            applyPassThroughOnMain(dur);
            return;
        }
        final CountDownLatch latch = new CountDownLatch(1);
        MAIN.post(() -> {
            try {
                applyPassThroughOnMain(dur);
            } finally {
                latch.countDown();
            }
        });
        try {
            latch.await(60L, TimeUnit.MILLISECONDS);
        } catch (InterruptedException ignored) {}
    }

    /**
     * Immediately re-arms Display 0 physical touch blocking right after remote injection finishes,
     * leaving virtually zero window (~15ms) for physical ghost touches.
     */
    public static void endRemotePassThrough() {
        endRemotePassThroughDelayed(0L);
    }

    public static void endRemotePassThroughDelayed(long delayMs) {
        if (!locked) return;
        MAIN.removeCallbacks(RESTORE_BLOCK_TASK);
        if (delayMs <= 0L) {
            MAIN.post(RESTORE_BLOCK_TASK);
        } else {
            MAIN.postDelayed(RESTORE_BLOCK_TASK, delayMs);
        }
    }

    public static void pulseRemotePassThrough(long holdMs) {
        beginRemotePassThrough(holdMs);
    }

    private static void applyPassThroughOnMain(long holdMs) {
        if (shieldView == null || shieldParams == null || windowManager == null) return;
        MAIN.removeCallbacks(RESTORE_BLOCK_TASK);
        if ((shieldParams.flags & WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) == 0) {
            shieldParams.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            try {
                windowManager.updateViewLayout(shieldView, shieldParams);
            } catch (Throwable ignored) {}
        }
        MAIN.postDelayed(RESTORE_BLOCK_TASK, holdMs);
    }

    private static void restoreBlockingOnMain() {
        if (!locked || shieldView == null || shieldParams == null || windowManager == null) return;
        if ((shieldParams.flags & WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) != 0) {
            shieldParams.flags &= ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            try {
                windowManager.updateViewLayout(shieldView, shieldParams);
            } catch (Throwable ignored) {}
        }
    }

    private static void attachShieldOnMain(Context app) {
        if (shieldView != null) {
            restoreBlockingOnMain();
            return;
        }
        try {
            windowManager = (WindowManager) app.getSystemService(Context.WINDOW_SERVICE);
            if (windowManager == null) return;

            FrameLayout root = new FrameLayout(app) {
                @Override
                public boolean onTouchEvent(MotionEvent event) {
                    // Consume 100% of physical/ghost touches on Display 0!
                    return true;
                }

                @Override
                public boolean dispatchTouchEvent(MotionEvent ev) {
                    return true;
                }
            };
            // Very subtle translucent veil so user sees screen clearly while knowing shield is active
            root.setBackgroundColor(Color.argb(18, 0, 0, 0));
            root.setClickable(true);
            root.setFocusable(false);
            if (Build.VERSION.SDK_INT >= 29) {
                root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or2, ob) -> {
                    int w = r - l;
                    int h = b - t;
                    if (w > 0 && h > 0) {
                        int edge = Math.max(56, Math.round(48 * app.getResources().getDisplayMetrics().density));
                        v.setSystemGestureExclusionRects(Arrays.asList(
                                new Rect(0, 0, edge, h),
                                new Rect(Math.max(0, w - edge), 0, w, h),
                                new Rect(0, 0, w, edge),
                                new Rect(0, Math.max(0, h - edge), w, h)
                        ));
                    }
                });
            }

            TextView pill = new TextView(app);
            pill.setText(I18n.tr(app,
                    "Touch Locked · IdleDeck Remote Only",
                    "Layar Terkunci · Khusus Remote IdleDeck"));
            pill.setTextColor(Color.argb(215, 244, 244, 245));
            pill.setTextSize(10f);
            pill.setTypeface(Typeface.DEFAULT_BOLD);
            float d = app.getResources().getDisplayMetrics().density;
            int px = Math.round(10 * d), py = Math.round(3.5f * d);
            pill.setPadding(px, py, px, py);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Color.argb(175, 15, 23, 42));
            bg.setCornerRadius(Math.round(8 * d));
            bg.setStroke(Math.max(1, Math.round(d)), Color.argb(150, 74, 222, 128));
            pill.setBackground(bg);

            FrameLayout.LayoutParams badgeLp = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            badgeLp.bottomMargin = Math.round(12 * d);
            root.addView(pill, badgeLp);

            int type = Build.VERSION.SDK_INT >= 26
                    ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    : WindowManager.LayoutParams.TYPE_PHONE;
            int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                    | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                    | WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED;

            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    type,
                    flags,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | Gravity.START;
            if (Build.VERSION.SDK_INT >= 28) {
                lp.layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            }
            if (Build.VERSION.SDK_INT >= 30) {
                // Extend overlay physically across both top status bar and bottom navigation/gesture bar
                lp.setFitInsetsTypes(0);
            }

            windowManager.addView(root, lp);
            shieldView = root;
            shieldParams = lp;
            Log.i(TAG, "Anti-Ghost-Touch shield attached.");
        } catch (Throwable e) {
            Log.w(TAG, "Failed to attach touch shield", e);
            locked = false;
        }
    }

    private static void removeShieldOnMain() {
        MAIN.removeCallbacks(RESTORE_BLOCK_TASK);
        if (shieldView != null && windowManager != null) {
            try {
                windowManager.removeViewImmediate(shieldView);
            } catch (Throwable ignored) {
                try { windowManager.removeView(shieldView); } catch (Throwable ignored2) {}
            }
        }
        shieldView = null;
        shieldParams = null;
    }
}
