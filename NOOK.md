# About the Nook

What we measured or found out on the device in December 2026. We know of no other record of it.

## The device

NOOK GlowLight Plus 6" (2015), Android 4.4.2, 512 MB of memory, 1 GHz single core, 1072 × 1448 at 300 pixels per inch. No page buttons, only power and the Nook button. The firmware gets no more updates.

## E-ink display

- Barnes & Noble added a hidden `View.invalidate(int mode)`, which works by reflection. The mode shows up in `logcat -s imx6.gralloc` as `updatemode`.
- Modes we use: 1 fast (DU, black and white only), 2 quality (GC16), 5 automatic, 98 full flash. Flags add 32 for a full update and 64 to wait.
- The panel lies on its side: its left and right are our top and bottom.
- An update covers exactly the changed view. Everything changed in one frame becomes one rectangle around all of it.
- A full update always covers the whole panel, whatever view asks for it.
- The fast mode leaves complete ghosts of overlapping shapes. The quality mode is only slightly better than automatic.
- Black changing to a mid or dark gray ghosts the most. A blank step before the new page helps the most.

## Power and Wi-Fi

- Two nights unplugged. Launcher 0.28: 100% to 99% in 14 h 15 min, awake for 1.6 minutes in all. Launcher 0.57 with bar 0.7: still 100% after 10 h 21 min, awake for 1.7 minutes. No timed wake was ours in either; they were the stock reader’s.
- The Nook doesn’t suspend while USB is connected.
- Without a high-performance Wi-Fi lock, 20 to 55% of pings to the router were lost and the rest took 1.6 to 5.6 s. With it, none were lost and most took 5 to 20 ms. The launcher holds it until 30 s after the last request.
- Wi-Fi also drops when nobody uses the launcher, usually for 2 to 18 s. The cause is probably between the Nook’s radio and the router; not proven.
- Android 4.4 shares no cipher with Project Gutenberg, so the launcher brings its own TLS (Conscrypt) and root certificates.
- IPv6 connections timed out here, so IPv4 is tried first.

## System settings and stock apps

| What | Finding |
| --- | --- |
| `screen_brightness` | Controls the light; 0 turns it off. There is no color temperature |
| `front_light_switch`, `screen_refresh_frequency` | Do nothing |
| Lock screen picture | Is the system wallpaper. The broadcast `com.nook.partner.action.SCREEN_SAVER_FROM_SDCARD` sets it |
| Storage over USB | Classic mass storage: Android loses the storage while a computer uses it |
| Window animation | `tools/install-bar.sh` sets the scale to 0; otherwise the bar slides in with about ten updates |
| Holding the Nook button | Opens an activity for ASSIST. Ours has the higher priority that only system apps may have |
| `com.nook.partner` | Runs the keyboard, the sleep screen and the stock status bar. Stopping it makes it crash over and over until a restart |

## The stock reader

- The app is `bn.ereader`. Since version 0.57 the launcher neither opens it nor reads its data.
- Its app file has to stay on the Nook, because 7 of our fonts are read from it.

* `devicemanager.db` and `profile_info.db`, among its databases, hold account details. Never copy or share them.
