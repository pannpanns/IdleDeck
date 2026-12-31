//! Built-in GitHub Releases Auto-Updater for IdleDeck Desktop (Windows x64).

use std::path::PathBuf;
use std::sync::Arc;

use futures_util::StreamExt;
use serde::Deserialize;
use tokio::io::AsyncWriteExt;
use tokio::sync::mpsc;

pub const GITHUB_REPO: &str = "pannpanns/IdleDeck";

#[derive(Clone, Debug, PartialEq, Eq)]
pub enum UpdateStatus {
    Idle,
    Checking,
    UpToDate {
        current: String,
    },
    Available {
        current: String,
        latest: String,
        download_url: String,
        asset_name: String,
        release_notes: String,
        size_bytes: u64,
    },
    Downloading {
        latest: String,
        downloaded: u64,
        total: u64,
    },
    ReadyToInstall {
        latest: String,
        installer_path: String,
    },
    Error(String),
}

#[derive(Clone, Debug)]
pub enum UpdateRequest {
    CheckNow { current_version: String, silent: bool },
    Download { latest: String, download_url: String },
    InstallAndRestart { installer_path: String },
}

#[derive(Clone, Debug)]
pub enum UpdateEvent {
    StatusChanged(UpdateStatus),
    Toast { message: String, is_error: bool },
    ExitForRestart,
}

#[derive(Deserialize)]
struct GhRelease {
    tag_name: String,
    #[serde(default)]
    body: String,
    #[serde(default)]
    assets: Vec<GhAsset>,
}

#[derive(Deserialize)]
struct GhAsset {
    name: String,
    browser_download_url: String,
    #[serde(default)]
    size: u64,
}

/// Compares semantic versions like `"0.2.0"` vs `"v0.3.1"`.
pub fn is_newer_version(current: &str, latest: &str) -> bool {
    let parse = |s: &str| -> (u32, u32, u32) {
        let clean = s.trim().trim_start_matches('v').trim_start_matches('V');
        let main = clean.split('-').next().unwrap_or(clean);
        let mut parts = main.split('.').map(|p| p.parse::<u32>().unwrap_or(0));
        (
            parts.next().unwrap_or(0),
            parts.next().unwrap_or(0),
            parts.next().unwrap_or(0),
        )
    };
    parse(latest) > parse(current)
}

