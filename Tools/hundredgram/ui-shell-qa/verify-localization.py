#!/usr/bin/env python3
"""Check the real built APK's localization assets, then exercise production lookup methods.

No device, account, network or credentials. Requires a JDK (the Android build already
needs one). Host adapters supply only Android containers/assets and the TL byte reader;
the generated resource-ID mapping and localization payloads come from the APK.
"""
import json
from pathlib import Path
import re
import struct
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET
import zipfile

ROOT = Path(__file__).resolve().parents[3]
RES = ROOT / "TMessagesProj/src/main/res"
APP_BUILD = ROOT / "TMessagesProj_AppStandalone/build/generated/telegramStrings/afatDebug"
TASK = ROOT / "buildSrc/src/main/kotlin/org/telegram/tasks/localization/HundredGramLocalizationInputs.kt"
SRC = ROOT / "TMessagesProj/src/main/java"

def check(ok, msg):
    if not ok:
        raise AssertionError(msg)

def hash32(s):
    out = 0
    # Resource names are ASCII; Java String.hashCode is calculated in UTF-16 code units.
    for ch in s:
        out = (31 * out + ord(ch)) & 0xFFFFFFFF
    return out

def strings(directory, split_files):
    result = {}
    for filename in split_files:
        path = RES / directory / filename
        if not path.exists():
            continue
        for node in ET.parse(path).getroot().findall("string"):
            name = node.attrib["name"]
            check(name not in result, "duplicate 100gram string: " + name)
            raw = "".join(node.itertext())
            result[name] = raw.replace("\\n", "\n").replace("\\", "").replace("&lt;", "<")
    return result

def unpack_strings(data):
    count, = struct.unpack_from("<I", data)
    offset = 4
    out = {}
    for _ in range(count):
        key, = struct.unpack_from("<I", data, offset)
        offset += 4
        length = data[offset]
        header = 1
        if length == 254:
            header = 4
            length = int.from_bytes(data[offset+1:offset+4], "little")
        elif length == 255:
            raise AssertionError("invalid TL string header")
        check(key not in out, "duplicate localization entry hash")
        out[key] = data[offset+header:offset+header+length].decode("utf-8")
        offset += (header + length + 3) & ~3
    check(offset == len(data), "trailing/truncated localization bytes")
    return out

def unpack_bindings(data):
    count, = struct.unpack_from("<I", data)
    check(len(data) == 4 + 8 * count, "invalid packed ID lengths")
    result = dict(struct.iter_unpack("<II", data[4:]))
    check(len(result) == count, "duplicate resource ID binding")
    return result

def quote(value):
    return json.dumps(value, ensure_ascii=True)

def method(code, signature):
    """Use exact production method bodies (no hand-written locale algorithm)."""
    check(code.count(signature) == 1, "lookup signature changed: " + signature)
    start = code.index(signature)
    i = code.index("{", start)
    depth = 1
    end = i + 1
    while depth:
        depth += (code[end] == "{") - (code[end] == "}")
        end += 1
    return code[start:end]

def controller_probe():
    source = (SRC / "org/telegram/messenger/LocaleController.java").read_text()
    signatures = [
        "private String getStringV2(String key, @StringRes int stringRes, String fallback)",
        "private void checkLocalizationInternal()",
        "private String getStringInternal(String key, int res)",
        "private String getStringInternal(String key, String fallback, int res)",
        "public static String getString(@StringRes int res)",
        "public static String getString(String key, @StringRes int res)",
        "public static String formatString(@StringRes int res, Object... args)",
        "public static String formatString(String key, int res, Object... args)",
        "private static String formatString(String key, String fallback, int res, Object... args)",
    ]
    return """
package org.telegram.messenger;
import android.content.Context;
import android.text.TextUtils;
import androidx.annotation.StringRes;
import org.telegram.utils.localization.Localization;
import org.telegram.localization.LocalizationUtils;
import java.util.Locale;
import java.util.Objects;
import java.util.HashMap;
public class LocaleController {
    static final LocaleController instance = new LocaleController();
    public static LocaleController getInstance() { return instance; }
    private Locale currentLocale;
    private Localization localizationInternalDefault;
    private volatile Locale localizationInternalLastLocale;
    private volatile Localization localizationInternal = Localization.EMPTY;
    private volatile boolean localizationInternalPending;
    private Localization localizationExternal = Localization.EMPTY;
    public void locale(String lang) { currentLocale = Locale.forLanguageTag(lang); }
    public void cloud(boolean use) { BuildVars.USE_CLOUD_STRINGS = use; }
    public void override(String name, String value) {
        HashMap<String, String> values = new HashMap<>();
        values.put(name, value);
        localizationExternal = new Localization.Builder().addLocalization(values).build();
    }
""" + "\n".join(method(source, signature) for signature in signatures) + "\n}"

