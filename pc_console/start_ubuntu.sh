#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$SCRIPT_DIR"

if ! command -v python3 >/dev/null 2>&1; then
  echo "[ERROR] python3 not found. Install Python 3.8+ (e.g. sudo apt install python3)." >&2
  exit 1
fi

python3 -c 'import sys; assert sys.version_info >= (3, 8), "Python 3.8+ required"'

# Check dialout permissions only when user explicitly passes --mode serial
for arg in "$@"; do
  if [[ "$arg" == "serial" ]]; then
    if ! id -nG "$USER" 2>/dev/null | tr ' ' '\n' | grep -qx "dialout"; then
      echo "[WARN] User '$USER' is not in 'dialout' group. Serial access may require:" >&2
      echo "       sudo usermod -aG dialout $USER && newgrp dialout" >&2
    fi
    break
  fi
done

# Ubuntu NUC default: listen on 0.0.0.0:8765, headless (--no-browser), POSIX PTY enabled.
# Any arguments passed to this script append/override the defaults below.
exec python3 -m mc02_console \
  --host 0.0.0.0 \
  --port 8765 \
  --no-browser \
  --enable-pty \
  "$@"
