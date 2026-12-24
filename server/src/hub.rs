//! Real-time change notifications. A device keeps a WebSocket open on
//! `/api/ws`; when any device of the same user writes data, the server sends a
//! short text message (`days`, `media` or `all`) and the client then pulls the
//! actual data through the regular endpoints.
//!
//! Every device also gets `release:<version>` for the latest app release, on
//! connect and when a new one appears, so running apps can update themselves.

use crate::{Shared, user_from_token};
use axum::extract::State;
use axum::extract::ws::{Message, WebSocket, WebSocketUpgrade};
use axum::http::{HeaderMap, StatusCode};
use axum::response::Response;
use std::collections::HashMap;
use std::sync::Mutex;
use std::time::Duration;
use tokio::sync::{broadcast, watch};

pub const DAYS: &str = "days";
pub const MEDIA: &str = "media";
/// Sent when a slow client missed messages: refresh everything.
const ALL: &str = "all";
const PING_EVERY: Duration = Duration::from_secs(25);

#[derive(Default)]
pub struct Hub {
    channels: Mutex<HashMap<i64, broadcast::Sender<&'static str>>>,
    /// Version of the latest app release, the same for all users.
    release: watch::Sender<Option<String>>,
}

impl Hub {
    pub fn subscribe(&self, user: i64) -> broadcast::Receiver<&'static str> {
        self.channels.lock().unwrap().entry(user).or_insert_with(|| broadcast::channel(16).0).subscribe()
    }

    pub fn releases(&self) -> watch::Receiver<Option<String>> {
        let mut rx = self.release.subscribe();
        // So a new connection is told about the release already known.
        rx.mark_changed();
        rx
    }

    pub fn set_release(&self, version: String) {
        self.release.send_if_modified(|current| {
            let changed = current.as_ref() != Some(&version);
            if changed {
                *current = Some(version);
            }
            changed
        });
    }

    pub fn notify(&self, user: i64, event: &'static str) {
        if let Some(tx) = self.channels.lock().unwrap().get(&user) {
            // Err only means nobody is listening.
            let n = tx.send(event).unwrap_or(0);
            eprintln!("ws: user {user} event {event} -> {n} connections");
        }
    }
}

pub async fn ws(State(st): State<Shared>, headers: HeaderMap, upgrade: WebSocketUpgrade) -> Result<Response, StatusCode> {
    let user = user_from_token(&st.conn.lock().unwrap(), &headers)?;
    let rx = st.hub.subscribe(user);
    eprintln!("ws: user {user} connected");
    let releases = st.hub.releases();
    Ok(upgrade.on_upgrade(move |socket| pump(socket, rx, releases)))
}

async fn pump(mut socket: WebSocket, mut rx: broadcast::Receiver<&'static str>, mut releases: watch::Receiver<Option<String>>) {
    let mut ping = tokio::time::interval(PING_EVERY);
    loop {
        let out = tokio::select! {
            event = rx.recv() => match event {
                Ok(e) => Message::text(e),
                Err(broadcast::error::RecvError::Lagged(_)) => Message::text(ALL),
                Err(broadcast::error::RecvError::Closed) => break,
            },
            Ok(()) = releases.changed() => match releases.borrow_and_update().as_deref() {
                Some(version) => Message::text(format!("release:{version}")),
                None => continue,
            },
            _ = ping.tick() => Message::Ping(Default::default()),
            incoming = socket.recv() => match incoming {
                None | Some(Err(_)) | Some(Ok(Message::Close(_))) => break,
                Some(Ok(_)) => continue,
            },
        };
        if socket.send(out).await.is_err() {
            break;
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[tokio::test]
    async fn events_reach_only_the_same_user() {
        let hub = Hub::default();
        let mut mine = hub.subscribe(1);
        let mut other = hub.subscribe(2);
        hub.notify(1, DAYS);
        assert_eq!(mine.recv().await.unwrap(), DAYS);
        assert!(other.try_recv().is_err());
        hub.notify(3, MEDIA); // no subscribers: must not panic
    }

    #[tokio::test]
    async fn release_is_announced_to_new_and_open_connections() {
        let hub = Hub::default();
        let mut early = hub.releases();
        early.changed().await.unwrap();
        assert_eq!(*early.borrow_and_update(), None);

        hub.set_release("1.3.0".into());
        early.changed().await.unwrap();
        assert_eq!(early.borrow_and_update().as_deref(), Some("1.3.0"));
        hub.set_release("1.3.0".into());
        assert!(!early.has_changed().unwrap());

        let mut late = hub.releases();
        late.changed().await.unwrap();
        assert_eq!(late.borrow().as_deref(), Some("1.3.0"));
    }
}
