#!/usr/bin/env python3
"""Static packaging verification for the offline OCR Android APK.

Verifies, without a device and without installing anything:
  - required APK entries exist via zipfile (no non-arm64-v8a native payload),
  - APK entry bytes match SHA-256 digests in assets/ocr/SHA256SUMS and
    third_party/onnxruntime-android-1.19.2/SHA256SUMS,
  - ARM64 .so files extracted directly from the APK are AArch64 ELF binaries
    whose NEEDED dependency closure is limited to libc/libm/libdl/liblog and
    libonnxruntime.so,
  - libonnxruntime4j_jni.so exports Java_ai_onnxruntime* JNI symbols
    (fail-closed if nm, llvm-nm, and readelf are all unavailable),
  - AndroidManifest.xml (parsed as a tree from aapt dump xmltree) binds
    attributes to the exact expected components and permission boundaries,
  - APK signer certificate SHA-256 matches EXPECTED_CERT (or local keystore
    when USE_LOCAL_KEYSTORE=1).
"""

from __future__ import annotations

import argparse
from dataclasses import dataclass, field
import hashlib
import os
import pathlib
import re
import shutil
import subprocess
import sys
import tempfile
from typing import Any, Callable, Dict, Iterable, List, Optional, Sequence, Tuple
import zipfile


DEFAULT_BUILD_TOOLS = "/usr/lib/android-sdk/build-tools/29.0.3"
DEFAULT_EXPECTED_CERT = (
    "e055b368fbabdc0ccf3390fcc2f670ad025ea0f43b06b88d64417b69a6d9fe70"
)
CONTROL_PERMISSION = "com.ruisui.fangsong.permission.CONTROL"
DEFAULT_PACKAGE = "com.ruisui.fangsong"

REQUIRED_ENTRIES: Tuple[str, ...] = (
    "assets/ocr/ppocrv5_mobile_rec.onnx",
    "assets/ocr/ppocrv5_dict.txt",
    "assets/lm/macbert4csc_int8.onnx.gz",
    "assets/lm/vocab.txt",
    "assets/lm/jieba_cjk_dict.tsv",
    "lib/arm64-v8a/libonnxruntime.so",
    "lib/arm64-v8a/libonnxruntime4j_jni.so",
    "classes.dex",
)

NATIVE_LIBRARIES: Tuple[str, ...] = (
    "libonnxruntime.so",
    "libonnxruntime4j_jni.so",
)

ALLOWED_NEEDED: frozenset[str] = frozenset(
    {
        "libc.so",
        "libm.so",
        "libdl.so",
        "liblog.so",
        "libonnxruntime.so",
    }
)

SHA256_SUM_SPEC: Tuple[Tuple[str, str, str], ...] = (
    (
        "assets/ocr/SHA256SUMS",
        "ppocrv5_mobile_rec.onnx",
        "assets/ocr/ppocrv5_mobile_rec.onnx",
    ),
    (
        "assets/ocr/SHA256SUMS",
        "ppocrv5_dict.txt",
        "assets/ocr/ppocrv5_dict.txt",
    ),
    (
        "assets/lm/SHA256SUMS",
        "macbert4csc_int8.onnx.gz",
        "assets/lm/macbert4csc_int8.onnx.gz",
    ),
    (
        "assets/lm/SHA256SUMS",
        "vocab.txt",
        "assets/lm/vocab.txt",
    ),
    (
        "assets/lm/SHA256SUMS",
        "jieba_cjk_dict.tsv",
        "assets/lm/jieba_cjk_dict.tsv",
    ),
    (
        "third_party/onnxruntime-android-1.19.2/SHA256SUMS",
        "jni/arm64-v8a/libonnxruntime.so",
        "lib/arm64-v8a/libonnxruntime.so",
    ),
    (
        "third_party/onnxruntime-android-1.19.2/SHA256SUMS",
        "jni/arm64-v8a/libonnxruntime4j_jni.so",
        "lib/arm64-v8a/libonnxruntime4j_jni.so",
    ),
)


class VerificationError(Exception):
    """Raised when any packaging verification check fails."""