STUBS = {
    "androidx/annotation/Nullable.java": "package androidx.annotation; public @interface Nullable {}",
    "androidx/annotation/StringRes.java": "package androidx.annotation; public @interface StringRes {}",
    "android/util/SparseArray.java": """
package android.util;
import java.util.TreeMap;
import java.util.ArrayList;
public class SparseArray<E> {
    final TreeMap<Integer,E> items = new TreeMap<>();
    public SparseArray() {}
    public SparseArray(int size) {}
    public E get(int key) { return items.get(key); }
    public void put(int key, E item) { items.put(key, item); }
    public void append(int key, E item) { put(key, item); }
    public int size() { return items.size(); }
    public int keyAt(int i) { return new ArrayList<>(items.keySet()).get(i); }
    public E valueAt(int i) { return items.get(keyAt(i)); }
    public SparseArray<E> clone() { SparseArray<E> copy = new SparseArray<>(); copy.items.putAll(items); return copy; }
}""",
    "android/util/SparseIntArray.java": """
package android.util;
public class SparseIntArray {
    final java.util.HashMap<Integer,Integer> items = new java.util.HashMap<>();
    public SparseIntArray(int count) {}
    public int get(int key) { Integer val = items.get(key); return val == null ? 0 : val; }
    public void append(int key, int value) { items.put(key, value); }
}""",
    "android/content/res/AssetManager.java": """
package android.content.res;
public class AssetManager {
    public java.io.InputStream open(String path) throws java.io.IOException {
        return new java.io.FileInputStream(new java.io.File(System.getProperty("assets"), path));
    }
}""",
    "android/content/res/Resources.java": """
package android.content.res;
public class Resources { public AssetManager getAssets() { return new AssetManager(); } }""",
    "android/content/Context.java": """
package android.content;
public class Context {
    public android.content.res.Resources getResources() { return new android.content.res.Resources(); }
    public android.content.res.AssetManager getAssets() { return getResources().getAssets(); }
    public String getString(int resource) { throw new IllegalStateException("unexpected Android fallback"); }
}""",
    "android/text/TextUtils.java": """
package android.text;
public class TextUtils {
    public static boolean equals(CharSequence a, CharSequence b) { return java.util.Objects.equals(a, b); }
}""",
    "org/telegram/tgnet/SerializedData.java": """
package org.telegram.tgnet;
import java.io.*;
public class SerializedData {
    final InputStream in;
    public SerializedData(InputStream in) { this.in = in; }
    int byteValue() { try { int x = in.read(); if (x != -1) return x; throw new EOFException(); }
        catch(IOException e) { throw new IllegalStateException(e); } }
    public int readInt32(boolean exception) {
        return byteValue() | byteValue() << 8 | byteValue() << 16 | byteValue() << 24;
    }
    public String readString(boolean exception) {
        int length = byteValue(), header = 1;
        if (length == 254) { header = 4; length = byteValue() | byteValue()<<8 | byteValue()<<16; }
        byte[] bytes = new byte[length];
        for (int i = 0; i < length; i++) bytes[i] = (byte)byteValue();
        for (int i = header + length; i % 4 != 0; i++) byteValue();
        return new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
    }
}""",
    "org/telegram/messenger/BuildVars.java": """
package org.telegram.messenger;
public class BuildVars { public static boolean USE_CLOUD_STRINGS; }""",
    "org/telegram/messenger/ApplicationLoader.java": """
package org.telegram.messenger;
public class ApplicationLoader { public static final android.content.Context applicationContext = new android.content.Context(); }""",
    "org/telegram/messenger/FileLog.java": """
package org.telegram.messenger;
public class FileLog { public static void e(Throwable e) { throw new AssertionError(e); } }""",
}

def generated_java():
    candidates = sorted((ROOT / "TMessagesProj/build/generated/generateLocalizationUtilsJava").rglob("LocalizationUtils.java"))
    check(candidates, "generated LocalizationUtils.java missing; run the APK build first")
    source = candidates[0].read_text()
    for c in candidates[1:]:
        check(source == c.read_text(), "ambiguous generated language maps")
    return source

