#!/usr/bin/env bash
set -euo pipefail

# Side-by-side laptop + phone Bluetooth HID live diagnostic runner.
# Usage:
#   ./scripts/diagnose_bt_hid.sh [LAPTOP_BT_MAC] [PHONE_BT_MAC]
# Example:
#   ./scripts/diagnose_bt_hid.sh D0:39:57:BB:28:5A B0:A1:87:35:4F:E4

LAPTOP_MAC="${1:-$(bluetoothctl list | awk '/Controller/ {print $2; exit}')}"
PHONE_MAC="${2:-$(bluetoothctl devices | awk '/realme|Phone|Android|Pixel|Samsung/ {print $2; exit}')}"
LOG_FILE="/tmp/bluekey_bt_diag_$(date +%Y%m%d_%H%M%S).log"

echo "=== Bluekey Dual Laptop+Phone Bluetooth Diagnostic ==="
echo "Laptop BT MAC : ${LAPTOP_MAC:-<unknown>}"
echo "Phone BT MAC  : ${PHONE_MAC:-<unknown>}"
echo "Log file      : $LOG_FILE"
echo

if [[ -z "${LAPTOP_MAC:-}" ]]; then
  echo "ERROR: Could not detect laptop Bluetooth controller MAC."
  exit 1
fi

if ! adb get-state >/dev/null 2>&1; then
  echo "ERROR: No ADB device attached. Connect phone via USB or wireless ADB first."
  exit 1
fi

echo "--- Pre-test Laptop Connected Devices ---" | tee -a "$LOG_FILE"
bluetoothctl devices Connected | tee -a "$LOG_FILE" || true

echo "--- Pre-test USB BT Power / Autosuspend ---" | tee -a "$LOG_FILE"
if [[ -r /sys/module/btusb/parameters/enable_autosuspend ]]; then
  echo "btusb.enable_autosuspend=$(cat /sys/module/btusb/parameters/enable_autosuspend)" | tee -a "$LOG_FILE"
fi
grep -l 0bda /sys/bus/usb/devices/*/idVendor 2>/dev/null | while read -r f; do
  d="$(dirname "$f")"
  echo "Realtek USB BT $d idProduct=$(cat "$d/idProduct") power/control=$(cat "$d/power/control")" | tee -a "$LOG_FILE"
done || true

if [[ -n "${PHONE_MAC:-}" ]]; then
  echo "--- Pre-test Laptop Info for Phone ($PHONE_MAC) ---" | tee -a "$LOG_FILE"
  bluetoothctl info "$PHONE_MAC" | grep -E "Name:|Paired:|Bonded:|Trusted:|Connected:|Human Interface" | tee -a "$LOG_FILE" || true
fi

PIDS=()
cleanup() {
  for p in "${PIDS[@]:-}"; do
    kill "$p" 2>/dev/null || true
  done
}
trap cleanup EXIT

adb logcat -c || true

# 1. Laptop BlueZ service logs
(journalctl -u bluetooth -f -n 0 2>&1 | sed -u 's/^/[BLUEZ]  /') | tee -a "$LOG_FILE" &
PIDS+=($!)

# 2. Laptop kernel Bluetooth/USB/HID logs
(journalctl -k -f -n 0 2>&1 | grep --line-buffered -iE 'blue|hci|btusb|rtl|hid|uhid|input' | sed -u 's/^/[KERNEL] /') | tee -a "$LOG_FILE" &
PIDS+=($!)

# 3. Laptop BlueZ D-Bus property changes (tracks disconnects of OTHER peripherals too!)
(dbus-monitor --system "sender='org.bluez'" 2>&1 \
  | grep --line-buffered -E "member=PropertiesChanged|member=InterfacesAdded|member=InterfacesRemoved|Connected|ServicesResolved|Bonded|Paired|dev_" \
  | sed -u 's/^/[DBUS]   /') | tee -a "$LOG_FILE" &
PIDS+=($!)

# 4. Phone Bluekey HID + LiveTest logcat
(adb logcat -v time -s BluekeyHID:* BluekeyLiveTest:* BluetoothHidDevice:* 2>&1 | sed -u 's/^/[PHONE]  /') | tee -a "$LOG_FILE" &
PIDS+=($!)

# 5. Track laptop mouse pointer movement if xdotool is available
if command -v xdotool >/dev/null 2>&1 && [[ -n "${DISPLAY:-}" ]]; then
  echo "[CURSOR] Initial pointer: $(xdotool getmouselocation 2>/dev/null || true)" | tee -a "$LOG_FILE"
fi

echo
echo ">>> Running LiveBluetoothHidDiagnosticTest against $LAPTOP_MAC ..." | tee -a "$LOG_FILE"
adb shell am instrument -w -r \
  -e class io.bluekey.feature.controller.LiveBluetoothHidDiagnosticTest \
  -e hostAddress "$LAPTOP_MAC" \
  io.bluekey.test/androidx.test.runner.AndroidJUnitRunner 2>&1 | tee -a "$LOG_FILE"
INSTR_EXIT=${PIPESTATUS[0]}

sleep 1
echo
echo "--- Post-test Laptop Connected Devices ---" | tee -a "$LOG_FILE"
bluetoothctl devices Connected | tee -a "$LOG_FILE" || true

echo "--- Post-test /proc/bus/input/devices (Bluekey / Mouse / Phone) ---" | tee -a "$LOG_FILE"
grep -E "Name=|Phys=|Handlers=" /proc/bus/input/devices | grep -B1 -A2 -iE "bluekey|realme|MX" | tee -a "$LOG_FILE" || true

if command -v xdotool >/dev/null 2>&1 && [[ -n "${DISPLAY:-}" ]]; then
  echo "[CURSOR] Final pointer:   $(xdotool getmouselocation 2>/dev/null || true)" | tee -a "$LOG_FILE"
fi

echo
echo "--- Diagnostic Summary ---" | tee -a "$LOG_FILE"
if grep -q "Rejected connection from !bonded device" "$LOG_FILE"; then
  echo "WARN: BlueZ rejected HID because phone lacks a valid BR/EDR bond key." | tee -a "$LOG_FILE"
  echo "      Fix: Run 'bluetoothctl remove ${PHONE_MAC:-<PHONE_MAC>}', unpair '${LAPTOP_MAC}' on phone," | tee -a "$LOG_FILE"
  echo "      open Bluekey ('Make Discoverable'), then pair fresh from laptop." | tee -a "$LOG_FILE"
fi
PHONE_PATH_SLUG="dev_${PHONE_MAC//:/_}"
if grep "member=Disconnected" "$LOG_FILE" | grep -qv "$PHONE_PATH_SLUG"; then
  echo "WARN: Another Bluetooth peripheral disconnected during the test! Check [DBUS]/[BLUEZ] lines above." | tee -a "$LOG_FILE"
fi
if grep -qiE "bluekey|Wireless Trackpad" /proc/bus/input/devices; then
  echo "OK:   Bluekey virtual HID input device is mounted in Linux kernel (/proc/bus/input/devices)." | tee -a "$LOG_FILE"
else
  echo "WARN: No Bluekey virtual HID device mounted in /proc/bus/input/devices." | tee -a "$LOG_FILE"
fi
echo "Diagnostic finished (instrumentation exit=$INSTR_EXIT). Full log saved at: $LOG_FILE"
exit "$INSTR_EXIT"
