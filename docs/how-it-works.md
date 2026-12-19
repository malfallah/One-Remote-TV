# How it works

Four small Android apps, each optional:

```
 Streaming stick (Google TV)                                   TV (Android TV)
 ┌───────────────────────────────────┐   ADB over your network   ┌──────────────────────────────────┐
 │ Remote Relay (accessibility)      │ ────────────────────────▶ │ Injector (shell process)         │
 │  - reads the remote's buttons     │   keys, channel numbers   │  - presses keys on the TV        │
 │  - volume via the stick's own ADB │ ◀──────────────────────── │  - reports input + screen, 1/s   │
 │  - power follow, prayer alerts    │   input, screen state     │                                  │
 │ Channels folder                   │                           │ Launcher (Home)  Weather app     │
 │ Launcher (Home)   Weather app     │                           │  - prayer alert card over TV     │
 └───────────────────────────────────┘                           └──────────────────────────────────┘
```

## Remote Relay

- **Getting the buttons.** The stick's remote talks Bluetooth to the stick only. The relay is an accessibility
  service with key filtering, so it sees arrows, OK, Back, Home, Input, Play/Pause, channels and Mute before Google
  TV does. Volume Up/Down never reach an accessibility service on Google TV (its window manager handles them first),
  so the relay reads them from the remote's input device with `getevent`, over the stick's own ADB on 127.0.0.1:5555.
- **Pressing them on the TV.** The relay opens an ADB session to the TV (the TV approves the stick once) and starts
  the Injector there: a class from the same APK, run with `app_process` as the shell user, which may inject key
  events. It prints the TV's state every second: whether the stick's input is in front (`s 1`/`s 0`) and whether the
  screen is on (`p 1`/`p 0`).
- **Which device gets a key.** While the TV shows anything but the stick, navigation keys go to the TV. Volume and
  Mute always go to the TV: a Google TV stick sends its sound over HDMI at fixed full volume, so the TV's volume is
  the only one. Home always opens the stick's Home (and switches the TV back to it). Input runs the launcher's input
  cycle on the TV.
- **After a restart of the stick.** Google TV closes ADB port 5555 and switches Wireless debugging off at every
  restart. With `WRITE_SECURE_SETTINGS` (granted once by `setup.sh`) the relay switches Wireless debugging on again,
  connects to it over TLS with its own approved key (libadb-android), and asks for port 5555, as `adb tcpip 5555`
  does.
- **Keeping the link fast.** A Google TV stick's Wi-Fi dozes when it has nothing to send and then takes incoming data
  only every few seconds; Wi-Fi locks are ignored. While the TV is on, the relay sends a few bytes to the TV five
  times a second, holds a partial wake lock, and keeps the stick awake while the TV shows something else (keys passed
  to the TV don't count as use, so the stick would otherwise sleep after its timer).
- **Approvals.** Android drops an ADB approval after 7 days unused, so the relay reconnects to both devices once a
  day. A held key is released on the TV by itself after 6 s (volume) or 10 s if its release is ever lost.
- **Health.** `content://io.github.malfallah.oneremote.relay.status/status` reports the link and a self-check (approval
  lost, TV refusing the link, volume reader down, Home helper off, storage low, prayer times not updated). The stick's
  launcher shows it as a green, grey or red pill, red only after a problem has lasted a minute.

## Channels folder

The relay reads the TV's favourite channels with TCL's own TV library (`/product/framework/com.tcl.tvmanager.jar`) in
a separate short process on the TV, once a day or when the folder opens. OK opens Live TV, then types the channel
number. Names you give the tiles stay on the stick.

## Launcher

The Clean Your TV launcher plus: the big welcome block (TV), the weather corner and the status pill (stick), the Hijri
date and prayer line, weather drawn over the wallpaper (rain, drizzle, clouds, fog, snow, thunder), the day-and-night
wallpaper, the input cycle, and the prayer alert card over any app (`SYSTEM_ALERT_WINDOW`). The launcher itself never
goes online: it reads the Weather app's providers.

## Weather app

The Clean Your TV Weather add-on plus: a default city, a week forecast as pictures with moving weather, the
`NowProvider` (the weather now, for the launchers) and the `PrayerProvider`. With `PRAYER_SOURCE=almanar` it reads Al
Manar's page once a day, and only accepts it when all eight times are there and in order and the page's day is today;
otherwise it keeps the last good day. With `calculated` it computes the day's times on the device (`PrayerCalc`: the
sun's position, then the times it reaches each method's angles) and the Hijri date from Android's Umm al-Qura
calendar.

## Prayer alerts

The relay checks every 20 seconds. Ten minutes before a chosen prayer it shows a "get ready" card with a chime, and
at the time a card with your adhan (`ADHAN_FILE`; the chime without one); the card stays while it plays. It shows on the stick when the TV shows the
stick, otherwise on the TV through its launcher (`market://launch?id=com.gathin.tvhome&action=prayer&...`, accepted
only from the shell). Nothing plays while the TV is off.

## Security

- ADB stays open on both devices on your local network (port 5555). Only computers and devices you approve with
  "Always allow" can use it. Don't approve prompts you didn't expect, and keep your Wi-Fi private.
- The relay's controls (switch channel, test alert) are protected by a signature permission: only apps signed with the
  same key, and an adb shell, can use them.
- Nothing is sent anywhere except the weather (Open-Meteo) and the prayer times (Al Manar), read by the Weather app.
