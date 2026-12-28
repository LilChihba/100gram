#!/usr/bin/env bash
# Standalone Android framework instrumentation; never part of production app.
# A dedicated disposable test key signs both credential-free APKs in the hosted runner.
set -euo pipefail
[[ "${GITHUB_ACTIONS:-}" == true && "${RUNNER_ENVIRONMENT:-}" == github-hosted ]]
: "${ANDROID_HOME:?}" "${RUNNER_TEMP:?}"
here="$(cd "$(dirname "$0")" && pwd)"
work="$RUNNER_TEMP/hg-component-probe"
tools="$ANDROID_HOME/build-tools/36.0.0"
jar="$ANDROID_HOME/platforms/android-36/android.jar"
mode="${1:-}"
key="$work/neutral-lab.p12"
mkdir -p "$work"
[[ -x "$tools/apksigner" && -x "$tools/aapt2" ]] || { echo "Missing public Android signing/package tools"; exit 90; }
need() {
    [[ -s "$1" ]] || { echo "Missing expected disposable build input: $2"; exit 90; }
}
cert() {
    "$tools/apksigner" verify --print-certs "$1" | sed -n 's/^Signer #1 certificate SHA-256 digest: //p'
}
sign_lab() {
    "$tools/apksigner" sign --ks "$key" --ks-key-alias androiddebugkey \
        --ks-pass pass:android --key-pass pass:android --v4-signing-enabled false \
        --out "$2" "$1"
}
if [[ "$mode" == --compile ]]; then
    # Compile before expensive native app build: immediate SDK/toolchain error if test source is invalid.
    mkdir -p "$work/classes" "$work/dex"
    javac -encoding UTF-8 -source 8 -target 8 -classpath "$jar" \
        -d "$work/classes" "$here/component-probe/UiProbe.java"
    mapfile -t classfiles < <(find "$work/classes" -name '*.class' -type f)
    (( ${#classfiles[@]} > 0 ))
    "$tools/d8" --min-api 23 --lib "$jar" --output "$work/dex" "${classfiles[@]}"
    need "$work/dex/classes.dex" "instrumentation classes.dex"
    "$tools/aapt2" link -I "$jar" --manifest "$here/component-probe/AndroidManifest.xml" \
        -o "$work/raw.apk"
    zip -j -q "$work/raw.apk" "$work/dex/classes.dex"
    "$tools/zipalign" -f -p 4 "$work/raw.apk" "$work/aligned.apk"
    need "$work/aligned.apk" "aligned standalone instrumentation APK"
    [[ ! -e "$key" ]] || { echo 'Refusing reused lab key'; exit 90; }
    # This is NOT a user, project or Gradle cached signing key.
    # Fresh throwaway key, public test password, runner-temp only, never uploaded.
    keytool -genkeypair -noprompt -storetype PKCS12 -keystore "$key" \
        -storepass android -keypass android -alias androiddebugkey \
        -keyalg RSA -keysize 2048 -validity 2 -dname 'CN=100Gram disposable neutral QA' >/dev/null
    need "$key" "fresh disposable lab signing key"
    sign_lab "$work/aligned.apk" "$work/probe.apk"
    probe_cert="$(cert "$work/probe.apk")"
    [[ "$probe_cert" =~ ^[a-fA-F0-9]{64}$ ]] || { echo 'Probe signature verification failed'; exit 90; }
    echo 'PASS independent Android framework instrumentation compiled and signed with fresh lab-only certificate'
elif [[ "$mode" == --sign ]]; then
    target="${2:?exact neutral app APK}"
    need "$key" "fresh lab key from independent compile step"
    need "$target" "exact credential-free debug target APK"
    need "$work/probe.apk" "signed independent instrumentation APK"
    # Gradle debug key location varies across runner images. Re-sign the exact no-secrets
    # debug APK with the same throwaway lab key; compare every non-signature ZIP entry,
    # including Android resources/dex/native libraries, before invoking any emulator.
    sign_lab "$target" "$work/neutral-target.apk"
    app_cert="$(cert "$work/neutral-target.apk")"
    probe_cert="$(cert "$work/probe.apk")"
    [[ "$app_cert" =~ ^[a-fA-F0-9]{64}$ && "$app_cert" == "$probe_cert" ]] ||
        { echo 'Disposable target/probe certificate mismatch'; exit 90; }
    python3 "$here/verify_apk_content.py" "$target" "$work/neutral-target.apk"
    badging="$("$tools/aapt2" dump badging "$work/neutral-target.apk")"
    grep -Eq "^package: name='org\.lilchihba\.hundredgram\.web'([[:space:]]|$)" <<<"$badging" ||
        { echo 'Unexpected re-signed target package'; exit 90; }
    grep -qx 'application-debuggable' <<<"$badging" ||
        { echo 'Refusing re-signed target which is not debuggable'; exit 90; }
    echo 'PASS actual re-signed package id and debuggable target'
    echo 'PASS isolated target/probe share one fresh runner-only certificate'
else
    echo 'Usage: build-component-probe.sh --compile | --sign <neutral.apk>'
    exit 90
fi
