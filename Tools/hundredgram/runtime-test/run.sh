#!/usr/bin/env bash
# Runs the actual runtime on a temporary filesystem. The shim only supplies Context's type.
set -eu
root="$(cd "$(dirname "$0")/../../.." && pwd)"
out="$(mktemp -d)"
trap 'rm -rf -- "$out"' EXIT
mkdir -p "$out/shim/android/content" "$out/classes" "$out/work"
printf '%s\n' 'package android.content; public abstract class Context { public abstract java.io.File getNoBackupFilesDir(); }' > "$out/shim/android/content/Context.java"
compiler=(javac)
if ! command -v javac >/dev/null; then compiler=(java -m jdk.compiler/com.sun.tools.javac.Main); fi
"${compiler[@]}" -encoding UTF-8 -source 8 -target 8 -Xlint:-options -d "$out/classes" \
    "$out/shim/android/content/Context.java" \
    "$root/TMessagesProj/src/main/java/org/telegram/messenger/hundredgram/PluginStore.java" \
    "$root/TMessagesProj/src/main/java/org/telegram/messenger/hundredgram/PluginExtensions.java" \
    "$root/TMessagesProj/src/main/java/org/telegram/messenger/hundredgram/PluginDocument.java" \
    "$root/TMessagesProj/src/main/java/org/telegram/messenger/hundredgram/TabBlurCurve.java" \
    "$root/Tools/hundredgram/runtime-test/ExtensionsTest.java" \
    "$root/Tools/hundredgram/runtime-test/PluginStoreTest.java"
java -cp "$out/classes" org.telegram.messenger.hundredgram.ExtensionsTest "$out/ext" "$root/examples"
java -cp "$out/classes" org.telegram.messenger.hundredgram.PluginStoreTest "$out/work"
