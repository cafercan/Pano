#!/bin/bash
# Removes preinstalled apps for the current user (no root). Reversible with geri-yukle.sh.
#   bash scripts/kaldir.sh [list file]     default: scripts/huawei-y5-2019.txt
set -euo pipefail
cd "$(dirname "$0")"
list="${1:-huawei-y5-2019.txt}"
adb shell pm list packages | sed 's/^package://' | sort > "paketler-$(date +%Y%m%d-%H%M%S).txt"
grep -v '^\s*#' "$list" | grep -v '^\s*$' | while read -r p; do
  printf '%-50s ' "$p"; adb shell pm uninstall -k --user 0 "$p" </dev/null || true
done
