#!/usr/bin/env bash
# One Remote TV setup: builds the parts chosen in setup.conf and installs them on the TV and the streaming stick
# over ADB. Run from Git Bash (Windows) or a terminal (macOS, Linux):
#
#   ./setup.sh             build and install everything setup.conf asks for
#   ./setup.sh --detect    list the TV's inputs, to fill in STICK_INPUT and LIVE_TV_LAUNCH
#   ./setup.sh --build     build only (the APKs land in out/), install nothing
#   ./setup.sh --test-alert prepare|now   show a sample prayer alert (needs PRAYER_ALERTS)
#
# Needs: adb on PATH, JDK 17 or newer (JAVA_HOME), the Android SDK with platform 34 (ANDROID_HOME, or Android
# Studio's default location). docs/setup.md walks through it.
set -euo pipefail
cd "$(dirname "$0")"
ROOT=$(pwd)

MODE=install
case "${1:-}" in
  --detect) MODE=detect ;;
  --build) MODE=build ;;
  --test-alert) MODE=test-alert ;;
  ""|--install) ;;
  -h|--help) sed -n '2,12p' "$0"; exit 0 ;;
  *) echo "Unknown option: $1 (try --help)" >&2; exit 2 ;;
esac







if [ ! -f setup.conf ]; then
  cp setup.conf.example setup.conf
  echo "Created setup.conf from setup.conf.example. Fill in your TV's address and the features you want, then run"
  echo "./setup.sh again."
  exit 1
fi
# Sourced without carriage returns, so a setup.conf saved by a Windows editor still reads right.
# shellcheck disable=SC1090
. <(tr -d '\r' < setup.conf)

on() { case "$(echo "${1:-}" | tr '[:upper:]' '[:lower:]')" in y|yes|true|1|on) return 0 ;; esac; return 1; }
say() { printf '\n== %s\n' "$*"; }
die() { printf 'ERROR: %s\n' "$*" >&2; exit 1; }
xml() { printf '%s' "$1" | sed -e 's/&/\&amp;/g' -e 's/</\&lt;/g' -e 's/>/\&gt;/g' -e "s/'/\\\\'/g" -e 's/"/\\"/g' -e 's/^\([@?]\)/\\\1/'; }

command -v adb >/dev/null || die "adb is not on PATH (Android SDK platform-tools)."
[ -n "${TV_HOST:-}" ] || die "set TV_HOST in setup.conf"
TV="${TV_HOST%%:*}:5555"
STICK=""
[ -n "${STICK_HOST:-}" ] && STICK="${STICK_HOST%%:*}:5555"

# What the choices add up to.
HAS_STICK=0; [ -n "$STICK" ] && HAS_STICK=1
WANT_RELAY=0; on "${ONE_REMOTE:-no}" && [ $HAS_STICK = 1 ] && WANT_RELAY=1
on "${ONE_REMOTE:-no}" && [ $HAS_STICK = 0 ] && echo "Note: ONE_REMOTE needs STICK_HOST; skipped."
WANT_STICK_HOME=0; on "${STICK_HOME:-no}" && [ $HAS_STICK = 1 ] && WANT_STICK_HOME=1
WANT_TV_HOME=0; on "${TV_HOME:-no}" && WANT_TV_HOME=1
# The relay works through both launchers: the TV's (Input cycle, back to the stick, alerts on the TV) and the stick's
# (its Home button helper, which the relay's self-check expects).
if [ $WANT_RELAY = 1 ] && { [ $WANT_TV_HOME = 0 ] || [ $WANT_STICK_HOME = 0 ]; }; then
  echo "Note: ONE_REMOTE needs TV_HOME=yes and STICK_HOME=yes; both are installed."
  WANT_TV_HOME=1; WANT_STICK_HOME=1
