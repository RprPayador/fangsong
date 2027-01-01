#!/usr/bin/env python3
"""Deterministic positive and negative regression tests for check_android_packaging.

Runs completely offline with zero external Android SDK dependencies using
synthetic ZIP APKs, mocked aapt/apksigner/readelf/nm binaries, and real
repository ARM64 .so files.
"""

from __future__ import annotations

import hashlib
import os
import pathlib
import shutil
import stat
import subprocess
import sys
import tempfile
import unittest
import warnings
import zipfile

SCRIPT_DIR = pathlib.Path(__file__).resolve().parent
REPO_ROOT = SCRIPT_DIR.parents[1]
sys.path.insert(0, str(SCRIPT_DIR))

import check_android_packaging as verifier  # noqa: E402


VALID_XMLTREE = """\
N: android=http://schemas.android.com/apk/res/android
  E: manifest (line=2)
    A: android:versionCode(0x0101021b)=(type 0x10)0x84
    A: android:versionName(0x0101021c)="6.0-safety-r38" (Raw: "6.0-safety-r38")
    A: package="com.ruisui.fangsong" (Raw: "com.ruisui.fangsong")
    E: uses-sdk (line=4)
      A: android:minSdkVersion(0x0101020c)=(type 0x10)0x18
      A: android:targetSdkVersion(0x01010270)=(type 0x10)0x21
    E: permission (line=5)
      A: android:name(0x01010003)="com.ruisui.fangsong.permission.CONTROL" (Raw: "com.ruisui.fangsong.permission.CONTROL")
      A: android:protectionLevel(0x01010009)=(type 0x11)0x2
    E: uses-permission (line=7)
      A: android:name(0x01010003)="com.ruisui.fangsong.permission.CONTROL" (Raw: "com.ruisui.fangsong.permission.CONTROL")
    E: queries (line=8)
      E: package (line=9)
        A: android:name(0x01010003)="com.samsung.android.app.notes" (Raw: "com.samsung.android.app.notes")
    E: application (line=11)
      A: android:label(0x01010001)="仿宋手写" (Raw: "仿宋手写")
      A: android:allowBackup(0x01010280)=(type 0x12)0x0
      A: android:extractNativeLibs(0x010104ea)=(type 0x12)0xffffffff
      E: activity (line=12)
        A: android:name(0x01010003)=".ControlActivity" (Raw: ".ControlActivity")
        A: android:exported(0x01010010)=(type 0x12)0xffffffff
      E: activity (line=19)
        A: android:name(0x01010003)=".OcrSelfTestActivity" (Raw: ".OcrSelfTestActivity")
        A: android:exported(0x01010010)=(type 0x12)0x0
      E: service (line=21)
        A: android:name(0x01010003)=".OcrService" (Raw: ".OcrService")
        A: android:exported(0x01010010)=(type 0x12)0xffffffff
        A: android:process(0x01010011)=":ocr" (Raw: ":ocr")
"""


def _sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def _write_executable(path: pathlib.Path, content: str) -> None:
    path.write_text(content, encoding="utf-8")
    path.chmod(path.stat().st_mode | stat.S_IXUSR | stat.S_IXGRP | stat.S_IXOTH)


def _make_synthetic_apk(
    dest: pathlib.Path,
    entries: dict[str, bytes],
) -> None:
    with zipfile.ZipFile(dest, "w", compression=zipfile.ZIP_STORED) as zf:
        for name, data in entries.items():
            zf.writestr(name, data)


