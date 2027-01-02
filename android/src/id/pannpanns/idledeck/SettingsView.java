package id.pannpanns.idledeck;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Clean Settings tab (Remote | Theme | General) matching IdleDeck Desktop v0.5.0.
 */
final class SettingsView {
    interface Callbacks {
        void onSelectSubTab(int subTab);
        void onSelectTheme(ThemePalette palette);
        void onSelectLanguage(String langCode);
        void onOpenSetupGuide();
        void onOpenHistory();
        void onRemoteToggled(boolean running);
        void onSwitchToRemoteMode();
    }

    private SettingsView() {}

    static void build(
            final Activity act,
            final LinearLayout parent,
            final ThemePalette theme,
            final int activeSubTab,
            final Callbacks cb) {
        parent.removeAllViews();

        // Sub-navigation segmented bar (Remote | Theme | General)
        LinearLayout subTrack = new LinearLayout(act);
        subTrack.setOrientation(LinearLayout.HORIZONTAL);
        subTrack.setBackground(box(act, theme.card, theme.border, 12));
        int pad = dp(act, 4);
        subTrack.setPadding(pad, pad, pad, pad);
        LinearLayout.LayoutParams trackLp = new LinearLayout.LayoutParams(-1, dp(act, 40));
        trackLp.topMargin = dp(act, 10);
        parent.addView(subTrack, trackLp);

        String[] subLabels = {
                I18n.tr("Remote", "Remote"),
                I18n.tr("Theme", "Tema"),
                I18n.tr("General", "Umum")
        };
        for (int i = 0; i < subLabels.length; i++) {
            final int idx = i;
            boolean active = (i == activeSubTab);
            Button b = new Button(act);
            b.setText(subLabels[i]);
            b.setAllCaps(false);
            b.setTextSize(12.5f);
            b.setTypeface(Typeface.DEFAULT_BOLD);
            b.setMinWidth(0);
            b.setMinimumWidth(0);
            b.setPadding(0, 0, 0, 0);
            b.setStateListAnimator(null);
            b.setBackground(box(act, active ? theme.accent : 0x00000000, 0, 9));
            b.setTextColor(active ? theme.accentText : theme.textMuted);
            b.setOnClickListener(v -> cb.onSelectSubTab(idx));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, -1, 1f);
            if (i > 0) blp.leftMargin = dp(act, 4);
            subTrack.addView(b, blp);
        }

