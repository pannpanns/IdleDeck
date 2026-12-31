//! Rustify-style single-file Windows Setup & Uninstaller for IdleDeck Desktop.
//!
//! Installing writes ONLY a single `IdleDeck.exe` into `%LOCALAPPDATA%\Programs\IdleDeck\`
//! (zero `unins000.exe`, zero `.dat`, zero loose `.ico` files) and registers clean Start Menu,
//! Desktop, and Windows Add/Remove Programs entries pointing to `IdleDeck.exe --uninstall`.

#[cfg(windows)]
use std::os::windows::process::CommandExt;
use std::fs::File;
use std::io::{self, Read, Seek, SeekFrom};
use std::path::{Path, PathBuf};
use std::process::Command;
use std::sync::mpsc;
use std::time::Duration;

use rust_glass::context::HostCommand;
use rust_glass::input::Key;
use rust_glass::prelude::*;

use crate::theme::Palette;
use crate::widgets::{BtnVariant, deck_button, label_styled, label_wrapped, paint_brand_mark};
use idledeck_core::config::ThemeId;

pub const SETUP_TRAILER: &[u8; 17] = b"IdleDeck.Setup.v1";
const CREATE_NO_WINDOW: u32 = 0x0800_0000;

pub fn has_setup_trailer(path: &Path) -> bool {
    let Ok(mut f) = File::open(path) else { return false };
    let Ok(meta) = f.metadata() else { return false };
    if meta.len() < SETUP_TRAILER.len() as u64 {
        return false;
    }
    let mut tail = [0u8; SETUP_TRAILER.len()];
    if f.seek(SeekFrom::End(-(SETUP_TRAILER.len() as i64))).is_err() {
        return false;
    }
    f.read_exact(&mut tail).is_ok() && &tail == SETUP_TRAILER
}

pub fn default_install_dir() -> PathBuf {
    if let Some(local) = std::env::var_os("LOCALAPPDATA") {
        return PathBuf::from(local).join("Programs").join("IdleDeck");
    }
    PathBuf::from(r"C:\IdleDeck")
}

/// Entrypoint hook called at the very start of `main()`.
/// Returns `Some(result)` when Setup/Uninstall ran (and app should exit),
/// or `None` to continue launching the normal IdleDeck Desktop window.
pub fn startup() -> Option<Result<(), String>> {
    let exe = std::env::current_exe().ok()?;
    let arg = std::env::args().nth(1);
    let is_uninstall = arg.as_deref() == Some("--uninstall");
    let is_install_flag = arg.as_deref() == Some("--install");
    let is_silent = arg.as_deref() == Some("--silent-install");
    let is_trailer_setup = has_setup_trailer(&exe);

    if is_silent {
        let dir = existing_install_dir().unwrap_or_else(default_install_dir);
        let desktop = desktop_shortcut_path().is_some_and(|p| p.exists());
        match perform_install(&exe, &dir, desktop, false) {
            Ok(target) => {
                let _ = Command::new(&target).current_dir(&dir).spawn();
                return Some(Ok(()));
            }
            Err(e) => return Some(Err(e)),
        }
    }

    if !is_uninstall && !is_install_flag && !is_trailer_setup {
        return None;
    }

    let existing = existing_install_dir();
    let dir = existing.clone().unwrap_or_else(default_install_dir);
    let app = SetupApp {
        exe_path: exe,
        dir_text: dir.to_string_lossy().into_owned(),
        desktop_shortcut: existing.is_none() || desktop_shortcut_path().is_some_and(|p| p.exists()),
        autostart: false,
        existing: existing.is_some(),
        remove: is_uninstall,
        brand_image: None,
        task_rx: None,
        error: String::new(),
        status_note: String::new(),
        startup_anim: Spring::new(0.0),
    };

    Some(run(
        Options {
            title: if is_uninstall {
                "Uninstall IdleDeck".into()
            } else {
                "IdleDeck Setup".into()
            },
            app_id: "idledeck.setup".into(),
            size: (540.0, 420.0),
            min_size: (500.0, 390.0),
            low_power: true,
            icon: crate::load_window_icon(),
            title_bar_follows_theme: true,
            ..Options::default()
        },
        app,
    ))
}

