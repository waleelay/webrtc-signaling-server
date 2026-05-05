#!/usr/bin/env bash

set -euo pipefail

INPUT_FORMAT="${CAMERA_INPUT_FORMAT:-avfoundation}"
INPUT_SPEC="${SIMULATOR_CAMERA_SOURCE:-camera:default}"
DEFAULT_CAMERA_SOURCE="${CAMERA_SOURCE:-0:none}"
PIXEL_FORMAT="${CAMERA_PIXEL_FORMAT:-uyvy422}"
FPS="${CAMERA_FPS:-30}"
WIDTH="${CAMERA_WIDTH:-1280}"
HEIGHT="${CAMERA_HEIGHT:-720}"
TIMEOUT_SECONDS="${CAMERA_CHECK_TIMEOUT_SECONDS:-8}"
TMP_DIR="${TMPDIR:-/tmp}/webrtc-camera-check"
OUTPUT_FILE="$TMP_DIR/frame.jpg"
LOG_FILE="$TMP_DIR/ffmpeg.log"
DEVICE_LIST_FILE="$TMP_DIR/devices.log"

if [[ "${1:-}" == "--list" ]]; then
  exec ffmpeg -hide_banner -f "$INPUT_FORMAT" -list_devices true -i ""
fi

list_video_devices() {
  ffmpeg -hide_banner -f "$INPUT_FORMAT" -list_devices true -i "" >"$DEVICE_LIST_FILE" 2>&1 || true
  awk '
    /AVFoundation video devices:/ { in_video=1; next }
    /AVFoundation audio devices:/ { in_video=0 }
    in_video && match($0, /\[[0-9]+\] /) {
      line=$0
      sub(/^.*\[/, "", line)
      split(line, parts, "] ")
      printf "%s|%s\n", parts[1], parts[2]
    }
  ' "$DEVICE_LIST_FILE"
}

resolve_input_spec() {
  local configured="$1"
  if [[ "$configured" == camera:* ]]; then
    configured="${configured#camera:}"
  fi

  if [[ -z "$configured" || "$configured" == "default" ]]; then
    configured="$DEFAULT_CAMERA_SOURCE"
  fi

  printf '%s' "$configured"
}

cleanup_process() {
  local pid="$1"

  if [[ -z "$pid" ]] || ! kill -0 "$pid" 2>/dev/null; then
    return 0
  fi

  kill "$pid" 2>/dev/null || true
  sleep 1

  if kill -0 "$pid" 2>/dev/null; then
    kill -9 "$pid" 2>/dev/null || true
  fi
}

run_opencv_authorization_probe() {
  if ! command -v python3 >/dev/null 2>&1; then
    return 0
  fi

  python3 -c "import cv2; cap=cv2.VideoCapture(0, cv2.CAP_AVFOUNDATION); print('opened', cap.isOpened()); ok, frame = cap.read(); print('read', ok, None if frame is None else frame.shape); cap.release()" 2>&1 || true
}

is_codex_integrated_shell() {
  local pid="${PPID:-}"
  local depth=0

  while [[ -n "$pid" && "$pid" != "0" && "$depth" -lt 6 ]]; do
    local command
    local parent

    command="$(ps -p "$pid" -o command= 2>/dev/null | sed 's/^[[:space:]]*//')"
    if [[ "$command" == *"/Applications/Codex.app/Contents/Resources/codex app-server"* ]] || \
       [[ "$command" == *"/Applications/Codex.app/Contents/MacOS/Codex"* ]]; then
      return 0
    fi

    parent="$(ps -p "$pid" -o ppid= 2>/dev/null | tr -d '[:space:]')"
    [[ -z "$parent" || "$parent" == "$pid" ]] && break
    pid="$parent"
    depth=$((depth + 1))
  done

  return 1
}

run_check() {
  local camera_source_value="$1"
  local video_size="${2:-${WIDTH}x${HEIGHT}}"

  mkdir -p "$TMP_DIR"
  rm -f "$OUTPUT_FILE" "$LOG_FILE"

  CMD=(
    ffmpeg
    -hide_banner
    -loglevel
    info
    -f
    "$INPUT_FORMAT"
    -pixel_format
    "$PIXEL_FORMAT"
    -framerate
    "$FPS"
    -video_size
    "$video_size"
    -i
    "$camera_source_value"
    -frames:v
    1
    -y
    "$OUTPUT_FILE"
  )

  echo "camera source check"
  echo "  input format : $INPUT_FORMAT"
  echo "  camera source: $camera_source_value"
  echo "  pixel format : $PIXEL_FORMAT"
  echo "  framerate    : $FPS"
  echo "  video size   : $video_size"
  echo "  timeout      : ${TIMEOUT_SECONDS}s"
  echo "  command      : ${CMD[*]}"

  "${CMD[@]}" >"$LOG_FILE" 2>&1 &
  FFMPEG_PID=$!

  trap 'cleanup_process "$FFMPEG_PID"' EXIT

  for ((i=1; i<=TIMEOUT_SECONDS; i++)); do
    if [[ -s "$OUTPUT_FILE" ]]; then
      wait "$FFMPEG_PID" 2>/dev/null || true
      trap - EXIT
      rm -f "$OUTPUT_FILE"
      echo "camera source check passed"
      return 0
    fi

    if ! kill -0 "$FFMPEG_PID" 2>/dev/null; then
      break
    fi

    sleep 1
  done

  cleanup_process "$FFMPEG_PID"
  wait "$FFMPEG_PID" 2>/dev/null || true
  trap - EXIT

  echo "camera source check failed" >&2
  if [[ -f "$LOG_FILE" ]]; then
    echo "--- ffmpeg log ---" >&2
    tail -n 80 "$LOG_FILE" >&2 || true
  fi

  if [[ "$INPUT_FORMAT" == "avfoundation" ]]; then
    opencv_probe_output="$(run_opencv_authorization_probe)"
    if [[ -n "$opencv_probe_output" ]]; then
      echo "--- opencv probe ---" >&2
      printf '%s\n' "$opencv_probe_output" >&2
    fi

    if [[ "$opencv_probe_output" == *"not authorized to capture video"* ]]; then
      echo "hint: the shell app running this script is not authorized for Camera access. Codex or another desktop app having camera access does not grant that permission to this shell." >&2
      if is_codex_integrated_shell; then
        echo "hint: this check is running inside the Codex integrated terminal. Camera capture should be run from macOS Terminal or iTerm instead." >&2
      fi
      echo "hint: run 'bash scripts/reset-camera-permission.sh', fully quit your terminal app, then reopen it and rerun this check." >&2
      return 1
    fi
  fi

  echo "hint: check macOS camera permission and whether another process is occupying $camera_source_value" >&2
  return 1
}

extract_supported_video_size() {
  if [[ ! -f "$LOG_FILE" ]]; then
    return 1
  fi

  awk '
    /Supported modes:/ { in_modes=1; next }
    in_modes && match($0, /[0-9]+x[0-9]+@/) {
      value=substr($0, RSTART, RLENGTH - 1)
      print value
      exit
    }
    in_modes && $0 !~ /^[[:space:]]/ { exit }
  ' "$LOG_FILE"
}

if [[ "${1:-}" == "--probe" ]]; then
  echo "probing available camera sources..."
  while IFS='|' read -r index name; do
    [[ -z "$index" || -z "$name" ]] && continue
    if [[ "$name" == Capture\ screen* ]]; then
      continue
    fi

    candidate="${index}:none"
    echo
    echo ">>> trying [$index] $name"
    if run_check "$candidate"; then
      echo
      echo "usable camera source found: $candidate"
      exit 0
    fi

    supported_size="$(extract_supported_video_size || true)"
    if [[ -n "${supported_size:-}" && "$supported_size" != "${WIDTH}x${HEIGHT}" ]]; then
      echo
      echo ">>> retrying [$index] $name with supported size $supported_size"
      if run_check "$candidate" "$supported_size"; then
        echo
        echo "usable camera source found: $candidate"
        echo "recommended CAMERA_WIDTH=${supported_size%x*}"
        echo "recommended CAMERA_HEIGHT=${supported_size#*x}"
        exit 0
      fi
    fi
  done < <(list_video_devices)

  echo
  echo "no usable camera source found" >&2
  if [[ -f "$DEVICE_LIST_FILE" ]]; then
    echo "--- detected devices ---" >&2
    cat "$DEVICE_LIST_FILE" >&2
  fi
  exit 1
fi

CAMERA_SOURCE_VALUE="$(resolve_input_spec "$INPUT_SPEC")"
run_check "$CAMERA_SOURCE_VALUE"
