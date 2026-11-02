//! Minimal S3 client for Backblaze B2: SigV4 presigned URLs (path-style) and
//! object deletion. No SDK, so the server stays small.

use hmac::{Hmac, Mac};
use sha2::{Digest, Sha256};
use std::time::Duration;

type HmacSha256 = Hmac<Sha256>;

#[derive(Clone)]
pub struct S3Config {
    /// Endpoint without scheme and trailing slash, e.g. `s3.us-west-004.backblazeb2.com`.
    pub host: String,
    pub https: bool,
    pub region: String,
    pub bucket: String,
    pub key_id: String,
    pub app_key: String,
}

impl S3Config {
    /// Reads `B2_ENDPOINT`, `B2_BUCKET`, `B2_KEY_ID`, `B2_APP_KEY` and optional
    /// `B2_REGION`. Returns `None` when media storage is not configured.
    pub fn from_env() -> Option<Self> {
        let get = |k: &str| std::env::var(k).ok().map(|v| v.trim().to_string()).filter(|v| !v.is_empty());
        Self::new(&get("B2_ENDPOINT")?, get("B2_REGION"), get("B2_BUCKET")?, get("B2_KEY_ID")?, get("B2_APP_KEY")?)
    }

    pub fn new(endpoint: &str, region: Option<String>, bucket: String, key_id: String, app_key: String) -> Option<Self> {
        let endpoint = endpoint.trim().trim_end_matches('/');
        let (https, host) = match endpoint.strip_prefix("http://") {
            Some(h) => (false, h),
            None => (true, endpoint.strip_prefix("https://").unwrap_or(endpoint)),
        };
        if host.is_empty() || host.contains('/') {
            return None;
        }
        // `s3.us-west-004.backblazeb2.com` -> `us-west-004`.
        let region = region.or_else(|| host.strip_prefix("s3.")?.split('.').next().map(str::to_string))?;
        Some(Self { host: host.to_string(), https, region, bucket, key_id, app_key })
    }

    /// Presigned URL for `method` on `key`, valid for `expires` seconds.
    pub fn presign(&self, method: &str, key: &str, expires: u32) -> String {
        let amz_date = chrono::Utc::now().format("%Y%m%dT%H%M%SZ").to_string();
        let path = format!("/{}/{}", self.bucket, key);
        let query = presign_query(&self.host, method, &path, &self.region, &self.key_id, &self.app_key, expires, &amz_date);
        format!("{}://{}{}?{}", if self.https { "https" } else { "http" }, self.host, encode_path(&path), query)
    }

    /// Deletes an object. A missing object counts as deleted.
    pub fn delete_object(&self, key: &str) -> Result<(), String> {
        let url = self.presign("DELETE", key, 60);
        match ureq::delete(&url).timeout(Duration::from_secs(20)).call() {
            Ok(_) | Err(ureq::Error::Status(404, _)) => Ok(()),
            Err(e) => Err(e.to_string()),
        }
    }
}

fn hmac(key: &[u8], data: &str) -> Vec<u8> {
    let mut mac = HmacSha256::new_from_slice(key).expect("hmac accepts any key length");
    mac.update(data.as_bytes());
    mac.finalize().into_bytes().to_vec()
}

fn hex(bytes: &[u8]) -> String {
    bytes.iter().map(|b| format!("{b:02x}")).collect()
}

fn encode(s: &str, keep_slash: bool) -> String {
    let mut out = String::new();
    for b in s.bytes() {
        match b {
            b'A'..=b'Z' | b'a'..=b'z' | b'0'..=b'9' | b'-' | b'_' | b'.' | b'~' => out.push(b as char),
            b'/' if keep_slash => out.push('/'),
            _ => out.push_str(&format!("%{b:02X}")),
        }
    }
    out
}

fn encode_path(path: &str) -> String {
    encode(path, true)
}

/// Query string (with `X-Amz-Signature`) for a presigned request. `host` is the
/// only signed header and the payload is unsigned, so the client may upload any body.
#[allow(clippy::too_many_arguments)]
pub fn presign_query(
    host: &str,
    method: &str,
    path: &str,
    region: &str,
    key_id: &str,
    secret: &str,
    expires: u32,
    amz_date: &str,
) -> String {
    let day = &amz_date[..8];
    let scope = format!("{day}/{region}/s3/aws4_request");
    let query = format!(
        "X-Amz-Algorithm=AWS4-HMAC-SHA256&X-Amz-Credential={}&X-Amz-Date={amz_date}&X-Amz-Expires={expires}&X-Amz-SignedHeaders=host",
        encode(&format!("{key_id}/{scope}"), false)
    );
    let canonical = format!("{method}\n{}\n{query}\nhost:{host}\n\nhost\nUNSIGNED-PAYLOAD", encode_path(path));
    let to_sign = format!("AWS4-HMAC-SHA256\n{amz_date}\n{scope}\n{}", hex(&Sha256::digest(canonical.as_bytes())));
    let k = hmac(format!("AWS4{secret}").as_bytes(), day);
    let k = hmac(&k, region);
    let k = hmac(&k, "s3");
    let k = hmac(&k, "aws4_request");
    format!("{query}&X-Amz-Signature={}", hex(&hmac(&k, &to_sign)))
}

#[cfg(test)]
mod tests {
    use super::*;

    /// Example from the AWS docs, "Authenticating Requests: Using Query Parameters".
    #[test]
    fn matches_the_aws_documented_signature() {
        let q = presign_query(
            "examplebucket.s3.amazonaws.com",
            "GET",
            "/test.txt",
            "us-east-1",
            "AKIAIOSFODNN7EXAMPLE",
            "wJalrXUtnFEMI/K7MDENG/bPxRfiCYEXAMPLEKEY",
            86400,
            "20130524T000000Z",
        );
        assert!(q.ends_with("X-Amz-Signature=aeeed9bbccd4d02ee5c0109b86d86835f995330da4c265957d157751f604d404"), "{q}");
    }

    #[test]
    fn region_is_derived_from_the_backblaze_endpoint() {
        let c = S3Config::new("https://s3.us-west-004.backblazeb2.com/", None, "b".into(), "k".into(), "s".into()).unwrap();
        assert_eq!(c.region, "us-west-004");
        assert_eq!(c.host, "s3.us-west-004.backblazeb2.com");
        assert!(c.https);
        assert!(S3Config::new("https://example.com/path", None, "b".into(), "k".into(), "s".into()).is_none());
    }

    #[test]
    fn keys_are_percent_encoded_but_slashes_stay() {
        assert_eq!(encode_path("/bucket/1/a b+c.jpg"), "/bucket/1/a%20b%2Bc.jpg");
    }
}