class TestZipAndSha256Checks(unittest.TestCase):
    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory(prefix="fangsong-test-zip-")
        self.tmp_path = pathlib.Path(self.tmp.name)
        self.entries = {
            "assets/ocr/ppocrv5_mobile_rec.onnx": b"onnx-model-bytes-v1",
            "assets/ocr/ppocrv5_dict.txt": b"a\nb\nc\n",
            "assets/lm/macbert4csc_int8.onnx.gz": b"gz-lm-bytes-v1",
            "assets/lm/vocab.txt": b"[PAD]\n[UNK]\n[CLS]\n[SEP]\n[MASK]\n",
            "assets/lm/jieba_cjk_dict.tsv": b"\xe5\x91\xa8\xe5\x9b\xb4\t5681\n",
            "lib/arm64-v8a/libonnxruntime.so": b"ort-so-bytes",
            "lib/arm64-v8a/libonnxruntime4j_jni.so": b"ort-jni-so-bytes",
            "classes.dex": b"dex\n035\x00",
        }
        self.expected_hashes = {
            k: _sha256(v)
            for k, v in self.entries.items()
            if k != "classes.dex"
        }

    def tearDown(self) -> None:
        self.tmp.cleanup()

    def test_valid_entries_and_hashes_pass(self) -> None:
        apk = self.tmp_path / "good.apk"
        _make_synthetic_apk(apk, self.entries)
        verifier.check_apk_entries_and_hashes(apk, self.expected_hashes)

    def test_missing_required_entry_rejected(self) -> None:
        bad_entries = dict(self.entries)
        del bad_entries["assets/ocr/ppocrv5_dict.txt"]
        apk = self.tmp_path / "missing.apk"
        _make_synthetic_apk(apk, bad_entries)
        with self.assertRaisesRegex(verifier.VerificationError, "APK missing assets/ocr/ppocrv5_dict.txt"):
            verifier.check_apk_entries_and_hashes(apk, self.expected_hashes)

    def test_extra_x86_64_native_lib_rejected(self) -> None:
        bad_entries = dict(self.entries)
        bad_entries["lib/x86_64/libonnxruntime.so"] = b"x86-payload"
        apk = self.tmp_path / "x86.apk"
        _make_synthetic_apk(apk, bad_entries)
        with self.assertRaisesRegex(verifier.VerificationError, "non-ARM64 native library.*x86_64"):
            verifier.check_apk_entries_and_hashes(apk, self.expected_hashes)

    def test_extra_armeabi_v7a_native_lib_rejected(self) -> None:
        bad_entries = dict(self.entries)
        bad_entries["lib/armeabi-v7a/libfoo.so"] = b"arm32-payload"
        apk = self.tmp_path / "arm32.apk"
        _make_synthetic_apk(apk, bad_entries)
        with self.assertRaisesRegex(verifier.VerificationError, "non-ARM64 native library.*armeabi-v7a"):
            verifier.check_apk_entries_and_hashes(apk, self.expected_hashes)

    def test_tampered_model_bytes_rejected(self) -> None:
        bad_entries = dict(self.entries)
        bad_entries["assets/ocr/ppocrv5_mobile_rec.onnx"] = b"tampered-model-bytes"
        apk = self.tmp_path / "tampered_model.apk"
        _make_synthetic_apk(apk, bad_entries)
        with self.assertRaisesRegex(verifier.VerificationError, "SHA-256 mismatch.*ppocrv5_mobile_rec.onnx"):
            verifier.check_apk_entries_and_hashes(apk, self.expected_hashes)

    def test_missing_lm_asset_rejected(self) -> None:
        bad_entries = dict(self.entries)
        del bad_entries["assets/lm/jieba_cjk_dict.tsv"]
        apk = self.tmp_path / "missing_lm.apk"
        _make_synthetic_apk(apk, bad_entries)
        with self.assertRaisesRegex(verifier.VerificationError, "APK missing assets/lm/jieba_cjk_dict.tsv"):
            verifier.check_apk_entries_and_hashes(apk, self.expected_hashes)

    def test_tampered_lm_model_rejected(self) -> None:
        bad_entries = dict(self.entries)
        bad_entries["assets/lm/macbert4csc_int8.onnx.gz"] = b"tampered-lm-gz"
        apk = self.tmp_path / "tampered_lm.apk"
        _make_synthetic_apk(apk, bad_entries)
        with self.assertRaisesRegex(verifier.VerificationError, "SHA-256 mismatch.*macbert4csc_int8.onnx.gz"):
            verifier.check_apk_entries_and_hashes(apk, self.expected_hashes)

    def test_truncated_so_bytes_rejected_by_sha256(self) -> None:
        bad_entries = dict(self.entries)
        bad_entries["lib/arm64-v8a/libonnxruntime.so"] = b"ort"
        apk = self.tmp_path / "truncated_so.apk"
        _make_synthetic_apk(apk, bad_entries)
        with self.assertRaisesRegex(verifier.VerificationError, "SHA-256 mismatch.*libonnxruntime.so"):
            verifier.check_apk_entries_and_hashes(apk, self.expected_hashes)

    def test_duplicate_required_entry_rejected(self) -> None:
        apk = self.tmp_path / "dup.apk"
        with warnings.catch_warnings():
            warnings.simplefilter("ignore", UserWarning)
            with zipfile.ZipFile(apk, "w", compression=zipfile.ZIP_STORED) as zf:
                for name, data in self.entries.items():
                    zf.writestr(name, data)
                zf.writestr("lib/arm64-v8a/libonnxruntime.so", b"second-copy")
        with self.assertRaisesRegex(verifier.VerificationError, "duplicate entry"):
            verifier.check_apk_entries_and_hashes(apk, self.expected_hashes)


