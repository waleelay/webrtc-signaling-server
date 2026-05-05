#!/usr/bin/env bash

set -euo pipefail

COMMON_BUNDLE_IDS=(
  "com.openai.codex"
  "com.openai.codex.helper"
  "com.apple.Terminal"
  "com.googlecode.iterm2"
  "com.microsoft.VSCode"
)

declare -a TARGETS=()

add_target() {
  local value="$1"
  [[ -z "$value" ]] && return 0

  for existing in "${TARGETS[@]:-}"; do
    if [[ "$existing" == "$value" ]]; then
      return 0
    fi
  done

  TARGETS+=("$value")
}

detect_frontmost_bundle_id() {
  if ! command -v osascript >/dev/null 2>&1; then
    return 0
  fi

  osascript -e 'tell application "System Events" to get bundle identifier of first application process whose frontmost is true' 2>/dev/null || true
}

detect_terminal_bundle_id() {
  case "${TERM_PROGRAM:-}" in
    Apple_Terminal)
      printf '%s\n' "com.apple.Terminal"
      ;;
    iTerm.app)
      printf '%s\n' "com.googlecode.iterm2"
      ;;
    vscode)
      printf '%s\n' "com.microsoft.VSCode"
      ;;
  esac
}

print_usage() {
  cat <<'EOF'
Usage:
  bash scripts/reset-camera-permission.sh
  bash scripts/reset-camera-permission.sh com.apple.Terminal
  bash scripts/reset-camera-permission.sh com.googlecode.iterm2

What it does:
  - resets macOS Camera permission for the current/frontmost terminal app when possible
  - also resets common terminal bundle ids as a fallback

What to do after it finishes:
  1. Fully quit the terminal app you use to run this project
  2. Re-open that terminal app
  3. Run: bash scripts/check-camera-source.sh
  4. When macOS asks for Camera access, click Allow
EOF
}

if [[ "${1:-}" == "--help" || "${1:-}" == "-h" ]]; then
  print_usage
  exit 0
fi

FRONTMOST_BUNDLE_ID="$(detect_frontmost_bundle_id)"
TERM_PROGRAM_BUNDLE_ID="$(detect_terminal_bundle_id)"

for arg in "$@"; do
  add_target "$arg"
done

add_target "$FRONTMOST_BUNDLE_ID"
add_target "$TERM_PROGRAM_BUNDLE_ID"

for bundle_id in "${COMMON_BUNDLE_IDS[@]}"; do
  add_target "$bundle_id"
done

if [[ "${#TARGETS[@]}" -eq 0 ]]; then
  echo "No bundle ids detected." >&2
  print_usage >&2
  exit 1
fi

echo "Detected shell context:"
echo "  TERM_PROGRAM         : ${TERM_PROGRAM:-<empty>}"
echo "  frontmost bundle id  : ${FRONTMOST_BUNDLE_ID:-<unknown>}"
echo "  TERM_PROGRAM bundle  : ${TERM_PROGRAM_BUNDLE_ID:-<unknown>}"
echo

echo "Resetting Camera permission for:"
for bundle_id in "${TARGETS[@]}"; do
  echo "  - $bundle_id"
done

for bundle_id in "${TARGETS[@]}"; do
  tccutil reset Camera "$bundle_id" || true
done

echo
echo "Camera permission reset finished."
echo "Next:"
echo "  1. Fully quit the terminal app you are using"
echo "  2. Re-open it"
echo "  3. Run: bash scripts/check-camera-source.sh"
echo "  4. Click Allow if macOS shows the Camera prompt"
