# Weather

The weather for one city, full screen on the TV or the stick: now (temperature, feels-like, conditions, air
quality) and the week, as pictures, with the weather itself moving over the background (rain, drizzle, clouds, fog,
snow, thunder). Based on the Weather add-on of [Clean Your TV](https://github.com/Gathin23/cleanyourtv) by
[@Sumyabazar1](https://github.com/Sumyabazar1).

Also the data source for the launchers, which never go online themselves:

| Provider | What it gives |
|---|---|
| `content://io.github.sumyabazar1.weather.now/now` | The weather now: temperature, sky, place, WMO code, day or night |
| `content://io.github.sumyabazar1.weather.prayer/today` | Today's prayer times and Hijri date from [Al Manar](https://almanar.com.lb/salat/) (Beirut), read once a day |

- **Data:** [Open-Meteo](https://open-meteo.com/) (no account or key) for the weather and air quality.
- **The city** comes from `setup.conf` (`WEATHER_CITY`, `WEATHER_LAT`, `WEATHER_LON`) until another is picked with
  **Change city**.
- **Options:** **Weather settings** at the bottom: units, forecast length (3 to 7 days), humidity, wind.

Built and installed by `setup.sh` when `WEATHER=yes`.