@dataclass
class XmlElement:
    tag: str
    attrs: Dict[str, Any] = field(default_factory=dict)
    children: List["XmlElement"] = field(default_factory=list)

    def findall(self, tag: str) -> List["XmlElement"]:
        return [child for child in self.children if child.tag == tag]

    def iter_descendants(self, tag: Optional[str] = None) -> Iterable["XmlElement"]:
        if tag is None or self.tag == tag:
            yield self
        for child in self.children:
            yield from child.iter_descendants(tag)


def normalize_sha256(value: str) -> str:
    cleaned = re.sub(r"[\s:]", "", value).lower()
    if not re.fullmatch(r"[0-9a-f]{64}", cleaned):
        raise VerificationError(f"invalid SHA-256 digest format: {value!r}")
    return cleaned


def parse_sha256sums(path: pathlib.Path) -> Dict[str, str]:
    if not path.is_file():
        raise VerificationError(f"missing SHA256SUMS file: {path}")
    result: Dict[str, str] = {}
    for line_no, raw_line in enumerate(
        path.read_text(encoding="utf-8").splitlines(), start=1
    ):
        line = raw_line.strip()
        if not line or line.startswith("#"):
            continue
        match = re.match(r"^([0-9a-fA-F]{64})\s+\*?(.+)$", line)
        if not match:
            raise VerificationError(
                f"malformed SHA256SUMS line in {path}:{line_no}: {raw_line!r}"
            )
        digest, rel_name = match.group(1).lower(), match.group(2).strip()
        result[rel_name] = digest
    return result


def load_expected_apk_hashes(root: pathlib.Path) -> Dict[str, str]:
    cache: Dict[str, Dict[str, str]] = {}
    expected: Dict[str, str] = {}
    for sums_rel, sums_key, apk_entry in SHA256_SUM_SPEC:
        if sums_rel not in cache:
            cache[sums_rel] = parse_sha256sums(root / sums_rel)
        table = cache[sums_rel]
        if sums_key not in table:
            raise VerificationError(
                f"missing expected hash for {sums_key} in {sums_rel}"
            )
        expected[apk_entry] = table[sums_key]
    return expected


def sha256_stream(stream: Any) -> str:
    hasher = hashlib.sha256()
    while True:
        chunk = stream.read(1 << 20)
        if not chunk:
            break
        hasher.update(chunk)
    return hasher.hexdigest()


def check_apk_entries_and_hashes(
    apk_path: pathlib.Path,
    expected_hashes: Dict[str, str],
) -> None:
    if not apk_path.is_file():
        raise VerificationError(f"missing APK {apk_path}")

    try:
        zf_ctx = zipfile.ZipFile(apk_path, "r")
    except zipfile.BadZipFile as exc:
        raise VerificationError(f"invalid APK/ZIP file {apk_path}: {exc}") from exc

    with zf_ctx as zf:
        infos = zf.infolist()
        name_counts: Dict[str, int] = {}
        for info in infos:
            name_counts[info.filename] = name_counts.get(info.filename, 0) + 1

        print("== APK entries")
        for info in infos:
            if (
                info.filename.startswith("assets/ocr/")
                or info.filename.startswith("assets/lm/")
                or info.filename.startswith("lib/arm64-v8a/")
                or info.filename == "classes.dex"
            ):
                print(f"  {info.filename} ({info.file_size} bytes)")

        for entry in REQUIRED_ENTRIES:
            count = name_counts.get(entry, 0)
            if count == 0:
                raise VerificationError(f"APK missing {entry}")
            if count > 1:
                raise VerificationError(f"APK contains duplicate entry {entry} ({count}x)")
        print("OK: model, dictionary, both ARM64 ORT libraries and classes.dex present")

        print("== no non-ARM64 native payload")
        bad_native = [
            info.filename
            for info in infos
            if info.filename.startswith("lib/")
            and not info.filename.endswith("/")
            and not info.filename.startswith("lib/arm64-v8a/")
        ]
        if bad_native:
            raise VerificationError(
                "unexpected non-ARM64 native library in APK: "
                + ", ".join(sorted(bad_native))
            )
        print("OK: only lib/arm64-v8a native libraries")

        print("== APK entry SHA-256")
        for entry, expected_digest in expected_hashes.items():
            if name_counts.get(entry, 0) == 0:
                raise VerificationError(f"APK missing hashed entry {entry}")
            with zf.open(entry, "r") as stream:
                actual_digest = sha256_stream(stream)
            if actual_digest != expected_digest:
                raise VerificationError(
                    f"SHA-256 mismatch for {entry}: "
                    f"actual={actual_digest} expected={expected_digest}"
                )
            print(f"  {entry} sha256={actual_digest}")
        print("OK: model, dictionary and ARM64 ORT libraries match SHA256SUMS")


