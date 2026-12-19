# Remote Relay and Channels

Two small apps for a Google TV streaming stick (tested on a Chromecast with Google TV):

- **Remote Relay** (`io.github.malfallah.oneremote.relay`): the stick's remote controls the TV, through ADB on your
  local network. Also: the Live TV tile, power follow, prayer alerts, and a health report for the stick's Home screen.
- **Channels** (`io.github.malfallah.oneremote.channels`): the TV's favourite channels as a folder.

[How it works](../docs/how-it-works.md) explains the design. The options are build settings in
`../config/relay.properties`, written by `setup.sh` from `setup.conf`:

| Property | Default | Meaning |
|---|---|---|
| `tvHost` | empty (found on the network) | The TV's address |
| `stickInput` | empty | The TV input the stick is plugged into |
| `liveTvPackage` | `com.tcl.tv` | The TV's Live TV app |
| `liveTvButton` | `true` | Netflix button opens Live TV |
| `powerFollow` | `true` | The stick sleeps and wakes with the TV |
| `prayerAlerts` | `false` | Prayer alerts |
| `prayerAlertTimes` | `fajr,dhuhr,maghrib` | Which prayers alert |

Build by hand: `./gradlew :app:assembleRelease :channels:assembleRelease` (JDK 17 to 21, Android SDK platform 34).
The relay's TV side (the Injector and the channel reader) runs on the TV from the same APK, so the build is not
shrunk.
