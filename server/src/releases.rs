//! Watches GitHub Releases and tells connected apps about the latest version.

use crate::Shared;
use std::time::Duration;

const LATEST: &str = "https://api.github.com/repos/veatla/self-monitoring/releases/latest";
/// GitHub allows 60 anonymous requests an hour.
const EVERY: Duration = Duration::from_secs(10 * 60);

/// Runs for as long as the server does.
pub async fn watch(st: Shared) {
    let mut tick = tokio::time::interval(EVERY);
    loop {
        tick.tick().await;
        match tokio::task::spawn_blocking(latest).await {
            Ok(Ok(version)) => st.hub.set_release(version),
            Ok(Err(e)) => eprintln!("releases: {e}"),
            Err(e) => eprintln!("releases: {e}"),
        }
    }
}

fn latest() -> Result<String, String> {
    let body = ureq::get(LATEST)
        .set("User-Agent", "control-myself")
        .timeout(Duration::from_secs(30))
        .call()
        .map_err(|e| e.to_string())?
        .into_string()
        .map_err(|e| e.to_string())?;
    version(&body).ok_or_else(|| "no tag_name in the answer".into())
}

fn version(body: &str) -> Option<String> {
    let release: serde_json::Value = serde_json::from_str(body).ok()?;
    let tag = release["tag_name"].as_str()?;
    Some(tag.strip_prefix('v').unwrap_or(tag).to_string())
}

#[cfg(test)]
mod tests {
    #[test]
    fn version_is_the_tag_without_v() {
        assert_eq!(super::version(r#"{"tag_name":"v1.3.0"}"#).as_deref(), Some("1.3.0"));
        assert_eq!(super::version(r#"{"message":"Not Found"}"#), None);
    }
}