class TestNativeElfAndJniChecks(unittest.TestCase):
    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory(prefix="fangsong-test-elf-")
        self.tmp_path = pathlib.Path(self.tmp.name)
        ort_jni_dir = REPO_ROOT / "third_party/onnxruntime-android-1.19.2/jni/arm64-v8a"
        self.ort_so = ort_jni_dir / "libonnxruntime.so"
        self.jni_so = ort_jni_dir / "libonnxruntime4j_jni.so"

    def tearDown(self) -> None:
        self.tmp.cleanup()

    def _make_apk_with_real_sos(self, name: str = "real_sos.apk") -> pathlib.Path:
        apk = self.tmp_path / name
        with zipfile.ZipFile(apk, "w", compression=zipfile.ZIP_STORED) as zf:
            zf.write(self.ort_so, "lib/arm64-v8a/libonnxruntime.so")
            zf.write(self.jni_so, "lib/arm64-v8a/libonnxruntime4j_jni.so")
        return apk

    def test_real_arm64_sos_extracted_from_apk_pass(self) -> None:
        apk = self._make_apk_with_real_sos()
        verifier.check_native_libraries(apk)

    def test_truncated_so_inside_apk_fails_even_though_source_tree_is_intact(self) -> None:
        apk = self.tmp_path / "truncated_elf.apk"
        with zipfile.ZipFile(apk, "w", compression=zipfile.ZIP_STORED) as zf:
            zf.writestr("lib/arm64-v8a/libonnxruntime.so", b"\x7fELF" + b"\x00" * 16)
            zf.write(self.jni_so, "lib/arm64-v8a/libonnxruntime4j_jni.so")
        with self.assertRaisesRegex(verifier.VerificationError, "readelf -h failed|machine="):
            verifier.check_native_libraries(apk)

    def test_jni_falls_back_to_readelf_when_nm_missing(self) -> None:
        readelf_real = shutil.which("readelf")
        self.assertIsNotNone(readelf_real, "readelf must be installed on host")
        bin_dir = self.tmp_path / "bin_no_nm"
        bin_dir.mkdir()
        os.symlink(readelf_real, bin_dir / "readelf")
        env = dict(os.environ, PATH=str(bin_dir))
        tool_used = verifier.check_jni_symbols(self.jni_so, env=env)
        self.assertEqual(tool_used, "readelf")

    def test_jni_fails_closed_when_no_symbol_tool_on_path(self) -> None:
        empty_dir = self.tmp_path / "empty_bin"
        empty_dir.mkdir()
        env = dict(os.environ, PATH=str(empty_dir))
        with self.assertRaisesRegex(
            verifier.VerificationError,
            "no dynamic symbol inspection tool available",
        ):
            verifier.check_jni_symbols(self.jni_so, env=env)

    def test_jni_falls_back_to_llvm_nm_when_nm_missing(self) -> None:
        bin_dir = self.tmp_path / "bin_llvm_nm"
        bin_dir.mkdir()
        _write_executable(
            bin_dir / "llvm-nm",
            "#!/bin/sh\necho '0000000000001000 T Java_ai_onnxruntime_OrtEnvironment_getEnv'\n",
        )
        env = dict(os.environ, PATH=str(bin_dir))
        tool_used = verifier.check_jni_symbols(self.jni_so, env=env)
        self.assertEqual(tool_used, "llvm-nm")

    def test_jni_rejects_missing_or_undefined_symbols(self) -> None:
        bin_dir = self.tmp_path / "bin_bad_nm"
        bin_dir.mkdir()
        _write_executable(
            bin_dir / "nm",
            "#!/bin/sh\necho '                 U Java_ai_onnxruntime_UndefOnly'\n",
        )
        env = dict(os.environ, PATH=str(bin_dir))
        with self.assertRaisesRegex(verifier.VerificationError, "no Java_ai_onnxruntime JNI symbols"):
            verifier.check_jni_symbols(self.jni_so, env=env)

    def test_unexpected_needed_library_rejected(self) -> None:
        bin_dir = self.tmp_path / "bin_bad_needed"
        bin_dir.mkdir()
        _write_executable(
            bin_dir / "readelf",
            """#!/bin/sh
if [ "$1" = "-h" ]; then
  echo "  Machine:                           AArch64"
else
  echo " 0x0000000000000001 (NEEDED)             Shared library: [libc.so]"
  echo " 0x0000000000000001 (NEEDED)             Shared library: [libc++_shared.so]"
fi
""",
        )
        env = dict(os.environ, PATH=str(bin_dir))
        with self.assertRaisesRegex(verifier.VerificationError, "unexpected shared library libc\\+\\+_shared\\.so"):
            verifier.inspect_elf_and_needed(self.ort_so, env=env)


