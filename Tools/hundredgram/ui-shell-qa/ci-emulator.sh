#!/usr/bin/env bash
# Run only on an ephemeral GitHub-hosted Linux runner. Never reuse a phone/AVD.
set -euo pipefail
[[ "${GITHUB_ACTIONS:-}" == true && "${RUNNER_ENVIRONMENT:-}" == github-hosted ]]
: "${ANDROID_HOME:?}" "${HG_LAB_APK:?}" "${GITHUB_RUN_ID:?}"
bash Tools/hundredgram/ui-shell-qa/build-component-probe.sh --sign "$HG_LAB_APK"
# The two disposable APKs share the same fresh lab certificate; non-signature
# app entry hashes have already been compared against the exact native build.
export HG_LAB_APK="$RUNNER_TEMP/hg-component-probe/neutral-target.apk"
python3 Tools/hundredgram/ui-shell-qa/verify-localization.py "$HG_LAB_APK"
probe_apk="$RUNNER_TEMP/hg-component-probe/probe.apk"
export ANDROID_AVD_HOME="$RUNNER_TEMP/hg-avd-home"
mkdir -p "$ANDROID_AVD_HOME" "$RUNNER_TEMP/hg-ui"

emu="$ANDROID_HOME/emulator/emulator"
sdkmanager --install 'emulator' 'platform-tools' 'system-images;android-33;default;x86_64'
sudo chmod a+rw /dev/kvm
# Host QEMU crashes must not create huge core files or reuse contaminated snapshots.
ulimit -c 0
export ANDROID_SERIAL=emulator-5560
adb start-server
# Prefer the supported direct software renderer when this installed emulator advertises it.
# No production renderer shortcut; the actual framework/app still draws every pixel.
gpu_help="$("$emu" -help-gpu 2>&1 || true)"
gpu_mode=swiftshader_indirect
if grep -Eq '(^|[[:space:],])swiftshader([[:space:],:)]|$)' <<<"$gpu_help"; then
  gpu_mode=swiftshader
fi
echo "Disposable Android emulator GPU backend: $gpu_mode"

emu_pid=
name=
stop_avd() {
  if [[ -n "$emu_pid" ]]; then
    kill "$emu_pid" 2>/dev/null || true
    for _ in {1..20}; do
      kill -0 "$emu_pid" 2>/dev/null || break
      sleep .25
    done
    if kill -0 "$emu_pid" 2>/dev/null; then kill -KILL "$emu_pid" 2>/dev/null || true; fi
    wait "$emu_pid" 2>/dev/null || true
    emu_pid=
  fi
  if [[ -n "$name" ]]; then
    avdmanager delete avd --name "$name" >/dev/null || return 90
    name=
  fi
  # Only the exact lab serial; do not touch any other device or ADB server.
  for _ in {1..25}; do
    adb devices | grep -Eq "^$ANDROID_SERIAL[[:space:]]" || return 0
    sleep .4
  done
  echo "Disposable AVD serial did not disconnect"
  return 90
}
trap stop_avd EXIT