struct SetupApp {
    exe_path: PathBuf,
    dir_text: String,
    desktop_shortcut: bool,
    autostart: bool,
    existing: bool,
    remove: bool,
    brand_image: Option<ImageId>,
    task_rx: Option<mpsc::Receiver<Result<Option<PathBuf>, String>>>,
    error: String,
    status_note: String,
    startup_anim: Spring,
}

impl SetupApp {
    fn begin_action(&mut self, ctx: &mut Context) {
        if self.task_rx.is_some() {
            return;
        }
        self.error.clear();
        let exe = self.exe_path.clone();
        let dir = PathBuf::from(self.dir_text.trim());
        let desktop = self.desktop_shortcut;
        let autostart = self.autostart;
        let remove = self.remove;
        self.status_note = if remove {
            "Menghapus IdleDeck & shortcut...".into()
        } else {
            "Memasang IdleDeck.exe (single-file) & shortcut...".into()
        };

        let (tx, rx) = mpsc::channel();
        self.task_rx = Some(rx);
        std::thread::spawn(move || {
            let res = if remove {
                perform_uninstall(&exe).map(|()| None)
            } else {
                perform_install(&exe, &dir, desktop, autostart).map(Some)
            };
            let _ = tx.send(res);
        });
        ctx.request_repaint();
    }

    fn poll_task(&mut self, ctx: &mut Context) {
        let Some(rx) = &self.task_rx else { return };
        match rx.try_recv() {
            Err(mpsc::TryRecvError::Empty) => {
                ctx.request_repaint_after(Duration::from_millis(40));
            }
            Err(_) => {
                self.task_rx = None;
                self.error = "Proses pemasangan terhenti tak terduga.".into();
            }
            Ok(Ok(Some(installed_exe))) => {
                self.task_rx = None;
                if let Some(parent) = installed_exe.parent() {
                    let _ = Command::new(&installed_exe).current_dir(parent).spawn();
                }
                ctx.host_commands.push(HostCommand::Close);
            }
            Ok(Ok(None)) => {
                self.task_rx = None;
                ctx.host_commands.push(HostCommand::Close);
            }
            Ok(Err(e)) => {
                self.task_rx = None;
                self.status_note.clear();
                self.error = e;
            }
        }
    }
}

impl App for SetupApp {
    fn setup(&mut self, ctx: &mut Context) {
        ctx.quality = Quality::Reduced;
        if let Some(icon) = crate::load_window_icon() {
            self.brand_image = Some(ctx.add_image(icon.width, icon.height, icon.rgba));
        }
    }