class TestManifestTreeChecks(unittest.TestCase):
    def test_valid_manifest_passes(self) -> None:
        tree = verifier.parse_xmltree(VALID_XMLTREE)
        verifier.check_manifest_tree(tree)

    def test_valid_manifest_with_fully_qualified_ocr_service_passes(self) -> None:
        xml = VALID_XMLTREE.replace(
            '".OcrService"', '"com.ruisui.fangsong.OcrService"'
        )
        tree = verifier.parse_xmltree(xml)
        verifier.check_manifest_tree(tree)

    def test_ocr_process_on_wrong_service_rejected(self) -> None:
        # Process ":ocr" exists on OtherService, while OcrService has no process attr.
        xml = VALID_XMLTREE.replace(
            '        A: android:process(0x01010011)=":ocr" (Raw: ":ocr")\n',
            """      E: service (line=22)
        A: android:name(0x01010003)=".OtherService" (Raw: ".OtherService")
        A: android:exported(0x01010010)=(type 0x12)0x0
        A: android:process(0x01010011)=":ocr" (Raw: ":ocr")
""",
        )
        tree = verifier.parse_xmltree(xml)
        with self.assertRaisesRegex(verifier.VerificationError, 'OcrService must bind android:process=":ocr"'):
            verifier.check_manifest_tree(tree)

    def test_ocr_service_not_exported_rejected(self) -> None:
        xml = VALID_XMLTREE.replace(
            '      E: service (line=21)\n'
            '        A: android:name(0x01010003)=".OcrService" (Raw: ".OcrService")\n'
            '        A: android:exported(0x01010010)=(type 0x12)0xffffffff\n',
            '      E: service (line=21)\n'
            '        A: android:name(0x01010003)=".OcrService" (Raw: ".OcrService")\n'
            '        A: android:exported(0x01010010)=(type 0x12)0x0\n',
        )
        tree = verifier.parse_xmltree(xml)
        with self.assertRaisesRegex(verifier.VerificationError, "OcrService must bind android:exported=true"):
            verifier.check_manifest_tree(tree)

    def test_selftest_activity_exported_true_rejected(self) -> None:
        xml = VALID_XMLTREE.replace(
            '        A: android:name(0x01010003)=".OcrSelfTestActivity" (Raw: ".OcrSelfTestActivity")\n'
            '        A: android:exported(0x01010010)=(type 0x12)0x0\n',
            '        A: android:name(0x01010003)=".OcrSelfTestActivity" (Raw: ".OcrSelfTestActivity")\n'
            '        A: android:exported(0x01010010)=(type 0x12)0xffffffff\n',
        )
        tree = verifier.parse_xmltree(xml)
        with self.assertRaisesRegex(verifier.VerificationError, "OcrSelfTestActivity must explicitly declare android:exported=false"):
            verifier.check_manifest_tree(tree)

    def test_selftest_activity_missing_exported_rejected(self) -> None:
        xml = VALID_XMLTREE.replace(
            '        A: android:name(0x01010003)=".OcrSelfTestActivity" (Raw: ".OcrSelfTestActivity")\n'
            '        A: android:exported(0x01010010)=(type 0x12)0x0\n',
            '        A: android:name(0x01010003)=".OcrSelfTestActivity" (Raw: ".OcrSelfTestActivity")\n',
        )
        tree = verifier.parse_xmltree(xml)
        with self.assertRaisesRegex(verifier.VerificationError, "OcrSelfTestActivity must explicitly declare android:exported=false"):
            verifier.check_manifest_tree(tree)

    def test_control_activity_not_exported_rejected(self) -> None:
        xml = VALID_XMLTREE.replace(
            '        A: android:name(0x01010003)=".ControlActivity" (Raw: ".ControlActivity")\n'
            '        A: android:exported(0x01010010)=(type 0x12)0xffffffff\n',
            '        A: android:name(0x01010003)=".ControlActivity" (Raw: ".ControlActivity")\n'
            '        A: android:exported(0x01010010)=(type 0x12)0x0\n',
        )
        tree = verifier.parse_xmltree(xml)
        with self.assertRaisesRegex(verifier.VerificationError, "ControlActivity must declare android:exported=true"):
            verifier.check_manifest_tree(tree)

    def test_application_allow_backup_true_rejected(self) -> None:
        xml = VALID_XMLTREE.replace(
            "A: android:allowBackup(0x01010280)=(type 0x12)0x0",
            "A: android:allowBackup(0x01010280)=(type 0x12)0xffffffff",
        )
        tree = verifier.parse_xmltree(xml)
        with self.assertRaisesRegex(verifier.VerificationError, "android:allowBackup=false"):
            verifier.check_manifest_tree(tree)

    def test_application_extract_native_libs_false_rejected(self) -> None:
        xml = VALID_XMLTREE.replace(
            "A: android:extractNativeLibs(0x010104ea)=(type 0x12)0xffffffff",
            "A: android:extractNativeLibs(0x010104ea)=(type 0x12)0x0",
        )
        tree = verifier.parse_xmltree(xml)
        with self.assertRaisesRegex(verifier.VerificationError, "android:extractNativeLibs=true"):
            verifier.check_manifest_tree(tree)

    def test_extra_uses_permission_rejected(self) -> None:
        xml = VALID_XMLTREE.replace(
            '    E: queries (line=8)\n',
            '    E: uses-permission (line=8)\n'
            '      A: android:name(0x01010003)="android.permission.INTERNET" (Raw: "android.permission.INTERNET")\n'
            '    E: queries (line=9)\n',
        )
        tree = verifier.parse_xmltree(xml)
        with self.assertRaisesRegex(verifier.VerificationError, "<uses-permission> must be exactly"):
            verifier.check_manifest_tree(tree)

    def test_non_signature_protection_level_rejected(self) -> None:
        xml = VALID_XMLTREE.replace(
            "A: android:protectionLevel(0x01010009)=(type 0x11)0x2",
            "A: android:protectionLevel(0x01010009)=(type 0x11)0x0",
        )
        tree = verifier.parse_xmltree(xml)
        with self.assertRaisesRegex(verifier.VerificationError, "protectionLevel=0"):
            verifier.check_manifest_tree(tree)

    def test_receiver_element_rejected(self) -> None:
        xml = VALID_XMLTREE + (
            '      E: receiver (line=25)\n'
            '        A: android:name(0x01010003)=".ControlReceiver" (Raw: ".ControlReceiver")\n'
        )
        tree = verifier.parse_xmltree(xml)
        with self.assertRaisesRegex(verifier.VerificationError, "must not declare any <receiver>"):
            verifier.check_manifest_tree(tree)


