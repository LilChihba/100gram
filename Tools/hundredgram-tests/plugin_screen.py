#!/usr/bin/env python3
"""Screen contract. Pass --emulator SERIAL to exercise a clean test emulator, with the
100gram onboarding/number screen open. No account, plugin install, network, or external intent."""
import argparse
import pathlib
import re
import subprocess
import time
import xml.etree.ElementTree as ET

ROOT = pathlib.Path(__file__).resolve().parents[2]
SRC = ROOT / "TMessagesProj/src/main"
SCREEN = (SRC / "java/org/telegram/ui/hundredgram/PluginManagerActivity.java").read_text()


def resources():
    refs = set(re.findall(r"R\.string\.(plugin_ui_\w+)", SCREEN))
    langs = []
    for bucket in ("values", "values-ru"):
        nodes = ET.parse(SRC / f"res/{bucket}/plugin_ui.xml").getroot().findall("string")
        strings = {n.get("name"): n.text for n in nodes}
        assert len(strings) == len(nodes) and refs == set(strings) and all(strings.values())
        langs.append(strings)
    assert langs[1]["plugin_ui_engine"] == "Включить систему плагинов"
    return langs


def device(serial, langs):
    def shell(*args):
        return subprocess.check_output(["adb", "-s", serial, "shell", *args], timeout=15).decode().strip()

    if shell("getprop", "ro.kernel.qemu") != "1":
        raise RuntimeError("Run on a disposable Android emulator, not a physical device")

    pkg = "org.lilchihba.hundredgram.web"
    dumpfile = "/data/local/tmp/100gram-plugin-screen-test.xml"

    def snapshot():
        shell("uiautomator", "dump", dumpfile)
        return ET.fromstring(shell("cat", dumpfile)).findall(".//node")

    def find(labels, checked=None):
        for _ in range(5):
            for node in snapshot():
                if node.get("package") != pkg:
                    continue
                visible = {(node.get(k) or "").casefold() for k in ("text", "content-desc")}
                if not (visible & {label.casefold() for label in labels}):
                    continue
                if node.get("enabled") == "true" and (checked is None or node.get("checked") == str(checked).lower()):
                    return node
            time.sleep(.15)
        raise AssertionError(f"Missing visible control: {labels}, checked={checked}")

    def tap(node):
        x1, y1, x2, y2 = map(int, re.findall(r"-?\d+", node.get("bounds")))
        shell("input", "tap", str((x1+x2)//2), str((y1+y2)//2))

    def names(key):
        return {lang["plugin_ui_" + key] for lang in langs}

    # The unexported activity is deliberately not opened with am start.
    entry = find({"100gram · Plugins", "100gram · Плагины", *names("title")})
    tap(entry)
    toggle = find(names("engine"))
    assert toggle.get("class") == "android.widget.Switch" and toggle.get("checkable") == "true"
    start = toggle.get("checked") == "true"
    try:
        # Exercise both states, and require a persisted rerender before doing the next action.
        for value in (False, True):
            node = find(names("engine"))
            if (node.get("checked") == "true") != value:
                tap(node)
            find(names("engine"), value)
            if not value:
                tap(find(names("about_title")))
                tap(find(names("manage_paused")))
            # Import can be started without changing any install or sending anything.
            tap(find({"From GitHub link", "По ссылке GitHub"}))
            find({"Public GitHub file", "Публичный файл на GitHub"})
            for _ in range(2):  # Some IMEs consume the first Back before the dialog.
                shell("input", "keyevent", "KEYCODE_BACK")
                if any(n.get("content-desc") in names("engine") for n in snapshot()):
                    break
    finally:
        node = find(names("engine"))
        if (node.get("checked") == "true") != start:
            tap(node)
        find(names("engine"), start)
    tap(find({"Back", "Назад"}))
    print("Device: opened via onboarding, checked switch semantics/round trip, info, paused management, URL consent and back")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--emulator", metavar="SERIAL")
    args = parser.parse_args()
    langs = resources()
    print("Plugin screen: localized labels present, complete and used in both languages")
    if args.emulator:
        device(args.emulator, langs)
