<h1 align="center">One Remote TV</h1>

<p align="center">
  <b>One remote for your TV and your streaming stick, a calm Home screen, the weather and prayer times.</b><br>
  Built on <a href="https://github.com/Gathin23/cleanyourtv">Clean Your TV</a>. Pick only the parts you want.
</p>

<p align="center">
  <a href="https://github.com/malfallah/One-Remote-TV/actions/workflows/build.yml"><img alt="Build" src="https://github.com/malfallah/One-Remote-TV/actions/workflows/build.yml/badge.svg"></a>
  <a href="LICENSE"><img alt="MIT licence" src="https://img.shields.io/badge/licence-MIT-blue.svg"></a>
  <a href="https://malfallah.github.io/One-Remote-TV/"><img alt="Website" src="https://img.shields.io/badge/site-github.io-0ea5e9.svg"></a>
</p>

<p align="center">
  <img src="docs/screenshots/stick-home.jpg" alt="The streaming stick's Home screen: clock, Hijri date, next prayer, the weather and a glass dock over a desert night" width="860">
</p>

## Why

A TV with a streaming stick usually means two remotes, two Home screens and two volumes. One Remote TV makes the
stick's remote drive everything: the TV's own screens, Live TV, volume, input and power. Each Home screen gets out of
the way and shows what matters: the time, the weather, and, if you want them, the prayer times.

## Features

Every feature is optional. Choose them in one file, [`setup.conf`](setup.conf.example).

| | Feature | What you get |
|---|---|---|
| 📺 | **TV Home screen** | A big greeting, clock and date, the weather and a single Live TV tile. Your other apps are one press of Down away. |
| 🏠 | **Stick Home screen** | Your apps in a glass dock, today's weather in the corner and a TV-link status pill. |
| 🎮 | **One remote** | The stick's remote controls the TV: arrows, OK, Back, Play/Pause and channels on the TV's screens; Volume and Mute everywhere; Input switches between the stick and the TV; Home always returns to the stick; Netflix opens Live TV. |
| 📡 | **Channels folder** | Your TV's favourite channels as a folder on the stick. Rename them as you like. |
| 🔌 | **Power follow** | The stick sleeps when the TV goes off and wakes when it comes back. |
| ⛅ | **Weather** | A full-screen forecast for the week, as pictures, with the real weather moving over the background: rain, clouds, fog, snow, thunder. |
| 🕌 | **Prayer times** | The Hijri date and the next prayer on both Home screens, with a countdown before and a highlight at the time. From Al Manar (Lebanon), or calculated on the device for any city with the common methods (Jafari, Tehran, MWL, ISNA, Egypt, Makkah, Karachi). |
| 🔔 | **Prayer alerts** | Ten minutes before: a calm card and a chime. At the time: a card and your adhan (bring your own file), on whatever you are watching. Back stops it. |
| 🌅 | **Day and night** | A desert scene that follows the real sun over your city. |
| 🩺 | **Self-check** | The relay watches its own link, approvals and storage, and says in plain words what to do if something needs you. |

## Screenshots

<table>
  <tr>
    <td><img src="docs/screenshots/tv-home.jpg" alt="The TV's Home screen with a big clock, the weather, the next prayer and a single Live TV tile"></td>
    <td><img src="docs/screenshots/weather.jpg" alt="The Weather app: a crescent moon, 14 degrees, clear, and six day cards with weather pictures"></td>
  </tr>
  <tr>
    <td align="center">The TV's Home</td>
    <td align="center">The Weather app</td>
  </tr>
  <tr>
    <td><img src="docs/screenshots/prayer-alert.jpg" alt="A prayer alert card at the top of the screen: Maghrib in ten minutes, get ready for wudu"></td>
    <td><img src="docs/screenshots/channels.jpg" alt="The Channels folder over the Home screen with four favourite channels"></td>
  </tr>
  <tr>
    <td align="center">A prayer alert</td>
    <td align="center">The Channels folder</td>
  </tr>
</table>

## Quick start

1. Set up your TV (and stick) with [Clean Your TV](https://github.com/Gathin23/cleanyourtv) first.
2. Turn on network debugging on the devices and give them fixed addresses.
3. Then:

```bash
git clone https://github.com/malfallah/One-Remote-TV.git
cd One-Remote-TV
./setup.sh            # creates setup.conf: fill in your addresses and features
./setup.sh --detect   # finds the TV input your stick is on
./setup.sh            # builds and installs what you chose
```

The full walk-through, with every prompt you will see: **[docs/setup.md](docs/setup.md)**.

## Tested on

| Device | Version |
|---|---|
| TCL 43C645 | Android TV 11 |
| Chromecast with Google TV 4K | Google TV 14 |

The Home screens and the weather work on any Android TV or Google TV with Android 8 or newer. The remote relay and
the Channels folder read TCL's input and channel information; other TVs need small changes (see
[how it works](docs/how-it-works.md)). Reports from other TVs are welcome.

## Documentation

- [Setup](docs/setup.md): from nothing to working, step by step
- [Configuration](docs/configuration.md): every option in `setup.conf`
- [How it works](docs/how-it-works.md): the design, and what each part may do
- [Keep it working](docs/keep-it-working.md): five habits that prevent nearly every problem
- [Troubleshooting](docs/troubleshooting.md): symptoms, causes and fixes

## Privacy

Nothing leaves your home except the Weather app's reads: the weather (Open-Meteo, no account) and, with
`PRAYER_SOURCE=almanar`, the prayer times (Al Manar). Calculated prayer times stay entirely on the device. No accounts, no analytics. ADB stays open on your local network so the stick
can drive the TV; only devices you approve can use it. See [how it works](docs/how-it-works.md#security).

## Credits

The launcher and the Weather app build on [Clean Your TV](https://github.com/Gathin23/cleanyourtv) by Gathin and its
contributors, and its Weather add-on by [@Sumyabazar1](https://github.com/Sumyabazar1). Calculated prayer times use
the PrayTimes.org formulas. Everything else and the licences: [NOTICE.md](NOTICE.md).

MIT licence. Not affiliated with TCL, Google or anyone else whose products it works with.
