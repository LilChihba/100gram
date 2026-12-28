"""Run from any directory: python3 Tools/hundredgram/test_examples_brand.py"""
from pathlib import Path
import json
import re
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
        assert re.fullmatch(r"[a-z][a-z0-9._-]{2,63}", m["id"])
        assert m["capabilities"] == [cap] and 1 <= len(m[key]) <= 8
        for item in m[key]:
            assert set(item) == {"title", "text"} and item["title"].strip() and item["text"].strip()
            assert len(item["title"].encode("utf-16-le")) <= 160
            assert len(item["text"].encode("utf-16-le")) <= 4096
    base = "TMessagesProj/src/main/res/"
    variants = ["mipmap-anydpi", "mipmap-anydpi-v26", "mipmap-anydpi-v33"]
    for directory in variants:
        icon = ET.fromstring(read(base + directory + "/hundredgram_launcher.xml"))
        if directory == variants[0]:
            assert icon.tag == "vector" and icon.findall("path")
        else:
            assert icon.tag == "adaptive-icon"
            assert icon.find("background").get(A + "drawable") == "@drawable/hundredgram_tile"
            assert icon.find("foreground").get(A + "drawable") == "@drawable/hundredgram_mark"
            if directory == variants[2]:
                assert icon.find("monochrome").get(A + "drawable") == "@drawable/hundredgram_mark"
    for drawable in ("mark", "tile"):
        assert ET.fromstring(read(base + f"drawable/hundredgram_{drawable}.xml")).findall("path")
    label = ET.fromstring(read(base + "values/hundredgram_brand.xml")).find("string")
    assert label.get("name") == "hundredgram_app_name" and label.text == "100gram"
    for variant in ["afatDebug", "afatStandalone"]:
        app = ET.fromstring(read("TMessagesProj_AppStandalone/src/" + variant + "/AndroidManifest.xml")).find("application")
        assert app.get(A + "label") == "@string/hundredgram_app_name"
        assert app.get(A + "icon") == app.get(A + "roundIcon") == "@mipmap/hundredgram_launcher"
        assert len(app.findall("activity-alias")) == 5
    assert b"APP_PACKAGE=org.lilchihba.hundredgram" in read("gradle.properties").splitlines()


if __name__ == "__main__":
    checks(lambda relative: (ROOT / relative).read_bytes())
    print("Both examples and standalone branding source checks passed.")
