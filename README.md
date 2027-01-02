# IdleDeck

Native Rust Windows desktop controller and Android companion app for running, monitoring, and remotely controlling multi-instance Roblox sessions (up to 12 virtual displays) over local Wi-Fi or **Tailscale**, without requiring USB cables or `scrcpy`.

## Downloads

Get the latest binaries from [GitHub Releases](https://github.com/pannpanns/IdleDeck/releases/latest):

| Platform | File | Notes |
| :--- | :--- | :--- |
| **Windows (x64) Installer** | [IdleDeck-Setup-windows-x64.exe](https://github.com/pannpanns/IdleDeck/releases/download/v1.1.3/IdleDeck-Setup-windows-x64.exe) | Recommended. Installs a clean single-file `IdleDeck.exe` with Start Menu & Desktop shortcuts, built-in uninstaller, and bundled `scrcpy` + `ADB`. |
| **Windows (x64) Portable** | [IdleDeck-Portable-windows-x64.exe](https://github.com/pannpanns/IdleDeck/releases/download/v1.1.3/IdleDeck-Portable-windows-x64.exe) | Run directly without installing. |
| **Android (10+ / API 29+)** | [IdleDeck-Android-1.1.3.apk](https://github.com/pannpanns/IdleDeck/releases/download/v1.1.3/IdleDeck-Android-1.1.3.apk) | Dual-mode Android app: **Server Mode (AFK Host)** with Shizuku + **Remote Mode (Controller)** to control an AFK phone from another Android phone without a PC. Includes live CPU Temp + CPU %, System RAM Used/Available, and BlackBox64 10-Pack support. |
| **BlackBox64 Clone 10-Pack** | [IdleDeck-BlackBox64-10Pack.zip](https://github.com/pannpanns/IdleDeck/releases/download/v1.1.3/IdleDeck-BlackBox64-10Pack.zip) | Optional lightweight ad-free cloner pack (`BlackBox64-01.apk` through `BlackBox64-10.apk`). Install as many clones as your phone's RAM supports for uniform, fast `Fit All` auto-mapping. |

## Key Features

- **Dual-Mode Android (Server & Remote Controller)**: Run **Server Mode** on your AFK phone (Shizuku + multi-Roblox) or **Remote Mode** on a second Android phone to view Live Grid, Phone Screen, and Inventory & Gems over Wi-Fi or Tailscale — no laptop required!
- **Touchscreen Lock (Anti-Ghost-Touch) & Auto-Start on Boot**: Lock physical touches on a phone with a broken/ghost-touch screen while retaining full remote touch control from IdleDeck Desktop & Remote Android, plus automatic `RemoteHostService` startup on device reboot (`Settings -> Remote`).
- **Live Hardware Telemetry**: Real-time **Processor Temperature + CPU Usage %** and **System RAM Used / Available** alongside per-slot RAM on both Desktop and Android.
- **Live Grid & Full View**: Monitor up to 12 virtual Roblox displays at once, rename accounts cleanly (`Slot (AccountName)`), trigger `Fit All` / `Join All` / `Recover`, hold `Stop All` (1.2s safety hold), and control any slot directly with mouse drag, scroll, and keyboard input.
- **Live Phone Screen (`Ctrl+2`)**: Mirror and control the phone's full main screen (`Display 0`, portrait or landscape) remotely over Wi-Fi or Tailscale with `Back` / `Home` / `Recents` / `Notif` / `Wake` controls and 1-click shortcuts (`Update Roblox (Play Store)`, `IdleDeck`, `Tailscale`, `Shizuku`, `Phone Settings`).
- **Inventory & Gems (`Ctrl+3`)**: Per-account **Anime Pixel Legends** tracker with top-right Blue/Pink Gems OCR detection, session gain tracking, and a complete Raid Drops catalog (**Arsenal Horror**, **Siege Golem**, **Owl Empress**, **Krampus**, and **Special/Retired** raids) separated per account.
- **Bundled USB & ADB (`scrcpy`)**: Built-in `scrcpy` + `ADB` binaries with auto-refreshing device detection and an interactive ADB terminal (no manual path configuration required).
- **5 Matched Themes & Bilingual UI**: `Modern Black Glass`, `True Black OLED`, `Graphite Slate`, `Forest Moss`, and `Paper Light`, plus instant switching between **English** (default) and **Bahasa Indonesia**.
- **Built-in Auto-Updater**: Check and install new Windows releases directly from **Settings -> Updates**.

---

## How to Use

### 1. Set Up Your Android Phone

1. **Install IdleDeck Android**: Download and install `IdleDeck-Android-1.1.3.apk` from [GitHub Releases](https://github.com/pannpanns/IdleDeck/releases/latest), then choose **Server Mode (AFK Host)** on your AFK phone (or **Remote Mode** on a controller phone).
2. **Recommended Display DPI (Optional, for wide Live Grid & Sidebar)**:
   - On your Android phone, open **Settings -> Developer Options -> Smallest width** (*Lebar terkecil*) and set it to **`720` – `760` dp** (`~228 dpi` on 1080p screens) for the cleanest wide 6-slot Live Grid and sidebar rail layout.
2. **Install & Start Shizuku (No Root Required)**:
   - Install [Shizuku](https://shizuku.rikka.app/guide/setup/) on your phone.
   - Enable **Developer Options** and **Wireless Debugging** (Android 11+), then pair and start Shizuku (or start it via USB ADB on Android 10).
3. **Grant Shizuku Permission**:
   - Open **IdleDeck** on your phone and grant Shizuku permission when prompted.
   - The top status line will change to `Shizuku Ready`.
4. **Sign In to Roblox (and BlackBox64 Clones)**:
   - Sign in to your primary Roblox app (`Utama`). IdleDeck never asks for or stores your Roblox password.
   - For additional slots (up to 10 clones, no XSpace/Multiverse/Work Profiles needed), download `IdleDeck-BlackBox64-10Pack.zip` from [GitHub Releases](https://github.com/pannpanns/IdleDeck/releases/latest), install as many `BlackBox64-01.apk` .. `BlackBox64-10.apk` APKs as your phone's RAM supports, open each BlackBox -> tap `+` -> add **Roblox** -> sign in once, then tap **Re-check** in IdleDeck.
   - *Tip*: If the **Installed App** list appears empty in a newly installed BlackBox, force-stop that BlackBox app and reopen it directly from your phone's launcher icon so it reloads the installed app list.
5. **Start the Remote Server**:
   - Open **Settings -> Remote** inside IdleDeck Android.
   - Tap **Start Remote Server**.
   - Note your **Local Wi-Fi IP** (for same-network control) or **Tailscale IP** (for remote control from anywhere), the **WebSocket Port** (default `8765`), and the **6-digit Security PIN**.

### 2. Set Up IdleDeck Desktop on Windows

1. Download and run `IdleDeck-Setup-windows-x64.exe` (or run the portable `.exe`).
2. Click **Add Phone Device** in the left sidebar.
3. Choose **Tailscale** or **Local Wi-Fi**, give the device a name, and enter:
   - **Host / IP**: The IP shown in IdleDeck Android (**Settings -> Remote**).
   - **Port**: `8765` (default).
   - **Security PIN**: The 6-digit PIN shown in IdleDeck Android.
4. Click **Test & Save**, then **Connect**.

### 3. Remote Control from Anywhere with Tailscale (Free)

If your laptop and phone are on different networks (for example, controlling your home phone while away):

1. Install **Tailscale** on both your [Windows PC](https://tailscale.com/download/windows) and your Android phone (Google Play Store), and sign in with the same account.
2. Turn Tailscale **On** on both devices.
3. In **IdleDeck Android -> Settings -> Remote**, tap **Refresh IPs** to view your `100.x.x.x` Tailscale IP, then use that IP in IdleDeck Desktop.

> **Important Tip if Roblox Shows "Connection Error" While Tailscale Is Active:**
> If your Android phone uses a custom **Private DNS** (such as `dns.adguard-dns.com`), Android can conflict with Tailscale's VPN DNS and block domain resolution for games. Fix this in one of two ways:
> - **Recommended**: Open the **Tailscale** app on Android -> **Settings -> Split Tunneling** -> exclude **Roblox** (and any cloner apps), and turn off **Use Tailscale DNS**. Roblox traffic goes straight over Wi-Fi with zero VPN overhead while IdleDeck stays reachable over Tailscale.
> - **Alternative**: In Android **Settings -> Private DNS**, switch from a custom hostname to **Automatic** or **Off**.

### 4. Daily Controls in IdleDeck Desktop

- **Live Grid (`Ctrl+1`)**: Click **Fit All** to open your slots into virtual displays, click any slot title to rename it, click directly inside a tile to tap/drag, or click **Full View** for full-screen mouse & keyboard control.
- **Phone Screen (`Ctrl+2`)**: View and operate the entire phone screen remotely (ideal for updating Roblox in Play Store, checking Tailscale/Shizuku, or changing phone settings without `scrcpy`).
- **Automation (`Ctrl+4`)**: Configure Anti-AFK intervals (`Off / 3m / 5m / 10m / 15m`) and HD Discord Webhook reports.
- **Performance (`Ctrl+5`)**: Set custom FPS limits, Auto-Trim RAM intervals, HD stream resolution (`540p` to `Ultra HD`), and custom **Live Grid FPS** (`1-60`) & **Full View / Phone Screen FPS** (`1-60`).
- **USB & ADB (`Ctrl+6`)**: Launch bundled `scrcpy`, install APKs, or run ADB commands directly from the built-in terminal.
- **Settings (`Ctrl+7`)**: Switch between 5 themes, check for desktop updates, or toggle language (**English** / **Bahasa Indonesia**).

---

## Privacy & Security

- IdleDeck never collects Roblox credentials or sends telemetry to external servers.
- All desktop-to-phone communication runs directly between your devices over your local Wi-Fi or your private Tailscale network and requires the 6-digit PIN configured on your phone.
- Screenshots are captured and transmitted only while you actively view a live stream or when you explicitly enable Discord Webhook reporting.

## Building from Source

- **Desktop (Windows / Rust 2024)**:
  ```powershell
  cargo test --workspace
  cargo build --release -p idledeck-desktop
  ```
- **Android (JDK 11+ & Android SDK 35 / Build-Tools 36.0.0)**:
  ```powershell
  powershell -ExecutionPolicy Bypass -File android\build.ps1
  ```
