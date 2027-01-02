package id.pannpanns.idledeck;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

import rikka.shizuku.Shizuku;

/**
 * Foreground service keeping IdleDeck RemoteServer alive while minimized or screen-off.
 */
public final class RemoteHostService extends Service {
    private static final String TAG = "IdleDeckRemoteSvc";
    private static final String CHANNEL_ID = "idledeck_remote_host";
    private static final int NOTIF_ID = 1502;
    public static final String ACTION_STOP = "id.idledeck.remote.STOP";
    public static final String ACTION_UNLOCK_TOUCH = "id.idledeck.remote.UNLOCK_TOUCH";

    private RemoteServer server;
    private int currentPort = RemoteBridge.DEFAULT_PORT;
    private Shizuku.UserServiceArgs engineArgs;
    private Shizuku.UserServiceArgs queueArgs;
    private final Handler shizukuRetryHandler = new Handler(Looper.getMainLooper());
    private final Runnable shizukuRetryTask = new Runnable() {
        @Override
        public void run() {
            if (RemoteBridge.getEngineBinder() == null) {
                ensureShizukuBind();
            }
            shizukuRetryHandler.postDelayed(this, 15000L);
        }
    };

    private final RemoteBridge.StatusListener statusListener = this::updateNotification;

    private final ServiceConnection engineConn = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            RemoteBridge.setEngineBinder(binder);
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {}
    };

    private final ServiceConnection queueConn = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            RemoteBridge.setQueueBinder(binder);
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {}
    };

    public static void startService(Context ctx) {
        Intent i = new Intent(ctx, RemoteHostService.class);
        if (Build.VERSION.SDK_INT >= 26) {
            ctx.startForegroundService(i);
        } else {
            ctx.startService(i);
        }
    }

    public static void stopService(Context ctx) {
        ctx.stopService(new Intent(ctx, RemoteHostService.class));
    }

    @Override
    public void onCreate() {
        super.onCreate();
        I18n.load(getSharedPreferences(RemoteBridge.PREFS, MODE_PRIVATE));
        RemoteBridge.addStatusListener(statusListener);
        ensureShizukuBind();
        shizukuRetryHandler.postDelayed(shizukuRetryTask, 5000L);
    }

    private void ensureShizukuBind() {
        try {
            if (!Shizuku.pingBinder() || Shizuku.checkSelfPermission() != 0) return;
            if (RemoteBridge.getEngineBinder() == null) {
                engineArgs = new Shizuku.UserServiceArgs(new ComponentName(this, IdleDeckEngine.class))
                        .daemon(true)
                        .processNameSuffix("engine")
                        .version(Protocol.SERVICE_VERSION);
                Shizuku.bindUserService(engineArgs, engineConn);
            }
            if (RemoteBridge.getQueueBinder() == null) {
                queueArgs = new Shizuku.UserServiceArgs(new ComponentName(this, FitQueue.class))
                        .daemon(true)
                        .processNameSuffix("fitqueue")
                        .version(3);
                Shizuku.bindUserService(queueArgs, queueConn);
            }
        } catch (Throwable ignored) {}
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            TouchLockManager.setLocked(this, false);
            RemoteBridge.setRemoteEnabled(this, false);
            stopSelf();
            return START_NOT_STICKY;
        }
        if (intent != null && ACTION_UNLOCK_TOUCH.equals(intent.getAction())) {
            TouchLockManager.setLocked(this, false);
            updateNotification();
            return START_STICKY;
        }
        currentPort = RemoteBridge.getPort(this);
        ensureChannel();
        Notification notif = buildNotification();
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } else {
            startForeground(NOTIF_ID, notif);
        }
        ensureShizukuBind();
        startWebSocketIfNeeded();
        if (TouchLockManager.isSavedLocked(this) && !TouchLockManager.isLocked()) {
            TouchLockManager.setLocked(this, true);
        }
        return START_STICKY;
    }

    private void startWebSocketIfNeeded() {
        if (server != null) return;
        server = new RemoteServer(this, currentPort);
        try {
            server.start();
        } catch (Exception e) {
            Log.e(TAG, "Failed to start RemoteServer on port " + currentPort, e);
            server = null;
            RemoteBridge.updateServerStatus(false, 0, e.getMessage());
            stopSelf();
        }
    }

    private void ensureChannel() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null) return;
        NotificationChannel ch = new NotificationChannel(
                CHANNEL_ID,
                I18n.tr(this, "IdleDeck Remote Server", "Server Remote IdleDeck"),
                NotificationManager.IMPORTANCE_LOW);
        ch.setDescription(I18n.tr(this,
                "Allows IdleDeck Desktop to control this device over Wi-Fi or Tailscale",
                "Memungkinkan IdleDeck Desktop mengontrol perangkat ini via Wi-Fi atau Tailscale"));
        ch.setShowBadge(false);
        nm.createNotificationChannel(ch);
    }

    private Notification buildNotification() {
        int clients = RemoteBridge.getConnectedClients();
        boolean locked = TouchLockManager.isLocked();
        String title = "IdleDeck Remote · :" + currentPort
                + (locked ? I18n.tr(this, " · Touch Locked", " · Layar Terkunci") : "");
        String text = clients > 0
                ? I18n.tr(this, clients + " remote client connected", clients + " perangkat remote terhubung")
                : I18n.tr(this, "Listening for IdleDeck Desktop / Remote (Wi-Fi / Tailscale)",
                        "Siap dihubungkan dari IdleDeck Desktop / Remote (Wi-Fi / Tailscale)");

        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        Intent openIntent = new Intent(this, MainActivity.class);
        openIntent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent piOpen = PendingIntent.getActivity(this, 10, openIntent, piFlags);

        Intent stopIntent = new Intent(this, RemoteHostService.class);
        stopIntent.setAction(ACTION_STOP);
        PendingIntent piStop = PendingIntent.getService(this, 11, stopIntent, piFlags);

        Notification.Action stopAction = new Notification.Action.Builder(
                Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel),
                I18n.tr(this, "Stop", "Hentikan"),
                piStop).build();

        Notification.Builder b = new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(getApplicationInfo().icon)
                .setContentTitle(title)
                .setContentText(locked
                        ? I18n.tr(this,
                                "Physical touch blocked · Control exclusively via IdleDeck Remote",
                                "Sentuhan fisik dikunci · Kontrol khusus lewat Remote IdleDeck")
                        : text)
                .setContentIntent(piOpen)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .addAction(stopAction);
        return b.build();
    }

    private void updateNotification() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null && RemoteBridge.isServerRunning()) {
            nm.notify(NOTIF_ID, buildNotification());
        }
    }

    @Override
    public void onDestroy() {
        shizukuRetryHandler.removeCallbacks(shizukuRetryTask);
        RemoteBridge.removeStatusListener(statusListener);
        if (server != null) {
            server.stop();
            server = null;
        }
        if (engineArgs != null) {
            try { Shizuku.unbindUserService(engineArgs, engineConn, false); } catch (Throwable ignored) {}
        }
        if (queueArgs != null) {
            try { Shizuku.unbindUserService(queueArgs, queueConn, false); } catch (Throwable ignored) {}
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
