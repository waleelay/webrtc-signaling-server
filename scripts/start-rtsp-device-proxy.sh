#!/usr/bin/env bash

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
RUN_DIR="$ROOT_DIR/.codex-run"
PID_DIR="$RUN_DIR/pids"
LOG_DIR="$RUN_DIR/logs"

cd "$ROOT_DIR"

PID_FILE="$PID_DIR/rtsp-device-proxy-standalone.pid"
LOG_FILE="$LOG_DIR/rtsp-device-proxy-standalone.log"
DEFAULT_RTSP_SOURCE="rtsp://admin:CDqhxxjs.@192.168.124.93:554/Streaming/Channels/101"

DEVICE_ID="${RTSP_PROXY_DEVICE_ID:-device-rtsp-003}"
DEVICE_NAME="${RTSP_PROXY_DEVICE_NAME:-机器狗-外接摄像头-003}"
RTSP_SOURCE="${SIMULATOR_RTSP_SOURCE:-${RTSP_PROXY_SOURCE:-$DEFAULT_RTSP_SOURCE}}"
RTSP_TRANSPORT="${RTSP_TRANSPORT:-udp}"
RTSP_PRECHECK="${RTSP_PRECHECK:-true}"

mkdir -p "$PID_DIR" "$LOG_DIR"

bash "$ROOT_DIR/scripts/stop-rtsp-device-proxy.sh" >/dev/null 2>&1 || true

if [[ "$RTSP_PRECHECK" == "true" ]]; then
  env \
    "SIMULATOR_RTSP_SOURCE=$RTSP_SOURCE" \
    "RTSP_TRANSPORT=$RTSP_TRANSPORT" \
    bash "$ROOT_DIR/scripts/check-rtsp-source.sh"
fi

nohup env \
  "DEVICE_PROXY_ROOT_DIR=$ROOT_DIR" \
  "SIMULATOR_RTSP_SOURCE=$RTSP_SOURCE" \
  "RTSP_TRANSPORT=$RTSP_TRANSPORT" \
  mvn exec:java \
  -Dexec.mainClass=com.example.webrtc.deviceproxy.RtspDeviceProxyApplication \
  "-Dexec.args=${DEVICE_ID} ${DEVICE_NAME}" >"$LOG_FILE" 2>&1 &

echo "$!" >"$PID_FILE"

echo "rtsp device proxy started"
echo "  pid : $(cat "$PID_FILE")"
echo "  log : $LOG_FILE"
