#!/usr/bin/env bash
# The plugin's two F-Droid store photos, in the look of the launcher's eleven (its e2e/sections/90-shots272.sh: dark mode, the
# user's horizontal-clock look, the Unsplash wallpaper, a Roboto caption band on top, Fossify/Fennec apps only, no personal data).
#   01  Ganimede's search with web suggestions on (DuckDuckGo), "tool" typed, the live suggestion rows
#   02  the plugin's photo search: the crop frame moved onto the peak, before "Search with Bing"
# Run on the local emulator only, under the emulator lock; the launcher and the plugin are built here with the same (debug) key:
#   LAUNCHER=/path/to/launcher/worktree tools/fdroid/shots.sh [serial]      (default serial emulator-5554)
# Needs network (DuckDuckGo's suggestions, F-Droid's APKs, Unsplash and Wikimedia), ImageMagick and optipng. Nothing is committed.
# Photo of 02: "Giravite a gambo inercambiabile" by User:A7N8X, Wikimedia Commons, CC0 (a screwdriver with its bits: no brand, no
# person, no attribution needed), 1280 px thumbnail downloaded at run time and pinned by sha256, never committed:
# https://commons.wikimedia.org/wiki/File:Giravite_a_gambo_inercambiabile.jpg
# ONLY_PHOTO=02 redoes that photo alone (no Fennec, no 01) and leaves the other file as it is.
set -eu
PLUGIN="$(cd "$(dirname "$0")/../.." && pwd)"
LAUNCHER="${LAUNCHER:?LAUNCHER: the launcher worktree (with e2e/run.sh)}"
SERIAL="${1:-emulator-5554}"
DEST="$PLUGIN/fastlane/metadata/android/en-US/images/phoneScreenshots"
SECTION="$LAUNCHER/e2e/sections/90-shotsplugin.sh"
unset ANDROID_SDK_ROOT; export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}" ANDROID_SERIAL="$SERIAL"
[ -x "$LAUNCHER/e2e/run.sh" ] || { echo "no e2e/run.sh in $LAUNCHER" >&2; exit 2; }

# Both debug builds carry this computer's debug key, which the plugin's signature permission needs.
flock /tmp/ganimede-gradle.lock "$LAUNCHER/gradlew" -p "$LAUNCHER" --offline -q -Pe2e assembleDebug :fixture:assembleDebug
flock /tmp/ganimede-gradle.lock "$PLUGIN/gradlew" -p "$PLUGIN" --offline -q assembleDebug

# The section: the launcher's helpers (everything of 90-shots272.sh before its `step`), then this one.
sed '/^step "Issue 272/,$d' "$LAUNCHER/e2e/sections/90-shots272.sh" > "$SECTION"
trap 'rm -f "$SECTION"' EXIT
cat >> "$SECTION" <<'SECTION_END'
PLUGIN_APK="${PLUGIN_APK:?}"
PLUGPK=org.ganimede.suggestions
PHOTO_URL='https://upload.wikimedia.org/wikipedia/commons/thumb/3/3a/Giravite_a_gambo_inercambiabile.jpg/1280px-Giravite_a_gambo_inercambiabile.jpg'
PHOTO_SHA=5d4bb6cdd0b82fbc7479165777136673275592525c110c50f87c976328c5ef38
PHOTO_NAME=Screwdriver-bits.jpg
prc() { # prc id: centre of a plugin view, read fresh: "x y"
  local b; b=$(dump | grep -o "resource-id=\"$PLUGPK:id/$1\"[^>]*bounds=\"[^\"]*\"" | head -1 | grep -o '\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]' | tr -d '[' | tr ']' ' ' | tr ',' ' ')
  [ -n "$b" ] || return 1; set -- $b; echo $((($1 + $3) / 2)) $((($2 + $4) / 2))
}
pbounds() { dump | grep -o "resource-id=\"$PLUGPK:id/$1\"[^>]*bounds=\"[^\"]*\"" | head -1 | grep -o '\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]' | tr -d '[' | tr ']' ' ' | tr ',' ' '; }
search_open() { # the Home's search (a swipe up from the bottom edge, as search273), nothing typed
  A shell input keyevent KEYCODE_HOME; rm -f "$SCR"; wait_until 10 focus
  A shell input swipe $((W / 2)) "$FREE_Y" $((W / 2)) 600 200
  wait_until 10 eval 'rcx app_search >/dev/null' && tapid app_search "search" && wait_until 10 eval 'kbd'
}