pub fn spawn_updater(
    ev_tx: mpsc::UnboundedSender<UpdateEvent>,
    wake: Arc<dyn Fn() + Send + Sync>,
) -> mpsc::UnboundedSender<UpdateRequest> {
    let (req_tx, mut req_rx) = mpsc::unbounded_channel();

    tokio::spawn(async move {
        let emit = |ev: UpdateEvent| {
            let _ = ev_tx.send(ev);
            (wake)();
        };

        let http = match reqwest::Client::builder()
            .user_agent(format!("IdleDeck-Desktop/{}", env!("CARGO_PKG_VERSION")))
            .timeout(std::time::Duration::from_secs(20))
            .build()
        {
            Ok(c) => c,
            Err(e) => {
                emit(UpdateEvent::StatusChanged(UpdateStatus::Error(format!(
                    "Gagal inisialisasi HTTP updater: {e}"
                ))));
                return;
            }
        };

        while let Some(req) = req_rx.recv().await {
            match req {
                UpdateRequest::CheckNow { current_version, silent } => {
                    emit(UpdateEvent::StatusChanged(UpdateStatus::Checking));
                    let url = format!("https://api.github.com/repos/{GITHUB_REPO}/releases/latest");
                    match http.get(&url).send().await {
                        Ok(resp) if resp.status().as_u16() == 404 => {
                            emit(UpdateEvent::StatusChanged(UpdateStatus::UpToDate {
                                current: current_version,
                            }));
                            if !silent {
                                emit(UpdateEvent::Toast {
                                    message: "Versi Anda sudah paling baru (belum ada rilis lebih tinggi)".into(),
                                    is_error: false,
                                });
                            }
                        }
                        Ok(resp) if resp.status().is_success() => match resp.json::<GhRelease>().await {
                            Ok(rel) => {
                                let latest = rel.tag_name.trim_start_matches('v').to_string();
                                if is_newer_version(&current_version, &latest) {
                                    let asset = rel
                                        .assets
                                        .iter()
                                        .find(|a| {
                                            a.name.eq_ignore_ascii_case("IdleDeck-Setup-windows-x64.exe")
                                        })
                                        .or_else(|| {
                                            rel.assets.iter().find(|a| {
                                                a.name.eq_ignore_ascii_case("IdleDeck-Portable-windows-x64.exe")
                                                    || a.name.eq_ignore_ascii_case("IdleDeck-Desktop-windows-x64.exe")
                                            })
                                        })
                                        .or_else(|| rel.assets.iter().find(|a| a.name.ends_with(".exe")));

                                    if let Some(a) = asset {
                                        emit(UpdateEvent::StatusChanged(UpdateStatus::Available {
                                            current: current_version,
                                            latest: latest.clone(),
                                            download_url: a.browser_download_url.clone(),
                                            asset_name: a.name.clone(),
                                            release_notes: rel.body.trim().chars().take(280).collect(),
                                            size_bytes: a.size,
                                        }));
                                        emit(UpdateEvent::Toast {
                                            message: format!("Update IdleDeck v{latest} tersedia!"),
                                            is_error: false,
                                        });
                                    } else {
                                        emit(UpdateEvent::StatusChanged(UpdateStatus::UpToDate {
                                            current: current_version,
                                        }));
                                    }
                                } else {
                                    emit(UpdateEvent::StatusChanged(UpdateStatus::UpToDate {
                                        current: current_version,
                                    }));
                                    if !silent {
                                        emit(UpdateEvent::Toast {
                                            message: format!("IdleDeck v{latest} sudah versi terbaru"),
                                            is_error: false,
                                        });
                                    }
                                }
                            }
                            Err(e) => {
                                let msg = format!("Gagal membaca data rilis GitHub: {e}");
                                emit(UpdateEvent::StatusChanged(UpdateStatus::Error(msg.clone())));
                                if !silent {
                                    emit(UpdateEvent::Toast { message: msg, is_error: true });
                                }
                            }
                        },
                        Ok(resp) => {
                            let msg = format!("GitHub API merespons HTTP {}", resp.status());
                            emit(UpdateEvent::StatusChanged(UpdateStatus::Error(msg.clone())));
                            if !silent {
                                emit(UpdateEvent::Toast { message: msg, is_error: true });
                            }
                        }
                        Err(e) => {
                            let msg = format!("Tidak dapat menghubungi GitHub: {e}");
                            emit(UpdateEvent::StatusChanged(UpdateStatus::Error(msg.clone())));
                            if !silent {
                                emit(UpdateEvent::Toast { message: msg, is_error: true });
                            }
                        }
                    }
                }
                UpdateRequest::Download { latest, download_url } => {
                    emit(UpdateEvent::StatusChanged(UpdateStatus::Downloading {
                        latest: latest.clone(),
                        downloaded: 0,
                        total: 0,
                    }));
                    let dl_client = reqwest::Client::builder()
                        .user_agent(format!("IdleDeck-Desktop/{}", env!("CARGO_PKG_VERSION")))
                        .timeout(std::time::Duration::from_secs(300))
                        .build()
                        .unwrap_or_else(|_| http.clone());

                    match dl_client.get(&download_url).send().await {
                        Ok(resp) if resp.status().is_success() => {
                            let total = resp.content_length().unwrap_or(0);
                            let is_setup = download_url.to_ascii_lowercase().contains("setup");
                            let fname = if is_setup {
                                format!("IdleDeck-Setup-{latest}.exe")
                            } else {
                                format!("IdleDeck-update-{latest}.exe")
                            };
                            let dest = std::env::temp_dir().join(fname);
                            match tokio::fs::File::create(&dest).await {
                                Ok(mut file) => {
                                    let mut stream = resp.bytes_stream();
                                    let mut downloaded: u64 = 0;
                                    let mut last_reported: u64 = 0;
                                    let mut header_ok = false;
                                    let mut checked_header = false;
                                    let mut failed: Option<String> = None;

                                    while let Some(chunk_res) = stream.next().await {
                                        match chunk_res {
                                            Ok(chunk) => {
                                                if !checked_header && chunk.len() >= 2 {
                                                    header_ok = chunk[0] == b'M' && chunk[1] == b'Z';
                                                    checked_header = true;
                                                }
                                                if let Err(e) = file.write_all(&chunk).await {
                                                    failed = Some(format!("Gagal menulis file update: {e}"));
                                                    break;
                                                }
                                                downloaded += chunk.len() as u64;
                                                if downloaded - last_reported >= 128 * 1024 || downloaded == total {
                                                    last_reported = downloaded;
                                                    emit(UpdateEvent::StatusChanged(UpdateStatus::Downloading {
                                                        latest: latest.clone(),
                                                        downloaded,
                                                        total,
                                                    }));
                                                }
                                            }
                                            Err(e) => {
                                                failed = Some(format!("Unduhan terputus: {e}"));
                                                break;
                                            }
                                        }
                                    }

                                    let _ = file.flush().await;
                                    drop(file);

                                    if let Some(err) = failed {
                                        let _ = tokio::fs::remove_file(&dest).await;
                                        emit(UpdateEvent::StatusChanged(UpdateStatus::Error(err.clone())));
                                        emit(UpdateEvent::Toast { message: err, is_error: true });
                                    } else if !header_ok || downloaded < 100_000 {
                                        let _ = tokio::fs::remove_file(&dest).await;
                                        let msg = "File update tidak valid (bukan executable Windows).".to_string();
                                        emit(UpdateEvent::StatusChanged(UpdateStatus::Error(msg.clone())));
                                        emit(UpdateEvent::Toast { message: msg, is_error: true });
                                    } else {
                                        let path_str = dest.to_string_lossy().to_string();
                                        emit(UpdateEvent::StatusChanged(UpdateStatus::ReadyToInstall {
                                            latest: latest.clone(),
                                            installer_path: path_str,
                                        }));
                                        emit(UpdateEvent::Toast {
                                            message: format!("IdleDeck v{latest} siap dipasang — klik Pasang & Restart"),
                                            is_error: false,
                                        });
                                    }
                                }
                                Err(e) => {
                                    let msg = format!("Gagal membuat file temp update: {e}");
                                    emit(UpdateEvent::StatusChanged(UpdateStatus::Error(msg.clone())));
                                    emit(UpdateEvent::Toast { message: msg, is_error: true });
                                }
                            }
                        }
                        Ok(resp) => {
                            let msg = format!("Gagal mengunduh update (HTTP {})", resp.status());
                            emit(UpdateEvent::StatusChanged(UpdateStatus::Error(msg.clone())));
                            emit(UpdateEvent::Toast { message: msg, is_error: true });
                        }
                        Err(e) => {
                            let msg = format!("Gagal mengunduh update: {e}");
                            emit(UpdateEvent::StatusChanged(UpdateStatus::Error(msg.clone())));
                            emit(UpdateEvent::Toast { message: msg, is_error: true });
                        }
                    }
                }
                UpdateRequest::InstallAndRestart { installer_path } => {
                    match launch_windows_self_replace(PathBuf::from(&installer_path)) {
                        Ok(()) => {
                            emit(UpdateEvent::ExitForRestart);
                        }
                        Err(e) => {
                            emit(UpdateEvent::StatusChanged(UpdateStatus::Error(e.clone())));
                            emit(UpdateEvent::Toast { message: e, is_error: true });
                        }
                    }
                }
            }
        }
    });

    req_tx
}

