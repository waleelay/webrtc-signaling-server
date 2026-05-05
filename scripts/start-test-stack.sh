#!/usr/bin/env bash

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
RUN_DIR="$ROOT_DIR/.codex-run"
PID_DIR="$RUN_DIR/pids"
LOG_DIR="$RUN_DIR/logs"

cd "$ROOT_DIR"

APP_PID_FILE="$PID_DIR/app.pid"
FILE_SIM_PID_FILE="$PID_DIR/device-file.pid"
CAMERA_SIM_PID_FILE="$PID_DIR/device-camera.pid"
RTSP_SIM_PID_FILE="$PID_DIR/device-rtsp.pid"

APP_LOG="$LOG_DIR/app.log"
FILE_SIM_LOG="$LOG_DIR/device-file.log"
CAMERA_SIM_LOG="$LOG_DIR/device-camera.log"
CAMERA_PRECHECK_LOG="$LOG_DIR/camera-precheck.log"
RTSP_SIM_LOG="$LOG_DIR/device-rtsp.log"
RTSP_PRECHECK_LOG="$LOG_DIR/rtsp-precheck.log"

APP_HEALTH_URL="${APP_HEALTH_URL:-http://localhost:8080/api/devices}"
DEVICES_URL="${DEVICES_URL:-http://localhost:8080/api/devices}"
DEFAULT_RTSP_SOURCE="rtsp://admin:CDqhxxjs.@192.168.124.93:554/Streaming/Channels/101"

FILE_SIM_ID="${FILE_SIM_ID:-device-001}"
FILE_SIM_NAME="${FILE_SIM_NAME:-机器狗-001}"
CAMERA_SIM_ID="${CAMERA_SIM_ID:-device-camera-001}"
CAMERA_SIM_NAME="${CAMERA_SIM_NAME:-机器狗-摄像头-001}"
CAMERA_PRECHECK="${CAMERA_PRECHECK:-true}"
RTSP_SIM_ID="${RTSP_SIM_ID:-device-rtsp-001}"
RTSP_SIM_NAME="${RTSP_SIM_NAME:-机器狗-外接摄像头-001}"
RTSP_SIM_ENABLED="${RTSP_SIM_ENABLED:-false}"
RTSP_SIM_SOURCE="${SIMULATOR_RTSP_SOURCE:-$DEFAULT_RTSP_SOURCE}"
RTSP_PRECHECK="${RTSP_PRECHECK:-true}"

mkdir -p "$PID_DIR" "$LOG_DIR"

"$ROOT_DIR/scripts/stop-test-stack.sh" >/dev/null 2>&1 || true

start_process() {
  local pid_file="$1"
  local log_file="$2"
  shift 2

  nohup "$@" >"$log_file" 2>&1 &
  local pid=$!
  echo "$pid" >"$pid_file"
  echo "started pid=$pid -> $log_file"
}

wait_for_http() {
  local url="$1"
  local retries="${2:-30}"

  for ((i=1; i<=retries; i++)); do
    if curl --silent --fail "$url" >/dev/null 2>&1; then
      return 0
    fi
    sleep 2
  done

  return 1
}

echo "starting spring boot..."
start_process "$APP_PID_FILE" "$APP_LOG" mvn spring-boot:run

if ! wait_for_http "$APP_HEALTH_URL" 45; then
  echo "spring boot failed to become healthy, tailing log:" >&2
  tail -n 80 "$APP_LOG" >&2 || true
  exit 1
fi

echo "starting file device simulator..."
start_process \
  "$FILE_SIM_PID_FILE" \
  "$FILE_SIM_LOG" \
  mvn exec:java \
  -Dexec.mainClass=com.example.webrtc.simulator.DeviceSimulator \
  -Dexec.classpathScope=test \
  "-Dexec.args=${FILE_SIM_ID} ${FILE_SIM_NAME}"

