# IdleDeck Desktop

Native Rust Windows controller untuk mengelola multi-instance Android **IdleDeck** (Live Grid, Full View mouse/keyboard interaktif, Anti-AFK, Discord Webhook HD, Auto Trim, USB/ADB + `scrcpy` launcher, dan Terminal ADB bawaan).

## Fitur Utama
- **Native GPU UI (`rust-glass` / `wgpu` DX12)**: ringan, modern, tanpa bloat Electron.
- **5 Varian Tema Resmi**: `Modern Black Glass`, `True Black OLED`, `Graphite Slate`, `Forest Moss`, dan `Paper Light`.
- **Live Grid & Full View Interaktif**: pantau 5 slot sekaligus, rename 1-klik (`Cloner (nama akun)`), tombol tahan 1,2 detik `Stop Semua`, dan klik/drag/ketik langsung ke layar virtual HP via Wi-Fi atau **Tailscale** (tanpa `scrcpy`).
- **USB & ADB (`scrcpy`) + Terminal Interaktif**: scan perangkat kabel/wireless ADB, 1-klik buka/stop `scrcpy` (`-S`, `-w`, `--no-audio`), `Start Shizuku`, `Wireless 5555`, `Install APK`, dan konsol ADB langsung di dalam aplikasi.
- **Mode Simulator Offline**: uji seluruh antarmuka dan alur klik di laptop sebelum menyambungkan ke HP asli.

## Build Otomatis (GitHub Actions)
Setiap `push` ke branch `main` (atau klik **Run workflow** di tab **Actions**) otomatis menjalankan `cargo test --workspace` dan membangun `IdleDeck-Desktop-windows-x64.exe` yang siap diunduh di bagian **Artifacts**.
