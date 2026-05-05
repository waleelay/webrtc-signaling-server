#!/usr/bin/env bash

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
RUN_DIR="$ROOT_DIR/.codex-run"
PID_DIR="$RUN_DIR/pids"

APP_PID_FILE="$PID_DIR/app.pid"
FILE_SIM_PID_FILE="$PID_DIR/device-file.pid"
CAMERA_SIM_PID_FILE="$PID_DIR/device-camera.pid"
RTSP_SIM_PID_FILE="$PID_DIR/device-rtsp.pid"

STOP_BASE_URL="${STOP_BASE_URL:-http://localhost:8080}"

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

stop_from_pid_file() {
  local pid_file="$1"
  if [[ ! -f "$pid_file" ]]; then
    return 0
  fi

  local pid
  pid="$(cat "$pid_file" 2>/dev/null || true)"
  if [[ -n "$pid" ]]; then
    kill_tree "$pid" TERM
  fi
  rm -f "$pid_file"
}

curl --silent --show-error -X POST "$STOP_BASE_URL/api/rooms/stop/device-001" >/dev/null 2>&1 || true
curl --silent --show-error -X POST "$STOP_BASE_URL/api/rooms/stop/device-camera-001" >/dev/null 2>&1 || true
curl --silent --show-error -X POST "$STOP_BASE_URL/api/rooms/stop/device-rtsp-001" >/dev/null 2>&1 || true

stop_from_pid_file "$RTSP_SIM_PID_FILE"
stop_from_pid_file "$CAMERA_SIM_PID_FILE"
stop_from_pid_file "$FILE_SIM_PID_FILE"
stop_from_pid_file "$APP_PID_FILE"

sleep 2

pkill -f "org.codehaus.plexus.classworlds.launcher.Launcher spring-boot:run" >/dev/null 2>&1 || true
pkill -f "com.example.webrtc.WebRtcApplication" >/dev/null 2>&1 || true
pkill -f "webrtc-signaling-server-1.0.0.jar" >/dev/null 2>&1 || true
pkill -f "com.example.webrtc.simulator.DeviceSimulator" >/dev/null 2>&1 || true
pkill -f "com.example.webrtc.simulator.CameraDeviceSimulator" >/dev/null 2>&1 || true
pkill -f "com.example.webrtc.simulator.RtspProxyDeviceSimulator" >/dev/null 2>&1 || true
pkill -f "/Users/liuwanyu/IdeaProjects/webRTC/streamer/stream.js" >/dev/null 2>&1 || true
pkill -f "ffmpeg -hide_banner -loglevel warning -nostdin -re -stream_loop -1 -i /Users/liuwanyu/IdeaProjects/webRTC/src/main/resources/mp4/机器狗监区巡检测试视频生成.mp4" >/dev/null 2>&1 || true
pkill -f "ffmpeg -hide_banner -loglevel warning -nostdin -f avfoundation" >/dev/null 2>&1 || true
pkill -f "ffmpeg -hide_banner -loglevel info -nostdin -f avfoundation" >/dev/null 2>&1 || true
pkill -f "ffmpeg -hide_banner -loglevel info -nostdin -rtsp_transport" >/dev/null 2>&1 || true

echo "stack stopped"
