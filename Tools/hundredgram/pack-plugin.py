"""Embed a local PNG in a 100Gram JSON document, keeping the source intact."""
import argparse
import base64
import json
from pathlib import Path
import struct


def unique(pairs):
    values = dict(pairs)
    if len(values) != len(pairs):
        raise ValueError("Duplicate JSON key")
    return values


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("icon", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    if args.icon.stat().st_size > 49152:
        parser.error("PNG is too large to fit in a 64 KiB document")
    png = args.icon.read_bytes()
    if len(png) < 57 or not png.startswith(b"\x89PNG\r\n\x1a\n\0\0\0\rIHDR") or not png.endswith(b"IEND\xaeB\x60\x82"):
        parser.error("Expected a PNG file")
    width, height = struct.unpack_from(">II", png, 16)
    if width != height or not 1 <= width <= 256:
        parser.error("Use a square PNG up to 256 x 256 px")
    try:
        doc = json.loads(args.source.read_text(encoding="utf-8"), object_pairs_hook=unique)
    except ValueError as error:
        parser.error(str(error))
    if not isinstance(doc, dict):
        parser.error("Expected a JSON object")
    doc["icon"] = "data:image/png;base64," + base64.b64encode(png).decode("ascii")
    data = json.dumps(doc, ensure_ascii=False, separators=(",", ":"), allow_nan=False).encode("utf-8")
    if len(data) > 65536:
        parser.error("Document exceeds 64 KiB with the icon. Use a smaller PNG.")
    try:
        with args.output.open("xb") as file:
            file.write(data)
    except FileExistsError:
        parser.error("Choose a new output file. Existing files are never replaced.")
    print(f"{args.output} ({len(data)} bytes)")


if __name__ == "__main__":
    main()
