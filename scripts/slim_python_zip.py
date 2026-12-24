#!/usr/bin/env python3
"""
Safely strips build-time static archives and unused CPython test/dev modules
from youtubedl-android's embedded libpython.zip.so (and recompresses
libpython.zip.so / libaria2c.zip.so at Deflate level 9).

Preserves ALL runtime libraries (Python stdlib, Cryptodome, mutagen, OpenSSL,
SQLite, QuickJS runtime, aria2c, TLS certs) and ALL POSIX symlinks and file
permissions (external_attr / create_system).
"""

from __future__ import annotations

import os
import re
import sys
import tempfile
import zipfile
from pathlib import Path

PYTHON_STRIP_RE = re.compile(
    r"("
    r"\.a$"
    r"|^usr/lib/python3\.12/lib-dynload/(_test|_ctypes_test|_xxtestfuzz)"
    r"|^usr/lib/python3\.12/("
    r"lib2to3/"
    r"|doctest\.py$"
    r"|pydoc\.py$"
    r"|pdb\.py$"
    r"|unittest/"
    r"|idlelib/"
    r"|tkinter/"
    r"|turtledemo/"
    r"|turtle\.py$"
    r"|ensurepip/"
    r"|venv/"
    r")"
    r")"
)


def optimize_zip(path: Path, strip_python_junk: bool) -> tuple[int, int, int]:
    """Rewrites zip at `path` in-place. Returns (orig_bytes, new_bytes, removed_count)."""
    orig_size = path.stat().st_size
    removed = 0
    fd, tmp_name = tempfile.mkstemp(prefix=path.name + ".", suffix=".tmp", dir=str(path.parent))
    os.close(fd)
    tmp_path = Path(tmp_name)

    try:
        with zipfile.ZipFile(path, "r") as zin, zipfile.ZipFile(
            tmp_path, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=9
        ) as zout:
            for info in zin.infolist():
                if strip_python_junk and PYTHON_STRIP_RE.search(info.filename):
                    removed += 1
                    continue

                payload = zin.read(info.filename)
                out_info = zipfile.ZipInfo(info.filename, date_time=info.date_time)
                out_info.external_attr = info.external_attr
                out_info.create_system = info.create_system
                out_info.internal_attr = info.internal_attr

                is_symlink = ((info.external_attr >> 16) & 0o170000) == 0o120000
                if info.is_dir() or is_symlink or len(payload) == 0:
                    out_info.compress_type = zipfile.ZIP_STORED
                    zout.writestr(out_info, payload)
                else:
                    out_info.compress_type = zipfile.ZIP_DEFLATED
                    zout.writestr(out_info, payload, compresslevel=9)

        new_size = tmp_path.stat().st_size
        if new_size < orig_size:
            os.replace(tmp_path, path)
            return orig_size, new_size, removed
        tmp_path.unlink(missing_ok=True)
        return orig_size, orig_size, 0
    except Exception:
        tmp_path.unlink(missing_ok=True)
        raise


def main() -> int:
    if len(sys.argv) < 2:
        print("Usage: slim_python_zip.py <merged-native-libs-dir> [...]", file=sys.stderr)
        return 1

    total_saved = 0
    for arg in sys.argv[1:]:
        root = Path(arg)
        if not root.exists():
            continue
        for zip_so in sorted(root.rglob("*.zip.so")):
            name = zip_so.name.lower()
            if name not in ("libpython.zip.so", "libaria2c.zip.so"):
                continue
            orig, new, removed = optimize_zip(zip_so, strip_python_junk=(name == "libpython.zip.so"))
            saved = orig - new
            total_saved += saved
            print(
                f"[slim_python_zip] {zip_so.parent.name}/{zip_so.name}: "
                f"{orig / 1_048_576:.2f} MB -> {new / 1_048_576:.2f} MB "
                f"(saved {saved / 1_048_576:.2f} MB, removed {removed} entries)"
            )

    print(f"[slim_python_zip] Total saved: {total_saved / 1_048_576:.2f} MB")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
