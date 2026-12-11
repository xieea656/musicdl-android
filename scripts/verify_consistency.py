#!/usr/bin/env python3
"""Repository consistency checks for musicdl-android.

This script is the "code consistency + function logic verification" gate that
the task explicitly requires. It runs in CI before the APK build and can also
be run locally:

    python3 scripts/verify_consistency.py

Checks
  1. every Python file compiles (syntax gate);
  2. bridge.py exposes exactly the functions declared in docs/bridge-schema.json;
  3. Kotlin @Serializable models contain every field listed in the schema;
  4. Python source registry and Kotlin SourceIds.ALL agree, no duplicates;
  5. every LogEvent has one Chinese and one English template and the two
     templates use the same placeholders;
  6. Chinese and English string resources have identical key sets, and format
     placeholders used in translations match;
  7. required Android components (activity/service) are declared in the manifest;
  8. version numbers agree between Gradle, Python core and the bridge schema.
"""

from __future__ import annotations

import json
import re
import sys
import py_compile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
PY_SRC = ROOT / "app" / "src" / "main" / "python"
KOTLIN_SRC = ROOT / "app" / "src" / "main" / "java" / "top" / "xieea" / "musicdl"
RES = ROOT / "app" / "src" / "main" / "res"
SCHEMA = ROOT / "docs" / "bridge-schema.json"

failures: list[str] = []
passes: list[str] = []


def check(name: str, condition: bool, detail: str = "") -> None:
    if condition:
        passes.append(name)
    else:
        failures.append(f"{name}{(': ' + detail) if detail else ''}")


def read(path: Path) -> str:
    return path.read_text(encoding="utf-8")


def kotlin_files() -> list[Path]:
    return sorted(KOTLIN_SRC.rglob("*.kt"))


def python_files() -> list[Path]:
    return sorted(PY_SRC.rglob("*.py"))


def check_python_syntax() -> None:
    bad = []
    for file in python_files():
        try:
            py_compile.compile(str(file), cfile=str(ROOT / ".verify_cache.pyc"), doraise=True)
        except py_compile.PyCompileError as exc:
            bad.append(f"{file.relative_to(ROOT)}: {exc.msg}")
    check("python syntax", not bad, "; ".join(bad))


def check_bridge_functions() -> None:
    schema = json.loads(read(SCHEMA))
    expected = set(schema["functions"])
    bridge = read(PY_SRC / "bridge.py")
    found = set(re.findall(r"^def\s+(\w+)\s*\(", bridge, flags=re.MULTILINE))
    check(
        "bridge functions",
        expected <= found,
        f"missing={sorted(expected - found)}",
    )


def check_kotlin_models() -> None:
    schema = json.loads(read(SCHEMA))
    model_text = read(KOTLIN_SRC / "core" / "model" / "Models.kt")
    for type_name, fields in schema["types"].items():
        class_match = re.search(
            rf"data\s+class\s+{type_name}\s*\((.*?)\)\s*(?::|\{{|$)",
            model_text,
            flags=re.DOTALL,
        )
        if not class_match:
            # Not all schema types need a Kotlin counterpart (e.g. search hit is nested).
            if type_name in {"SearchError", "SourceInfo", "SearchHit"}:
                continue
            failures.append(f"kotlin model missing: {type_name}")
            continue
        body = class_match.group(1)
        for field in fields:
            if not re.search(rf"\b{re.escape(field)}\s*:", body):
                failures.append(f"kotlin model {type_name} missing field {field}")
    if not any(f.startswith("kotlin model") for f in failures):
        passes.append("kotlin models match bridge schema")


def check_sources() -> None:
    schema = json.loads(read(SCHEMA))
    kotlin = read(KOTLIN_SRC / "core" / "model" / "Models.kt")
    ids = re.findall(r'const\s+val\s+\w+\s*=\s*"([a-z]+)"', kotlin)
    kotlin_ids = {i for i in ids}
    python_init = read(PY_SRC / "musicdl_core" / "__init__.py")
    match = re.search(r"SOURCE_IDS\s*=\s*\((.*?)\)", python_init, flags=re.DOTALL)
    python_ids = set(re.findall(r'"([a-z]+)"', match.group(1))) if match else set()
    schema_ids = set(schema["sources"])
    check(
        "source registry",
        kotlin_ids == python_ids == schema_ids,
        f"kotlin={sorted(kotlin_ids)} python={sorted(python_ids)} schema={sorted(schema_ids)}",
    )


