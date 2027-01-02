package id.pannpanns.idledeck;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.PixelFormat;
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
        RemoteBridge.notifyStatusChanged();
        return true;
    }

    public static boolean canDrawOverlays(Context ctx) {
        return Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(ctx);
    }

    /**
     * Temporarily sets FLAG_NOT_TOUCHABLE on the Display 0 shield so a remote touch/swipe from
     * IdleDeck Desktop or Remote Android passes straight through to Display 0, then re-locks.
     */
    public static void pulseRemotePassThrough(long holdMs) {
        if (!locked) return;
        final long dur = Math.max(150L, holdMs);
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
            latch.await(80L, TimeUnit.MILLISECONDS);
        } catch (InterruptedException ignored) {}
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

            TextView pill = new TextView(app);
            pill.setText("Touch Locked · IdleDeck Remote Active");
            pill.setTextColor(Color.argb(220, 244, 244, 245));
            pill.setTextSize(10.5f);
            pill.setTypeface(Typeface.DEFAULT_BOLD);
            float d = app.getResources().getDisplayMetrics().density;
            int px = Math.round(10 * d), py = Math.round(4 * d);
            pill.setPadding(px, py, px, py);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Color.argb(185, 15, 23, 42));
            bg.setCornerRadius(Math.round(8 * d));
            bg.setStroke(Math.max(1, Math.round(d)), Color.argb(160, 74, 222, 128));
            pill.setBackground(bg);

            FrameLayout.LayoutParams badgeLp = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP | Gravity.END);
            badgeLp.topMargin = Math.round(28 * d);
            badgeLp.rightMargin = Math.round(10 * d);
            root.addView(pill, badgeLp);

            int type = Build.VERSION.SDK_INT >= 26
                    ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    : WindowManager.LayoutParams.TYPE_PHONE;
            int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                    | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;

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
