# Keep it working

Five habits prevent nearly every problem.

1. **Fixed addresses.** Reserve the TV's and the stick's addresses in your router (DHCP reservation). Devices that
   swap addresses are the most common cause of a remote that stops working.
2. **Update in place.** Run `./setup.sh` to update; never uninstall or "Clear data" on Remote Relay, the launcher or
   the Weather app. The relay keeps its approval key in its own data.
3. **Leave the switches on.** Developer options, USB debugging and the two accessibility services (Remote Relay and
   Home button) stay on. Don't press "Revoke USB debugging authorisations".
4. **Same port.** Keep the stick on the HDMI port named in `STICK_INPUT`.
5. **Room to breathe.** Keep more than 500 MB free on the stick (Settings, System, Storage).

## After these, check once

Press Volume on Live TV, hold Volume on the stick, open the Live TV tile, press Home and Input.

| What happened | If something stopped |
|---|---|
| New router, Wi-Fi name or password | Switch Wireless debugging on the stick on once and allow it; the relay does the rest. |
| A device was unplugged for more than a week | Accept "Allow debugging?" with **Always allow**. |
| A system update on the TV or the stick | Check Settings, System, Accessibility: Remote Relay and Home button on. Then run `./setup.sh`. |
| Anything strange | Restart the stick. Then [troubleshooting](troubleshooting.md). |

## Back up

Keep a copy of three files from the computer you build on:

- `setup.conf`: your choices.
- `~/.android/debug.keystore`: the key the apps are signed with. An update must be signed with the same key, or
  Android refuses to install it over the old one.
- `~/.android/adbkey` and `adbkey.pub`: the key your devices approved for this computer.
