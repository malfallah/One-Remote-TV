# Setup

This takes about 30 minutes the first time. You need a computer on the same network as the TV, and the TV's
remote nearby for a few on-screen prompts.

## What you need

| | Needed for | Tested on |
|---|---|---|
| An Android TV or Google TV | everything | TCL 43C645, Android TV 11 (firmware V8-R51MT05-LF1V620) |
| A Google TV streaming stick (optional) | One remote, Channels folder, power follow, prayer alerts, the stick's Home screen | Chromecast with Google TV 4K, Google TV 14 |
| A computer | building and installing | Windows 11 with Git Bash; macOS and Linux work the same way |
| JDK 17 to 21 | building | Android Studio's own (`jbr` folder) |
| Android SDK with platform 34, and `adb` | building, installing | Android Studio's SDK |

Without a stick you can still install the TV's Home screen, the weather and the prayer times: set `STICK_HOST=` empty
and the stick features are skipped.

> **The remote relay and the Channels folder are built for TCL TVs** (MediaTek inside). They read TCL's input and
> channel information. Other TVs need small changes; see [how it works](how-it-works.md) and open an issue.

## 1. Start with Clean Your TV

One Remote TV extends the launcher of [Clean Your TV](https://github.com/Gathin23/cleanyourtv). Follow its guide first,
on each device you want a new Home screen on: it backs up the device, removes clutter safely (disabling, never
uninstalling) and makes its launcher the Home screen with the right safety checks. One Remote TV then replaces that
launcher with its extended build (same package, so your Home screen setting stays).

Keep its folder: the desert theme uses its theme tool (`CLEANYOURTV_DIR` in `setup.conf`).

## 2. Turn on network debugging

**On the TV:** Settings, then About (or Device preferences, About), press OK on Build seven times to unlock Developer
options. In Developer options turn on USB debugging (on TCL this also opens network debugging on port 5555).

**On the stick:** unlock Developer options the same way, turn on USB debugging and Wireless debugging. Then, from the
computer, pair once and open port 5555:

```bash
adb pair <stick ip>:<pairing port> <code>    # Wireless debugging > Pair device with pairing code
adb connect <stick ip>:<port>                # the port shown under Wireless debugging
adb -s <stick ip>:<port> tcpip 5555
```

The relay reopens port 5555 by itself after every restart of the stick; this is only needed once.

**Give both devices fixed addresses** in your router (DHCP reservation). The most common cause of a broken remote is
the devices swapping addresses.

## 3. Choose your features

```bash
git clone https://github.com/malfallah/One-Remote-TV.git
cd One-Remote-TV
./setup.sh            # the first run creates setup.conf from setup.conf.example
```

Open `setup.conf` and fill in the addresses, then answer yes or no for each feature. [Configuration](configuration.md)
explains every line.

Find the stick's TV input: switch the TV to the stick's HDMI port, then run

```bash
./setup.sh --detect
```

and copy the "Showing now" input into `STICK_INPUT`. It also prints a `LIVE_TV_LAUNCH` line for the antenna tuner.

## 4. Build and install

```bash
./setup.sh
```

The first build downloads Gradle and the libraries and takes a few minutes. The script builds only what you chose,
installs it on the right device, and sets the permissions each part needs.

With One remote on, two prompts appear once:

1. **On the TV:** "Allow debugging?" for the stick. Tick **Always allow**, then **Allow**.
2. **On the stick:** the same prompt, for the relay itself. Tick **Always allow**, then **Allow**.

> On some TCL firmware, installing an app makes the TV restart its Android system for about 30 seconds. It comes back
> by itself and the app is installed. Run `./setup.sh` again if it stopped in the middle.

## 5. Try it

With the stick's remote:

- **Arrows, OK, Back** move around the TV's screens whenever the TV is not showing the stick.
- **Volume and Mute** change the TV's volume on every input; holding repeats.
- **Input** switches between the stick and the TV's Home.
- **Home** always brings you back to the stick's Home.
- **Netflix** (if chosen) and the **Live TV** tile open Live TV.
- **Power** switches the TV off and puts the stick to sleep; Power again wakes both.

Test a prayer alert (if chosen) without waiting for the time:

```bash
./setup.sh --test-alert prepare   # the "get ready" chime
./setup.sh --test-alert now       # the adhan; Back on the stick's remote stops it
```

Then read [Keep it working](keep-it-working.md): five habits that prevent nearly every problem.
