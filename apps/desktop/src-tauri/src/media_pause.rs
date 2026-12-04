//! Pauses whatever plays through the Windows media controls (browser video, players)
//! when the rest overlay covers the screen.

#[cfg(windows)]
pub fn pause_all() {
    // WinRT calls block, so keep them off the caller's thread.
    std::thread::spawn(|| {
        use windows::Media::Control::{
            GlobalSystemMediaTransportControlsSessionManager as Manager,
            GlobalSystemMediaTransportControlsSessionPlaybackStatus as Status,
        };
        let Ok(op) = Manager::RequestAsync() else { return };
        let Ok(manager) = op.get() else { return };
        let Ok(sessions) = manager.GetSessions() else { return };
        for session in sessions {
            let playing = session
                .GetPlaybackInfo()
                .and_then(|i| i.PlaybackStatus())
                .is_ok_and(|s| s == Status::Playing);
            if playing {
                let _ = session.TryPauseAsync().and_then(|op| op.get());
            }
        }
    });
}

#[cfg(not(windows))]
pub fn pause_all() {}