def _run_tool(
    cmd: Sequence[str],
    *,
    env: Optional[Dict[str, str]] = None,
) -> subprocess.CompletedProcess[str]:
    try:
        return subprocess.run(
            list(cmd),
            capture_output=True,
            text=True,
            check=False,
            env=env,
        )
    except FileNotFoundError as exc:
        raise VerificationError(f"required tool not found: {cmd[0]}") from exc


def inspect_elf_and_needed(
    so_path: pathlib.Path,
    *,
    readelf_bin: Optional[str] = None,
    env: Optional[Dict[str, str]] = None,
) -> Tuple[str, List[str]]:
    tool = readelf_bin or shutil.which(
        "readelf", path=env.get("PATH") if env else None
    )
    if not tool:
        raise VerificationError("readelf not found on PATH")

    hdr = _run_tool([tool, "-h", str(so_path)], env=env)
    if hdr.returncode != 0:
        detail = (hdr.stderr or hdr.stdout).strip()
        raise VerificationError(
            f"readelf -h failed for {so_path.name}: {detail or f'exit {hdr.returncode}'}"
        )
    machine = ""
    for line in hdr.stdout.splitlines():
        match = re.match(r"^\s*Machine:\s*(.+?)\s*$", line)
        if match:
            machine = match.group(1)
            break
    if machine != "AArch64":
        raise VerificationError(f"{so_path.name} machine={machine!r} (expected 'AArch64')")

    dyn = _run_tool([tool, "-d", str(so_path)], env=env)
    if dyn.returncode != 0:
        detail = (dyn.stderr or dyn.stdout).strip()
        raise VerificationError(
            f"readelf -d failed for {so_path.name}: {detail or f'exit {dyn.returncode}'}"
        )
    needed: List[str] = []
    for line in dyn.stdout.splitlines():
        if "(NEEDED)" not in line:
            continue
        match = re.search(r"\[([^\]]+)\]", line)
        if match:
            needed.append(match.group(1))
    if not needed:
        raise VerificationError(f"{so_path.name} has no NEEDED dynamic entries")
    for dep in needed:
        if dep not in ALLOWED_NEEDED:
            raise VerificationError(
                f"{so_path.name} needs unexpected shared library {dep}"
            )
    return machine, needed


def check_jni_symbols(
    jni_so_path: pathlib.Path,
    *,
    env: Optional[Dict[str, str]] = None,
) -> str:
    search_path = env.get("PATH") if env is not None else None
    nm_bin = shutil.which("nm", path=search_path)
    if nm_bin:
        proc = _run_tool([nm_bin, "-D", "--defined-only", str(jni_so_path)], env=env)
        if proc.returncode != 0:
            detail = (proc.stderr or proc.stdout).strip()
            raise VerificationError(
                f"nm failed for {jni_so_path.name}: {detail or f'exit {proc.returncode}'}"
            )
        if _nm_has_jni_symbol(proc.stdout):
            return "nm"
        raise VerificationError(
            f"no Java_ai_onnxruntime JNI symbols in {jni_so_path.name} (checked with nm)"
        )

    llvm_nm_bin = shutil.which("llvm-nm", path=search_path)
    if llvm_nm_bin:
        proc = _run_tool(
            [llvm_nm_bin, "-D", "--defined-only", str(jni_so_path)], env=env
        )
        if proc.returncode != 0:
            detail = (proc.stderr or proc.stdout).strip()
            raise VerificationError(
                f"llvm-nm failed for {jni_so_path.name}: {detail or f'exit {proc.returncode}'}"
            )
        if _nm_has_jni_symbol(proc.stdout):
            return "llvm-nm"
        raise VerificationError(
            f"no Java_ai_onnxruntime JNI symbols in {jni_so_path.name} (checked with llvm-nm)"
        )

    readelf_bin = shutil.which("readelf", path=search_path)
    if readelf_bin:
        proc = _run_tool([readelf_bin, "-Ws", "--dyn-syms", str(jni_so_path)], env=env)
        if proc.returncode != 0:
            detail = (proc.stderr or proc.stdout).strip()
            raise VerificationError(
                f"readelf -Ws --dyn-syms failed for {jni_so_path.name}: "
                f"{detail or f'exit {proc.returncode}'}"
            )
        if _readelf_has_jni_symbol(proc.stdout):
            return "readelf"
        raise VerificationError(
            f"no Java_ai_onnxruntime JNI symbols in {jni_so_path.name} (checked with readelf)"
        )

    raise VerificationError(
        "no dynamic symbol inspection tool available (tried nm, llvm-nm, readelf)"
    )