fi
WANT_WEATHER=0; on "${WEATHER:-no}" && WANT_WEATHER=1
WANT_PRAYER=0; on "${PRAYER_TIMES:-no}" && [ $WANT_WEATHER = 1 ] && WANT_PRAYER=1
on "${PRAYER_TIMES:-no}" && [ $WANT_WEATHER = 0 ] && echo "Note: PRAYER_TIMES needs WEATHER=yes (the same app reads them); skipped."
WANT_ALERTS=0; on "${PRAYER_ALERTS:-no}" && [ $WANT_PRAYER = 1 ] && [ $WANT_RELAY = 1 ] && WANT_ALERTS=1
on "${PRAYER_ALERTS:-no}" && [ $WANT_ALERTS = 0 ] && echo "Note: PRAYER_ALERTS needs PRAYER_TIMES and ONE_REMOTE; skipped."
WANT_CHANNELS=0; on "${CHANNELS_FOLDER:-no}" && [ $WANT_RELAY = 1 ] && WANT_CHANNELS=1
LIVE_TV_PACKAGE=${LIVE_TV_PACKAGE:-com.tcl.tv}

connect() {
  adb connect "$1" >/dev/null 2>&1 || true
  adb -s "$1" get-state >/dev/null 2>&1 || die "can't reach $1 over ADB. Is network debugging on, and the address right? On the device, accept the \"Allow debugging?\" prompt (tick Always allow), then run again."
}
sh_on() { adb -s "$1" shell "$2"; }

# ------------------------------------------------------------------------------------------------ --detect
if [ "$MODE" = detect ]; then
  connect "$TV"
  say "TV inputs (STICK_INPUT is the HDMI port your stick is plugged into)"
  sh_on "$TV" "dumpsys tv_input" | grep -oE 'TvInputInfo\{id=[^,} ]*' | sed 's/^TvInputInfo{id=/  /' | sort -u || true
  cur=$(sh_on "$TV" "getprop persist.sys.curInput" | tr -d '\r')
  [ -n "$cur" ] && echo "  Showing now: $cur (switch the TV to the stick first, run again, and this line is STICK_INPUT)"
  say "Live TV tuner (for LIVE_TV_LAUNCH)"
  sh_on "$TV" "dumpsys tv_input" | grep -oE 'TvInputInfo\{id=[^,} ]*' | sed 's/^TvInputInfo{id=//' | { grep -i -E 'dtv|tuner|atv' || true; } | while read -r id; do
    enc=$(printf '%s' "$id" | sed 's|/|%2F|g')
    echo "  LIVE_TV_LAUNCH=$LIVE_TV_PACKAGE=view:content://android.media.tv/channel?input=$enc"
  done
  exit 0
fi

# ------------------------------------------------------------------------------------------------ --test-alert
if [ "$MODE" = test-alert ]; then
  [ $WANT_ALERTS = 1 ] || die "PRAYER_ALERTS is off in setup.conf."
  connect "$STICK"
  kind=${2:-prepare}
  case "$kind" in prepare|now) ;; *) die "--test-alert takes prepare or now" ;; esac
  adb -s "$STICK" shell content call --uri content://io.github.malfallah.oneremote.relay.status --method test_alert --arg "$kind" >/dev/null
  echo "A sample \"$kind\" alert is showing on whatever the TV shows. Back on the stick's remote stops it."
  exit 0
fi

# ------------------------------------------------------------------------------------------------ build tools
java_ok() {   # the Gradle here runs on JDK 17 to 21
  local v
  v=$("$1/bin/java" -version 2>&1 | sed -n 's/.*version "\([0-9]*\).*/\1/p' | head -1)
  [ -n "$v" ] && [ "$v" -ge 17 ] && [ "$v" -le 21 ]
}
if [ -z "${JAVA_HOME:-}" ] || ! java_ok "$JAVA_HOME"; then
  for j in "/c/Program Files/Android/Android Studio/jbr" "/Applications/Android Studio.app/Contents/jbr/Contents/Home" \
           "$HOME/android-studio/jbr" "/opt/android-studio/jbr"; do
    if [ -d "$j" ] && java_ok "$j"; then export JAVA_HOME="$j"; break; fi
  done
fi
[ -n "${JAVA_HOME:-}" ] && java_ok "$JAVA_HOME" || die "set JAVA_HOME to a JDK 17 to 21 (Android Studio's jbr folder works)."
SDK=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}
if [ -z "$SDK" ]; then
  for s in "$HOME/AppData/Local/Android/Sdk" "$HOME/Library/Android/sdk" "$HOME/Android/Sdk"; do
    [ -d "$s" ] && SDK="$s" && break
  done
