#!/usr/bin/env bash

set -euo pipefail

DEFAULT_RTSP_SOURCE="rtsp://admin:CDqhxxjs.@192.168.124.93:554/Streaming/Channels/101"
RTSP_SOURCE="${SIMULATOR_RTSP_SOURCE:-$DEFAULT_RTSP_SOURCE}"
RTSP_TRANSPORT="${RTSP_TRANSPORT:-udp}"
RTSP_RW_TIMEOUT_US="${RTSP_RW_TIMEOUT_US:-}"
RTSP_PRECHECK_RETRIES="${RTSP_PRECHECK_RETRIES:-5}"
RTSP_PRECHECK_INTERVAL_SEC="${RTSP_PRECHECK_INTERVAL_SEC:-2}"
TMP_DIR="${TMPDIR:-/tmp}/webrtc-rtsp-check"
FRAME_FILE="$TMP_DIR/frame.jpg"
LOG_FILE="$TMP_DIR/ffmpeg.log"

mkdir -p "$TMP_DIR"
rm -f "$FRAME_FILE" "$LOG_FILE"

cmd=(
  ffmpeg
  -hide_banner
  -loglevel info
  -rtsp_transport "$RTSP_TRANSPORT"
  -i "$RTSP_SOURCE"
  -frames:v 1
  -update 1
  -y "$FRAME_FILE"
)

if [[ -n "$RTSP_RW_TIMEOUT_US" ]]; then
  cmd=(
    ffmpeg
    -hide_banner
    -loglevel info
    -rtsp_transport "$RTSP_TRANSPORT"
    -rw_timeout "$RTSP_RW_TIMEOUT_US"
    -i "$RTSP_SOURCE"
    -frames:v 1
    -update 1
    -y "$FRAME_FILE"
  )
fi

echo "rtsp source check"
echo "  rtsp source   : $RTSP_SOURCE"
echo "  transport     : $RTSP_TRANSPORT"
echo "  rw timeout us : $RTSP_RW_TIMEOUT_US"
echo "  retries       : $RTSP_PRECHECK_RETRIES"
echo "  retry wait    : ${RTSP_PRECHECK_INTERVAL_SEC}s"
echo "  command       : ${cmd[*]}"

for ((attempt=1; attempt<=RTSP_PRECHECK_RETRIES; attempt++)); do
  echo "  attempt       : $attempt/$RTSP_PRECHECK_RETRIES"
  if "${cmd[@]}" >"$LOG_FILE" 2>&1; then
    echo "rtsp source check passed"
    exit 0
  fi

  if (( attempt < RTSP_PRECHECK_RETRIES )); then
    sleep "$RTSP_PRECHECK_INTERVAL_SEC"
  fi
done

echo "rtsp source check failed"
echo "--- ffmpeg log ---"
cat "$LOG_FILE"
echo "hint: RTSP 即使使用 udp 传媒体，仍然需要先建立到 554 的 TCP 控制连接。"
echo "hint: verify the RTSP path, credentials, network reachability, and whether the camera is currently outputting a supported main/sub stream."
exit 1
