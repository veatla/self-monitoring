#!/usr/bin/env bash
set -euo pipefail

REPO=/root/Documents/self-monitoring
BINARY=$REPO/server/target/release/control-myself-server
DEST=/usr/local/bin/control-myself-server
SERVICE=control-myself.service

cd "$REPO"

echo "==> git pull"
git pull

echo "==> cargo build --release"
cargo build --release --manifest-path server/Cargo.toml

echo "==> deploy"
systemctl stop "$SERVICE"
cp "$BINARY" "$DEST"
systemctl daemon-reload
systemctl start "$SERVICE"
systemctl disable --now caddy 2>/dev/null || true

echo "==> status"
systemctl status "$SERVICE" --no-pager | tail -5