def run_production_lookup(assets, default, ru, ids):
    sources = dict(STUBS)
    sources["org/telegram/utils/localization/Localization.java"] = (SRC / "org/telegram/utils/localization/Localization.java").read_text()
    sources["org/telegram/localization/LocalizationUtils.java"] = generated_java()
    sources["org/telegram/messenger/LocaleController.java"] = controller_probe()
    java = [
        "import org.telegram.messenger.LocaleController;",
        "class Verify {",
        " static void eq(String expected, String actual) { if (!expected.equals(actual)) throw new AssertionError(expected + \" != \" + actual); }",
        " public static void main(String[] args) { LocaleController c = LocaleController.getInstance();",
    ]
    for language, expected in [("en", default), ("ru", default | ru), ("ru-RU", default | ru), ("fi-FI", default)]:
        java.append(" c.locale(" + quote(language) + ");")
        for key, value in expected.items():
            java.append(f" eq({quote(value)}, LocaleController.getString(0x{ids[key]:08x}));")
        java.append(f" eq({quote(expected['hg_hub_version'].replace('%1$s', '1.2.3'))}, LocaleController.formatString(0x{ids['hg_hub_version']:08x}, \"1.2.3\"));")
    java += [
        ' c.locale("ru-RU"); c.cloud(true); c.override("HgNavModEntry", "External 100gram");',
        f' eq("External 100gram", LocaleController.getString(0x{ids["HgNavModEntry"]:08x}));',
        f' eq({quote(ru["hg_hub_appearance"])}, LocaleController.getString(0x{ids["hg_hub_appearance"]:08x}));',
        ' c.override("hg_hub_version", "External %1$s");',
        f' eq("External 1.2.3", LocaleController.formatString(0x{ids["hg_hub_version"]:08x}, "1.2.3"));',
        ' c.cloud(false);',
        f' eq({quote(ru["hg_hub_version"].replace("%1$s", "1.2.3"))}, LocaleController.formatString(0x{ids["hg_hub_version"]:08x}, "1.2.3"));',
        ' System.out.println("PASS production LocaleController lookup and formatter: EN, RU, ru-RU, EN fallback, partial external pack, cloud-disabled");',
        " }}",
    ]
    sources["Verify.java"] = "\n".join(java)
    with tempfile.TemporaryDirectory(prefix="hg-locale-") as tmp:
        tmp = Path(tmp)
        for filename, data in sources.items():
            target = tmp / filename
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_text(data, encoding="utf-8")
        asset_dir = tmp / "assets"
        asset_dir.mkdir()
        for filename, data in assets.items():
            (asset_dir / filename).write_bytes(data)
        subprocess.run(["javac", "-encoding", "UTF-8", "-d", str(tmp / "classes"), *[str(tmp / path) for path in sources]], check=True)
        subprocess.run(["java", "-Dassets=" + str(asset_dir), "-cp", str(tmp / "classes"), "Verify"], check=True)

def main(apk):
    split_files = re.findall(r'"([^"]+\.xml)"', TASK.read_text())
    default = strings("values", split_files)
    ru = strings("values-ru", split_files)
    check("HgNavModEntry" in default and "hg_hub_version" in ru, "split XML coverage missing")
    check(set(ru) <= set(default), "RU-only split key")
    check(default.get("hundredgram_app_name") == "100Gram" and
          default.get("hg_hub_name") == "100Gram" and
          "hundredgram_app_name" not in ru and "hg_hub_name" not in ru,
          "Invariant app and hub brand must be exactly 100Gram")
    check(default.get("HgNavModEntry") == "100Gram Settings" and
          ru.get("HgNavModEntry") == "Настройки 100Gram",
          "Branded Settings entry must use the exact capital G")
    id_pattern = re.compile(r"[^:]+:string/(\S+) = (0x[0-9A-Fa-f]+)")
    ids = {key: int(value, 16) for key, value in id_pattern.findall((APP_BUILD / "stable-ids.txt").read_text())}
    check(set(default) <= set(ids), "100gram strings missing from generated stable ID namespace")
    discard = ET.parse(APP_BUILD / "res/raw/strings_discard.xml").getroot().attrib["{http://schemas.android.com/tools}discard"]
    removed = {x.strip().removeprefix("@string/") for x in discard.split(",")}
    check(not (set(default) & removed), "Android getString resources are force-discarded")
    with zipfile.ZipFile(apk) as z:
        assets = {Path(name).name: z.read(name) for name in z.namelist()
                  if name.startswith("assets/localization_") and name.endswith(".bin")}
        assets["string_resource_ids.bin"] = z.read("assets/string_resource_ids.bin")
    bundled = [unpack_strings(assets["localization_en.bin"]), unpack_strings(assets["localization_ru.bin"])]
    bindings = unpack_bindings(assets["string_resource_ids.bin"])
    for key in default:
        check(bindings.get(ids[key]) == hash32(key), "missing or wrong packed resource-ID mapping: " + key)
    for expected, actual in zip([default, ru], bundled):
        for key, value in expected.items():
            check(actual.get(hash32(key)) == value, "bad or missing localization asset value: " + key)
    print(f"PASS APK resource-ID mappings ({len(default)}), default asset values ({len(default)}), RU overrides ({len(ru)}), Android resource preservation", flush=True)
    run_production_lookup(assets, default, ru, ids)

if __name__ == "__main__":
    if len(sys.argv) != 2:
        raise SystemExit("usage: verify-localization.py <built afatDebug APK>")
    main(Path(sys.argv[1]))
