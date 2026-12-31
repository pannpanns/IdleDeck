//! Native USB/Wireless ADB manager, scrcpy launcher, and interactive ADB terminal.

use std::process::Stdio;
use std::sync::Arc;

use tokio::io::{AsyncBufReadExt, BufReader};
use tokio::process::{Child, Command};
use tokio::sync::mpsc;

use crate::config::ScrcpySettings;

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct AdbDevice {
    pub serial: String,
    pub state: String,
    pub model: String,
    pub is_wireless: bool,
}

#[derive(Clone, Debug)]
pub struct ConsoleLine {
    pub text: String,
    pub kind: ConsoleKind,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum ConsoleKind {
    Command,
    Output,
    Success,
    Error,
}

#[derive(Clone, Debug)]
pub enum AdbEvent {
    DevicesUpdated(Vec<AdbDevice>),
    Line(ConsoleLine),
    ScrcpyState { running: bool, pid: Option<u32>, summary: String },
    BinariesReady { adb_path: String, scrcpy_path: String, bundled: bool },
    Toast { message: String, is_error: bool },
}

#[derive(Clone, Debug)]
pub enum AdbRequest {
    ScanDevices,
    RestartServer,
    RunShell { serial: Option<String>, raw_command: String },
    StartShizuku { serial: String },
    EnableWireless { serial: String },
    DisconnectWireless { serial: String },
    LaunchScrcpy { serial: String, settings: ScrcpySettings },
    StopScrcpy,
    InstallApk { serial: String, apk_path: String, clean_install: bool, auto_shizuku: bool },
    UpdateBinaries { adb_path: String, scrcpy_path: String },
}

pub fn parse_adb_devices(output: &str) -> Vec<AdbDevice> {
    let mut devices = Vec::new();
    for line in output.lines() {
        let trimmed = line.trim();
        if trimmed.is_empty()
            || trimmed.starts_with("List of devices")
            || trimmed.starts_with('*')
        {
            continue;
        }
        let parts: Vec<&str> = trimmed.split_whitespace().collect();
        if parts.len() < 2 {
            continue;
        }
        let serial = parts[0].to_string();
        let state = parts[1].to_string();
        let mut model = String::new();
        for token in &parts[2..] {
            if let Some(m) = token.strip_prefix("model:") {
                model = m.replace('_', " ");
            }
        }
        if model.is_empty() {
            model = "Android Device".into();
        }
        let is_wireless = serial.contains(':');
        devices.push(AdbDevice { serial, state, model, is_wireless });
    }
    devices
}

pub fn split_args(raw: &str) -> Vec<String> {
    let mut args = Vec::new();
    let mut cur = String::new();
    let mut in_quotes = false;
    let mut quote_char = '"';
    for ch in raw.chars() {
        if in_quotes {
            if ch == quote_char {
                in_quotes = false;
            } else {
                cur.push(ch);
            }
        } else if ch == '"' || ch == '\'' {
            in_quotes = true;
            quote_char = ch;
        } else if ch.is_whitespace() {
            if !cur.is_empty() {
                args.push(std::mem::take(&mut cur));
            }
        } else {
            cur.push(ch);
        }
    }
    if !cur.is_empty() {
        args.push(cur);
    }
    args
}

pub struct AdbWorker {
    adb_path: String,
    scrcpy_path: String,
    scrcpy_child: Option<Child>,
    last_devices: Vec<AdbDevice>,
    ev_tx: mpsc::UnboundedSender<AdbEvent>,
    wake: Arc<dyn Fn() + Send + Sync>,
}

impl AdbWorker {
    pub fn spawn(
        adb_path: String,
        scrcpy_path: String,
        bundled_zip: Option<&'static [u8]>,
        ev_tx: mpsc::UnboundedSender<AdbEvent>,
        wake: Arc<dyn Fn() + Send + Sync>,
    ) -> mpsc::UnboundedSender<AdbRequest> {
        let (req_tx, mut req_rx) = mpsc::unbounded_channel();
        tokio::spawn(async move {
            let mut worker = Self {
                adb_path,
                scrcpy_path,
                scrcpy_child: None,
                last_devices: Vec::new(),
                ev_tx,
                wake,
            };

            // Extract bundled scrcpy + adb lazily on a blocking thread (zero startup lag!)
            if let Some(zip_bytes) = bundled_zip {
                let res = tokio::task::spawn_blocking(move || {
                    crate::config::ensure_bundled_scrcpy_extracted(zip_bytes)
                })
                .await;
                if let Ok(Ok((adb_p, scrcpy_p))) = res {
                    let adb_s = adb_p.to_string_lossy().into_owned();
                    let scr_s = scrcpy_p.to_string_lossy().into_owned();
                    let use_adb = worker.adb_path.trim().is_empty()
                        || worker.adb_path.eq_ignore_ascii_case("adb")
                        || worker.adb_path.eq_ignore_ascii_case("adb.exe")
                        || !std::path::Path::new(&worker.adb_path).exists();
                    let use_scr = worker.scrcpy_path.trim().is_empty()
                        || worker.scrcpy_path.eq_ignore_ascii_case("scrcpy")
                        || worker.scrcpy_path.eq_ignore_ascii_case("scrcpy.exe")
                        || !std::path::Path::new(&worker.scrcpy_path).exists();
                    if use_adb {
                        worker.adb_path = adb_s.clone();
                    }
                    if use_scr {
                        worker.scrcpy_path = scr_s.clone();
                    }
                    worker.emit(AdbEvent::BinariesReady {
                        adb_path: worker.adb_path.clone(),
                        scrcpy_path: worker.scrcpy_path.clone(),
                        bundled: true,
                    });
                }
            }

            worker.scan_devices_quiet().await;

            // Background auto-refresh every 3s so USB plug-in / adb connect is detected automatically
            let mut poll_tick = tokio::time::interval(std::time::Duration::from_secs(3));
            poll_tick.set_missed_tick_behavior(tokio::time::MissedTickBehavior::Skip);

            loop {
                tokio::select! {
                    maybe_req = req_rx.recv() => {
                        let Some(req) = maybe_req else { break; };
                        worker.handle(req).await;
                    }
                    _ = poll_tick.tick() => {
                        worker.poll_scrcpy_child();
                        worker.scan_devices_quiet().await;
                    }
                }
            }
            worker.stop_scrcpy().await;
        });
        req_tx
    }

