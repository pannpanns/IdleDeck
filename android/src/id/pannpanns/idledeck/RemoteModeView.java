package id.pannpanns.idledeck;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;

/**
 * Full Android Remote Controller UI (mirrors IdleDeck Desktop functionality on a second Android phone).
 * Does NOT require Shizuku on the controller phone — connects to any IdleDeck Server phone via Wi-Fi or Tailscale.
 */
public final class RemoteModeView implements RemoteClient.Listener {
    public interface HostCallbacks {
        void onSwitchToServerMode();
        void onSelectTheme(ThemePalette palette);
        void onSelectLanguage(String langCode);
    }

    private static final int TAB_GRID = 0;
    private static final int TAB_PHONE = 1;
    private static final int TAB_INVENTORY = 2;
    private static final int TAB_CONNECT = 3;

    private final Activity act;
    private final SharedPreferences prefs;
    private final HostCallbacks callbacks;
    private ThemePalette theme;
    private final RemoteClient client;

    private int activeTab = TAB_CONNECT;
    private boolean directControl = true;
    private Integer fullViewSlotId = null;
    private JSONObject lastState = null;

    // UI references
    private FrameLayout rootOverlay;
    private LinearLayout mainRoot;
    private TextView statusDotText;
    private TextView statusDetail;
    private TextView mSlotsVal, mRamVal, mRamSub, mCpuVal, mCpuSub;
    private final Button[] tabBtns = new Button[4];
    private final LinearLayout[] tabPages = new LinearLayout[4];
    private ScrollView contentScroll;

    // Live Grid dynamic widgets
    private LinearLayout gridSlotsHost;
    private TextView gridLogText;
    private Button gridTouchLockBtn;
    private final Map<Integer, ImageView> slotFrameViews = new HashMap<>();
    private final Map<Integer, TextView> slotStatusViews = new HashMap<>();
    private final Map<Integer, TextView> slotTitleViews = new HashMap<>();
    private String renderedSlotKey = "";
    private boolean remoteTouchLocked = false;

    // Phone Screen tab widgets
    private ImageView phoneScreenImage;
    private TextView phoneScreenHint;
    private Button phoneTouchLockBtn;

    // Inventory tab host
    private LinearLayout inventoryHost;

    // Connect / Slots tab dynamic host
    private LinearLayout remoteSlotsHost;
    private EditText hostEdit, portEdit, pinEdit;
    private Button connectBtn;

    // Full View modal overlay
    private LinearLayout fullViewOverlay;
    private TextView fullViewTitle;
    private ImageView fullViewImage;
    private EditText fullViewInput;

    public RemoteModeView(Activity act, SharedPreferences prefs, ThemePalette theme, HostCallbacks callbacks) {
        this.act = act;
        this.prefs = prefs;
        this.theme = theme;
        this.callbacks = callbacks;
        this.client = new RemoteClient(this);
    }

    public View build(ThemePalette currentTheme) {
        this.theme = currentTheme;
        slotFrameViews.clear();
        slotStatusViews.clear();
        slotTitleViews.clear();
        renderedSlotKey = "";

        rootOverlay = new FrameLayout(act);
        rootOverlay.setBackgroundColor(theme.surface);

        mainRoot = new LinearLayout(act);
        mainRoot.setOrientation(LinearLayout.VERTICAL);
        mainRoot.setBackgroundColor(theme.surface);
        rootOverlay.addView(mainRoot, new FrameLayout.LayoutParams(-1, -1));

        // 1. Header Bar
        LinearLayout topChrome = new LinearLayout(act);
        topChrome.setOrientation(LinearLayout.VERTICAL);
        topChrome.setPadding(dp(14), dp(12), dp(14), dp(6));
        mainRoot.addView(topChrome, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout hdr = row(topChrome, 0);
        LinearLayout brandCol = new LinearLayout(act);
        brandCol.setOrientation(LinearLayout.VERTICAL);
        hdr.addView(brandCol, new LinearLayout.LayoutParams(0, -2, 1f));

        LinearLayout titleRow = row(brandCol, 0);
        TextView brand = new TextView(act);
        brand.setText("IdleDeck");
        brand.setTextSize(19);
        brand.setTypeface(Typeface.DEFAULT_BOLD);
        brand.setTextColor(theme.textPrimary);
        titleRow.addView(brand);

        TextView modeBadge = new TextView(act);
        modeBadge.setText("REMOTE");
        modeBadge.setTextSize(10);
        modeBadge.setTypeface(Typeface.DEFAULT_BOLD);
        modeBadge.setTextColor(theme.accentText);
        modeBadge.setBackground(box(theme.accent, 0, 6));
        modeBadge.setPadding(dp(7), dp(2), dp(7), dp(2));
        LinearLayout.LayoutParams mbLp = new LinearLayout.LayoutParams(-2, -2);
        mbLp.leftMargin = dp(8);
        titleRow.addView(modeBadge, mbLp);

        statusDotText = new TextView(act);
        statusDotText.setText("● " + I18n.tr("Disconnected", "Terputus"));
        statusDotText.setTextSize(10.5f);
        statusDotText.setTypeface(Typeface.DEFAULT_BOLD);
        statusDotText.setTextColor(theme.textMuted);
        LinearLayout.LayoutParams sdLp = new LinearLayout.LayoutParams(-2, -2);
        sdLp.leftMargin = dp(8);
        titleRow.addView(statusDotText, sdLp);

        statusDetail = new TextView(act);
        statusDetail.setText(I18n.tr("Controller Mode · No Shizuku required", "Mode Remote · Tanpa Shizuku"));
        statusDetail.setTextSize(11.5f);
        statusDetail.setTextColor(theme.textMuted);
        statusDetail.setPadding(0, dp(2), 0, 0);
        brandCol.addView(statusDetail);

        Button switchBtn = pillBtn(I18n.tr("Server Mode", "Mode Server"), theme.cardAlt, theme.textPrimary, theme.border, 34, () -> {
            client.disconnect();
            callbacks.onSwitchToServerMode();
        });
        hdr.addView(switchBtn);

        // 2. Live Telemetry Strip (Slots | RAM Used/Avail | CPU Temp + Usage %)
        LinearLayout metRow = row(topChrome, 8);
        mSlotsVal = addMetricTile(metRow, I18n.tr("SLOTS", "SLOT"), "0 / 0", null);
        TextView[] ramPair = addMetricTileWithSub(metRow, I18n.tr("RAM USED / TOTAL", "RAM TERPAKAI"), "—", I18n.tr("Not connected", "Belum terhubung"));
        mRamVal = ramPair[0];
        mRamSub = ramPair[1];
        TextView[] cpuPair = addMetricTileWithSub(metRow, I18n.tr("CPU TEMP · %", "SUHU · CPU%"), "—", "Bat —");
        mCpuVal = cpuPair[0];
        mCpuSub = cpuPair[1];

        // 3. 4-Tab Bar (Live Grid | Phone Screen | Inventory | Connect)
        LinearLayout tabTrack = new LinearLayout(act);
        tabTrack.setOrientation(LinearLayout.HORIZONTAL);
        tabTrack.setBackground(box(theme.card, theme.border, 12));
        int p = dp(4);
        tabTrack.setPadding(p, p, p, p);
        LinearLayout.LayoutParams ttLp = new LinearLayout.LayoutParams(-1, dp(40));
        ttLp.topMargin = dp(8);
        topChrome.addView(tabTrack, ttLp);

        String[] labels = {
                "Live Grid",
                I18n.tr("Phone", "Layar HP"),
                I18n.tr("Gems", "Gems"),
                I18n.tr("Connect", "Koneksi")
        };
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            Button b = new Button(act);
            b.setText(labels[i]);
            b.setAllCaps(false);
            b.setSingleLine(true);
            b.setTextSize(12);
            b.setTypeface(Typeface.DEFAULT_BOLD);
            b.setPadding(0, 0, 0, 0);
            b.setMinWidth(0);
            b.setMinimumWidth(0);
            b.setStateListAnimator(null);
            b.setOnClickListener(v -> selectTab(idx));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, -1, 1f);
            if (i > 0) blp.leftMargin = dp(3);
            tabTrack.addView(b, blp);
            tabBtns[i] = b;
        }