def _nm_has_jni_symbol(output: str) -> bool:
    for line in output.splitlines():
        parts = line.split()
        if len(parts) >= 2:
            sym_type = parts[-2]
            sym_name = parts[-1]
            if sym_type not in ("U", "u") and sym_name.startswith("Java_ai_onnxruntime"):
                return True
    return False


def _readelf_has_jni_symbol(output: str) -> bool:
    for line in output.splitlines():
        parts = line.split()
        if len(parts) >= 8 and parts[0].endswith(":"):
            ndx = parts[6]
            sym_name = parts[7].split("@", 1)[0]
            if ndx != "UND" and sym_name.startswith("Java_ai_onnxruntime"):
                return True
    return False


def check_native_libraries(
    apk_path: pathlib.Path,
    *,
    env: Optional[Dict[str, str]] = None,
) -> None:
    print("== native dependency closure")
    with tempfile.TemporaryDirectory(prefix="fangsong-apk-check-") as tmp_dir:
        tmp_path = pathlib.Path(tmp_dir)
        with zipfile.ZipFile(apk_path, "r") as zf:
            for so_name in NATIVE_LIBRARIES:
                entry = f"lib/arm64-v8a/{so_name}"
                try:
                    with zf.open(entry, "r") as src, open(tmp_path / so_name, "wb") as dst:
                        shutil.copyfileobj(src, dst)
                except KeyError as exc:
                    raise VerificationError(f"APK missing {entry}") from exc

        for so_name in NATIVE_LIBRARIES:
            machine, _needed = inspect_elf_and_needed(tmp_path / so_name, env=env)
            print(f"  {so_name} machine={machine}")
        print(
            "OK: dependency closure is libc/libm/libdl/liblog + libonnxruntime.so only"
        )
        print(
            "   (no libc++_shared.so / libstdc++ requirement; ORT is built with the platform STL)"
        )

        print("== JNI entry symbols")
        tool_used = check_jni_symbols(tmp_path / "libonnxruntime4j_jni.so", env=env)
        print(
            f"OK: libonnxruntime4j_jni.so exports Java_ai_onnxruntime* JNI symbols (via {tool_used})"
        )


def _parse_xmltree_attr_value(raw_val: str) -> Any:
    val = raw_val.strip()
    bool_match = re.match(r"^\(type 0x12\)0x([0-9a-fA-F]+)(?:\s|$)", val)
    if bool_match:
        return int(bool_match.group(1), 16) != 0

    int_match = re.match(r"^\(type 0x(?:10|11)\)0x([0-9a-fA-F]+)(?:\s|$)", val)
    if int_match:
        return int(int_match.group(1), 16)

    str_match = re.match(r'^"((?:[^"\\]|\\.)*)"(?:\s+\(Raw:\s+".*"\))?$', val)
    if str_match:
        return str_match.group(1).replace('\\"', '"').replace("\\\\", "\\")

    return val


