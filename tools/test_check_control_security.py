#!/usr/bin/env python3
"""Positive and negative regression self-tests for tools/check_control_security.sh.

Runs completely offline using only the Python 3 standard library. Every test
executes inside an isolated tempfile.TemporaryDirectory mirror so the working
tree is never modified and no temporary artifacts are left behind.
"""

from __future__ import annotations

import os
import pathlib
import shutil
import stat
import subprocess
import sys
import tempfile
import unittest
import zipfile

REPO_ROOT = pathlib.Path(__file__).resolve().parent.parent

VALID_APK_XMLTREE = """\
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


def _write_executable(path: pathlib.Path, content: str) -> None:
    path.write_text(content, encoding="utf-8")
    path.chmod(path.stat().st_mode | stat.S_IXUSR | stat.S_IXGRP | stat.S_IXOTH)


def _create_isolated_workspace(dest: pathlib.Path) -> pathlib.Path:
    """Create a fast, isolated workspace copy under dest.

    Mutable source/config/icon files and check_control_security.sh are copied
    as real files; large read-only assets/third_party directories are symlinked.
    """
    dest.mkdir(parents=True, exist_ok=True)
    for rel_file in ("AndroidManifest.xml", "build.sh", "test.sh", "THIRD_PARTY.md"):
        shutil.copy2(REPO_ROOT / rel_file, dest / rel_file)

    shutil.copytree(REPO_ROOT / "src", dest / "src")

    assets_dir = dest / "assets"
    assets_dir.mkdir()
    shutil.copytree(REPO_ROOT / "assets/icons", assets_dir / "icons")
    shutil.copy2(REPO_ROOT / "assets/SHA256SUMS", assets_dir / "SHA256SUMS")
    os.symlink(REPO_ROOT / "assets/glyphs.txt", assets_dir / "glyphs.txt")
    os.symlink(REPO_ROOT / "assets/ocr", assets_dir / "ocr")
    os.symlink(REPO_ROOT / "assets/lm", assets_dir / "lm")

    tools_dir = dest / "tools"
    tools_dir.mkdir()
    shutil.copy2(
        REPO_ROOT / "tools/check_control_security.sh",
        tools_dir / "check_control_security.sh",
    )
    os.symlink(REPO_ROOT / "tools/extract_kalam_formula.py", tools_dir / "extract_kalam_formula.py")
    for rel_tool_dir in ("ocr", "preview"):
        shutil.copytree(REPO_ROOT / "tools" / rel_tool_dir, tools_dir / rel_tool_dir)

    for ro_dir in ("third_party", "licenses", "evidence"):
        os.symlink(REPO_ROOT / ro_dir, dest / ro_dir)

    return dest


def _create_synthetic_apk(
    workspace: pathlib.Path,
    overrides: dict[str, bytes] | None = None,
) -> pathlib.Path:
    overrides = overrides or {}
    apk_path = workspace / "build/fangsong-p0.apk"
    apk_path.parent.mkdir(parents=True, exist_ok=True)
    real_entries = {
        "assets/ocr/ppocrv5_mobile_rec.onnx": REPO_ROOT / "assets/ocr/ppocrv5_mobile_rec.onnx",
        "assets/ocr/ppocrv5_dict.txt": REPO_ROOT / "assets/ocr/ppocrv5_dict.txt",
        "assets/lm/macbert4csc_int8.onnx.gz": REPO_ROOT / "assets/lm/macbert4csc_int8.onnx.gz",
        "assets/lm/vocab.txt": REPO_ROOT / "assets/lm/vocab.txt",
        "assets/lm/jieba_cjk_dict.tsv": REPO_ROOT / "assets/lm/jieba_cjk_dict.tsv",
        "lib/arm64-v8a/libonnxruntime.so": REPO_ROOT / "third_party/onnxruntime-android-1.19.2/jni/arm64-v8a/libonnxruntime.so",
        "lib/arm64-v8a/libonnxruntime4j_jni.so": REPO_ROOT / "third_party/onnxruntime-android-1.19.2/jni/arm64-v8a/libonnxruntime4j_jni.so",
        "assets/icons/toolbar_d_light.png": REPO_ROOT / "assets/icons/toolbar_d_light.png",
        "assets/icons/toolbar_d_dark.png": REPO_ROOT / "assets/icons/toolbar_d_dark.png",
    }
    with zipfile.ZipFile(apk_path, "w", compression=zipfile.ZIP_STORED) as zf:
        for entry, src_path in real_entries.items():
            if entry in overrides:
                zf.writestr(entry, overrides[entry])
            else:
                zf.write(src_path, entry)
    return apk_path


def _create_fake_aapt(bin_dir: pathlib.Path, xmltree_text: str) -> pathlib.Path:
    bin_dir.mkdir(parents=True, exist_ok=True)
    xml_file = bin_dir / "manifest.xmltree"
    xml_file.write_text(xmltree_text, encoding="utf-8")
    aapt_bin = bin_dir / "aapt"
    _write_executable(aapt_bin, f'#!/bin/sh\ncat "{xml_file}"\n')
    return aapt_bin


class TestCheckControlSecurity(unittest.TestCase):
    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory(prefix="fangsong-sec-gate-")
        self.workspace = _create_isolated_workspace(pathlib.Path(self.tmp.name) / "repo")

    def tearDown(self) -> None:
        self.tmp.cleanup()

    def _run_gate(
        self,
        env_overrides: dict[str, str] | None = None,
    ) -> subprocess.CompletedProcess[str]:
        env = dict(os.environ)
        if env_overrides:
            env.update(env_overrides)
        return subprocess.run(
            ["bash", str(self.workspace / "tools/check_control_security.sh")],
            capture_output=True,
            text=True,
            env=env,
        )

    def _assert_rejected(
        self,
        expected_pattern: str,
        env_overrides: dict[str, str] | None = None,
    ) -> None:
        proc = self._run_gate(env_overrides=env_overrides)
        self.assertNotEqual(
            proc.returncode,
            0,
            f"expected non-zero exit for violation ({expected_pattern}), got 0\n"
            f"stdout:\n{proc.stdout}\nstderr:\n{proc.stderr}",
        )
        combined = proc.stdout + "\n" + proc.stderr
        self.assertRegex(
            combined,
            expected_pattern,
            f"expected failure matching {expected_pattern!r}, got:\n{combined}",
        )

    def test_baseline_workspace_passes(self) -> None:
        proc = self._run_gate()
        self.assertEqual(
            proc.returncode,
            0,
            f"baseline failed rc={proc.returncode}\nstdout:\n{proc.stdout}\nstderr:\n{proc.stderr}",
        )
        self.assertIn("CONTROL_STATIC_CHECKS_OK:", proc.stdout)

    def test_ocr_reverse_cache_condition_rejected(self) -> None:
        target = self.workspace / "src/com/ruisui/fangsong/OcrRemoteClient.java"
        src = target.read_text(encoding="utf-8")
        mutated = src.replace(
            "if (response != null && response.isOk()) storeCache(image, response);",
            "if (!response.isOk()) storeCache(image, response);",
            1,
        )
        self.assertNotEqual(src, mutated)
        target.write_text(mutated, encoding="utf-8")
        self._assert_rejected(r"storeCache|!response\.isOk\(\)")

    def test_ocr_store_cache_missing_early_return_rejected(self) -> None:
        target = self.workspace / "src/com/ruisui/fangsong/OcrRemoteClient.java"
        src = target.read_text(encoding="utf-8")
        mutated = src.replace(
            "if (image == null || response == null || !response.isOk()) return;",
            "if (image == null || response == null) return;",
            1,
        )
        self.assertNotEqual(src, mutated)
        target.write_text(mutated, encoding="utf-8")
        self._assert_rejected(r"OcrRemoteClient\.storeCache must return early")

    def test_ocr_store_cache_missing_buffer_delegation_rejected(self) -> None:
        target = self.workspace / "src/com/ruisui/fangsong/OcrRemoteClient.java"
        src = target.read_text(encoding="utf-8")
        mutated = src.replace(
            "buffer.storeCache(image, response, System.nanoTime());",
            "// delegation removed",
            1,
        )
        self.assertNotEqual(src, mutated)
        target.write_text(mutated, encoding="utf-8")
        self._assert_rejected(r"OcrRemoteClient\.storeCache must return early.*delegating to buffer\.storeCache")

    def test_ocr_client_buffer_store_cache_missing_early_return_rejected(self) -> None:
        target = self.workspace / "src/com/ruisui/fangsong/core/OcrClientBuffer.java"
        src = target.read_text(encoding="utf-8")
        mutated = src.replace(
            "if (image == null || response == null || !response.isOk()) return;",
            "if (image == null || response == null) return;",
            1,
        )
        self.assertNotEqual(src, mutated)
        target.write_text(mutated, encoding="utf-8")
        self._assert_rejected(r"OcrClientBuffer\.storeCache must return early")

    def test_exported_selftest_activity_rejected(self) -> None:
        target = self.workspace / "AndroidManifest.xml"
        src = target.read_text(encoding="utf-8")
        mutated = src.replace(
            '<activity android:name=".OcrSelfTestActivity" android:label="仿宋手写离线识别自检"\n'
            '            android:exported="false"',
            '<activity android:name=".OcrSelfTestActivity" android:label="仿宋手写离线识别自检"\n'
            '            android:exported="true"',
            1,
        )
        self.assertNotEqual(src, mutated)
        target.write_text(mutated, encoding="utf-8")
        self._assert_rejected(r"self-test activity must explicitly declare android:exported=false")

    def test_hardcoded_memo_list_activity_rejected(self) -> None:
        target = self.workspace / "src/com/ruisui/fangsong/ControlActivity.java"
        src = target.read_text(encoding="utf-8")
        mutated = src.replace(
            "ControlProtocol.NOTES_HOME_ACTIVITY));",
            'ControlProtocol.NOTES_HOME_ACTIVITY));\n        String leaked = ".memolist.MemoListActivity";',
            1,
        )
        self.assertNotEqual(src, mutated)
        target.write_text(mutated, encoding="utf-8")
        self._assert_rejected(r"MemoListActivity")

    def test_cross_file_find_and_hook_method_rejected(self) -> None:
        target = self.workspace / "src/com/ruisui/fangsong/SamsungBridge.java"
        src = target.read_text(encoding="utf-8")
        idx = src.rfind("}")
        mutated = (
            src[:idx]
            + "\n    private static void rogueHook(ClassLoader cl) {\n"
            + '        de.robv.android.xposed.XposedHelpers.findAndHookMethod("a.B", cl, "m");\n'
            + "    }\n}\n"
        )
        target.write_text(mutated, encoding="utf-8")
        self._assert_rejected(r"findAndHookMethod")

    def test_find_and_hook_constructor_rejected(self) -> None:
        target = self.workspace / "src/com/ruisui/fangsong/FangSongModule.java"
        src = target.read_text(encoding="utf-8")
        idx = src.rfind("}")
        mutated = (
            src[:idx]
            + "\n    private static void rogueCtorHook(ClassLoader cl) {\n"
            + '        XposedHelpers.findAndHookConstructor("a.B", cl);\n'
            + "    }\n}\n"
        )
        target.write_text(mutated, encoding="utf-8")
        self._assert_rejected(r"findAndHookConstructor")

    def test_cross_file_extra_hook_method_rejected(self) -> None:
        target = self.workspace / "src/com/ruisui/fangsong/SamsungBridge.java"
        src = target.read_text(encoding="utf-8")
        idx = src.rfind("}")
        mutated = (
            src[:idx]
            + "\n    private static void rogueExtraHook() {\n"
            + "        de.robv.android.xposed.XposedBridge.hookMethod(null, null);\n"
            + "    }\n}\n"
        )
        target.write_text(mutated, encoding="utf-8")
        self._assert_rejected(r"unexpected XposedBridge\.hookMethod outside FangSongModule\.java")

    def test_static_import_hook_method_rejected(self) -> None:
        target = self.workspace / "src/com/ruisui/fangsong/SamsungBridge.java"
        src = target.read_text(encoding="utf-8")
        pkg_end = src.index("\n") + 1
        with_import = (
            src[:pkg_end]
            + "import static de.robv.android.xposed.XposedBridge.hookMethod;\n"
            + src[pkg_end:]
        )
        idx = with_import.rfind("}")
        mutated = (
            with_import[:idx]
            + "\n    private static void rogueStaticImportHook() {\n"
            + "        hookMethod(null, null);\n"
            + "    }\n}\n"
        )
        target.write_text(mutated, encoding="utf-8")
        self._assert_rejected(r"unexpected XposedBridge\.hookMethod outside FangSongModule\.java")

    def test_multiline_dot_hook_method_rejected(self) -> None:
        target = self.workspace / "src/com/ruisui/fangsong/SamsungBridge.java"
        src = target.read_text(encoding="utf-8")
        idx = src.rfind("}")
        mutated = (
            src[:idx]
            + "\n    private static void rogueMultilineHook() {\n"
            + "        de.robv.android.xposed.XposedBridge\n"
            + "            .hookMethod(null, null);\n"
            + "    }\n}\n"
        )
        target.write_text(mutated, encoding="utf-8")
        self._assert_rejected(r"unexpected XposedBridge\.hookMethod outside FangSongModule\.java")

    def test_conversion_icon_view_deferred_reprobe_missing_panel_refresh_rejected(self) -> None:
        target = self.workspace / "src/com/ruisui/fangsong/FangSongModule.java"
        src = target.read_text(encoding="utf-8")
        anchor = "        private void scheduleDeferredThemeReprobe() {"
        start = src.index(anchor)
        next_method = src.index("        @Override protected void onDetachedFromWindow() {", start)
        segment = src[start:next_method]
        mutated_segment = segment.replace("                        refreshShowingDetailPanelIfAny();\n", "", 1)
        self.assertNotEqual(segment, mutated_segment)
        target.write_text(src[:start] + mutated_segment + src[next_method:], encoding="utf-8")
        self._assert_rejected(r"scheduleDeferredThemeReprobe must cancel pending task")

    def test_conversion_icon_view_on_detach_missing_cancel_rejected(self) -> None:
        target = self.workspace / "src/com/ruisui/fangsong/FangSongModule.java"
        src = target.read_text(encoding="utf-8")
        anchor = "        @Override protected void onDetachedFromWindow() {"
        start = src.index(anchor)
        next_method = src.index("        @Override protected void onConfigurationChanged(Configuration newConfig) {", start)
        segment = src[start:next_method]
        mutated_segment = segment.replace("            cancelPendingThemeReprobe();\n", "", 1)
        self.assertNotEqual(segment, mutated_segment)
        target.write_text(src[:start] + mutated_segment + src[next_method:], encoding="utf-8")
        self._assert_rejected(r"ConversionIconView\.onDetachedFromWindow must cancel pending reprobe callback")

    def test_conversion_icon_view_on_draw_probing_rejected(self) -> None:
        target = self.workspace / "src/com/ruisui/fangsong/FangSongModule.java"
        src = target.read_text(encoding="utf-8")
        cls_idx = src.index("class ConversionIconView")
        on_draw_idx = src.index("        @Override protected void onDraw(Canvas canvas) {", cls_idx)
        marker = "            if (w <= 0 || h <= 0) return;\n"
        pos = src.index(marker, on_draw_idx)
        mutated = (
            src[: pos + len(marker)]
            + "            detectDarkToolbarFromContainer(null);\n"
            + src[pos + len(marker) :]
        )
        target.write_text(mutated, encoding="utf-8")
        self._assert_rejected(r"ConversionIconView\.onDraw must never perform cross-process bitmap loading or container probing")

    def test_offline_network_api_violations_rejected(self) -> None:
        target = self.workspace / "src/com/ruisui/fangsong/SamsungBridge.java"
        orig_src = target.read_text(encoding="utf-8")
        idx = orig_src.rfind("}")
        cases = (
            ("DatagramChannel", "java.nio.channels.DatagramChannel.open();"),
            ("javax.net", "javax.net.ssl.SSLContext.getDefault();"),
            ("SocketChannel", "java.nio.channels.SocketChannel.open();"),
            ("ServerSocketChannel", "java.nio.channels.ServerSocketChannel.open();"),
            ("AsynchronousSocketChannel", "java.nio.channels.AsynchronousSocketChannel.open();"),
            ("android.webkit.WebView", "Object v = android.webkit.WebView.class;"),
            ("android.app.DownloadManager", "Object v = android.app.DownloadManager.class;"),
            ("android.net.http", "String s = \"android.net.http\";"),
            ("okhttp3", "String s = \"okhttp3.OkHttpClient\";"),
            ("retrofit2", "String s = \"retrofit2.Retrofit\";"),
        )
        for expected_token, stmt in cases:
            with self.subTest(token=expected_token):
                mutated = (
                    orig_src[:idx]
                    + "\n    private static void rogueNet() throws Exception {\n"
                    + f"        {stmt}\n"
                    + "    }\n}\n"
                )
                target.write_text(mutated, encoding="utf-8")
                self._assert_rejected(
                    rf"v116 OCR must remain offline: {expected_token}.*SamsungBridge\.java"
                )
        target.write_text(orig_src, encoding="utf-8")

    def test_toolbar_master_click_remove_view_rejected(self) -> None:
        target = self.workspace / "src/com/ruisui/fangsong/FangSongModule.java"
        src = target.read_text(encoding="utf-8")
        mutated = src.replace(
            "            View entry = resolveToolbarEntryView(clickedView);\n",
            "            View entry = resolveToolbarEntryView(clickedView);\n"
            "            if (entry != null) ((ViewGroup) entry.getParent()).removeView(entry);\n",
            1,
        )
        self.assertNotEqual(src, mutated)
        target.write_text(mutated, encoding="utf-8")
        self._assert_rejected(r"onToolbarMasterClick\(View\) must not call removeView")

    def test_toolbar_detail_click_post_delayed_rejected(self) -> None:
        target = self.workspace / "src/com/ruisui/fangsong/FangSongModule.java"
        src = target.read_text(encoding="utf-8")
        marker = "            ToolbarEntryModel.Action action = toolbarEntryModel.onDetailClick();\n"
        mutated = src.replace(
            marker,
            marker + "            mainHandler.postDelayed(null, 50L);\n",
            1,
        )
        self.assertNotEqual(src, mutated)
        target.write_text(mutated, encoding="utf-8")
        self._assert_rejected(r"onToolbarDetailClick\(View\) must not call postDelayed")

    def test_toolbar_contains_order_violation_rejected(self) -> None:
        target = self.workspace / "src/com/ruisui/fangsong/FangSongModule.java"
        src = target.read_text(encoding="utf-8")
        mutated = src.replace(
            "if (verticalList || (existingId > 0 && ToolbarChain.contains(chain, existingId))) {",
            "if (verticalList) {",
            1,
        )
        # Re-add ToolbarChain.contains( after container.removeViewAt( to test ordering guard.
        mutated = mutated.replace(
            "container.removeViewAt(i);",
            "container.removeViewAt(i);\n                ToolbarChain.contains(chain, 1);",
            1,
        )
        self.assertNotEqual(src, mutated)
        target.write_text(mutated, encoding="utf-8")
        self._assert_rejected(r"ToolbarChain\.contains\( idempotent reuse branch must precede container\.removeViewAt\(")

    def test_corrupted_toolbar_icon_magic_rejected(self) -> None:
        target = self.workspace / "assets/icons/toolbar_d_light.png"
        target.write_bytes(b"NOT_A_PNG_HEADER" + b"\x00" * 32)
        self._assert_rejected(r"PNG magic header invalid")

    def test_corrupted_toolbar_icon_hash_rejected(self) -> None:
        target = self.workspace / "assets/icons/toolbar_d_dark.png"
        data = target.read_bytes()
        target.write_bytes(data + b"\x00")
        self._assert_rejected(r"SHA-256 mismatch")

    def test_apk_valid_and_missing_aapt_graceful_skip(self) -> None:
        _create_synthetic_apk(self.workspace)
        fake_bt = pathlib.Path(self.tmp.name) / "fake_bt"
        _create_fake_aapt(fake_bt, VALID_APK_XMLTREE)

        proc_with_aapt = self._run_gate(env_overrides={"ANDROID_BUILD_TOOLS": str(fake_bt)})
        self.assertEqual(
            proc_with_aapt.returncode,
            0,
            f"valid APK with fake aapt failed:\n{proc_with_aapt.stdout}\n{proc_with_aapt.stderr}",
        )
        self.assertIn("APK manifest: signature permission + single uses-permission verified", proc_with_aapt.stdout)

        missing_bt = pathlib.Path(self.tmp.name) / "no_aapt"
        proc_no_aapt = self._run_gate(env_overrides={"ANDROID_BUILD_TOOLS": str(missing_bt)})
        self.assertEqual(
            proc_no_aapt.returncode,
            0,
            f"valid APK without aapt failed:\n{proc_no_aapt.stdout}\n{proc_no_aapt.stderr}",
        )
        self.assertIn("aapt unavailable; xmltree skipped", proc_no_aapt.stdout)

    def test_apk_extra_uses_permission_rejected(self) -> None:
        _create_synthetic_apk(self.workspace)
        fake_bt = pathlib.Path(self.tmp.name) / "fake_bt_perm"
        bad_xml = VALID_APK_XMLTREE.replace(
            "    E: queries (line=8)\n",
            '    E: uses-permission (line=8)\n'
            '      A: android:name(0x01010003)="android.permission.INTERNET" (Raw: "android.permission.INTERNET")\n'
            "    E: queries (line=9)\n",
        )
        _create_fake_aapt(fake_bt, bad_xml)
        self._assert_rejected(
            r"strictly 1 uses-permission",
            env_overrides={"ANDROID_BUILD_TOOLS": str(fake_bt)},
        )

    def test_apk_stale_version_rejected(self) -> None:
        _create_synthetic_apk(self.workspace)
        fake_bt = pathlib.Path(self.tmp.name) / "fake_bt_ver"
        bad_xml = VALID_APK_XMLTREE.replace(
            "A: android:versionCode(0x0101021b)=(type 0x10)0x84",
            "A: android:versionCode(0x0101021b)=(type 0x10)0x74",
        )
        _create_fake_aapt(fake_bt, bad_xml)
        self._assert_rejected(
            r"APK manifest versionCode mismatch",
            env_overrides={"ANDROID_BUILD_TOOLS": str(fake_bt)},
        )

    def test_apk_tampered_asset_hash_rejected(self) -> None:
        _create_synthetic_apk(
            self.workspace,
            overrides={"assets/icons/toolbar_d_light.png": b"\x89PNG\r\n\x1a\ntampered"},
        )
        missing_bt = pathlib.Path(self.tmp.name) / "no_aapt_tampered"
        self._assert_rejected(
            r"APK asset SHA-256 mismatch for assets/icons/toolbar_d_light\.png",
            env_overrides={"ANDROID_BUILD_TOOLS": str(missing_bt)},
        )

    def test_ocr_engine_missing_model_sha256_check_rejected(self) -> None:
        target = self.workspace / "src/com/ruisui/fangsong/OcrEngine.java"
        src = target.read_text(encoding="utf-8")
        mutated = src.replace(
            "if (!OcrProtocol.MODEL_SHA256.equals(modelSha)) {",
            "if (false) {",
        )
        self.assertNotEqual(src, mutated)
        target.write_text(mutated, encoding="utf-8")
        self._assert_rejected(r"OcrEngine must verify OcrProtocol\.MODEL_SHA256")

    def test_ocr_engine_missing_dict_sha256_check_rejected(self) -> None:
        target = self.workspace / "src/com/ruisui/fangsong/OcrEngine.java"
        src = target.read_text(encoding="utf-8")
        mutated = src.replace(
            "if (!OcrProtocol.DICT_SHA256.equals(dictSha)) {",
            "if (false) {",
            1,
        )
        self.assertNotEqual(src, mutated)
        target.write_text(mutated, encoding="utf-8")
        self._assert_rejected(r"OcrEngine must verify OcrProtocol\.DICT_SHA256")

    def test_ocr_engine_external_cache_dir_rejected(self) -> None:
        target = self.workspace / "src/com/ruisui/fangsong/OcrEngine.java"
        src = target.read_text(encoding="utf-8")
        mutated = src.replace(
            "base = app.getCacheDir();",
            "base = app.getCacheDir();\n            File ext = app.getExternalCacheDir();",
            1,
        )
        self.assertNotEqual(src, mutated)
        target.write_text(mutated, encoding="utf-8")
        self._assert_rejected(r"OcrEngine must never load or cache models on external storage")

    def test_ocr_engine_missing_path_create_session_rejected(self) -> None:
        target = self.workspace / "src/com/ruisui/fangsong/OcrEngine.java"
        src = target.read_text(encoding="utf-8")
        mutated = src.replace(
            "session = env.createSession(modelPath, options);",
            "session = env.createSession(new byte[0], options);",
            1,
        )
        self.assertNotEqual(src, mutated)
        target.write_text(mutated, encoding="utf-8")
        self._assert_rejected(r"OcrEngine must load the verified model from app-private cache by file path")

    def test_unquoted_find_in_test_sh_rejected(self) -> None:
        target = self.workspace / "test.sh"
        src = target.read_text(encoding="utf-8")
        mutated = src.replace(
            '    "${test_java[@]}"',
            "    $(find tests -name '*.java' | sort)",
            1,
        )
        self.assertNotEqual(src, mutated)
        target.write_text(mutated, encoding="utf-8")
        self._assert_rejected(r"test\.sh must not use unquoted \$\(find")

    def test_unquoted_find_in_preview_script_rejected(self) -> None:
        target = self.workspace / "tools/preview/render_r23_preview.sh"
        src = target.read_text(encoding="utf-8")
        mutated = src.replace(
            '    "${core_java[@]}" \\',
            "    $(find src/com/ruisui/fangsong/core -name '*.java' | sort) \\",
            1,
        )
        self.assertNotEqual(src, mutated)
        target.write_text(mutated, encoding="utf-8")
        self._assert_rejected(r"render_r23_preview\.sh must not use unquoted \$\(find")

    def test_unquoted_logcat_glob_in_device_selftest_rejected(self) -> None:
        target = self.workspace / "tools/ocr/device_selftest.sh"
        src = target.read_text(encoding="utf-8")
        mutated = src.replace(
            "timeout 20 \"$ADB\" logcat -s 'FangSong:*'",
            'timeout 20 "$ADB" logcat -s FangSong:*',
            1,
        )
        self.assertNotEqual(src, mutated)
        target.write_text(mutated, encoding="utf-8")
        self._assert_rejected(r"FangSong:\*")

    def test_unsafe_work_bypass_in_run_device_probe_rejected(self) -> None:
        target = self.workspace / "tools/ocr/run_device_probe.sh"
        src = target.read_text(encoding="utf-8")
        mutated = src.replace(
            'if [ -n "${WORK+x}" ]; then\n    validate_work_dir "$WORK"\nfi',
            "# WORK validation disabled",
            1,
        )
        self.assertNotEqual(src, mutated)
        target.write_text(mutated, encoding="utf-8")
        self._assert_rejected(r"run_device_probe\.sh must reject unsafe WORK")

    def test_syntax_error_in_packaging_script_rejected(self) -> None:
        target = self.workspace / "tools/ocr/check_android_packaging.sh"
        src = target.read_text(encoding="utf-8")
        target.write_text(src + "\nif then fi\n", encoding="utf-8")
        self._assert_rejected(r"bash -n failed for tools/ocr/check_android_packaging\.sh")

    def test_ocr_connection_state_android_import_rejected(self) -> None:
        target = self.workspace / "src/com/ruisui/fangsong/core/OcrConnectionState.java"
        src = target.read_text(encoding="utf-8")
        mutated = src.replace(
            "package com.ruisui.fangsong.core;",
            "package com.ruisui.fangsong.core;\nimport android.os.SystemClock;",
            1,
        )
        self.assertNotEqual(src, mutated)
        target.write_text(mutated, encoding="utf-8")
        self._assert_rejected(r"OcrConnectionState 必须保持纯 Java")

    def test_ocr_ensure_bound_bind_service_inside_lock_rejected(self) -> None:
        target = self.workspace / "src/com/ruisui/fangsong/OcrRemoteClient.java"
        src = target.read_text(encoding="utf-8")
        mutated = src.replace(
            "            plan = connectionState.requestBind(candidate, nowMs);\n        }",
            "            plan = connectionState.requestBind(candidate, nowMs);\n            appCtx.bindService(null, candidate, 0);\n        }",
            1,
        )
        self.assertNotEqual(src, mutated)
        target.write_text(mutated, encoding="utf-8")
        self._assert_rejected(r"ensureBound 必须在同步锁外调用 bindService")

    def test_unprotected_selection_get_object_list_rejected(self) -> None:
        target = self.workspace / "src/com/ruisui/fangsong/FangSongModule.java"
        src = target.read_text(encoding="utf-8")
        mutated = src.replace(
            "live = readPageObjectListLocked(pageObj);",
            'Object v = pageObj.getClass().getMethod("getObjectList").invoke(pageObj);\n'
            "                if (v instanceof List) live = (List<?>) v;",
            1,
        )
        self.assertNotEqual(src, mutated)
        target.write_text(mutated, encoding="utf-8")
        self._assert_rejected(r"guarded getObjectList: performSelectionConversionLocked")

    def test_page_objects_of_bypass_rejected(self) -> None:
        target = self.workspace / "src/com/ruisui/fangsong/FangSongModule.java"
        src = target.read_text(encoding="utf-8")
        mutated = src.replace(
            "return readPageObjectListLocked(pageObj);",
            'Object v = pageObj.getClass().getMethod("getObjectList").invoke(pageObj);\n'
            "            return v instanceof List ? (List<?>) v : null;",
            1,
        )
        self.assertNotEqual(src, mutated)
        target.write_text(mutated, encoding="utf-8")
        self._assert_rejected(r"guarded getObjectList: PAGE_OBJECTS_OF")

    def test_read_page_object_list_missing_modifying_guard_rejected(self) -> None:
        target = self.workspace / "src/com/ruisui/fangsong/FangSongModule.java"
        src = target.read_text(encoding="utf-8")
        mutated = src.replace(
            "boolean previous = modifying;\n        modifying = true;",
            "boolean previous = modifying;",
            1,
        )
        self.assertNotEqual(src, mutated)
        target.write_text(mutated, encoding="utf-8")
        self._assert_rejected(r"guarded getObjectList: readPageObjectListLocked must set modifying = true")

    def test_missing_process_name_filter_rejected(self) -> None:
        target = self.workspace / "src/com/ruisui/fangsong/FangSongModule.java"
        src = target.read_text(encoding="utf-8")
        mutated = src.replace(
            "        if (!HostLifecyclePolicy.isHostMainProcess(lp.packageName, lp.processName)) {\n"
            '            log("skip host subprocess " + lp.processName + "; no Samsung hooks");\n'
            "            return;\n"
            "        }\n",
            "",
            1,
        )
        self.assertNotEqual(src, mutated)
        target.write_text(mutated, encoding="utf-8")
        self._assert_rejected(r"lp\.processName")

    def test_missing_entry_idempotency_guard_rejected(self) -> None:
        target = self.workspace / "src/com/ruisui/fangsong/FangSongModule.java"
        src = target.read_text(encoding="utf-8")
        mutated = src.replace(
            "            if (hostLifecycle.shouldInstallHooks()) {",
            "            if (true) {",
            1,
        )
        self.assertNotEqual(src, mutated)
        target.write_text(mutated, encoding="utf-8")
        self._assert_rejected(r"入口幂等保护")

    def test_retry_premature_exit_on_settings_loaded_rejected(self) -> None:
        target = self.workspace / "src/com/ruisui/fangsong/FangSongModule.java"
        src = target.read_text(encoding="utf-8")
        mutated = src.replace(
            "        HostLifecyclePolicy.RetryDecision decision = hostLifecycle.requestInitRetry(reg);\n",
            "        if (reg || (appCtx != null && settingsLoaded)) return;\n"
            "        HostLifecyclePolicy.RetryDecision decision = hostLifecycle.requestInitRetry(reg);\n",
            1,
        )
        self.assertNotEqual(src, mutated)
        target.write_text(mutated, encoding="utf-8")
        self._assert_rejected(r"appCtx != null && settingsLoaded")

    def test_retry_missing_schedule_failure_rollback_rejected(self) -> None:
        target = self.workspace / "src/com/ruisui/fangsong/FangSongModule.java"
        src = target.read_text(encoding="utf-8")
        mutated = src.replace(
            "            hostLifecycle.onInitRetryScheduleFailed();\n",
            "",
        )
        self.assertNotEqual(src, mutated)
        target.write_text(mutated, encoding="utf-8")
        self._assert_rejected(r"HostLifecyclePolicy 去重")

    def test_lm_xnnpack_rejected(self) -> None:
        target = self.workspace / "src/com/ruisui/fangsong/LmEngine.java"
        src = target.read_text(encoding="utf-8")
        mutated = src.replace(
            "options.setIntraOpNumThreads(4);",
            "options.addXnnpack(new java.util.HashMap<String, String>());\n"
            "                    options.setIntraOpNumThreads(4);",
            1,
        )
        self.assertNotEqual(src, mutated)
        target.write_text(mutated, encoding="utf-8")
        self._assert_rejected(r"LmEngine must NEVER enable XNNPACK")

    def test_lm_external_storage_rejected(self) -> None:
        target = self.workspace / "src/com/ruisui/fangsong/LmEngine.java"
        src = target.read_text(encoding="utf-8")
        mutated = src.replace(
            "return base == null ? null : new File(base, MODEL_CACHE_SUBDIR);",
            'return new File("/sdcard/" + MODEL_CACHE_SUBDIR);',
            1,
        )
        self.assertNotEqual(src, mutated)
        target.write_text(mutated, encoding="utf-8")
        self._assert_rejected(r"LmEngine must never load or cache models on external storage")

    def test_on_trim_memory_direct_lm_close_rejected(self) -> None:
        target = self.workspace / "src/com/ruisui/fangsong/OcrService.java"
        src = target.read_text(encoding="utf-8")
        mutated = src.replace(
            'reclaimEngineAsync("trim:" + level);',
            'if (lmEngine != null) lmEngine.closeModel();\n            reclaimEngineAsync("trim:" + level);',
            1,
        )
        self.assertNotEqual(src, mutated)
        target.write_text(mutated, encoding="utf-8")
        self._assert_rejected(r"OcrService\.onTrimMemory/onLowMemory must reclaim LmEngine asynchronously")

    def test_tampered_apk_lm_model_rejected(self) -> None:
        _create_synthetic_apk(
            self.workspace,
            overrides={"assets/lm/macbert4csc_int8.onnx.gz": b"tampered-lm-gz"},
        )
        missing_bt = pathlib.Path(self.tmp.name) / "no_aapt_tampered_lm"
        self._assert_rejected(
            r"APK asset SHA-256 mismatch for assets/lm/macbert4csc_int8\.onnx\.gz",
            env_overrides={"ANDROID_BUILD_TOOLS": str(missing_bt)},
        )


if __name__ == "__main__":
    suite = unittest.defaultTestLoader.loadTestsFromModule(sys.modules[__name__])
    result = unittest.TextTestRunner(verbosity=2, buffer=True).run(suite)
    if not result.wasSuccessful():
        sys.exit(1)
    print(f"CONTROL_SECURITY_SELF_TESTS_OK: {result.testsRun} tests passed")