        // 4. Scrollable Content Area
        contentScroll = new ScrollView(act);
        contentScroll.setFillViewport(true);
        mainRoot.addView(contentScroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        LinearLayout page = new LinearLayout(act);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(14), dp(4), dp(14), dp(20));
        contentScroll.addView(page, new ScrollView.LayoutParams(-1, -2));

        for (int i = 0; i < 4; i++) {
            tabPages[i] = new LinearLayout(act);
            tabPages[i].setOrientation(LinearLayout.VERTICAL);
            page.addView(tabPages[i], new LinearLayout.LayoutParams(-1, -2));
        }

        buildGridTab(tabPages[TAB_GRID]);
        buildPhoneTab(tabPages[TAB_PHONE]);
        buildInventoryTab(tabPages[TAB_INVENTORY]);
        buildConnectTab(tabPages[TAB_CONNECT]);

        // Subtle small copyright footer
        TextView copy = new TextView(act);
        copy.setText("© pannpanns");
        copy.setTextSize(10);
        copy.setTextColor(theme.textMuted);
        copy.setAlpha(0.68f);
        copy.setGravity(Gravity.CENTER);
        copy.setPadding(0, dp(14), 0, dp(4));
        page.addView(copy, new LinearLayout.LayoutParams(-1, -2));

        // 5. Full View Modal Overlay (hidden until user taps Full on a slot)
        buildFullViewOverlay();

        selectTab(activeTab);

        // Auto-connect if saved server exists
        String savedHost = prefs.getString("remote_client_host", "");
        if (!savedHost.isEmpty() && !client.isActive()) {
            int savedPort = prefs.getInt("remote_client_port", RemoteBridge.DEFAULT_PORT);
            String savedPin = prefs.getString("remote_client_pin", "");
            client.connect(savedHost, savedPort, savedPin, RemoteBridge.appVersionName(act));
        }