    fn emit(&self, ev: AdbEvent) {
        let _ = self.ev_tx.send(ev);
        (self.wake)();
    }

    fn line(&self, kind: ConsoleKind, text: impl Into<String>) {
        self.emit(AdbEvent::Line(ConsoleLine { text: text.into(), kind }));
    }

    async fn run_adb_capture(&self, args: &[String]) -> Result<String, String> {
        let mut cmd = Command::new(&self.adb_path);
        cmd.args(args);
        #[cfg(windows)]
        {
            cmd.creation_flags(0x0800_0000); // CREATE_NO_WINDOW
        }
        let out = cmd
            .output()
            .await
            .map_err(|e| format!("Gagal menjalankan '{}': {e}", self.adb_path))?;
        let mut combined = String::from_utf8_lossy(&out.stdout).to_string();
        let err = String::from_utf8_lossy(&out.stderr);
        if !err.trim().is_empty() {
            if !combined.is_empty() && !combined.ends_with('\n') {
                combined.push('\n');
            }
            combined.push_str(&err);
        }
        if out.status.success() {
            Ok(combined)
        } else {
            Err(if combined.trim().is_empty() {
                format!("Exit code {:?}", out.status.code())
            } else {
                combined
            })
        }
    }

    async fn scan_devices(&mut self) {
        self.line(ConsoleKind::Command, "$ adb devices -l");
        let args = vec!["devices".into(), "-l".into()];
        match self.run_adb_capture(&args).await {
            Ok(out) => {
                let list = parse_adb_devices(&out);
                for d in &list {
                    let kind = if d.is_wireless { "Wireless" } else { "USB" };
                    self.line(
                        ConsoleKind::Success,
                        format!("{}  [{}]  {} ({})", d.serial, d.state, d.model, kind),
                    );
                }
                if list.is_empty() {
                    self.line(ConsoleKind::Output, "Belum ada perangkat ADB terdeteksi.");
                }
                self.last_devices = list.clone();
                self.emit(AdbEvent::DevicesUpdated(list));
            }
            Err(e) => {
                self.line(ConsoleKind::Error, e);
                self.last_devices.clear();
                self.emit(AdbEvent::DevicesUpdated(Vec::new()));
            }
        }
    }

