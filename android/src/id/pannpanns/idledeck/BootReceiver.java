package id.pannpanns.idledeck;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.util.Log;

/**
 * Automatically starts IdleDeck Remote Server (and re-arms Anti-Ghost-Touch Lock if enabled)
 * immediately when the Android device boots, so broken-screen / broken-USB phones are reachable
 * over Wi-Fi / Tailscale without needing physical touch or USB scrcpy.
 */
public final class BootReceiver extends BroadcastReceiver {
    private static final String TAG = "IdleDeckBoot";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) return;
        String action = intent.getAction();
        boolean bootEvent = Intent.ACTION_BOOT_COMPLETED.equals(action)
                || Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(action)
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)
                || "android.intent.action.QUICKBOOT_POWERON".equals(action)
                || "com.htc.intent.action.QUICKBOOT_POWERON".equals(action);
        if (!bootEvent) return;

        SharedPreferences sp;
        try {
            sp = context.getSharedPreferences(RemoteBridge.PREFS, Context.MODE_PRIVATE);
        } catch (IllegalStateException e) {
            // Credential-encrypted storage not yet unlocked (LOCKED_BOOT_COMPLETED); wait for BOOT_COMPLETED.
            Log.i(TAG, "Storage locked on " + action + ", waiting for user unlock.");
            return;
        }
        String mode = sp.getString("app_mode", "");
        if ("remote".equals(mode)) {
            Log.i(TAG, "Skipping auto-start: device is in Remote Controller mode.");
            return;
        }
        if (!TouchLockManager.isStartOnBootEnabled(context)) {
            Log.i(TAG, "Start-on-boot disabled by user.");
            return;
        }

        Log.i(TAG, "Boot detected (" + action + "): starting IdleDeck RemoteHostService...");
        RemoteBridge.setRemoteEnabled(context, true);
        try {
            RemoteHostService.startService(context);
        } catch (Throwable e) {
            Log.w(TAG, "Could not start RemoteHostService on boot", e);
        }
        if (TouchLockManager.isSavedLocked(context)) {
            TouchLockManager.setLocked(context, true);
        }
    }
}