fi
[ -n "$SDK" ] || die "set ANDROID_HOME to your Android SDK."
SDK_PROP=$( (cd "$SDK" && (pwd -W 2>/dev/null || pwd)) )
for p in launcher relay weather; do echo "sdk.dir=$SDK_PROP" > "$p/local.properties"; done
mkdir -p out config

build() {   # build <project dir> <gradle tasks...>
  local dir=$1; shift
  (cd "$dir" && ./gradlew --no-daemon -q "$@") || die "build failed in $dir"
}

adhan() {   # adhan <res dir>: the adhan file from setup.conf, if any, added to the release build as raw/athan_full
  local res=$1
  rm -rf "$res/raw"
  [ -n "${ADHAN_FILE:-}" ] || return 0
  [ -f "$ADHAN_FILE" ] || die "ADHAN_FILE not found: $ADHAN_FILE"
  mkdir -p "$res/raw"
  case "$ADHAN_FILE" in
    *.ogg|*.OGG) cp "$ADHAN_FILE" "$res/raw/athan_full.ogg" ;;
    *.mp3|*.MP3) cp "$ADHAN_FILE" "$res/raw/athan_full.mp3" ;;
    *) die "ADHAN_FILE must be an .mp3 or .ogg file" ;;
  esac
}

# ------------------------------------------------------------------------------------------------ Weather app
if [ $WANT_WEATHER = 1 ]; then
  say "Weather app"
  R=weather/app/src/release/res/values
  mkdir -p "$R"
  cat > "$R/default_place.xml" <<EOF
<?xml version="1.0" encoding="utf-8"?>
<!-- Written by setup.sh from setup.conf. -->
<resources>
    <string name="default_place_name" translatable="false">$(xml "${WEATHER_CITY:-}")</string>
    <string name="default_place_lat" translatable="false">${WEATHER_LAT:-0}</string>
    <string name="default_place_lon" translatable="false">${WEATHER_LON:-0}</string>
</resources>
EOF
  cat > "$R/prayer.xml" <<EOF
<?xml version="1.0" encoding="utf-8"?>
<!-- Written by setup.sh from setup.conf. -->
<resources>
    <string name="prayer_source" translatable="false">$(xml "${PRAYER_SOURCE:-almanar}")</string>
    <string name="prayer_method" translatable="false">$(xml "${PRAYER_METHOD:-jafari}")</string>
    <string name="hijri_offset" translatable="false">$(xml "${HIJRI_OFFSET:-0}")</string>
</resources>
EOF
  build weather assembleRelease
  cp weather/app/build/outputs/apk/release/app-release.apk out/weather.apk
fi

# ------------------------------------------------------------------------------------------------ launcher
launcher_overrides() {   # launcher_overrides tv|stick
  local who=$1 f=launcher/app/src/release/res/values/one_remote_tv.xml
  mkdir -p "$(dirname "$f")"
  {
    echo '<?xml version="1.0" encoding="utf-8"?>'
    echo "<!-- Written by setup.sh from setup.conf for the $who's Home screen. Overrides res/values/config.xml. -->"
    echo '<resources>'
    if [ -n "${WEATHER_LAT:-}" ] && [ -n "${WEATHER_LON:-}" ]; then
      echo "    <string name=\"latitude\" translatable=\"false\">$WEATHER_LAT</string>"
      echo "    <string name=\"longitude\" translatable=\"false\">$WEATHER_LON</string>"
    fi
    [ $WANT_PRAYER = 1 ] && echo '    <string name="prayer_authority" translatable="false">io.github.sumyabazar1.weather.prayer</string>'
    if [ "$who" = tv ]; then
      echo '    <bool name="big_welcome">true</bool>'
      [ $WANT_WEATHER = 1 ] && echo '    <string name="welcome_weather_authority" translatable="false">io.github.sumyabazar1.weather.now</string>'
      echo "    <string-array name=\"dock_apps\"><item>$(xml "$LIVE_TV_PACKAGE")</item></string-array>"
      echo '    <bool name="fill_dock">false</bool>'
      echo '    <integer name="rows_below_dock">0</integer>'
      echo '    <bool name="dock_title">false</bool>'
      echo '    <bool name="dock_band">false</bool>'
      echo "    <string name=\"live_tv_package\" translatable=\"false\">$(xml "$LIVE_TV_PACKAGE")</string>"
      [ -n "${LIVE_TV_LAUNCH:-}" ] && echo "    <string-array name=\"launch_actions\"><item>$(xml "$LIVE_TV_LAUNCH")</item></string-array>"
      if [ $WANT_RELAY = 1 ]; then
        [ -n "${STICK_INPUT:-}" ] && echo "    <string name=\"home_input\" translatable=\"false\">$(xml "$STICK_INPUT")</string>"
        echo '    <bool name="input_key_cycle">true</bool>'
      fi
      [ "$LIVE_TV_PACKAGE" = com.tcl.tv ] && echo '    <integer-array name="live_tv_keycodes"><item>4001</item></integer-array>'
    else
      [ $WANT_WEATHER = 1 ] && echo '    <string name="home_weather_authority" translatable="false">io.github.sumyabazar1.weather.now</string>'
      [ $WANT_RELAY = 1 ] && echo '    <string name="relay_status_authority" translatable="false">io.github.malfallah.oneremote.relay.status</string>'
      echo '    <string name="stock_home_redirect" translatable="false">com.google.android.apps.tv.launcherx</string>'
      # Live TV and the Channels folder first (missing ones are skipped), then the stick's own apps.
      echo '    <string-array name="dock_apps"><item>io.github.malfallah.oneremote.relay</item><item>io.github.malfallah.oneremote.channels</item></string-array>'
      echo '    <bool name="fill_dock">true</bool>'
      echo '    <bool name="key_filter">false</bool>'
    fi
    echo '</resources>'
  } > "$f"
}

