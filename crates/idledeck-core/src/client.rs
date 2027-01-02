//! Async background controller bridging IdleDeck Desktop UI with a live
//! IdleDeck Android WebSocket server over Tailscale or local Wi-Fi.

use std::collections::{HashMap, HashSet};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

use base64::Engine as _;
use futures_util::{SinkExt, StreamExt};
use idledeck_proto::{ClientMessage, EngineState, PROTOCOL_VERSION, ServerMessage};
use tokio::sync::mpsc;
use tokio_tungstenite::tungstenite::Message;

use crate::config::DeviceProfile;

/// Latest-frame-per-slot mailbox shared with the UI thread so video frames NEVER
/// pile up in unbounded channels or freeze Desktop when minimized/occluded.
pub type FrameMailbox = Arc<Mutex<HashMap<i32, DecodedFrame>>>;

#[derive(Clone, Debug)]
pub struct DecodedFrame {
    pub slot_id: i32,
    pub width: u32,
    pub height: u32,
    pub rgba: Vec<u8>,
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub enum ConnectionPhase {
    Disconnected,
    Connecting { target: String, attempt: u32 },
    Connected { device_name: String, latency_ms: Option<u32> },
    Error { target: String, reason: String },
}

#[derive(Clone, Debug)]
pub enum ControllerEvent {
    PhaseChanged(ConnectionPhase),
    StateUpdated(Box<EngineState>),
    Toast { message: String, is_error: bool },
    TestResult { ok: bool, summary: String, detail: String },
}

#[derive(Clone, Debug)]
pub enum ControllerAction {
    ConnectDevice(DeviceProfile),
    Disconnect,
    TestDevice(DeviceProfile),
    Send(ClientMessage),
    SetStreamFocus {
        focused_slot: Option<i32>,
        grid_fps: u8,
        focus_fps: u8,
        max_width: u16,
        quality: u8,
    },
}

pub fn spawn_controller(
    ev_tx: mpsc::UnboundedSender<ControllerEvent>,
    frame_mailbox: FrameMailbox,
    frame_wake: Arc<AtomicBool>,
    wake: Arc<dyn Fn() + Send + Sync>,
) -> mpsc::UnboundedSender<ControllerAction> {
    let (act_tx, mut act_rx) = mpsc::unbounded_channel::<ControllerAction>();

    tokio::spawn(async move {
        let emit = |ev: ControllerEvent| {
            let _ = ev_tx.send(ev);
            (wake)();
        };

        let mut active_profile: Option<DeviceProfile> = None;
        let mut ws_outbound: Option<mpsc::UnboundedSender<ClientMessage>> = None;
        let mut ws_task: Option<tokio::task::JoinHandle<()>> = None;

        while let Some(action) = act_rx.recv().await {
            match action {
                ControllerAction::Disconnect => {
                    if let Some(h) = ws_task.take() {
                        h.abort();
                    }
                    ws_outbound = None;
                    active_profile = None;
                    emit(ControllerEvent::PhaseChanged(ConnectionPhase::Disconnected));
                }
                ControllerAction::TestDevice(profile) => {
                    let ev_clone = ev_tx.clone();
                    let w_clone = Arc::clone(&wake);
                    tokio::spawn(async move {
                        let res = test_device_once(&profile).await;
                        let _ = ev_clone.send(res);
                        (w_clone)();
                    });
                }
                ControllerAction::ConnectDevice(profile) => {
                    if let Some(h) = ws_task.take() {
                        h.abort();
                    }
                    active_profile = Some(profile.clone());
                    let (out_tx, out_rx) = mpsc::unbounded_channel();
                    ws_outbound = Some(out_tx);
                    let ev_clone = ev_tx.clone();
                    let mb_clone = Arc::clone(&frame_mailbox);
                    let fw_clone = Arc::clone(&frame_wake);
                    let w_clone = Arc::clone(&wake);
                    ws_task = Some(tokio::spawn(run_ws_loop(profile, out_rx, ev_clone, mb_clone, fw_clone, w_clone)));
                }
                ControllerAction::SetStreamFocus {
                    focused_slot,
                    grid_fps,
                    focus_fps,
                    max_width,
                    quality,
                } => {
                    if let Some(tx) = &ws_outbound {
                        let _ = tx.send(ClientMessage::SetStreamFocus {
                            focused_slot,
                            grid_fps,
                            focus_fps,
                            max_width,
                            quality,
                        });
                    }
                }
                ControllerAction::Send(msg) => {
                    if let Some(tx) = &ws_outbound {
                        let _ = tx.send(msg);
                    } else if active_profile.is_none() {
                        emit(ControllerEvent::Toast {
                            message: "No device connected. Add a phone to begin.".into(),
                            is_error: true,
                        });
                    }
                }
            }
        }
    });

    act_tx
}

async fn test_device_once(profile: &DeviceProfile) -> ControllerEvent {
    let url = profile.ws_url();
    let started = Instant::now();
    let connect_res = tokio::time::timeout(
        Duration::from_secs(4),
        tokio_tungstenite::connect_async(&url),
    )
    .await;

    let (mut ws, _) = match connect_res {
        Ok(Ok(pair)) => pair,
        Ok(Err(e)) => {
            return ControllerEvent::TestResult {
                ok: false,
                summary: "Could not reach device".into(),
                detail: format!("{url} · {e}"),
            };
        }
        Err(_) => {
            return ControllerEvent::TestResult {
                ok: false,
                summary: "Connection timed out (4000 ms)".into(),
                detail: "Check Tailscale/Wi-Fi and make sure Remote Server is running on IdleDeck Android.".into(),
            };
        }
    };

    let hello = ClientMessage::Hello {
        pin: profile.pin.trim().to_string(),
        client_version: env!("CARGO_PKG_VERSION").into(),
        protocol_version: PROTOCOL_VERSION,
    };
    if let Ok(json) = serde_json::to_string(&hello) {
        let _ = ws.send(Message::Text(json.into())).await;
    }

    let reply = tokio::time::timeout(Duration::from_secs(3), ws.next()).await;
    let ms = started.elapsed().as_millis() as u32;
    let _ = ws.close(None).await;

    match reply {
        Ok(Some(Ok(Message::Text(txt)))) => match serde_json::from_str::<ServerMessage>(&txt) {
            Ok(ServerMessage::Welcome { device_name, android_version, app_version, .. }) => {
                ControllerEvent::TestResult {
                    ok: true,
                    summary: format!("Device reachable · {ms} ms"),
                    detail: format!("{device_name} · Android {android_version} · IdleDeck v{app_version}"),
                }
            }
            Ok(ServerMessage::AuthFailed { reason }) => ControllerEvent::TestResult {
                ok: false,
                summary: "Invalid PIN".into(),
                detail: reason,
            },
            _ => ControllerEvent::TestResult {
                ok: true,
                summary: format!("Connected · {ms} ms"),
                detail: format!("Server responded at {url}"),
            },
        },
        _ => ControllerEvent::TestResult {
            ok: false,
            summary: "No handshake response".into(),
            detail: "Verify the port points to IdleDeck Android's Remote Server.".into(),
        },
    }
}

async fn run_ws_loop(
    profile: DeviceProfile,
    mut out_rx: mpsc::UnboundedReceiver<ClientMessage>,
    ev_tx: mpsc::UnboundedSender<ControllerEvent>,
    frame_mailbox: FrameMailbox,
    frame_wake: Arc<AtomicBool>,
    wake: Arc<dyn Fn() + Send + Sync>,
) {
    let send_ev = |ev: ControllerEvent| {
        let _ = ev_tx.send(ev);
        (wake)();
    };
    let url = profile.ws_url();
    let in_flight: Arc<Mutex<HashSet<i32>>> = Arc::new(Mutex::new(HashSet::new()));
    let mut attempt: u32 = 0;

    loop {
        attempt += 1;
        send_ev(ControllerEvent::PhaseChanged(ConnectionPhase::Connecting {
            target: format!("{} ({})", profile.name, url),
            attempt,
        }));

        let conn = tokio::time::timeout(
            Duration::from_secs(5),
            tokio_tungstenite::connect_async(&url),
        )
        .await;

        let (mut ws, _) = match conn {
            Ok(Ok(pair)) => pair,
            Ok(Err(e)) => {
                send_ev(ControllerEvent::PhaseChanged(ConnectionPhase::Error {
                    target: url.clone(),
                    reason: format!("Connection failed: {e}"),
                }));
                tokio::time::sleep(Duration::from_secs((attempt as u64).min(8))).await;
                continue;
            }
            Err(_) => {
                send_ev(ControllerEvent::PhaseChanged(ConnectionPhase::Error {
                    target: url.clone(),
                    reason: "Timed out after 5000 ms. Check Tailscale/Wi-Fi and Remote Server on your phone.".into(),
                }));
                tokio::time::sleep(Duration::from_secs((attempt as u64).min(8))).await;
                continue;
            }
        };

        let hello = ClientMessage::Hello {
            pin: profile.pin.trim().to_string(),
            client_version: env!("CARGO_PKG_VERSION").into(),
            protocol_version: PROTOCOL_VERSION,
        };
        if let Ok(json) = serde_json::to_string(&hello)
            && ws.send(Message::Text(json.into())).await.is_err()
        {
            tokio::time::sleep(Duration::from_secs(2)).await;
            continue;
        }

        let mut ping_tick = tokio::time::interval(Duration::from_secs(4));
        let mut ping_nonce: u64 = 1;
        let mut ping_sent_at: Option<(u64, Instant)> = None;
        let mut device_name = profile.name.clone();
        let mut latency_ms: Option<u32> = None;

        attempt = 0;
        let mut auth_failed = false;

        loop {
            tokio::select! {
                Some(cmd) = out_rx.recv() => {
                    if let Ok(json) = serde_json::to_string(&cmd)
                        && ws.send(Message::Text(json.into())).await.is_err()
                    {
                        break;
                    }
                }
                _ = ping_tick.tick() => {
                    let n = ping_nonce;
                    ping_nonce = ping_nonce.wrapping_add(1);
                    ping_sent_at = Some((n, Instant::now()));
                    if let Ok(json) = serde_json::to_string(&ClientMessage::Ping { nonce: n })
                        && ws.send(Message::Text(json.into())).await.is_err()
                    {
                        break;
                    }
                }
                msg = ws.next() => {
                    match msg {
                        Some(Ok(Message::Text(txt))) => {
                            if let Ok(parsed) = serde_json::from_str::<ServerMessage>(&txt) {
                                match parsed {
                                    ServerMessage::Welcome { device_name: dn, .. } => {
                                        if !dn.trim().is_empty() {
                                            device_name = dn;
                                        }
                                        send_ev(ControllerEvent::PhaseChanged(ConnectionPhase::Connected {
                                            device_name: device_name.clone(),
                                            latency_ms,
                                        }));
                                        if let Ok(req) = serde_json::to_string(&ClientMessage::RequestStatus) {
                                            let _ = ws.send(Message::Text(req.into())).await;
                                        }
                                    }
                                    ServerMessage::AuthFailed { reason } => {
                                        auth_failed = true;
                                        send_ev(ControllerEvent::PhaseChanged(ConnectionPhase::Error {
                                            target: url.clone(),
                                            reason: format!("PIN rejected: {reason}"),
                                        }));
                                        break;
                                    }
                                    ServerMessage::Pong { nonce } => {
                                        if let Some((n, at)) = ping_sent_at
                                            && n == nonce
                                        {
                                            latency_ms = Some(at.elapsed().as_millis() as u32);
                                            send_ev(ControllerEvent::PhaseChanged(ConnectionPhase::Connected {
                                                device_name: device_name.clone(),
                                                latency_ms,
                                            }));
                                        }
                                    }
                                    ServerMessage::State { state } => {
                                        send_ev(ControllerEvent::StateUpdated(state));
                                    }
                                    ServerMessage::Frame { slot_id, jpeg_b64, .. } => {
                                        let should_decode = in_flight
                                            .lock()
                                            .map(|mut set| set.insert(slot_id))
                                            .unwrap_or(false);
                                        if should_decode {
                                            let mb = Arc::clone(&frame_mailbox);
                                            let fw = Arc::clone(&frame_wake);
                                            let wk = Arc::clone(&wake);
                                            let infl = Arc::clone(&in_flight);
                                            tokio::task::spawn_blocking(move || {
                                                if let Ok(bytes) = base64::engine::general_purpose::STANDARD.decode(jpeg_b64)
                                                    && let Ok(img) = image::load_from_memory_with_format(&bytes, image::ImageFormat::Jpeg)
                                                {
                                                    let rgba_img = img.into_rgba8();
                                                    let (w, h) = rgba_img.dimensions();
                                                    if let Ok(mut guard) = mb.lock() {
                                                        guard.insert(
                                                            slot_id,
                                                            DecodedFrame {
                                                                slot_id,
                                                                width: w,
                                                                height: h,
                                                                rgba: rgba_img.into_raw(),
                                                            },
                                                        );
                                                    }
                                                    if !fw.swap(true, Ordering::AcqRel) {
                                                        (wk)();
                                                    }
                                                }
                                                if let Ok(mut set) = infl.lock() {
                                                    set.remove(&slot_id);
                                                }
                                            });
                                        }
                                    }
                                    ServerMessage::Toast { message, is_error } => {
                                        send_ev(ControllerEvent::Toast { message, is_error });
                                    }
                                }
                            }
                        }
                        Some(Ok(Message::Close(_))) | Some(Err(_)) | None => break,
                        _ => {}
                    }
                }
            }
        }

        if auth_failed {
            break;
        }
        tokio::time::sleep(Duration::from_secs(2)).await;
    }
}
