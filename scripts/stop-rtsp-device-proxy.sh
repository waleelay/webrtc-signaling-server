#!/usr/bin/env bash

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
PID_FILE="$ROOT_DIR/.codex-run/pids/rtsp-device-proxy-standalone.pid"

kill_tree() {
  local pid="$1"
  local signal="${2:-TERM}"

  if [[ -z "$pid" ]] || ! kill -0 "$pid" 2>/dev/null; then
    return 0
  fi

  local children
  children="$(pgrep -P "$pid" || true)"
  if [[ -n "$children" ]]; then
    while IFS= read -r child; do
      [[ -n "$child" ]] && kill_tree "$child" "$signal"
    done <<< "$children"
  fi

  kill "-${signal}" "$pid" 2>/dev/null || kill "$pid" 2>/dev/null || true
}

if [[ -f "$PID_FILE" ]]; then
  PID="$(cat "$PID_FILE" 2>/dev/null || true)"
  if [[ -n "$PID" ]]; then
    kill_tree "$PID" TERM
  fi
  rm -f "$PID_FILE"
fi

pkill -f "com.example.webrtc.deviceproxy.RtspDeviceProxyApplication" >/dev/null 2>&1 || true

echo "rtsp device proxy stopped"
