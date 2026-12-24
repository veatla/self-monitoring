use control_myself_server::s3::S3Config;
use control_myself_server::{AppState, releases, router};
use rusqlite::Connection;

#[tokio::main]
async fn main() {
    rustls::crypto::ring::default_provider().install_default().ok();
    let db_path = std::env::var("DATABASE_PATH").unwrap_or_else(|_| "control-myself-server.db".into());
    let bind = std::env::var("BIND").unwrap_or_else(|_| "127.0.0.1:8787".into());
    let allow_registration = std::env::var("ALLOW_REGISTRATION").is_ok_and(|v| v == "true");
    let cert_file = std::env::var("CERT_FILE").ok();
    let key_file = std::env::var("KEY_FILE").ok();

    let conn = Connection::open(&db_path).expect("cannot open database");
    let s3 = S3Config::from_env();
    let state = AppState::with_storage(conn, allow_registration, s3.clone()).expect("cannot initialize database");

    tokio::spawn(releases::watch(state.clone()));

    let media = if s3.is_some() { "on" } else { "off" };

    match (cert_file, key_file) {
        (Some(cert), Some(key)) => {
            println!("listening on {bind} (TLS), database {db_path}, registration {allow_registration}, media {media}");
            let config = tls_config(&cert, &key);
            axum_server::bind_rustls(bind.parse().expect("invalid bind address"), config)
                .serve(router(state).into_make_service())
                .await
                .expect("server error");
        }
        _ => {
            println!("listening on {bind}, database {db_path}, registration {allow_registration}, media {media}");
            let listener = tokio::net::TcpListener::bind(&bind).await.expect("cannot bind");
            axum::serve(listener, router(state)).await.expect("server error");
        }
    }
}

fn tls_config(cert_path: &str, key_path: &str) -> axum_server::tls_rustls::RustlsConfig {
    let cert_path = cert_path.to_string();
    let key_path = key_path.to_string();
    tokio::task::block_in_place(|| {
        tokio::runtime::Handle::current().block_on(
            axum_server::tls_rustls::RustlsConfig::from_pem_file(cert_path, key_path)
        )
    }).expect("failed to load TLS certificate")
}
