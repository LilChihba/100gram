#!/usr/bin/env bash
# Run only on an ephemeral GitHub-hosted Linux runner. Never reuse a phone/AVD.
set -euo pipefail
[[ "${GITHUB_ACTIONS:-}" == true && "${RUNNER_ENVIRONMENT:-}" == github-hosted ]]
: "${ANDROID_HOME:?}" "${HG_LAB_APK:?}" "${GITHUB_RUN_ID:?}"
python3 Tools/hundredgram/ui-shell-qa/verify-localization.py "$HG_LAB_APK"
export ANDROID_AVD_HOME="$RUNNER_TEMP/hg-avd-home"
mkdir -p "$ANDROID_AVD_HOME" "$RUNNER_TEMP/hg-ui"
name="hg-ui-$GITHUB_RUN_ID-$GITHUB_RUN_ATTEMPT"
emu="$ANDROID_HOME/emulator/emulator"
sdkmanager --install 'emulator' 'platform-tools' 'system-images;android-33;default;x86_64'
sudo chmod a+rw /dev/kvm
echo no | avdmanager create avd --name "$name" --package 'system-images;android-33;default;x86_64' --device 'pixel_2'
export ANDROID_SERIAL=emulator-5560
adb start-server
if adb -s "$ANDROID_SERIAL" get-state 2>/dev/null; then echo 'Refusing existing target'; exit 1; fi
"$emu" -avd "$name" -port 5560 -no-window -no-snapshot -no-boot-anim -no-audio -gpu swiftshader_indirect -memory 2048 > "$RUNNER_TEMP/hg-qemu.log" 2>&1 &
emu_pid=$!
trap 'kill "$emu_pid" 2>/dev/null || true' EXIT
timeout 240 adb -s "$ANDROID_SERIAL" wait-for-device
for i in {1..100}; do
  [[ "$(adb -s "$ANDROID_SERIAL" shell getprop sys.boot_completed | tr -d '\r')" != 1 ]] || break
  sleep 2
done
[[ "$(adb -s "$ANDROID_SERIAL" shell getprop sys.boot_completed | tr -d '\r')" == 1 ]]
[[ "$(adb -s "$ANDROID_SERIAL" emu avd name | head -1 | tr -d '\r')" == "$name" ]]
python3 Tools/hundredgram/ui-shell-qa/smoke.py --serial "$ANDROID_SERIAL" --avd "$name" --apk "$HG_LAB_APK" --out "$RUNNER_TEMP/hg-ui"