        return rootOverlay;
    }

    private void buildGridTab(LinearLayout parent) {
        LinearLayout barCard = card(parent);
        LinearLayout r1 = row(barCard, 0);
        actionBtn(r1, "Fit All", theme.accent, theme.accentText, 0, 36, () -> client.sendSimple("fit_all"));
        actionBtn(r1, "Join All", theme.cardAlt, theme.textPrimary, theme.border, 36, () -> client.sendSimple("join_all"));
        actionBtn(r1, I18n.tr("Trim", "Trim"), theme.cardAlt, theme.textPrimary, theme.border, 36, () -> client.sendSimple("trim_all"));

        LinearLayout r2 = row(barCard, 8);
        final Button ctrlBtn = actionBtn(r2,
                directControl ? I18n.tr("Control: ON", "Kontrol: ON") : I18n.tr("Control: OFF", "Kontrol: OFF"),
                directControl ? theme.successBg : theme.cardAlt,
                directControl ? theme.success : theme.textMuted,
                directControl ? theme.successBorder : theme.border,
                36, () -> {});
        ctrlBtn.setOnClickListener(v -> {
            directControl = !directControl;
            ctrlBtn.setText(directControl ? I18n.tr("Control: ON", "Kontrol: ON") : I18n.tr("Control: OFF", "Kontrol: OFF"));
            ctrlBtn.setBackground(box(directControl ? theme.successBg : theme.cardAlt,
                    directControl ? theme.successBorder : theme.border, 10));
            ctrlBtn.setTextColor(directControl ? theme.success : theme.textMuted);
        });
        gridTouchLockBtn = actionBtn(r2, I18n.tr("Lock Touch", "Kunci Layar"),
                theme.cardAlt, theme.textPrimary, theme.border, 36,
                () -> client.sendTouchLock(!remoteTouchLocked));
        actionBtn(r2, I18n.tr("Stop All", "Stop Semua"), theme.dangerBg, theme.danger, theme.danger, 36, () -> {
            new AlertDialog.Builder(act)
                    .setTitle(I18n.tr("Stop All Slots?", "Hentikan Semua Slot?"))
                    .setMessage(I18n.tr("This stops all Roblox slots on the remote Server phone.",
                            "Semua slot Roblox di HP Server akan dihentikan."))
                    .setPositiveButton(I18n.tr("Stop All", "Stop Semua"), (d, w) -> client.sendSimple("stop_all"))
                    .setNegativeButton(I18n.tr("Cancel", "Batal"), null)
                    .show();
        });

        gridSlotsHost = new LinearLayout(act);
        gridSlotsHost.setOrientation(LinearLayout.VERTICAL);
        parent.addView(gridSlotsHost, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout logCard = card(parent);
        logCard.addView(sectionTitle(I18n.tr("Live Activity Log", "Log Aktivitas Live")));
        gridLogText = muted(logCard, I18n.tr("Connect to a Server phone in the Connect tab to see live slots and logs.",
                "Hubungkan ke HP Server di tab Koneksi untuk melihat slot dan log secara live."), 6);
        gridLogText.setTypeface(Typeface.MONOSPACE);
        gridLogText.setTextSize(11);
    }

    private void buildPhoneTab(LinearLayout parent) {
        LinearLayout card = card(parent);
        card.addView(sectionTitle(I18n.tr("Remote Phone Screen (Display 0)", "Layar Utama HP Server (Display 0)")));
        muted(card, I18n.tr("Tap or drag directly on the screen to control the remote Server phone (update Roblox, Shizuku, etc.).",
                "Sentuh atau geser langsung pada layar untuk mengontrol HP Server dari jarak jauh."), 4);

        FrameLayout stage = new FrameLayout(act);
        stage.setBackground(box(0xFF050507, theme.border, 12));
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(-1, dp(360));
        stLp.topMargin = dp(10);
        card.addView(stage, stLp);

        phoneScreenImage = new ImageView(act);
        phoneScreenImage.setScaleType(ImageView.ScaleType.FIT_CENTER);
        phoneScreenImage.setOnTouchListener((v, ev) -> handleTouchOnImage(Protocol.PHONE_SCREEN_SLOT_ID, 0, phoneScreenImage, ev));
        stage.addView(phoneScreenImage, new FrameLayout.LayoutParams(-1, -1));

        phoneScreenHint = new TextView(act);
        phoneScreenHint.setText(I18n.tr("Waiting for Phone Screen stream...", "Menunggu stream layar HP Server..."));
        phoneScreenHint.setTextColor(theme.textMuted);
        phoneScreenHint.setGravity(Gravity.CENTER);
        stage.addView(phoneScreenHint, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout navRow = row(card, 10);
        actionBtn(navRow, I18n.tr("Back", "Kembali"), theme.cardAlt, theme.textPrimary, theme.border, 38,
                () -> client.sendInput(Protocol.PHONE_SCREEN_SLOT_ID, "key:4"));
        actionBtn(navRow, I18n.tr("Home", "Beranda"), theme.cardAlt, theme.textPrimary, theme.border, 38,
                () -> client.sendInput(Protocol.PHONE_SCREEN_SLOT_ID, "key:3"));
        actionBtn(navRow, I18n.tr("Recents", "Terbaru"), theme.cardAlt, theme.textPrimary, theme.border, 38,
                () -> client.sendInput(Protocol.PHONE_SCREEN_SLOT_ID, "key:187"));
        actionBtn(navRow, I18n.tr("Wake", "Nyala"), theme.cardAlt, theme.textPrimary, theme.border, 38,
                () -> client.sendInput(Protocol.PHONE_SCREEN_SLOT_ID, "key:224"));

        LinearLayout lockRow = row(card, 8);
        phoneTouchLockBtn = actionBtn(lockRow,
                I18n.tr("Lock Server Touchscreen (Anti-Ghost)", "Kunci Touchscreen HP Server (Anti-Ghost)"),
                theme.cardAlt, theme.textPrimary, theme.border, 38,
                () -> client.sendTouchLock(!remoteTouchLocked));
    }

    private void buildInventoryTab(LinearLayout parent) {
        LinearLayout topCard = card(parent);
        LinearLayout hdr = row(topCard, 0);
        hdr.addView(sectionTitle(I18n.tr("Inventory & Gems · 24/7 Sync", "Inventaris & Gems · Sync 24/7")),
                new LinearLayout.LayoutParams(0, -2, 1f));
        Button btnScan = pillBtn(I18n.tr("Scan All", "Scan"), theme.accent, theme.accentText, 0, 32,
                () -> client.sendAplAction("scan"));
        hdr.addView(btnScan);
        Button btnReset = pillBtn(I18n.tr("Reset", "Reset"), theme.cardAlt, theme.textPrimary, theme.border, 32,
                () -> client.sendAplAction("reset"));
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-2, dp(32));
        rl.leftMargin = dp(6);
        hdr.addView(btnReset, rl);

        inventoryHost = new LinearLayout(act);
        inventoryHost.setOrientation(LinearLayout.VERTICAL);
        parent.addView(inventoryHost, new LinearLayout.LayoutParams(-1, -2));
        renderInventory(lastState);
    }

    private void buildConnectTab(LinearLayout parent) {
        LinearLayout connCard = card(parent);
        connCard.addView(sectionTitle(I18n.tr("Connect to IdleDeck Server", "Hubungkan ke HP Server IdleDeck")));
        muted(connCard, I18n.tr("Enter the Tailscale or local Wi-Fi IP, Port, and 6-digit PIN from your AFK phone (Settings -> Remote).",
                "Masukkan IP Tailscale atau Wi-Fi lokal, Port, dan PIN 6 digit dari HP AFK (Setelan -> Remote)."), 4);

        muted(connCard, I18n.tr("Server IP / Tailscale Host", "IP Server / Tailscale"), 10);
        hostEdit = inputField(prefs.getString("remote_client_host", ""), "100.x.x.x or 192.168.1.x", InputType.TYPE_CLASS_TEXT);
        connCard.addView(hostEdit, fieldLp());

        LinearLayout ppRow = row(connCard, 8);
        LinearLayout portCol = new LinearLayout(act);
        portCol.setOrientation(LinearLayout.VERTICAL);
        ppRow.addView(portCol, new LinearLayout.LayoutParams(0, -2, 0.42f));
        muted(portCol, "Port", 0);
        portEdit = inputField(String.valueOf(prefs.getInt("remote_client_port", RemoteBridge.DEFAULT_PORT)), "8765", InputType.TYPE_CLASS_NUMBER);
        portCol.addView(portEdit, fieldLp());

        LinearLayout pinCol = new LinearLayout(act);
        pinCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams pcLp = new LinearLayout.LayoutParams(0, -2, 0.58f);
        pcLp.leftMargin = dp(8);
        ppRow.addView(pinCol, pcLp);
        muted(pinCol, I18n.tr("6-Digit Security PIN", "PIN 6 Digit"), 0);
        pinEdit = inputField(prefs.getString("remote_client_pin", ""), "000000", InputType.TYPE_CLASS_NUMBER);
        pinCol.addView(pinEdit, fieldLp());

        LinearLayout actRow = row(connCard, 12);
        connectBtn = actionBtn(actRow,
                client.isActive() ? I18n.tr("Disconnect", "Putuskan") : I18n.tr("Connect", "Hubungkan"),
                client.isActive() ? theme.dangerBg : theme.accent,
                client.isActive() ? theme.danger : theme.accentText,
                client.isActive() ? theme.danger : 0,
                42, () -> {
                    if (client.isActive()) {
                        client.disconnect();
                        refreshConnectButton();
                        return;
                    }
                    String h = hostEdit.getText().toString().trim();
                    int p = RemoteBridge.DEFAULT_PORT;
                    try { p = Integer.parseInt(portEdit.getText().toString().trim()); } catch (Exception ignored) {}
                    String pin = pinEdit.getText().toString().trim();
                    prefs.edit()
                            .putString("remote_client_host", h)
                            .putInt("remote_client_port", p)
                            .putString("remote_client_pin", pin)
                            .apply();
                    client.connect(h, p, pin, RemoteBridge.appVersionName(act));
                    refreshConnectButton();
                });

        // Remote Slots Quick Control Host
        remoteSlotsHost = new LinearLayout(act);
        remoteSlotsHost.setOrientation(LinearLayout.VERTICAL);
        parent.addView(remoteSlotsHost, new LinearLayout.LayoutParams(-1, -2));

        // Appearance & Language & Mode Switch Card
        LinearLayout prefCard = card(parent);
        prefCard.addView(sectionTitle(I18n.tr("Theme, Language & Mode", "Tema, Bahasa & Mode")));
        LinearLayout langRow = row(prefCard, 10);
        boolean isId = I18n.isIndonesian();
        actionBtn(langRow, "English", !isId ? theme.accent : theme.cardAlt, !isId ? theme.accentText : theme.textPrimary, !isId ? 0 : theme.border, 38,
                () -> callbacks.onSelectLanguage(I18n.EN));
        actionBtn(langRow, "Bahasa Indonesia", isId ? theme.accent : theme.cardAlt, isId ? theme.accentText : theme.textPrimary, isId ? 0 : theme.border, 38,
                () -> callbacks.onSelectLanguage(I18n.ID));

        LinearLayout themeRow = row(prefCard, 8);
        for (final ThemePalette tp : ThemePalette.ALL) {
            boolean cur = tp.id.equals(theme.id);
            Button tb = actionBtn(themeRow, tp.label.split(" ")[0],
                    cur ? theme.accent : theme.cardAlt,
                    cur ? theme.accentText : theme.textPrimary,
                    cur ? 0 : theme.border, 34, () -> callbacks.onSelectTheme(tp));
            tb.setTextSize(10.5f);
        }

        LinearLayout swRow = row(prefCard, 10);
        actionBtn(swRow, I18n.tr("Switch to Server Mode (AFK Host)", "Pindah ke Mode Server (HP AFK)"),
                theme.cardAlt, theme.textPrimary, theme.border, 40, () -> {
                    client.disconnect();
                    callbacks.onSwitchToServerMode();
                });
    }

    private void buildFullViewOverlay() {
        fullViewOverlay = new LinearLayout(act);
        fullViewOverlay.setOrientation(LinearLayout.VERTICAL);
        fullViewOverlay.setBackgroundColor(theme.surface);
        fullViewOverlay.setPadding(dp(12), dp(12), dp(12), dp(12));
        fullViewOverlay.setVisibility(View.GONE);
        rootOverlay.addView(fullViewOverlay, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout bar = row(fullViewOverlay, 0);
        fullViewTitle = sectionTitle("Full View");
        bar.addView(fullViewTitle, new LinearLayout.LayoutParams(0, -2, 1f));
        Button btnBack = pillBtn("Back", theme.cardAlt, theme.textPrimary, theme.border, 34, () -> {
            if (fullViewSlotId != null) client.sendInput(fullViewSlotId, "key:4");
        });
        bar.addView(btnBack);
        Button btnClose = pillBtn(I18n.tr("Close", "Tutup"), theme.accent, theme.accentText, 0, 34, this::closeFullView);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, dp(34));
        clp.leftMargin = dp(8);
        bar.addView(btnClose, clp);

        FrameLayout stage = new FrameLayout(act);
        stage.setBackground(box(0xFF050507, theme.border, 12));
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(-1, 0, 1f);
        stLp.topMargin = dp(8);
        fullViewOverlay.addView(stage, stLp);

        fullViewImage = new ImageView(act);
        fullViewImage.setScaleType(ImageView.ScaleType.FIT_CENTER);
        fullViewImage.setOnTouchListener((v, ev) -> {
            if (fullViewSlotId == null) return false;
            return handleTouchOnImage(fullViewSlotId, -1, fullViewImage, ev);
        });
        stage.addView(fullViewImage, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout kbRow = row(fullViewOverlay, 8);
        fullViewInput = inputField("", I18n.tr("Type text to send...", "Ketik teks untuk dikirim..."), InputType.TYPE_CLASS_TEXT);
        kbRow.addView(fullViewInput, new LinearLayout.LayoutParams(0, dp(38), 1f));
        Button sendBtn = pillBtn(I18n.tr("Send", "Kirim"), theme.accent, theme.accentText, 0, 38, () -> {
            if (fullViewSlotId == null) return;
            String t = fullViewInput.getText().toString();
            if (!t.isEmpty()) {
                client.sendInput(fullViewSlotId, "text:" + t);
                fullViewInput.setText("");
            }
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-2, dp(38));
        slp.leftMargin = dp(8);
        kbRow.addView(sendBtn, slp);
    }

    private void openFullView(int slotId, String title) {
        fullViewSlotId = slotId;
        fullViewTitle.setText(title);
        fullViewOverlay.setVisibility(View.VISIBLE);
        client.sendFocusSlot(slotId);
    }

    private void closeFullView() {
        fullViewSlotId = null;
        fullViewOverlay.setVisibility(View.GONE);
        client.sendFocusSlot(activeTab == TAB_PHONE ? Protocol.PHONE_SCREEN_SLOT_ID : null);
    }

    private void selectTab(int idx) {
        activeTab = idx;
        for (int i = 0; i < 4; i++) {
            boolean active = (i == idx);
            tabPages[i].setVisibility(active ? View.VISIBLE : View.GONE);
            tabBtns[i].setBackground(box(active ? theme.accent : 0x00000000, 0, 9));
            tabBtns[i].setTextColor(active ? theme.accentText : theme.textMuted);
        }
        if (fullViewSlotId == null) {
            client.sendFocusSlot(idx == TAB_PHONE ? Protocol.PHONE_SCREEN_SLOT_ID : null);
        }
        if (idx == TAB_INVENTORY) renderInventory(lastState);
        if (contentScroll != null) contentScroll.scrollTo(0, 0);
    }

    private boolean handleTouchOnImage(int slotId, int displayId, ImageView img, MotionEvent ev) {
        if (img.getDrawable() == null || img.getWidth() <= 0 || img.getHeight() <= 0) return false;
        int vw = img.getWidth(), vh = img.getHeight();
        int dw = img.getDrawable().getIntrinsicWidth();
        int dh = img.getDrawable().getIntrinsicHeight();
        if (dw <= 0 || dh <= 0) return false;

        float scale = Math.min((float) vw / dw, (float) vh / dh);
        float rw = dw * scale, rh = dh * scale;
        float ox = (vw - rw) * 0.5f, oy = (vh - rh) * 0.5f;
        float u = (ev.getX() - ox) / rw;
        float v = (ev.getY() - oy) / rh;
        if (u < 0f || u > 1f || v < 0f || v > 1f) return false;

        String actName = null;
        int a = ev.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN) {
            img.getParent().requestDisallowInterceptTouchEvent(true);
            actName = "down";
        } else if (a == MotionEvent.ACTION_MOVE) {
            actName = "move";
        } else if (a == MotionEvent.ACTION_UP) {
            actName = "up";
        } else if (a == MotionEvent.ACTION_CANCEL) {
            actName = "cancel";
        }
        if (actName != null) {
            client.sendTouch(slotId, displayId, actName, u, v);
            return true;
        }
        return false;
    }

    private void refreshConnectButton() {
        if (connectBtn == null) return;
        boolean actv = client.isActive();
        connectBtn.setText(actv ? I18n.tr("Disconnect", "Putuskan") : I18n.tr("Connect", "Hubungkan"));
        connectBtn.setBackground(box(actv ? theme.dangerBg : theme.accent, actv ? theme.danger : 0, 10));
        connectBtn.setTextColor(actv ? theme.danger : theme.accentText);
    }

    @Override
    public void onConnectionState(boolean connected, boolean connecting, String statusText, long latencyMs) {
        if (statusDotText == null) return;
        if (connected) {
            String lat = latencyMs > 0 ? (" · " + latencyMs + " ms") : "";
            statusDotText.setText("● " + I18n.tr("Connected", "Terhubung") + lat);
            statusDotText.setTextColor(theme.success);
            if (statusText != null && !statusText.isEmpty()) {
                statusDetail.setText(statusText + " · " + prefs.getString("remote_client_host", ""));
            }
            if (activeTab == TAB_CONNECT) selectTab(TAB_GRID);
        } else if (connecting) {
            statusDotText.setText("● " + I18n.tr("Connecting...", "Menyambung..."));
            statusDotText.setTextColor(theme.textMuted);
            if (statusText != null) statusDetail.setText(statusText);
        } else {
            statusDotText.setText("● " + I18n.tr("Disconnected", "Terputus"));
            statusDotText.setTextColor(theme.danger);
            if (statusText != null) statusDetail.setText(statusText);
        }
        refreshConnectButton();
    }

    @Override
    public void onStateUpdate(JSONObject st) {
        this.lastState = st;
        if (mSlotsVal == null) return;

        JSONArray slots = st.optJSONArray("slots");
        int totalSlots = slots != null ? slots.length() : 0;
        int activeSlots = 0;
        for (int i = 0; i < totalSlots; i++) {
            JSONObject s = slots.optJSONObject(i);
            if (s != null && s.optBoolean("on_vd") && s.optBoolean("live")) activeSlots++;
        }
        mSlotsVal.setText(activeSlots + " / " + totalSlots);
        mSlotsVal.setTextColor(activeSlots > 0 ? theme.success : theme.textPrimary);

        long devRam = st.optLong("device_ram_kib", 0L);
        long sysUsed = st.optLong("system_ram_used_kib", 0L);
        long sysAvail = st.optLong("system_ram_avail_kib", 0L);
        long slotsRam = st.optLong("total_ram_kib", 0L);
        if (devRam > 0L && (sysUsed > 0L || sysAvail > 0L)) {
            mRamVal.setText(String.format(Locale.US, "%.2f / %.2f GiB",
                    sysUsed / (1024.0 * 1024.0), devRam / (1024.0 * 1024.0)));
            mRamSub.setText(String.format(Locale.US, "%.2f GiB %s",
                    sysAvail / (1024.0 * 1024.0), I18n.tr("free", "tersedia")));
        } else if (slotsRam > 0L) {
            mRamVal.setText(String.format(Locale.US, "%.2f GiB", slotsRam / (1024.0 * 1024.0)));
            mRamSub.setText(I18n.tr("Active slots RAM", "RAM slot aktif"));
        } else {
            mRamVal.setText("—");
            mRamSub.setText("—");
        }

        double cpuC = st.isNull("cpu_temp_c") ? -1.0 : st.optDouble("cpu_temp_c", -1.0);
        double cpuPct = st.isNull("cpu_usage_pct") ? -1.0 : st.optDouble("cpu_usage_pct", -1.0);
        double batC = st.isNull("battery_temp_c") ? -1.0 : st.optDouble("battery_temp_c", -1.0);
        int batPct = st.isNull("battery_pct") ? -1 : st.optInt("battery_pct", -1);
        String tStr = cpuC > 0 ? String.format(Locale.US, "%.0f°C", cpuC) : "—";
        String uStr = cpuPct >= 0 ? String.format(Locale.US, " · %.0f%%", cpuPct) : "";
        mCpuVal.setText(tStr + uStr);
        mCpuVal.setTextColor(cpuC >= 65.0 ? theme.danger : theme.textPrimary);
        String bStr = batC > 0 ? String.format(Locale.US, "Bat %.0f°C", batC) : "Bat —";
        if (batPct >= 0) bStr += " · " + batPct + "%";
        mCpuSub.setText(bStr);

        remoteTouchLocked = st.optBoolean("touch_locked", false);
        updateTouchLockButtons();

        // Update Live Activity Log
        JSONArray hist = st.optJSONArray("history");
        if (gridLogText != null && hist != null && hist.length() > 0) {
            StringBuilder sb = new StringBuilder();
            int n = Math.min(14, hist.length());
            for (int i = 0; i < n; i++) {
                if (i > 0) sb.append('\n');
                sb.append(hist.optString(i));
            }
            gridLogText.setText(sb.toString());
        }

        // Rebuild slot cards only when slot ID list changes
        StringBuilder keySb = new StringBuilder();
        for (int i = 0; i < totalSlots; i++) {
            JSONObject s = slots.optJSONObject(i);
            if (s != null) keySb.append(s.optInt("slot_id")).append(',');
        }
        String key = keySb.toString();
        if (!key.equals(renderedSlotKey)) {
            renderedSlotKey = key;
            rebuildGridSlots(slots);
            rebuildRemoteSlotsList(slots);
        } else if (slots != null) {
            for (int i = 0; i < slots.length(); i++) {
                JSONObject s = slots.optJSONObject(i);
                if (s == null) continue;
                int sid = s.optInt("slot_id");
                String alias = s.optString("alias", "").trim();
                String title = alias.isEmpty() ? s.optString("default_name", "Slot " + sid) : alias;
                TextView tvT = slotTitleViews.get(sid);
                if (tvT != null) tvT.setText(title);
                TextView tvS = slotStatusViews.get(sid);
                if (tvS != null) {
                    int ramMib = s.optInt("ram_kib", 0) / 1024;
                    boolean live = s.optBoolean("on_vd") && s.optBoolean("live");
                    tvS.setText(live ? ("● " + ramMib + " MiB") : I18n.localizeDisplayKind(s.optString("status_text", "")));
                    tvS.setTextColor(live ? theme.success : theme.textMuted);
                }
            }
        }

        if (activeTab == TAB_INVENTORY) {
            renderInventory(st);
        }
    }

    private void updateTouchLockButtons() {
        if (gridTouchLockBtn != null) {
            gridTouchLockBtn.setText(remoteTouchLocked
                    ? I18n.tr("Touch Locked", "Layar Terkunci")
                    : I18n.tr("Lock Touch", "Kunci Layar"));
            gridTouchLockBtn.setBackground(box(
                    remoteTouchLocked ? theme.successBg : theme.cardAlt,
                    remoteTouchLocked ? theme.successBorder : theme.border, 10));
            gridTouchLockBtn.setTextColor(remoteTouchLocked ? theme.success : theme.textPrimary);
        }
        if (phoneTouchLockBtn != null) {
            phoneTouchLockBtn.setText(remoteTouchLocked
                    ? I18n.tr("Touchscreen Locked · Tap to Unlock", "Touchscreen Terkunci · Ketuk untuk Buka")
                    : I18n.tr("Lock Server Touchscreen (Anti-Ghost)", "Kunci Touchscreen HP Server (Anti-Ghost)"));
            phoneTouchLockBtn.setBackground(box(
                    remoteTouchLocked ? theme.successBg : theme.cardAlt,
                    remoteTouchLocked ? theme.successBorder : theme.border, 10));
            phoneTouchLockBtn.setTextColor(remoteTouchLocked ? theme.success : theme.textPrimary);
        }
    }

    private void rebuildGridSlots(JSONArray slots) {
        if (gridSlotsHost == null) return;
        gridSlotsHost.removeAllViews();
        slotFrameViews.clear();
        slotStatusViews.clear();
        slotTitleViews.clear();
        if (slots == null || slots.length() == 0) {
            LinearLayout c = card(gridSlotsHost);
            muted(c, I18n.tr("No slots detected on remote phone.", "Belum ada slot terdeteksi di HP Server."), 0);
            return;
        }
        boolean wide = act.getResources().getConfiguration().screenWidthDp >= 640;
        int cols = wide ? 2 : 1;
        for (int i = 0; i < slots.length(); i += cols) {
            LinearLayout r = row(gridSlotsHost, 10);
            for (int c = 0; c < cols; c++) {
                int idx = i + c;
                if (idx >= slots.length()) {
                    View spacer = new View(act);
                    LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, 1, 1f);
                    sp.leftMargin = dp(8);
                    r.addView(spacer, sp);
                    continue;
                }
                JSONObject s = slots.optJSONObject(idx);
                if (s == null) continue;
                final int sid = s.optInt("slot_id");
                final int did = s.optInt("display_id", -1);
                String alias = s.optString("alias", "").trim();
                final String title = alias.isEmpty() ? s.optString("default_name", "Slot " + sid) : alias;

                LinearLayout tile = new LinearLayout(act);
                tile.setOrientation(LinearLayout.VERTICAL);
                tile.setBackground(box(theme.card, theme.border, 14));
                tile.setPadding(dp(8), dp(8), dp(8), dp(8));
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, -2, 1f);
                if (c > 0) tlp.leftMargin = dp(8);
                r.addView(tile, tlp);

                FrameLayout stage = new FrameLayout(act);
                stage.setBackground(box(0xFF050507, theme.border, 10));
                tile.addView(stage, new LinearLayout.LayoutParams(-1, dp(165)));

                final ImageView img = new ImageView(act);
                img.setScaleType(ImageView.ScaleType.FIT_CENTER);
                img.setOnTouchListener((v, ev) -> {
                    if (!directControl) return false;
                    return handleTouchOnImage(sid, did, img, ev);
                });
                stage.addView(img, new FrameLayout.LayoutParams(-1, -1));
                slotFrameViews.put(sid, img);

                LinearLayout foot = row(tile, 6);
                LinearLayout info = new LinearLayout(act);
                info.setOrientation(LinearLayout.VERTICAL);
                foot.addView(info, new LinearLayout.LayoutParams(0, -2, 1f));

                TextView tvT = new TextView(act);
                tvT.setText(title);
                tvT.setSingleLine(true);
                tvT.setTextSize(13);
                tvT.setTypeface(Typeface.DEFAULT_BOLD);
                tvT.setTextColor(theme.textPrimary);
                info.addView(tvT);
                slotTitleViews.put(sid, tvT);

                TextView tvS = new TextView(act);
                tvS.setText(I18n.localizeDisplayKind(s.optString("status_text", "")));
                tvS.setSingleLine(true);
                tvS.setTextSize(11);
                tvS.setTextColor(theme.textMuted);
                info.addView(tvS);
                slotStatusViews.put(sid, tvS);

                Button fitBtn = pillBtn("Fit", theme.cardAlt, theme.textPrimary, theme.border, 30,
                        () -> client.sendSlotAction("fit_slot", sid));
                foot.addView(fitBtn);

                Button fullBtn = pillBtn("Full", theme.accent, theme.accentText, 0, 30,
                        () -> openFullView(sid, tvT.getText().toString()));
                LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(-2, dp(30));
                flp.leftMargin = dp(6);
                foot.addView(fullBtn, flp);
            }
        }
    }

    private void rebuildRemoteSlotsList(JSONArray slots) {
        if (remoteSlotsHost == null) return;
        remoteSlotsHost.removeAllViews();
        if (slots == null || slots.length() == 0) return;

        LinearLayout c = card(remoteSlotsHost);
        c.addView(sectionTitle(I18n.tr("Remote Slot Controls", "Kontrol Slot Jarak Jauh")));
        for (int i = 0; i < slots.length(); i++) {
            JSONObject s = slots.optJSONObject(i);
            if (s == null) continue;
            final int sid = s.optInt("slot_id");
            String alias = s.optString("alias", "").trim();
            final String title = alias.isEmpty() ? s.optString("default_name", "Slot " + sid) : alias;

            LinearLayout r = row(c, 8);
            TextView name = new TextView(act);
            name.setText(title);
            name.setTextSize(13);
            name.setTypeface(Typeface.DEFAULT_BOLD);
            name.setTextColor(theme.textPrimary);
            r.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));

            Button btnRename = pillBtn("Rename", theme.cardAlt, theme.textPrimary, theme.border, 30,
                    () -> showRemoteRenameDialog(sid, title));
            r.addView(btnRename);
            Button btnStop = pillBtn("Stop", theme.dangerBg, theme.danger, theme.danger, 30,
                    () -> client.sendSlotAction("stop_slot", sid));
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-2, dp(30));
            slp.leftMargin = dp(6);
            r.addView(btnStop, slp);
        }
    }

    private void showRemoteRenameDialog(int slotId, String currentName) {
        final EditText ed = new EditText(act);
        ed.setSingleLine(true);
        ed.setText(currentName);
        new AlertDialog.Builder(act)
                .setTitle(I18n.tr("Rename Remote Slot", "Ubah Nama Slot"))
                .setView(ed)
                .setPositiveButton(I18n.tr("Save", "Simpan"), (d, w) -> {
                    client.sendAlias(slotId, ed.getText().toString().trim());
                    renderedSlotKey = "";
                })
                .setNegativeButton(I18n.tr("Cancel", "Batal"), null)
                .show();
    }

    private void renderInventory(JSONObject st) {
        if (inventoryHost == null) return;
        inventoryHost.removeAllViews();
        JSONObject apl = st != null ? st.optJSONObject("apl_tracker") : null;
        JSONArray accs = apl != null ? apl.optJSONArray("accounts") : null;
        if (accs == null || accs.length() == 0) {
            LinearLayout c = card(inventoryHost);
            muted(c, I18n.tr("No Anime Pixel Legends data synced yet. Connect to Server phone with active Roblox slots.",
                    "Belum ada data Anime Pixel Legends. Hubungkan ke HP Server dengan slot Roblox aktif."), 0);
            return;
        }

        long totalGems = 0L, totalRaidGems = 0L;
        int totalRaids = 0;
        for (int i = 0; i < accs.length(); i++) {
            JSONObject a = accs.optJSONObject(i);
            if (a == null) continue;
            if (!a.isNull("blue_gems")) totalGems += a.optLong("blue_gems", 0L);
            totalRaidGems += a.optLong("total_raid_gems", 0L);
            totalRaids += a.optInt("raid_clears", 0);
        }

        LinearLayout sumCard = card(inventoryHost);
        LinearLayout sumRow = row(sumCard, 0);
        addMetricTile(sumRow, "TOTAL GEMS", formatCommas(totalGems), 0xFF38BDF8);
        addMetricTile(sumRow, "RAID GEMS (" + totalRaids + ")", "+" + formatCommas(totalRaidGems), theme.success);

        for (int i = 0; i < accs.length(); i++) {
            JSONObject a = accs.optJSONObject(i);
            if (a == null) continue;
            LinearLayout ac = card(inventoryHost);
            LinearLayout head = row(ac, 0);
            TextView nm = sectionTitle(a.optString("account_name", "Slot"));
            head.addView(nm, new LinearLayout.LayoutParams(0, -2, 1f));
            long g = a.isNull("blue_gems") ? -1L : a.optLong("blue_gems", -1L);
            TextView gv = new TextView(act);
            gv.setText(g >= 0 ? (formatCommas(g) + " Gems") : "—");
            gv.setTextSize(13.5f);
            gv.setTypeface(Typeface.DEFAULT_BOLD);
            gv.setTextColor(0xFF38BDF8);
            head.addView(gv);

            int rc = a.optInt("raid_clears", 0);
            long rg = a.optLong("total_raid_gems", 0L);
            StringBuilder sub = new StringBuilder();
            sub.append(rc).append(" raids · +").append(formatCommas(rg)).append(" Gems");
            JSONObject items = a.optJSONObject("items");
            if (items != null && items.length() > 0) {
                sub.append("\nDrops: ");
                Iterator<String> it = items.keys();
                boolean first = true;
                while (it.hasNext()) {
                    String k = it.next();
                    int cnt = items.optInt(k, 0);
                    if (cnt <= 0) continue;
                    if (!first) sub.append(", ");
                    sub.append(k).append(" ×").append(cnt);
                    first = false;
                }
            }
            muted(ac, sub.toString(), 6);
        }
    }

    @Override
    public void onFrameReceived(int slotId, Bitmap bitmap, int width, int height) {
        if (slotId == Protocol.PHONE_SCREEN_SLOT_ID) {
            if (phoneScreenImage != null) {
                phoneScreenImage.setImageBitmap(bitmap);
                if (phoneScreenHint != null) phoneScreenHint.setVisibility(View.GONE);
            }
            return;
        }
        if (fullViewSlotId != null && fullViewSlotId == slotId && fullViewImage != null) {
            fullViewImage.setImageBitmap(bitmap);
        }
        ImageView iv = slotFrameViews.get(slotId);
        if (iv != null) {
            iv.setImageBitmap(bitmap);
        }
    }

    @Override
    public void onToast(String message, boolean isError) {
        Toast.makeText(act, message, Toast.LENGTH_SHORT).show();
    }

    public void destroy() {
        client.destroy();
    }

    private static String formatCommas(long n) {
        return String.format(Locale.US, "%,d", n);
    }

    private int dp(int n) {
        return Math.round(n * act.getResources().getDisplayMetrics().density);
    }

    private GradientDrawable box(int fill, int stroke, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(radiusDp));
        if (stroke != 0) g.setStroke(Math.max(1, dp(1)), stroke);
        return g;
    }

    private LinearLayout card(LinearLayout parent) {
        LinearLayout c = new LinearLayout(act);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(box(theme.card, theme.border, 15));
        int p = dp(13);
        c.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(10);
        parent.addView(c, lp);
        return c;
    }

    private LinearLayout row(LinearLayout parent, int topDp) {
        LinearLayout r = new LinearLayout(act);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(topDp);
        parent.addView(r, lp);
        return r;
    }

    private TextView sectionTitle(String text) {
        TextView tv = new TextView(act);
        tv.setText(text);
        tv.setTextSize(14.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(theme.textPrimary);
        return tv;
    }

    private TextView muted(LinearLayout parent, String text, int topDp) {
        TextView tv = new TextView(act);
        tv.setText(text);
        tv.setTextSize(11.5f);
        tv.setTextColor(theme.textMuted);
        tv.setLineSpacing(0f, 1.18f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(topDp);
        parent.addView(tv, lp);
        return tv;
    }

    private EditText inputField(String value, String hint, int inputType) {
        EditText ed = new EditText(act);
        ed.setSingleLine(true);
        ed.setInputType(inputType);
        ed.setText(value);
        ed.setHint(hint);
        ed.setTextColor(theme.textPrimary);
        ed.setHintTextColor(theme.textMuted);
        ed.setTextSize(13);
        ed.setBackground(box(theme.cardAlt, theme.border, 10));
        ed.setPadding(dp(11), dp(6), dp(11), dp(6));
        return ed;
    }

    private LinearLayout.LayoutParams fieldLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(38));
        lp.topMargin = dp(4);
        return lp;
    }

    private TextView addMetricTile(LinearLayout parent, String label, String valStr, Integer colorOverride) {
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(box(theme.card, theme.border, 12));
        box.setPadding(dp(9), dp(7), dp(9), dp(7));
        TextView l = new TextView(act);
        l.setText(label);
        l.setTextSize(9.5f);
        l.setTextColor(theme.textMuted);
        box.addView(l);
        TextView v = new TextView(act);
        v.setText(valStr);
        v.setTextSize(13);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setTextColor(colorOverride != null ? colorOverride : theme.textPrimary);
        v.setPadding(0, dp(2), 0, 0);
        box.addView(v);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
        if (parent.getChildCount() > 0) lp.leftMargin = dp(6);
        parent.addView(box, lp);
        return v;
    }

    private TextView[] addMetricTileWithSub(LinearLayout parent, String label, String valStr, String subStr) {
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(box(theme.card, theme.border, 12));
        box.setPadding(dp(9), dp(7), dp(9), dp(7));
        TextView l = new TextView(act);
        l.setText(label);
        l.setTextSize(9.5f);
        l.setTextColor(theme.textMuted);
        box.addView(l);
        TextView v = new TextView(act);
        v.setText(valStr);
        v.setTextSize(12.5f);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setTextColor(theme.textPrimary);
        v.setSingleLine(true);
        v.setPadding(0, dp(2), 0, 0);
        box.addView(v);
        TextView s = new TextView(act);
        s.setText(subStr);
        s.setTextSize(9.5f);
        s.setTextColor(theme.textMuted);
        s.setSingleLine(true);
        box.addView(s);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
        if (parent.getChildCount() > 0) lp.leftMargin = dp(6);
        parent.addView(box, lp);
        return new TextView[]{v, s};
    }

    private Button actionBtn(LinearLayout parent, String label, int bg, int fg, int border, int hDp, Runnable action) {
        Button b = new Button(act);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(12.5f);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(fg);
        b.setPadding(dp(6), 0, dp(6), 0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setStateListAnimator(null);
        b.setBackground(box(bg, border, 10));
        b.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(hDp), 1f);
        if (parent.getChildCount() > 0) lp.leftMargin = dp(6);
        parent.addView(b, lp);
        return b;
    }

    private Button pillBtn(String label, int bg, int fg, int border, int hDp, Runnable action) {
        Button b = new Button(act);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(11.5f);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(fg);
        b.setPadding(dp(10), 0, dp(10), 0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setStateListAnimator(null);
        b.setBackground(box(bg, border, 9));
        b.setOnClickListener(v -> action.run());
        b.setLayoutParams(new LinearLayout.LayoutParams(-2, dp(hDp)));
        return b;
    }
}
