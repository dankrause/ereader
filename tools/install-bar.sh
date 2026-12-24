#!/bin/bash
# Installs our status bar as a system app on the NOOK (over USB, needs root), switches the stock one off and restarts.
# Undo with tools/remove-bar.sh. No stock file is changed.
set -e
cd "$(dirname "$0")/.."
adb push bar/build/outputs/apk/release/bar-release.apk /data/local/tmp/NookBar.apk
cat > /tmp/nookbar-install.$$ <<'S'
set -e
mount -o remount,rw /system
cp /data/local/tmp/NookBar.apk /system/priv-app/NookBar.apk.new
chmod 644 /system/priv-app/NookBar.apk.new
mv /system/priv-app/NookBar.apk.new /system/priv-app/NookBar.apk
sync
mount -o remount,ro /system || true
rm /data/local/tmp/NookBar.apk
# Android slides the bar in and out and animates switching apps, which is ten small e-ink updates instead of one.
# Read at the next start.
settings put global window_animation_scale 0
settings put global transition_animation_scale 0
pm disable com.nook.partner/.statusbar.StatusBarService
echo INSTALLED
S
adb push /tmp/nookbar-install.$$ /data/local/tmp/nookbar-install.sh; rm /tmp/nookbar-install.$$
result=$(adb shell "su -c 'sh /data/local/tmp/nookbar-install.sh'; rm /data/local/tmp/nookbar-install.sh"); echo "$result"
[[ $result == *INSTALLED* ]] || { echo "Not installed, not restarting."; exit 1; }
adb reboot