    fn update(&mut self, ctx: &mut Context, _: &FrameInfo) {
        self.poll_task(ctx);

        let pal = Palette::of(ThemeId::ModernBlackGlass);
        pal.apply_to_context(ThemeId::ModernBlackGlass, ctx, true, false);
        ctx.clear_color = pal.bg;
        let screen = ctx.screen;
        ctx.background().fill(screen, 0.0, pal.bg);

        if self.task_rx.is_none() && ctx.input.take_key(Key::Escape) {
            ctx.host_commands.push(HostCommand::Close);
        }

        let tune = ctx.tuning(Tuning::new(0.32, 0.94));
        if self.startup_anim.step(1.0, tune, ctx.dt) {
            ctx.request_repaint();
        }
        let t = self.startup_anim.value.clamp(0.0, 1.0);
        let area = ctx.screen.shrink(22.0);
        let busy = self.task_rx.is_some();

        region(ctx, "setup_root", area, |ui| {
            ui.opacity = t.max(0.05);
            let w = ui.available_width();

            // Header with user iD logo
            let hdr = ui.allocate(vec2(w, 60.0));
            let title = if self.remove {
                "Uninstall IdleDeck Desktop"
            } else if self.existing {
                "Perbarui IdleDeck Desktop"
            } else {
                "Pasang IdleDeck Desktop"
            };
            let sub = if self.remove {
                "Menghapus IdleDeck.exe, shortcut, dan entri Windows Apps."
            } else {
                concat!(
                    "Versi v",
                    env!("CARGO_PKG_VERSION"),
                    "  ·  Single-file bersih (hanya IdleDeck.exe) + scrcpy & ADB bawaan"
                )
            };
            let tl = ui.layout_text(title, &TextStyle::new(19.0).weight(Weight::Bold));
            let sl = ui.layout_text(sub, &TextStyle::new(11.5).wrap((w - 64.0).max(120.0)));
            {
                let mut p = ui.painter();
                if let Some(img) = self.brand_image {
                    paint_brand_mark(&mut p, hdr.min + vec2(0.0, 4.0), 48.0, img);
                }
                p.text(hdr.min + vec2(60.0, 6.0), &tl, pal.text);
                p.text(hdr.min + vec2(60.0, 32.0), &sl, pal.muted);
            }

            ui.space(12.0);
            let div = ui.allocate(vec2(w, 1.0));
            ui.painter().fill(div, 0.0, pal.border);
            ui.space(14.0);

            if self.remove {
                label_wrapped(
                    ui,
                    "IdleDeck.exe dan shortcut akan dihapus dari laptop ini. File konfigurasi Anda di AppData tetap aman jika suatu saat ingin pasang ulang.",
                    12.5,
                    Weight::Regular,
                    pal.secondary,
                );
                ui.space(8.0);
                label_styled(ui, &self.dir_text, 12.0, Weight::Medium, pal.muted);
            } else {
                label_styled(ui, "Folder Pemasangan", 12.0, Weight::Semibold, pal.secondary);
                ui.space(4.0);
                ui.add_enabled(!busy, |ui| {
                    ui.add(
                        TextEdit::new(&mut self.dir_text)
                            .hint(r"C:\Users\...\AppData\Local\Programs\IdleDeck")
                            .width(w)
                            .corner(9.0),
                    );
                });
                ui.space(10.0);
                ui.add_enabled(!busy, |ui| {
                    ui.add(Checkbox::new(&mut self.desktop_shortcut, "Buat shortcut IdleDeck di Desktop").width(w));
                    ui.add(
                        Checkbox::new(
                            &mut self.autostart,
                            "Jalankan IdleDeck otomatis saat Windows dinyalakan",
                        )
                        .width(w),
                    );
                });
            }

            ui.space(12.0);
            if busy {
                ui.horizontal(|ui| {
                    ui.add(Spinner::new().size(18.0));
                    ui.space(6.0);
                    label_styled(ui, &self.status_note, 12.5, Weight::Medium, pal.accent);
                });
            } else if !self.error.is_empty() {
                label_wrapped(ui, &self.error, 12.0, Weight::Medium, pal.danger);
            }

            let push = (ui.available_height() - 44.0).max(16.0);
            ui.space(push);

            ui.horizontal_right(|ui| {
                ui.add_enabled(!busy, |ui| {
                    if deck_button(ui, pal, "Batal", BtnVariant::Ghost, Some(88.0), 38.0, None).clicked {
                        ui.ctx.host_commands.push(HostCommand::Close);
                    }
                    let primary_lbl = if self.remove {
                        "Hapus IdleDeck"
                    } else if self.existing {
                        "Perbarui Sekarang"
                    } else {
                        "Pasang IdleDeck"
                    };
                    let var = if self.remove { BtnVariant::Danger } else { BtnVariant::Primary };
                    if deck_button(ui, pal, primary_lbl, var, Some(154.0), 38.0, None).clicked {
                        self.begin_action(ui.ctx);
                    }
                });
            });
        });
    }
}

fn desktop_shortcut_path() -> Option<PathBuf> {
    std::env::var_os("USERPROFILE").map(|p| PathBuf::from(p).join("Desktop").join("IdleDeck.lnk"))
}

fn existing_install_dir() -> Option<PathBuf> {
    let default_d = default_install_dir();
    if default_d.join("IdleDeck.exe").exists() {
        return Some(default_d);
    }
    None
}

