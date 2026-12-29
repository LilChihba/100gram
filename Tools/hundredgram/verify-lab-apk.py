#!/usr/bin/env python3
"""Verify the no-credentials standalone Plugin Lab, without logging any matched values."""
import argparse, hashlib, io, json, os, re, subprocess, zipfile
from pathlib import Path

BASELINE = "4a0740dc2a41e53bbb563eee9dafdcf3999bb8d7"
ROOT = Path(__file__).resolve().parents[2]

def baseline(path):
    return subprocess.check_output(["git", "-c", "safe.directory=" + ROOT.as_posix(), "-C", str(ROOT),
                                    "show", BASELINE + ":" + path]).decode()

def run(*a):
    return subprocess.check_output([os.fspath(x) for x in a], stderr=subprocess.STDOUT).decode(errors="replace")

def check(cond, msg):
    if not cond:
        raise SystemExit(msg)

def official_values():
    src = baseline("TMessagesProj/src/main/java/org/telegram/messenger/BuildVars.java")
    vals = re.findall(r'public static String (?:APP_HASH|SAFETYNET_KEY|GOOGLE_AUTH_CLIENT_ID|HUAWEI_APP_ID)\s*=\s*"([^"]+)"', src)
    fb = json.loads(baseline("TMessagesProj_AppStandalone/google-services.json"))
    for c in fb.get("client", []):
        vals.extend(a.get("current_key", "") for a in c.get("api_key", []))
        vals.append(c.get("client_info", {}).get("mobilesdk_app_id", ""))
        vals.extend(a.get("client_id", "") for a in c.get("oauth_client", []))
    vals.extend(re.findall(r"AIza[A-Za-z0-9_-]{30,}", baseline("TMessagesProj/config/release/AndroidManifest_standalone.xml")))
    return set(e for v in vals if len(v) >= 16 for e in (v.encode(), v.encode("utf-16le")))

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("apk", type=Path)
    parser.add_argument("--tools", type=Path, required=True, help="Android SDK build-tools directory")
    args = parser.parse_args()
    windows = os.name == "nt"
    aapt = args.tools / ("aapt.exe" if windows else "aapt")
    apksigner = args.tools / ("apksigner.bat" if windows else "apksigner")
    dump = run(aapt, "dump", "badging", args.apk)
    check("package: name='org.lilchihba.hundredgram.web'" in dump, "Unexpected application ID")
    check("application-label:'100Gram'" in dump, "Unexpected canonical label")
    locales = next((line for line in dump.splitlines() if line.startswith("locales:")), "")
    check("'ru'" in locales, "Russian workshop resources were stripped")
    check("uses-permission: name='android.permission.INTERNET'" in dump, "Missing permission for HTTPS imports")
    check("native-code: 'arm64-v8a'" in dump, "Expected arm64 build")
    sig = run(apksigner,"verify","--verbose","--print-certs",args.apk)
    check("Verified using v2 scheme (APK Signature Scheme v2): true" in sig, "Missing verified v2 signature")
    check("100gram Plugin Lab" in sig, "Not signed by a disposable 100gram Plugin Lab certificate")
    denied = official_values()
    with zipfile.ZipFile(args.apk) as z:
        names = z.namelist()
        check(any(n.startswith("lib/arm64-v8a/") and n.endswith("/libtmessages.49.so") for n in names), "No native Telegram library")
        check(not any(name.endswith(".100gram") for name in names), "Unexpected bundled plugin")
        for n in names:
            check(not n.endswith((".jks",".keystore","google-services.json")), "Unexpected packaged configuration or keystore")
            if n.endswith((".so",".dex",".arsc",".xml",".json")):
                data=z.read(n)
                check(all(s not in data for s in denied), "Upstream application credential identifier found in APK")
    print("Package, default label, ABI, signature, no bundled plugins, and no-upstream-config checks passed.")
    print("SHA256:",hashlib.sha256(args.apk.read_bytes()).hexdigest())

if __name__ == "__main__":
    main()
