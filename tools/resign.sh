#!/bin/sh
# tools/resign.sh <apk> <out apk>: <out apk> is <apk> signed with a throwaway key made here and deleted at once, so its
# signature matches no other app (the "fake plugin" of the caller's tests). apksigner from ANDROID_HOME or local.properties.
set -eu
in=${1:?usage: $0 <apk> <out apk>}
out=${2:?usage: $0 <apk> <out apk>}
sdk=${ANDROID_HOME:-$(sed -n 's/^sdk.dir=//p' "$(dirname "$0")/../local.properties" 2>/dev/null)}
apksigner=$(ls "$sdk"/build-tools/*/apksigner 2>/dev/null | sort -V | tail -1)
[ -x "$apksigner" ] || { echo "no apksigner under '$sdk' (set ANDROID_HOME)" >&2; exit 1; }
dir=$(mktemp -d)
trap 'rm -rf "$dir"' EXIT
keytool -genkeypair -keystore "$dir/throwaway.p12" -storetype PKCS12 -storepass throwaway -alias throwaway \
    -keyalg RSA -keysize 2048 -validity 1 -dname CN=throwaway >/dev/null 2>&1
"$apksigner" sign --v4-signing-enabled false --ks "$dir/throwaway.p12" --ks-pass pass:throwaway --out "$out" "$in"