        if (activeSubTab == 0) {
            buildRemoteSubTab(act, parent, theme, cb);
        } else if (activeSubTab == 1) {
            buildThemeSubTab(act, parent, theme, cb);
        } else {
            buildGeneralSubTab(act, parent, theme, cb);
        }
    }

    private static void buildRemoteSubTab(
            final Activity act, LinearLayout parent, final ThemePalette theme, final Callbacks cb) {
        final boolean running = RemoteBridge.isServerRunning();
        final int clients = RemoteBridge.getConnectedClients();
        final String err = RemoteBridge.getServerError();
        final int port = RemoteBridge.getPort(act);
        final String pin = RemoteBridge.getOrCreatePin(act);

        // Card 1: Remote Server Status & Toggle
        LinearLayout statusCard = card(act, parent, theme);
        LinearLayout head = row(act, statusCard, 0);

        View dot = new View(act);
        dot.setBackground(box(act, running ? theme.success : theme.border, 0, 5));
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(act, 10), dp(act, 10));
        dotLp.rightMargin = dp(act, 8);
        head.addView(dot, dotLp);

        TextView title = title(act, I18n.tr("Remote Server (Desktop Link)", "Server Remote (Hubung Laptop)"), theme);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView badge = new TextView(act);
        badge.setText(running ? (I18n.tr("LIVE", "AKTIF") + " :" + port) : I18n.tr("OFF", "MATI"));
        badge.setTextSize(11);
        badge.setTypeface(Typeface.DEFAULT_BOLD);
        badge.setTextColor(running ? theme.success : theme.textMuted);
        badge.setBackground(box(act, running ? theme.successBg : theme.cardAlt,
                running ? theme.successBorder : theme.border, 6));
        badge.setPadding(dp(act, 8), dp(act, 3), dp(act, 8), dp(act, 3));
        head.addView(badge);

        String subMsg;
        if (!err.isEmpty()) {
            subMsg = I18n.tr("Error: ", "Galat: ") + err;
        } else if (running && clients > 0) {
            subMsg = I18n.tr(
                    clients + " IdleDeck Desktop client(s) connected. Live Grid & touch control active.",
                    clients + " laptop IdleDeck Desktop terhubung. Live Grid & kontrol sentuh aktif.");
        } else if (running) {
            subMsg = I18n.tr(
                    "Listening on port " + port + ". Open IdleDeck Desktop on your laptop and connect via Tailscale or Wi-Fi.",
                    "Siap di port " + port + ". Buka IdleDeck Desktop di laptop lalu hubungkan via Tailscale atau Wi-Fi.");
        } else {
            subMsg = I18n.tr(
                    "Control all 5 Roblox slots remotely from IdleDeck Desktop over Wi-Fi or Tailscale without USB or scrcpy.",
                    "Kontrol 5 slot Roblox jarak jauh dari IdleDeck Desktop lewat Wi-Fi atau Tailscale tanpa USB atau scrcpy.");
        }
        TextView note = muted(act, statusCard, subMsg, 8, theme);
        if (!err.isEmpty()) note.setTextColor(theme.danger);
        else if (running && clients > 0) note.setTextColor(theme.success);

        LinearLayout toggleRow = row(act, statusCard, 12);
        Button btnToggle = actionBtn(act, toggleRow,
                running ? I18n.tr("Stop Remote Server", "Matikan Server Remote")
                        : I18n.tr("Start Remote Server", "Aktifkan Server Remote"),
                running ? theme.dangerBg : theme.accent,
                running ? theme.danger : theme.accentText,
                running ? theme.danger : 0,
                42, () -> {
                    if (running) {
                        RemoteBridge.setRemoteEnabled(act, false);
                        RemoteHostService.stopService(act);
                        cb.onRemoteToggled(false);
                    } else {
                        RemoteBridge.setRemoteEnabled(act, true);
                        RemoteHostService.startService(act);
                        cb.onRemoteToggled(true);
                    }
                });
        btnToggle.setTextSize(13);

        // Card 2: Connection Credentials (Tailscale IP, Wi-Fi IP, Port, PIN)
        LinearLayout infoCard = card(act, parent, theme);
        LinearLayout infoHead = row(act, infoCard, 0);
        infoHead.addView(title(act, I18n.tr("Connection Details", "Detail Koneksi"), theme),
                new LinearLayout.LayoutParams(0, -2, 1f));
        Button btnRescanIp = pillBtn(act, I18n.tr("Refresh IPs", "Segarkan IP"),
                theme.cardAlt, theme.textPrimary, theme.border, 30, () -> cb.onSelectSubTab(0));
        infoHead.addView(btnRescanIp);

        RemoteBridge.NetworkInfoSummary net = RemoteBridge.detectLocalIps();
        addCopyRow(act, infoCard, theme,
                I18n.tr("Tailscale IP (Remote / Any Network)", "IP Tailscale (Jarak Jauh)"),
                net.tailscaleIp.isEmpty() ? I18n.tr("Not detected (open Tailscale)", "Belum terdeteksi (buka Tailscale)") : net.tailscaleIp,
                !net.tailscaleIp.isEmpty(), net.tailscaleIp);

        addCopyRow(act, infoCard, theme,
                I18n.tr("Local Wi-Fi IP", "IP Wi-Fi Lokal"),
                net.wifiIp.isEmpty() ? I18n.tr("Wi-Fi not connected", "Wi-Fi tidak tersambung") : net.wifiIp,
                !net.wifiIp.isEmpty(), net.wifiIp);

        // Port row
        muted(act, infoCard, I18n.tr("WebSocket Port", "Port WebSocket"), 10, theme);
        LinearLayout portRow = row(act, infoCard, 4);
        final EditText portEdit = new EditText(act);
        portEdit.setSingleLine(true);
        portEdit.setInputType(InputType.TYPE_CLASS_NUMBER);
        portEdit.setText(String.valueOf(port));
        portEdit.setTextColor(theme.textPrimary);
        portEdit.setHintTextColor(theme.textMuted);
        portEdit.setTextSize(13);
        portEdit.setBackground(box(act, theme.cardAlt, theme.border, 10));
        portEdit.setPadding(dp(act, 12), dp(act, 6), dp(act, 12), dp(act, 6));
        portRow.addView(portEdit, new LinearLayout.LayoutParams(0, dp(act, 38), 1f));

        Button savePort = pillBtn(act, I18n.tr("Save Port", "Simpan Port"),
                theme.cardAlt, theme.textPrimary, theme.border, 38, () -> {
                    String raw = portEdit.getText().toString().trim();
                    if (!raw.matches("\\d{4,5}")) {
                        Toast.makeText(act, I18n.tr("Enter port 1024-65535", "Masukkan port 1024-65535"), Toast.LENGTH_SHORT).show();
                        return;
                    }
                    int np = Integer.parseInt(raw);
                    if (np < 1024 || np > 65535) {
                        Toast.makeText(act, I18n.tr("Enter port 1024-65535", "Masukkan port 1024-65535"), Toast.LENGTH_SHORT).show();
                        return;
                    }
                    RemoteBridge.setPort(act, np);
                    if (RemoteBridge.isServerRunning()) {
                        RemoteHostService.stopService(act);
                        portEdit.postDelayed(() -> {
                            RemoteHostService.startService(act);
                            cb.onSelectSubTab(0);
                        }, 250);
                    } else {
                        cb.onSelectSubTab(0);
                    }
                    Toast.makeText(act, I18n.tr("Port saved: " + np, "Port disimpan: " + np), Toast.LENGTH_SHORT).show();
                });
        LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(-2, dp(act, 38));
        spLp.leftMargin = dp(act, 8);
        portRow.addView(savePort, spLp);

        // Security PIN row
        muted(act, infoCard, I18n.tr("Security PIN (Required by Desktop)", "PIN Keamanan (Wajib di Laptop)"), 10, theme);
        LinearLayout pinRow = row(act, infoCard, 4);
        TextView pinBox = new TextView(act);
        pinBox.setText(pin);
        pinBox.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        pinBox.setTextSize(17);
        pinBox.setLetterSpacing(0.18f);
        pinBox.setTextColor(theme.textPrimary);
        pinBox.setGravity(Gravity.CENTER_VERTICAL);
        pinBox.setBackground(box(act, theme.cardAlt, theme.border, 10));
        pinBox.setPadding(dp(act, 14), 0, dp(act, 14), 0);
        pinRow.addView(pinBox, new LinearLayout.LayoutParams(0, dp(act, 40), 1f));

        Button btnCopyPin = pillBtn(act, I18n.tr("Copy", "Salin"),
                theme.accent, theme.accentText, 0, 40, () -> copyText(act, "IdleDeck PIN", pin));
        LinearLayout.LayoutParams cpLp = new LinearLayout.LayoutParams(-2, dp(act, 40));
        cpLp.leftMargin = dp(act, 8);
        pinRow.addView(btnCopyPin, cpLp);

        Button btnNewPin = pillBtn(act, I18n.tr("New PIN", "PIN Baru"),
                theme.cardAlt, theme.textPrimary, theme.border, 40, () -> {
                    RemoteBridge.regeneratePin(act);
                    cb.onSelectSubTab(0);
                    Toast.makeText(act, I18n.tr("New PIN generated", "PIN baru dibuat"), Toast.LENGTH_SHORT).show();
                });
        LinearLayout.LayoutParams npLp = new LinearLayout.LayoutParams(-2, dp(act, 40));
        npLp.leftMargin = dp(act, 6);
        pinRow.addView(btnNewPin, npLp);

        muted(act, infoCard,
                I18n.tr("In IdleDeck Desktop: click Add Phone, enter Tailscale or Wi-Fi IP, Port " + port + ", and the 6-digit PIN.",
                        "Di IdleDeck Desktop: klik Tambah HP, masukkan IP Tailscale/Wi-Fi, Port " + port + ", dan PIN 6 digit."),
                10, theme);

        // Card 3: Anti-Ghost-Touch Lock & Start on Boot (for damaged screens / broken USB)
        final boolean touchLocked = TouchLockManager.isLocked();
        final boolean startOnBoot = TouchLockManager.isStartOnBootEnabled(act);

        LinearLayout shieldCard = card(act, parent, theme);
        LinearLayout shieldHead = row(act, shieldCard, 0);
        shieldHead.addView(
                title(act, I18n.tr("Touchscreen Lock & Auto-Boot", "Kunci Touchscreen & Auto-Boot"), theme),
                new LinearLayout.LayoutParams(0, -2, 1f));
        TextView lockBadge = new TextView(act);
        lockBadge.setText(touchLocked ? I18n.tr("LOCKED", "TERKUNCI") : I18n.tr("UNLOCKED", "TERBUKA"));
        lockBadge.setTextSize(10.5f);
        lockBadge.setTypeface(Typeface.DEFAULT_BOLD);
        lockBadge.setTextColor(touchLocked ? theme.success : theme.textMuted);
        lockBadge.setBackground(box(act, touchLocked ? theme.successBg : theme.cardAlt,
                touchLocked ? theme.successBorder : theme.border, 6));
        lockBadge.setPadding(dp(act, 8), dp(act, 3), dp(act, 8), dp(act, 3));
        shieldHead.addView(lockBadge);

        muted(act, shieldCard,
                I18n.tr("Block physical/ghost touches on this phone while keeping full remote control from IdleDeck Desktop or another Android.",
                        "Kunci layar sentuh fisik agar ghost touch tidak mencet sendiri, sambil tetap bisa dikontrol penuh dari Desktop atau HP Remote."),
                6, theme);

        LinearLayout lockRow = row(act, shieldCard, 10);
        actionBtn(act, lockRow,
                touchLocked ? I18n.tr("Unlock Touchscreen", "Buka Kunci Touchscreen")
                        : I18n.tr("Lock Touchscreen (Anti-Ghost)", "Kunci Touchscreen (Anti-Ghost)"),
                touchLocked ? theme.successBg : theme.cardAlt,
                touchLocked ? theme.success : theme.textPrimary,
                touchLocked ? theme.successBorder : theme.border,
                40, () -> {
                    boolean next = !TouchLockManager.isLocked();
                    boolean ok = TouchLockManager.setLocked(act, next);
                    if (!ok && next) {
                        Toast.makeText(act,
                                I18n.tr("Allow 'Display over other apps' for IdleDeck, then tap again.",
                                        "Izinkan 'Tampilkan di atas aplikasi lain' untuk IdleDeck, lalu ketuk lagi."),
                                Toast.LENGTH_LONG).show();
                    }
                    cb.onSelectSubTab(0);
                });

        LinearLayout bootRow = row(act, shieldCard, 8);
        actionBtn(act, bootRow,
                startOnBoot ? I18n.tr("Auto-Start on Boot: ON", "Auto-Start Saat HP Hidup: ON")
                        : I18n.tr("Auto-Start on Boot: OFF", "Auto-Start Saat HP Hidup: OFF"),
                startOnBoot ? theme.successBg : theme.cardAlt,
                startOnBoot ? theme.success : theme.textMuted,
                startOnBoot ? theme.successBorder : theme.border,
                38, () -> {
                    boolean next = !TouchLockManager.isStartOnBootEnabled(act);
                    TouchLockManager.setStartOnBootEnabled(act, next);
                    Toast.makeText(act,
                            next ? I18n.tr("IdleDeck Remote Server will auto-start on phone boot.",
                                    "Server Remote IdleDeck akan otomatis aktif saat HP dinyalakan.")
                                    : I18n.tr("Auto-start on boot disabled.", "Auto-start saat boot dimatikan."),
                            Toast.LENGTH_SHORT).show();
                    cb.onSelectSubTab(0);
                });

        muted(act, shieldCard,
                I18n.tr("Tip: Enable MIUI/OEM AutoStart & disable battery restrictions for IdleDeck and Tailscale so the phone reconnects automatically after reboot.",
                        "Tips: Aktifkan AutoStart MIUI/OEM & matikan pembatasan baterai untuk IdleDeck dan Tailscale agar otomatis aktif setelah HP restart."),
                8, theme);
    }

    private static void addCopyRow(
            final Activity act, LinearLayout parent, ThemePalette theme,
            String label, String displayVal, boolean canCopy, final String copyVal) {
        muted(act, parent, label, 10, theme);
        LinearLayout r = row(act, parent, 4);
        TextView val = new TextView(act);
        val.setText(displayVal);
        val.setTypeface(canCopy ? Typeface.MONOSPACE : Typeface.DEFAULT, canCopy ? Typeface.BOLD : Typeface.NORMAL);
        val.setTextSize(13);
        val.setTextColor(canCopy ? theme.textPrimary : theme.textMuted);
        val.setGravity(Gravity.CENTER_VERTICAL);
        val.setBackground(box(act, theme.cardAlt, theme.border, 10));
        val.setPadding(dp(act, 12), 0, dp(act, 12), 0);
        r.addView(val, new LinearLayout.LayoutParams(0, dp(act, 38), 1f));

        if (canCopy) {
            Button btn = pillBtn(act, I18n.tr("Copy", "Salin"),
                    theme.cardAlt, theme.textPrimary, theme.border, 38,
                    () -> copyText(act, label, copyVal));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(act, 38));
            lp.leftMargin = dp(act, 8);
            r.addView(btn, lp);
        }
    }

    private static void buildThemeSubTab(
            final Activity act, LinearLayout parent, final ThemePalette current, final Callbacks cb) {
        LinearLayout c = card(act, parent, current);
        c.addView(title(act, I18n.tr("IdleDeck Themes (5 Palettes)", "Tema IdleDeck (5 Varian)"), current));
        muted(act, c,
                I18n.tr("Calibrated for WCAG AA readability and matched 1:1 with IdleDeck Desktop.",
                        "Terkalibrasi kontras WCAG AA dan serasi 1:1 dengan IdleDeck Desktop."),
                4, current);

        for (final ThemePalette p : ThemePalette.ALL) {
            boolean active = p.id.equals(current.id);
            LinearLayout item = new LinearLayout(act);
            item.setOrientation(LinearLayout.HORIZONTAL);
            item.setGravity(Gravity.CENTER_VERTICAL);
            item.setBackground(box(act, p.surface, active ? current.accent : current.border, 12));
            item.setPadding(dp(act, 12), dp(act, 12), dp(act, 12), dp(act, 12));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = dp(act, 8);
            item.setOnClickListener(v -> cb.onSelectTheme(p));

            // Mini color swatches
            LinearLayout swatches = new LinearLayout(act);
            swatches.setOrientation(LinearLayout.HORIZONTAL);
            swatches.setGravity(Gravity.CENTER_VERTICAL);
            addSwatch(act, swatches, p.card, p.border);
            addSwatch(act, swatches, p.accent, 0);
            addSwatch(act, swatches, p.success, 0);
            item.addView(swatches);

            TextView name = new TextView(act);
            name.setText(p.label);
            name.setTextSize(14);
            name.setTypeface(Typeface.DEFAULT_BOLD);
            name.setTextColor(p.textPrimary);
            LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(0, -2, 1f);
            nameLp.leftMargin = dp(act, 10);
            item.addView(name, nameLp);

            if (active) {
                TextView tag = new TextView(act);
                tag.setText(I18n.tr("Active", "Aktif"));
                tag.setTextSize(11);
                tag.setTypeface(Typeface.DEFAULT_BOLD);
                tag.setTextColor(p.accentText);
                tag.setBackground(box(act, p.accent, 0, 6));
                tag.setPadding(dp(act, 8), dp(act, 3), dp(act, 8), dp(act, 3));
                item.addView(tag);
            }
            c.addView(item, lp);
        }
    }

    private static void addSwatch(Activity act, LinearLayout parent, int fill, int stroke) {
        View v = new View(act);
        v.setBackground(box(act, fill, stroke, 6));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(act, 14), dp(act, 14));
        if (parent.getChildCount() > 0) lp.leftMargin = dp(act, 5);
        parent.addView(v, lp);
    }

    private static void buildGeneralSubTab(
            final Activity act, LinearLayout parent, final ThemePalette theme, final Callbacks cb) {
        // App Mode Switcher Card (Server Host vs Remote Controller)
        LinearLayout modeCard = card(act, parent, theme);
        modeCard.addView(title(act, I18n.tr("App Mode · Server (AFK Host)", "Mode Aplikasi · Server (HP AFK)"), theme));
        muted(act, modeCard,
                I18n.tr("Server Mode runs Roblox & Shizuku on this phone for 24/7 AFK. Switch to Remote Mode to control another IdleDeck Server phone from this Android device without a PC.",
                        "Mode Server menjalankan Roblox & Shizuku di HP ini untuk AFK 24/7. Pindah ke Mode Remote untuk mengontrol HP Server IdleDeck lain dari HP ini tanpa laptop."),
                4, theme);
        LinearLayout modeRow = row(act, modeCard, 10);
        actionBtn(act, modeRow, I18n.tr("Switch to Remote Mode (Controller)", "Pindah ke Mode Remote (Kontroler)"),
                theme.accent, theme.accentText, 0, 42, cb::onSwitchToRemoteMode);

        // Display DPI Recommendation Card
        LinearLayout dpiCard = card(act, parent, theme);
        dpiCard.addView(title(act, I18n.tr("Display DPI Setting", "Pengaturan DPI Layar"), theme));
        int curDpi = act.getResources().getDisplayMetrics().densityDpi;
        int curSw = act.getResources().getConfiguration().smallestScreenWidthDp;
        muted(act, dpiCard,
                I18n.tr("Current device: Smallest Width " + curSw + " dp (" + curDpi + " dpi)\n"
                                + "Recommended for wide 6-slot Live Grid & Sidebar: Developer Options -> Smallest width = 720 – 760 dp (~228 dpi).",
                        "HP saat ini: Lebar terkecil " + curSw + " dp (" + curDpi + " dpi)\n"
                                + "Rekomendasi untuk tampilan Live Grid 6-slot & Sidebar lega: Opsi Developer -> Lebar terkecil = 720 – 760 dp (~228 dpi)."),
                4, theme);

        // Language Card
        LinearLayout langCard = card(act, parent, theme);
        langCard.addView(title(act, I18n.tr("Language", "Bahasa"), theme));
        muted(act, langCard,
                I18n.tr("Switch interface language instantly without restarting.",
                        "Ubah bahasa tampilan langsung tanpa memulai ulang aplikasi."),
                4, theme);

        LinearLayout langRow = row(act, langCard, 10);
        boolean isId = I18n.isIndonesian();
        actionBtn(act, langRow, "English",
                !isId ? theme.accent : theme.cardAlt,
                !isId ? theme.accentText : theme.textPrimary,
                !isId ? 0 : theme.border, 40, () -> cb.onSelectLanguage(I18n.EN));
        actionBtn(act, langRow, "Bahasa Indonesia",
                isId ? theme.accent : theme.cardAlt,
                isId ? theme.accentText : theme.textPrimary,
                isId ? 0 : theme.border, 40, () -> cb.onSelectLanguage(I18n.ID));

        // Tools & About Card
        LinearLayout aboutCard = card(act, parent, theme);
        aboutCard.addView(title(act, I18n.tr("Setup & Diagnostics", "Panduan & Diagnostik"), theme));
        LinearLayout r = row(act, aboutCard, 10);
        actionBtn(act, r, I18n.tr("Setup Guide", "Panduan Setup"),
                theme.cardAlt, theme.textPrimary, theme.border, 40, cb::onOpenSetupGuide);
        actionBtn(act, r, I18n.tr("Activity Log", "Riwayat Log"),
                theme.cardAlt, theme.textPrimary, theme.border, 40, cb::onOpenHistory);

        String ver = RemoteBridge.appVersionName(act);
        muted(act, aboutCard,
                "IdleDeck Android v" + ver + "  ·  Protocol v1  ·  Engine v" + Protocol.SERVICE_VERSION
                        + "\n" + RemoteBridge.deviceDisplayName() + " · Android " + android.os.Build.VERSION.RELEASE
                        + "\n© pannpanns",
                12, theme);
    }

    private static void copyText(Activity act, String label, String text) {
        ClipboardManager cm = (ClipboardManager) act.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText(label, text));
            Toast.makeText(act, I18n.tr("Copied: " + text, "Disalin: " + text), Toast.LENGTH_SHORT).show();
        }
    }

    private static int dp(Activity act, int n) {
        return Math.round(n * act.getResources().getDisplayMetrics().density);
    }

    private static GradientDrawable box(Activity act, int fill, int stroke, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(act, radiusDp));
        if (stroke != 0) g.setStroke(Math.max(1, dp(act, 1)), stroke);
        return g;
    }

    private static LinearLayout card(Activity act, LinearLayout parent, ThemePalette theme) {
        LinearLayout c = new LinearLayout(act);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(box(act, theme.card, theme.border, 16));
        int p = dp(act, 15);
        c.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(act, 12);
        parent.addView(c, lp);
        return c;
    }

    private static LinearLayout row(Activity act, LinearLayout parent, int topMarginDp) {
        LinearLayout r = new LinearLayout(act);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(act, topMarginDp);
        parent.addView(r, lp);
        return r;
    }

    private static TextView title(Activity act, String text, ThemePalette theme) {
        TextView tv = new TextView(act);
        tv.setText(text);
        tv.setTextSize(15);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(theme.textPrimary);
        return tv;
    }

    private static TextView muted(Activity act, LinearLayout parent, String text, int topMarginDp, ThemePalette theme) {
        TextView tv = new TextView(act);
        tv.setText(text);
        tv.setTextSize(12);
        tv.setTextColor(theme.textMuted);
        tv.setLineSpacing(0f, 1.18f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(act, topMarginDp);
        parent.addView(tv, lp);
        return tv;
    }

    private static Button actionBtn(
            Activity act, LinearLayout row, String label, int bg, int fg, int border, int hDp, Runnable action) {
        Button b = new Button(act);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(13);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(fg);
        b.setPadding(dp(act, 8), 0, dp(act, 8), 0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setStateListAnimator(null);
        b.setBackground(box(act, bg, border, 10));
        b.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(act, hDp), 1f);
        if (row.getChildCount() > 0) lp.leftMargin = dp(act, 8);
        row.addView(b, lp);
        return b;
    }

    private static Button pillBtn(
            Activity act, String label, int bg, int fg, int border, int hDp, Runnable action) {
        Button b = new Button(act);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(12);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(fg);
        b.setPadding(dp(act, 12), 0, dp(act, 12), 0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setStateListAnimator(null);
        b.setBackground(box(act, bg, border, 10));
        b.setOnClickListener(v -> action.run());
        b.setLayoutParams(new LinearLayout.LayoutParams(-2, dp(act, hDp)));
        return b;
    }
}