fn launch_windows_self_replace(downloaded_exe: PathBuf) -> Result<(), String> {
    if !downloaded_exe.exists() {
        return Err("File hasil unduhan tidak ditemukan.".into());
    }
    let current_exe = std::env::current_exe()
        .map_err(|e| format!("Gagal membaca lokasi executable saat ini: {e}"))?;

    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        let is_setup = downloaded_exe
            .file_name()
            .and_then(|n| n.to_str())
            .is_some_and(|n| n.to_ascii_lowercase().contains("setup"));

        if is_setup {
            // Inno Setup silent upgrade: cleanly updates installed IdleDeck and relaunches automatically
            std::process::Command::new(&downloaded_exe)
                .args([
                    "/VERYSILENT",
                    "/SUPPRESSMSGBOXES",
                    "/NORESTART",
                    "/SP-",
                    "/CLOSEAPPLICATIONS",
                    "/RESTARTAPPLICATIONS",
                ])
                .spawn()
                .map_err(|e| format!("Gagal menjalankan installer update: {e}"))?;
            return Ok(());
        }

        let script_path = std::env::temp_dir().join("idledeck_apply_update.cmd");
        let cur = current_exe.to_string_lossy();
        let src = downloaded_exe.to_string_lossy();
        let script = format!(
            "@echo off\r\n\
             timeout /t 2 /nobreak >nul\r\n\
             :retry\r\n\
             move /y \"{src}\" \"{cur}\" >nul 2>&1\r\n\
             if errorlevel 1 (\r\n\
               timeout /t 1 /nobreak >nul\r\n\
               goto retry\r\n\
             )\r\n\
             start \"\" \"{cur}\"\r\n\
             del \"%~f0\"\r\n"
        );
        std::fs::write(&script_path, script)
            .map_err(|e| format!("Gagal menulis skrip auto-update: {e}"))?;

        std::process::Command::new("cmd.exe")
            .args(["/C", &script_path.to_string_lossy()])
            .creation_flags(0x0800_0000) // CREATE_NO_WINDOW
            .spawn()
            .map_err(|e| format!("Gagal menjalankan skrip auto-update: {e}"))?;
        Ok(())
    }

    #[cfg(not(windows))]
    {
        let _ = current_exe;
        Err("Auto-replace otomatis saat ini hanya didukung di Windows.".into())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn compares_semver_tags_accurately() {
        assert!(is_newer_version("0.1.0", "0.2.0"));
        assert!(is_newer_version("0.2.0", "v0.2.1"));
        assert!(is_newer_version("0.2.9", "1.0.0"));
        assert!(!is_newer_version("0.2.0", "0.2.0"));
        assert!(!is_newer_version("0.2.0", "v0.1.9"));
    }
}