def parse_xmltree(xmltree_text: str) -> XmlElement:
    stack: List[Tuple[int, XmlElement]] = []
    roots: List[XmlElement] = []

    for line_no, raw_line in enumerate(xmltree_text.splitlines(), start=1):
        if not raw_line.strip():
            continue
        indent = len(raw_line) - len(raw_line.lstrip(" "))
        stripped = raw_line[indent:]

        if stripped.startswith("N:") or stripped.startswith("C:"):
            continue

        if stripped.startswith("E:"):
            elem_match = re.match(r"^E:\s+([^\s(]+)", stripped)
            if not elem_match:
                raise VerificationError(
                    f"failed to parse xmltree element at line {line_no}: {raw_line!r}"
                )
            tag = elem_match.group(1)
            node = XmlElement(tag=tag)
            while stack and stack[-1][0] >= indent:
                stack.pop()
            if stack:
                stack[-1][1].children.append(node)
            else:
                roots.append(node)
            stack.append((indent, node))
            continue

        if stripped.startswith("A:"):
            attr_match = re.match(r"^A:\s+([^=(]+?)(?:\(0x[0-9a-fA-F]+\))?=(.*)$", stripped)
            if not attr_match:
                raise VerificationError(
                    f"failed to parse xmltree attribute at line {line_no}: {raw_line!r}"
                )
            while stack and stack[-1][0] >= indent:
                stack.pop()
            if not stack:
                raise VerificationError(
                    f"xmltree attribute without parent element at line {line_no}: {raw_line!r}"
                )
            attr_name = attr_match.group(1).strip()
            attr_val = _parse_xmltree_attr_value(attr_match.group(2))
            stack[-1][1].attrs[attr_name] = attr_val
            continue

        raise VerificationError(
            f"unexpected xmltree line at line {line_no}: {raw_line!r}"
        )

    manifests = [r for r in roots if r.tag == "manifest"]
    if len(manifests) != 1:
        raise VerificationError(
            f"expected exactly one <manifest> root in xmltree, found {len(manifests)}"
        )
    return manifests[0]


def _matches_component_name(
    actual_name: Any, short_name: str, package_name: str
) -> bool:
    if not isinstance(actual_name, str):
        return False
    full_name = f"{package_name}{short_name}" if short_name.startswith(".") else short_name
    return actual_name in (short_name, full_name)


def check_manifest_tree(manifest: XmlElement) -> None:
    package_name = manifest.attrs.get("package")
    if not isinstance(package_name, str) or not package_name:
        package_name = DEFAULT_PACKAGE

    # <permission>
    permissions = manifest.findall("permission")
    if len(permissions) != 1:
        raise VerificationError(
            f"expected exactly 1 <permission> element, found {len(permissions)}"
        )
    perm_name = permissions[0].attrs.get("android:name")
    if perm_name != CONTROL_PERMISSION:
        raise VerificationError(
            f"unexpected <permission> android:name={perm_name!r} "
            f"(expected {CONTROL_PERMISSION!r})"
        )
    prot = permissions[0].attrs.get("android:protectionLevel")
    if prot not in (2, "signature"):
        raise VerificationError(
            f"<permission> {CONTROL_PERMISSION} protectionLevel={prot!r} "
            "(expected signature / 0x2)"
        )

    # <uses-permission>
    uses_permissions = manifest.findall("uses-permission")
    uses_names = [elem.attrs.get("android:name") for elem in uses_permissions]
    if uses_names != [CONTROL_PERMISSION]:
        raise VerificationError(
            f"<uses-permission> must be exactly [{CONTROL_PERMISSION!r}], got {uses_names!r}"
        )

    # No <receiver> anywhere
    receivers = list(manifest.iter_descendants("receiver"))
    if receivers:
        raise VerificationError(
            f"manifest must not declare any <receiver> elements, found {len(receivers)}"
        )

    # <application>
    apps = manifest.findall("application")
    if len(apps) != 1:
        raise VerificationError(
            f"expected exactly 1 <application> element, found {len(apps)}"
        )
    app = apps[0]
    if app.attrs.get("android:extractNativeLibs") is not True:
        raise VerificationError(
            "<application> must declare android:extractNativeLibs=true "
            f"(got {app.attrs.get('android:extractNativeLibs')!r})"
        )
    if app.attrs.get("android:allowBackup") is not False:
        raise VerificationError(
            "<application> must declare android:allowBackup=false "
            f"(got {app.attrs.get('android:allowBackup')!r})"
        )

    # <service android:name=".OcrService" | "com.ruisui.fangsong.OcrService">
    ocr_services = [
        svc
        for svc in app.findall("service")
        if _matches_component_name(
            svc.attrs.get("android:name"), ".OcrService", package_name
        )
    ]
    if len(ocr_services) != 1:
        raise VerificationError(
            f"expected exactly 1 OcrService <service> element, found {len(ocr_services)}"
        )
    ocr_svc = ocr_services[0]
    if ocr_svc.attrs.get("android:process") != ":ocr":
        raise VerificationError(
            "OcrService must bind android:process=\":ocr\" "
            f"(got {ocr_svc.attrs.get('android:process')!r})"
        )
    if ocr_svc.attrs.get("android:exported") is not True:
        raise VerificationError(
            "OcrService must bind android:exported=true "
            f"(got {ocr_svc.attrs.get('android:exported')!r})"
        )

    # <activity android:name=".OcrSelfTestActivity">
    selftest_acts = [
        act
        for act in app.findall("activity")
        if _matches_component_name(
            act.attrs.get("android:name"), ".OcrSelfTestActivity", package_name
        )
    ]
    if len(selftest_acts) != 1:
        raise VerificationError(
            "expected exactly 1 OcrSelfTestActivity <activity> element, "
            f"found {len(selftest_acts)}"
        )
    if selftest_acts[0].attrs.get("android:exported") is not False:
        raise VerificationError(
            "OcrSelfTestActivity must explicitly declare android:exported=false "
            f"(got {selftest_acts[0].attrs.get('android:exported')!r})"
        )

    # <activity android:name=".ControlActivity">
    control_acts = [
        act
        for act in app.findall("activity")
        if _matches_component_name(
            act.attrs.get("android:name"), ".ControlActivity", package_name
        )
    ]
    if len(control_acts) != 1:
        raise VerificationError(
            "expected exactly 1 ControlActivity <activity> element, "
            f"found {len(control_acts)}"
        )
    if control_acts[0].attrs.get("android:exported") is not True:
        raise VerificationError(
            "ControlActivity must declare android:exported=true "
            f"(got {control_acts[0].attrs.get('android:exported')!r})"
        )


