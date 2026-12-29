#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$SCRIPT_DIR"

if ! command -v python3 >/dev/null 2>&1; then
  echo "[ERROR] python3 not found. Install Python 3.8+ (e.g. sudo apt install python3)." >&2
  exit 1
fi

python3 -c 'import sys; assert sys.version_info >= (3, 8), "Python 3.8+ required"'

# Optional Ubuntu NetworkManager hardening flags (aligned with MC02-Infantry tools/nuc_connect_pico_wifi.sh):
#   --configure-pico-wifi <CON_NAME> [--pico-wifi-iface <IFACE>]
CONFIG_PICO_CON=""
PICO_WIFI_IFACE=""
PASS_ARGS=()

while [[ $# -gt 0 ]]; do
  case "$1" in
    --configure-pico-wifi)
      if [[ $# -lt 2 || -z "${2:-}" ]]; then
        echo "[ERROR] --configure-pico-wifi requires <CON_NAME> (e.g. MC02-RL-XXXX)" >&2
        exit 2
      fi
      CONFIG_PICO_CON="$2"
      shift 2
      ;;
    --pico-wifi-iface)
      if [[ $# -lt 2 || -z "${2:-}" ]]; then
        echo "[ERROR] --pico-wifi-iface requires <IFACE> (e.g. wlp0s20f3)" >&2
        exit 2
      fi
      PICO_WIFI_IFACE="$2"
      shift 2
      ;;
    *)
      PASS_ARGS+=("$1")
      shift
      ;;
  esac
done

apply_pico_wifi_fix() {
  local con_name="$1"
  local iface="$2"
  if ! command -v nmcli >/dev/null 2>&1; then
    echo "[ERROR] nmcli not found; install network-manager to configure '$con_name'." >&2
    exit 1
  fi
  if [[ -z "$iface" ]]; then
    iface="$(nmcli -t -f DEVICE,TYPE dev status 2>/dev/null | awk -F: '$2=="wifi"{print $1; exit}')"
  fi
  if [[ -z "$iface" ]]; then
    echo "[ERROR] No Wi-Fi device detected. Pass --pico-wifi-iface <IFACE> explicitly." >&2
    exit 1
  fi
  echo "[WIFI] Applying Pico SoftAP stability profile to '$con_name' on '$iface'..."
  nmcli con modify "$con_name" \
    connection.interface-name "$iface" \
    connection.autoconnect-priority 100 \
    802-11-wireless.powersave 2 \
    ipv4.never-default yes \
    ipv6.method ignore
  nmcli con up "$con_name" >/dev/null 2>&1 || true
  echo "[WIFI] Done (powersave=2, ipv4.never-default=yes, ipv6.method=ignore, priority=100)."
}

check_pico_wifi_hint() {
  command -v nmcli >/dev/null 2>&1 || return 0
  local active_con
  active_con="$(nmcli -t -f NAME,TYPE con show --active 2>/dev/null | awk -F: '$2=="802-11-wireless" && $1 ~ /^MC02-RL-/{print $1; exit}')"
  [[ -n "$active_con" ]] || return 0
  local ps nd iface
  ps="$(nmcli -g 802-11-wireless.powersave con show "$active_con" 2>/dev/null || echo "")"
  nd="$(nmcli -g ipv4.never-default con show "$active_con" 2>/dev/null || echo "")"
  iface="$(nmcli -g connection.interface-name con show "$active_con" 2>/dev/null || echo "")"
  if [[ -z "$iface" ]]; then
    iface="$(nmcli -t -f DEVICE,TYPE dev status 2>/dev/null | awk -F: '$2=="wifi"{print $1; exit}')"
  fi
  if [[ "$ps" != "2" || "$nd" != "yes" ]]; then
    echo "[TIP] Detected active Pico SoftAP Wi-Fi '$active_con' without NUC stability hardening." >&2
    echo "      Run once to disable power-save drops and keep your primary default route:" >&2
    echo "      ./start_ubuntu.sh --configure-pico-wifi \"$active_con\"${iface:+ --pico-wifi-iface \"$iface\"}" >&2
  fi
}

if [[ -n "$CONFIG_PICO_CON" ]]; then
  apply_pico_wifi_fix "$CONFIG_PICO_CON" "$PICO_WIFI_IFACE"
else
  check_pico_wifi_hint
fi

# Check dialout permissions only when user explicitly passes --mode serial
for arg in "${PASS_ARGS[@]}"; do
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
  "${PASS_ARGS[@]}"