# Every scenario gets its own process + disk. Keep the one exact build, never cache
# or upload its APK. Retry only when an ADB transport failure is established.
apk_sha=$(sha256sum "$HG_LAB_APK")
start_avd() {
  local scenario=$1 attempt=$2
  if adb devices | grep -Eq "^$ANDROID_SERIAL[[:space:]]"; then
    echo 'Refusing existing target'; return 90
  fi
  name="hg-ui-$GITHUB_RUN_ID-$GITHUB_RUN_ATTEMPT-$scenario-$attempt"
  echo no | avdmanager create avd --name "$name" --package 'system-images;android-33;default;x86_64' --device 'pixel_2' || return 90
  "$emu" -avd "$name" -port 5560 -no-window -no-snapshot -no-boot-anim -no-audio -gpu "$gpu_mode" -memory 3072 -cores 2 > "$RUNNER_TEMP/hg-qemu-$scenario-$attempt.log" 2>&1 &
  emu_pid=$!
  timeout 240 adb -s "$ANDROID_SERIAL" wait-for-device || return 86
  for i in {1..100}; do
    kill -0 "$emu_pid" 2>/dev/null || return 86
    [[ "$(adb -s "$ANDROID_SERIAL" shell getprop sys.boot_completed | tr -d '\r')" != 1 ]] || break
    sleep 2
  done
  if [[ "$(adb -s "$ANDROID_SERIAL" shell getprop sys.boot_completed | tr -d '\r')" != 1 ]]; then
    [[ "$(timeout 8 adb -s "$ANDROID_SERIAL" get-state 2>/dev/null)" == device ]] && return 1
    return 86
  fi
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
      python3 Tools/hundredgram/ui-shell-qa/smoke.py --stage "$stage" --serial "$ANDROID_SERIAL" --avd "$name" --apk "$HG_LAB_APK" --probe-apk "$probe_apk" --out "$RUNNER_TEMP/hg-ui" || rc=$?
    fi
    qrc=0
    if [[ $rc -eq 87 ]]; then
      # UIAutomator timed out while immediate ADB get-state still said device.
      # Old exact logs showed subsequent QEMU SIGSEGV. Prove a host fault before
      # stopping QEMU ourselves; a live/reachable hierarchy stall stays RED.
      local consecutive_offline=0
      echo "Reachable UIAutomator timeout; checking host process and transport before cleanup."
      for _ in {1..10}; do
        if [[ -n "$emu_pid" ]] && ! kill -0 "$emu_pid" 2>/dev/null; then
          wait "$emu_pid" || qrc=$?
          emu_pid=
          break
        fi
        if [[ "$(timeout 4 adb -s "$ANDROID_SERIAL" get-state 2>/dev/null || true)" != device ]]; then
          consecutive_offline=$((consecutive_offline+1))
        else
          consecutive_offline=0
        fi
        if (( consecutive_offline >= 2 )); then break; fi
        sleep 2
      done
      if [[ $qrc -eq 139 || $consecutive_offline -ge 2 ]]; then
        rc=86
        echo "Confirmed host SIGSEGV/transport loss after hierarchy timeout (qrc=$qrc, offline checks=$consecutive_offline)."
      else
        rc=1
        echo "Unresolved hierarchy timeout, no confirmed host SIGSEGV/transport loss; no retry."
      fi
    fi
    if [[ $rc -eq 86 ]]; then
      # Python only returns 86 after explicit adb transport errors or a timed-out
      # command followed by confirmed unreachability. Boot wait may also lose transport.
      # Give adb a bounded chance to respond to diagnose transient loss, but never
      # resume an interrupted UI action or reuse this AVD/container state.
      if [[ "$(timeout 8 adb -s "$ANDROID_SERIAL" get-state 2>/dev/null)" == device ]]; then
        echo "ADB returned after an explicit transport interruption ($stage attempt $attempt)."
      else
        echo "ADB transport unavailable ($stage attempt $attempt)."
        sleep 2
      fi
    fi
    if [[ -n "$emu_pid" ]] && ! kill -0 "$emu_pid" 2>/dev/null; then
      wait "$emu_pid" || qrc=$?
      emu_pid=
    fi
    stop_avd || return 90
    if [[ $rc -eq 86 && $attempt -eq 1 ]]; then
      echo "Transport interrupted $stage; host launch-process status $qrc (0 also includes still alive). Retrying exact APK once on a newly-created AVD."
      continue
    fi
    return "$rc"
  done
}

# A one-time recheck may reuse previously passed results only on exact unchanged
# product sources, as validated by the workflow. All future builds run all stages.
case "${HG_UI_SUITE:-all}" in
  all) stages=(entry manager component-probe navigation peer-profile profile-empty profile-estimate dark light accent large-ru rtl-ar peer-profile-rtl profile-metadata) ;;
  # The release candidate explicitly uses actual native component instrumentation
  # for QR/calendar layout and music. Full peer/rich signed-style relaunch is an
  # exploratory authless fixture with known failures, not marked as passed here.
  release-v9) stages=(entry manager component-probe profile-empty profile-estimate dark navigation light accent large-ru rtl-ar) ;;
  # Targeted follow-up of the inherited search Back fix and confirmed QEMU host faults.
  release-back-recheck) stages=(dark navigation light accent) ;;
  v3-recheck) stages=(profile-metadata dark navigation light accent large-ru) ;;
  *) echo "Invalid scenario selection"; exit 90 ;;
esac
failed=()
for stage in "${stages[@]}"; do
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
