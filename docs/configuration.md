# Configuration

Everything is chosen in `setup.conf` (copied from [`setup.conf.example`](../setup.conf.example)). Run `./setup.sh`
again after any change: it rebuilds and reinstalls only what you chose.

## Devices

| Setting | What it is |
|---|---|
| `TV_HOST` | The TV's address on your network. |
| `STICK_HOST` | The streaming stick's address. Empty: no stick, and the stick features are skipped. ADB port 5555 is always used. |
| `STICK_INPUT` | The TV input the stick is plugged into. `./setup.sh --detect` lists them. Needed for One remote. |
| `LIVE_TV_PACKAGE` | The TV's Live TV app. TCL: `com.tcl.tv`. |
| `LIVE_TV_LAUNCH` | Optional: what the Live TV tile and button open, as `package=view:uri` (the antenna tuner, for example). `--detect` prints it. |

## Features

Each is `yes` or `no`, independent of the others unless it says "needs".

| Setting | What you get | Needs |
|---|---|---|
| `TV_HOME` | The TV's Home screen: big greeting, clock and date, the weather, and a single Live TV tile; the other apps a press of Down below. | |
| `STICK_HOME` | The stick's Home screen: your apps in a glass dock, today's weather in the corner, and a TV-link pill. | a stick |
| `ONE_REMOTE` | The stick's remote controls the TV (it works through both Home screens, so `TV_HOME` and `STICK_HOME` are installed with it): arrows, OK, Back, Play/Pause and channels while the TV shows anything else; Volume and Mute on every input; Input switches between the stick and the TV's Home; Home always goes to the stick's Home; a Live TV tile on the stick. | a stick |
| `CHANNELS_FOLDER` | A Channels folder on the stick with the TV's favourite channels (marked in the TV's own channel list). OK switches to the channel; hold OK renames a tile. | `ONE_REMOTE`, a TCL TV |
| `POWER_FOLLOW` | The stick sleeps when the TV goes off and wakes when it comes back. | `ONE_REMOTE` |
| `NETFLIX_OPENS_LIVE_TV` | The stick remote's Netflix button opens Live TV instead. | `ONE_REMOTE` |
| `WEATHER` | The Weather app (now, air quality, the week, as pictures with moving rain, clouds, fog, snow or thunder) and the weather on the Home screens. | |
| `WEATHER_CITY`, `WEATHER_LAT`, `WEATHER_LON` | The city shown until another is picked in the app. | `WEATHER` |
| `PRAYER_TIMES` | The Hijri date and the next prayer on the Home screens, amber with a countdown 15 minutes before, highlighted for 15 minutes after. | `WEATHER` |
| `PRAYER_SOURCE` | `almanar`: read daily from Al Manar (**Beirut, Lebanon** times). `calculated`: on the device, offline, for the city's latitude and longitude, anywhere. Calculated times differ from a local authority's by a few minutes (in Beirut, Jafari: Fajr, Sunrise and Dhuhr exact, Maghrib and Isha within 5 minutes of Al Manar). | `PRAYER_TIMES` |
| `PRAYER_METHOD` | For `calculated`: `jafari` (Shia), `tehran`, `mwl`, `isna`, `egypt`, `makkah` or `karachi`. | `PRAYER_TIMES` |
| `HIJRI_OFFSET` | For `calculated`: days to add to the Hijri date (Umm al-Qura) for your local moon sighting. | `PRAYER_TIMES` |
| `PRAYER_ALERTS` | A card and a chime ten minutes before, a card and the adhan at the time, on whatever is on screen; nothing while the TV is off; Back stops it. | `PRAYER_TIMES`, `ONE_REMOTE` |
| `PRAYER_ALERT_TIMES` | Which prayers alert, from `fajr, dhuhr, asr, maghrib, isha`. Default: `fajr,dhuhr,maghrib` (Asr and Isha prayed joined). | `PRAYER_ALERTS` |
| `ADHAN_FILE` | The adhan to play at the time, your own `.mp3` or `.ogg` (none is included; without one the chime plays). Use forward slashes and quotes on Windows: `ADHAN_FILE="C:/Users/you/Music/adhan.mp3"`. Trim any noise at the start first. The card stays as long as the file plays. | `PRAYER_ALERTS` |
| `DESERT_THEME` | A desert scene in 48 frames that follows the real sun over your city, day and night, on both Home screens. | `CLEANYOURTV_DIR` |

## Launcher settings for advanced use

`setup.sh` writes the launcher's choices to `launcher/app/src/release/res/values/one_remote_tv.xml`, which overrides
[`launcher/app/src/main/res/values/config.xml`](../launcher/app/src/main/res/values/config.xml). Every setting there is
explained in place. The ones this project adds, all off by default:

| Setting | Meaning |
|---|---|
| `big_welcome`, `welcome_weather_authority` | The TV's big welcome block and its weather source. |
| `home_weather_authority` | The weather corner of the normal layout (the stick). |
| `prayer_authority` | Hijri date and prayer line. |
| `relay_status_authority` | The TV-link pill and the "needs you" card. |
| `home_input` | Switch to this input at power-on (the stick's). |
| `input_key_cycle` | Input cycles through connected HDMI ports, then Home. |
| `live_tv_keycodes` | Remote buttons that open Live TV from anywhere (TCL's TV button: 4001). |
| `wallpaper_day_cycle` | The wallpapers are one scene through a day, shown for the time of day. |

The relay's choices are build settings in `config/relay.properties` (written by `setup.sh`), read by
[`relay/app/build.gradle`](../relay/app/build.gradle).
