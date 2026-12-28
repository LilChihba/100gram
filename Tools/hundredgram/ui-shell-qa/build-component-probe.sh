#!/usr/bin/env bash
# Build a standalone framework instrumentation APK, never part of production app.
# Only a credential-free GitHub hosted runner's fresh DEFAULT debug key is used.
set -euo pipefail
[[ "${GITHUB_ACTIONS:-}" == true && "${RUNNER_ENVIRONMENT:-}" == github-hosted ]]
: "${ANDROID_HOME:?}" "${RUNNER_TEMP:?}"
here="$(cd "$(dirname "$0")" && pwd)"
work="$RUNNER_TEMP/hg-component-probe"
tools="$ANDROID_HOME/build-tools/36.0.0"
jar="$ANDROID_HOME/platforms/android-36/android.jar"
mode="${1:-}"
mkdir -p "$work"
if [[ "$mode" == --compile ]]; then
    # Compile before expensive native app build: immediate SDK/toolchain error if test source is invalid.
    mkdir -p "$work/classes" "$work/dex"
    javac -encoding UTF-8 -source 8 -target 8 -classpath "$jar" \
        -d "$work/classes" "$here/component-probe/UiProbe.java"
    mapfile -t classfiles < <(find "$work/classes" -name '*.class' -type f)
    (( ${#classfiles[@]} > 0 ))
    "$tools/d8" --min-api 23 --lib "$jar" --output "$work/dex" "${classfiles[@]}"
    test -s "$work/dex/classes.dex"
    "$tools/aapt2" link -I "$jar" --manifest "$here/component-probe/AndroidManifest.xml" \
        -o "$work/raw.apk"
    zip -j -q "$work/raw.apk" "$work/dex/classes.dex"
    "$tools/zipalign" -f -p 4 "$work/raw.apk" "$work/aligned.apk"
    test -s "$work/aligned.apk"
    echo 'PASS independent Android framework instrumentation compiled and packaged (unsigned)'
elif [[ "$mode" == --sign ]]; then
    # Gradle generated the standard debug key on this new public runner.
    # Never use a supplied key, user credential, production signing config or APK upload.
    target="${2:?exact neutral app APK}"
    key="$HOME/.android/debug.keystore"
    test -s "$key"; test -s "$target"; test -s "$work/aligned.apk"
    "$tools/apksigner" sign --ks "$key" --ks-key-alias androiddebugkey \
        --ks-pass pass:android --key-pass pass:android --v4-signing-enabled false \
        --out "$work/probe.apk" "$work/aligned.apk"
    cert() {
        "$tools/apksigner" verify --print-certs "$1" | sed -n 's/^Signer #1 certificate SHA-256 digest: //p'
    }
    app_cert="$(cert "$target")"
    probe_cert="$(cert "$work/probe.apk")"
    [[ "$app_cert" =~ ^[a-fA-F0-9]{64}$ && "$app_cert" == "$probe_cert" ]]
    echo 'PASS separate instrumentation APK carries the same fresh debug certificate as the exact lab app'
else
    echo 'Usage: build-component-probe.sh --compile | --sign <neutral.apk>'
    exit 90
fi
