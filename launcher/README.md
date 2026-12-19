# Launcher

The Home screen, package `com.gathin.tvhome`: the launcher of [Clean Your TV](https://github.com/Gathin23/cleanyourtv)
with One Remote TV's additions, all off by default and switched on by `setup.sh` from `setup.conf`:

- **Big welcome** (TV): a large greeting, clock, date, Hijri date, next prayer and the weather above a one-app dock.
- **Weather corner** and **TV-link pill** (stick): today's weather under the top buttons, and the remote link's health.
- **Prayer line:** the next prayer in Arabic, amber with a countdown before, highlighted after.
- **Weather drawn over the wallpaper:** rain, drizzle, clouds, fog, snow, thunder flashes; about 30 frames a second
  only while Home is in front.
- **Day-and-night wallpaper:** one scene in 48 frames that follows the real sun at your latitude and longitude.
- **Input cycle** and **Live TV button** (TV): Input steps through connected HDMI ports and Home; TCL's TV button opens
  Live TV from anywhere.
- **Prayer alert card** over any app, sent by the stick's relay.

Every option is documented in [`app/src/main/res/values/config.xml`](app/src/main/res/values/config.xml) and
[docs/configuration.md](../docs/configuration.md). The launcher never goes online.

Build by hand: `./gradlew assembleRelease` (JDK 17 to 21, Android SDK platform 34). `setup.sh` does this with your
choices.
