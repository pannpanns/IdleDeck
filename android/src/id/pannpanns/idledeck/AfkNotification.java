package id.pannpanns.idledeck;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.os.Build;

public final class AfkNotification {
    public static final String CHANNEL_ID = "idledeck_afk_ctrl";
    public static final int NOTIF_ID = 1501;
    public static final String EXTRA_ACTION = "idledeck_notif_action";
    public static final String ACTION_STOP_AFK = "stop_afk";
    public static final String ACTION_ALL_MINI = "all_mini";

    private AfkNotification() {}

    // An exported launcher may receive arbitrary intents. Only honor controls from our PendingIntents.
    private static final String KEY = "notification_control_key";
    private static String token(Context ctx) {
        android.content.SharedPreferences settings = ctx.getSharedPreferences("notification", Context.MODE_PRIVATE);
        String value = settings.getString(KEY, null);
        if (value == null) {
            value = java.util.UUID.randomUUID().toString();
            settings.edit().putString(KEY, value).apply();
        }
        return value;
    }

    static boolean authorized(Context ctx, Intent intent) {
        return token(ctx).equals(intent.getStringExtra(KEY));
    }

    private static NotificationManager manager(Context ctx) {
        return (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
    }

    private static void ensureChannel(Context ctx, NotificationManager nm) {
        if (nm == null) return;
        NotificationChannel ch = new NotificationChannel(
                CHANNEL_ID,
                I18n.tr(ctx, "IdleDeck AFK Controls", "Kontrol AFK IdleDeck"),
                NotificationManager.IMPORTANCE_LOW);
        ch.setDescription(I18n.tr(ctx,
                "Quick Stop AFK & Mini Monitor controls from the notification bar",
                "Kontrol cepat Stop AFK & Mini Monitor dari bar notifikasi"));
        ch.setShowBadge(false);
        nm.createNotificationChannel(ch);
    }

    private static int pendingFlags() {
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        return flags;
    }

    public static void show(Context ctx, String title, String subtitle) {
        NotificationManager nm = manager(ctx);
        if (nm == null) return;
        ensureChannel(ctx, nm);

        Intent openIntent = new Intent(ctx, MainActivity.class);
        openIntent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent piOpen = PendingIntent.getActivity(ctx, 0, openIntent, pendingFlags());

        Intent stopIntent = new Intent(ctx, MainActivity.class);
        stopIntent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
        stopIntent.putExtra(KEY, token(ctx));
        stopIntent.putExtra(EXTRA_ACTION, ACTION_STOP_AFK);
        PendingIntent piStop = PendingIntent.getActivity(ctx, 1, stopIntent, pendingFlags());

        Intent miniIntent = new Intent(ctx, MainActivity.class);
        miniIntent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
        miniIntent.putExtra(KEY, token(ctx));
        miniIntent.putExtra(EXTRA_ACTION, ACTION_ALL_MINI);
        PendingIntent piMini = PendingIntent.getActivity(ctx, 2, miniIntent, pendingFlags());

        Notification.Action stopAction = new Notification.Action.Builder(
                Icon.createWithResource(ctx, android.R.drawable.ic_menu_close_clear_cancel),
                I18n.tr(ctx, "Stop AFK", "Hentikan AFK"),
                piStop).build();

        Notification.Action miniAction = new Notification.Action.Builder(
                Icon.createWithResource(ctx, android.R.drawable.ic_menu_view),
                I18n.tr(ctx, "Hide All", "Sembunyikan"),
                piMini).build();

        Notification notif = new Notification.Builder(ctx, CHANNEL_ID)
                .setSmallIcon(ctx.getApplicationInfo().icon)
                .setContentTitle(title)
                .setContentText(subtitle)
                .setContentIntent(piOpen)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .addAction(stopAction)
                .addAction(miniAction)
                .build();

        nm.notify(NOTIF_ID, notif);
    }

    public static void cancel(Context ctx) {
        NotificationManager nm = manager(ctx);
        if (nm != null) {
            nm.cancel(NOTIF_ID);
        }
    }
}