if [ $WANT_TV_HOME = 1 ] || [ $WANT_STICK_HOME = 1 ]; then
  adhan launcher/app/src/release/res
  for who in tv stick; do
    if [ "$who" = tv ] && [ $WANT_TV_HOME = 0 ]; then continue; fi
    if [ "$who" = stick ] && [ $WANT_STICK_HOME = 0 ]; then continue; fi
    say "Home screen for the $who"
    launcher_overrides "$who"
    build launcher assembleRelease
    cp launcher/app/build/outputs/apk/release/app-release.apk "out/launcher-$who.apk"
  done
fi

# ------------------------------------------------------------------------------------------------ relay
if [ $WANT_RELAY = 1 ]; then
  say "Remote relay"
  [ -n "${STICK_INPUT:-}" ] || die "set STICK_INPUT (./setup.sh --detect lists the TV's inputs)."
  bool() { if on "$1"; then echo true; else echo false; fi; }
  cat > config/relay.properties <<EOF
# Written by setup.sh from setup.conf.
tvHost=${TV_HOST%%:*}
stickInput=$STICK_INPUT
liveTvPackage=$LIVE_TV_PACKAGE
liveTvButton=$(bool "${NETFLIX_OPENS_LIVE_TV:-yes}")
powerFollow=$(bool "${POWER_FOLLOW:-yes}")
prayerAlerts=$([ $WANT_ALERTS = 1 ] && echo true || echo false)
prayerAlertTimes=${PRAYER_ALERT_TIMES:-fajr,dhuhr,maghrib}
EOF
  adhan relay/app/src/release/res
  build relay :app:assembleRelease :channels:assembleRelease
  cp relay/app/build/outputs/apk/release/app-release.apk out/relay.apk
  cp relay/channels/build/outputs/apk/release/channels-release.apk out/channels.apk
fi

[ "$MODE" = build ] && { say "Built: $(ls out | tr '\n' ' ')"; exit 0; }

