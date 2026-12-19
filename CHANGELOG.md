# Changelog

## 1.0.0 (2026-12-19)

First public release.

- One remote: the stick's remote controls the TV over ADB (navigation, volume and mute on every input, Input, Home,
  Netflix to Live TV), with a Live TV tile and a Channels folder.
- Power follow: the stick sleeps and wakes with the TV.
- TV and stick Home screens on Clean Your TV's launcher: big welcome, weather corner, status pill, prayer line, Hijri
  date, weather drawn over the wallpaper, day-and-night desert scene.
- Weather app: week forecast as pictures with moving weather; prayer times from Al Manar or calculated on the device
  for any city (Jafari, Tehran, MWL, ISNA, Egypt, Makkah, Karachi), with the Hijri date.
- Prayer alerts with your own adhan (`ADHAN_FILE`), shown on whatever is on screen.
- Reliability: keeps the stick's Wi-Fi awake while the TV is on, reopens ADB after a restart, renews approvals daily,
  releases stuck keys, self-check with plain-language messages.
- `setup.sh`: choose features in `setup.conf`, build and install in one step.