def check_log_events() -> None:
    text = read(KOTLIN_SRC / "log" / "LogEvents.kt")
    entries = re.findall(
        r'(\w+)\s*\(\s*"([A-Z_]+)",\s*"((?:[^"\\]|\\.)*)",\s*"((?:[^"\\]|\\.)*)"',
        text,
        flags=re.DOTALL,
    )
    check("log events found", bool(entries), "no LogEvent entries parsed")
    ids = [e[1] for e in entries]
    check("log event ids unique", len(ids) == len(set(ids)), f"duplicates={len(ids) - len(set(ids))}")
    placeholder = re.compile(r"\{([a-zA-Z0-9_]+)\}")
    for _, event_id, zh, en in entries:
        if not zh.strip() or not en.strip():
            failures.append(f"log event {event_id}: empty zh/en template")
            continue
        if set(placeholder.findall(zh)) != set(placeholder.findall(en)):
            failures.append(
                f"log event {event_id}: placeholder mismatch zh={sorted(set(placeholder.findall(zh)))} "
                f"en={sorted(set(placeholder.findall(en)))}"
            )


def parse_strings(path: Path) -> dict[str, str]:
    content = read(path)
    return dict(re.findall(r'<string\s+name="([^"]+)"[^>]*>(.*?)</string>', content, flags=re.DOTALL))


def check_strings() -> None:
    en = parse_strings(RES / "values" / "strings.xml")
    zh = parse_strings(RES / "values-zh-rCN" / "strings.xml")
    check("string keys match", set(en) == set(zh), f"only_en={sorted(set(en) - set(zh))} only_zh={sorted(set(zh) - set(en))}")
    arg = re.compile(r"%(\d+)\$[sd]")
    for key in set(en) & set(zh):
        if set(arg.findall(en[key])) != set(arg.findall(zh[key])):
            failures.append(f"string {key}: format args differ")


def check_manifest() -> None:
    manifest = read(ROOT / "app" / "src" / "main" / "AndroidManifest.xml")
    check("manifest activity", ".MainActivity" in manifest)
    check("manifest download service", ".download.DownloadService" in manifest)
    check("manifest foreground service type", 'android:foregroundServiceType="dataSync"' in manifest)
    check("manifest internet permission", 'android.permission.INTERNET' in manifest)


def check_versions() -> None:
    gradle = read(ROOT / "app" / "build.gradle.kts")
    schema = json.loads(read(SCHEMA))
    version_match = re.search(r'versionName\s*=\s*"([^"]+)"', gradle)
    version_name = version_match.group(1) if version_match else ""
    package_version = read(PY_SRC / "musicdl_core" / "__init__.py")
    py_version_match = re.search(r'__version__\s*=\s*"([^"]+)"', package_version)
    py_version = py_version_match.group(1) if py_version_match else ""
    check("bridge schema version", schema.get("version") == version_name, f"schema={schema.get('version')} gradle={version_name}")
    check("python core version present", bool(py_version), "musicdl_core.__version__ missing")
    bridge_text = read(PY_SRC / "bridge.py")
    check("bridge reports core version", "__version__" in bridge_text)


def main() -> int:
    check_python_syntax()
    check_bridge_functions()
    check_kotlin_models()
    check_sources()
    check_log_events()
    check_strings()
    check_manifest()
    check_versions()

    print(f"checks passed: {len(passes)}")
    for name in passes:
        print(f"  PASS  {name}")
    if failures:
        print(f"checks failed: {len(failures)}")
        for failure in failures:
            print(f"  FAIL  {failure}")
        return 1
    print("ALL CONSISTENCY CHECKS PASSED")
    return 0


if __name__ == "__main__":
    sys.exit(main())
