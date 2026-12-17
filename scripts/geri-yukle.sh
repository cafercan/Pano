#!/bin/bash
# Brings back apps removed with kaldir.sh.
#   bash scripts/geri-yukle.sh                  every app in scripts/huawei-y5-2019.txt
#   bash scripts/geri-yukle.sh com.android.chrome
set -uo pipefail
cd "$(dirname "$0")"
pkgs=("$@")
[ ${#pkgs[@]} -eq 0 ] && mapfile -t pkgs < <(grep -v '^\s*#' huawei-y5-2019.txt | grep -v '^\s*$')
for p in "${pkgs[@]}"; do printf '%-50s ' "$p"; adb shell cmd package install-existing --user 0 "$p" </dev/null; done
