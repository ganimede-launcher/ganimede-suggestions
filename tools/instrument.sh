#!/usr/bin/env bash
# tools/instrument.sh SERIAL [am instrument -e args...] (from Ganimede's tools/instrument.sh): on that device, under Android
# Test Orchestrator with animations off and the target's data cleared before every test, runs
#  1. src/androidTest against the debug plugin (never @Live: LIVE=1 runs only those, which go to the real engines);
#  2. caller/src/androidTest (built with -Pcaller) against the caller app, installed before the plugin as Ganimede is; its
#     tests install the plugin themselves from /data/local/tmp: the debug APK and the same re-signed by tools/resign.sh.
# Build first: ./gradlew -Pcaller assembleDebug assembleDebugAndroidTest :caller:assembleDebug :caller:assembleDebugAndroidTest
# No Gradle on the device's machine, as in CI. Example: tools/instrument.sh emulator-5554 -e class org.ganimede.suggestions.ReplyTest
# am instrument exits 0 on a failed test too: the exit status here is the result lines'. Removes only the plugin and the caller.
# REPEAT=n runs them n times in a row and stops at the first failure (proof of determinism: same device, no retries).
set -euo pipefail
cd "$(dirname "$0")/.."
S=$1; shift
A() { adb -s "$S" "$@"; }
PLUGIN=org.ganimede.suggestions
CALLER=$PLUGIN.caller
PLUGIN_APK=build/outputs/apk/debug/GanimedeSuggestions-debug.apk
PLUGIN_TEST_APK=build/outputs/apk/androidTest/debug/GanimedeSuggestions-debug-androidTest.apk
CALLER_APK=caller/build/outputs/apk/debug/caller-debug.apk
CALLER_TEST_APK=caller/build/outputs/apk/androidTest/debug/caller-debug-androidTest.apk
for f in "$PLUGIN_APK" "$PLUGIN_TEST_APK" "$CALLER_APK" "$CALLER_TEST_APK"; do
  [ -f "$f" ] || { echo "no $f: build it (see the top of $0)" >&2; exit 1; }
done
UTIL_DIR=build/outputs/androidTestUtil
ORCHESTRATOR_APK=$(find "$UTIL_DIR" -maxdepth 1 -type f -name 'orchestrator-*.apk' -print -quit)
TEST_SERVICES_APK=$(find "$UTIL_DIR" -maxdepth 1 -type f -name 'test-services-*.apk' -print -quit)
[ -n "$ORCHESTRATOR_APK" ] && [ -n "$TEST_SERVICES_APK" ] \
  || { echo "no Orchestrator APKs in $UTIL_DIR: build assembleDebugAndroidTest" >&2; exit 1; }
sdk=$(A shell getprop ro.build.version.sdk | tr -d '\r')
queryable=(); [ "$sdk" -ge 30 ] && queryable=(--force-queryable) # the flag is Android 11's
# 1.5+ changed signing key; a snapshot may still hold an older, non-upgradable copy.
A uninstall androidx.test.services >/dev/null 2>&1 || true
A uninstall androidx.test.orchestrator >/dev/null 2>&1 || true
A install "${queryable[@]}" -g -r -t "$TEST_SERVICES_APK" >/dev/null
A install "${queryable[@]}" -r -t "$ORCHESTRATOR_APK" >/dev/null
# Non-Gradle execution must grant TestStorage the shared output directory access that AGP normally grants.
[ "$sdk" -lt 30 ] || A shell appops set androidx.test.services MANAGE_EXTERNAL_STORAGE allow
# The caller's tests install these two (CallerProviderTest)
foreign=$(mktemp -d)
tools/resign.sh "$PLUGIN_APK" "$foreign/foreign.apk"
A push "$PLUGIN_APK" /data/local/tmp/ganimede-suggestions.apk >/dev/null
A push "$foreign/foreign.apk" /data/local/tmp/ganimede-suggestions-foreign.apk >/dev/null
rm -rf "$foreign"
scales=$(for k in window_animation_scale transition_animation_scale animator_duration_scale; do A shell settings get global $k | tr -d '\r'; done | xargs)
restore() {
  local k v; set -- $scales
  A uninstall $PLUGIN >/dev/null 2>&1 || true
  A uninstall $CALLER >/dev/null 2>&1 || true
  A shell rm -f /data/local/tmp/ganimede-suggestions.apk /data/local/tmp/ganimede-suggestions-foreign.apk
  for k in window_animation_scale transition_animation_scale animator_duration_scale; do
    v=$1; shift; if [ "$v" = null ]; then A shell settings delete global $k >/dev/null; else A shell settings put global $k "$v"; fi
  done
}
trap restore EXIT
trap 'exit 1' INT TERM # a stopped run puts the animations back too
for k in window_animation_scale transition_animation_scale animator_duration_scale; do A shell settings put global $k 0; done
# a class filter leaves a run without its tests at OK (0 tests); without one every run must have some
ok='^OK \([1-9][0-9]* tests?\)'; case " $* " in *" -e class "*) ok='^OK \([0-9]+ tests?\)' ;; esac
# run TARGET [am instrument args]: the tests of TARGET's test APK; status 0 only on an OK result line
run() {
  local target=$1 services_path log; shift
  services_path=$(A shell pm path androidx.test.services | tr -d '\r' | sed -n 's/^package://p')
  [ -n "$services_path" ] || { echo "androidx.test.services is not installed" >&2; return 1; }
  A logcat -c
  # tee: the progress shows while it runs, so a run stopped by the job's timeout still says which test hung
  log=$(mktemp)
  A shell CLASSPATH="$services_path" app_process / androidx.test.services.shellexecutor.ShellMain \
    am instrument -w --no-window-animation -e timeout_msec 180000 "$@" \
    -e targetInstrumentation $target.test/androidx.test.runner.AndroidJUnitRunner \
    -e clearPackageData true -e useTestStorageService true androidx.test.orchestrator/.AndroidTestOrchestrator | tr -d '\r' | tee "$log"
  local s=0; grep -qE "$ok" "$log" || s=1; rm -f "$log"; return $s
}
status=0
for i in $(seq "${REPEAT:-1}"); do
  echo "run $i/${REPEAT:-1}, plugin:"
  # the caller's tests (REPEAT) or a stopped run may leave the re-signed copy: -r over another signature fails
  A uninstall $PLUGIN >/dev/null 2>&1 || true
  A install -r -t "$PLUGIN_APK" >/dev/null
  A install -r -t "$PLUGIN_TEST_APK" >/dev/null
  if [ "${LIVE:-}" = 1 ]; then live=(-e annotation $PLUGIN.Live); else live=(-e notAnnotation $PLUGIN.Live); fi
  run $PLUGIN "${live[@]}" "$@" || { status=1; break; }
  [ "${LIVE:-}" != 1 ] || continue
  echo "run $i/${REPEAT:-1}, caller:"
  # the caller comes first and holds the permission before the plugin defines it, as Ganimede may
  A uninstall $PLUGIN >/dev/null 2>&1 || true
  A uninstall $CALLER >/dev/null 2>&1 || true
  A install -r -t "$CALLER_APK" >/dev/null
  A install -r -t "$CALLER_TEST_APK" >/dev/null
  run $CALLER "$@" || { status=1; break; }
done
[ $status = 0 ] && exit 0
# what a crash or a failed test leaves: the stack traces, and the runner's own lines
A logcat -d -b crash
A logcat -d -s TestRunner:* AndroidRuntime:* | tail -200
A logcat -d '*:W' | grep -v TestRunner | tail -150
exit 1