fn copy_stripped_payload(source: &Path, dest: &Path) -> io::Result<()> {
    let mut input = File::open(source)?;
    let mut size = input.metadata()?.len();
    if has_setup_trailer(source) {
        size = size.saturating_sub(SETUP_TRAILER.len() as u64);
    }
    input.seek(SeekFrom::Start(0))?;
    let tmp = dest.with_extension("exe.tmp");
    {
        let mut output = File::create(&tmp)?;
        let copied = io::copy(&mut input.take(size), &mut output)?;
        if copied != size {
            return Err(io::Error::other("Ukuran file salinan tidak lengkap"));
        }
        output.sync_all()?;
    }
    if dest.exists() {
        let _ = std::fs::remove_file(dest);
    }
    std::fs::rename(&tmp, dest)?;
    Ok(())
}

fn perform_install(source_exe: &Path, dir: &Path, desktop: bool, autostart: bool) -> Result<PathBuf, String> {
    if dir.as_os_str().is_empty() {
        return Err("Folder pemasangan tidak boleh kosong.".into());
    }
    std::fs::create_dir_all(dir).map_err(|e| format!("Gagal membuat folder {}: {e}", dir.display()))?;

    let target_exe = dir.join("IdleDeck.exe");
    let same_file = source_exe
        .canonicalize()
        .ok()
        .zip(target_exe.canonicalize().ok())
        .is_some_and(|(a, b)| a == b);

    if !same_file {
        // Gracefully close any older running IdleDeck.exe before replacing the single file
        #[cfg(windows)]
        {
            let cur_pid = std::process::id();
            let ps_kill = format!(
                "Get-Process -Name 'IdleDeck' -ErrorAction SilentlyContinue | Where-Object {{ $_.Id -ne {cur_pid} }} | Stop-Process -Force -ErrorAction SilentlyContinue"
            );
            let _ = Command::new("powershell.exe")
                .args(["-NoProfile", "-WindowStyle", "Hidden", "-Command", &ps_kill])
                .creation_flags(CREATE_NO_WINDOW)
                .status();
            std::thread::sleep(Duration::from_millis(350));
        }

        // Remove any leftover Inno Setup files from older v0.3.0 installs so folder stays 1 single file!
        for legacy in ["idledeck.ico", "unins000.exe", "unins000.dat"] {
            let p = dir.join(legacy);
            if p.exists() {
                let _ = std::fs::remove_file(p);
            }
        }

        copy_stripped_payload(source_exe, &target_exe)
            .map_err(|e| format!("Gagal menyalin IdleDeck.exe (pastikan IdleDeck tidak terkunci): {e}"))?;
    }

    #[cfg(windows)]
    {
        let exe_str = target_exe.to_string_lossy().replace('\'', "''");
        let dir_str = dir.to_string_lossy().replace('\'', "''");
        let ver = env!("CARGO_PKG_VERSION");
        let size_kb = target_exe.metadata().map(|m| m.len().div_ceil(1024)).unwrap_or(14000);
        let mk_desk = if desktop { "$true" } else { "$false" };
        let mk_auto = if autostart { "$true" } else { "$false" };

        let ps = format!(
            "$ws = New-Object -ComObject WScript.Shell;\
             $sm = Join-Path $env:APPDATA 'Microsoft\\Windows\\Start Menu\\Programs\\IdleDeck.lnk';\
             $s1 = $ws.CreateShortcut($sm); $s1.TargetPath = '{exe_str}'; $s1.WorkingDirectory = '{dir_str}'; $s1.IconLocation = '{exe_str},0'; $s1.Save();\
             $dk = Join-Path ([Environment]::GetFolderPath('Desktop')) 'IdleDeck.lnk';\
             if ({mk_desk}) {{ $s2 = $ws.CreateShortcut($dk); $s2.TargetPath = '{exe_str}'; $s2.WorkingDirectory = '{dir_str}'; $s2.IconLocation = '{exe_str},0'; $s2.Save() }} elseif (Test-Path $dk) {{ Remove-Item $dk -Force -ErrorAction SilentlyContinue }};\
             $rk = 'HKCU:\\Software\\Microsoft\\Windows\\CurrentVersion\\Run';\
             if ({mk_auto}) {{ Set-ItemProperty -Path $rk -Name 'IdleDeck' -Value ('\"' + '{exe_str}' + '\"') }} else {{ Remove-ItemProperty -Path $rk -Name 'IdleDeck' -ErrorAction SilentlyContinue }};\
             $uk = 'HKCU:\\Software\\Microsoft\\Windows\\CurrentVersion\\Uninstall\\IdleDeck';\
             New-Item -Path $uk -Force | Out-Null;\
             Set-ItemProperty -Path $uk -Name 'DisplayName' -Value 'IdleDeck Desktop';\
             Set-ItemProperty -Path $uk -Name 'DisplayVersion' -Value '{ver}';\
             Set-ItemProperty -Path $uk -Name 'Publisher' -Value 'IdleDeck';\
             Set-ItemProperty -Path $uk -Name 'InstallLocation' -Value '{dir_str}';\
             Set-ItemProperty -Path $uk -Name 'DisplayIcon' -Value ('\"' + '{exe_str}' + '\",0');\
             Set-ItemProperty -Path $uk -Name 'UninstallString' -Value ('\"' + '{exe_str}' + '\" --uninstall');\
             Set-ItemProperty -Path $uk -Name 'NoModify' -Type DWord -Value 1;\
             Set-ItemProperty -Path $uk -Name 'NoRepair' -Type DWord -Value 1;\
             Set-ItemProperty -Path $uk -Name 'EstimatedSize' -Type DWord -Value {size_kb};"
        );

        let status = Command::new("powershell.exe")
            .args(["-NoProfile", "-WindowStyle", "Hidden", "-Command", &ps])
            .creation_flags(CREATE_NO_WINDOW)
            .status()
            .map_err(|e| format!("Gagal membuat shortcut Windows: {e}"))?;
        if !status.success() {
            return Err("Gagal mendaftarkan shortcut & Windows Apps entry.".into());
        }
    }

    Ok(target_exe)
}

