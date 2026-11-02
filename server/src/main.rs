use control_myself_server::s3::S3Config;
use control_myself_server::{AppState, router};
use rusqlite::Connection;

#[tokio::main]
async fn main() {
    let db_path = std::env::var("DATABASE_PATH").unwrap_or_else(|_| "control-myself-server.db".into());
    let bind = std::env::var("BIND").unwrap_or_else(|_| "127.0.0.1:8787".into());
    let allow_registration = std::env::var("ALLOW_REGISTRATION").map(|v| v != "false").unwrap_or(true);

    let conn = Connection::open(&db_path).expect("cannot open database");
    let s3 = S3Config::from_env();
    let state = AppState::with_storage(conn, allow_registration, s3.clone()).expect("cannot initialize database");

    let listener = tokio::net::TcpListener::bind(&bind).await.expect("cannot bind");
    println!("listening on {bind}, database {db_path}, registration {allow_registration}, media {}", if s3.is_some() { "on" } else { "off" });
    axum::serve(listener, router(state)).await.expect("server error");
}
