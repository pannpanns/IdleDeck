package id.pannpanns.idledeck;

import android.app.Activity;
import android.app.AlertDialog;

import android.view.MotionEvent;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.RemoteException;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.os.SystemClock;
import android.view.Window;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import rikka.shizuku.Shizuku;

public class MainActivity extends Activity {
    private static final String PREFS = "idledeck_prefs";
    private static final String KEY_THEME = "theme_id";
    private static final String KEY_SELECTED = "selected_users";
    private static final String KEY_LAST_URI = "last_join_input";
    private static final String KEY_WEBHOOK_URL = "webhook_url";
    private static final String KEY_ALIAS_PREFIX = "alias_";
    private static final String KEY_VD_PROFILE = "vd_profile";
    private static final String KEY_OVERLAY_PRESET = "overlay_preset";
    private static final String KEY_FPS_CAP = "fps_cap";
    private static final String KEY_TRIM_MIN = "trim_minutes";
    private static final String KEY_TRIM_SEC = "trim_sec";
    private static final String KEY_AFK_MIN = "afk_minutes";
    private static final String KEY_AFK_MODE = "afk_mode";
    private static final String KEY_WEBHOOK_MIN = "webhook_minutes";
    private static final String KEY_WATCHDOG_ENABLED = "watchdog_enabled";
    private static final String KEY_AUTO_DOCK = "auto_dock_enabled";
    private static final String KEY_CUSTOM_PKGS = "custom_packages";
    private static final String KEY_APP_MODE = "app_mode";
    private static final String MODE_SERVER = "server";
    private static final String MODE_REMOTE = "remote";
    private static final long POLL_INTERVAL_MS = 6000L;

    private static final int[] TRIM_INTERVALS = {0, 10, 30, 60, 300};

    private static String[] trimLabels() {
        return new String[]{I18n.tr("Off", "Mati"), I18n.tr("10s", "10d"), I18n.tr("30s", "30d"), "1m", "5m"};
    }

    private static String formatTrim(int sec) {
        if (sec <= 0) return I18n.tr("Off", "Mati");
        if (sec < 60) return sec + I18n.tr("s", "d");
        return (sec % 60 == 0) ? (sec / 60) + "m" : sec + I18n.tr("s", "d");
    }

    private static final int[] AFK_INTERVALS = {0, 3, 5, 10, 15};

    private static String[] afkLabels() {
        return new String[]{I18n.tr("Off", "Mati"), "3m", "5m", "10m", "15m"};
    }

    private static final int[] WEBHOOK_INTERVALS = {0, 1, 5, 10};

    private static String[] webhookLabels() {
        return new String[]{I18n.tr("Off", "Mati"), "1m", "5m", "10m"};
    }

    private static final int[] FPS_OPTIONS = {10, 15, 30, 60, 120};
    private static final String[] FPS_LABELS = {"10", "15", "30", "60", "120"};

    private static final int SETTINGS = 4;
    private static final int TAB_COUNT = 5;

    private static String[] tabLabels() {
        return new String[]{
                I18n.tr("Slots", "Slot"),
                I18n.tr("Auto", "Otomasi"),
                I18n.tr("Perf", "Performa"),
                I18n.tr("Grid", "Grid"),
                I18n.tr("Settings", "Setelan")
        };
    }

    private SharedPreferences prefs;
    private ThemePalette theme;
    private String appMode = "";
    private RemoteModeView remoteModeView;

    private IBinder remote;
    private Shizuku.UserServiceArgs serviceArgs;
    private boolean binding = false;
    private boolean retriedFreshDaemon = false;
    private boolean isResumedNow = false;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService ipcExecutor = Executors.newSingleThreadExecutor();
    private final AtomicBoolean pollInFlight = new AtomicBoolean(false);
    private final AtomicInteger pendingUserOps = new AtomicInteger(0);

    private final Set<Integer> selectedUsers = new HashSet<>();
    private final Set<String> customPackages = new HashSet<>();
    private final List<Integer> knownSlotIds = new ArrayList<>();
    private final Map<Integer, SlotViews> slotViewMap = new HashMap<>();

    private JSONObject lastState;
    private String lastHistoryText = "No activity history yet.";
    private int activeTab = 0;
    private int settingsSubTab = 0;
    private TextView remoteHeaderBadge;

    // Live engine state
    private boolean overlayActive = false;
    private boolean autoDockEnabled = false;
    private boolean watchdogActive = false;
    private int currentOverlayPreset = Protocol.OVERLAY_MEDIUM;
    private int currentTrimSeconds = 0;
    private int currentAfkMinutes = 0;
    private int currentAfkMode = Protocol.AFK_MODE_JUMP;
    private int currentWebhookMinutes = 0;
    private int currentFpsCap = 120;

    // Dirty-check markers (prevent redundant GradientDrawable allocations on polls)
    private int renderedOverlayPreset = -1;
    private int renderedOverlayActive = -1;
    private int renderedAutoDock = -1;
    private int renderedTrimSeconds = -1;
    private int renderedAfkMinutes = -1;
    private int renderedAfkMode = -1;
    private int renderedWebhookMinutes = -1;
    private int renderedFpsCap = -1;
    private int renderedWatchdogActive = -1;
    private int renderedSelectedCount = -1;
    private String renderedStatusPill = "";
    private String renderedSlotsCounter = "";
    private String renderedWebhookStatus = "";

    private String pendingNotifAction = null;

    // Views
    private LinearLayout rootFrame, sideRail;
    private ScrollView contentScroll;
    private LinearLayout page;
    private TextView statusPill;
    private TextView metricActiveVal;
    private TextView metricRamVal;
    private TextView metricRamSub;
    private TextView metricFpsVal;
    private TextView metricTempVal;
    private TextView metricTempSub;
    private LinearLayout connectBanner;
    private TextView connectMessage;

    private final Button[] tabButtons = new Button[TAB_COUNT];
    private final LinearLayout[] tabContainers = new LinearLayout[TAB_COUNT];

    private Button btnHideAll;
    private Button btnMiniMonitor;
    private Button btnAutoDock;
    private final Button[] overlayPresetButtons = new Button[Protocol.OVERLAY_LABELS.length];

    private EditText joinInput;
    private Button btnBatchLaunch;
    private TextView watchdogStatus;
    private Button btnWatchdogToggle;

    private TextView slotsCounter;
    private Button btnAddSlot;
    private LinearLayout slotsContainer;

    private final Button[] afkIntervalButtons = new Button[AFK_INTERVALS.length];
    private final Button[] afkModeButtons = new Button[2];

    private EditText webhookInput;
    private final Button[] webhookIntervalButtons = new Button[WEBHOOK_INTERVALS.length];
    private TextView webhookStatusText;

    private final Button[] fpsButtons = new Button[FPS_OPTIONS.length];
    private EditText fpsInput;
    private EditText trimInput;
    private final Button[] trimButtons = new Button[TRIM_INTERVALS.length];
    private HoldButton holdStopAll;

    private static final class SlotViews {
        LinearLayout card;
        CheckBox check;
        TextView alias;
        TextView userTag;
        TextView ram;
        View dot;
        TextView status;
        TextView lastTrim;
        Button btnShow;
        Button btnHide;
        Button btnTrim;
        Button btnStop;

        String lastAlias = "";
        String lastRam = "";
        String lastStatus = "";
        String lastTrimText = "";
        String lastShowText = "";
        String lastHideText = "";
        int lastDotColor = 0;
        int lastStatusColor = 0;
    }

    private final Runnable pollTask = new Runnable() {
        @Override
        public void run() {
            if (!isResumedNow) return;
            if (remote != null && remote.isBinderAlive()
                    && pendingUserOps.get() == 0
                    && !pollInFlight.get()) {
                invoke(Protocol.OP_STATUS, 0, "", true);
            }
            handler.postDelayed(this, POLL_INTERVAL_MS);
        }
    };

