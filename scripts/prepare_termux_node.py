#!/usr/bin/env python3
"""Fetch a Termux Node.js runtime and repackage it as Android JNI libraries.

The Termux node binary is a normal ELF executable that links bionic system libraries plus
a small set of Termux shared libraries. Android only extracts and executes files in the
native library directory that look like lib*.so, so this script:

  * resolves the runtime dependency closure from the Termux package index,
  * extracts the required shared objects,
  * flattens versioned sonames (libssl.so.4 -> libssl.so) and patches DT_NEEDED entries,
  * rewrites DT_RUNPATH to $ORIGIN so the linker finds sibling libraries,
  * installs the node executable as libnode.so.
"""

from __future__ import annotations

import argparse
import io
import lzma
import os
import re
import shutil
import struct
import sys
import tarfile
import tempfile
import urllib.parse
import urllib.request

REPO = "https://packages.termux.dev/apt/termux-main"

SYSTEM_LIBS = {
    "libc.so",
    "libm.so",
    "libdl.so",
    "liblog.so",
    "libandroid.so",
    "libstdc++.so",
}

ARCHES = {
    "arm64-v8a": ("aarch64", "arm64-v8a"),
    "armeabi-v7a": ("arm", "armeabi-v7a"),
    "x86_64": ("x86_64", "x86_64"),
}


def fetch_bytes(url: str) -> bytes:
    request = urllib.request.Request(url, headers={"User-Agent": "ponecode-build"})
    with urllib.request.urlopen(request, timeout=120) as response:
        return response.read()


def parse_packages(text: str) -> dict[str, dict[str, str]]:
    packages: dict[str, dict[str, str]] = {}
    for stanza in re.split(r"\n\n+", text.strip()):
        fields: dict[str, str] = {}
        for line in stanza.splitlines():
            if ": " in line and not line.startswith(" "):
                key, value = line.split(": ", 1)
                fields[key] = value
        if "Package" in fields:
            previous = packages.get(fields["Package"])
            if previous is None or fields.get("Version", "") >= previous.get("Version", ""):
                packages[fields["Package"]] = fields
    return packages


def resolve_closure(name: str, packages: dict[str, dict[str, str]]) -> dict[str, dict[str, str]]:
    resolved: dict[str, dict[str, str]] = {}
    pending = [name]
    while pending:
        current = pending.pop()
        if current in resolved:
            continue
        entry = packages.get(current)
        if entry is None:
            continue
        resolved[current] = entry
        for raw in entry.get("Depends", "").split(","):
            dep = raw.strip().split(" ")[0].split("(")[0]
            if dep and not dep.startswith("$") and dep not in resolved:
                pending.append(dep)
    return resolved


def read_ar_member(blob: bytes, wanted_prefix: str) -> bytes | None:
    if not blob.startswith(b"!<arch>\n"):
        raise ValueError("not an ar archive")
    pos = 8
    while pos + 60 <= len(blob):
        header = blob[pos : pos + 60]
        pos += 60
        raw_name = header[:16].decode("utf-8", errors="replace").strip()
        size_text = header[48:58].decode("ascii", errors="replace").strip()
        if not size_text.isdigit():
            raise ValueError(f"bad ar member size near {raw_name!r}")
        size = int(size_text)
        content = blob[pos : pos + size]
        pos += size
        if pos % 2:
            pos += 1
        name = raw_name.rstrip("/")
        if name.startswith("#1/"):
            length = int(name[3:])
            name = content[:length].decode("utf-8", errors="replace").rstrip("\x00")
            content = content[length:]
        if name.startswith(wanted_prefix):
            return content
    return None


def extract_deb(blob: bytes, destination: str) -> None:
    data = read_ar_member(blob, "data.tar")
    if data is None:
        raise ValueError("deb has no data.tar member")
    with tarfile.open(fileobj=io.BytesIO(data), mode="r:*") as archive:
        archive.extractall(destination, filter="data")


