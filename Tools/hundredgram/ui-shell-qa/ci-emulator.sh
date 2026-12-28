#!/usr/bin/env bash
# Run only on an ephemeral GitHub-hosted Linux runner. Never reuse a phone/AVD.
set -euo pipefail
[[ "${GITHUB_ACTIONS:-}" == true && "${RUNNER_ENVIRONMENT:-}" == github-hosted ]]
: "${ANDROID_HOME:?}" "${HG_LAB_APK:?}" "${GITHUB_RUN_ID:?}"
python3 Tools/hundredgram/ui-shell-qa/verify-localization.py "$HG_LAB_APK"
export ANDROID_AVD_HOME="$RUNNER_TEMP/hg-avd-home"
mkdir -p "$ANDROID_AVD_HOME" "$RUNNER_TEMP/hg-ui"

emu="$ANDROID_HOME/emulator/emulator"
sdkmanager --install 'emulator' 'platform-tools' 'system-images;android-33;default;x86_64'
sudo chmod a+rw /dev/kvm
# Host QEMU crashes must not create huge core files or reuse contaminated snapshots.
ulimit -c 0
export ANDROID_SERIAL=emulator-5560
adb start-server

emu_pid=
name=
stop_avd() {
  if [[ -n "$emu_pid" ]]; then
    kill "$emu_pid" 2>/dev/null || true
    wait "$emu_pid" 2>/dev/null || true
    emu_pid=
  fi
  if [[ -n "$name" ]]; then
    avdmanager delete avd --name "$name" >/dev/null || return 90
    name=
  fi
}
trap stop_avd EXIT

# Every scenario gets its own process + disk. Keep the one exact build, never cache
# or upload its APK. A second attempt is allowed solely after a host SIGSEGV.
apk_sha=$(sha256sum "$HG_LAB_APK")
start_avd() {
  local scenario=$1 attempt=$2
  if adb -s "$ANDROID_SERIAL" get-state 2>/dev/null; then
    echo 'Refusing existing target'; return 90
  fi
  name="hg-ui-$GITHUB_RUN_ID-$GITHUB_RUN_ATTEMPT-$scenario-$attempt"
  echo no | avdmanager create avd --name "$name" --package 'system-images;android-33;default;x86_64' --device 'pixel_2' || return 90
  "$emu" -avd "$name" -port 5560 -no-window -no-snapshot -no-boot-anim -no-audio -gpu swiftshader_indirect -memory 2048 > "$RUNNER_TEMP/hg-qemu-$scenario-$attempt.log" 2>&1 &
  emu_pid=$!
  timeout 240 adb -s "$ANDROID_SERIAL" wait-for-device || return 86
  for i in {1..100}; do
    kill -0 "$emu_pid" 2>/dev/null || return 86
    [[ "$(adb -s "$ANDROID_SERIAL" shell getprop sys.boot_completed | tr -d '\r')" != 1 ]] || break
    sleep 2
  done
  [[ "$(adb -s "$ANDROID_SERIAL" shell getprop sys.boot_completed | tr -d '\r')" == 1 ]] || return 86
  [[ "$(adb -s "$ANDROID_SERIAL" emu avd name | head -1 | tr -d '\r')" == "$name" ]] || return 90
}

run_stage() {
  local stage=$1
  local attempt rc qrc
  for attempt in 1 2; do
    [[ "$apk_sha" == "$(sha256sum "$HG_LAB_APK")" ]] || return 90
    rc=0
    start_avd "$stage" "$attempt" || rc=$?
    if [[ $rc -eq 0 ]]; then
      python3 Tools/hundredgram/ui-shell-qa/smoke.py --stage "$stage" --serial "$ANDROID_SERIAL" --avd "$name" --apk "$HG_LAB_APK" --out "$RUNNER_TEMP/hg-ui" || rc=$?
    fi
    qrc=0
    if [[ -n "$emu_pid" ]] && ! kill -0 "$emu_pid" 2>/dev/null; then
      wait "$emu_pid" || qrc=$?
      emu_pid=
    fi
    stop_avd || return 90
    if [[ $rc -eq 86 && $qrc -eq 139 && $attempt -eq 1 ]]; then
      echo "HOST emulator SIGSEGV interrupted $stage; retrying exact APK on a newly-created disposable AVD."
      continue
    fi
    return "$rc"
  done
}

failed=()
for stage in entry manager navigation light dark accent large-ru rtl-ar profile-empty profile-metadata; do
  rc=0
  run_stage "$stage" || rc=$?
  if [[ $rc -eq 90 ]]; then
    echo "Fatal setup/isolation failure ($stage); stopping all testing."
    exit "$rc"
  elif [[ $rc -ne 0 ]]; then
    echo "Scenario did not pass: $stage, exit $rc"
    failed+=("$stage")
  fi
done
if (( ${#failed[@]} )); then
  printf 'Failed isolated stages: %s\n' "${failed[*]}"
  exit 1
fi