fn perform_uninstall(current_exe: &Path) -> Result<(), String> {
    #[cfg(windows)]
    {
        let ps = "\
            $sm = Join-Path $env:APPDATA 'Microsoft\\Windows\\Start Menu\\Programs\\IdleDeck.lnk';\
            if (Test-Path $sm) { Remove-Item $sm -Force -ErrorAction SilentlyContinue };\
            $dk = Join-Path ([Environment]::GetFolderPath('Desktop')) 'IdleDeck.lnk';\
            if (Test-Path $dk) { Remove-Item $dk -Force -ErrorAction SilentlyContinue };\
            Remove-ItemProperty -Path 'HKCU:\\Software\\Microsoft\\Windows\\CurrentVersion\\Run' -Name 'IdleDeck' -ErrorAction SilentlyContinue;\
            Remove-Item -Path 'HKCU:\\Software\\Microsoft\\Windows\\CurrentVersion\\Uninstall\\IdleDeck' -Recurse -Force -ErrorAction SilentlyContinue;";
        let _ = Command::new("powershell.exe")
            .args(["-NoProfile", "-WindowStyle", "Hidden", "-Command", ps])
            .creation_flags(CREATE_NO_WINDOW)
            .status();

        if let Some(dir) = current_exe.parent() {
            let exe_s = current_exe.to_string_lossy();
            let dir_s = dir.to_string_lossy();
            let script_path = std::env::temp_dir().join("idledeck_uninstall_cleanup.cmd");
            let script = format!(
                "@echo off\r\n\
                 timeout /t 2 /nobreak >nul\r\n\
                 del /f /q \"{exe_s}\" >nul 2>&1\r\n\
                 rmdir \"{dir_s}\" >nul 2>&1\r\n\
                 del \"%~f0\"\r\n"
            );
            let _ = std::fs::write(&script_path, script);
            let _ = Command::new("cmd.exe")
                .args(["/C", &script_path.to_string_lossy()])
                .creation_flags(CREATE_NO_WINDOW)
                .spawn();
        }
    }
    let _ = current_exe;
    Ok(())
}