def check_manifest(
    apk_path: pathlib.Path,
    build_tools: pathlib.Path,
    *,
    env: Optional[Dict[str, str]] = None,
) -> None:
    print("== manifest")
    aapt = build_tools / "aapt"
    if not aapt.is_file():
        raise VerificationError(
            f"missing aapt at {aapt} (set ANDROID_BUILD_TOOLS to override)"
        )
    proc = _run_tool(
        [str(aapt), "dump", "xmltree", str(apk_path), "AndroidManifest.xml"],
        env=env,
    )
    if proc.returncode != 0:
        detail = (proc.stderr or proc.stdout).strip()
        raise VerificationError(
            f"aapt dump xmltree failed: {detail or f'exit {proc.returncode}'}"
        )
    manifest = parse_xmltree(proc.stdout)
    check_manifest_tree(manifest)
    print(
        "OK: :ocr service, ControlActivity, OcrSelfTestActivity, permissions and extractNativeLibs=true verified"
    )


def extract_first_cert_sha256(apksigner_output: str) -> str:
    for line in apksigner_output.splitlines():
        match = re.search(
            r"certificate SHA-256 digest:\s*([0-9a-fA-F:]{64,})",
            line,
            re.IGNORECASE,
        )
        if match:
            return normalize_sha256(match.group(1))
    raise VerificationError(
        "apksigner output did not contain a certificate SHA-256 digest"
    )


def read_keystore_cert_sha256(
    keystore_path: pathlib.Path,
    *,
    storepass: str = "android",
    alias: str = "android",
    env: Optional[Dict[str, str]] = None,
) -> str:
    if not keystore_path.is_file():
        raise VerificationError(f"local keystore not found: {keystore_path}")
    keytool_bin = shutil.which(
        "keytool", path=env.get("PATH") if env is not None else None
    )
    if not keytool_bin:
        raise VerificationError("keytool not found on PATH for USE_LOCAL_KEYSTORE")
    proc = _run_tool(
        [
            keytool_bin,
            "-list",
            "-v",
            "-keystore",
            str(keystore_path),
            "-storepass",
            storepass,
            "-alias",
            alias,
        ],
        env=env,
    )
    if proc.returncode != 0:
        detail = (proc.stderr or proc.stdout).strip()
        raise VerificationError(
            f"keytool failed reading {keystore_path}: {detail or f'exit {proc.returncode}'}"
        )
    for line in proc.stdout.splitlines():
        match = re.search(r"SHA256:\s*([0-9a-fA-F:]{64,})", line)
        if match:
            return normalize_sha256(match.group(1))
    raise VerificationError(
        f"keytool output for {keystore_path} did not contain a SHA256 fingerprint"
    )