# ------------------------------------------------------------------------------------------------ install
install_on() {   # install_on <device> <apk>
  local out
  if ! out=$(adb -s "$1" install -r "$2" 2>&1); then
    echo "$out" >&2
    case "$out" in
      *INSTALL_FAILED_UPDATE_INCOMPATIBLE*) die "$(basename "$2") on $1 was built on another computer (signed differently). Build Clean Your TV and One Remote TV on the same computer." ;;
      *) die "installing $(basename "$2") on $1 failed (above). On TCL TVs the system may have restarted: wait 30 s and run ./setup.sh again." ;;
    esac
  fi
  echo "  installed $(basename "$2") on $1"
}
helpers_back() {   # after a launcher update: its accessibility helpers start again
  sh_on "$1" 's=$(settings get secure enabled_accessibility_services); case "$s" in *com.gathin.tvhome*) settings put secure enabled_accessibility_services ""; settings put secure enabled_accessibility_services "$s"; settings put secure accessibility_enabled 1 ;; esac' >/dev/null || true
}
enable_service() {   # enable_service <device> <package/.Service>
  sh_on "$1" "s=\$(settings get secure enabled_accessibility_services); case \"\$s\" in *$2*) ;; null|'') settings put secure enabled_accessibility_services $2 ;; *) settings put secure enabled_accessibility_services \"\$s:$2\" ;; esac; settings put secure accessibility_enabled 1" >/dev/null
}

connect "$TV"
[ $HAS_STICK = 1 ] && { [ $WANT_RELAY = 1 ] || [ $WANT_STICK_HOME = 1 ] || [ $WANT_ALERTS = 1 ]; } && connect "$STICK"

if [ $WANT_WEATHER = 1 ]; then
  say "Installing the Weather app"
  [ $WANT_TV_HOME = 1 ] && install_on "$TV" out/weather.apk
  # TCL refuses to start an app for another one unless it may auto-start (harmless elsewhere).
  sh_on "$TV" "appops set io.github.sumyabazar1.weather APP_AUTO_START allow" >/dev/null 2>&1 || true
  [ $WANT_STICK_HOME = 1 ] && install_on "$STICK" out/weather.apk
fi
if [ $WANT_TV_HOME = 1 ]; then
  say "Installing the TV's Home screen"
  install_on "$TV" out/launcher-tv.apk
  # Prayer alerts over Live TV and the switch to the stick's input at power-on need the overlay permission.
  sh_on "$TV" "appops set com.gathin.tvhome SYSTEM_ALERT_WINDOW allow" >/dev/null 2>&1 || true
  [ $WANT_RELAY = 1 ] && enable_service "$TV" com.gathin.tvhome/.InputKeyService
  helpers_back "$TV"
fi
if [ $WANT_STICK_HOME = 1 ]; then
  say "Installing the stick's Home screen"
  install_on "$STICK" out/launcher-stick.apk
  enable_service "$STICK" com.gathin.tvhome/.HomeKeyService
  helpers_back "$STICK"
fi
if [ $WANT_RELAY = 1 ]; then
  say "Installing the remote relay"
  install_on "$STICK" out/relay.apk
  [ $WANT_CHANNELS = 1 ] && install_on "$STICK" out/channels.apk
  # Lets the relay switch Wireless debugging back on after the stick restarts (docs/how-it-works.md).
  sh_on "$STICK" "pm grant io.github.malfallah.oneremote.relay android.permission.WRITE_SECURE_SETTINGS" >/dev/null || true
  enable_service "$STICK" io.github.malfallah.oneremote.relay/.RelayService
  # The relay reads the remote's volume buttons over the stick's own ADB port 5555.
  adb -s "$STICK" tcpip 5555 >/dev/null 2>&1 || true
  cat <<'EOF'
  Two one-time approvals now:
    1. On the TV: an "Allow debugging?" prompt for the stick. Tick "Always allow" and press Allow.
    2. On the stick: the same prompt for the relay itself. Tick "Always allow" and press Allow.
  If either doesn't appear within a minute, see docs/troubleshooting.md.
EOF
fi
if on "${DESERT_THEME:-no}"; then
  say "Desert day-and-night theme"
  if [ -n "${CLEANYOURTV_DIR:-}" ] && [ -x "$CLEANYOURTV_DIR/tools/theme.sh" ]; then
    [ $WANT_TV_HOME = 1 ] && (cd "$CLEANYOURTV_DIR" && TV_HOST="$TV" tools/theme.sh "$ROOT/themes/desert")
    [ $WANT_STICK_HOME = 1 ] && (cd "$CLEANYOURTV_DIR" && TV_HOST="$STICK" tools/theme.sh "$ROOT/themes/desert")
  else
    echo "  Skipped: set CLEANYOURTV_DIR to your cleanyourtv clone (it has the theme tool)."
  fi
fi

say "Done. docs/setup.md, step 5, lists what to try with the remote."
