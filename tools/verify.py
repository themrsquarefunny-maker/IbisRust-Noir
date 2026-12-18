#!/usr/bin/env python3
"""Host-side checks that do not require an Android SDK or device."""
from __future__ import annotations

import argparse
import pathlib
import re
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET

ROOT = pathlib.Path(__file__).resolve().parents[1]


def check_project_shape() -> None:
    required = [
        "settings.gradle.kts",
        "app/build.gradle.kts",
        "app/src/main/AndroidManifest.xml",
        "app/src/main/java/com/ibisrust/noir/MainActivity.kt",
        "app/src/main/cpp/raster.cpp",
        "app/src/main/cpp/ibisrust_jni.cpp",
    ]
    missing = [name for name in required if not (ROOT / name).is_file()]
    assert not missing, f"missing project files: {missing}"

    gradle = (ROOT / "app/build.gradle.kts").read_text()
    assert re.search(r"minSdk\s*=\s*24\b", gradle), "minSdk must remain API 24"
    for abi in ("armeabi-v7a", "arm64-v8a"):
        assert abi in gradle, f"missing ABI {abi}"
    manifest = (ROOT / "app/src/main/AndroidManifest.xml").read_text()
    assert "WebView" not in manifest
    for forbidden in (".html", ".css", ".js"):
        assert not list((ROOT / "app/src/main").rglob(f"*{forbidden}")), forbidden
    assert (ROOT / "gradle/wrapper/gradle-wrapper.jar").is_file(), "Gradle wrapper jar is missing"
    for xml_file in (ROOT / "app/src/main").rglob("*.xml"):
        ET.parse(xml_file)

    kotlin_bridge = (ROOT / "app/src/main/java/com/ibisrust/noir/data/NativeBridge.kt").read_text()
    jni_bridge = (ROOT / "app/src/main/cpp/ibisrust_jni.cpp").read_text()
    kotlin_methods = set(re.findall(r"external fun (\w+)\(", kotlin_bridge))
    jni_methods = set(re.findall(r"Java_com_ibisrust_noir_data_NativeBridge_(\w+)\(", jni_bridge))
    assert kotlin_methods == jni_methods, (
        f"JNI binding mismatch: Kotlin={sorted(kotlin_methods)}, JNI={sorted(jni_methods)}"
    )
    print("project shape and JNI bindings: PASS")


def check_kotlin_syntax() -> None:
    try:
        from tree_sitter import Language, Parser
        import tree_sitter_kotlin
    except ImportError:
        print("Kotlin syntax: SKIP (install tools/requirements-dev.txt for parser checks)")
        return
    parser = Parser(Language(tree_sitter_kotlin.language()))
    failures = []
    for path in sorted((ROOT / "app/src").rglob("*.kt")):
        tree = parser.parse(path.read_bytes())
        stack = [tree.root_node]
        errors = []
        while stack:
            node = stack.pop()
            if node.type == "ERROR" or node.is_missing:
                errors.append(node)
            stack.extend(node.children)
        if errors:
            failures.append((path, errors[0].start_point))
    assert not failures, f"Kotlin syntax errors: {failures}"
    print("Kotlin syntax: PASS")


def check_raster() -> None:
    compiler = None
    for candidate in ("g++", "clang++"):
        from shutil import which
        if which(candidate):
            compiler = candidate
            break
    if compiler is None:
        print("raster tests: SKIP (no host C++ compiler)")
        return
    with tempfile.TemporaryDirectory(prefix="ibisrust-tests-") as directory:
        executable = pathlib.Path(directory) / "test_raster"
        command = [
            compiler,
            "-std=c++11",
            "-O2",
            "-Wall",
            "-Wextra",
            "-pedantic",
            str(ROOT / "tools/test_raster.cpp"),
            str(ROOT / "app/src/main/cpp/raster.cpp"),
            "-o",
            str(executable),
        ]
        subprocess.run(command, check=True, cwd=ROOT)
        subprocess.run([str(executable)], check=True, cwd=ROOT)


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--skip-raster", action="store_true")
    args = parser.parse_args()
    try:
        check_project_shape()
        check_kotlin_syntax()
        if not args.skip_raster:
            check_raster()
    except (AssertionError, subprocess.CalledProcessError) as error:
        print(f"verification failed: {error}", file=sys.stderr)
        return 1
    print("all available host checks passed")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