step "Plugin store photos: web suggestions and photo search"
setting global sysui_demo_allowed 1 || return 0
setting system time_12_24 24
icons_fixture
A shell appwidget grantbind --package $PK >/dev/null; defer "A shell appwidget revokebind --package $PK"
defer "A shell am broadcast -n $FIX/.Wallpaper --ez clear true"
[ -z "${QUICK:-}${ONLY_PHOTO:-}" ] || FOSS272=$(grep -v fennec <<<"$FOSS272") # QUICK=1: a trial run without the big Fennec download
wall272; foss272; pool272
[ ${#POOL272[@]} -eq 8 ] || [ -n "${ONLY_PHOTO:-}" ] && ok "F-Droid's apps for the column: ${POOL272[*]}" || ko "not all 8 F-Droid apps: ${POOL272[*]}"
demo272 enter; defer "A shell am broadcast -a com.android.systemui.demo -e command exit"
demo272 battery -e level 100 -e plugged false; demo272 notifications -e visible false
demo272 network -e wifi show -e level 4 -e fully true
demo272 network -e mobile show -e datatype none -e level 4
defer "A shell cmd locale set-app-locales $PK --locales \"''\""
night272=$(A shell cmd uimode night | tr -d '\r' | awk '{print $NF}'); defer "A shell cmd uimode night ${night272:-auto}"
A shell cmd uimode night yes >/dev/null
# the photo, pinned, in Downloads for the document picker; the plugin, signed like the launcher
curl -sfL --retry 3 -A "ganimede-e2e/1.0 (store screenshots)" -o "$OUT/photo.jpg" "$PHOTO_URL" || ko "photo: download failed"
[ "$(sha256sum "$OUT/photo.jpg" | cut -d' ' -f1)" = "$PHOTO_SHA" ] && ok "photo: the pinned file" || ko "photo: not the pinned file (sha256)"
A push "$OUT/photo.jpg" "/sdcard/Download/$PHOTO_NAME" >/dev/null; rm -f "$OUT/photo.jpg"
defer "A shell rm -f /sdcard/Download/$PHOTO_NAME"
A uninstall $PLUGPK >/dev/null 2>&1 || true; defer "A uninstall $PLUGPK"
A install -r "$PLUGIN_APK" >/dev/null && ok "plugin installed" || ko "plugin not installed"
L272=en-US; home272 en
A shell cmd locale set-app-locales $PK --locales en-US
seed "${LOOK272[@]}" string lang en boolean show_weather false boolean web_suggestions true string engine DuckDuckGo string photo_engine Bing "${HOME272[@]}"
wait_until 10 settled

# 02 first: the camera shows in the empty search
if search_open && wait_until 10 eval 'rcx search_camera >/dev/null'; then
  tapid search_camera "photo search"; wait_until 10 settled; 
  wait_until 10 eval 'prc photo_file >/dev/null' && p=$(prc photo_file) && A shell input tap $p || ko "the photo search did not open"
  pick_file "$PHOTO_NAME"
  if wait_until 20 eval 'prc photo_crop >/dev/null' && wait_until 10 eval 'prc photo_search >/dev/null'; then
    set -- $(pbounds photo_crop); cl=$1 ct=$2 cr=$3 cb=$4
    cw=$((cr - cl)); ch=$((cb - ct))
    # the frame onto the bits: its two corners dragged in (the whole photo is the frame at first). A corner's 48 dp target is
    # shifted inside the view, and a touch nearer the screen edge than that is Android's back gesture: start 30 dp in
    A shell input swipe $((cl + $(dp 30))) $((ct + $(dp 30))) $((cl + cw * 8 / 100)) $((ct + ch * 10 / 100)) 700
    A shell input swipe $((cr - $(dp 30))) $((cb - $(dp 30))) $((cl + cw * 64 / 100)) $((ct + ch * 90 / 100)) 700
    wait_until 10 settled; sleep 1
    shot272 p02-photo-crop "Crop, then search by photo" "Crop, then search by photo"
  else ko "the photo did not load into the crop screen"; fi
else ko "no camera in the search"; fi
A shell input keyevent KEYCODE_HOME; rm -f "$SCR"; A shell am force-stop $PLUGPK; wait_until 10 focus || A shell input keyevent KEYCODE_HOME

# 01: "tool" typed, DuckDuckGo's live suggestions, the keyboard away as in the launcher's photos
if [ "${ONLY_PHOTO:-}" = 02 ]; then :
elif search_open; then
  typ tool
  A shell input keyevent KEYCODE_BACK; rm -f "$SCR"; wait_until 10 eval 'focus && ! kbd'
  wait_until 15 eval 'rcx web_suggestion >/dev/null' && ok "DuckDuckGo's suggestions are listed" || ko "no web suggestion rows"
  wait_until 10 settled; shot272 p01-suggestions "Web suggestions as you type" "Web suggestions as you type"
else ko "the Home's search did not open"; fi
A shell input keyevent KEYCODE_HOME; rm -f "$SCR"
for s in $([ -n "${ONLY_PHOTO:-}" ] && echo p02-photo-crop || echo p01-suggestions p02-photo-crop); do [ -s "$OUT/272-en-US-$s.png" ] && ok "photo $s taken" || ko "no photo $s"; done
SECTION_END

export ONLY_PHOTO="${ONLY_PHOTO:-}" PLUGIN_APK="$PLUGIN/build/outputs/apk/debug/GanimedeSuggestions-debug.apk"
( cd "$LAUNCHER" && flock /tmp/ganimede-emulator.lock env ONLY=shotsplugin e2e/run.sh "$SERIAL" )

OUT="$LAUNCHER/e2e/out/$SERIAL"
mkdir -p "$DEST"
[ "${ONLY_PHOTO:-}" = 02 ] || cp "$OUT/272-en-US-p01-suggestions.png" "$DEST/01.png"
cp "$OUT/272-en-US-p02-photo-crop.png" "$DEST/02.png"
magick mogrify +repage "$DEST/01.png" "$DEST/02.png" # no stray canvas offset from the caption band
optipng -quiet -o2 -strip all "$DEST/01.png" "$DEST/02.png"
echo "photos in $DEST"
