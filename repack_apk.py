#!/usr/bin/env python3
"""Repack a code-only AboutMotion build, keeping resources.arsc stored and aligned."""
from pathlib import Path
import struct
import sys
import zipfile

if len(sys.argv) != 4:
    raise SystemExit("usage: repack_apk.py <unpacked-apk-dir> <classes.dex> <output.apk>")
source = Path(sys.argv[1])
dex = Path(sys.argv[2])
output = Path(sys.argv[3])
if not (source / "AndroidManifest.xml").is_file() or not (source / "resources.arsc").is_file():
    raise SystemExit("APK resource input directory is incomplete")
if not dex.is_file():
    raise SystemExit("classes.dex is missing")
output.parent.mkdir(parents=True, exist_ok=True)
with zipfile.ZipFile(output, "w") as apk:
    for file in sorted(p for p in source.rglob("*") if p.is_file()):
        name = file.relative_to(source).as_posix()
        payload = dex.read_bytes() if name == "classes.dex" else file.read_bytes()
        info = zipfile.ZipInfo(name)
        info.compress_type = zipfile.ZIP_STORED
        info.create_system = 0
        info.external_attr = 0
        if name == "resources.arsc":
            # APK alignment extra field (0xD935) pads the local entry header to a 4-byte boundary.
            filename_len = len(name.encode("utf-8"))
            base_offset = apk.fp.tell() + 30 + filename_len
            padding = (-(base_offset + 4)) % 4
            info.extra = struct.pack("<HH", 0xD935, padding) + (b"\0" * padding)
        apk.writestr(info, payload)
with zipfile.ZipFile(output, "r") as apk:
    bad = apk.testzip()
    if bad:
        raise SystemExit(f"ZIP CRC failed: {bad}")
    entry = apk.getinfo("resources.arsc")
    data_offset = entry.header_offset + 30 + len(entry.filename.encode("utf-8")) + len(entry.extra)
    if entry.compress_type != zipfile.ZIP_STORED or data_offset % 4:
        raise SystemExit("resources.arsc must be stored and 4-byte aligned")
    if apk.read("classes.dex") != dex.read_bytes():
        raise SystemExit("DEX payload mismatch")
print(f"APK_REPACK_OK size={output.stat().st_size} resources.arsc.offset%4={data_offset % 4}")