    /// Silent background scan that updates the UI immediately whenever USB/Wireless devices change,
    /// without spamming the interactive terminal log.
    async fn scan_devices_quiet(&mut self) {
        let args = vec!["devices".into(), "-l".into()];
        if let Ok(out) = self.run_adb_capture(&args).await {
            let list = parse_adb_devices(&out);
            if list != self.last_devices {
                self.last_devices = list.clone();
                self.emit(AdbEvent::DevicesUpdated(list));
            }
        }
    }

    fn poll_scrcpy_child(&mut self) {
        if let Some(child) = self.scrcpy_child.as_mut()
            && let Ok(Some(_)) = child.try_wait()
        {
            self.scrcpy_child = None;
            self.emit(AdbEvent::ScrcpyState {
                running: false,
                pid: None,
                summary: "Tidak berjalan".into(),
            });
        }
    }

    async fn stop_scrcpy(&mut self) {
        if let Some(mut child) = self.scrcpy_child.take() {
            let _ = child.kill().await;
            let _ = child.wait().await;
            self.line(ConsoleKind::Output, "Proses scrcpy dihentikan.");
        }
        self.emit(AdbEvent::ScrcpyState {
            running: false,
            pid: None,
            summary: "Tidak berjalan".into(),
        });
    }

    async fn handle(&mut self, req: AdbRequest) {
        self.poll_scrcpy_child();

        match req {
            AdbRequest::UpdateBinaries { adb_path, scrcpy_path } => {
                self.adb_path = adb_path;
                self.scrcpy_path = scrcpy_path;
            }
            AdbRequest::ScanDevices => {
                self.scan_devices().await;
            }
            AdbRequest::RestartServer => {
                self.line(ConsoleKind::Command, "$ adb kill-server && adb start-server");
                let _ = self.run_adb_capture(&["kill-server".into()]).await;
                match self.run_adb_capture(&["start-server".into()]).await {
                    Ok(_) => {
                        self.line(ConsoleKind::Success, "ADB Server berhasil dimulai ulang.");
                        self.scan_devices().await;
                    }
                    Err(e) => self.line(ConsoleKind::Error, e),
                }
            }
            AdbRequest::StartShizuku { serial } => {
                self.line(ConsoleKind::Command, format!("$ adb -s {serial} shell sh /sdcard/Android/data/moe.shizuku.privileged.api/start.sh"));
                let args = vec![
                    "-s".into(),
                    serial,
                    "shell".into(),
                    "sh".into(),
                    "/sdcard/Android/data/moe.shizuku.privileged.api/start.sh".into(),
                ];
                match self.run_adb_capture(&args).await {
                    Ok(out) => {
                        for l in out.lines() {
                            if !l.trim().is_empty() {
                                self.line(ConsoleKind::Success, l);
                            }
                        }
                        self.emit(AdbEvent::Toast { message: "Perintah Start Shizuku selesai".into(), is_error: false });
                    }
                    Err(e) => {
                        self.line(ConsoleKind::Error, e.clone());
                        self.emit(AdbEvent::Toast { message: format!("Gagal Start Shizuku: {e}"), is_error: true });
                    }
                }
            }
            AdbRequest::EnableWireless { serial } => {
                self.line(ConsoleKind::Command, format!("$ adb -s {serial} tcpip 5555"));
                match self.run_adb_capture(&["-s".into(), serial.clone(), "tcpip".into(), "5555".into()]).await {
                    Ok(out) => {
                        self.line(ConsoleKind::Success, out.trim());
                        self.emit(AdbEvent::Toast { message: "Wireless ADB port 5555 diaktifkan".into(), is_error: false });
                        self.scan_devices().await;
                    }
                    Err(e) => {
                        self.line(ConsoleKind::Error, e);
                    }
                }
            }
            AdbRequest::DisconnectWireless { serial } => {
                self.line(ConsoleKind::Command, format!("$ adb disconnect {serial}"));
                match self.run_adb_capture(&["disconnect".into(), serial]).await {
                    Ok(out) => self.line(ConsoleKind::Output, out.trim()),
                    Err(e) => self.line(ConsoleKind::Error, e),
                }
                self.scan_devices().await;
            }
            AdbRequest::LaunchScrcpy { serial, settings } => {
                self.stop_scrcpy().await;
                let mut args: Vec<String> = vec!["-s".into(), serial.clone()];
                for a in settings.preset.args() {
                    args.push((*a).into());
                }
                if settings.turn_screen_off {
                    args.push("-S".into());
                }
                if settings.stay_awake {
                    args.push("-w".into());
                }
                if settings.no_audio {
                    args.push("--no-audio".into());
                }
                self.line(ConsoleKind::Command, format!("$ scrcpy {}", args.join(" ")));
                let mut cmd = Command::new(&settings.scrcpy_path);
                cmd.args(&args).stdout(Stdio::piped()).stderr(Stdio::piped());
                #[cfg(windows)]
                {
                    cmd.creation_flags(0x0800_0000);
                }
                match cmd.spawn() {
                    Ok(mut child) => {
                        let pid = child.id();
                        let ev_tx = self.ev_tx.clone();
                        let wake_out = Arc::clone(&self.wake);
                        if let Some(stdout) = child.stdout.take() {
                            tokio::spawn(async move {
                                let mut lines = BufReader::new(stdout).lines();
                                while let Ok(Some(l)) = lines.next_line().await {
                                    let _ = ev_tx.send(AdbEvent::Line(ConsoleLine {
                                        text: l,
                                        kind: ConsoleKind::Output,
                                    }));
                                    (wake_out)();
                                }
                            });
                        }
                        self.scrcpy_child = Some(child);
                        let summary = format!(
                            "scrcpy aktif · {} · {}",
                            pid.map(|p| format!("PID {p}")).unwrap_or_else(|| "aktif".into()),
                            settings.preset.label()
                        );
                        self.line(ConsoleKind::Success, summary.clone());
                        self.emit(AdbEvent::ScrcpyState { running: true, pid, summary });
                    }
                    Err(e) => {
                        let msg = format!("Gagal membuka scrcpy ('{}'): {e}", settings.scrcpy_path);
                        self.line(ConsoleKind::Error, msg.clone());
                        self.emit(AdbEvent::Toast { message: msg, is_error: true });
                    }
                }
            }
            AdbRequest::StopScrcpy => {
                self.stop_scrcpy().await;
            }
            AdbRequest::InstallApk { serial, apk_path, clean_install, auto_shizuku } => {
                if apk_path.trim().is_empty() {
                    self.emit(AdbEvent::Toast { message: "Isi path file .apk terlebih dahulu".into(), is_error: true });
                    return;
                }
                if clean_install {
                    self.line(ConsoleKind::Command, format!("$ adb -s {serial} shell force-stop 5 slot & IdleDeck"));
                    let stop_cmd = "am force-stop com.roblox.client; am force-stop --user 999 com.roblox.client; am force-stop multi.parallel.dualspace.cloner; am force-stop com.multiverseapp; am force-stop --user 999 com.multiverseapp; am force-stop id.roaltsaku.launcher; input keyevent 3";
                    let _ = self.run_adb_capture(&["-s".into(), serial.clone(), "shell".into(), stop_cmd.into()]).await;
                }
                self.line(ConsoleKind::Command, format!("$ adb -s {serial} install -r \"{apk_path}\""));
                match self.run_adb_capture(&["-s".into(), serial.clone(), "install".into(), "-r".into(), apk_path]).await {
                    Ok(out) => {
                        self.line(ConsoleKind::Success, out.trim());
                        if auto_shizuku {
                            let _ = self.run_adb_capture(&[
                                "-s".into(),
                                serial.clone(),
                                "shell".into(),
                                "sh".into(),
                                "/sdcard/Android/data/moe.shizuku.privileged.api/start.sh".into(),
                            ]).await;
                            let _ = self.run_adb_capture(&[
                                "-s".into(),
                                serial,
                                "shell".into(),
                                "am".into(),
                                "start".into(),
                                "-n".into(),
                                "id.roaltsaku.launcher/.MainActivity".into(),
                            ]).await;
                        }
                        self.emit(AdbEvent::Toast { message: "Install APK selesai!".into(), is_error: false });
                    }
                    Err(e) => {
                        self.line(ConsoleKind::Error, e.clone());
                        self.emit(AdbEvent::Toast { message: format!("Install APK gagal: {e}"), is_error: true });
                    }
                }
            }
            AdbRequest::RunShell { serial, raw_command } => {
                let trimmed = raw_command.trim();
                if trimmed.is_empty() {
                    return;
                }
                let mut tokens = split_args(trimmed);
                if tokens.first().is_some_and(|t| t.eq_ignore_ascii_case("adb") || t.eq_ignore_ascii_case("adb.exe")) {
                    tokens.remove(0);
                }
                let mut args = Vec::new();
                let first_tok = tokens.first().map(|s| s.as_str()).unwrap_or("");
                let triggers_rescan = matches!(
                    first_tok,
                    "connect" | "disconnect" | "pair" | "tcpip" | "usb" | "devices" | "kill-server" | "start-server"
                );
                let has_serial_flag = tokens.iter().any(|t| t == "-s");
                if !has_serial_flag
                    && let Some(ser) = serial
                    && !ser.is_empty()
                    && !matches!(first_tok, "devices" | "connect" | "disconnect" | "pair" | "kill-server" | "start-server")
                {
                    args.push("-s".into());
                    args.push(ser);
                }
                args.extend(tokens);
                self.line(ConsoleKind::Command, format!("$ adb {}", args.join(" ")));
                match self.run_adb_capture(&args).await {
                    Ok(out) => {
                        if out.trim().is_empty() {
                            self.line(ConsoleKind::Success, "(selesai tanpa output)");
                        } else {
                            for l in out.lines().take(120) {
                                self.line(ConsoleKind::Output, l);
                            }
                        }
                        if triggers_rescan {
                            self.scan_devices_quiet().await;
                        }
                    }
                    Err(e) => {
                        for l in e.lines().take(40) {
                            self.line(ConsoleKind::Error, l);
                        }
                    }
                }
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_usb_and_wireless_adb_devices() {
        let sample = "List of devices attached\n\
8a4f21c0               device product:surya_global model:M2007J20CG device:surya transport_id:4\n\
192.168.0.85:5555      device product:surya_global model:M2007J20CG transport_id:7\n";
        let list = parse_adb_devices(sample);
        assert_eq!(list.len(), 2);
        assert_eq!(list[0].serial, "8a4f21c0");
        assert!(!list[0].is_wireless);
        assert_eq!(list[0].model, "M2007J20CG");
        assert!(list[1].is_wireless);
    }

    #[test]
    fn splits_quoted_shell_arguments() {
        let args = split_args("adb shell \"dumpsys battery | grep temp\"");
        assert_eq!(args, vec!["adb", "shell", "dumpsys battery | grep temp"]);
    }
}
