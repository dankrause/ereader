#!/bin/bash
# Removes our status bar app from the NOOK, switches the stock one back on and restarts.
# The stock one goes on first: without either bar, the boot logo never goes away.
result=$(adb shell "su -c 'pm enable com.nook.partner/.statusbar.StatusBarService && mount -o remount,rw /system && rm -f /system/priv-app/NookBar.apk && sync && echo REMOVED; mount -o remount,ro /system'"); echo "$result"
[[ $result == *REMOVED* ]] || { echo "Not removed, not restarting."; exit 1; }
adb reboot