class TestEndToEndShellAndOverrides(unittest.TestCase):
    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory(prefix="fangsong-test-e2e-")
        self.tmp_path = pathlib.Path(self.tmp.name)
        self.fake_bt = self.tmp_path / "build-tools"
        self.fake_bt.mkdir()
        self.custom_cert = "a" * 64

        xml_file = self.tmp_path / "manifest.xmltree"
        xml_file.write_text(VALID_XMLTREE, encoding="utf-8")
        _write_executable(
            self.fake_bt / "aapt",
            f'#!/bin/sh\ncat "{xml_file}"\n',
        )
        # Emit many lines after the SHA-256 digest to prove no SIGPIPE under pipefail.
        _write_executable(
            self.fake_bt / "apksigner",
            f"""#!/bin/sh
echo "Signer #1 certificate DN: CN=Test"
echo "Signer #1 certificate SHA-256 digest: {self.custom_cert}"
i=0
while [ "$i" -lt 2000 ]; do
  echo "extra apksigner detail line $i"
  i=$((i + 1))
done
""",
        )

        # Build a synthetic APK containing the real repo assets & ARM64 .so files
        # so SHA256SUMS, readelf, and nm all run against genuine repo artifacts.
        self.apk = self.tmp_path / "synthetic-valid.apk"
        with zipfile.ZipFile(self.apk, "w", compression=zipfile.ZIP_STORED) as zf:
            zf.write(
                REPO_ROOT / "assets/ocr/ppocrv5_mobile_rec.onnx",
                "assets/ocr/ppocrv5_mobile_rec.onnx",
            )
            zf.write(
                REPO_ROOT / "assets/ocr/ppocrv5_dict.txt",
                "assets/ocr/ppocrv5_dict.txt",
            )
            zf.write(
                REPO_ROOT / "assets/lm/macbert4csc_int8.onnx.gz",
                "assets/lm/macbert4csc_int8.onnx.gz",
            )
            zf.write(
                REPO_ROOT / "assets/lm/vocab.txt",
                "assets/lm/vocab.txt",
            )
            zf.write(
                REPO_ROOT / "assets/lm/jieba_cjk_dict.tsv",
                "assets/lm/jieba_cjk_dict.tsv",
            )
            zf.write(
                REPO_ROOT / "third_party/onnxruntime-android-1.19.2/jni/arm64-v8a/libonnxruntime.so",
                "lib/arm64-v8a/libonnxruntime.so",
            )
            zf.write(
                REPO_ROOT / "third_party/onnxruntime-android-1.19.2/jni/arm64-v8a/libonnxruntime4j_jni.so",
                "lib/arm64-v8a/libonnxruntime4j_jni.so",
            )
            zf.writestr("classes.dex", b"dex\n035\x00")

    def tearDown(self) -> None:
        self.tmp.cleanup()

    def test_shell_wrapper_succeeds_with_env_overrides_and_multiline_apksigner(self) -> None:
        env = dict(
            os.environ,
            ANDROID_BUILD_TOOLS=str(self.fake_bt),
            EXPECTED_CERT=self.custom_cert,
        )
        proc = subprocess.run(
            ["bash", str(REPO_ROOT / "tools/ocr/check_android_packaging.sh"), str(self.apk)],
            capture_output=True,
            text=True,
            env=env,
        )
        self.assertEqual(
            proc.returncode,
            0,
            f"expected success, got rc={proc.returncode}\nstdout:\n{proc.stdout}\nstderr:\n{proc.stderr}",
        )
        self.assertIn("PACKAGING_CHECKS_OK:", proc.stdout)

    def test_shell_wrapper_fails_on_cert_mismatch(self) -> None:
        env = dict(
            os.environ,
            ANDROID_BUILD_TOOLS=str(self.fake_bt),
            EXPECTED_CERT="b" * 64,
        )
        proc = subprocess.run(
            ["bash", str(REPO_ROOT / "tools/ocr/check_android_packaging.sh"), str(self.apk)],
            capture_output=True,
            text=True,
            env=env,
        )
        self.assertNotEqual(proc.returncode, 0)
        self.assertIn("signer cert", proc.stderr)

    def test_use_local_keystore_flag_derives_cert_via_keytool(self) -> None:
        keytool_bin = shutil.which("keytool")
        if not keytool_bin:
            self.skipTest("keytool not installed")
        ks_path = self.tmp_path / "ks.jks"
        gen = subprocess.run(
            [
                keytool_bin,
                "-genkeypair",
                "-keystore",
                str(ks_path),
                "-storepass",
                "android",
                "-keypass",
                "android",
                "-alias",
                "android",
                "-keyalg",
                "RSA",
                "-keysize",
                "2048",
                "-validity",
                "10",
                "-dname",
                "CN=Test,O=Test,C=US",
            ],
            capture_output=True,
            text=True,
        )
        self.assertEqual(gen.returncode, 0, gen.stderr)
        derived = verifier.read_keystore_cert_sha256(ks_path)
        self.assertRegex(derived, r"^[0-9a-f]{64}$")

        _write_executable(
            self.fake_bt / "apksigner",
            f'#!/bin/sh\necho "Signer #1 certificate SHA-256 digest: {derived}"\n',
        )
        env = dict(
            os.environ,
            ANDROID_BUILD_TOOLS=str(self.fake_bt),
            USE_LOCAL_KEYSTORE="1",
            KEYSTORE_PATH=str(ks_path),
        )
        env.pop("EXPECTED_CERT", None)
        proc = subprocess.run(
            ["bash", str(REPO_ROOT / "tools/ocr/check_android_packaging.sh"), str(self.apk)],
            capture_output=True,
            text=True,
            env=env,
        )
        self.assertEqual(proc.returncode, 0, proc.stderr)
        self.assertIn("PACKAGING_CHECKS_OK:", proc.stdout)


if __name__ == "__main__":
    suite = unittest.defaultTestLoader.loadTestsFromModule(sys.modules[__name__])
    result = unittest.TextTestRunner(verbosity=2, buffer=True).run(suite)
    if not result.wasSuccessful():
        sys.exit(1)
    print(f"PACKAGING_VERIFIER_TESTS_OK: {result.testsRun} tests passed")
