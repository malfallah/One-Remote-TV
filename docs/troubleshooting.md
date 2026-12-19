# Troubleshooting

First, restart the stick (unplug it for 10 seconds). Most problems fix themselves within a minute of booting. If not,
find the symptom below. To see what the relay is doing:

```bash
adb -s <stick ip>:5555 shell logcat -d -s KeyRelay | tail -30
```

## The remote stopped controlling the TV

When something needs you, the stick's Home shows a red "TV link needs you" pill and a card with the reason.

| Sign | Cause | Fix |
|---|---|---|
| `TV stopped answering` every minute in the log, volume dead or late | The stick's Wi-Fi is dozing, or the network is weak | Update to the latest release (it keeps the Wi-Fi awake). Keep both devices on the same router; the stick on 5 GHz if you can choose. |
| `session with ... ended: SocketTimeoutException`, the TV is on | The TV moved to another address | Reserve its address in your router. The relay looks for it by itself within 10 minutes. |
| Card: "TV refuses the remote link" | The TV dropped its approval of the stick | On the TV, accept "Allow debugging?" with **Always allow**. |
| Card: "Approval needed on the stick" | The stick dropped its approval of the relay | Pair the computer again (Wireless debugging, Pair device), `adb tcpip 5555`, then accept the prompt on the stick with **Always allow**. |
| Card: "Volume buttons can't be read" | The stick's port 5555 is closed | Restart the stick. If it stays, switch Wireless debugging on by hand once. |
| Card: "Remote Relay is off" | The relay's accessibility service is off | Settings, System, Accessibility, Remote Relay: on. |
| No pill at all | The relay isn't installed, or the stick's Home screen was built without it | Run `./setup.sh` with `ONE_REMOTE=yes`. |

Approvals expire after 7 days unused. The relay renews its own daily; a device that was off for more than a week may
ask again. To stop the expiry (less secure): `adb shell settings put global adb_allowed_connection_time 0` on each.

## Volume

- **Volume rises by itself or jumps to 100.** Fixed in 1.0: the TV's volume is the only volume, and reconnecting never
  changes it. Update.
- **Volume does nothing on the stick's input.** The stick sends sound at fixed full volume; the relay sends volume to
  the TV. Check the pill is green.

## Home screen

- **Google TV's own Home shows after an update.** Press Home once more; the launcher's Home button helper takes over
  again. Opening the launcher once from the apps list also works.
- **The TV's Home doesn't switch to the stick at power-on.** `STICK_INPUT` is missing or wrong; run `./setup.sh
  --detect` again.
- **No weather.** The Weather app must be installed on the same device and have a city. On TCL, `setup.sh` allows it
  to start (`APP_AUTO_START`); after a factory reset run `./setup.sh` again.

## Prayer times

- **Card: "Prayer times not updated today".** Al Manar couldn't be read (internet down, or the page changed).
  The last good day stays on screen. If it lasts, switch to `PRAYER_SOURCE=calculated`, and open an issue with the
  date.
- **Calculated times a few minutes off your mosque's.** Try another `PRAYER_METHOD`; local authorities adjust their
  times. Adjust the Hijri date with `HIJRI_OFFSET`.
- **No alert.** Alerts need the TV on and `PRAYER_ALERTS=yes`. Test with `./setup.sh --test-alert prepare`.

## Channels folder empty

Mark channels as favourites in the TV's own Live TV channel list (TCL: OK in Live TV, then the favourite mark), then
open the folder again. Only TCL TVs are supported.

## Installing

- **The TV restarts its system during an install** (TCL). Wait 30 seconds and run `./setup.sh` again; the install
  went through.
- **"signed differently"**: the launcher on the device was built on another computer. Build everything on one
  computer (or uninstall that launcher first, which needs Clean Your TV's restore steps).
- **`Unsupported class file major version`**: Gradle needs JDK 17 to 21. Point `JAVA_HOME` at Android Studio's `jbr`.
