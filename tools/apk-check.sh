#!/bin/sh
# Release APK check (from Ganimede's tools/fdroid/apk-check.sh, issue 272; CONTRACT.md §1-2):
#  - no META-INF/version-control-info.textproto: AGP writes the git revision there, so F-Droid's build from the tag would
#    never match the signed APK byte for byte;
#  - android.permission.INTERNET is the only permission it asks for;
#  - it defines org.ganimede.suggestions.permission.USE as signature and sets it on the provider, which carries both icons;
#  - every exported component asks for that permission;
#  - no cleartext traffic, no backup;
#  - WebView sends Google neither usage metrics nor the addresses of the pages (Safe Browsing);
#  - no launchable activity: the plugin never shows among the apps.
# Usage: tools/apk-check.sh <release apk>   (aapt2 from ANDROID_HOME, or from sdk.dir in local.properties)
apk=${1:?usage: $0 <release apk>}
sdk=${ANDROID_HOME:-$(sed -n 's/^sdk.dir=//p' "$(dirname "$0")/../local.properties" 2>/dev/null)}
aapt2=$(ls "$sdk"/build-tools/*/aapt2 2>/dev/null | sort -V | tail -1)
[ -x "$aapt2" ] || { echo "FAIL: no aapt2 under '$sdk' (set ANDROID_HOME)"; exit 1; }
entries=$(unzip -Z1 "$apk") || { echo "FAIL: $apk is not a readable APK"; exit 1; }
rc=0
fail() { echo "FAIL: $apk $*"; rc=1; }

printf '%s\n' "$entries" | grep -qx 'META-INF/version-control-info.textproto' \
    && fail "contains META-INF/version-control-info.textproto (vcsInfo.include false in the release build type)"

asked=$("$aapt2" dump permissions "$apk" | sed -n "s/^uses-permission.*: name='\([^']*\)'.*/\1/p" | sort -u | tr '\n' ' ')
[ "$asked" = "android.permission.INTERNET " ] || fail "asks for: $asked(only android.permission.INTERNET)"

tree=$("$aapt2" dump xmltree --file AndroidManifest.xml "$apk")
# one line per attribute, prefixed with its element: "provider A: ...:permission(0x01010006)=..."
attrs=$(printf '%s\n' "$tree" | awk '/^ *E: /{e=$2} /^ *A: /{print e, $0}')
has() { printf '%s\n' "$attrs" | grep -q "$1"; }
use='"org.ganimede.suggestions.permission.USE"'
has "^permission .*:name(0x01010003)=$use" && has '^permission .*:protectionLevel(0x01010009)=0x00000002$' \
    || fail "does not define $use with protectionLevel signature"
has "^provider .*:permission(0x01010006)=$use" || fail "has no provider with android:permission=$use"
# PhotoActivity must carry the signature permission; LensActivity is internal.
photo=$(printf '%s\n' "$tree" | awk -v use="=$use" '
    function flush() { if (activity && name ~ /(^|\.)PhotoActivity$/ && guarded) found = 1 }
    /^ *E: / { flush(); activity = ($2 == "activity"); name = ""; guarded = 0 }
    /^ *A: / && activity {
        if ($0 ~ /:name\(0x01010003\)=/) { name = $0; sub(/.*:name\(0x01010003\)="/, "", name); sub(/".*/, "", name) }
        if (index($0, ":permission(0x01010006)" use)) guarded = 1
    }
    END { flush(); if (found) print "guarded" }')
[ "$photo" = guarded ] || fail "has no PhotoActivity with android:permission=$use"
# one line per exported component without the permission (attributes follow their element, before any child element)
open=$(printf '%s\n' "$tree" | awk -v use="=$use" '
    function flush() { if (c != "" && exported && !guarded) print c, name; c = "" }
    /^ *E: /{ e = $2; if (e ~ /^(activity|activity-alias|service|receiver|provider)$/) { flush(); c = e; name = "?"; exported = guarded = 0 } }
    /^ *A: / && e == c {
        if ($0 ~ /:name\(0x01010003\)=/) { name = $0; sub(/.*:name\(0x01010003\)=/, "", name); sub(/ .*/, "", name) }
        if ($0 ~ /:exported\(0x01010010\)=true$/) exported = 1
        if (index($0, ":permission(0x01010006)" use)) guarded = 1
    }
    END { flush() }')
[ -z "$open" ] || fail "exports without android:permission=$use: $(printf '%s\n' "$open" | tr '\n' ' ')"
has '^application .*:usesCleartextTraffic(0x010104ec)=false$' || fail "does not set android:usesCleartextTraffic=\"false\""
has '^application .*:allowBackup(0x01010280)=false$' || fail "does not set android:allowBackup=\"false\""
# meta NAME VALUE: "set" when the application carries <meta-data android:name=NAME android:value=VALUE>
meta() { printf '%s\n' "$tree" | awk -v want="$1" -v value="$2" '
    function flush() { if (meta && name == want && v == value) found = 1 }
    /^ *E: / { flush(); meta = ($2 == "meta-data"); name = ""; v = "" }
    /^ *A: / && meta {
        if ($0 ~ /:name\(0x01010003\)=/) { name = $0; sub(/.*:name\(0x01010003\)="/, "", name); sub(/".*/, "", name) }
        if ($0 ~ /:value\(0x01010024\)=/) { v = $0; sub(/.*:value\(0x01010024\)=/, "", v) }
    }
    END { flush(); if (found) print "set" }'; }
[ "$(meta android.webkit.WebView.MetricsOptOut true)" = set ] || fail "does not opt out of WebView metrics"
[ "$(meta android.webkit.WebView.EnableSafeBrowsing false)" = set ] || fail "does not turn off WebView's Safe Browsing"
lens_config=$(printf '%s\n' "$tree" | awk '
    function flush() { if (activity && name ~ /(^|\.)LensActivity$/ && config == "0x00000ff0") found = 1 }
    /^ *E: / { flush(); activity = ($2 == "activity"); name = ""; config = "" }
    /^ *A: / && activity {
        if ($0 ~ /:name\(0x01010003\)=/) { name = $0; sub(/.*:name\(0x01010003\)="/, "", name); sub(/".*/, "", name) }
        if ($0 ~ /:configChanges\(0x0101001f\)=/) { config = $0; sub(/.*=/, "", config) }
    }
    END { flush(); if (found) print "preserved" }')
[ "$lens_config" = preserved ] || fail "LensActivity does not preserve its session across configuration changes"
for icon in light dark; do
    has "^meta-data .*:name(0x01010003)=\"org.ganimede.suggestions.icon.$icon\"" || fail "has no meta-data org.ganimede.suggestions.icon.$icon"
done

launchable=$("$aapt2" dump badging "$apk" | grep '^launchable-activity')
[ -z "$launchable" ] || fail "has a launchable activity: $launchable"

[ $rc = 0 ] && echo "ok: $apk (no vcs info; only INTERNET; signature permission on every exported component; no cleartext, no backup; WebView metrics and Safe Browsing off; Lens session preserved; both icons; no launcher activity)"
exit $rc
