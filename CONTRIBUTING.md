# Contributing

Thank you for helping. Reports from TVs other than TCL are especially welcome.

- **Bugs and ideas:** open an issue with the templates. Leave out addresses, Wi-Fi names and serial numbers.
- **Pull requests:** one topic each. Say which TV and stick you tested on. Build the three projects before sending:
  `./gradlew assembleRelease` in `launcher/` and `weather/`, `./gradlew :app:assembleRelease :channels:assembleRelease`
  in `relay/`, and `./gradlew testReleaseUnitTest` in `launcher/`.
- **Style:** match the code around your change. Every new feature is off by default and gets a line in
  `setup.conf.example` and in [docs/configuration.md](docs/configuration.md).
- **Upstream:** changes to the launcher's existing behaviour that would help everyone belong in
  [Clean Your TV](https://github.com/Gathin23/cleanyourtv) first.
- **Never commit** `setup.conf`, APKs, ADB keys or screenshots that show personal information.

Contributions are released under the [MIT licence](LICENSE).
