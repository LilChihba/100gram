"""Run from any directory: python3 Tools/hundredgram/test_examples_brand.py"""
from pathlib import Path
import json
import re
import struct
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
A = "{http://schemas.android.com/apk/res/android}"
T = "{http://schemas.android.com/tools}"


def checks(read):
    expected = {"welcome": ("ui.card", "cards"), "quick-replies": ("draft.snippet", "snippets")}
    for filename, (cap, key) in expected.items():
        local = read(f"examples/{filename}.100gram")
        assert local == read(f"TMessagesProj/src/main/assets/hundredgram/{filename}.100gram"), filename
        assert len(local) <= 65536
        def unique(pairs):
            obj = dict(pairs)
            assert len(obj) == len(pairs)
            return obj
        m = json.loads(local.decode("utf8"), object_pairs_hook=unique)
        assert set(m) == {"schemaVersion", "id", "version", "name", "description", "capabilities", key}
        assert m["schemaVersion"] == m["version"] == 1
        if filename == "welcome":
            assert m["name"] == "Знакомство с 100Gram"
        assert re.fullmatch(r"[a-z][a-z0-9._-]{2,63}", m["id"])
        assert m["capabilities"] == [cap] and 1 <= len(m[key]) <= 8
        for item in m[key]:
            assert set(item) == {"title", "text"} and item["title"].strip() and item["text"].strip()
            assert len(item["title"].encode("utf-16-le")) <= 160
            assert len(item["text"].encode("utf-16-le")) <= 4096
    for filename in ("TabBlur-Classic", "Mint", "QuickNote"):
        data = read(f"examples/{filename}.100gram")
        assert data == read(f"TMessagesProj/src/main/assets/hundredgram/{filename}.100gram")
        assert json.loads(data)["schemaVersion"] == 2
    manager = read("TMessagesProj/src/main/java/org/telegram/ui/hundredgram/PluginManagerActivity.java")
    assert b'"hundredgram/TabBlur-Classic.100gram"' in manager
    assert b'"hundredgram/TabBlur.100gram"' not in manager
    base = "TMessagesProj/src/main/res/"
    # Resolve each real production qualifier; drawable names alone cannot prove
    # a legacy launcher does not accidentally select the old anydpi vector.
    def png(path, edge, opaque=False):
        data = read(base + path)
        assert data[:8] == b"\x89PNG\r\n\x1a\n" and data[12:16] == b"IHDR", path
        assert struct.unpack_from(">II", data, 16) == (edge, edge), path
        # A true RGB bitmap cannot bring back the transparent outer ring
        # (or a palette transparency chunk). Themed icon still uses alpha.
        if opaque:
            assert data[25] == 2, path
            pos = 8
            while pos < len(data):
                count = struct.unpack_from(">I", data, pos)[0]
                assert data[pos+4:pos+8] != b"tRNS", path
                pos += 12 + count
            assert pos == len(data), path

    for dpi, legacy, layer in [
        ("mdpi", 48, 108), ("hdpi", 72, 162), ("xhdpi", 96, 216),
        ("xxhdpi", 144, 324), ("xxxhdpi", 192, 432),
    ]:
        png(f"mipmap-{dpi}/hundredgram_launcher.png", legacy, opaque=True)
        png(f"drawable-{dpi}/hundredgram_mark.png", layer, opaque=True)
    assert not (ROOT / base / "mipmap-anydpi/hundredgram_launcher.xml").exists()
    png("drawable-nodpi/hundredgram_themed.png", 432)
    for api in (26, 33):
        icon = ET.fromstring(read(base + f"mipmap-anydpi-v{api}/hundredgram_launcher.xml"))
        assert icon.tag == "adaptive-icon"
        assert icon.find("background").get(A + "drawable") == "@drawable/hundredgram_tile"
        assert icon.find("foreground").get(A + "drawable") == "@drawable/hundredgram_mark"
        if api == 33:
            assert icon.find("monochrome").get(A + "drawable") == "@drawable/hundredgram_themed"
        else:
            assert icon.find("monochrome") is None
    bg = ET.fromstring(read(base + "drawable/hundredgram_tile.xml"))
    assert bg.tag == "shape" and re.fullmatch(r"#[a-fA-F0-9]{6}", bg.find("solid").get(A + "color"))
    ui = "TMessagesProj/src/main/java/org/telegram/ui/"
    assert b"R.mipmap.hundredgram_launcher" in read(ui + "SettingsActivity.java")
    hub = read(ui + "HundredGramSettingsActivity.java")
    assert b"setImageResource(R.mipmap.hundredgram_launcher)" in hub
    assert b"setImageResource(R.drawable.hundredgram_mark)" not in hub
    label = ET.fromstring(read(base + "values/hundredgram_brand.xml")).find("string")
    assert label.get("name") == "hundredgram_app_name" and label.text == "100Gram"
    for variant in ["afatDebug", "afatStandalone"]:
        app = ET.fromstring(read("TMessagesProj_AppStandalone/src/" + variant + "/AndroidManifest.xml")).find("application")
        assert app.get(A + "label") == "@string/hundredgram_app_name"
        assert app.get(A + "icon") == app.get(A + "roundIcon") == "@mipmap/hundredgram_launcher"
        aliases = app.findall("activity-alias")
        assert len(aliases) == 5
        for alias in aliases:
            # Aliases inherit the app label, rather than a separate translated Telegram label.
            assert alias.get(A + "label") in (None, "@string/hundredgram_app_name")
            assert alias.get(A + "icon") == alias.get(A + "roundIcon") == "@mipmap/hundredgram_launcher"
    base_manifest = ET.fromstring(read("TMessagesProj/src/main/AndroidManifest.xml"))
    base_app = base_manifest.find("application")
    launch = [item for item in base_app.findall("activity")
              if item.get(A + "name") == "org.telegram.ui.LaunchActivity"]
    assert len(launch) == 1 and launch[0].get(A + "label") in (None, "@string/hundredgram_app_name")
    launcher_aliases = [item for item in base_app.findall("activity-alias")
                        if item.get(A + "name", "").endswith("Icon")]
    assert len(launcher_aliases) == 6 and all(item.get(A + "label") in
               (None, "@string/hundredgram_app_name") for item in launcher_aliases)
    assert b"APP_PACKAGE=org.lilchihba.hundredgram" in read("gradle.properties").splitlines()


if __name__ == "__main__":
    checks(lambda relative: (ROOT / relative).read_bytes())
    print("Plugin examples and standalone branding source checks passed.")