if [[ "$CAMERA_PRECHECK" == "true" ]]; then
  echo "checking camera source..."
  camera_check_cmd=(
    env
    "SIMULATOR_CAMERA_SOURCE=${SIMULATOR_CAMERA_SOURCE:-camera:default}"
  )

  if [[ -n "${CAMERA_SOURCE:-}" ]]; then
    camera_check_cmd+=("CAMERA_SOURCE=${CAMERA_SOURCE}")
  fi

  if [[ -n "${CAMERA_PIXEL_FORMAT:-}" ]]; then
    camera_check_cmd+=("CAMERA_PIXEL_FORMAT=${CAMERA_PIXEL_FORMAT}")
  fi

  if [[ -n "${CAMERA_FPS:-}" ]]; then
    camera_check_cmd+=("CAMERA_FPS=${CAMERA_FPS}")
  fi

  if [[ -n "${CAMERA_WIDTH:-}" ]]; then
    camera_check_cmd+=("CAMERA_WIDTH=${CAMERA_WIDTH}")
  fi

  if [[ -n "${CAMERA_HEIGHT:-}" ]]; then
    camera_check_cmd+=("CAMERA_HEIGHT=${CAMERA_HEIGHT}")
  fi

  if ! "${camera_check_cmd[@]}" bash "$ROOT_DIR/scripts/check-camera-source.sh" >"$CAMERA_PRECHECK_LOG" 2>&1; then
    echo "camera precheck failed, tailing log:" >&2
    tail -n 80 "$CAMERA_PRECHECK_LOG" >&2 || true
    "$ROOT_DIR/scripts/stop-test-stack.sh" >/dev/null 2>&1 || true
    exit 1
  fi
fi

echo "starting camera device simulator..."
camera_cmd=(
  env
  "SIMULATOR_CAMERA_SOURCE=${SIMULATOR_CAMERA_SOURCE:-camera:default}"
)

if [[ -n "${CAMERA_SOURCE:-}" ]]; then
  camera_cmd+=("CAMERA_SOURCE=${CAMERA_SOURCE}")
fi

if [[ -n "${CAMERA_PIXEL_FORMAT:-}" ]]; then
  camera_cmd+=("CAMERA_PIXEL_FORMAT=${CAMERA_PIXEL_FORMAT}")
fi

if [[ -n "${CAMERA_FPS:-}" ]]; then
  camera_cmd+=("CAMERA_FPS=${CAMERA_FPS}")
fi

camera_cmd+=(
  mvn exec:java
  -Dexec.mainClass=com.example.webrtc.simulator.CameraDeviceSimulator
  -Dexec.classpathScope=test
  "-Dexec.args=${CAMERA_SIM_ID} ${CAMERA_SIM_NAME}"
)

start_process "$CAMERA_SIM_PID_FILE" "$CAMERA_SIM_LOG" "${camera_cmd[@]}"

if [[ "$RTSP_SIM_ENABLED" == "true" ]]; then
  if [[ "$RTSP_PRECHECK" == "true" ]]; then
    echo "checking rtsp source..."
    if ! env "SIMULATOR_RTSP_SOURCE=${RTSP_SIM_SOURCE}" bash "$ROOT_DIR/scripts/check-rtsp-source.sh" >"$RTSP_PRECHECK_LOG" 2>&1; then
      echo "rtsp precheck failed, tailing log:" >&2
      tail -n 80 "$RTSP_PRECHECK_LOG" >&2 || true
      "$ROOT_DIR/scripts/stop-test-stack.sh" >/dev/null 2>&1 || true
      exit 1
    fi
  fi

  echo "starting rtsp proxy device simulator..."
  rtsp_cmd=(
    env
    "SIMULATOR_RTSP_SOURCE=${RTSP_SIM_SOURCE}"
    mvn exec:java
    -Dexec.mainClass=com.example.webrtc.simulator.RtspProxyDeviceSimulator
    -Dexec.classpathScope=test
    "-Dexec.args=${RTSP_SIM_ID} ${RTSP_SIM_NAME}"
  )

  start_process "$RTSP_SIM_PID_FILE" "$RTSP_SIM_LOG" "${rtsp_cmd[@]}"
fi

sleep 4

echo
echo "stack started"
echo "health: $APP_HEALTH_URL"
echo "devices:"
curl --silent --show-error "$DEVICES_URL" || true
echo
echo "logs:"
echo "  $APP_LOG"
echo "  $FILE_SIM_LOG"
echo "  $CAMERA_PRECHECK_LOG"
echo "  $CAMERA_SIM_LOG"
if [[ "$RTSP_SIM_ENABLED" == "true" ]]; then
  echo "  $RTSP_PRECHECK_LOG"
  echo "  $RTSP_SIM_LOG"
fi