def check_signature(
    apk_path: pathlib.Path,
    build_tools: pathlib.Path,
    expected_cert: str,
    *,
    env: Optional[Dict[str, str]] = None,
) -> str:
    print("== signature")
    apksigner = build_tools / "apksigner"
    if not apksigner.is_file():
        raise VerificationError(
            f"missing apksigner at {apksigner} (set ANDROID_BUILD_TOOLS to override)"
        )
    proc = _run_tool(
        [str(apksigner), "verify", "--print-certs", str(apk_path)],
        env=env,
    )
    if proc.returncode != 0:
        detail = (proc.stderr or proc.stdout).strip()
        raise VerificationError(
            f"apksigner verify failed: {detail or f'exit {proc.returncode}'}"
        )
    actual_cert = extract_first_cert_sha256(proc.stdout)
    expected_norm = normalize_sha256(expected_cert)
    if actual_cert != expected_norm:
        raise VerificationError(
            f"signer cert {actual_cert} != {expected_norm}"
        )
    print(f"OK: signer certificate unchanged ({actual_cert})")
    return actual_cert


def verify_apk(
    apk_path: pathlib.Path,
    root: pathlib.Path,
    *,
    build_tools: pathlib.Path,
    expected_cert: str,
    env: Optional[Dict[str, str]] = None,
) -> None:
    expected_hashes = load_expected_apk_hashes(root)
    check_apk_entries_and_hashes(apk_path, expected_hashes)
    check_native_libraries(apk_path, env=env)
    check_manifest(apk_path, build_tools, env=env)
    check_signature(apk_path, build_tools, expected_cert, env=env)
    print(
        "PACKAGING_CHECKS_OK: model, dict, arm64 ORT closure, :ocr service, signature "
        "(static only; dlopen untested)"
    )


def _truthy(value: Optional[str]) -> bool:
    return bool(value and value.strip().lower() in ("1", "true", "yes", "on"))


def main(argv: Optional[Sequence[str]] = None) -> int:
    default_root = pathlib.Path(__file__).resolve().parents[2]
    parser = argparse.ArgumentParser(
        description="Static packaging verification for the fangsong Android APK."
    )
    parser.add_argument(
        "apk",
        nargs="?",
        default="build/fangsong-p0.apk",
        help="Path to the APK file to verify (default: build/fangsong-p0.apk)",
    )
    parser.add_argument(
        "--root",
        default=str(default_root),
        help="Repository root directory containing SHA256SUMS files",
    )
    parser.add_argument(
        "--build-tools",
        default=os.environ.get("ANDROID_BUILD_TOOLS", DEFAULT_BUILD_TOOLS),
        help="Android SDK build-tools directory containing aapt and apksigner",
    )
    parser.add_argument(
        "--expected-cert",
        default=os.environ.get("EXPECTED_CERT", ""),
        help="Expected signer certificate SHA-256 hex digest",
    )
    parser.add_argument(
        "--use-local-keystore",
        action="store_true",
        default=_truthy(os.environ.get("USE_LOCAL_KEYSTORE")),
        help="Derive expected signer certificate SHA-256 from local keystore",
    )
    parser.add_argument(
        "--keystore",
        default=os.environ.get("KEYSTORE_PATH", ""),
        help="Local keystore path (default: <root>/build/ks.jks)",
    )
    parser.add_argument(
        "--keystore-pass",
        default=os.environ.get("KEYSTORE_PASS", "android"),
        help="Local keystore password (default: android)",
    )
    parser.add_argument(
        "--keystore-alias",
        default=os.environ.get("KEYSTORE_ALIAS", "android"),
        help="Local keystore alias (default: android)",
    )
    args = parser.parse_args(argv)

    root = pathlib.Path(args.root).resolve()
    apk_path = pathlib.Path(args.apk)
    if not apk_path.is_absolute():
        apk_path = (root / apk_path).resolve()
    build_tools = pathlib.Path(args.build_tools)

    try:
        if args.expected_cert:
            expected_cert = args.expected_cert
        elif args.use_local_keystore:
            ks_path = (
                pathlib.Path(args.keystore)
                if args.keystore
                else root / "build/ks.jks"
            )
            expected_cert = read_keystore_cert_sha256(
                ks_path,
                storepass=args.keystore_pass,
                alias=args.keystore_alias,
            )
        else:
            expected_cert = DEFAULT_EXPECTED_CERT

        verify_apk(
            apk_path,
            root,
            build_tools=build_tools,
            expected_cert=expected_cert,
        )
    except VerificationError as exc:
        print(f"FAIL: {exc}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
