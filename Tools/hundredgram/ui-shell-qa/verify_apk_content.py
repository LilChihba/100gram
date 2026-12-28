"""Verify every application ZIP entry across neutral APK re-signing.

APK v2/v3 signing blocks are outside ZIP entry payloads. Only standard JAR
signature sidecars under META-INF may differ; even directory entries and other
META-INF application metadata must have identical names and content.
"""
import hashlib
import re
import sys
import zipfile

SIGNATURE = re.compile(r"META-INF/(?:MANIFEST\.MF|[^/]+\.(?:SF|RSA|DSA|EC)|SIG-[^/]+)", re.I)


def entry_hashes(path):
    result = {}
    seen = set()
    with zipfile.ZipFile(path) as archive:
        for entry in archive.infolist():
            if entry.filename in seen:
                raise RuntimeError("Duplicate APK entry in neutral content comparison")
            seen.add(entry.filename)
            if SIGNATURE.fullmatch(entry.filename):
                continue
            digest = hashlib.sha256()
            with archive.open(entry) as stream:
                for block in iter(lambda: stream.read(1024 * 1024), b""):
                    digest.update(block)
            result[entry.filename] = digest.digest()
    return result


def compare(original, resigned):
    before, after = entry_hashes(original), entry_hashes(resigned)
    if not before or before != after:
        raise RuntimeError("Re-sign changed non-signature application content or entry names")
    return len(before)


if __name__ == "__main__":
    if len(sys.argv) != 3:
        raise SystemExit("Usage: verify_apk_content.py original.apk resigned.apk")
    count = compare(sys.argv[1], sys.argv[2])
    print("PASS exact app content unchanged across disposable re-sign (%d entries)" % count)