    private final ServiceConnection serviceConn = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            if (isDestroyed()) return;
            remote = binder;
            RemoteBridge.setEngineBinder(binder);
            bindQueue();
            binding = false;
            updateConnectBanner(false, "");
            if (pendingNotifAction != null) {
                executePendingNotifAction();
            } else {
                invoke(Protocol.OP_RESTORE_CONFIG, 0, buildSavedConfigJson(), false);
            }
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            remote = null;
            RemoteBridge.setEngineBinder(null);
            binding = false;
            setStatusPill(I18n.tr("Disconnected · tap Connect", "Terputus · ketuk Hubungkan"));
            updateConnectBanner(true, I18n.tr(
                    "Shizuku service disconnected. Tap Connect to reconnect.",
                    "Layanan Shizuku terputus. Ketuk Hubungkan untuk menyambung ulang."));
        }
    };

    private final Shizuku.OnBinderReceivedListener binderReady = new Shizuku.OnBinderReceivedListener() {
        @Override
        public void onBinderReceived() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    connect(false);
                }
            });
        }
    };

    private final Shizuku.OnRequestPermissionResultListener permResult =
            new Shizuku.OnRequestPermissionResultListener() {
                @Override
                public void onRequestPermissionResult(int requestCode, int grantResult) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (grantResult == 0) {
                                connect(false);
                            } else {
                                updateConnectBanner(true, I18n.tr(
                                        "Allow IdleDeck in the Shizuku app first.",
                                        "Izinkan IdleDeck di aplikasi Shizuku terlebih dahulu."));
                            }
                        }
                    });
                }
            };

    private int dp(int n) {
        return Math.round(n * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable roundedBox(int fill, int stroke, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(radiusDp));
        if (stroke != 0) {
            g.setStroke(Math.max(1, dp(1)), stroke);
        }
        return g;
    }

    private void resetRenderCaches() {
        renderedOverlayPreset = -1;
        renderedOverlayActive = -1;
        renderedAutoDock = -1;
        renderedTrimSeconds = -1;
        renderedAfkMinutes = -1;
        renderedAfkMode = -1;
        renderedWebhookMinutes = -1;
        renderedFpsCap = -1;
        renderedWatchdogActive = -1;
        renderedSelectedCount = -1;
        renderedStatusPill = "";
        renderedSlotsCounter = "";
        renderedWebhookStatus = "";
    }

    private void setStatusPill(String text) {
        if (statusPill != null && !text.equals(renderedStatusPill)) {
            renderedStatusPill = text;
            statusPill.setText(text);
        }
    }

    private final RemoteBridge.StatusListener remoteStatusListener = new RemoteBridge.StatusListener() {
        @Override
        public void onRemoteStatusChanged() {
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                refreshRemoteHeaderBadge();
                if (activeTab == SETTINGS && settingsSubTab == 0) {
                    refreshSettingsTab();
                }
            });
        }
    };

    private final RemoteBridge.UiHooks remoteUiHooks = new RemoteBridge.UiHooks() {
        @Override
        public void onRemoteStateRefreshed(final JSONObject rawState) {
            runOnUiThread(() -> {
                if (isDestroyed() || rawState == null) return;
                lastState = rawState;
                renderState(rawState);
            });
        }

        @Override
        public void onRemoteJoinAll() {
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                startJoinAll();
            });
        }

        @Override
        public void onRemoteGuardChanged() {
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                paintGuard();
            });
        }

        @Override
        public void onRemoteReconnectChanged() {
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                if (lastState != null) buildGrid(lastState.optJSONArray("slots") != null ? lastState.optJSONArray("slots") : new JSONArray());
            });
        }

        @Override
        public void onRemoteAliasChanged(final int slotId, final String alias) {
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                SlotViews sv = slotViewMap.get(slotId);
                Tile t = tiles.get(slotId);
                String fallback = "Slot " + slotId;
                String label = getSlotAlias(slotId, fallback);
                if (sv != null) {
                    sv.lastAlias = label;
                    sv.alias.setText(label);
                }
                if (t != null && t.title != null) {
                    t.title.setText(label);
                    if (focusedTile == t && viewerName != null) viewerName.setText(label);
                }
            });
        }

        @Override
        public void onRemoteFitAll(final boolean start) {
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                if (queueRemote == null) bindQueue();
                queueRequest(start ? FitQueue.START : FitQueue.CANCEL);
            });
        }

        @Override
        public byte[] captureLiveTileJpeg(final int slotId, final int maxWidth, final int quality, final int[] outDims) {
            if (!isResumedNow || activeTab != GRID || isDestroyed()) return null;
            final Tile t = tiles.get(slotId);
            if (t == null || !t.virtual || t.image == null || !t.image.isAvailable()) return null;
            final android.graphics.Bitmap[] holder = new android.graphics.Bitmap[1];
            final java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(1);
            runOnUiThread(() -> {
                try {
                    if (!isDestroyed() && t.image != null && t.image.isAvailable()) {
                        holder[0] = t.image.captureCroppedBitmap(maxWidth);
                    }
                } catch (Throwable ignored) {
                } finally {
                    latch.countDown();
                }
            });
            try {
                latch.await(60, java.util.concurrent.TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            android.graphics.Bitmap bmp = holder[0];
            if (bmp == null) return null;
            try {
                int w = bmp.getWidth();
                int h = bmp.getHeight();
                if (outDims != null && outDims.length >= 2) {
                    outDims[0] = w;
                    outDims[1] = h;
                }
                int q = Math.max(40, Math.min(96, quality <= 0 ? 78 : quality));
                java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream(32768);
                bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, q, out);
                return out.toByteArray();
            } finally {
                bmp.recycle();
            }
        }
    };

    private void refreshRemoteHeaderBadge() {
        if (remoteHeaderBadge == null) return;
        boolean running = RemoteBridge.isServerRunning();
        if (!running) {
            remoteHeaderBadge.setVisibility(View.GONE);
            return;
        }
        int clients = RemoteBridge.getConnectedClients();
        int port = RemoteBridge.getPort(this);
        remoteHeaderBadge.setVisibility(View.VISIBLE);
        remoteHeaderBadge.setText(clients > 0
                ? ("● :" + port + " (" + clients + ")")
                : ("● :" + port));
        remoteHeaderBadge.setTextColor(theme.success);
        remoteHeaderBadge.setBackground(roundedBox(theme.successBg, theme.successBorder, 6));
    }

    private void refreshSettingsTab() {
        if (tabContainers[SETTINGS] == null) return;
        SettingsView.build(this, tabContainers[SETTINGS], theme, settingsSubTab, new SettingsView.Callbacks() {
            @Override
            public void onSelectSubTab(int subTab) {
                settingsSubTab = subTab;
                refreshSettingsTab();
            }

            @Override
            public void onSelectTheme(ThemePalette palette) {
                theme = palette;
                prefs.edit().putString(KEY_THEME, theme.id).apply();
                buildUi();
            }

            @Override
            public void onSelectLanguage(String langCode) {
                I18n.set(prefs, langCode);
                buildUi();
            }

            @Override
            public void onOpenSetupGuide() {
                setupExpanded = true;
                selectTab(0);
            }

            @Override
            public void onOpenHistory() {
                showHistoryDialog();
            }

            @Override
            public void onRemoteToggled(boolean running) {
                handler.postDelayed(() -> {
                    refreshRemoteHeaderBadge();
                    if (activeTab == SETTINGS && settingsSubTab == 0) refreshSettingsTab();
                }, 260);
            }

            @Override
            public void onSwitchToRemoteMode() {
                switchAppMode(MODE_REMOTE);
            }
        });
    }

    private void switchAppMode(String nextMode) {
        if (nextMode.equals(appMode)) return;
        appMode = nextMode;
        prefs.edit().putString(KEY_APP_MODE, appMode).apply();
        if (MODE_REMOTE.equals(appMode)) {
            handler.removeCallbacks(pollTask);
            handler.removeCallbacks(guardTick);
            handler.removeCallbacks(reconnectCheck);
            handler.removeCallbacks(batchCheck);
            stopPreview();
            closeViewer();
            buildRemoteModeUi();
        } else {
            if (remoteModeView != null) {
                remoteModeView.destroy();
                remoteModeView = null;
            }
            buildUi();
            connect(false);
            reschedulePoll();
        }
    }

    private void buildModePickerUi() {
        applySystemBars();
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.setBackgroundColor(theme.surface);

        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setGravity(Gravity.CENTER_VERTICAL);
        wrap.setPadding(dp(22), dp(28), dp(22), dp(24));
        sv.addView(wrap, new ScrollView.LayoutParams(-1, -2));

        TextView brand = new TextView(this);
        brand.setText("IdleDeck");
        brand.setTextSize(26);
        brand.setTypeface(Typeface.DEFAULT_BOLD);
        brand.setTextColor(theme.textPrimary);
        brand.setGravity(Gravity.CENTER);
        wrap.addView(brand);

        TextView sub = makeMutedNote(wrap,
                I18n.tr("Choose how this Android device will be used. You can switch modes anytime in Settings.",
                        "Pilih peran HP Android ini. Kamu bisa pindah mode kapan saja di Setelan."), 6);
        sub.setGravity(Gravity.CENTER);

        // Card 1: Server Mode (AFK Host)
        LinearLayout srvCard = makeCard(wrap);
        makeSectionTitle(srvCard, I18n.tr("1. Server Mode (AFK Phone Host)", "1. Mode Server (HP AFK Utama)"));
        makeMutedNote(srvCard, I18n.tr(
                "Runs multi-instance Roblox + Shizuku on this phone 24/7 with Live Grid, Auto Trim, Auto-Recovery, and Remote Server (:8765) so Desktop or another phone can control it.",
                "Menjalankan multi-Roblox + Shizuku di HP ini 24/7 dengan Live Grid, Auto Trim, Auto-Recovery, dan Server Remote (:8765) agar bisa dikontrol dari Laptop atau HP lain."), 6);
        LinearLayout r1 = makeRow(srvCard, 12);
        makeActionButton(r1, I18n.tr("Start in Server Mode", "Masuk Mode Server"),
                theme.accent, theme.accentText, 0, 44, () -> switchAppMode(MODE_SERVER));

        // Card 2: Remote Mode (Controller)
        LinearLayout remCard = makeCard(wrap);
        makeSectionTitle(remCard, I18n.tr("2. Remote Mode (Android Controller)", "2. Mode Remote (Kontroler dari HP)"));
        makeMutedNote(remCard, I18n.tr(
                "Control your AFK Server phone remotely over Tailscale or Wi-Fi — identical to IdleDeck Desktop (Live Grid, Phone Screen, Inventory & Gems) without needing a laptop or Shizuku.",
                "Kontrol HP Server AFK jarak jauh lewat Tailscale atau Wi-Fi — seperti IdleDeck Desktop (Live Grid, Layar HP, Inventaris & Gems) tanpa butuh laptop atau Shizuku."), 6);
        LinearLayout r2 = makeRow(remCard, 12);
        makeActionButton(r2, I18n.tr("Start in Remote Mode", "Masuk Mode Remote"),
                theme.cardAlt, theme.textPrimary, theme.border, 44, () -> switchAppMode(MODE_REMOTE));

        TextView copy = new TextView(this);
        copy.setText("© pannpanns");
        copy.setTextSize(10);
        copy.setTextColor(theme.textMuted);
        copy.setAlpha(0.7f);
        copy.setGravity(Gravity.CENTER);
        copy.setPadding(0, dp(22), 0, 0);
        wrap.addView(copy);

        setContentView(sv);
    }

    private void buildRemoteModeUi() {
        applySystemBars();
        if (remoteModeView == null) {
            remoteModeView = new RemoteModeView(this, prefs, theme, new RemoteModeView.HostCallbacks() {
                @Override
                public void onSwitchToServerMode() {
                    switchAppMode(MODE_SERVER);
                }

                @Override
                public void onSelectTheme(ThemePalette palette) {
                    theme = palette;
                    prefs.edit().putString(KEY_THEME, theme.id).apply();
                    buildRemoteModeUi();
                }

                @Override
                public void onSelectLanguage(String langCode) {
                    I18n.set(prefs, langCode);
                    buildRemoteModeUi();
                }
            });
        }
        setContentView(remoteModeView.build(theme));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        I18n.load(prefs);
        if (!prefs.getBoolean("ui_v3_modern_black", false)) {
            prefs.edit().putString(KEY_THEME, ThemePalette.MODERN_BLACK.id).putBoolean("ui_v3_modern_black", true).apply();
        }
        theme = ThemePalette.byId(prefs.getString(KEY_THEME, ThemePalette.MODERN_BLACK.id));
        loadSelectedUsers();
        loadCustomPackages();
        inspectApps();
        setupExpanded = savedInstanceState != null && savedInstanceState.getBoolean("setupExpanded");
        if (savedInstanceState != null) {
            activeTab = savedInstanceState.getInt("tab", 0);
            settingsSubTab = savedInstanceState.getInt("settingsSubTab", 0);
        } else if (getIntent().getBooleanExtra("liveGrid", false)) {
            activeTab = GRID;
        }
        appMode = prefs.getString(KEY_APP_MODE, "");
        if (getIntent().getBooleanExtra("liveGrid", false)) {
            appMode = MODE_SERVER;
            prefs.edit().putString(KEY_APP_MODE, MODE_SERVER).apply();
        }
        if (MODE_REMOTE.equals(appMode)) {
            buildRemoteModeUi();
        } else if (MODE_SERVER.equals(appMode)) {
            buildUi();
        } else {
            buildModePickerUi();
        }
        handleIntentAction(getIntent());

        RemoteBridge.setUiHooks(remoteUiHooks);
        RemoteBridge.addStatusListener(remoteStatusListener);
        if (MODE_SERVER.equals(appMode) && RemoteBridge.isRemoteEnabled(this) && !RemoteBridge.isServerRunning()) {
            RemoteHostService.startService(this);
        }

        Shizuku.addRequestPermissionResultListener(permResult);
        Shizuku.addBinderReceivedListenerSticky(binderReady);
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("tab", activeTab);
        out.putInt("settingsSubTab", settingsSubTab);
        out.putBoolean("setupExpanded", setupExpanded);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntentAction(intent);
    }

    private void handleIntentAction(Intent intent) {
        if (intent == null) return;
        if (intent.getBooleanExtra("liveGrid", false) && activeTab != GRID) selectTab(GRID);
        String act = intent.getStringExtra(AfkNotification.EXTRA_ACTION);
        if (act == null || act.isEmpty() || !AfkNotification.authorized(this, intent)) return;
        intent.removeExtra(AfkNotification.EXTRA_ACTION);
        pendingNotifAction = act;
        if (remote != null && remote.isBinderAlive()) {
            executePendingNotifAction();
        } else {
            connect(false);
        }
    }

    private void executePendingNotifAction() {
        String act = pendingNotifAction;
        pendingNotifAction = null;
        if (AfkNotification.ACTION_STOP_AFK.equals(act)) {
            AfkNotification.cancel(this);
            Toast.makeText(this, "Menghentikan AFK & mengembalikan 120 Hz...", Toast.LENGTH_SHORT).show();
            invoke(Protocol.OP_FINISH_AFK, 0, "", false);
        } else if (AfkNotification.ACTION_ALL_MINI.equals(act)) {
            Toast.makeText(this, "Menyusun semua akun ke Mini Monitor...", Toast.LENGTH_SHORT).show();
            invoke(Protocol.OP_HIDE_ALL, 0, "", false);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        isResumedNow = true;
        if (!MODE_SERVER.equals(appMode)) return;
        handler.postDelayed(reconnectCheck, 2000); handler.removeCallbacks(guardTick);handler.postDelayed(guardTick,2300);
        inspectApps();
        renderSetup();
        if (storeVisit && remote != null && remote.isBinderAlive()) {
            invoke(Protocol.OP_STATUS, 1, "", false);
        }
        storeVisit = false;
        if (queueRemote != null) handler.post(batchCheck);
        startPreview();
        if (remote != null && remote.isBinderAlive() && autoDockEnabled) {
            invoke(Protocol.OP_AUTO_DOCK_NOW, 0, "", true);
        } else {
            connect(false);
        }
        reschedulePoll();
    }

    @Override
    protected void onPause() {
        isResumedNow = false;
        handler.removeCallbacks(guardTick); handler.removeCallbacks(reconnectCheck); reconnectQueue.reset();
        handler.removeCallbacks(batchCheck);
        stopPreview();
        handler.removeCallbacks(pollTask);
        if (dialogFrame != null) {
            try { dialogFrame.recycle(); } catch (Throwable ignored) {}
            dialogFrame = null;
        }
        super.onPause();
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_UI_HIDDEN) {
            stopPreview();
            if (dialogFrame != null) {
                try { dialogFrame.recycle(); } catch (Throwable ignored) {}
                dialogFrame = null;
            }
        }
    }

    @Override
    protected void onDestroy() {
        if (remoteModeView != null) {
            remoteModeView.destroy();
            remoteModeView = null;
        }
        RemoteBridge.removeStatusListener(remoteStatusListener);
        RemoteBridge.setUiHooks(null);
        handler.removeCallbacks(pollTask);
        handler.removeCallbacks(batchCheck);
        Shizuku.removeBinderReceivedListener(binderReady);
        Shizuku.removeRequestPermissionResultListener(permResult);
        if (queueArgs != null) {
            try { Shizuku.unbindUserService(queueArgs, queueConn, false); } catch (Throwable ignored) {}
        }
        if (serviceArgs != null) {
            try { Shizuku.unbindUserService(serviceArgs, serviceConn, false); } catch (Throwable ignored) {}
        }
        stopPreview();
        closeViewer();
        previewWorker.shutdown();
        touchWorker.shutdown();
        ipcExecutor.shutdownNow();
        super.onDestroy();
    }

    private void reschedulePoll() {
        handler.removeCallbacks(pollTask);
        if (isResumedNow) {
            handler.postDelayed(pollTask, POLL_INTERVAL_MS);
        }
    }

    private void loadSelectedUsers() {
        selectedUsers.clear();
        String saved = prefs.getString(KEY_SELECTED, "");
        if (saved != null && !saved.trim().isEmpty()) {
            for (String p : saved.split(",")) {
                String t = p.trim();
                if (t.matches("\\d+")) {
                    selectedUsers.add(Integer.parseInt(t));
                }
            }
        }
    }

    private void saveSelectedUsers() {
        StringBuilder sb = new StringBuilder();
        for (int uid : selectedUsers) {
            if (sb.length() > 0) sb.append(',');
            sb.append(uid);
        }
        prefs.edit().putString(KEY_SELECTED, sb.toString()).apply();
    }

    private void loadCustomPackages() {
        customPackages.clear();
        String saved = prefs.getString(KEY_CUSTOM_PKGS, "[]");
        try {
            JSONArray arr = new JSONArray(saved);
            for (int i = 0; i < arr.length(); i++) {
                String p = arr.optString(i, "").trim();
                if (!p.isEmpty()) customPackages.add(p);
            }
        } catch (Exception ignored) {}
        // One-time cloner lock: Utama + BlackBox64 10-Pack (blackboxa64..blackboxj64)
        // Replaces MIUI XSpace, Multiverse, Multi Parallel, and black-screen NewBlackbox with uniform BlackBox64 clones.
        if (!prefs.getBoolean("locked_bb64_10pack_v6", false)) {
            customPackages.remove(MP);
            customPackages.remove(MULTI);
            customPackages.remove("top.niunaijun.blackboxa");
            for (String bp : BB64_PACK) customPackages.add(bp);
            prefs.edit()
                    .putString(KEY_CUSTOM_PKGS, customPackagesJsonArray().toString())
                    .putBoolean("locked_bb64_10pack_v6", true)
                    .apply();
        }
    }

    private void saveCustomPackages() {
        prefs.edit().putString(KEY_CUSTOM_PKGS, customPackagesJsonArray().toString()).apply();
    }

    private JSONArray customPackagesJsonArray() {
        JSONArray arr = new JSONArray();
        for (String p : customPackages) arr.put(p);
        return arr;
    }

    private String baseSlotLabel(String defaultName) {
        if (defaultName == null) return "Slot";
        String clean = defaultName.trim();
        if (clean.endsWith(")") && clean.contains(" (")) {
            clean = clean.replace(" (", " ").replace(")", "").trim();
        }
        return clean.isEmpty() ? "Slot" : clean;
    }

    private String formatSlotAlias(String defaultName, String rawInput, boolean keepSlotPrefix) {
        String trimmed = rawInput == null ? "" : rawInput.trim();
        if (trimmed.isEmpty()) return "";
        if (!keepSlotPrefix) return trimmed;
        String base = baseSlotLabel(defaultName);
        String low = trimmed.toLowerCase(Locale.US);
        if (trimmed.contains("(")
                || low.startsWith(base.toLowerCase(Locale.US))
                || (defaultName != null && low.startsWith(defaultName.trim().toLowerCase(Locale.US)))) {
            return trimmed;
        }
        return base + " (" + trimmed + ")";
    }

    private boolean isPrefixedAlias(String defaultName, String savedAlias) {
        if (savedAlias == null || savedAlias.trim().isEmpty()) return true;
        String trimmed = savedAlias.trim();
        if (trimmed.equals(defaultName)) return true;
        String base = baseSlotLabel(defaultName);
        return trimmed.startsWith(base + " (") && trimmed.endsWith(")");
    }

    private String extractAccountInput(String defaultName, String savedAlias) {
        if (savedAlias == null || savedAlias.trim().isEmpty()) return "";
        String trimmed = savedAlias.trim();
        if (trimmed.equals(defaultName)) return "";
        String base = baseSlotLabel(defaultName);
        String prefix = base + " (";
        if (trimmed.startsWith(prefix) && trimmed.endsWith(")")) {
            return trimmed.substring(prefix.length(), trimmed.length() - 1).trim();
        }
        return trimmed;
    }

    private void applyAndSyncAlias(int userId, String defaultName, String formattedAlias) {
        setSlotAlias(userId, formattedAlias);
        String finalLabel = getSlotAlias(userId, defaultName);
        SlotViews sv = slotViewMap.get(userId);
        if (sv != null) {
            sv.lastAlias = finalLabel;
            sv.alias.setText(finalLabel);
        }
        Tile t = tiles.get(userId);
        if (t != null && t.title != null) {
            t.title.setText(finalLabel);
            if (focusedTile == t && viewerName != null) {
                viewerName.setText(finalLabel);
            }
        }
        if (remote != null && remote.isBinderAlive()) {
            try {
                JSONObject aliases = new JSONObject();
                aliases.put(String.valueOf(userId), formattedAlias == null ? "" : formattedAlias.trim());
                JSONObject payload = new JSONObject();
                payload.put("aliases", aliases);
                invoke(Protocol.OP_SET_ALIASES, userId, payload.toString(), true);
            } catch (Exception ignored) {}
        }
    }

    private String getSlotAlias(int userId, String defaultName) {
        String custom = prefs.getString(KEY_ALIAS_PREFIX + userId, "");
        if (custom != null && !custom.trim().isEmpty()) {
            return custom.trim();
        }
        return defaultName;
    }

    private void setSlotAlias(int userId, String alias) {
        prefs.edit().putString(KEY_ALIAS_PREFIX + userId, alias == null ? "" : alias.trim()).apply();
    }

    private JSONObject buildAliasesJson() {
        JSONObject obj = new JSONObject();
        for (int uid : knownSlotIds) {
            String custom = prefs.getString(KEY_ALIAS_PREFIX + uid, "");
            if (custom != null && !custom.trim().isEmpty()) {
                try {
                    obj.put(String.valueOf(uid), custom.trim());
                } catch (Exception ignored) {}
            }
        }
        return obj;
    }

    private void applySystemBars() {
        Window w = getWindow();
        android.view.WindowManager.LayoutParams attrs = w.getAttributes();
        attrs.layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        w.setAttributes(attrs);
        w.setStatusBarColor(theme.surface);
        w.setNavigationBarColor(theme.surface);
        View decor = w.getDecorView();
        int flags = decor.getSystemUiVisibility();
        if (theme.isLight) {
            flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        } else {
            flags &= ~(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }
        decor.setSystemUiVisibility(flags);
    }

    private void buildUi() {
        applySystemBars();
        resetRenderCaches();

        rootFrame = new LinearLayout(this);
        boolean rail=getResources().getConfiguration().screenWidthDp>=820 && getResources().getConfiguration().orientation==2;
        rootFrame.setOrientation(rail?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        rootFrame.setOnApplyWindowInsetsListener((v, insets) -> {
            android.view.DisplayCutout cut = insets.getDisplayCutout();
            if (android.os.Build.VERSION.SDK_INT >= 35) {
                android.graphics.Insets safe = insets.getInsets(android.view.WindowInsets.Type.systemBars()
                        | android.view.WindowInsets.Type.displayCutout());
                v.setPadding(safe.left, safe.top, safe.right, safe.bottom);
            } else v.setPadding(cut == null ? 0 : cut.getSafeInsetLeft(), 0, cut == null ? 0 : cut.getSafeInsetRight(), 0);
            return insets;
        });
        rootFrame.setBackgroundColor(theme.surface);
        rootFrame.setFocusableInTouchMode(true);
        rootFrame.requestFocus();

        // Fixed top chrome (Header + 3-Tab Switcher)
        LinearLayout topChrome = new LinearLayout(this);
        topChrome.setOrientation(LinearLayout.VERTICAL);
        int hPad = dp(16);
        topChrome.setPadding(hPad, dp(12), hPad, dp(8));
        LinearLayout body=rootFrame;
        if(rail){
            body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);
            sideRail=new LinearLayout(this);sideRail.setOrientation(LinearLayout.VERTICAL);
            sideRail.setBackground(roundedBox(theme.card, theme.border, 16));
            sideRail.setPadding(dp(9),dp(14),dp(9),dp(8));
            rootFrame.addView(sideRail,new LinearLayout.LayoutParams(dp(143),-1));
            rootFrame.addView(body,new LinearLayout.LayoutParams(0,-1,1));
            TextView brand=makeSectionTitle(sideRail,"IdleDeck");
            brand.setTextSize(20);brand.setTextColor(theme.textPrimary);brand.setLetterSpacing(0.03f);
            String vName = RemoteBridge.appVersionName(this);
            TextView sub=makeMutedNote(sideRail,"ANDROID · v"+vName,3);sub.setTextColor(theme.textMuted);sub.setTextSize(10);sub.setLetterSpacing(0.08f);
        }else sideRail=null;
        body.addView(topChrome, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        buildHeader(topChrome);
        gridMetricsHost = topChrome;
        buildMetricsStrip(topChrome);
        buildTabBar(topChrome);

        // Scrollable tab content area
        contentScroll = new ScrollView(this);
        contentScroll.setFillViewport(true);
        contentScroll.addOnLayoutChangeListener((v,l,y,r,b,ol,oy,or,ob) -> {
            if (b-y != ob-oy && board != null) board.post(board::requestLayout);
        });
        body.addView(contentScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(hPad, dp(4), hPad, dp(24));
        contentScroll.addView(page, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));

        buildConnectBanner(page);

        // Create tab containers
        for (int i = 0; i < TAB_COUNT; i++) {
            tabContainers[i] = new LinearLayout(this);
            tabContainers[i].setOrientation(LinearLayout.VERTICAL);
            page.addView(tabContainers[i], new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        }

        // Tab 0: Slots
        setupCard = makeCard(tabContainers[0]);
        setupFingerprint = "";
        renderSetup();
        buildSlotsSection(tabContainers[0]);
        makeMutedNote(tabContainers[0],
                I18n.tr("Tap an account name on any slot card to rename it. Use the Grid tab for Fit All, Join All, and Stop All.",
                        "Ketuk nama akun pada kartu slot untuk mengubah alias. Gunakan tab Grid untuk Fit All, Join All, & Stop Semua."),
                8);

        // Tab 1: Automation
        buildAntiAfkCard(tabContainers[1]);
        buildWebhookCard(tabContainers[1]);

        // Tab 2: Performance
        buildPerformanceCard(tabContainers[2]);

        // Tab 4: Settings (Remote | Theme | General)
        refreshSettingsTab();

        // Subtle small copyright footer on Server Mode page
        TextView pageCopy = new TextView(this);
        pageCopy.setText("© pannpanns");
        pageCopy.setTextSize(10);
        pageCopy.setTextColor(theme.textMuted);
        pageCopy.setAlpha(0.68f);
        pageCopy.setGravity(Gravity.CENTER);
        pageCopy.setPadding(0, dp(14), 0, dp(4));
        page.addView(pageCopy, new LinearLayout.LayoutParams(-1, -2));

        selectTab(activeTab);
        setContentView(rootFrame);

        if (lastState != null) {
            knownSlotIds.clear();
            slotViewMap.clear();
            renderState(lastState);
        }
    }

    private void selectTab(int index) {
        if (activeTab != index) {
            if (activeTab == GRID && batchRunning()) queueRequest(FitQueue.CANCEL);
            closeViewer();
            stopPreview();
        }
        page.setPadding(dp(12), 0, dp(12), index == GRID ? 0 : dp(24));
        activeTab = index;
        if (connectBanner != null) connectBanner.setVisibility(index != 0 && connectionIssue ? View.VISIBLE : View.GONE);
        if (index == 0) renderSetup();
        if (index == SETTINGS) refreshSettingsTab();
        if (getResources().getConfiguration().orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE) {
            for (int i = 0; i < gridMetricsHost.getChildCount() - (sideRail==null?1:0); i++)
                gridMetricsHost.getChildAt(i).setVisibility(index == GRID ? View.GONE : View.VISIBLE);
        }
        startPreview();
        for (int i = 0; i < TAB_COUNT; i++) {
            boolean active = (i == index);
            tabContainers[i].setVisibility(active ? View.VISIBLE : View.GONE);
            tabButtons[i].setBackground(roundedBox(
                    active ? (sideRail==null ? theme.accent : theme.cardAlt) : 0x00000000,
                    active && sideRail!=null ? (theme.isLight ? theme.border : 0xFF3F3F46) : 0, 10));
            tabButtons[i].setTextColor(sideRail!=null ? (active ? theme.textPrimary : theme.textMuted) : (active ? theme.accentText : theme.textMuted));
        }
        if (contentScroll != null) {
            contentScroll.scrollTo(0, 0);
        }
        updateKeepScreenOn();
    }

    private LinearLayout makeCard(LinearLayout parent) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(roundedBox(theme.card, theme.border, 16));
        int p = dp(15);
        card.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(12);
        parent.addView(card, lp);
        return card;
    }

    private TextView makeSectionTitle(LinearLayout parent, String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(15);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(theme.textPrimary);
        parent.addView(tv);
        return tv;
    }

    private TextView makeMutedNote(LinearLayout parent, String text, int topMarginDp) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(12);
        tv.setTextColor(theme.textMuted);
        tv.setLineSpacing(0f, 1.15f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(topMarginDp);
        parent.addView(tv, lp);
        return tv;
    }

    private LinearLayout makeRow(LinearLayout parent, int topMarginDp) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(topMarginDp);
        parent.addView(row, lp);
        return row;
    }

    private void flashTap(final View v) {
        v.setAlpha(0.62f);
        v.postDelayed(new Runnable() {
            @Override
            public void run() {
                v.setAlpha(1f);
            }
        }, 120);
    }

    private Button makeActionButton(
            LinearLayout row, String label, int bgColor, int textColor, int borderColor,
            int heightDp, final Runnable action) {
        final Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(13);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(textColor);
        b.setPadding(dp(6), 0, dp(6), 0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setStateListAnimator(null);
        b.setBackground(roundedBox(bgColor, borderColor, 10));
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                flashTap(v);
                action.run();
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(heightDp), 1f);
        if (row.getChildCount() > 0) {
            lp.leftMargin = dp(8);
        }
        row.addView(b, lp);
        return b;
    }

    private void buildHeader(LinearLayout parent) {
        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        parent.addView(topRow);

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        topRow.addView(titleCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout brandRow = new LinearLayout(this);
        brandRow.setOrientation(LinearLayout.HORIZONTAL);
        brandRow.setGravity(Gravity.CENTER_VERTICAL);
        titleCol.addView(brandRow);

        android.widget.ImageView logoImg = new android.widget.ImageView(this);
        logoImg.setImageResource(getApplicationInfo().icon);
        logoImg.setBackground(roundedBox(theme.cardAlt, theme.border, 8));
        logoImg.setClipToOutline(true);
        LinearLayout.LayoutParams logoLp = new LinearLayout.LayoutParams(dp(28), dp(28));
        logoLp.rightMargin = dp(8);
        brandRow.addView(logoImg, logoLp);

        TextView brand = new TextView(this);
        brand.setText("IdleDeck");
        brand.setTextSize(20);
        brand.setTypeface(Typeface.DEFAULT_BOLD);
        brand.setTextColor(theme.textPrimary);
        brandRow.addView(brand);

        TextView ver = new TextView(this);
        ver.setText("v" + RemoteBridge.appVersionName(this));
        ver.setTextSize(10.5f);
        ver.setTypeface(Typeface.DEFAULT_BOLD);
        ver.setTextColor(theme.textMuted);
        ver.setBackground(roundedBox(theme.cardAlt, theme.border, 6));
        ver.setPadding(dp(7), dp(2), dp(7), dp(2));
        LinearLayout.LayoutParams verLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        verLp.leftMargin = dp(8);
        brandRow.addView(ver, verLp);

        remoteHeaderBadge = new TextView(this);
        remoteHeaderBadge.setTextSize(10.5f);
        remoteHeaderBadge.setTypeface(Typeface.DEFAULT_BOLD);
        remoteHeaderBadge.setPadding(dp(7), dp(2), dp(7), dp(2));
        LinearLayout.LayoutParams remLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        remLp.leftMargin = dp(6);
        remoteHeaderBadge.setOnClickListener(v -> {
            settingsSubTab = 0;
            selectTab(SETTINGS);
        });
        brandRow.addView(remoteHeaderBadge, remLp);
        refreshRemoteHeaderBadge();

        statusPill = new TextView(this);
        statusPill.setText(I18n.tr("Connecting to Shizuku...", "Menghubungkan ke Shizuku..."));
        statusPill.setTextSize(12);
        statusPill.setTextColor(theme.textMuted);
        statusPill.setPadding(0, dp(3), 0, 0);
        titleCol.addView(statusPill);

        Button btnRemoteSwitch = new Button(this);
        btnRemoteSwitch.setText(I18n.tr("Remote", "Remote"));
        btnRemoteSwitch.setAllCaps(false);
        btnRemoteSwitch.setTextSize(11.5f);
        btnRemoteSwitch.setTypeface(Typeface.DEFAULT_BOLD);
        btnRemoteSwitch.setTextColor(theme.textPrimary);
        btnRemoteSwitch.setStateListAnimator(null);
        btnRemoteSwitch.setBackground(roundedBox(theme.cardAlt, theme.border, 10));
        btnRemoteSwitch.setPadding(dp(10), 0, dp(10), 0);
        btnRemoteSwitch.setMinWidth(0);
        btnRemoteSwitch.setMinimumWidth(0);
        btnRemoteSwitch.setOnClickListener(v -> {
            flashTap(v);
            switchAppMode(MODE_REMOTE);
        });
        LinearLayout.LayoutParams rsLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(34));
        rsLp.leftMargin = dp(6);
        topRow.addView(btnRemoteSwitch, rsLp);

        Button btnRefresh = new Button(this);
        btnRefresh.setText(I18n.tr("Refresh", "Segarkan"));
        btnRefresh.setAllCaps(false);
        btnRefresh.setTextSize(12);
        btnRefresh.setTypeface(Typeface.DEFAULT_BOLD);
        btnRefresh.setTextColor(theme.accentText);
        btnRefresh.setStateListAnimator(null);
        btnRefresh.setBackground(roundedBox(theme.accent, 0, 10));
        btnRefresh.setPadding(dp(12), 0, dp(12), 0);
        btnRefresh.setMinWidth(0);
        btnRefresh.setMinimumWidth(0);
        btnRefresh.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                flashTap(v);
                if (remote != null && remote.isBinderAlive()) {
                    invoke(Protocol.OP_STATUS, 1, "", false);
                } else {
                    connect(true);
                }
            }
        });
        LinearLayout.LayoutParams refLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(34));
        refLp.leftMargin = dp(8);
        topRow.addView(btnRefresh, refLp);
    }

    private TextView addMetricTile(LinearLayout row, String label, String initialVal) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(roundedBox(theme.card, theme.border, 12));
        box.setPadding(dp(10), dp(8), dp(10), dp(8));

        TextView lbl = new TextView(this);
        lbl.setText(label);
        lbl.setTextSize(10);
        lbl.setTextColor(theme.textMuted);
        box.addView(lbl);

        TextView val = new TextView(this);
        val.setText(initialVal);
        val.setTextSize(14);
        val.setTypeface(Typeface.DEFAULT_BOLD);
        val.setTextColor(theme.textPrimary);
        val.setPadding(0, dp(2), 0, 0);
        box.addView(val);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        if (row.getChildCount() > 0) lp.leftMargin = dp(8);
        row.addView(box, lp);
        return val;
    }

    private TextView[] addMetricTileWithSub(LinearLayout row, String label, String initialVal, String initialSub) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(roundedBox(theme.card, theme.border, 12));
        box.setPadding(dp(10), dp(7), dp(10), dp(7));

        TextView lbl = new TextView(this);
        lbl.setText(label);
        lbl.setTextSize(9.5f);
        lbl.setTextColor(theme.textMuted);
        box.addView(lbl);

        TextView val = new TextView(this);
        val.setText(initialVal);
        val.setTextSize(13.5f);
        val.setSingleLine(true);
        val.setTypeface(Typeface.DEFAULT_BOLD);
        val.setTextColor(theme.textPrimary);
        val.setPadding(0, dp(2), 0, 0);
        box.addView(val);

        TextView sub = new TextView(this);
        sub.setText(initialSub);
        sub.setTextSize(9.5f);
        sub.setSingleLine(true);
        sub.setTextColor(theme.textMuted);
        box.addView(sub);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        if (row.getChildCount() > 0) lp.leftMargin = dp(8);
        row.addView(box, lp);
        return new TextView[]{val, sub};
    }

    private void buildMetricsStrip(LinearLayout parent) {
        LinearLayout row = makeRow(parent, 10);
        metricActiveVal = addMetricTile(row, I18n.tr("SLOTS", "SLOT"), "0 / 0");
        TextView[] ramPair = addMetricTileWithSub(row, I18n.tr("RAM USED / TOTAL", "RAM TERPAKAI"), "—", "—");
        metricRamVal = ramPair[0];
        metricRamSub = ramPair[1];
        metricFpsVal = null;
        TextView[] cpuPair = addMetricTileWithSub(row, I18n.tr("CPU TEMP · %", "SUHU · CPU%"), "—", "Bat —");
        metricTempVal = cpuPair[0];
        metricTempSub = cpuPair[1];
    }

    private void buildTabBar(LinearLayout parent) {
        String[] labels = tabLabels();
        if (sideRail != null) {
            String[] railLabels = {
                    I18n.tr("Slots", "Slot"),
                    I18n.tr("Automation", "Otomasi"),
                    I18n.tr("Performance", "Performa"),
                    "Live Grid",
                    I18n.tr("Settings", "Setelan")
            };
            for (int i = 0; i < TAB_COUNT; i++) {
                final int k = i;
                Button b = tabButtons[i] = new Button(this);
                b.setAllCaps(false);
                b.setText(railLabels[i]);
                b.setTextSize(13.5f);
                b.setTypeface(Typeface.DEFAULT_BOLD);
                b.setGravity(Gravity.CENTER_VERTICAL);
                b.setPadding(dp(12), 0, 0, 0);
                b.setStateListAnimator(null);
                b.setOnClickListener(v -> selectTab(k));
                LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-1, dp(42));
                l.topMargin = dp(i == 0 ? 18 : 5);
                sideRail.addView(b, l);
            }
            View railSpacer = new View(this);
            sideRail.addView(railSpacer, new LinearLayout.LayoutParams(-1, 0, 1f));
            TextView railCopy = new TextView(this);
            railCopy.setText("© pannpanns");
            railCopy.setTextSize(9.5f);
            railCopy.setTextColor(theme.textMuted);
            railCopy.setAlpha(0.68f);
            railCopy.setGravity(Gravity.CENTER);
            railCopy.setPadding(0, dp(4), 0, dp(2));
            sideRail.addView(railCopy, new LinearLayout.LayoutParams(-1, -2));
            return;
        }
        LinearLayout track = new LinearLayout(this);
        track.setOrientation(LinearLayout.HORIZONTAL);
        track.setBackground(roundedBox(theme.card, theme.border, 12));
        int pad = dp(4);
        track.setPadding(pad, pad, pad, pad);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(42));
        lp.topMargin = dp(10);
        parent.addView(track, lp);

        for (int i = 0; i < TAB_COUNT; i++) {
            final int tabIdx = i;
            Button b = new Button(this);
            b.setText(labels[i]);
            b.setAllCaps(false);
            b.setSingleLine(true);
            b.setTextSize(12);
            b.setTypeface(Typeface.DEFAULT_BOLD);
            b.setPadding(0, 0, 0, 0);
            b.setMinWidth(0);
            b.setMinimumWidth(0);
            b.setStateListAnimator(null);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    selectTab(tabIdx);
                }
            });
            LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
            if (i > 0) bLp.leftMargin = dp(3);
            track.addView(b, bLp);
            tabButtons[i] = b;
        }
    }

    private void buildConnectBanner(LinearLayout parent) {
        connectBanner = makeCard(parent);
        connectMessage = new TextView(this);
        connectMessage.setText(I18n.tr(
                "Start Shizuku in ADB mode, then tap Connect.",
                "Aktifkan Shizuku dalam mode ADB, lalu ketuk Hubungkan."));
        connectMessage.setTextSize(13);
        connectMessage.setTextColor(theme.textPrimary);
        connectBanner.addView(connectMessage);

        LinearLayout row = makeRow(connectBanner, 10);
        makeActionButton(row, I18n.tr("Connect Shizuku", "Hubungkan Shizuku"), theme.accent, theme.accentText, 0, 40,
                new Runnable() {
                    @Override
                    public void run() {
                        connect(true);
                    }
                });
        makeActionButton(row, I18n.tr("Guide", "Panduan"), theme.secondary, theme.secondaryText, 0, 40,
                () -> { setupExpanded = true; selectTab(0); });
        connectBanner.setVisibility(View.GONE);
    }

    // Only query the packages named in the manifest. Missing optional apps never block a slot.
    private static final String SHIZUKU_APP = "moe.shizuku.privileged.api";
    private static final String GAME = "com.roblox.client";
    private static final String MP = "multi.parallel.dualspace.cloner";
    private static final String BB64 = "top.niunaijun.blackboxa64";
    private static final String[] BB64_PACK = {
            "top.niunaijun.blackboxa64", "top.niunaijun.blackboxb64", "top.niunaijun.blackboxc64",
            "top.niunaijun.blackboxd64", "top.niunaijun.blackboxe64", "top.niunaijun.blackboxf64",
            "top.niunaijun.blackboxg64", "top.niunaijun.blackboxh64", "top.niunaijun.blackboxi64",
            "top.niunaijun.blackboxj64"
    };
    private static final String BB64_URL = "https://github.com/pannpanns/IdleDeck/releases/latest";
    private static final String MULTI = "com.multiverseapp";
    private LinearLayout setupCard;
    private boolean setupExpanded, connectionIssue, storeVisit;
    private String setupFingerprint = "";
    private final Map<String,Integer> appStates = new HashMap<>();

    private static boolean isBlackBoxPkg(String pkg) {
        if (pkg == null) return false;
        for (String bp : BB64_PACK) if (bp.equals(pkg)) return true;
        return false;
    }

    private void inspectApps() {
        List<String> toCheck = new ArrayList<>();
        toCheck.add(SHIZUKU_APP);
        toCheck.add(GAME);
        for (String bp : BB64_PACK) toCheck.add(bp);
        for (String pkg : toCheck) {
            int state;
            try {
                ApplicationInfo info = getPackageManager().getApplicationInfo(pkg, PackageManager.MATCH_DISABLED_COMPONENTS);
                state = info.enabled ? 1 : 2;
            } catch (PackageManager.NameNotFoundException missing) { state = 0; }
            catch (RuntimeException unavailable) { state = -1; }
            appStates.put(pkg, state);
        }
    }

    private void openLink(String url) {
        try { startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))); }
        catch (RuntimeException missing) {
            showMessage("Buka tautan ini di browser", url);
        }
    }

    private void openAppOrStore(String pkg) {
        storeVisit = true;
        int state = appStates.getOrDefault(pkg, -1);
        try {
            if (state == 0) {
                if (isBlackBoxPkg(pkg)) {
                    openLink(BB64_URL);
                    return;
                }
                startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("market://details?id=" + pkg))
                        .setPackage("com.android.vending"));
            } else {
                Intent launch = state == 1 ? getPackageManager().getLaunchIntentForPackage(pkg) : null;
                if (launch == null) launch = new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.parse("package:" + pkg));
                startActivity(launch);
            }
        } catch (RuntimeException unavailable) {
            openLink(isBlackBoxPkg(pkg) ? BB64_URL : "https://play.google.com/store/apps/details?id=" + pkg);
        }
    }

    private String shizukuStep() {
        try {
            if (!Shizuku.pingBinder()) return "Belum berjalan";
            if (Shizuku.checkSelfPermission() != 0) return "Perlu izin";
            if (Shizuku.getUid() != 2000) return "Perlu mode ADB";
            if (remote == null || !remote.isBinderAlive()) return "Belum terhubung";
            return "Terhubung";
        } catch (Throwable ignored) { return "Belum terhubung"; }
    }

    private String packageState(String pkg) {
        switch (appStates.getOrDefault(pkg, -1)) {
            case 0: return "Belum terpasang";
            case 1: return "Terpasang";
            case 2: return "Dinonaktifkan";
            default: return "Belum terverifikasi";
        }
    }

    private String displayStateLabel(String raw) {
        if ("Terhubung".equals(raw)) return I18n.tr("Connected", "Terhubung");
        if ("Terpasang".equals(raw)) return I18n.tr("Installed", "Terpasang");
        if ("Belum terpasang".equals(raw)) return I18n.tr("Not installed", "Belum terpasang");
        if ("Belum berjalan".equals(raw)) return I18n.tr("Not running", "Belum berjalan");
        if ("Perlu izin".equals(raw)) return I18n.tr("Permission required", "Perlu izin");
        if ("Perlu mode ADB".equals(raw)) return I18n.tr("ADB mode required", "Perlu mode ADB");
        if ("Belum terhubung".equals(raw)) return I18n.tr("Not connected", "Belum terhubung");
        if ("Dinonaktifkan".equals(raw)) return I18n.tr("Disabled", "Dinonaktifkan");
        if ("Belum terverifikasi".equals(raw)) return I18n.tr("Unverified", "Belum terverifikasi");
        return raw;
    }

    private void setupItem(String name, String pkg, String state, String note, String action, Runnable run) {
        LinearLayout row = makeRow(setupCard, 13);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        row.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        makeSectionTitle(col, name);
        String shown = displayStateLabel(state);
        boolean ok = "Terhubung".equals(state) || "Connected".equals(shown)
                || "Terpasang".equals(state) || "Installed".equals(shown)
                || shown.startsWith("Terdaftar") || shown.startsWith("Registered");
        TextView label = makeMutedNote(col, shown, 2);
        label.setTextColor(ok ? theme.success : theme.accent);
        int installed = appStates.getOrDefault(pkg, -1);
        String button = installed == 0 ? I18n.tr("Install", "Pasang") : installed != 1 ? I18n.tr("Check", "Periksa") : action;
        compactButton(row, button, !ok, 99, installed == 1 ? run : () -> openAppOrStore(pkg));
        if (!note.isEmpty()) makeMutedNote(setupCard, note, 4);
    }

    private void optionalApp(String title, String pkg, String guide, boolean connected, int count) {
        boolean installed = appStates.getOrDefault(pkg, -1) == 1;
        boolean added = customPackages.contains(pkg);
        String status = packageState(pkg);
        if (installed && added) status = count > 0
                ? I18n.tr("Registered in IdleDeck", "Terdaftar di IdleDeck")
                : I18n.tr("Waiting for slot scan", "Menunggu pemeriksaan slot");
        if (installed && !added) status = I18n.tr("Installed · not selected", "Terpasang · belum dipilih");
        boolean add = !added && connected;
        setupItem(title, pkg, status, guide, add ? I18n.tr("Add", "Tambahkan") : I18n.tr("Open", "Buka"), () -> {
            if (!add) { openAppOrStore(pkg); return; }
            customPackages.add(pkg);
            saveCustomPackages();
            invoke(Protocol.OP_SET_CUSTOM_PKGS, 0, customPackagesJsonArray().toString(), false);
            renderSetup();
        });
    }

    private void renderSetup() {
        if (setupCard == null || activeTab != 0) return;
        boolean manager = appStates.getOrDefault(SHIZUKU_APP, -1) == 1;
        boolean game = appStates.getOrDefault(GAME, -1) == 1;
        String step = manager ? shizukuStep() : packageState(SHIZUKU_APP);
        boolean connected = "Terhubung".equals(step);
        JSONArray rows = connected && lastState != null ? lastState.optJSONArray("slots") : null;
        int total = rows == null ? 0 : rows.length(), bbInstalled = 0, bbActive = 0;
        for (String bp : BB64_PACK) {
            if (appStates.getOrDefault(bp, 0) == 1) bbInstalled++;
        }
        for (int i = 0; i < total; i++) {
            JSONObject s = rows.optJSONObject(i);
            if (s == null) continue;
            if (isBlackBoxPkg(s.optString("pkg"))) bbActive++;
        }
        boolean ready = game && connected;
        boolean expanded = setupExpanded || !ready || !prefs.getBoolean("setup_seen", false);
        String key = appStates.toString() + step + customPackages + "/" + total + "/" + bbInstalled + "/" + bbActive
                + expanded + (rows != null);
        if (key.equals(setupFingerprint)) return;
        setupFingerprint = key;
        setupCard.removeAllViews();
        LinearLayout head = makeRow(setupCard, 0);
        LinearLayout caption = new LinearLayout(this);
        caption.setOrientation(LinearLayout.VERTICAL);
        head.addView(caption, new LinearLayout.LayoutParams(0, -2, 1));
        makeSectionTitle(caption, ready
                ? I18n.tr("Basic setup complete", "Persiapan dasar selesai")
                : I18n.tr("Set up IdleDeck", "Siapkan IdleDeck"));
        makeMutedNote(caption, ready
                ? (rows == null ? I18n.tr("Scanning slots…", "Memeriksa slot…")
                        : total + I18n.tr(" slots detected · BlackBox64 pack ready", " slot terdeteksi · paket BlackBox64 siap"))
                : (game ? 1 : 0) + (connected ? 1 : 0) + I18n.tr(" of 2 requirements ready", " dari 2 syarat siap"), 2);
        if (ready) compactButton(head, expanded
                ? I18n.tr("Compact", "Ringkas") : I18n.tr("Guide", "Panduan"), false, 94, () -> {
            prefs.edit().putBoolean("setup_seen", true).apply();
            setupExpanded = !expanded;
            renderSetup();
        });
        if (!expanded) return;
        int curSw = getResources().getConfiguration().smallestScreenWidthDp;
        int curDpi = getResources().getDisplayMetrics().densityDpi;
        makeMutedNote(setupCard, android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL
                + "  ·  Android " + android.os.Build.VERSION.RELEASE
                + "  ·  DPI: " + curSw + " dp (" + curDpi + " dpi)"
                + "\n" + I18n.tr("Recommended DPI (Developer Options -> Smallest width): 720 – 760 dp (~228 dpi).",
                        "Rekomendasi DPI (Opsi Developer -> Lebar terkecil): 720 – 760 dp (~228 dpi)."), 8);
        String instruction = android.os.Build.VERSION.SDK_INT >= 30
                ? I18n.tr("Connect to Wi-Fi, enable Wireless Debugging in Developer Options, pair in Shizuku, then tap Start.",
                        "Sambungkan Wi-Fi. Aktifkan Debugging nirkabel di Opsi developer. Di Shizuku, pilih Pairing lalu Start.")
                : I18n.tr("Android 10 requires ADB from a computer. Follow Shizuku's ADB setup.",
                        "Android 10 memerlukan komputer dengan ADB. Ikuti langkah Start by connecting to a computer di Shizuku.");
        boolean ask = "Perlu izin".equals(step) || "Belum terhubung".equals(step);
        setupItem("1. Shizuku", SHIZUKU_APP, step,
                connected ? I18n.tr("Re-enable Shizuku after rebooting the phone.", "Aktifkan kembali setelah HP dimulai ulang.")
                        : instruction + I18n.tr(" Return to IdleDeck and grant ADB permission.", " Kembali ke IdleDeck dan izinkan akses ADB."),
                ask ? I18n.tr("Connect", "Hubungkan") : I18n.tr("Open", "Buka"), () -> { if (ask) connect(true); else openAppOrStore(SHIZUKU_APP); });
        setupItem("2. Roblox", GAME, packageState(GAME),
                I18n.tr("Open Roblox once and sign in directly. IdleDeck never asks for passwords.",
                        "Buka Roblox sekali dan masuk langsung di aplikasi Roblox. IdleDeck tidak meminta kata sandi."),
                I18n.tr("Open", "Buka"), () -> openAppOrStore(GAME));
        LinearLayout tools = makeRow(setupCard, 12);
        makeActionButton(tools, I18n.tr("Re-check", "Cek ulang"), theme.accent, theme.accentText, 0, 44, () -> {
            inspectApps();
            renderSetup();
            connect(false);
            if (remote != null && remote.isBinderAlive()) invoke(Protocol.OP_STATUS, 1, "", false);
        });
        makeActionButton(tools, I18n.tr("Shizuku Guide", "Panduan Shizuku"), theme.cardAlt, theme.textPrimary, theme.border, 44,
                () -> openLink("https://shizuku.rikka.app/guide/setup/"));
        if (ready && total > 0) makeActionButton(makeRow(setupCard, 8), I18n.tr("Open Live Grid", "Buka Live Grid"), theme.secondary,
                theme.secondaryText, 0, 44, () -> selectTab(GRID));
        makeMutedNote(setupCard, I18n.tr("In Live Grid, tap Fit clone for a single slot or Fit All for all slots. Tap Full view to control.",
                "Di Live Grid, ketuk Fit clone untuk satu slot atau Fit All untuk semua. Ketuk Full view untuk mengontrolnya."), 10);
        makeSectionTitle(makeRow(setupCard, 18), I18n.tr("BlackBox64 Clone Pack (" + bbInstalled + " / 10 installed)",
                "Paket Clone BlackBox64 (" + bbInstalled + " / 10 terpasang)"));
        makeMutedNote(setupCard, I18n.tr(
                "All clone slots use uniform, ad-free BlackBox64 APKs on Owner (u0) — no MIUI Dual Apps (XSpace), no Multiverse, and no Work Profiles. Install as many BlackBox64-01..10 APKs as your phone RAM supports, open each one -> tap + -> Roblox -> sign in once, then tap Re-check.",
                "Semua slot klon memakai paket BlackBox64 seragam tanpa iklan di Owner (u0) — tanpa Dual Apps (XSpace), tanpa Multiverse, dan tanpa Profil Kerja. Pasang BlackBox64-01..10 sesuai RAM HP, buka masing-masing -> ketuk + -> Roblox -> login sekali, lalu ketuk Cek ulang."), 4);
        makeMutedNote(setupCard, I18n.tr(
                "Tip: If the Installed App list looks empty when opening a newly installed BlackBox, force-stop that BlackBox app and open it again from its home-screen launcher icon so it reloads the installed app list.",
                "Tips: Jika daftar Installed App terlihat kosong saat membuka BlackBox baru, cukup tutup paksa (Force Stop) lalu buka lagi langsung dari ikon launcher di layar utama agar daftar aplikasinya dimuat ulang."), 5);
        makeActionButton(makeRow(setupCard, 8), I18n.tr("Download BlackBox64 10-Pack (GitHub)", "Unduh Paket 10 BlackBox64 (GitHub)"),
                theme.cardAlt, theme.textPrimary, theme.border, 42, () -> openLink(BB64_URL));
        for (int idx = 0; idx < BB64_PACK.length; idx++) {
            String bp = BB64_PACK[idx];
            if (appStates.getOrDefault(bp, 0) != 1) continue;
            optionalApp("BlackBox " + (idx + 1), bp, "", connected, bbActive);
        }
        if (bbInstalled == 0) {
            optionalApp("BlackBox 1", BB64,
                    I18n.tr("Install BlackBox64-01.apk (and 02..10 as needed) from GitHub Releases.",
                            "Pasang BlackBox64-01.apk (dan 02..10 sesuai kebutuhan) dari GitHub Releases."),
                    connected, 0);
        }
        if (android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            makeActionButton(makeRow(setupCard, 14), I18n.tr("Enable control notifications (optional)", "Aktifkan notifikasi kontrol (opsional)"), theme.cardAlt,
                    theme.textPrimary, theme.border, 46, () -> {
                        setupFingerprint = "";
                        requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 208);
                    });
        }
        makeMutedNote(setupCard, I18n.tr("Privacy · IdleDeck inspects packages and processes via Shizuku. Screenshots are sent only when Discord Webhook or Remote Server is enabled.",
                "Privasi · IdleDeck membaca paket dan proses melalui Shizuku. Screenshot hanya dikirim jika Discord Webhook atau Remote Server diaktifkan."), 12);
    }

    private void buildQuickControlsCard(LinearLayout parent) {
        LinearLayout card = makeCard(parent);
        makeSectionTitle(card, "Kontrol Cepat & Mini Monitor");

        LinearLayout r1 = makeRow(card, 10);
        makeActionButton(r1, "Prev Client", theme.cardAlt, theme.textPrimary, theme.border, 38,
                new Runnable() {
                    @Override
                    public void run() {
                        invoke(Protocol.OP_QUICK_SWITCH, -1, "", false);
                    }
                });
        makeActionButton(r1, "Next Client", theme.cardAlt, theme.textPrimary, theme.border, 38,
                new Runnable() {
                    @Override
                    public void run() {
                        invoke(Protocol.OP_QUICK_SWITCH, 1, "", false);
                    }
                });
        btnHideAll = makeActionButton(r1, "Hide All", theme.secondary, theme.secondaryText, 0, 38,
                new Runnable() {
                    @Override
                    public void run() {
                        invoke(Protocol.OP_HIDE_ALL, 0, "", false);
                    }
                });

        LinearLayout r2 = makeRow(card, 8);
        btnMiniMonitor = makeActionButton(r2, I18n.tr("Mini Monitor: Off", "Mini Monitor: Mati"), theme.cardAlt, theme.textPrimary, theme.border, 38,
                new Runnable() {
                    @Override
                    public void run() {
                        invoke(Protocol.OP_TOGGLE_OVERLAY, overlayActive ? 0 : 1, "", false);
                    }
                });
        btnAutoDock = makeActionButton(r2, "Auto-Ke Mini: Aktif", theme.accent, theme.accentText, 0, 38,
                new Runnable() {
                    @Override
                    public void run() {
                        boolean next = !autoDockEnabled;
                        prefs.edit().putBoolean(KEY_AUTO_DOCK, next).apply();
                        invoke(Protocol.OP_SET_AUTO_DOCK, next ? 1 : 0, "", false);
                    }
                });

        makeMutedNote(card, I18n.tr("Mini Monitor window size:", "Ukuran jendela Mini Monitor:"), 8);
        LinearLayout r3 = makeRow(card, 6);
        for (int i = 0; i < 3; i++) {
            final int presetIdx = i;
            overlayPresetButtons[i] = makeActionButton(
                    r3, Protocol.OVERLAY_LABELS[i],
                    theme.cardAlt, theme.textPrimary, theme.border, 34,
                    new Runnable() {
                        @Override
                        public void run() {
                            prefs.edit().putInt(KEY_OVERLAY_PRESET, presetIdx).apply();
                            invoke(Protocol.OP_SET_OVERLAY_PRESET, presetIdx, "", false);
                        }
                    });
            overlayPresetButtons[i].setTextSize(11);
        }
    }

    private void buildBatchLaunchCard(LinearLayout parent) {
        LinearLayout card = makeCard(parent);
        makeSectionTitle(card, "Batch Launch & Join Bareng");

        LinearLayout inputRow = makeRow(card, 8);
        joinInput = new EditText(this);
        joinInput.setHint("Place ID, link game, atau Private Server");
        joinInput.setHintTextColor(theme.textMuted);
        joinInput.setTextColor(theme.textPrimary);
        joinInput.setTextSize(13);
        joinInput.setSingleLine(true);
        joinInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        joinInput.setBackground(roundedBox(theme.cardAlt, theme.border, 10));
        joinInput.setPadding(dp(12), dp(6), dp(12), dp(6));
        joinInput.setText(prefs.getString(KEY_LAST_URI, ""));
        joinInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override
            public void afterTextChanged(Editable s) {
                prefs.edit().putString(KEY_LAST_URI, s.toString()).apply();
            }
        });
        inputRow.addView(joinInput, new LinearLayout.LayoutParams(0, dp(40), 1f));

        Button btnPaste = new Button(this);
        btnPaste.setText("Tempel");
        btnPaste.setAllCaps(false);
        btnPaste.setTextSize(12);
        btnPaste.setTypeface(Typeface.DEFAULT_BOLD);
        btnPaste.setTextColor(theme.textPrimary);
        btnPaste.setStateListAnimator(null);
        btnPaste.setBackground(roundedBox(theme.cardAlt, theme.border, 10));
        btnPaste.setPadding(dp(12), 0, dp(12), 0);
        btnPaste.setMinWidth(0);
        btnPaste.setMinimumWidth(0);
        btnPaste.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                flashTap(v);
                pasteInto(joinInput);
            }
        });
        LinearLayout.LayoutParams pasteLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(40));
        pasteLp.leftMargin = dp(8);
        inputRow.addView(btnPaste, pasteLp);

        LinearLayout launchRow = makeRow(card, 8);
        btnBatchLaunch = makeActionButton(launchRow, "Launch & Join Split Screen", theme.accent, theme.accentText, 0, 44,
                new Runnable() {
                    @Override
                    public void run() {
                        triggerSplitLaunch();
                    }
                });

        LinearLayout altLaunchRow = makeRow(card, 6);
        makeActionButton(altLaunchRow, "Full + Float (2 Slot)", theme.secondary, theme.secondaryText, 0, 40,
                new Runnable() {
                    @Override
                    public void run() {
                        triggerDuoFloatLaunch();
                    }
                }).setTextSize(12);
        makeActionButton(altLaunchRow, "Trio (Split + Float)", theme.cardAlt, theme.textPrimary, theme.border, 40,
                new Runnable() {
                    @Override
                    public void run() {
                        triggerTrioLaunch();
                    }
                }).setTextSize(12);

        LinearLayout wdRow = makeRow(card, 8);
        watchdogStatus = new TextView(this);
        watchdogStatus.setText("Watchdog Auto-Rejoin: Mati");
        watchdogStatus.setTextSize(12);
        watchdogStatus.setTextColor(theme.textMuted);
        wdRow.addView(watchdogStatus, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        btnWatchdogToggle = new Button(this);
        btnWatchdogToggle.setText("Aktifkan Watchdog");
        btnWatchdogToggle.setAllCaps(false);
        btnWatchdogToggle.setTextSize(12);
        btnWatchdogToggle.setTypeface(Typeface.DEFAULT_BOLD);
        btnWatchdogToggle.setTextColor(theme.textPrimary);
        btnWatchdogToggle.setStateListAnimator(null);
        btnWatchdogToggle.setBackground(roundedBox(theme.cardAlt, theme.border, 10));
        btnWatchdogToggle.setPadding(dp(12), 0, dp(12), 0);
        btnWatchdogToggle.setMinWidth(0);
        btnWatchdogToggle.setMinimumWidth(0);
        btnWatchdogToggle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                flashTap(v);
                toggleWatchdog();
            }
        });
        wdRow.addView(btnWatchdogToggle, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(34)));
    }

    private void buildSlotsSection(LinearLayout parent) {
        LinearLayout headerRow = makeRow(parent, 14);
        TextView title = new TextView(this);
        title.setText(I18n.tr("Roblox Account Slots", "Slot Akun Roblox"));
        title.setTextSize(15);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(theme.textPrimary);
        headerRow.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        slotsCounter = new TextView(this);
        slotsCounter.setText(I18n.tr("Scanning profiles...", "Memindai profil..."));
        slotsCounter.setTextSize(12);
        slotsCounter.setTextColor(theme.textMuted);
        headerRow.addView(slotsCounter);

        btnAddSlot = new Button(this);
        btnAddSlot.setText(I18n.tr("+ Clone App", "+ App Klon"));
        btnAddSlot.setAllCaps(false);
        btnAddSlot.setTextSize(12);
        btnAddSlot.setTypeface(Typeface.DEFAULT_BOLD);
        btnAddSlot.setTextColor(theme.accentText);
        btnAddSlot.setStateListAnimator(null);
        btnAddSlot.setBackground(roundedBox(theme.accent, 0, 8));
        btnAddSlot.setPadding(dp(10), 0, dp(10), 0);
        btnAddSlot.setMinWidth(0);
        btnAddSlot.setMinimumWidth(0);
        btnAddSlot.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                flashTap(v);
                openAddCloneDialog();
            }
        });
        LinearLayout.LayoutParams addLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(32));
        addLp.leftMargin = dp(8);
        headerRow.addView(btnAddSlot, addLp);

        slotsContainer = new LinearLayout(this);
        slotsContainer.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(2);
        parent.addView(slotsContainer, lp);
    }

    private void buildAntiAfkCard(LinearLayout parent) {
        LinearLayout card = makeCard(parent);
        makeSectionTitle(card, I18n.tr("Anti-AFK (Prevent 20-min Idle Kick)", "Anti-AFK (Anti Kick 20 Menit)"));
        makeMutedNote(card,
                I18n.tr("Sends safe input directly to each active virtual display without switching windows.",
                        "Mengirim input aman langsung ke display tiap akun tanpa perlu ganti jendela."),
                6);

        String[] aLabels = afkLabels();
        LinearLayout intRow = makeRow(card, 10);
        for (int i = 0; i < AFK_INTERVALS.length; i++) {
            final int mins = AFK_INTERVALS[i];
            afkIntervalButtons[i] = makeActionButton(
                    intRow, aLabels[i],
                    theme.cardAlt, theme.textPrimary, theme.border, 38,
                    new Runnable() {
                        @Override
                        public void run() {
                            sendAntiAfkConfig(mins, currentAfkMode);
                        }
                    });
            afkIntervalButtons[i].setTextSize(12);
        }

        LinearLayout modeRow = makeRow(card, 8);
        afkModeButtons[0] = makeActionButton(modeRow, I18n.tr("Jump (Space)", "Loncat (Space)"), theme.cardAlt, theme.textPrimary, theme.border, 38,
                new Runnable() {
                    @Override
                    public void run() {
                        sendAntiAfkConfig(currentAfkMinutes, Protocol.AFK_MODE_JUMP);
                    }
                });
        afkModeButtons[1] = makeActionButton(modeRow, I18n.tr("Safe Tap", "Tap Aman"), theme.cardAlt, theme.textPrimary, theme.border, 38,
                new Runnable() {
                    @Override
                    public void run() {
                        sendAntiAfkConfig(currentAfkMinutes, Protocol.AFK_MODE_TAP);
                    }
                });
        makeActionButton(modeRow, I18n.tr("Test Now", "Tes Sekarang"), theme.secondary, theme.secondaryText, 0, 38,
                new Runnable() {
                    @Override
                    public void run() {
                        invoke(Protocol.OP_ANTI_AFK_NOW, 0, "", false);
                    }
                });
    }

    private void buildWebhookCard(LinearLayout parent) {
        LinearLayout card = makeCard(parent);
        makeSectionTitle(card, I18n.tr("Discord Webhook (HD Screenshots)", "Webhook Discord (Screenshot HD)"));
        makeMutedNote(card,
                I18n.tr("Captures lossless HD screenshots in memory, sends to Discord, and deletes immediately (0 files stored).",
                        "Screenshot diproses di memori, langsung dikirim ke Discord lalu dihapus otomatis (0 file tersimpan di HP)."),
                6);

        LinearLayout urlRow = makeRow(card, 10);
        webhookInput = new EditText(this);
        webhookInput.setHint("https://discord.com/api/webhooks/...");
        webhookInput.setHintTextColor(theme.textMuted);
        webhookInput.setTextColor(theme.textPrimary);
        webhookInput.setTextSize(12);
        webhookInput.setSingleLine(true);
        webhookInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        webhookInput.setBackground(roundedBox(theme.cardAlt, theme.border, 10));
        webhookInput.setPadding(dp(12), dp(6), dp(12), dp(6));
        webhookInput.setText(prefs.getString(KEY_WEBHOOK_URL, ""));
        webhookInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override
            public void afterTextChanged(Editable s) {
                prefs.edit().putString(KEY_WEBHOOK_URL, s.toString().trim()).apply();
            }
        });
        urlRow.addView(webhookInput, new LinearLayout.LayoutParams(0, dp(40), 1f));

        Button btnPasteWh = new Button(this);
        btnPasteWh.setText(I18n.tr("Paste", "Tempel"));
        btnPasteWh.setAllCaps(false);
        btnPasteWh.setTextSize(12);
        btnPasteWh.setTypeface(Typeface.DEFAULT_BOLD);
        btnPasteWh.setTextColor(theme.textPrimary);
        btnPasteWh.setStateListAnimator(null);
        btnPasteWh.setBackground(roundedBox(theme.cardAlt, theme.border, 10));
        btnPasteWh.setPadding(dp(12), 0, dp(12), 0);
        btnPasteWh.setMinWidth(0);
        btnPasteWh.setMinimumWidth(0);
        btnPasteWh.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                flashTap(v);
                pasteInto(webhookInput);
            }
        });
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(40));
        pLp.leftMargin = dp(8);
        urlRow.addView(btnPasteWh, pLp);

        String[] wLabels = webhookLabels();
        LinearLayout intRow = makeRow(card, 8);
        for (int i = 0; i < WEBHOOK_INTERVALS.length; i++) {
            final int mins = WEBHOOK_INTERVALS[i];
            webhookIntervalButtons[i] = makeActionButton(
                    intRow, wLabels[i],
                    theme.cardAlt, theme.textPrimary, theme.border, 38,
                    new Runnable() {
                        @Override
                        public void run() {
                            sendWebhookConfig(mins);
                        }
                    });
            webhookIntervalButtons[i].setTextSize(12);
        }

        LinearLayout testRow = makeRow(card, 8);
        makeActionButton(testRow, I18n.tr("Save & Test HD Screenshot", "Simpan & Tes Kirim Screenshot"), theme.accent, theme.accentText, 0, 42,
                new Runnable() {
                    @Override
                    public void run() {
                        triggerWebhookTest();
                    }
                });

        webhookStatusText = makeMutedNote(card, I18n.tr("Webhook Status: Inactive", "Status Webhook: Belum aktif"), 8);
    }

    private void buildPerformanceCard(LinearLayout parent) {
        LinearLayout card = makeCard(parent);
        makeSectionTitle(card, I18n.tr("Performance & Auto Trim RAM", "Performa & Auto Trim RAM"));
        fpsInput = null;
        for (int i = 0; i < fpsButtons.length; i++) fpsButtons[i] = null;

        makeMutedNote(card, I18n.tr("Auto Trim RAM Schedule (RUNNING_CRITICAL)", "Jadwal Auto Trim RAM (RUNNING_CRITICAL)"), 8);
        String[] tLabels = trimLabels();
        LinearLayout trimRow = makeRow(card, 6);
        for (int i = 0; i < TRIM_INTERVALS.length; i++) {
            final int seconds = TRIM_INTERVALS[i];
            trimButtons[i] = makeActionButton(
                    trimRow, tLabels[i],
                    theme.cardAlt, theme.textPrimary, theme.border, 38,
                    new Runnable() {
                        @Override
                        public void run() {
                            applyTrimSeconds(seconds);
                        }
                    });
            trimButtons[i].setTextSize(12);
        }

        LinearLayout trimCustomRow = makeRow(card, 8);
        trimInput = new EditText(this);
        trimInput.setHint(I18n.tr("Custom seconds (5-3600)", "Custom detik (5-3600)"));
        trimInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        trimInput.setTextColor(theme.textPrimary);
        trimInput.setHintTextColor(theme.textMuted);
        trimInput.setTextSize(12);
        trimInput.setBackground(roundedBox(theme.cardAlt, theme.border, 10));
        trimInput.setPadding(dp(12), dp(8), dp(12), dp(8));
        int savedTrimSec = prefs.contains(KEY_TRIM_SEC)
                ? prefs.getInt(KEY_TRIM_SEC, 0)
                : prefs.getInt(KEY_TRIM_MIN, 0) * 60;
        if (savedTrimSec > 0) trimInput.setText(String.valueOf(savedTrimSec));
        trimCustomRow.addView(trimInput, new LinearLayout.LayoutParams(0, dp(38), 1f));

        Button btnApplyTrim = new Button(this);
        btnApplyTrim.setText(I18n.tr("Apply", "Terapkan"));
        btnApplyTrim.setTextSize(12);
        btnApplyTrim.setAllCaps(false);
        btnApplyTrim.setTextColor(theme.accentText);
        btnApplyTrim.setBackground(roundedBox(theme.accent, 0, 10));
        btnApplyTrim.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String raw = trimInput.getText().toString().trim();
                if (raw.isEmpty()) {
                    applyTrimSeconds(0);
                    return;
                }
                int val = Integer.parseInt(raw);
                if (val < 5 || val > 3600) {
                    Toast.makeText(MainActivity.this, I18n.tr("Enter 5 to 3600 seconds", "Nilai detik harus antara 5 dan 3600"), Toast.LENGTH_SHORT).show();
                    return;
                }
                applyTrimSeconds(val);
            }
        });
        LinearLayout.LayoutParams trimBtnLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(38));
        trimBtnLp.leftMargin = dp(8);
        trimCustomRow.addView(btnApplyTrim, trimBtnLp);

        LinearLayout bottomRow = makeRow(card, 10);
        makeActionButton(bottomRow, I18n.tr("Trim All Active", "Trim Semua Aktif"), theme.secondary, theme.secondaryText, 0, 42,
                new Runnable() {
                    @Override
                    public void run() {
                        invoke(Protocol.OP_TRIM_ALL, 0, "", false);
                    }
                });
        makeActionButton(bottomRow, I18n.tr("Activity Log", "Riwayat Aktivitas"), theme.cardAlt, theme.textPrimary, theme.border, 42,
                new Runnable() {
                    @Override
                    public void run() {
                        showHistoryDialog();
                    }
                });
    }

    private void buildDangerFooter(LinearLayout parent) {
        LinearLayout finishRow = makeRow(parent, 14);
        makeActionButton(finishRow, I18n.tr("Finish AFK (Stop All)", "Selesai AFK (Matikan Semua)"), theme.secondary, theme.secondaryText, 0, 44,
                new Runnable() {
                    @Override
                    public void run() {
                        showFinishAfkDialog();
                    }
                });

        holdStopAll = new HoldButton(this);
        holdStopAll.applyTheme(theme, dp(12), Math.max(1, dp(1)));
        holdStopAll.setOnConfirmedListener(new Runnable() {
            @Override
            public void run() {
                disableGuard();invoke(Protocol.OP_STOP_ALL, 0, "", false);
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(46));
        lp.topMargin = dp(10);
        parent.addView(holdStopAll, lp);

        makeMutedNote(parent,
                I18n.tr("Tap an account name on any slot card to rename it. Use the Automation tab for Anti-AFK & Webhook.",
                        "Ketuk nama akun pada kartu slot untuk mengubah alias. Gunakan tab Otomasi untuk Anti-AFK & Webhook."),
                8);
    }

    private void updateConnectBanner(boolean show, String msg) {
        if (connectBanner == null) return;
        connectionIssue = show;
        connectBanner.setVisibility(show && activeTab != 0 ? View.VISIBLE : View.GONE);
        renderSetup();
        if (msg != null && !msg.isEmpty()) {
            connectMessage.setText(msg);
        }
    }

    private void connect(boolean manual) {
        try {
            if (!Shizuku.pingBinder()) {
                setStatusPill(I18n.tr("Shizuku not running", "Shizuku belum aktif"));
                updateConnectBanner(true, I18n.tr(
                        "Start Shizuku in ADB mode first, then return to IdleDeck.",
                        "Aktifkan Shizuku dalam mode ADB terlebih dahulu, lalu kembali ke IdleDeck."));
                if (manual) {
                    Intent i = getPackageManager().getLaunchIntentForPackage("moe.shizuku.privileged.api");
                    if (i != null) {
                        startActivity(i);
                    } else {
                        showMessage(I18n.tr("Shizuku Not Found", "Shizuku Tidak Ditemukan"),
                                I18n.tr("Please install the official Shizuku app first.", "Pasang aplikasi Shizuku resmi terlebih dahulu."));
                    }
                }
                return;
            }
            if (Shizuku.checkSelfPermission() != 0) {
                setStatusPill(I18n.tr("Waiting for Shizuku permission", "Menunggu izin Shizuku"));
                updateConnectBanner(true, I18n.tr(
                        "Tap Connect Shizuku to grant ADB shell permission.",
                        "Ketuk Hubungkan Shizuku untuk memberikan izin shell ADB."));
                if (manual) {
                    Shizuku.requestPermission(101);
                }
                return;
            }
            if (Shizuku.getUid() != 2000) {
                setStatusPill(I18n.tr("Shizuku not in ADB mode", "Shizuku bukan mode ADB"));
                updateConnectBanner(true, I18n.tr(
                        "Use Shizuku in non-root ADB mode (uid 2000).",
                        "Gunakan Shizuku dalam mode ADB (uid 2000) tanpa root."));
                return;
            }
            if (remote != null && remote.isBinderAlive()) {
                updateConnectBanner(false, "");
                invoke(Protocol.OP_STATUS, manual ? 1 : 0, "", !manual);
                return;
            }
            if (binding) return;

            binding = true;
            setStatusPill(I18n.tr("Connecting to IdleDeck engine...", "Menghubungkan ke IdleDeck..."));
            serviceArgs = new Shizuku.UserServiceArgs(
                    new ComponentName(this, IdleDeckEngine.class))
                    .daemon(true)
                    .processNameSuffix("engine")
                    .version(Protocol.SERVICE_VERSION);
            Shizuku.bindUserService(serviceArgs, serviceConn);

            handler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (binding && !isDestroyed()) {
                        binding = false;
                        if (!retriedFreshDaemon && serviceArgs != null) {
                            retriedFreshDaemon = true;
                            setStatusPill(I18n.tr("Reconnecting…", "Menyambung ulang…"));
                            try { Shizuku.unbindUserService(serviceArgs, serviceConn, false); } catch (Throwable ignored) {}
                            handler.postDelayed(new Runnable() {
                                @Override
                                public void run() {
                                    connect(false);
                                }
                            }, 500);
                        } else {
                            retriedFreshDaemon = false;
                            setStatusPill(I18n.tr("Connection failed · tap Refresh", "Gagal menghubungkan · ketuk Segarkan"));
                            updateConnectBanner(true, I18n.tr(
                                    "Engine service connection timed out. Tap Connect Shizuku again.",
                                    "Koneksi ke layanan daemon timeout. Ketuk Hubungkan Shizuku lagi."));
                        }
                    }
                }
            }, 4500);
        } catch (Throwable e) {
            binding = false;
            setStatusPill(I18n.tr("Shizuku Error · ", "Error Shizuku · ") + e.getClass().getSimpleName());
            updateConnectBanner(true, I18n.tr("Failed checking Shizuku: ", "Gagal memeriksa Shizuku: ") + e.getMessage());
        }
    }

    private void invoke(final int op, final int arg1, final String payload, final boolean silent) {
        final IBinder target = remote;
        if (target == null || !target.isBinderAlive()) {
            if (!silent) connect(true);
            return;
        }
        if (silent) {
            if (pendingUserOps.get() > 0 || !pollInFlight.compareAndSet(false, true)) {
                return;
            }
        } else {
            pendingUserOps.incrementAndGet();
            reschedulePoll();
            if (op == Protocol.OP_TRIM_ONE || op == Protocol.OP_TRIM_ALL) {
                setStatusPill(I18n.tr("Trimming & measuring RAM...", "Menjalankan trim & mengukur RAM..."));
            } else if (op == Protocol.OP_BATCH_LAUNCH || op == Protocol.OP_SPLIT_LAUNCH || op == Protocol.OP_TRIO_LAUNCH || op == Protocol.OP_DUO_FLOAT_LAUNCH) {
                setStatusPill(op == Protocol.OP_TRIO_LAUNCH
                        ? I18n.tr("Preparing 3 slots (Split + Floating)...", "Menyiapkan 3 slot (Split + Floating)...")
                        : (op == Protocol.OP_DUO_FLOAT_LAUNCH
                                ? I18n.tr("Opening 2 slots (Full + Floating)...", "Membuka 2 slot (Full + Floating)...")
                                : I18n.tr("Launching selected slots...", "Meluncurkan slot terpilih...")));
            } else if (op == Protocol.OP_TOGGLE_OVERLAY || op == Protocol.OP_SET_OVERLAY_PRESET) {
                setStatusPill(I18n.tr("Updating Mini Monitor...", "Mengatur Mini Monitor..."));
            } else if (op == Protocol.OP_SET_CUSTOM_PKGS) {
                setStatusPill(I18n.tr("Updating Clone Apps list...", "Memperbarui daftar App Klon..."));
            } else if (op == Protocol.OP_WEBHOOK_TEST) {
                setStatusPill(I18n.tr("Capturing screenshot & sending Webhook...", "Mengambil screenshot & mengirim ke Webhook..."));
            }
        }

        ipcExecutor.execute(new Runnable() {
            @Override
            public void run() {
                Parcel req = Parcel.obtain();
                Parcel rep = Parcel.obtain();
                String result;
                try {
                    req.writeInterfaceToken(Protocol.TOKEN);
                    req.writeInt(op);
                    req.writeInt(arg1);
                    req.writeString(payload == null ? "" : payload);
                    if (!target.transact(1, req, rep, 0)) {
                        throw new RemoteException("Transaksi binder gagal");
                    }
                    rep.readException();
                    result = rep.readString();
                } catch (Throwable e) {
                    result = "!" + (e.getMessage() != null ? e.getMessage() : e.toString());
                } finally {
                    req.recycle();
                    rep.recycle();
                    if (silent) {
                        pollInFlight.set(false);
                    } else {
                        pendingUserOps.decrementAndGet();
                    }
                }

                final String finalRes = result;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (isDestroyed()) return;
                        if (finalRes == null || finalRes.startsWith("!")) {
                            String err = finalRes == null ? "Respons kosong" : finalRes.substring(1);
                            if (!silent) {
                                setStatusPill("Operasi gagal");
                                showMessage("Perhatian", err);
                            }
                            return;
                        }
                        try {
                            JSONObject state = new JSONObject(finalRes);
                            lastState = state;
                            renderState(state);
                            if (op == Protocol.OP_WEBHOOK_TEST) {
                                Toast.makeText(MainActivity.this,
                                        "Tes Webhook dikirim (cek status dalam 2-3 detik)",
                                        Toast.LENGTH_SHORT).show();
                            } else if (op == Protocol.OP_ANTI_AFK_NOW) {
                                Toast.makeText(MainActivity.this,
                                        "Input Anti-AFK terkirim ke slot aktif",
                                        Toast.LENGTH_SHORT).show();
                            }
                        } catch (Exception e) {
                            if (!silent) {
                                showMessage("Kesalahan Data", e.getMessage());
                            }
                        }
                    }
                });
            }
        });
    }

    private void renderState(JSONObject state) {
        RemoteBridge.setLastRawState(state);
        JSONArray slotArr = state.optJSONArray("slots");
        if (slotArr == null) slotArr = new JSONArray();

        currentOverlayPreset = Protocol.clampOverlayPreset(state.optInt("overlayPreset", Protocol.OVERLAY_MEDIUM));
        overlayActive = state.optBoolean("overlayActive", false);
        autoDockEnabled = state.optBoolean("autoDockEnabled", true);
        currentTrimSeconds = state.has("trimSeconds")
                ? state.optInt("trimSeconds", 0)
                : state.optInt("trimMinutes", 0) * 60;
        watchdogActive = state.optBoolean("watchdogEnabled", false);
        currentAfkMinutes = state.optInt("antiAfkMinutes", 0);
        currentAfkMode = state.optInt("antiAfkMode", Protocol.AFK_MODE_JUMP);
        currentWebhookMinutes = state.optInt("webhookMinutes", 0);
        currentFpsCap = state.optInt("fpsCap", 120);

        String whStatus = "Status Webhook: " + state.optString("lastWebhookStatus", "Belum aktif");
        if (!whStatus.equals(renderedWebhookStatus)) {
            renderedWebhookStatus = whStatus;
            webhookStatusText.setText(whStatus);
        }

        JSONArray histArr = state.optJSONArray("history");
        if (histArr != null && histArr.length() > 0) {
            StringBuilder sb = new StringBuilder();
            for (int i = histArr.length() - 1; i >= 0; i--) {
                if (sb.length() > 0) sb.append('\n');
                sb.append(histArr.optString(i));
            }
            lastHistoryText = sb.toString();
        } else {
            lastHistoryText = "Belum ada riwayat aktivitas.";
        }

        List<Integer> newIds = new ArrayList<>();
        int resumedCount = 0;
        int runningCount = 0;
        long totalRamKib = 0;
        for (int i = 0; i < slotArr.length(); i++) {
            JSONObject s = slotArr.optJSONObject(i);
            if (s == null) continue;
            int uid = s.optInt("userId");
            newIds.add(uid);
            if (s.optBoolean("resumed") && !s.optBoolean("containerOnly") && s.optInt("pid", -1) > 0) resumedCount++;
            if (!s.optBoolean("containerOnly") && s.optInt("pid", -1) > 0) runningCount++;
            int ramKib = s.optInt("ramKib", -1);
            if (ramKib > 0) totalRamKib += ramKib;
        }

        if (selectedUsers.retainAll(newIds)) {
            saveSelectedUsers();
        }
        if (selectedUsers.isEmpty() && !newIds.isEmpty()) {
            selectedUsers.addAll(newIds);
            saveSelectedUsers();
        }

        if(guarding()&&!prefs.contains("guardV2")&&!newIds.isEmpty()){
            android.content.SharedPreferences.Editor migration=prefs.edit().putBoolean("guardV2",true);
            for(int old:newIds)migration.putBoolean("armed_"+old,true);
            migration.apply();
        }
        if (!newIds.equals(knownSlotIds) || board == null) {
            knownSlotIds.clear();
            knownSlotIds.addAll(newIds);
            rebuildSlotCards(slotArr);
            buildGrid(slotArr);
        }

        for (int i = 0; i < slotArr.length(); i++) {
            JSONObject s = slotArr.optJSONObject(i);
            if (s == null) continue;
            updateSlotCard(s);
            updateTile(s);
        }

        updateBatch(slotArr);
        renderSetup();
        String ramSummary = totalRamKib > 0
                ? String.format(Locale.US, " · %.0f MiB", totalRamKib / 1024.0)
                : "";
        setStatusPill(I18n.tr("Shizuku Ready · ", "Shizuku Aktif · ")
                + resumedCount + "/" + slotArr.length() + I18n.tr(" active", " aktif") + ramSummary);

        if (metricActiveVal != null) {
            metricActiveVal.setText(resumedCount + " / " + slotArr.length());
            metricActiveVal.setTextColor(resumedCount > 0 ? theme.success : theme.textPrimary);
        }
        if (metricRamVal != null) {
            long sysTotalKib = state.optLong("sysRamTotalKib", 0L);
            long sysAvailKib = state.optLong("sysRamAvailKib", 0L);
            long sysUsedKib = state.optLong("sysRamUsedKib", 0L);
            if (sysTotalKib <= 0L) {
                try {
                    android.app.ActivityManager am = (android.app.ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
                    if (am != null) {
                        android.app.ActivityManager.MemoryInfo mi = new android.app.ActivityManager.MemoryInfo();
                        am.getMemoryInfo(mi);
                        sysTotalKib = mi.totalMem / 1024L;
                        sysAvailKib = mi.availMem / 1024L;
                        sysUsedKib = Math.max(0L, sysTotalKib - sysAvailKib);
                    }
                } catch (Throwable ignored) {}
            }
            if (sysTotalKib > 0L) {
                metricRamVal.setText(String.format(Locale.US, "%.2f / %.2f GiB",
                        sysUsedKib / (1024.0 * 1024.0), sysTotalKib / (1024.0 * 1024.0)));
                if (metricRamSub != null) {
                    String slotsTxt = totalRamKib > 0
                            ? String.format(Locale.US, " · Slots %.2f GiB", totalRamKib / (1024.0 * 1024.0))
                            : "";
                    metricRamSub.setText(String.format(Locale.US, "%.2f GiB %s%s",
                            sysAvailKib / (1024.0 * 1024.0), I18n.tr("free", "tersedia"), slotsTxt));
                }
            } else if (totalRamKib > 0) {
                metricRamVal.setText(String.format(Locale.US, "%.0f MiB", totalRamKib / 1024.0));
                if (metricRamSub != null) metricRamSub.setText(I18n.tr("Active slots", "Slot aktif"));
            } else {
                metricRamVal.setText("—");
                if (metricRamSub != null) metricRamSub.setText("—");
            }
        }
        if (metricFpsVal != null) {
            metricFpsVal.setText(currentFpsCap + " FPS");
            metricFpsVal.setTextColor(currentFpsCap <= 30 ? theme.accent : theme.textPrimary);
        }
        if (metricTempVal != null) {
            double cpuC = state.optDouble("cpuTempC", -1.0);
            double cpuPct = state.optDouble("cpuUsagePct", -1.0);
            double batC = state.optDouble("batTempC", -1.0);
            int batPct = state.optInt("batteryPct", -1);
            String cStr = cpuC > 0 ? String.format(Locale.US, "%.0f°C", cpuC) : "—";
            String uStr = cpuPct >= 0 ? String.format(Locale.US, " · %.0f%%", cpuPct) : "";
            metricTempVal.setText(cStr + uStr);
            if (cpuC >= 65.0 || batC >= 43.0) {
                metricTempVal.setTextColor(theme.danger);
            } else if (cpuC >= 52.0 || batC >= 40.0) {
                metricTempVal.setTextColor(theme.secondary);
            } else {
                metricTempVal.setTextColor(theme.textPrimary);
            }
            if (metricTempSub != null) {
                String bStr = batC > 0 ? String.format(Locale.US, "Bat %.0f°C", batC) : "Bat —";
                if (batPct >= 0) bStr += " · " + batPct + "%";
                metricTempSub.setText(bStr);
            }
        }

        boolean afkRunning = runningCount > 0 || overlayActive || currentTrimSeconds > 0
                || currentAfkMinutes > 0 || watchdogActive || currentWebhookMinutes > 0;
        if (afkRunning && (android.os.Build.VERSION.SDK_INT < 33 || checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)) {
            String nTitle = "IdleDeck · " + resumedCount + "/" + slotArr.length() + I18n.tr(" active", " aktif")
                    + (overlayActive ? " · Mini" : "");
            String nSub = currentFpsCap + " FPS · Trim "
                    + formatTrim(currentTrimSeconds)
                    + " · Anti-AFK " + (currentAfkMinutes > 0 ? currentAfkMinutes + "m" : "Off");
            AfkNotification.show(this, nTitle, nSub);
        } else {
            AfkNotification.cancel(this);
        }

        String counterText = slotArr.length() + I18n.tr(" slots · ", " slot · ") + runningCount + I18n.tr(" running", " jalan");
        if (!counterText.equals(renderedSlotsCounter)) {
            renderedSlotsCounter = counterText;
            slotsCounter.setText(counterText);
        }

        int ovActiveInt = overlayActive ? 1 : 0;
        if (ovActiveInt != renderedOverlayActive) {
            renderedOverlayActive = ovActiveInt;
            if (btnMiniMonitor != null && btnHideAll != null) {
                btnMiniMonitor.setText(overlayActive
                        ? I18n.tr("Mini Monitor: On", "Mini Monitor: Aktif")
                        : I18n.tr("Mini Monitor: Off", "Mini Monitor: Mati"));
                btnMiniMonitor.setBackground(roundedBox(
                        overlayActive ? theme.accent : theme.cardAlt,
                        overlayActive ? 0 : theme.border, 10));
                btnMiniMonitor.setTextColor(overlayActive ? theme.accentText : theme.textPrimary);
                btnHideAll.setText(overlayActive ? "Semua ke Mini" : "Hide All");
            }
        }

        int autoDockInt = autoDockEnabled ? 1 : 0;
        if (autoDockInt != renderedAutoDock) {
            renderedAutoDock = autoDockInt;
            if (btnAutoDock != null) {
                btnAutoDock.setText(autoDockEnabled ? "Auto-Ke Mini: Aktif" : "Auto-Ke Mini: Mati");
                btnAutoDock.setBackground(roundedBox(
                        autoDockEnabled ? theme.accent : theme.cardAlt,
                        autoDockEnabled ? 0 : theme.border, 10));
                btnAutoDock.setTextColor(autoDockEnabled ? theme.accentText : theme.textPrimary);
            }
        }

        if (currentOverlayPreset != renderedOverlayPreset) {
            renderedOverlayPreset = currentOverlayPreset;
            if (overlayPresetButtons[0] != null) {
                for (int i = 0; i < overlayPresetButtons.length; i++) {
                    boolean active = (i == currentOverlayPreset);
                    overlayPresetButtons[i].setBackground(roundedBox(
                            active ? theme.accent : theme.cardAlt,
                            active ? 0 : theme.border, 10));
                    overlayPresetButtons[i].setTextColor(active ? theme.accentText : theme.textPrimary);
                }
            }
        }

        int selCount = countValidSelected();
        if (selCount != renderedSelectedCount) {
            renderedSelectedCount = selCount;
            if (btnBatchLaunch != null) {
                btnBatchLaunch.setText("Launch & Join Split Screen (" + Math.min(2, selCount) + " slot)");
            }
        }

        JSONArray wdUsers = state.optJSONArray("watchdogUsers");
        int wdCount = wdUsers != null ? wdUsers.length() : 0;
        int wdKey = watchdogActive ? (100 + wdCount) : 0;
        if (wdKey != renderedWatchdogActive) {
            renderedWatchdogActive = wdKey;
            if (watchdogStatus != null && btnWatchdogToggle != null) {
                if (watchdogActive) {
                    watchdogStatus.setText("Watchdog Auto-Rejoin: Aktif (" + wdCount + " slot · cek 30 detik)");
                    watchdogStatus.setTextColor(theme.success);
                    btnWatchdogToggle.setText("Matikan Watchdog");
                    btnWatchdogToggle.setBackground(roundedBox(theme.dangerBg, theme.danger, 10));
                    btnWatchdogToggle.setTextColor(theme.danger);
                } else {
                    watchdogStatus.setText("Watchdog Auto-Rejoin: Mati");
                    watchdogStatus.setTextColor(theme.textMuted);
                    btnWatchdogToggle.setText("Aktifkan Watchdog");
                    btnWatchdogToggle.setBackground(roundedBox(theme.cardAlt, theme.border, 10));
                    btnWatchdogToggle.setTextColor(theme.textPrimary);
                }
            }
        }

        if (currentAfkMinutes != renderedAfkMinutes) {
            renderedAfkMinutes = currentAfkMinutes;
            for (int i = 0; i < afkIntervalButtons.length; i++) {
                boolean active = (AFK_INTERVALS[i] == currentAfkMinutes);
                afkIntervalButtons[i].setBackground(roundedBox(
                        active ? theme.accent : theme.cardAlt,
                        active ? 0 : theme.border, 10));
                afkIntervalButtons[i].setTextColor(active ? theme.accentText : theme.textPrimary);
            }
        }

        if (currentAfkMode != renderedAfkMode) {
            renderedAfkMode = currentAfkMode;
            for (int i = 0; i < afkModeButtons.length; i++) {
                boolean active = (i == currentAfkMode);
                afkModeButtons[i].setBackground(roundedBox(
                        active ? theme.accent : theme.cardAlt,
                        active ? 0 : theme.border, 10));
                afkModeButtons[i].setTextColor(active ? theme.accentText : theme.textPrimary);
            }
        }

        if (currentWebhookMinutes != renderedWebhookMinutes) {
            renderedWebhookMinutes = currentWebhookMinutes;
            for (int i = 0; i < webhookIntervalButtons.length; i++) {
                boolean active = (WEBHOOK_INTERVALS[i] == currentWebhookMinutes);
                webhookIntervalButtons[i].setBackground(roundedBox(
                        active ? theme.accent : theme.cardAlt,
                        active ? 0 : theme.border, 10));
                webhookIntervalButtons[i].setTextColor(active ? theme.accentText : theme.textPrimary);
            }
        }

        if (currentFpsCap != renderedFpsCap) {
            renderedFpsCap = currentFpsCap;
            for (int i = 0; i < fpsButtons.length; i++) {
                if (fpsButtons[i] == null) continue;
                boolean active = (FPS_OPTIONS[i] == currentFpsCap);
                fpsButtons[i].setBackground(roundedBox(
                        active ? theme.accent : theme.cardAlt,
                        active ? 0 : theme.border, 10));
                fpsButtons[i].setTextColor(active ? theme.accentText : theme.textPrimary);
            }
            if (fpsInput != null && !fpsInput.hasFocus()) {
                fpsInput.setText(String.valueOf(currentFpsCap));
            }
        }

        if (currentTrimSeconds != renderedTrimSeconds) {
            renderedTrimSeconds = currentTrimSeconds;
            for (int i = 0; i < trimButtons.length; i++) {
                boolean active = (TRIM_INTERVALS[i] == currentTrimSeconds);
                trimButtons[i].setBackground(roundedBox(
                        active ? theme.accent : theme.cardAlt,
                        active ? 0 : theme.border, 10));
                trimButtons[i].setTextColor(active ? theme.accentText : theme.textPrimary);
            }
        }
    }

    private int countValidSelected() {
        int c = 0;
        for (int uid : knownSlotIds) {
            if (selectedUsers.contains(uid)) c++;
        }
        return c;
    }

    private void rebuildSlotCards(JSONArray slotArr) {
        slotsContainer.removeAllViews();
        slotViewMap.clear();

        if (slotArr.length() == 0) {
            LinearLayout empty = new LinearLayout(this);
            empty.setOrientation(LinearLayout.VERTICAL);
            empty.setBackground(roundedBox(theme.card, theme.border, 14));
            int p = dp(14);
            empty.setPadding(p, p, p, p);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(8);
            slotsContainer.addView(empty, lp);

            TextView tv = new TextView(this);
            tv.setText("Belum ada profil Android dengan com.roblox.client terdeteksi.");
            tv.setTextSize(13);
            tv.setTextColor(theme.textMuted);
            empty.addView(tv);
            return;
        }

        for (int i = 0; i < slotArr.length(); i++) {
            JSONObject s = slotArr.optJSONObject(i);
            if (s == null) continue;
            final int uid = s.optInt("userId");
            final String defaultName = s.optString("defaultName", "Slot " + uid);
            final String pkgName = s.optString("pkg", "com.roblox.client");
            final boolean isCustomSlot = s.optBoolean("isCustom", false);

            SlotViews sv = new SlotViews();
            sv.card = new LinearLayout(this);
            sv.card.setOrientation(LinearLayout.VERTICAL);
            sv.card.setBackground(roundedBox(theme.card, theme.border, 14));
            int p = dp(12);
            sv.card.setPadding(p, dp(10), p, dp(11));
            LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            cardLp.topMargin = dp(8);
            slotsContainer.addView(sv.card, cardLp);

            LinearLayout top = new LinearLayout(this);
            top.setOrientation(LinearLayout.HORIZONTAL);
            top.setGravity(Gravity.CENTER_VERTICAL);
            sv.card.addView(top);

            sv.check = new CheckBox(this);
            sv.check.setChecked(selectedUsers.contains(uid));
            sv.check.setButtonTintList(ColorStateList.valueOf(theme.accent));
            sv.check.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                @Override
                public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                    if (isChecked) selectedUsers.add(uid);
                    else selectedUsers.remove(uid);
                    saveSelectedUsers();
                    renderedSelectedCount = countValidSelected();
                    if (btnBatchLaunch != null) {
                        btnBatchLaunch.setText("Launch & Join Split Screen (" + Math.min(2, renderedSelectedCount) + " slot)");
                    }
                }
            });
            top.addView(sv.check);

            sv.alias = new TextView(this);
            sv.lastAlias = getSlotAlias(uid, defaultName);
            sv.alias.setText(sv.lastAlias);
            sv.alias.setTextSize(15);
            sv.alias.setTypeface(Typeface.DEFAULT_BOLD);
            sv.alias.setTextColor(theme.textPrimary);
            sv.alias.setPadding(dp(4), dp(2), dp(6), dp(2));
            sv.alias.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showRenameAliasDialog(uid, defaultName);
                }
            });
            top.addView(sv.alias);

            sv.userTag = new TextView(this);
            sv.userTag.setText("Slot #" + (i + 1));
            sv.userTag.setTextSize(11);
            sv.userTag.setTypeface(Typeface.DEFAULT_BOLD);
            sv.userTag.setTextColor(theme.accent);
            sv.userTag.setBackground(roundedBox(theme.cardAlt, theme.border, 6));
            sv.userTag.setPadding(dp(7), dp(2), dp(7), dp(2));
            top.addView(sv.userTag);

            TextView renameTag = new TextView(this);
            renameTag.setText("Rename");
            renameTag.setTextSize(11);
            renameTag.setTypeface(Typeface.DEFAULT_BOLD);
            renameTag.setTextColor(theme.textMuted);
            renameTag.setBackground(roundedBox(theme.cardAlt, theme.border, 6));
            renameTag.setPadding(dp(8), dp(2), dp(8), dp(2));
            LinearLayout.LayoutParams renameLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            renameLp.leftMargin = dp(6);
            renameTag.setOnClickListener(v -> showRenameAliasDialog(uid, defaultName));
            top.addView(renameTag, renameLp);

            View spacer = new View(this);
            top.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

            sv.ram = new TextView(this);
            sv.ram.setText("—");
            sv.lastRam = "—";
            sv.ram.setTextSize(13);
            sv.ram.setTypeface(Typeface.DEFAULT_BOLD);
            sv.ram.setTextColor(theme.textPrimary);
            top.addView(sv.ram);

            LinearLayout mid = makeRow(sv.card, 4);
            sv.dot = new View(this);
            LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(8), dp(8));
            dotLp.rightMargin = dp(6);
            mid.addView(sv.dot, dotLp);

            sv.status = new TextView(this);
            sv.status.setTextSize(12);
            sv.status.setTextColor(theme.textMuted);
            mid.addView(sv.status, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            sv.lastTrim = new TextView(this);
            sv.lastTrim.setTextSize(11);
            sv.lastTrim.setTextColor(theme.textMuted);
            mid.addView(sv.lastTrim);

            LinearLayout actions = makeRow(sv.card, 8);
            sv.btnShow = makeActionButton(actions, "Show", theme.accent, theme.accentText, 0, 36,
                    new Runnable() {
                        @Override
                        public void run() {
                            invoke(Protocol.OP_SHOW, uid, "", false);
                        }
                    });
            sv.btnHide = makeActionButton(actions, "Hide", theme.cardAlt, theme.textPrimary, theme.border, 36,
                    new Runnable() {
                        @Override
                        public void run() {
                            invoke(Protocol.OP_HIDE, uid, "", false);
                        }
                    });
            sv.btnTrim = makeActionButton(actions, "Pad", theme.secondary, theme.secondaryText, 0, 36,
                    new Runnable() {
                        @Override
                        public void run() {
                            showRemotePadDialog(uid, getSlotAlias(uid, defaultName));
                        }
                    });
            sv.btnStop = makeActionButton(actions, "Stop", theme.dangerBg, theme.danger, theme.danger, 36,
                    new Runnable() {
                        @Override
                        public void run() {
                            final String aliasNow = getSlotAlias(uid, defaultName);
                            confirm("Tutup " + aliasNow + "?",
                                    "Sesi game pada slot ini akan dihentikan.",
                                    new Runnable() {
                                        @Override
                                        public void run() {
                                            prefs.edit().remove("armed_"+uid).apply(); if(tiles.get(uid)!=null) tiles.get(uid).seen=false; invoke(Protocol.OP_STOP, uid, "", false);
                                        }
                                    });
                        }
                    });

            if (isCustomSlot) {
                LinearLayout customRow = makeRow(sv.card, 6);
                TextView pkgTv = new TextView(this);
                pkgTv.setText(pkgName);
                pkgTv.setTextSize(10);
                pkgTv.setTextColor(theme.textMuted);
                customRow.addView(pkgTv, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

                Button btnRemoveCustom = new Button(this);
                btnRemoveCustom.setText("Hapus paket dari semua slot");
                btnRemoveCustom.setAllCaps(false);
                btnRemoveCustom.setTextSize(11);
                btnRemoveCustom.setTypeface(Typeface.DEFAULT_BOLD);
                btnRemoveCustom.setTextColor(theme.danger);
                btnRemoveCustom.setStateListAnimator(null);
                btnRemoveCustom.setBackground(roundedBox(theme.dangerBg, theme.danger, 8));
                btnRemoveCustom.setPadding(dp(10), 0, dp(10), 0);
                btnRemoveCustom.setMinWidth(0);
                btnRemoveCustom.setMinimumWidth(0);
                btnRemoveCustom.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        flashTap(v);
                        customPackages.remove(pkgName);
                        saveCustomPackages();
                        invoke(Protocol.OP_SET_CUSTOM_PKGS, 0, customPackagesJsonArray().toString(), false);
                    }
                });
                customRow.addView(btnRemoveCustom, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, dp(28)));
            }

            slotViewMap.put(uid, sv);
        }
    }

    private LinearLayout gridMetricsHost;
    private static final int GRID = 3;
    private final Map<Integer, Tile> tiles = new HashMap<>();
    private final ExecutorService previewWorker = Executors.newSingleThreadExecutor();

    private Tile focusedTile;
    private LiveTexture enlarged;
    private Board board;
    private LinearLayout gridBar, viewBar;
    private TextView gridTitle, viewerName;
    private Button fitAll;
    private int gridScroll;
    private boolean largeTiles;

    private static class Tile {
        LiveTexture image;
        LinearLayout card, controls;
        TextView title, status, hint;
        Button fit, full;
        boolean virtual, container,nativeApp,live,seen; int user,failures; long missing,retry,stable,homeSince; String note;
        int w, h;
        int display = -1;
        int hits, tries, tapX, tapY;
        long nextTry, lastDialog;
        int slot;
    }

    // Zoom the existing card in place. A slot keeps its SurfaceTexture and VD
    // throughout navigation, including a rapid series of next/previous taps.
    private final class Board extends ViewGroup {
        private int cols, cw, ch;
        Board() { super(MainActivity.this); setClipChildren(true); }
        @Override protected void onMeasure(int ws, int hs) {
            int width = MeasureSpec.getSize(ws);
            int gap = dp(8);
            cols = largeTiles ? (width >= dp(680) ? 2 : 1)
                    : getChildCount()>4 && width>=dp(900) ? 3 : width>=dp(520) ? 2 : 1;
            int rows = (getChildCount() + cols - 1) / cols;
            cw = Math.max(1, (width - (cols - 1) * gap) / cols);
            int available = contentScroll.getHeight();
            if (available <= 0) available = getResources().getDisplayMetrics().heightPixels - dp(130);
            int bar = focusedTile == null ? gridBar.getMeasuredHeight() : viewBar.getMeasuredHeight();
            int room = Math.max(dp(140), available - bar - dp(10));
            ch = cw * 9 / 16 + dp(54);
            if (!largeTiles && rows == 2 && cols >= 2)
                ch = Math.min(ch, Math.max(dp(166), (room - gap) / 2));
            for (int i = 0; i < getChildCount(); i++) {
                View child = getChildAt(i);
                boolean focus = focusedTile != null && child == focusedTile.card;
                child.measure(MeasureSpec.makeMeasureSpec(focus ? width : cw, MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(focus ? room : ch, MeasureSpec.EXACTLY));
            }
            setMeasuredDimension(width, focusedTile == null ? rows * (ch + gap) : room);
        }
        @Override protected void onLayout(boolean changed, int l, int top, int r, int b) {
            for (int i = 0; i < getChildCount(); i++) {
                View child = getChildAt(i);
                Tile tile = (Tile) child.getTag();
                int pos = knownSlotIds.indexOf(tile.slot);
                int x = tile == focusedTile ? 0 : (pos % cols) * (cw + dp(8));
                if (tile != focusedTile && cols == 3 && getChildCount() == 5 && pos >= 3)
                    x += (cw + dp(8)) / 2;
                int y = tile == focusedTile ? 0 : (pos / cols) * (ch + dp(8));
                child.layout(x, y, x + child.getMeasuredWidth(), y + child.getMeasuredHeight());
            }
        }
    }

    private Button compactButton(LinearLayout bar, String label, boolean primary, int width, Runnable action) {
        Button b = makeActionButton(bar, label, primary ? theme.accent : theme.cardAlt,
                primary ? theme.accentText : theme.textPrimary, primary ? 0 : theme.border, 38, action);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(width), dp(40));
        lp.leftMargin = dp(6);
        b.setLayoutParams(lp);
        b.setSingleLine();
        b.setPadding(0, 0, 0, 0);
        return b;
    }

    private TextView flexTitle(LinearLayout row, String label) {
        TextView name = makeSectionTitle(row, label);
        name.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        name.setSingleLine();
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        return name;
    }

    private void buildGrid(JSONArray slots) {
        stopPreview();
        closeViewer();
        tiles.clear();
        LinearLayout grid = tabContainers[GRID];
        grid.removeAllViews();
        gridBar = makeRow(grid, 4);
        gridTitle = flexTitle(gridBar, "Live Grid");
        gridTitle.setTextSize(18);
        holdStopAll = new HoldButton(this);
        holdStopAll.setIdleText(I18n.tr("Stop All", "Stop Semua"));
        holdStopAll.setHoldingText(I18n.tr("Hold 1.2s…", "Tahan 1.2d…"));
        holdStopAll.setTextSizeSp(12);
        holdStopAll.applyTheme(theme, dp(10), Math.max(1, dp(1)));
        holdStopAll.setOnConfirmedListener(() -> {
            disableGuard();
            invoke(Protocol.OP_STOP_ALL, 0, "", false);
        });
        LinearLayout.LayoutParams holdLp = new LinearLayout.LayoutParams(dp(104), dp(40));
        holdLp.leftMargin = dp(6);
        gridBar.addView(holdStopAll, holdLp);
        guardButton=compactButton(gridBar,I18n.tr("Recover", "Pulih"),false,84,this::guardDialog);
        paintGuard();
        largeTiles = prefs.getBoolean("largeTiles", false);
        Button auto = compactButton(gridBar, "Reconnect", false, 110, () -> {});
        auto.setText(autoReconnect() ? "Reconnect ✓" : "Reconnect –");
        auto.setBackground(roundedBox(autoReconnect() ? theme.successBg : theme.cardAlt, autoReconnect() ? theme.successBorder : theme.border, 10));
        auto.setTextColor(autoReconnect() ? theme.success : theme.textPrimary);
        auto.setOnClickListener(v -> {
            boolean enabled = !autoReconnect();
            prefs.edit().putBoolean("grid_reconnect",enabled).apply();
            reconnectQueue.reset();
            auto.setText(enabled ? "Reconnect ✓" : "Reconnect –");
            auto.setBackground(roundedBox(enabled ? theme.successBg : theme.cardAlt, enabled ? theme.successBorder : theme.border, 10));
            auto.setTextColor(enabled ? theme.success : theme.textPrimary);
            for (Tile tile : tiles.values()) tile.hits=tile.tries=0;
            Toast.makeText(this, enabled
                    ? I18n.tr("Auto-Reconnect active while Live Grid is open", "Reconnect otomatis aktif saat Live Grid terbuka")
                    : I18n.tr("Auto-Reconnect disabled", "Reconnect otomatis mati"), Toast.LENGTH_SHORT).show();
        });
        Button zoom = compactButton(gridBar, largeTiles ? I18n.tr("Compact", "Ringkas") : I18n.tr("Expand", "Perbesar"), false, 86, () -> {});
        zoom.setOnClickListener(v -> {
            largeTiles = !largeTiles;
            prefs.edit().putBoolean("largeTiles", largeTiles).apply();
            zoom.setText(largeTiles ? I18n.tr("Compact", "Ringkas") : I18n.tr("Expand", "Perbesar"));
            board.requestLayout();
            contentScroll.scrollTo(0, 0);
        });
        compactButton(gridBar, "Join All", false, 84, this::startJoinAll);
        fitAll = compactButton(gridBar, "Fit All", true, 94, this::toggleFitAll);
        viewBar = makeRow(grid, 4);
        viewerName = flexTitle(viewBar, "");
        compactButton(viewBar,I18n.tr("Friend", "Teman"),false,78,this::learnFriend);
        compactButton(viewBar,"Game",false,72,this::learnGame);
        compactButton(viewBar, "‹", false, 56, () -> stepViewer(-1)).setContentDescription("Previous slot");
        compactButton(viewBar, "›", false, 56, () -> stepViewer(1)).setContentDescription("Next slot");
        compactButton(viewBar, I18n.tr("Close", "Tutup"), true, 78, this::closeViewer);
        viewBar.setVisibility(View.GONE);
        board = new Board();
        LinearLayout.LayoutParams boardParams = new LinearLayout.LayoutParams(-1, -2);
        boardParams.topMargin = dp(6);
        grid.addView(board, boardParams);
        for (int i = 0; i < slots.length(); i++) {
            JSONObject slot = slots.optJSONObject(i);
            if (slot == null) continue;
            int id = slot.optInt("userId");
            Tile t = new Tile();
            t.slot = id;
            tiles.put(id, t);
            LinearLayout card = t.card = new LinearLayout(this);
            card.setTag(t);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackground(roundedBox(theme.card, theme.border, 16));
            card.setPadding(dp(6), dp(6), dp(6), dp(6));
            board.addView(card, new ViewGroup.LayoutParams(-1, -1));
            android.widget.FrameLayout stage = new android.widget.FrameLayout(this);
            stage.setBackground(roundedBox(theme.isLight ? 0xFF18181B : 0xFF050507, theme.border, 10));
            stage.setClipToOutline(true);
            card.addView(stage, new LinearLayout.LayoutParams(-1, 0, 1));
            t.image = new LiveTexture(this, previewWorker, () -> t.hint.setVisibility(View.GONE));
            stage.addView(t.image, -1, -1);
            t.hint = new TextView(this);
            t.hint.setGravity(Gravity.CENTER);
            t.hint.setTextSize(13);
            t.hint.setTextColor(theme.textMuted);
            stage.addView(t.hint, -1, -1);
            LinearLayout actions = t.controls = makeRow(card, 6);
            LinearLayout info = new LinearLayout(this);
            info.setOrientation(LinearLayout.VERTICAL);
            info.setPadding(dp(5), 0, 0, 0);
            actions.addView(info, new LinearLayout.LayoutParams(0, -2, 1));
            t.title = makeSectionTitle(info, "");
            t.title.setSingleLine(); t.title.setTextColor(theme.textPrimary); t.title.setTextSize(13);
            final String tileDefaultName = slot.optString("defaultName", "Slot " + id);
            info.setOnClickListener(v -> showRenameAliasDialog(id, tileDefaultName));
            info.setContentDescription("Ubah nama " + tileDefaultName);
            t.title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            t.status = makeMutedNote(info, "", 1);
            t.status.setSingleLine();
            t.status.setEllipsize(android.text.TextUtils.TruncateAt.END);
            t.fit = compactButton(actions, "Fit clone", false, 78, () -> {
                if (t.virtual && !t.container) { sessionDialog(t,slot); return; }
                if (!t.fit.isEnabled() || batchRunning()) return;
                t.fit.setEnabled(false);
                t.fit.setText("Membuka…");
                invoke(Protocol.OP_FIT, id, "", false);
            });
            t.full = compactButton(actions, "Full view", true, 82, () -> openViewer(t));
            stage.setOnClickListener(v -> {
                if (focusedTile != null) return;
                if (t.virtual && !t.container) openViewer(t); else t.fit.performClick();
            });
            t.image.setOnTouchListener((v, event) -> {
                if (focusedTile != t) return false;
                if (event.getActionMasked() == MotionEvent.ACTION_DOWN)
                    v.getParent().requestDisallowInterceptTouchEvent(true);
                return viewerTouch(v, event);
            });
        }
        startPreview();
    }

    private IBinder queueRemote;
    private Shizuku.UserServiceArgs queueArgs;
    private boolean inBatch, fittingSlot;
    private String gridSummary = "Live Grid";
    private boolean batchRunning() { return inBatch; }

    private final ServiceConnection queueConn = new ServiceConnection() {
        public void onServiceConnected(ComponentName name, IBinder binder) {
            if (isDestroyed()) return;
            queueRemote = binder;
            RemoteBridge.setQueueBinder(binder);
            queueRequest(FitQueue.STATUS);
        }
        public void onServiceDisconnected(ComponentName name) {
            queueRemote = null;
            RemoteBridge.setQueueBinder(null);
            inBatch = false;
            RemoteBridge.setBatchFitting(false);
            showBatch("");
        }
    };

    private void bindQueue() {
        if (queueRemote != null && queueRemote.isBinderAlive()) return;
        queueArgs = new Shizuku.UserServiceArgs(new ComponentName(this, FitQueue.class))
                .daemon(true).processNameSuffix("fitqueue").version(3);
        try { Shizuku.bindUserService(queueArgs, queueConn); }
        catch (Throwable e) { showBatch("Fit All belum terhubung"); }
    }

    private void toggleFitAll() {
        if (queueRemote == null) { bindQueue(); return; }
        queueRequest(inBatch ? FitQueue.CANCEL : FitQueue.START);
    }

    private final Runnable batchCheck = () -> queueRequest(FitQueue.STATUS);

    private void queueRequest(int code) {
        handler.removeCallbacks(batchCheck);
        if (isDestroyed() || queueRemote == null) return;
        Parcel req = Parcel.obtain(), rep = Parcel.obtain();
        try {
            req.writeInterfaceToken(FitQueue.TOKEN);
            if (code == FitQueue.START) req.writeStrongBinder(remote);
            // The queue binder only reads flags and starts a worker, never waits for a launch.
            queueRemote.transact(code, req, rep, 0);
            rep.readException();
            boolean previous = inBatch;
            inBatch = rep.readInt() == 1;
            RemoteBridge.setBatchFitting(inBatch);
            String note = rep.readString();
            showBatch(note);
            if (isResumedNow && (inBatch || previous)) invoke(Protocol.OP_STATUS, 0, "", true);
            if (isResumedNow && inBatch) handler.postDelayed(batchCheck, 1500);
            if (previous && !inBatch) {
                android.widget.Toast.makeText(this, note, android.widget.Toast.LENGTH_SHORT).show();
                if (guarding()) {
                    long now = android.os.SystemClock.elapsedRealtime();
                    joinAllPending = true;
                    joinAllChecked.clear();
                    guardAfter = now + 3000;
                    checkAfter = 0;
                    handler.removeCallbacks(guardTick);
                    handler.postDelayed(guardTick, 3200);
                }
            }
        } catch (Exception error) {
            queueRemote = null;
            inBatch = false;
            showBatch("Ketuk Fit All untuk menyambung ulang");
        } finally { req.recycle(); rep.recycle(); }
    }

    private void showBatch(String message) {
        if (fitAll == null) return;
        boolean en = inBatch || (!fittingSlot && !knownSlotIds.isEmpty());
        fitAll.setEnabled(en);
        fitAll.setText(inBatch ? "Batal" : "Fit All");
        fitAll.setBackground(roundedBox(en ? theme.accent : theme.cardAlt, en ? 0 : theme.border, 10));
        fitAll.setTextColor(en ? theme.accentText : theme.textMuted);
        gridTitle.setText(message.isEmpty() ? gridSummary : message);
    }

    private void updateBatch(JSONArray slots) {
        int active = 0;
        fittingSlot = false;
        for (int i = 0; i < slots.length(); i++) {
            JSONObject s = slots.optJSONObject(i);
            if (s == null) continue;
            fittingSlot |= s.optBoolean("fitting");
            if (s.optBoolean("onVd") && !s.optBoolean("containerOnly")) active++;
        }
        gridSummary = "Live Grid   ·   " + active + " / " + slots.length() + " aktif";
        if (!inBatch) showBatch("");
    }

    private void updateTile(JSONObject s) {
        int id = s.optInt("userId");
        Tile t = tiles.get(id);
        if (t == null) return;
        String title = getSlotAlias(id, s.optString("defaultName"));
        if (!title.contentEquals(t.title.getText())) t.title.setText(title);
        boolean virtual = s.optBoolean("onVd");
        int display = s.optInt("displayId", -1);
        if (t.virtual != virtual || t.display != display) {
            t.hits=t.tries=0;
            t.nextTry=0; reconnectQueue.remove(t.slot);
            t.display = display;
            t.virtual = virtual;
            t.image.stop();
            t.hint.setVisibility(View.VISIBLE);
            if (t == focusedTile) closeViewer();
        }
        t.status.setText(s.optBoolean("containerOnly") && s.optInt("taskId", -1) >= 0
                ? "Buka Roblox di klon" : s.optString("displayKind"));
        t.status.setTextColor(virtual ? theme.success : theme.textMuted);
        t.w = s.optInt("frameW", 320);
        t.h = s.optInt("frameH", 240);
        t.container = s.optBoolean("containerOnly");
        t.nativeApp="com.roblox.client".equals(s.optString("pkg")); t.user=s.optInt("androidUserId");
        t.live=s.optInt("pid",-1)>0 && !t.container;
        if(t.live) t.seen=true;
        if(guarding()&&prefs.getBoolean("armed_"+id,false))t.seen=true;
        if(guarding()&&t.live&&!prefs.getBoolean("armed_"+id,false))prefs.edit().putBoolean("armed_"+id,true).apply();
        if(!t.live && t.seen && t.missing==0)t.missing=android.os.SystemClock.elapsedRealtime();
        if(t.live)t.missing=0;else t.stable=0;
        t.status.setTextColor(t.live ? theme.success : theme.textMuted);
        if(t.virtual && t.live)t.status.setText("●  "+Math.max(t.w,t.h)+" × "+Math.min(t.w,t.h)+"   ·   "+s.optInt("ramKib")/1024+" MiB");
        if(t.note!=null && guarding())t.status.setText(t.note);
        t.full.setEnabled(virtual);
        t.full.setAlpha(virtual ? 1f : .45f);
        t.full.setBackground(roundedBox(virtual ? theme.accent : theme.cardAlt, virtual ? 0 : theme.border, 10));
        t.full.setTextColor(virtual ? theme.accentText : theme.textMuted);
        boolean fitting = s.optBoolean("fitting");
        String fitText = fitting ? "Membuka…" : virtual && !t.container ? "Opsi" : "Fit clone";
        if (!fitText.contentEquals(t.fit.getText())) t.fit.setText(fitText);
        boolean canFit = !batchRunning() && !fitting;
        t.fit.setEnabled(canFit);
        t.fit.setAlpha(canFit ? 1f : .6f);
        t.image.setVisibility(virtual ? View.VISIBLE : View.INVISIBLE);
        t.hint.setText(virtual ? "Menghubungkan…" : "＋  Fit clone");
        if (!virtual) t.hint.setVisibility(View.VISIBLE);
        routeTile(t);
    }

    private final ExecutorService touchWorker = Executors.newSingleThreadExecutor();
    private MotionEvent lastTouch;
    private int gestureSlot, gestureDisplay;
    private long lastMoveTime, lastTouchError;
    private final android.graphics.Matrix toDisplay = new android.graphics.Matrix();

    private void forwardTouch(MotionEvent event) {
        forwardTouch(event, gestureSlot, gestureDisplay);
    }
    private void forwardTouch(MotionEvent event, int gestureSlot, int gestureDisplay) {
        final IBinder binder = remote;
        final int slot = gestureSlot, display = gestureDisplay;
        if (binder == null || touchWorker.isShutdown()) return;
        MotionEvent copy = MotionEvent.obtainNoHistory(event);
        touchWorker.execute(() -> {
            Parcel data = Parcel.obtain(), result = Parcel.obtain();
            try {
                data.writeInterfaceToken(Protocol.TOKEN);
                data.writeInt(slot);
                data.writeInt(display);
                copy.writeToParcel(data, 0);
                if (binder.transact(Protocol.TRANSACTION_TOUCH, data, result, 0)) {
                    result.readException();
                    if (result.readInt() == 1) return;
                }
            } catch (android.os.RemoteException | RuntimeException ignored) {
            } finally {
                data.recycle();
                result.recycle();
                copy.recycle();
            }
            handler.post(() -> {
                long now = android.os.SystemClock.elapsedRealtime();
                if (isResumedNow && focusedTile != null && now - lastTouchError > 3000) {
                    lastTouchError = now;
                    Toast.makeText(this, "Sentuhan ditolak. Cek layar virtual dan Shizuku.", Toast.LENGTH_SHORT).show();
                }
            });
        });
    }

    private JSONObject sessionPrefs() {
        try { return new JSONObject(prefs.getString("sessionOptions","{}")); }
        catch (Exception invalid) { return new JSONObject(); }
    }
    private JSONObject sessionOption(int id) {
        JSONObject cfg=sessionPrefs().optJSONObject(String.valueOf(id));
        return cfg==null ? new JSONObject() : cfg;
    }
    private android.widget.Spinner choices(LinearLayout body,String[] labels,int selected) {
        android.widget.Spinner s=new android.widget.Spinner(this);
        s.setAdapter(new android.widget.ArrayAdapter<String>(this,android.R.layout.simple_spinner_dropdown_item,labels));
        s.setSelection(Math.max(0,Math.min(labels.length-1,selected)));
        body.addView(s,-1,dp(48));
        return s;
    }
    private void sessionDialog(Tile t,JSONObject slot) {
        int id=t.slot;
        final String defaultName=slot.optString("defaultName","Slot "+id);
        final String baseLabel=baseSlotLabel(defaultName);
        final String savedAlias=prefs.getString(KEY_ALIAS_PREFIX+id,"");
        final boolean initialPrefixed=isPrefixedAlias(defaultName,savedAlias);
        JSONObject cfg=sessionOption(id);
        boolean nativeApp="com.roblox.client".equals(slot.optString("pkg"));
        ScrollView scroll=new ScrollView(this);
        LinearLayout box=new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20),dp(8),dp(20),dp(12));
        scroll.addView(box);
        TextView summary=new TextView(this);
        long last=prefs.getLong("attempt_time_"+id,0);
        summary.setText((t.virtual && !t.container ? "Roblox terbuka · status game belum terverifikasi" : t.status.getText())
                +"\nPercobaan reconnect: "+prefs.getInt("attempts_"+id,0)
                +(last==0?"":" · terakhir "+android.text.format.DateFormat.format("dd/MM HH:mm",last))
                +"\nMengubah resolusi dapat memuat ulang game slot ini.");
        box.addView(summary);
        EditText aliasInput=new EditText(this);
        aliasInput.setSingleLine(true);
        aliasInput.setHint(I18n.tr("Account name (e.g. AccountA -> " + baseLabel + " (AccountA))",
                "Nama akun (mis. AccountA -> " + baseLabel + " (AccountA))"));
        aliasInput.setText(extractAccountInput(defaultName,savedAlias));
        LinearLayout.LayoutParams aliasLp=new LinearLayout.LayoutParams(-1,-2);
        aliasLp.topMargin=dp(8);
        box.addView(aliasInput,aliasLp);
        CheckBox keepPrefix=new CheckBox(this);
        keepPrefix.setText("Format otomatis: "+baseLabel+" (nama akun)");
        keepPrefix.setChecked(initialPrefixed);
        box.addView(keepPrefix);
        TextView aliasPreview=new TextView(this);
        aliasPreview.setTextSize(12);
        Runnable updateAliasPreview=()->{
            String formatted=formatSlotAlias(defaultName,aliasInput.getText().toString(),keepPrefix.isChecked());
            aliasPreview.setText("Tampil sebagai: "+(formatted.isEmpty()?defaultName:formatted));
        };
        updateAliasPreview.run();
        aliasInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s,int st,int c,int a) {}
            @Override public void onTextChanged(CharSequence s,int st,int b,int c) {}
            @Override public void afterTextChanged(Editable s) { updateAliasPreview.run(); }
        });
        keepPrefix.setOnCheckedChangeListener((b,chk)->updateAliasPreview.run());
        box.addView(aliasPreview);
        android.widget.Spinner size=choices(box,Protocol.SESSION_NAMES,cfg.optInt("size"));
        CheckBox paused=new CheckBox(this);
        paused.setText("Jeda Reconnect dan Watchdog slot ini");
        paused.setChecked(cfg.optBoolean("paused"));
        box.addView(paused);
        int[] waits={30,45,60,120,300};
        int wi=1;
        for(int i=0;i<waits.length;i++) if(waits[i]==cfg.optInt("delay",45)) wi=i;
        android.widget.Spinner delay=choices(box,new String[]{"Jeda 30 detik","Jeda 45 detik","Jeda 1 menit","Jeda 2 menit","Jeda 5 menit"},wi);
        android.widget.Spinner limit=choices(box,new String[]{"1 percobaan","2 percobaan","3 percobaan","4 percobaan","5 percobaan"},cfg.optInt("limit",3)-1);
        EditText game=new EditText(this);
        game.setSingleLine(true);
        game.setHint("Place ID atau tautan Roblox · kosong mengikuti Batch");
        game.setText(cfg.optString("game"));
        if (nativeApp) box.addView(game);
        else {
            TextView notice=new TextView(this);
            notice.setText("Klon memakai login sendiri. Gunakan Teman dan Game di Full view untuk menyiapkan Pulih.");
            box.addView(notice);
        }
        AlertDialog.Builder builder=new AlertDialog.Builder(this).setTitle("Sesi · "+t.title.getText())
                .setView(scroll).setNegativeButton("Batal",null).setPositiveButton("Simpan",null);
        if (nativeApp) builder.setNeutralButton("Simpan & buka",null);
        AlertDialog dialog=builder.show();
        View.OnClickListener save=v->{
            boolean open=v==dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
            String raw=game.getText().toString().trim();
            String link=Protocol.normalizeJoinUri(raw.isEmpty() && open ? prefs.getString(KEY_LAST_URI,"") : raw);
            if (!raw.isEmpty() || open) {
                android.net.Uri u=android.net.Uri.parse(link);
                String host=u.getHost()==null?"":u.getHost().toLowerCase(java.util.Locale.US);
                if (!("roblox".equals(u.getScheme()) || ("https".equals(u.getScheme()) && (host.equals("roblox.com") || host.endsWith(".roblox.com"))))) {
                    game.setError("Gunakan Place ID atau tautan Roblox"); return;
                }
            }
            try {
                String formattedAlias=formatSlotAlias(defaultName,aliasInput.getText().toString(),keepPrefix.isChecked());
                applyAndSyncAlias(id,defaultName,formattedAlias);
                JSONObject all=sessionPrefs();
                cfg.put("size",size.getSelectedItemPosition()).put("limit",limit.getSelectedItemPosition()+1)
                        .put("delay",waits[delay.getSelectedItemPosition()]).put("paused",paused.isChecked()).put("game",raw);
                all.put(String.valueOf(id),cfg);
                prefs.edit().putString("sessionOptions",all.toString()).apply();
                t.hits=t.tries=0; t.nextTry=0; reconnectQueue.remove(t.slot);
                invoke(Protocol.OP_SESSION_SETTINGS,id,all.toString(),false);
                if (open) invoke(Protocol.OP_JOIN_SLOT,id,link,false);
                dialog.dismiss();
            } catch (Exception ex) { showMessage("Opsi sesi",ex.getMessage()); }
        };
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(save);
        if(nativeApp) dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(save);
    }

    private Button guardButton;
    private Tile learning, recovering;
    private long guardAfter, deadline, checkAfter, netSince;
    private int step;
    private boolean busyFrame,restoredGuard,usingBackup;
    private void restoreGuard(long now){
        if(restoredGuard||tiles.isEmpty())return;
        restoredGuard=true;
        guardAfter=Math.max(guardAfter, Math.min(now+30000,prefs.getLong("nextGuard",0)));
        for(Tile t:tiles.values()){
            long age=now-prefs.getLong("attemptAt"+t.slot,-999999);
            if(age>=0&&age<180000){
                t.failures=prefs.getInt("attemptsGuard"+t.slot,0);
                t.retry=now+Math.max(0,45000-age);
            }
            if(t.slot==prefs.getInt("pendingGuard",-1)&&age>=0&&age<125000){
                recovering=t;deadline=now+125000-age;step=0;
                reportGuard(t,"Melanjutkan pemulihan");
            }
        }
    }
    private String server(){return prefs.getString("guardLink","");}
    private boolean guarding(){return !server().isEmpty();}
    private boolean gridAwake(){
        return isResumedNow && getWindow().getDecorView().isShown() &&
            getSystemService(android.os.PowerManager.class).isInteractive() &&
            !getSystemService(android.app.KeyguardManager.class).isKeyguardLocked() && !editingGuard;
    }
    private boolean editingGuard;
    private boolean guardBusy(){return recovering!=null;}
    private void updateKeepScreenOn() {
        Window w = getWindow();
        if (w == null) return;
        if (activeTab == GRID && (guarding() || autoReconnect())) {
            w.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            w.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
    }

    private void paintGuard(){
        if(guardButton==null)return;
        boolean on=guarding();
        guardButton.setText(on ? I18n.tr("Recover ✓", "Pulih ✓") : I18n.tr("Recover", "Pulih"));
        guardButton.setBackground(roundedBox(on ? theme.successBg : theme.cardAlt, on ? theme.successBorder : theme.border, 10));
        guardButton.setTextColor(on ? theme.success : theme.textPrimary);
        updateKeepScreenOn();
    }
    private void disableGuard(){
        for(Tile t:tiles.values())prefs.edit().remove("armed_"+t.slot).apply(); prefs.edit().remove("guardLink").remove("guardArt").remove("guardFace").remove("backupFace").remove("backupArt").remove("candidateFace").remove("pendingGuard").apply();recovering=null;learning=null;paintGuard();
        for(Tile t:tiles.values())t.note=null;
    }
    private void hintGuard(String msg){Toast.makeText(this,msg,Toast.LENGTH_LONG).show();}
    private static final String KEY_GUARD_USERNAMES = "guardUsernames";
    private boolean joinAllPending = false;
    private final java.util.Set<Integer> joinAllChecked = new java.util.HashSet<>();
    private int userTryIdx = 0;
    private long nativeJoinReadyAt = 0;
    private int searchHitIdx = 0;

    private List<String> guardUsernames() {
        List<String> out = new ArrayList<>();
        String raw = prefs.getString(KEY_GUARD_USERNAMES, "");
        if (raw == null) return out;
        for (String part : raw.split("[,\\s]+")) {
            String u = part.trim().replaceFirst("^@+", "").replaceAll("[^A-Za-z0-9_]", "");
            if (u.length() >= 3 && u.length() <= 20 && !out.contains(u)) {
                out.add(u);
            }
        }
        return out;
    }

    private void startJoinAll() {
        if (server().isEmpty() && guardUsernames().isEmpty()) {
            guardDialog();
            hintGuard("Isi Link VIP & Username terlebih dahulu");
            return;
        }
        for (Tile t : tiles.values()) {
            t.retry = 0;
            t.failures = 0;
            t.homeSince = 0;
            if (t.live && t.virtual) t.seen = true;
        }
        recovering = null;
        resetFriendCursor();
        joinAllPending = true;
        joinAllChecked.clear();
        guardAfter = 0;
        checkAfter = 0;
        handler.removeCallbacks(guardTick);
        handler.post(guardTick);
        hintGuard("Join All dimulai (Utama: VIP · BlackBox64: Username)");
    }

    private void guardDialog(){
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(8), dp(18), dp(4));

        TextView lbl1 = new TextView(this);
        lbl1.setText("Link VIP / Private Server (Utama & XSpace):");
        lbl1.setTextSize(12);
        lbl1.setTextColor(theme.textMuted);
        box.addView(lbl1);

        android.widget.EditText field=new android.widget.EditText(this);
        field.setSingleLine();field.setHint("https://www.roblox.com/share?code=...&type=Server");
        field.setInputType(129);field.setText(server());
        if (field.getText().toString().trim().isEmpty()) {
            field.setText(prefs.getString(KEY_LAST_URI, ""));
        }
        box.addView(field);

        TextView lbl2 = new TextView(this);
        lbl2.setText("Username Target (pakai @username asli, pisah koma):");
        lbl2.setTextSize(12);
        lbl2.setTextColor(theme.textMuted);
        lbl2.setPadding(0, dp(10), 0, 0);
        box.addView(lbl2);

        android.widget.EditText userField=new android.widget.EditText(this);
        userField.setSingleLine();
        userField.setHint(I18n.tr("Example: @username1, @username2", "Contoh: @username1, @username2"));
        userField.setText(prefs.getString(KEY_GUARD_USERNAMES, ""));
        box.addView(userField);

        AlertDialog dlg=new AlertDialog.Builder(this).setTitle("Pulihkan Sesi & Auto-Join")
            .setMessage("Alur otomatis setelah Fit All atau saat Roblox tertutup karena RAM rendah:\n• Utama → join via Link VIP\n• BlackBox64 → cari Username (lalu cadangan teman online bila kosong/offline).")
            .setView(box).setPositiveButton("Aktifkan",null).setNegativeButton("Matikan",(d,w)->disableGuard())
            .setNeutralButton("Tutup",null).show();
        editingGuard=true;dlg.setOnDismissListener(d->editingGuard=false);
        dlg.getButton(-1).setOnClickListener(v->{
            String raw=field.getText().toString().trim();
            if(raw.matches("[a-fA-F0-9]{32}"))raw="https://www.roblox.com/share?code="+raw+"&type=Server";
            String link=Protocol.normalizeJoinUri(raw);
            if(link.isEmpty()){
                field.setError("Gunakan link Share server Roblox, privateServerLinkCode, Place ID, atau kode 32 karakter");return;}
            String usersRaw=userField.getText().toString().trim();
            if(watchdogActive){
                prefs.edit().putBoolean(KEY_WATCHDOG_ENABLED, false).apply();
                watchdogActive = false;
                try {
                    JSONObject off = new JSONObject();
                    off.put("enabled", false);
                    off.put("users", new JSONArray());
                    off.put("uri", link);
                    invoke(Protocol.OP_SET_WATCHDOG, 0, off.toString(), false);
                } catch (Exception ignored) {}
            }
            if(!server().isEmpty()&&!server().equals(link))prefs.edit().remove("guardArt").remove("guardFace").remove("backupFace").remove("backupArt").remove("candidateFace").apply();
            prefs.edit().putString("guardLink",link).putString(KEY_LAST_URI,link).putString(KEY_GUARD_USERNAMES,usersRaw).remove("pendingGuard").putBoolean("guardV2",true).apply();
            for(Tile t:tiles.values()){prefs.edit().putBoolean("armed_"+t.slot,t.live).apply();t.seen=t.live;t.failures=0;t.note=null;t.missing=0;t.homeSince=0;}
            netSince=0;recovering=null;resetFriendCursor();paintGuard();dlg.dismiss();
        });
    }
    private void learnFriend(){
        if(focusedTile==null){hintGuard("Pilih slot di beranda Roblox");return;}
        learning=focusedTile;hintGuard("Ketuk bagian tengah avatar teman di baris Friends.");
    }
    private void captureGuard(Tile t,java.util.function.Consumer<int[]> action){
        if(busyFrame||!isResumedNow||activeTab!=GRID||t.image==null)return;
        final int id=t.display;
        android.graphics.Rect area=t.image.captureBounds(id);if(area==null)return;
        android.graphics.Bitmap b=android.graphics.Bitmap.createBitmap(320,180,android.graphics.Bitmap.Config.ARGB_8888);
        busyFrame=true;
        try{android.view.PixelCopy.request(getWindow(),area,b,result->{
            busyFrame=false;
            if(result!=0||!isResumedNow||activeTab!=GRID||lastTouch!=null||tiles.get(t.slot)!=t||
                !t.live||!t.virtual||id!=t.display||!area.equals(t.image.captureBounds(id)))return;
            int[] p=new int[57600];b.getPixels(p,0,320,0,0,320,180);action.accept(p);
        },handler);}catch(RuntimeException ex){busyFrame=false;}
    }
    private void guardTap(Tile t,int x,int y){
        long now=android.os.SystemClock.uptimeMillis();
        for(int a:new int[]{0,1}){
            MotionEvent ev=MotionEvent.obtain(now,now,a,t.w/2f+(x-160)*Math.min(t.w/320f,t.h/180f),t.h/2f+(y-90)*Math.min(t.w/320f,t.h/180f),0);
            ev.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);forwardTouch(ev,t.slot,t.display);ev.recycle();
        }
    }
    private void sampleFriend(Tile t,int x,int y){
        captureGuard(t,p->{
            if(focusedTile!=t||!JoinVision.home(p)||x<52||x>306||y<55||y>119){
                hintGuard("Pilih avatar dari beranda Roblox. Coba Teman lagi.");return;}
            prefs.edit().putString("candidateFace",JoinVision.face(p,x,y)).apply();
            guardTap(t,x,y);hintGuard("Jika sesuai, tekan Game di atas saat dialog Join muncul.");
        });
    }
    private void learnGame(){
        Tile t=focusedTile;if(t==null||!prefs.contains("candidateFace")){hintGuard("Tandai Teman dahulu");return;}
        captureGuard(t,p->{
            int pos=JoinVision.buttonPos(p);
            if(focusedTile!=t||pos<0){hintGuard("Dialog Join belum terbaca");return;}
            int bx=pos%320,by=pos/320;
            String candidate=prefs.getString("candidateFace","");
            android.content.SharedPreferences.Editor ed=prefs.edit();
            if(prefs.contains("guardFace")&&JoinVision.diff(candidate,prefs.getString("guardFace",""))>30)
                ed.putString("backupFace",prefs.getString("guardFace","")).putString("backupArt",prefs.getString("guardArt",""));
            ed.putString("guardFace",candidate).putString("guardArt",JoinVision.art(p,bx,by)).remove("candidateFace").apply();
            hintGuard("Pola tersimpan. Tutup Full view untuk kembali ke grid.");
            guardTap(t,bx,by);
        });
    }
    private void reportGuard(Tile t,String msg){
        t.note=msg;t.status.setText(msg);android.util.Log.i("IdleDeckGuard",t.slot+" "+msg);
    }
    private int friendTryIdx = 0;
    private int searchWait = 0;
    private boolean triedCalibratedPrimary = false, triedCalibratedBackup = false;
    private int homeProbeIdx = 0;

    private void resetFriendCursor(){
        friendTryIdx = 0;
        userTryIdx = 0;
        searchHitIdx = 0;
        searchWait = 0;
        triedCalibratedPrimary = false;
        triedCalibratedBackup = false;
    }

    private boolean hasPendingNative(long now){
        for(Tile n:tiles.values()){
            if(!n.nativeApp || sessionOption(n.slot).optBoolean("paused")) continue;
            if(n.seen && !n.live && n.failures < sessionOption(n.slot).optInt("limit",3)) return true;
            if(n.live && n.homeSince > 0) return true;
            if(joinAllPending && n.live && n.virtual && !joinAllChecked.contains(n.slot)) return true;
        }
        return false;
    }

    private void endGuard(Tile t,String msg){
        reportGuard(t,msg);recovering=null;resetFriendCursor();
        long now=android.os.SystemClock.elapsedRealtime();
        if(t.nativeApp && (msg.contains("server") || msg.contains("Server"))){
            nativeJoinReadyAt = now + 12000L;
        }
        prefs.edit().remove("pendingGuard").putLong("nextGuard",now+15000).apply();
        t.retry=now+Math.max(20000L,sessionOption(t.slot).optInt("delay",45)*1000L);guardAfter=now+15000;
        handler.postDelayed(()->{if(msg.equals(t.note))t.note=null;},30000);
    }
    private final Runnable guardTick=new Runnable(){
        public void run(){
            if(!isResumedNow)return;
            handler.postDelayed(this,recovering!=null&&recovering.nativeApp&&step==2?400:2000);
            if(!guarding()||activeTab!=GRID||focusedTile!=null||remote==null||batchRunning()||lastTouch!=null||!gridAwake())return;
            long now=android.os.SystemClock.elapsedRealtime();
            if(!onlineForReconnect()){
                netSince=0;
                if(recovering!=null){
                    deadline += 2000L;
                    reportGuard(recovering,"Menunggu WiFi/internet...");
                }
                return;
            }
            if(netSince==0)netSince=now;
            if(now-netSince<(joinAllPending?2000:10000)||now<guardAfter||now<checkAfter||fittingSlot)return;
            restoreGuard(now);if(recovering==null){
                // Pass 1: recover Native Roblox slots first (direct Private Server link)
                // Pass 2: recover Cloner & Multiverse slots after (Username / Friend Join sees Native in server!)
                for (int pass = 0; pass < 2; pass++) {
                    boolean wantNative = (pass == 0);
                    if(!wantNative && hasPendingNative(now)) break;
                    for(Tile t:tiles.values()){
                        if(t.live){if(t.stable==0)t.stable=now;if(now-t.stable>180000)t.failures=0;continue;}
                        t.stable=0;
                        if(t.nativeApp != wantNative) continue;
                        if(!t.seen||sessionOption(t.slot).optBoolean("paused")||t.missing==0||now-t.missing<10000||
                            now<t.retry||t.failures>=sessionOption(t.slot).optInt("limit",3))continue;
                        recovering=t;step=0;deadline=now+145000;checkAfter=now+10000;resetFriendCursor();
                        t.failures++;
                        prefs.edit().putInt("pendingGuard",t.slot).putInt("attemptsGuard"+t.slot,t.failures)
                            .putLong("attemptAt"+t.slot,now).apply();
                        reportGuard(t,"Memulihkan · #"+t.failures);
                        invoke(Protocol.OP_FIT,t.slot,"",false);return;
                    }
                }
                // Home-stuck / Join-All probe: catch live virtual slots on Roblox Home
                if(!tiles.isEmpty()){
                    java.util.List<Tile> list=new java.util.ArrayList<>(tiles.values());
                    // Prioritize native slots first during joinAllPending
                    list.sort((a,b)->Boolean.compare(b.nativeApp,a.nativeApp));
                    Tile probe = null;
                    if(joinAllPending){
                        for(Tile cand:list){
                            if(joinAllChecked.contains(cand.slot)) continue;
                            if(cand.virtual&&cand.live&&!cand.container&&!sessionOption(cand.slot).optBoolean("paused")&&now>=cand.retry){
                                probe=cand; break;
                            }
                        }
                        if(probe==null){
                            joinAllPending=false;
                            joinAllChecked.clear();
                        }
                    }else{
                        probe=list.get((homeProbeIdx++) % list.size());
                    }
                    final Tile targetProbe = probe;
                    if(targetProbe!=null && !targetProbe.nativeApp && (hasPendingNative(now) || now < nativeJoinReadyAt)){
                        return;
                    }
                    if(targetProbe!=null&&targetProbe.virtual&&targetProbe.live&&!targetProbe.container&&!sessionOption(targetProbe.slot).optBoolean("paused")&&now>=targetProbe.retry){
                        captureGuard(targetProbe,p->{
                            if(recovering!=null||!guarding()||!gridAwake()||batchRunning())return;
                            long tnow=android.os.SystemClock.elapsedRealtime();
                            if(joinAllPending) joinAllChecked.add(targetProbe.slot);
                            if(JoinVision.home(p)){
                                if(joinAllPending){
                                    targetProbe.homeSince=0;
                                    recovering=targetProbe;step=1;deadline=tnow+90000;checkAfter=tnow+500;resetFriendCursor();
                                    reportGuard(targetProbe,targetProbe.nativeApp?"Join VIP...":"Join Username...");
                                }else if(targetProbe.homeSince==0){
                                    targetProbe.homeSince=tnow;
                                }else if(tnow-targetProbe.homeSince>=20000){
                                    targetProbe.homeSince=0;
                                    recovering=targetProbe;step=1;deadline=tnow+90000;checkAfter=tnow+1000;resetFriendCursor();
                                    reportGuard(targetProbe,"Di beranda · rejoin...");
                                }
                            }else{
                                targetProbe.homeSince=0;
                                int bpos = !targetProbe.nativeApp ? JoinVision.buttonPos(p) : -1;
                                if(bpos>=0){
                                    int bx=bpos%320, by=bpos/320;
                                    boolean ok=true;
                                    if(!JoinVision.isDrawerJoin(bpos) && prefs.contains("guardArt")){
                                        String art=JoinVision.art(p,bx,by);
                                        ok=JoinVision.diff(art,prefs.getString("guardArt",""))<=34
                                            || (prefs.contains("backupArt")&&JoinVision.diff(art,prefs.getString("backupArt",""))<=34);
                                    }
                                    if(ok){
                                        guardTap(targetProbe,bx,by);
                                        reportGuard(targetProbe,"Tap Join tertunda");
                                    }else{
                                        invoke(Protocol.OP_SEND_INPUT,targetProbe.slot,"back",false);
                                        reportGuard(targetProbe,"Tutup popup game lain");
                                    }
                                }else if(JoinVision.isAddFriendsPage(p)){
                                    invoke(Protocol.OP_SEND_INPUT,targetProbe.slot,"back",false);
                                    reportGuard(targetProbe,"Kembali dari Add Friends...");
                                }
                            }
                        });
                    }
                }
                return;
            }
            Tile t=recovering;
            if(tiles.get(t.slot)!=t||sessionOption(t.slot).optBoolean("paused")){recovering=null;resetFriendCursor();return;}
            if(now>=deadline){endGuard(t,"Periksa sesi");return;}
            if(!t.live&&!fittingSlot&&t.missing>0&&now-t.missing>16000&&now>deadline-60000){endGuard(t,"Gagal mulai · jeda");return;}
            if(!t.virtual||!t.live)return;
            if(step==0){step=1;checkAfter=now+8000;reportGuard(t,"Menunggu beranda");return;}
            captureGuard(t,p->{
                if(recovering!=t||focusedTile!=null||!guarding()||!gridAwake()||batchRunning()||sessionOption(t.slot).optBoolean("paused"))return;
                if(JoinVision.home(p) && JoinVision.hasErrorBanner(p)){
                    guardTap(t,58,55);
                    checkAfter=now+4000;
                    reportGuard(t,"Refresh beranda...");
                    return;
                }
                if(t.nativeApp){
                    if(step==1&&JoinVision.home(p)){
                        checkAfter=now+500;
                        invoke(Protocol.OP_JOIN_SLOT,t.slot,server(),false);
                        step=2;checkAfter=now+350;handler.removeCallbacks(this);handler.postDelayed(this,500);reportGuard(t,"Permintaan server");
                    }else if(step==2){
                        if(JoinVision.chooser(p)){
                            guardTap(t,t.user==999?202:118,80);endGuard(t,"Link server dikirim");
                        }else if(!JoinVision.home(p)&&now>checkAfter+3500){
                            endGuard(t,"Masuk server");
                        }else if(now>checkAfter+12000)endGuard(t,"Cek server");
                    }
                }else if(step==11){
                    // On Add Friends / Search for people screen: proven rotation-aware tap + atomic typeenter
                    java.util.List<String> names=guardUsernames();
                    if(userTryIdx>=names.size()){step=1;checkAfter=now+1000;return;}
                    String uname=names.get(userTryIdx);
                    guardTap(t,160,7);
                    handler.postDelayed(()->invoke(Protocol.OP_SEND_INPUT,t.slot,"typeenter:"+uname,false),800);
                    searchHitIdx=0;
                    searchWait=0;
                    step=12;checkAfter=now+5000;
                    reportGuard(t,"Ketik @"+uname+"...");
                }else if(step==12){
                    // Verify search left the default Add Friends page so we never tap Friend Requests / People You May Know
                    java.util.List<String> names=guardUsernames();
                    String uname=userTryIdx<names.size()?names.get(userTryIdx):"user";
                    if(!JoinVision.isSearchResultsPage(p)){
                        if(searchWait<4){
                            searchWait++;
                            checkAfter=now+2000;
                            return;
                        }
                        guardTap(t,199,11);
                        handler.postDelayed(()->guardTap(t,16,7),700);
                        userTryIdx++;
                        searchHitIdx=0;
                        searchWait=0;
                        step=1;checkAfter=now+2200;
                        reportGuard(t,"Cari @"+uname+" dilewati");
                        return;
                    }
                    java.util.List<Integer> hits=JoinVision.findSearchResults(p);
                    if(searchHitIdx < Math.min(3, hits.size())){
                        int hit=hits.get(searchHitIdx++);
                        guardTap(t,hit%320,hit/320);
                        step=13;checkAfter=now+2800;
                        reportGuard(t,"Cek @"+uname+" #"+searchHitIdx+"...");
                    }else{
                        guardTap(t,199,11);
                        handler.postDelayed(()->guardTap(t,16,7),700);
                        userTryIdx++;
                        searchHitIdx=0;
                        searchWait=0;
                        step=1;checkAfter=now+2500;
                        reportGuard(t,"@"+uname+" offline, coba cadangan...");
                    }
                }else if(step==13){
                    // User profile / popup: look for blue Join button, else back to search results for next match
                    java.util.List<String> names=guardUsernames();
                    String uname=userTryIdx<names.size()?names.get(userTryIdx):"user";
                    int pos=JoinVision.buttonPos(p);
                    if(pos>=0){
                        int bx=pos%320, by=pos/320;
                        if(!JoinVision.isDrawerJoin(pos) && prefs.contains("guardArt")){
                            String art=JoinVision.art(p,bx,by);
                            boolean okMain=JoinVision.diff(art,prefs.getString("guardArt",""))<=34;
                            boolean okBak=prefs.contains("backupArt")&&JoinVision.diff(art,prefs.getString("backupArt",""))<=34;
                            if(!okMain && !okBak){
                                invoke(Protocol.OP_SEND_INPUT,t.slot,"back",false);
                                step=12;checkAfter=now+1800;
                                reportGuard(t,"Beda game, cek hasil lain...");
                                return;
                            }
                        }
                        guardTap(t,bx,by);
                        endGuard(t,"Join @"+uname);
                    }else if(now>checkAfter+4000){
                        invoke(Protocol.OP_SEND_INPUT,t.slot,"back",false);
                        step=12;checkAfter=now+1800;
                        reportGuard(t,"Tidak in-game, cek hasil lain...");
                    }
                }else if(step==1){
                    if(!JoinVision.home(p)){
                        if(now>checkAfter+4000){
                            if(JoinVision.isSearchResultsPage(p)){
                                guardTap(t,199,11);
                            }else{
                                guardTap(t,16,7);
                            }
                            checkAfter=now+2200;
                        }
                        return;
                    }
                    java.util.List<String> names=guardUsernames();
                    if(!names.isEmpty()){
                        // STRICT username mode: ONLY search configured target usernames, never tap random Home friends.
                        if(userTryIdx < names.size()){
                            String uname=names.get(userTryIdx);
                            int af=JoinVision.findAddFriends(p);
                            guardTap(t,af%320,af/320);
                            step=11;checkAfter=now+2200;
                            reportGuard(t,"Cari @"+uname+"...");
                            return;
                        }
                        endGuard(t,"Target belum online");
                        return;
                    }
                    // Fallback ONLY when Username Target field is left blank
                    int hit=-1;
                    usingBackup=false;
                    if(!triedCalibratedPrimary && prefs.contains("guardFace")){
                        triedCalibratedPrimary=true;
                        hit=JoinVision.find(p,prefs.getString("guardFace",""));
                    }
                    if(hit<0 && !triedCalibratedBackup && prefs.contains("backupFace")){
                        triedCalibratedBackup=true;
                        hit=JoinVision.find(p,prefs.getString("backupFace",""));
                        if(hit>=0) usingBackup=true;
                    }
                    if(hit<0){
                        java.util.List<Integer> online=JoinVision.findOnlineFriends(p);
                        if(friendTryIdx < online.size()){
                            hit=online.get(friendTryIdx++);
                            usingBackup=false;
                            guardTap(t,hit%320,hit/320);step=2;checkAfter=now+3500;
                            reportGuard(t,"Coba teman #"+friendTryIdx+"...");
                            return;
                        }
                        resetFriendCursor();
                        checkAfter=now+8000;
                        reportGuard(t,"Menunggu teman di server...");
                        return;
                    }
                    guardTap(t,hit%320,hit/320);step=2;checkAfter=now+3500;
                    reportGuard(t,usingBackup?"Coba teman cadangan...":"Mencocokkan server...");
                }else{
                    int pos=JoinVision.buttonPos(p);
                    if(pos<0){
                        if(JoinVision.home(p)){
                            step=1;checkAfter=now+800;
                            reportGuard(t,"Coba teman lain...");
                        }else if(now>checkAfter+4500){
                            invoke(Protocol.OP_SEND_INPUT,t.slot,"back",false);
                            step=1;checkAfter=now+1800;
                            reportGuard(t,"Bukan di game, cek teman lain...");
                        }
                        return;
                    }
                    int bx=pos%320, by=pos/320;
                    if(!JoinVision.isDrawerJoin(pos) && prefs.contains("guardArt")){
                        String art=JoinVision.art(p,bx,by);
                        boolean okMain=JoinVision.diff(art,prefs.getString("guardArt",""))<=34;
                        boolean okBak=prefs.contains("backupArt")&&JoinVision.diff(art,prefs.getString("backupArt",""))<=34;
                        if(!okMain && !okBak){
                            invoke(Protocol.OP_SEND_INPUT,t.slot,"back",false);
                            step=1;checkAfter=now+1800;
                            reportGuard(t,"Game beda, cek teman lain...");
                            return;
                        }
                    }
                    guardTap(t,bx,by);endGuard(t,"Join Private Server");
                }
            });
        }
    };
    private boolean autoReconnect() { return prefs.getBoolean("grid_reconnect",true); }
    private final int[] dialogPixels = new int[320*180];
    private android.graphics.Bitmap dialogFrame;
    private final ReconnectQueue reconnectQueue = new ReconnectQueue();
    private boolean onlineForReconnect() {
        try {
            android.net.ConnectivityManager cm=getSystemService(android.net.ConnectivityManager.class);
            android.net.NetworkCapabilities caps=cm.getNetworkCapabilities(cm.getActiveNetwork());
            return caps!=null && caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED);
        } catch (RuntimeException unavailable) { return false; }
    }
    private int reconnectIndex;
    private boolean readingFrame;
    private final Runnable reconnectCheck = new Runnable() {
        public void run() {
            if (!isResumedNow) return;
            handler.postDelayed(this, 1400);
            if (!autoReconnect() || activeTab!=GRID || remote==null || lastTouch!=null || batchRunning()
                    || tiles.isEmpty()) return;
            Tile t = new java.util.ArrayList<>(tiles.values()).get(reconnectIndex++ % tiles.size());
            if (!t.virtual || t.container || t.display<=0 || t.image==null) return;
            JSONObject cfg = sessionOption(t.slot);
            if (cfg.optBoolean("paused")) return;
            long now=android.os.SystemClock.elapsedRealtime();
            boolean online = onlineForReconnect();
            reconnectQueue.network(online, now);
            if (!online || now<t.nextTry) { t.hits=0; return; }
            if (dialogFrame==null) dialogFrame=android.graphics.Bitmap.createBitmap(320,180,android.graphics.Bitmap.Config.ARGB_8888);
            try {
                if (readingFrame) return;
                final int display = t.display;
                final android.graphics.Rect area = t.image.captureBounds(display);
                if (area==null) { t.hits=0; return; }
                readingFrame=true;
                android.view.PixelCopy.request(getWindow(),area,dialogFrame,status -> {
                readingFrame=false;
                if (status!=android.view.PixelCopy.SUCCESS || !isResumedNow || activeTab!=GRID || !autoReconnect()
                        || lastTouch!=null || !t.virtual || display!=t.display
                        || tiles.get(t.slot)!=t || !area.equals(t.image.captureBounds(display))) {t.hits=0;return;}
                dialogFrame.getPixels(dialogPixels,0,320,0,0,320,180);
                int hit=ReconnectDialog.find(dialogPixels);
                if (hit==0) {
                    reconnectQueue.remove(t.slot);
                    t.hits=0;
                    if (now-t.lastDialog>90000) t.tries=0;
                    return;
                }
                if (now-t.lastDialog>16000 || t.tapX!=hit%320 || t.tapY!=hit/320) t.hits=0;
                t.lastDialog=now; t.tapX=hit%320; t.tapY=hit/320;
                if (guardBusy() || ++t.hits<2 || t.tries>=cfg.optInt("limit",3)) return;
                if (batchRunning() || sessionOption(t.slot).optBoolean("paused")) return;
                long sendTime=android.os.SystemClock.elapsedRealtime();
                reconnectQueue.network(onlineForReconnect(),sendTime);
                if (!reconnectQueue.poll(t.slot,sendTime)) return; guardAfter=sendTime+30000;
                t.hits=0; t.nextTry=sendTime+Math.max(30,cfg.optInt("delay",45))*1000L; t.tries++;
                float scale=Math.min(t.w/320f,t.h/180f);
                float x=t.w*.5f+(t.tapX-160)*scale, y=t.h*.5f+(t.tapY-90)*scale;
                for (int a : new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP}) {
                    MotionEvent ev=MotionEvent.obtain(now,now,a,x,y,0);
                    ev.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
                    forwardTouch(ev,t.slot,t.display);
                    ev.recycle();
                }
                prefs.edit().putInt("attempts_"+t.slot, prefs.getInt("attempts_"+t.slot,0)+1)
                        .putLong("attempt_time_"+t.slot,System.currentTimeMillis()).apply();
                android.util.Log.i("GridReconnect","Reconnect display "+t.display+" attempt "+t.tries);
                Toast.makeText(MainActivity.this,"Reconnect · "+t.title.getText(),Toast.LENGTH_SHORT).show();
                }, handler);
            } catch (RuntimeException ex) { readingFrame=false; t.hits=0; android.util.Log.w("GridReconnect","Frame unavailable",ex); }
        }
    };

    private void cancelTouch() {
        if (lastTouch == null) return;
        lastTouch.setAction(MotionEvent.ACTION_CANCEL);
        forwardTouch(lastTouch);
        lastTouch.recycle();
        lastTouch = null;
    }

    private boolean viewerTouch(View view, MotionEvent event) {
        int action = event.getActionMasked();
        Tile t = focusedTile;
        if (action == MotionEvent.ACTION_DOWN) {
            cancelTouch();
            if (t == null || !t.virtual || enlarged == null
                    || !enlarged.mapDown(event.getX(), event.getY(), toDisplay)) return false;
            if(learning==t){
                float[] pt={event.getX(),event.getY()};toDisplay.mapPoints(pt);learning=null;
                sampleFriend(t,Math.round(160+(pt[0]-t.w/2f)/Math.min(t.w/320f,t.h/180f)),Math.round(90+(pt[1]-t.h/2f)/Math.min(t.w/320f,t.h/180f)));return true;
            }
            gestureSlot = t.slot;
            gestureDisplay = t.display;
        } else if (lastTouch == null) return false;
        if (t == null || gestureSlot != t.slot || gestureDisplay != t.display || !isResumedNow) {
            cancelTouch();
            return true;
        }
        if (action == MotionEvent.ACTION_MOVE && event.getEventTime() - lastMoveTime < 16) return true;
        lastMoveTime = event.getEventTime();
        if (lastTouch != null) lastTouch.recycle();
        lastTouch = MotionEvent.obtainNoHistory(event);
        lastTouch.transform(toDisplay);
        forwardTouch(lastTouch);
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            lastTouch.recycle();
            lastTouch = null;
        }
        return true;
    }

    private void stepViewer(int delta) {
        if (focusedTile == null) return;
        int count = knownSlotIds.size();
        int pos = knownSlotIds.indexOf(focusedTile.slot);
        for (int i = 1; i < count; i++) {
            Tile next = tiles.get(knownSlotIds.get((pos + delta * i + count) % count));
            if (next != null && next.virtual && !next.container) { openViewer(next); return; }
        }
    }

    private void openViewer(Tile t) {
        if (!t.virtual) return;
        cancelTouch();
        if (focusedTile == null) gridScroll = contentScroll.getScrollY();
        else focusedTile.controls.setVisibility(View.VISIBLE);
        focusedTile = t;
        enlarged = t.image;
        t.controls.setVisibility(View.GONE);
        t.card.bringToFront();
        viewerName.setText(t.title.getText());
        gridMetricsHost.setVisibility(View.GONE); if(sideRail!=null) sideRail.setVisibility(View.GONE);
        gridBar.setVisibility(View.GONE);
        if (holdStopAll != null) holdStopAll.setVisibility(View.GONE);
        viewBar.setVisibility(View.VISIBLE);
        contentScroll.scrollTo(0, 0);
        board.requestLayout();
    }

    private void closeViewer() {
        if (focusedTile == null) return;
        cancelTouch();
        focusedTile.controls.setVisibility(View.VISIBLE);
        learning=null; focusedTile = null;
        enlarged = null;
        gridMetricsHost.setVisibility(View.VISIBLE); if(sideRail!=null) sideRail.setVisibility(View.VISIBLE);
        gridBar.setVisibility(View.VISIBLE);
        if (holdStopAll != null) holdStopAll.setVisibility(View.VISIBLE);
        viewBar.setVisibility(View.GONE);
        board.requestLayout();
        board.post(() -> {
            if (activeTab == GRID && focusedTile == null) contentScroll.scrollTo(0, gridScroll);
        });
    }

    @Override public void onBackPressed() {
        if (focusedTile != null) closeViewer();
        else super.onBackPressed();
    }

    private void stopPreview() {
        cancelTouch();
        for (Tile t : tiles.values()) t.image.stop();
    }

    private void routeTile(Tile t) {
        if (!isResumedNow || activeTab != GRID || !t.virtual || remote == null || previewWorker.isShutdown()) {
            t.image.stop();
            return;
        }
        t.image.show(remote, t.slot, t.display, t.w, t.h);
    }

    private void startPreview() {
        for (Tile t : tiles.values()) routeTile(t);
    }

    private void updateSlotCard(JSONObject s) {
        int uid = s.optInt("userId");
        SlotViews sv = slotViewMap.get(uid);
        if (sv == null) return;

        String defaultName = s.optString("defaultName", "User " + uid);
        boolean resumed = s.optBoolean("resumed", false);
        int taskId = s.optInt("taskId", -1);
        int pid = s.optInt("pid", -1);
        int ramKib = s.optInt("ramKib", -1);
        String displayKind = I18n.localizeDisplayKind(s.optString("displayKind", "Belum dibuka"));
        String lastTrim = s.optString("lastTrim", "");

        String aliasNow = getSlotAlias(uid, defaultName);
        if (!aliasNow.equals(sv.lastAlias)) {
            sv.lastAlias = aliasNow;
            sv.alias.setText(aliasNow);
        }

        String ramNow = ramKib > 0 ? String.format(Locale.US, "%.1f MiB", ramKib / 1024.0) : "—";
        if (!ramNow.equals(sv.lastRam)) {
            sv.lastRam = ramNow;
            sv.ram.setText(ramNow);
        }

        String statusText = displayKind + (resumed ? " · RESUMED" : "");
        if (!statusText.equals(sv.lastStatus)) {
            sv.lastStatus = statusText;
            sv.status.setText(statusText);
        }

        int statusColor = resumed ? theme.success : theme.textMuted;
        if (statusColor != sv.lastStatusColor) {
            sv.lastStatusColor = statusColor;
            sv.status.setTextColor(statusColor);
        }

        int dotColor = resumed ? theme.success : (taskId >= 0 ? theme.secondary : theme.border);
        if (dotColor != sv.lastDotColor) {
            sv.lastDotColor = dotColor;
            sv.dot.setBackground(roundedBox(dotColor, 0, 4));
        }

        if (!lastTrim.equals(sv.lastTrimText)) {
            sv.lastTrimText = lastTrim;
            sv.lastTrim.setText(lastTrim);
        }

        String showText = (taskId < 0 || pid <= 0) ? "Buka" : "Show";
        if (!showText.equals(sv.lastShowText)) {
            sv.lastShowText = showText;
            sv.btnShow.setText(showText);
        }

        String hideText = overlayActive ? "Ke Mini" : "Hide";
        if (!hideText.equals(sv.lastHideText)) {
            sv.lastHideText = hideText;
            sv.btnHide.setText(hideText);
        }
    }

    private void pasteInto(EditText target) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm == null || !cm.hasPrimaryClip()) {
            Toast.makeText(this, "Clipboard kosong", Toast.LENGTH_SHORT).show();
            return;
        }
        ClipData clip = cm.getPrimaryClip();
        if (clip != null && clip.getItemCount() > 0) {
            CharSequence text = clip.getItemAt(0).coerceToText(this);
            if (text != null) {
                target.setText(text.toString().trim());
                Toast.makeText(this, "Teks ditempel", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private List<Integer> getOrderedSelectedUsers() {
        List<Integer> out = new ArrayList<>();
        for (int uid : knownSlotIds) {
            if (selectedUsers.contains(uid)) out.add(uid);
        }
        return out;
    }

    private void openAddCloneDialog() {
        final IBinder target = remote;
        if (target == null || !target.isBinderAlive()) {
            connect(true);
            return;
        }
        setStatusPill("Memuat daftar aplikasi terpasang...");
        ipcExecutor.execute(new Runnable() {
            @Override
            public void run() {
                Parcel req = Parcel.obtain();
                Parcel rep = Parcel.obtain();
                String result;
                try {
                    req.writeInterfaceToken(Protocol.TOKEN);
                    req.writeInt(Protocol.OP_LIST_INSTALLED_PKGS);
                    req.writeInt(0);
                    req.writeString("");
                    if (!target.transact(1, req, rep, 0)) {
                        throw new RemoteException("Transaksi binder gagal");
                    }
                    rep.readException();
                    result = rep.readString();
                } catch (Throwable e) {
                    result = "!" + (e.getMessage() != null ? e.getMessage() : e.toString());
                } finally {
                    req.recycle();
                    rep.recycle();
                }

                final String finalRes = result;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (isDestroyed()) return;
                        if (finalRes == null || finalRes.startsWith("!")) {
                            showMessage("Gagal Memuat Aplikasi",
                                    finalRes == null ? "Respons kosong" : finalRes.substring(1));
                            return;
                        }
                        try {
                            JSONArray arr = new JSONArray(finalRes);
                            if (arr.length() == 0) {
                                showMessage("Belum Ada App Klon",
                                        "Pasang paket BlackBox64 (BlackBox64-01..10.apk dari GitHub Releases) terlebih dahulu, lalu ketuk Cek ulang.");
                                return;
                            }
                            final String[] pkgs = new String[arr.length()];
                            final String[] labels = new String[arr.length()];
                            final boolean[] checked = new boolean[arr.length()];
                            PackageManager pm = getPackageManager();
                            for (int i = 0; i < arr.length(); i++) {
                                String pkg = arr.optString(i, "");
                                pkgs[i] = pkg;
                                checked[i] = customPackages.contains(pkg);
                                String appLabel = pkg;
                                try {
                                    ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
                                    CharSequence lbl = pm.getApplicationLabel(ai);
                                    if (lbl != null && lbl.length() > 0) {
                                        appLabel = lbl.toString() + " (" + pkg + ")";
                                    }
                                } catch (Exception ignored) {}
                                labels[i] = appLabel;
                            }

                            new AlertDialog.Builder(MainActivity.this)
                                    .setTitle("Pilih App Klon Roblox (Tanpa Work Profile)")
                                    .setMultiChoiceItems(labels, checked, new DialogInterface.OnMultiChoiceClickListener() {
                                        @Override
                                        public void onClick(DialogInterface dialog, int which, boolean isChecked) {
                                            checked[which] = isChecked;
                                        }
                                    })
                                    .setPositiveButton("Simpan", new DialogInterface.OnClickListener() {
                                        @Override
                                        public void onClick(DialogInterface dialog, int which) {
                                            customPackages.clear();
                                            for (int i = 0; i < pkgs.length; i++) {
                                                if (checked[i]) customPackages.add(pkgs[i]);
                                            }
                                            saveCustomPackages();
                                            invoke(Protocol.OP_SET_CUSTOM_PKGS, 0,
                                                    customPackagesJsonArray().toString(), false);
                                        }
                                    })
                                    .setNegativeButton("Batal", null)
                                    .show();
                        } catch (Exception e) {
                            showMessage("Kesalahan Data", e.getMessage());
                        }
                    }
                });
            }
        });
    }

    private void applyTrimSeconds(int sec) {
        prefs.edit().putInt(KEY_TRIM_SEC, sec).putInt(KEY_TRIM_MIN, sec / 60).apply();
        if (trimInput != null) trimInput.setText(sec > 0 ? String.valueOf(sec) : "");
        invoke(Protocol.OP_SET_TRIM_INTERVAL, sec, "", false);
    }

    private void applyFpsCap(int fps) {
        prefs.edit().putInt(KEY_FPS_CAP, fps).apply();
        if (fpsInput != null) {
            fpsInput.setText(String.valueOf(fps));
        }
        invoke(Protocol.OP_SET_FPS_CAP, fps, "", false);
    }

    private String buildSavedConfigJson() {
        try {
            JSONObject obj = new JSONObject();
            obj.put("vdProfile", Protocol.VD_COMPACT);
            obj.put("overlayPreset", prefs.getInt(KEY_OVERLAY_PRESET, Protocol.OVERLAY_MEDIUM));
            int savedFps = prefs.getInt(KEY_FPS_CAP, 0);
            if (savedFps >= 5 && savedFps <= 120) {
                obj.put("fpsCap", savedFps);
            }
            int savedTrimSec = prefs.contains(KEY_TRIM_SEC)
                    ? prefs.getInt(KEY_TRIM_SEC, 0)
                    : prefs.getInt(KEY_TRIM_MIN, 0) * 60;
            obj.put("trimSeconds", savedTrimSec);
            obj.put("trimMinutes", savedTrimSec / 60);
            obj.put("antiAfkMinutes", prefs.getInt(KEY_AFK_MIN, 0));
            obj.put("antiAfkMode", prefs.getInt(KEY_AFK_MODE, Protocol.AFK_MODE_JUMP));
            obj.put("webhookUrl", prefs.getString(KEY_WEBHOOK_URL, ""));
            obj.put("webhookMinutes", prefs.getInt(KEY_WEBHOOK_MIN, 0));
            obj.put("sessions",sessionPrefs());
            obj.put("watchdogEnabled", prefs.getBoolean(KEY_WATCHDOG_ENABLED, false));
            obj.put("autoDockEnabled", prefs.getBoolean(KEY_AUTO_DOCK, false));
            obj.put("watchdogUri", Protocol.normalizeJoinUri(prefs.getString(KEY_LAST_URI, "")));

            JSONArray wdArr = new JSONArray();
            for (int uid : selectedUsers) wdArr.put(uid);
            obj.put("watchdogUsers", wdArr);

            JSONObject aliases = new JSONObject();
            Map<String, ?> all = prefs.getAll();
            for (Map.Entry<String, ?> e : all.entrySet()) {
                if (e.getKey().startsWith(KEY_ALIAS_PREFIX) && e.getValue() instanceof String) {
                    String uidStr = e.getKey().substring(KEY_ALIAS_PREFIX.length());
                    String val = ((String) e.getValue()).trim();
                    if (uidStr.matches("\\d+") && !val.isEmpty()) {
                        aliases.put(uidStr, val);
                    }
                }
            }
            obj.put("aliases", aliases);
            obj.put("customPackages", customPackagesJsonArray());
            return obj.toString();
        } catch (Exception ignored) {
            return "{}";
        }
    }

    private void sendAntiAfkConfig(int minutes, int mode) {
        prefs.edit().putInt(KEY_AFK_MIN, minutes).putInt(KEY_AFK_MODE, mode).apply();
        try {
            JSONObject obj = new JSONObject();
            obj.put("minutes", minutes);
            obj.put("mode", mode);
            invoke(Protocol.OP_SET_ANTI_AFK, 0, obj.toString(), false);
        } catch (Exception e) {
            showMessage("Gagal", e.getMessage());
        }
    }

    private void sendWebhookConfig(int minutes) {
        String url = webhookInput.getText().toString().trim();
        if (minutes > 0 && url.isEmpty()) {
            showMessage("URL Webhook Kosong", "Tempel URL Discord Webhook Anda terlebih dahulu.");
            return;
        }
        prefs.edit().putString(KEY_WEBHOOK_URL, url).putInt(KEY_WEBHOOK_MIN, minutes).apply();
        try {
            JSONObject obj = new JSONObject();
            obj.put("url", url);
            obj.put("minutes", minutes);
            obj.put("aliases", buildAliasesJson());
            invoke(Protocol.OP_SET_WEBHOOK, 0, obj.toString(), false);
        } catch (Exception e) {
            showMessage("Gagal", e.getMessage());
        }
    }

    private void triggerWebhookTest() {
        String url = webhookInput.getText().toString().trim();
        if (url.isEmpty()) {
            showMessage("URL Webhook Kosong", "Tempel URL Discord Webhook (https://discord.com/api/webhooks/...) terlebih dahulu.");
            return;
        }
        try {
            JSONObject obj = new JSONObject();
            obj.put("url", url);
            obj.put("aliases", buildAliasesJson());
            invoke(Protocol.OP_WEBHOOK_TEST, 0, obj.toString(), false);
        } catch (Exception e) {
            showMessage("Gagal", e.getMessage());
        }
    }

    private void triggerDuoFloatLaunch() {
        List<Integer> targets = getOrderedSelectedUsers();
        if (targets.size() < 2) {
            Toast.makeText(this, "Centang 2 slot (Utama & XSpace) untuk Full + Float", Toast.LENGTH_SHORT).show();
            return;
        }
        String raw = (joinInput != null ? joinInput.getText().toString() : prefs.getString(KEY_LAST_URI, "")).trim();
        String uri = Protocol.normalizeJoinUri(raw);
        if (!raw.isEmpty() && uri.isEmpty()) {
            showMessage("Link Tidak Valid",
                    "Masukkan Place ID (angka), link https://www.roblox.com/games/..., link VIP/Share, atau roblox://...");
            return;
        }
        try {
            JSONObject payload = new JSONObject();
            JSONArray arr = new JSONArray();
            for (int i = 0; i < Math.min(2, targets.size()); i++) arr.put(targets.get(i));
            payload.put("users", arr);
            payload.put("uri", uri);
            invoke(Protocol.OP_DUO_FLOAT_LAUNCH, 0, payload.toString(), false);
        } catch (Exception e) {
            showMessage("Gagal", e.getMessage());
        }
    }

    private void triggerTrioLaunch() {
        String raw = (joinInput != null ? joinInput.getText().toString() : prefs.getString(KEY_LAST_URI, "")).trim();
        String uri = Protocol.normalizeJoinUri(raw);
        if (!raw.isEmpty() && uri.isEmpty()) {
            showMessage("Link Tidak Valid",
                    "Masukkan Place ID (angka), link https://www.roblox.com/games/..., link VIP/Share, atau roblox://...");
            return;
        }
        try {
            JSONObject payload = new JSONObject();
            JSONArray arr = new JSONArray();
            List<Integer> targets = getOrderedSelectedUsers();
            for (int i = 0; i < Math.min(3, targets.size()); i++) arr.put(targets.get(i));
            payload.put("users", arr);
            payload.put("uri", uri);
            invoke(Protocol.OP_TRIO_LAUNCH, 0, payload.toString(), false);
        } catch (Exception e) {
            showMessage("Gagal", e.getMessage());
        }
    }

    private void triggerSplitLaunch() {
        List<Integer> targets = getOrderedSelectedUsers();
        if (targets.size() < 2) {
            Toast.makeText(this, "Centang 2 slot (Utama & XSpace) untuk Split Screen", Toast.LENGTH_SHORT).show();
            return;
        }
        String raw = (joinInput != null ? joinInput.getText().toString() : prefs.getString(KEY_LAST_URI, "")).trim();
        String uri = Protocol.normalizeJoinUri(raw);
        if (!raw.isEmpty() && uri.isEmpty()) {
            showMessage("Link Tidak Valid",
                    "Masukkan Place ID (angka), link https://www.roblox.com/games/..., link VIP/Share, atau roblox://...");
            return;
        }
        try {
            JSONObject payload = new JSONObject();
            JSONArray arr = new JSONArray();
            for (int i = 0; i < Math.min(2, targets.size()); i++) arr.put(targets.get(i));
            payload.put("users", arr);
            payload.put("uri", uri);
            invoke(Protocol.OP_SPLIT_LAUNCH, 0, payload.toString(), false);
        } catch (Exception e) {
            showMessage("Gagal", e.getMessage());
        }
    }

    private void triggerBatchLaunch() {
        List<Integer> targets = getOrderedSelectedUsers();
        if (targets.isEmpty()) {
            Toast.makeText(this, "Centang minimal satu slot terlebih dahulu", Toast.LENGTH_SHORT).show();
            return;
        }
        String raw = (joinInput != null ? joinInput.getText().toString() : prefs.getString(KEY_LAST_URI, "")).trim();
        String uri = Protocol.normalizeJoinUri(raw);
        if (!raw.isEmpty() && uri.isEmpty()) {
            showMessage("Link Tidak Valid",
                    "Masukkan Place ID (angka), link https://www.roblox.com/games/..., link share/private server, atau roblox://...");
            return;
        }
        try {
            JSONObject payload = new JSONObject();
            JSONArray arr = new JSONArray();
            for (int uid : targets) arr.put(uid);
            payload.put("users", arr);
            payload.put("uri", uri);
            invoke(Protocol.OP_BATCH_LAUNCH, 0, payload.toString(), false);
        } catch (Exception e) {
            showMessage("Gagal", e.getMessage());
        }
    }

    private void toggleWatchdog() {
        boolean nextEnable = !watchdogActive; if(nextEnable&&guarding()){hintGuard("Matikan Pulih di Live Grid dahulu");return;}
        List<Integer> targets = getOrderedSelectedUsers();
        if (nextEnable && targets.isEmpty()) {
            Toast.makeText(this, "Centang minimal satu slot untuk dipantau Watchdog", Toast.LENGTH_SHORT).show();
            return;
        }
        prefs.edit().putBoolean(KEY_WATCHDOG_ENABLED, nextEnable).apply();
        String uri = Protocol.normalizeJoinUri((joinInput != null ? joinInput.getText().toString() : prefs.getString(KEY_LAST_URI, "")).trim());
        try {
            JSONObject payload = new JSONObject();
            payload.put("enabled", nextEnable);
            JSONArray arr = new JSONArray();
            for (int uid : targets) arr.put(uid);
            payload.put("users", arr);
            payload.put("uri", uri);
            invoke(Protocol.OP_SET_WATCHDOG, 0, payload.toString(), false);
        } catch (Exception e) {
            showMessage("Gagal", e.getMessage());
        }
    }

    private void showThemeDialog() {
        String[] labels = new String[ThemePalette.ALL.length];
        int checked = 0;
        for (int i = 0; i < ThemePalette.ALL.length; i++) {
            labels[i] = ThemePalette.ALL[i].label;
            if (ThemePalette.ALL[i].id.equals(theme.id)) checked = i;
        }
        new AlertDialog.Builder(this)
                .setTitle(I18n.tr("Select IdleDeck Theme", "Pilih Tema IdleDeck"))
                .setSingleChoiceItems(labels, checked, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        theme = ThemePalette.ALL[which];
                        prefs.edit().putString(KEY_THEME, theme.id).apply();
                        dialog.dismiss();
                        buildUi();
                    }
                })
                .setNegativeButton("Tutup", null)
                .show();
    }

    private void showRenameAliasDialog(final int userId, final String defaultName) {
        final String baseLabel = baseSlotLabel(defaultName);
        final String saved = prefs.getString(KEY_ALIAS_PREFIX + userId, "");
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setHint(I18n.tr("Account name (e.g. AccountA)", "Nama akun (mis. AccountA)"));
        input.setText(extractAccountInput(defaultName, saved));
        input.setSelection(input.getText().length());

        final CheckBox keepPrefix = new CheckBox(this);
        keepPrefix.setText("Format otomatis: " + baseLabel + " (nama akun)");
        keepPrefix.setChecked(isPrefixedAlias(defaultName, saved));

        final TextView preview = new TextView(this);
        preview.setTextSize(12);
        Runnable refreshPreview = () -> {
            String formatted = formatSlotAlias(defaultName, input.getText().toString(), keepPrefix.isChecked());
            preview.setText("Tampil sebagai: " + (formatted.isEmpty() ? defaultName : formatted));
        };
        refreshPreview.run();
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) { refreshPreview.run(); }
        });
        keepPrefix.setOnCheckedChangeListener((btn, checked) -> refreshPreview.run());

        int p = dp(18);
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(p, dp(8), p, 0);
        wrap.addView(input, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams chkLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        chkLp.topMargin = dp(6);
        wrap.addView(keepPrefix, chkLp);
        LinearLayout.LayoutParams prevLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        prevLp.topMargin = dp(4);
        wrap.addView(preview, prevLp);

        new AlertDialog.Builder(this)
                .setTitle("Ubah Nama · " + defaultName)
                .setMessage("Masukkan nama akun agar mudah dibedakan di Live Grid, tab Utama, dan Webhook.")
                .setView(wrap)
                .setPositiveButton("Simpan", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String formatted = formatSlotAlias(defaultName, input.getText().toString(), keepPrefix.isChecked());
                        applyAndSyncAlias(userId, defaultName, formatted);
                    }
                })
                .setNeutralButton("Reset", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        applyAndSyncAlias(userId, defaultName, "");
                    }
                })
                .setNegativeButton("Batal", null)
                .show();
    }

    private void showHistoryDialog() {
        ScrollView sv = new ScrollView(this);
        TextView tv = new TextView(this);
        tv.setText(lastHistoryText);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setTextSize(11);
        int p = dp(16);
        tv.setPadding(p, p, p, p);
        tv.setTextIsSelectable(true);
        sv.addView(tv);

        new AlertDialog.Builder(this)
                .setTitle("Riwayat Aktivitas (Terbaru di Atas)")
                .setView(sv)
                .setPositiveButton("Tutup", null)
                .show();
    }

    private void showRemotePadDialog(final int userId, final String alias) {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int p = dp(16);
        root.setPadding(p, dp(10), p, dp(6));

        TextView hint = new TextView(this);
        hint.setText("Kirim gerak langsung ke Overlay tanpa pindah layar.");
        hint.setTextSize(12);
        hint.setTextColor(theme.textMuted);
        root.addView(hint);

        LinearLayout rowTop = makeRow(root, 12);
        makeActionButton(rowTop, "Maju (W)", theme.cardAlt, theme.textPrimary, theme.border, 40,
                new Runnable() { @Override public void run() { invoke(Protocol.OP_SEND_INPUT, userId, "up", false); } });
        makeActionButton(rowTop, "Loncat", theme.accent, theme.accentText, 0, 40,
                new Runnable() { @Override public void run() { invoke(Protocol.OP_SEND_INPUT, userId, "jump", false); } });
        makeActionButton(rowTop, "Tap Tengah", theme.cardAlt, theme.textPrimary, theme.border, 40,
                new Runnable() { @Override public void run() { invoke(Protocol.OP_SEND_INPUT, userId, "tap", false); } });

        LinearLayout rowMid = makeRow(root, 8);
        makeActionButton(rowMid, "Kiri (A)", theme.cardAlt, theme.textPrimary, theme.border, 40,
                new Runnable() { @Override public void run() { invoke(Protocol.OP_SEND_INPUT, userId, "left", false); } });
        makeActionButton(rowMid, "Mundur (S)", theme.cardAlt, theme.textPrimary, theme.border, 40,
                new Runnable() { @Override public void run() { invoke(Protocol.OP_SEND_INPUT, userId, "down", false); } });
        makeActionButton(rowMid, "Kanan (D)", theme.cardAlt, theme.textPrimary, theme.border, 40,
                new Runnable() { @Override public void run() { invoke(Protocol.OP_SEND_INPUT, userId, "right", false); } });

        LinearLayout rowExtra = makeRow(root, 12);
        makeActionButton(rowExtra, "Trim RAM Slot Ini", theme.secondary, theme.secondaryText, 0, 42,
                new Runnable() { @Override public void run() { invoke(Protocol.OP_TRIM_ONE, userId, "", false); } });

        new AlertDialog.Builder(this)
                .setTitle("Remote Pad · " + alias)
                .setView(root)
                .setPositiveButton("Tutup", null)
                .show();
    }

    private void showFinishAfkDialog() {
        new AlertDialog.Builder(this)
                .setTitle(I18n.tr("Finish AFK (Stop All)", "Selesai AFK (Matikan Semua)"))
                .setMessage(I18n.tr(
                        "All Roblox & Clone apps, Mini Monitor, Auto Trim, Anti-AFK, Watchdog, and Webhook will stop, and screen refresh rate will return to 120 Hz.",
                        "Semua Roblox & App Klon, Mini Monitor, Auto Trim, Anti-AFK, Watchdog, dan Webhook akan dimatikan, lalu refresh rate layar kembali ke 120 Hz."))
                .setPositiveButton(I18n.tr("Stop Now", "Matikan Sekarang"), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        invoke(Protocol.OP_FINISH_AFK, 0, "", false);
                    }
                })
                .setNegativeButton(I18n.tr("Cancel", "Batal"), null)
                .show();
    }

    private void confirm(String title, String message, final Runnable onYes) {
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton(I18n.tr("Continue", "Lanjut"), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        onYes.run();
                    }
                })
                .setNegativeButton(I18n.tr("Cancel", "Batal"), null)
                .show();
    }

    private void showMessage(String title, String message) {
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("OK", null)
                .show();
    }
}