def elf_dynamic_info(blob: bytes) -> tuple[list[str], int | None, int, int, int | None]:
    """Return (neededs, runpath_tag_offset, strtab_file_offset, strtab_index, soname_offset)."""
    if blob[:4] != b"\x7fELF" or blob[4] != 2 or blob[5] != 1:
        raise ValueError("expected a little-endian ELF64 file")
    shoff = struct.unpack_from("<Q", blob, 40)[0]
    shentsize, shnum = struct.unpack_from("<HH", blob, 58)
    sections = []
    for index in range(shnum):
        sections.append(struct.unpack_from("<IIQQQQIIQQ", blob, shoff + index * shentsize))

    def read_string(table_index: int, offset: int) -> str:
        base = sections[table_index][4]
        end = blob.index(b"\x00", base + offset)
        return blob[base + offset : end].decode("utf-8", errors="replace")

    neededs: list[str] = []
    runpath_value_offset: int | None = None
    soname_value_offset: int | None = None
    strtab_index: int | None = None
    for section in sections:
        if section[1] != 6:  # SHT_DYNAMIC
            continue
        dynamic_offset, dynamic_size = section[4], section[5]
        strtab_index = section[6]
        for pos in range(0, dynamic_size, 16):
            tag, value = struct.unpack_from("<qQ", blob, dynamic_offset + pos)
            if tag == 0:
                break
            if tag == 1:  # DT_NEEDED
                neededs.append(read_string(strtab_index, value))
            elif tag == 14:  # DT_SONAME
                soname_value_offset = value
            elif tag in (15, 29):  # DT_RPATH / DT_RUNPATH
                runpath_value_offset = value
    if strtab_index is None:
        raise ValueError("ELF has no dynamic section")
    strtab_offset = sections[strtab_index][4]
    return neededs, runpath_value_offset, strtab_offset, strtab_index, soname_value_offset


def rewrite_cstring(buffer: bytearray, start: int, old: str, new: str) -> None:
    if len(new) > len(old):
        raise ValueError(f"cannot grow ELF string {old!r} -> {new!r}")
    encoded = new.encode("ascii") + b"\x00"
    encoded += b"\x00" * (len(old) + 1 - len(encoded))
    buffer[start : start + len(old) + 1] = encoded


def flatten_soname(name: str) -> str:
    return re.sub(r"\.so(?:\.\d+)*$", ".so", name)


