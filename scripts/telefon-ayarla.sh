#!/bin/bash
# Makes the connected phone a dashboard: Pano as home app, screen on while charging,
# no swipe lock screen, no battery optimisation for Pano. Run after installing the APK.
set -euo pipefail
adb shell cmd package set-home-activity com.cafercan.pano/.MainActivity
adb shell settings put global stay_on_while_plugged_in 7
adb shell locksettings set-disabled true
adb shell dumpsys deviceidle whitelist +com.cafercan.pano
