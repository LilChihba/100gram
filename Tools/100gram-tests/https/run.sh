#!/usr/bin/env bash
# No network by default. Optional argument: public GitHub example link for live transport smoke.
set -euo pipefail
root="$(cd "$(dirname "$0")/../../.." && pwd)"
out="$(mktemp -d)"
trap 'rm -rf "$out"' EXIT
compiler=(javac --release 8)
# Minimal JRE images may include the compiler module but not ct.sym for --release.
if ! command -v javac >/dev/null; then compiler=(java -m jdk.compiler/com.sun.tools.javac.Main -source 8 -target 8); fi
"${compiler[@]}" -encoding UTF-8 -d "$out" \
  "$root/TMessagesProj/src/main/java/org/telegram/messenger/hundredgram/PluginDownload.java" \
  "$root/Tools/100gram-tests/https/PluginDownloadTest.java"
java -cp "$out" org.telegram.messenger.hundredgram.PluginDownloadTest "$@"