def patch_elf(path: str, keep_neededs: set[str], log: list[str]) -> None:
    original = bytearray(open(path, "rb").read())
    patched = bytearray(original)
    neededs, runpath_value, strtab_offset, strtab_index, soname_value = elf_dynamic_info(original)
    shoff = struct.unpack_from("<Q", original, 40)[0]
    shentsize, shnum = struct.unpack_from("<HH", original, 58)
    sections = [struct.unpack_from("<IIQQQQIIQQ", original, shoff + i * shentsize) for i in range(shnum)]

    for needed in neededs:
        if needed in SYSTEM_LIBS:
            continue
        target = flatten_soname(needed)
        if target not in keep_neededs:
            raise ValueError(f"{os.path.basename(path)} needs {needed} which was not staged")
        if target != needed:
            for section in sections:
                if section[1] != 6:
                    continue
                for pos in range(0, section[5], 16):
                    tag, value = struct.unpack_from("<qQ", original, section[4] + pos)
                    if tag == 0:
                        break
                    if tag == 1:
                        base = sections[section[6]][4] + value
                        end = original.index(b"\x00", base)
                        if original[base:end].decode("utf-8", errors="replace") == needed:
                            rewrite_cstring(patched, base, needed, target)
                            break

    if soname_value is not None:
        base = strtab_offset + soname_value
        end = original.index(b"\x00", base)
        old = original[base:end].decode("utf-8", errors="replace")
        target = flatten_soname(old)
        if target != old:
            rewrite_cstring(patched, base, old, target)
            log.append(f"soname {os.path.basename(path)}: {old!r} -> {target!r}")

    for section in sections:
        if section[1] != 0x6FFFFFFE:  # SHT_GNU_VERNEED
            continue
        table_index = section[6]
        table_offset = sections[table_index][4]
        offset = 0
        while offset < section[5]:
            _ver, _cnt, file_offset, _aux, next_offset = struct.unpack_from("<HHIII", original, section[4] + offset)
            base = table_offset + file_offset
            end = original.index(b"\x00", base)
            old = original[base:end].decode("utf-8", errors="replace")
            target = flatten_soname(old)
            if target != old:
                rewrite_cstring(patched, base, old, target)
                log.append(f"verneed {os.path.basename(path)}: {old!r} -> {target!r}")
            if next_offset == 0:
                break
            offset += next_offset

    if runpath_value is not None:
        base = strtab_offset + runpath_value
        end = original.index(b"\x00", base)
        old = original[base:end].decode("utf-8", errors="replace")
        rewrite_cstring(patched, base, old, "$ORIGIN")
        log.append(f"runpath {os.path.basename(path)}: {old!r} -> '$ORIGIN'")

    open(path, "wb").write(patched)


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--abi", required=True, choices=sorted(ARCHES))
    parser.add_argument("--out", required=True)
    parser.add_argument("--prefix", default="ponecode-runtime")
    options = parser.parse_args()

    arch, _abi = ARCHES[options.abi]
    index_url = f"{REPO}/dists/stable/main/binary-{arch}/Packages"
    packages = parse_packages(fetch_bytes(index_url).decode("utf-8", errors="replace"))
    if "nodejs-lts" not in packages:
        packages = parse_packages(fetch_bytes(index_url).decode("utf-8", errors="replace"))
    closure = resolve_closure("nodejs-lts", packages)
    print(f"[termux] {options.abi}: {len(closure)} packages in dependency closure")

    workdir = tempfile.mkdtemp(prefix="ponecode-termux-")
    extract_root = os.path.join(workdir, "extracted")
    os.makedirs(extract_root, exist_ok=True)
    try:
        for name, entry in closure.items():
            filename = entry["Filename"]
            url = f"{REPO}/{urllib.parse.quote(filename, safe='/')}"
            local_deb = os.path.join(workdir, f"{name}.deb")
            print(f"[termux] fetch {name} {entry.get('Version', '')}")
            blob = fetch_bytes(url)
            open(local_deb, "wb").write(blob)
            extract_deb(blob, os.path.join(extract_root, name))

        usr = os.path.join(extract_root, "nodejs-lts", "data", "data", "com.termux", "files", "usr")
        if not os.path.isdir(usr):
            raise RuntimeError("could not locate extracted Termux prefix for nodejs-lts")
        node_binary = os.path.join(usr, "bin", "node")
        if not os.path.isfile(node_binary):
            raise RuntimeError("node binary missing from nodejs-lts package")

        libraries: dict[str, str] = {}
        for package_name in sorted(os.listdir(extract_root)):
            lib_dir = os.path.join(extract_root, package_name, "data", "data", "com.termux", "files", "usr", "lib")
            if not os.path.isdir(lib_dir):
                continue
            for root, _dirs, files in os.walk(lib_dir):
                for filename in files:
                    full = os.path.join(root, filename)
                    if os.path.isfile(full) and re.match(r"^lib.+\.so(?:\.\d+)*$", filename):
                        libraries.setdefault(filename, full)

        staged: dict[str, str] = {}
        pending = ["libnode.so"]
        kept_needed: set[str] = set()

        def add_dependencies(binary_path: str, label: str) -> None:
            neededs, _rp, _so, _si, _sn = elf_dynamic_info(open(binary_path, "rb").read())
            for needed in neededs:
                if needed in SYSTEM_LIBS:
                    continue
                flat = flatten_soname(needed)
                kept_needed.add(flat)
                if flat in staged:
                    continue
                source = libraries.get(needed) or libraries.get(flat)
                if source is None:
                    raise RuntimeError(f"{label} needs {needed}, not found in extracted Termux packages")
                target = os.path.join(options.out, flat)
                shutil.copyfile(source, target)
                staged[flat] = target
                add_dependencies(source, needed)

        os.makedirs(options.out, exist_ok=True)
        for existing in os.listdir(options.out):
            full = os.path.join(options.out, existing)
            if os.path.isfile(full):
                os.remove(full)

        shutil.copyfile(node_binary, os.path.join(options.out, "libnode.so"))
        add_dependencies(node_binary, "node")

        log: list[str] = []
        for flat, target in staged.items():
            patch_elf(target, kept_needed, log)
        patch_elf(os.path.join(options.out, "libnode.so"), kept_needed, log)
        for line in log:
            print("[termux]", line)
        total = sum(os.path.getsize(os.path.join(options.out, name)) for name in os.listdir(options.out))
        print(f"[termux] staged {len(os.listdir(options.out))} files, {total / (1024 * 1024):.1f} MiB in {options.out}")
        for name in sorted(os.listdir(options.out)):
            print(f"[termux]   {name} {os.path.getsize(os.path.join(options.out, name))}")
        return 0
    finally:
        shutil.rmtree(workdir, ignore_errors=True)


if __name__ == "__main__":
    sys.exit(main())
