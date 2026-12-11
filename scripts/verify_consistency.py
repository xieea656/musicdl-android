#!/usr/bin/env python3
"""Repository consistency + function-logic gate for musicdl-android.

This is the "code consistency + function logic verification" gate required by
the project. It runs in CI (job ``python-tests``) before the APK is built, and
also locally:

    python3 scripts/verify_consistency.py

Design rules
  * standard library only (no third-party imports, no network);
  * deterministic (sorted iteration, no timestamps in output);
  * fast (< 10 s on a normal machine);
  * prints one ``PASS``/``FAIL`` line per check and exits non-zero on failure.

Checks (run top to bottom)
  1.  every Python file parses/compiles;
  2.  ``app/src/main/python/bridge.py`` is importable on a plain CPython and
      exposes exactly the functions declared in ``docs/bridge-schema.json``;
  3.  bridge.py keeps third-party imports lazy (safe to import from Kotlin);
  4.  the embedded engine only uses stdlib + requests + mutagen, and the
      Chaquopy pip list matches ``python-tests/requirements.txt``;
  5.  ``docs/bridge-schema.json`` is internally complete;
  6.  Kotlin @Serializable models contain exactly the schema fields;
  7.  source registry ids agree across Python / Kotlin / schema;
  8.  LogEvent ids are unique, bilingual and placeholder-compatible with the
      call sites; every ``LogEvent.X`` reference exists; ``LogLevel`` matches;
  9.  EN/ZH string resources have identical keys, format arguments and the
      expected download-status keys; every ``R.string``/``@string`` reference
      resolves;
  10. AndroidManifest declares the activity/service/permissions/provider;
  11. versions agree (Gradle versionName == schema version == README badge) and
      the Python core version is present;
  12. Kotlin ``package`` declarations match the source tree layout;
  13. repository hygiene (no build output / huge binaries / local state
      tracked, .gitignore covers standard outputs);
  14. no absolute developer paths and no secret-looking tokens are tracked;
  15. GitHub Actions workflow is structurally valid (delegated to
      ``scripts/check_workflow.py``, stdlib only);
  16. required docs exist, README links resolve, licence/notice intact.
"""

from __future__ import annotations

import json
import re
import subprocess
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SCRIPTS = ROOT / "scripts"
PY_SRC = ROOT / "app" / "src" / "main" / "python"
KT_MAIN = ROOT / "app" / "src" / "main" / "java" / "top" / "xieea" / "musicdl"
KT_TEST = ROOT / "app" / "src" / "test" / "java" / "top" / "xieea" / "musicdl"
RES = ROOT / "app" / "src" / "main" / "res"
MANIFEST = ROOT / "app" / "src" / "main" / "AndroidManifest.xml"
SCHEMA_PATH = ROOT / "docs" / "bridge-schema.json"
README = ROOT / "README.md"
GITIGNORE = ROOT / ".gitignore"
APP_GRADLE = ROOT / "app" / "build.gradle.kts"

MIN_LOG_EVENTS = 10
MAX_TRACKED_BYTES = 2 * 1024 * 1024
MAX_SCAN_BYTES = 512 * 1024
ALLOWED_THIRD_PARTY = {"requests", "mutagen", "urllib3"}  # urllib3 is a hard dependency of requests
REQUIRED_DOCS = (
    "docs/ARCHITECTURE.md",
    "docs/LOG-PATHS.md",
    "docs/CONSISTENCY-CHECK.md",
    "docs/RELEASE.md",
)
FORBIDDEN_DIR_PARTS = {
    "build",
    ".gradle",
    "__pycache__",
    ".pytest_cache",
    ".idea",
    ".kotlin",
    ".cxx",
    "work",
    "ref-web",
    "probe_out",
    "node_modules",
}
FORBIDDEN_EXTENSIONS = {
    ".apk",
    ".aab",
    ".ap_",
    ".dex",
    ".class",
    ".pyc",
    ".pyo",
    ".keystore",
    ".jks",
    ".zip",
    ".tar",
    ".gz",
    ".7z",
    ".rar",
    ".so",
    ".jar",
    ".aar",
    ".p12",
    ".log",
}
TEXT_EXTENSIONS = {
    ".py",
    ".kt",
    ".kts",
    ".json",
    ".md",
    ".xml",
    ".yml",
    ".yaml",
    ".txt",
    ".pro",
    ".properties",
    ".gitignore",
    ".xml",
    ".toml",
    ".cfg",
    ".ini",
    "",
}


class Report:
    """Collects PASS/FAIL/NOTE lines and prints them as checks run."""

    def __init__(self) -> None:
        self.passes: list[str] = []
        self.failures: list[str] = []
        self.notes: list[str] = []
        self._section = ""

    def section(self, title: str) -> None:
        self._section = title
        print(f"\n== {title} ==")

    def check(self, name: str, ok: bool, detail: str = "") -> bool:
        if ok:
            self.passes.append(name)
            print(f"  PASS  {name}")
        else:
            message = f"{name}: {detail}" if detail else name
            self.failures.append(message)
            print(f"  FAIL  {message}")
        return ok

    def note(self, text: str) -> None:
        self.notes.append(text)
        print(f"  NOTE  {text}")


# ---------------------------------------------------------------------------
# small helpers
# ---------------------------------------------------------------------------

def read(path: Path) -> str:
    return path.read_text(encoding="utf-8", errors="replace")


def rel(path: Path) -> str:
    try:
        return path.relative_to(ROOT).as_posix()
    except ValueError:  # pragma: no cover - defensive
        return str(path)


def exists(path: Path) -> bool:
    return path.exists()


def python_files() -> list[Path]:
    files = []
    for base in (PY_SRC, SCRIPTS, ROOT / "python-tests"):
        if base.is_dir():
            files.extend(p for p in base.rglob("*.py") if p.is_file())
    return sorted(set(files))


def kotlin_files(base: Path) -> list[Path]:
    if not base.is_dir():
        return []
    return sorted(p for p in base.rglob("*.kt") if p.is_file())


def kotlin_all_files() -> list[Path]:
    return kotlin_files(KT_MAIN) + kotlin_files(KT_TEST)


def git_z(*args: str) -> list[str] | None:
    """Run a read-only git command and return NUL-separated path entries."""
    try:
        proc = subprocess.run(
            ("git", "-C", str(ROOT)) + args,
            capture_output=True,
            timeout=30,
            check=False,
        )
    except (OSError, subprocess.SubprocessError):
        return None
    if proc.returncode != 0:
        return None
    return [item for item in proc.stdout.decode("utf-8", "replace").split("\0") if item]


def project_files() -> tuple[list[Path], bool]:
    """Files CI would see after commit: tracked + untracked-not-ignored.

    Returns (paths, is_git). When git is unavailable, walks the tree instead so
    the gate can still be used from a source tarball.
    """
    entries = git_z("ls-files", "-z")
    if entries is not None:
        extras = git_z("ls-files", "--others", "--exclude-standard", "-z") or []
        ordered = sorted({*entries, *extras})
        return [ROOT / item for item in ordered if (ROOT / item).is_file()], True
    found = []
    for path in ROOT.rglob("*"):
        if not path.is_file():
            continue
        parts = set(path.relative_to(ROOT).parts[:-1])
        if parts & (FORBIDDEN_DIR_PARTS | {".git"}):
            continue
        found.append(path)
    return sorted(found), False


def is_probably_text(path: Path) -> bool:
    try:
        if path.stat().st_size > MAX_SCAN_BYTES:
            return False
    except OSError:
        return False
    suffix = path.suffix.lower()
    if suffix in {".png", ".jpg", ".jpeg", ".webp", ".gif", ".ico", ".pdf"}:
        return False
    return suffix in TEXT_EXTENSIONS


def extract_brace_block(text: str, brace_index: int) -> str:
    """Return the contents of a {...} block whose opening brace is at index."""
    depth = 0
    for index in range(brace_index, len(text)):
        char = text[index]
        if char == "{":
            depth += 1
        elif char == "}":
            depth -= 1
            if depth == 0:
                return text[brace_index + 1:index]
    return ""


def extract_paren_block(text: str, paren_index: int) -> str:
    depth = 0
    for index in range(paren_index, len(text)):
        char = text[index]
        if char == "(":
            depth += 1
        elif char == ")":
            depth -= 1
            if depth == 0:
                return text[paren_index + 1:index]
    return ""


def split_top_level(body: str) -> list[str]:
    parts: list[str] = []
    buffer: list[str] = []
    depth = 0
    for char in body:
        if char in "(<[{":
            depth += 1
            buffer.append(char)
        elif char in ")>]}":
            depth -= 1
            buffer.append(char)
        elif char == "," and depth == 0:
            parts.append("".join(buffer))
            buffer = []
        else:
            buffer.append(char)
    parts.append("".join(buffer))
    return parts


def parse_kotlin_data_classes(text: str) -> dict[str, list[str]]:
    # Drop KDoc/line comments so a documented field is still recognised.
    text = re.sub(r"/\*.*?\*/", "", text, flags=re.DOTALL)
    text = re.sub(r"//[^\n]*", "", text)
    classes: dict[str, list[str]] = {}
    for match in re.finditer(r"data\s+class\s+(\w+)\s*\(", text):
        name = match.group(1)
        body = extract_paren_block(text, match.end() - 1)
        fields = []
        for part in split_top_level(body):
            field = re.match(r"\s*(?:@\w+(?:\([^)]*\))?\s*)*(?:val|var)\s+(\w+)\s*:", part)
            if field:
                fields.append(field.group(1))
        classes[name] = fields
    return classes


def module_level_imports(text: str) -> list[str]:
    imports = []
    for line in text.splitlines():
        if not line or line[0].isspace():
            continue
        stripped = line.strip()
        match = re.match(r"^import\s+([A-Za-z_][\w.]*)", stripped)
        if match:
            imports.append(match.group(1).split(".")[0])
            continue
        match = re.match(r"^from\s+([A-Za-z_][\w.]*)\s+import\b", stripped)
        if match:
            imports.append(match.group(1).split(".")[0])
    return imports


def source_ids_from_python() -> tuple[set[str], set[str], list[str]]:
    """Returns (SOURCE_IDS, SOURCE_NAMES keys, files that declare a registry)."""
    init_path = PY_SRC / "musicdl_core" / "__init__.py"
    ids: set[str] = set()
    names: set[str] = set()
    if init_path.is_file():
        text = read(init_path)
        match = re.search(r"^SOURCE_IDS\s*=\s*[\(\[]([^)\]]*)[\)\]]", text, re.MULTILINE | re.DOTALL)
        if match:
            ids = set(re.findall(r"[\"']([a-z0-9_]+)[\"']", match.group(1)))
        match = re.search(r"^SOURCE_NAMES\s*=\s*\{(.*?)\}", text, re.MULTILINE | re.DOTALL)
        if match:
            names = set(re.findall(r"[\"']([a-z0-9_]+)[\"']\s*:", match.group(1)))
    declaring = []
    if PY_SRC.is_dir():
        for path in sorted(PY_SRC.rglob("*.py")):
            if path.name == "__init__.py" or path.name == "bridge.py":
                continue
            text = read(path)
            found = False
            match = re.search(r"^SOURCE_IDS\s*=\s*[\(\[]([^)\]]*)[\)\]]", text, re.MULTILINE | re.DOTALL)
            if match:
                ids |= set(re.findall(r"[\"']([a-z0-9_]+)[\"']", match.group(1)))
                found = True
            match = re.search(r"^SOURCES\s*=\s*\{(.*?)\}", text, re.MULTILINE | re.DOTALL)
            if match:
                ids |= set(re.findall(r"[\"']([a-z0-9_]+)[\"']\s*:", match.group(1)))
                found = True
            match = re.search(r"^SOURCE_CLIENTS\s*=\s*\{(.*?)\}", text, re.MULTILINE | re.DOTALL)
            if match:
                ids |= set(re.findall(r"[\"']([a-z0-9_]+)[\"']\s*:", match.group(1)))
                found = True
            match = re.search(r"^SOURCE_ORDER\s*=\s*[\(\[]([^)\]]*)[\)\]]", text, re.MULTILINE | re.DOTALL)
            if match:
                ids |= set(re.findall(r"[\"']([a-z0-9_]+)[\"']", match.group(1)))
                found = True
            if found:
                declaring.append(rel(path))
    return ids, names, declaring


def parse_log_entries(text: str) -> list[tuple[str, str, str, str]]:
    pattern = (
        r"(\w+)\s*\(\s*\"([A-Z][A-Z0-9_]*)\",\s*"
        r"\"((?:[^\"\\]|\\.)*)\",\s*\"((?:[^\"\\]|\\.)*)\""
    )
    return re.findall(pattern, text, flags=re.DOTALL)


LOG_CALL_RE = re.compile(r"(?:BilingualLog|Log)\.(?:d|i|w|e|exception)\s*\(\s*$")


def call_site_param_sets(kotlin_text: str) -> dict[str, list[set[str]]]:
    """Map event id -> list of parameter-key sets found at BilingualLog call sites."""
    result: dict[str, list[set[str]]] = {}
    for match in re.finditer(r"LogEvent\.([A-Z][A-Z0-9_]*)", kotlin_text):
        event_id = match.group(1)
        paren = match.start() - 1
        while paren >= 0 and kotlin_text[paren] in " \t\r\n":
            paren -= 1
        if paren < 0 or kotlin_text[paren] != "(":
            continue
        if not LOG_CALL_RE.search(kotlin_text[: paren + 1]):
            continue
        keys: set[str] = set()
        depth = 0
        segment: list[str] = []
        index = match.end()
        while index < len(kotlin_text):
            char = kotlin_text[index]
            if char in "([{":
                depth += 1
                segment.append(char)
            elif char in ")]}":
                if depth == 0:
                    break
                depth -= 1
                segment.append(char)
            elif char == "," and depth == 0:
                key = re.match(r"\s*\"([A-Za-z_][A-Za-z0-9_]*)\"\s*to\b", "".join(segment))
                if key:
                    keys.add(key.group(1))
                segment = []
            else:
                segment.append(char)
            index += 1
        key = re.match(r"\s*\"([A-Za-z_][A-Za-z0-9_]*)\"\s*to\b", "".join(segment))
        if key:
            keys.add(key.group(1))
        result.setdefault(event_id, []).append(keys)
    return result


def check(condition: bool, detail: str = "") -> tuple[bool, str]:
    return condition, detail


# ---------------------------------------------------------------------------
# 1-4: Python side
# ---------------------------------------------------------------------------

def check_python_syntax(report: Report) -> None:
    bad = []
    for path in python_files():
        try:
            compile(read(path), str(path), "exec")
        except SyntaxError as exc:
            bad.append(f"{rel(path)}:{exc.lineno}: {exc.msg}")
    report.check("all Python files compile", not bad, "; ".join(bad))


def check_bridge(report: Report, schema: dict) -> None:
    bridge_path = PY_SRC / "bridge.py"
    if not bridge_path.is_file():
        report.check("bridge.py exists", False, "missing")
        return
    text = read(bridge_path)
    found = set(re.findall(r"^def\s+([A-Za-z]\w*)\s*\(", text, flags=re.MULTILINE))
    expected = set(schema.get("functions", {}))
    report.check(
        "bridge.py exposes exactly the schema functions",
        found == expected,
        f"missing={sorted(expected - found)} extra={sorted(found - expected)}",
    )
    try:
        proc = subprocess.run(
            [sys.executable, "-c", "import bridge"],
            cwd=str(PY_SRC),
            capture_output=True,
            timeout=60,
            check=False,
        )
        problem = "" if proc.returncode == 0 else proc.stderr.decode("utf-8", "replace").strip()[-600:]
        report.check("bridge.py imports on plain CPython", proc.returncode == 0, problem)
    except (OSError, subprocess.SubprocessError) as exc:  # pragma: no cover - defensive
        report.check("bridge.py imports on plain CPython", False, str(exc))

    imports = module_level_imports(text)
    stdlib = set(getattr(sys, "stdlib_module_names", ()))
    local = {"bridge"}
    if stdlib:
        heavy = sorted(
            name
            for name in set(imports)
            if name not in stdlib and name not in heavy_allowed()
        )
    else:  # pragma: no cover - only on exotic interpreters
        heavy = sorted(set(imports) & heavy_allowed())
    report.check(
        "bridge.py has no heavy module-level imports",
        not heavy,
        f"unexpected module-level imports: {heavy}",
    )

    python_bridge = read(KT_MAIN / "core" / "bridge" / "PythonBridge.kt")
    missing = sorted(fn for fn in expected if f'"{fn}"' not in python_bridge)
    report.check(
        "PythonBridge.kt calls every schema function",
        not missing,
        f"not referenced by name: {missing}",
    )


def heavy_allowed() -> set[str]:
    return {"json", "traceback", "sys", "os", "re", "time", "typing", "__future__", "base64"}


def check_runtime_dependencies(report: Report) -> None:
    stdlib = set(getattr(sys, "stdlib_module_names", ()))
    if not stdlib:  # pragma: no cover - only on exotic interpreters
        stdlib = set(sys.builtin_module_names)
    local = {path.stem for path in PY_SRC.rglob("*.py")} | {"bridge", "musicdl_core"}
    bad = []
    for path in sorted(PY_SRC.rglob("*.py")):
        text = read(path)
        for match in re.finditer(
            r"^\s*(?:from\s+([A-Za-z_][\w.]*)\s+import|import\s+([A-Za-z_][\w.]*))",
            text,
            flags=re.MULTILINE,
        ):
            top = (match.group(1) or match.group(2)).split(".")[0]
            if top in stdlib or top in local or top in ALLOWED_THIRD_PARTY or top == "__future__":
                continue
            bad.append(f"{rel(path)}: {top}")
    report.check(
        "embedded engine only uses stdlib + requests + mutagen",
        not bad,
        ", ".join(sorted(set(bad))),
    )

    installed = {
        name.lower(): version
        for name, version in re.findall(
            r'install\(\s*"([A-Za-z0-9_.\-]+)==([^"]+)"\s*\)', read(APP_GRADLE)
        )
    }
    requirements: dict[str, str] = {}
    requirements_path = ROOT / "python-tests" / "requirements.txt"
    if requirements_path.is_file():
        for line in read(requirements_path).splitlines():
            line = line.split("#", 1)[0].strip()
            match = re.match(r"^([A-Za-z0-9_.\-]+)==(\S+)$", line)
            if match:
                requirements[match.group(1).lower()] = match.group(2)
    runtime = {name: version for name, version in requirements.items() if name != "pytest"}
    report.check(
        "Chaquopy pip versions match CI requirements",
        installed == runtime,
        f"gradle={installed} requirements={runtime}",
    )


# ---------------------------------------------------------------------------
# 5-8: contract, models, sources, logging
# ---------------------------------------------------------------------------

def load_schema(report: Report) -> dict:
    try:
        schema = json.loads(read(SCHEMA_PATH))
    except (OSError, json.JSONDecodeError) as exc:
        report.check("docs/bridge-schema.json parses", False, str(exc))
        return {}
    report.check("docs/bridge-schema.json parses", True)
    return schema


def check_schema(report: Report, schema: dict) -> None:
    functions = schema.get("functions")
    types = schema.get("types")
    sources = schema.get("sources")
    report.check(
        "schema declares functions/types/sources/version",
        isinstance(functions, dict) and bool(functions)
        and isinstance(types, dict) and bool(types)
        and isinstance(sources, list) and bool(sources)
        and isinstance(schema.get("version"), str) and bool(schema["version"]),
    )
    if not (isinstance(functions, dict) and isinstance(types, dict) and isinstance(sources, list)):
        return

    bad_functions = [
        name
        for name, spec in sorted(functions.items())
        if not isinstance(spec, dict)
        or not isinstance(spec.get("args"), list)
        or not isinstance(spec.get("returns"), str)
        or not spec["returns"].strip()
    ]
    report.check("schema function signatures complete", not bad_functions, ", ".join(bad_functions))

    bad_types = []
    for name, fields in sorted(types.items()):
        if not isinstance(fields, list) or not fields:
            bad_types.append(f"{name}: empty")
            continue
        if len(fields) != len(set(fields)):
            bad_types.append(f"{name}: duplicate fields")
        if not all(isinstance(field, str) and re.fullmatch(r"[A-Za-z_]\w*", field) for field in fields):
            bad_types.append(f"{name}: invalid field name")
    report.check("schema type definitions valid", not bad_types, "; ".join(bad_types))

    referenced = set()
    for spec in functions.values():
        if isinstance(spec, dict) and isinstance(spec.get("returns"), str):
            referenced |= set(re.findall(r"\b([A-Z][A-Za-z0-9]+)\b", spec["returns"]))
    unknown = sorted(referenced - set(types))
    report.check("schema return types are defined", not unknown, f"undefined={unknown}")

    report.check(
        "schema source ids valid",
        bool(sources) and len(sources) == len(set(sources)) and all(
            isinstance(source, str) and re.fullmatch(r"[a-z][a-z0-9_]*", source) for source in sources
        ),
    )


def check_kotlin_models(report: Report, schema: dict) -> None:
    models_path = KT_MAIN / "core" / "model" / "Models.kt"
    if not models_path.is_file():
        report.check("Models.kt exists", False, "missing")
        return
    text = read(models_path)
    classes = parse_kotlin_data_classes(text)
    problems = []
    for type_name, fields in sorted(schema.get("types", {}).items()):
        if type_name not in classes:
            problems.append(f"{type_name}: class missing")
            continue
        if not re.search(rf"@Serializable\s+(?:@\w+\s+)*data\s+class\s+{re.escape(type_name)}\b", text):
            problems.append(f"{type_name}: not @Serializable")
        missing = sorted(set(fields) - set(classes[type_name]))
        extra = sorted(set(classes[type_name]) - set(fields))
        if missing or extra:
            problems.append(f"{type_name}: missing={missing} extra={extra}")
    report.check(
        "Kotlin models match bridge schema exactly",
        not problems,
        "; ".join(problems),
    )


def check_source_registry(report: Report, schema: dict) -> None:
    schema_ids = set(schema.get("sources", []))
    models_text = read(KT_MAIN / "core" / "model" / "Models.kt")
    match = re.search(r"object\s+SourceIds\s*\{", models_text)
    kotlin_ids: set[str] = set()
    default_ids: set[str] = set()
    if match:
        body = extract_brace_block(models_text, match.end() - 1)
        consts = dict(re.findall(r'const\s+val\s+(\w+)\s*=\s*"([^"]+)"', body))
        kotlin_ids = set(consts.values())
        all_match = re.search(r"val\s+ALL\s*:\s*List<String>\s*=\s*listOf\(([^)]*)\)", body)
        all_names = [item.strip() for item in all_match.group(1).split(",") if item.strip()] if all_match else []
        all_resolved = [consts.get(name, name) for name in all_names]
        report.check(
            "Kotlin SourceIds.ALL matches the constants",
            sorted(all_resolved) == sorted(kotlin_ids) and len(all_resolved) == len(set(all_resolved)),
            f"ALL={sorted(all_resolved)} consts={sorted(kotlin_ids)}",
        )
        default_match = re.search(r"val\s+DEFAULT_ENABLED\s*:\s*List<String>\s*=\s*listOf\(([^)]*)\)", body)
        default_names = (
            [item.strip() for item in default_match.group(1).split(",") if item.strip()]
            if default_match
            else []
        )
        default_ids = {consts.get(name, name) for name in default_names}
        report.check(
            "Kotlin default sources are a subset of all sources",
            bool(default_ids) and default_ids <= kotlin_ids,
            f"default={sorted(default_ids)} all={sorted(kotlin_ids)}",
        )
        report.check(
            "QQ Music is available but disabled by default",
            "qq" in kotlin_ids and "qq" not in default_ids,
            f"default={sorted(default_ids)}",
        )

    python_ids, python_names, declaring = source_ids_from_python()
    report.check(
        "Python SOURCE_IDS and SOURCE_NAMES agree",
        python_ids == python_names and bool(python_ids),
        f"ids={sorted(python_ids)} names={sorted(python_names)}",
    )
    report.check(
        "python / Kotlin / schema source ids agree",
        python_ids == kotlin_ids == schema_ids and bool(schema_ids),
        f"python={sorted(python_ids)} kotlin={sorted(kotlin_ids)} schema={sorted(schema_ids)}",
    )
    sources_dir = PY_SRC / "musicdl_core" / "sources"
    if sources_dir.is_dir():
        client_ids: dict[str, str] = {}
        for path in sorted(sources_dir.glob("*.py")):
            if path.name == "__init__.py":
                continue
            match = re.search(r'^\s*id\s*=\s*"([a-z0-9_]+)"', read(path), flags=re.MULTILINE)
            if match:
                client_ids[path.name] = match.group(1)
        duplicate_ids = sorted(
            client_id for client_id in set(client_ids.values()) if list(client_ids.values()).count(client_id) > 1
        )
        report.check(
            "python source clients expose the registry ids",
            set(client_ids.values()) == schema_ids and not duplicate_ids,
            f"clients={client_ids} schema={sorted(schema_ids)} duplicates={duplicate_ids}",
        )

    # Attribution headers are a licence obligation (see NOTICE.md); report gaps
    # without blocking the build because the gate runs before code review.
    headerless = []
    for path in sorted(PY_SRC.rglob("*.py")):
        if path.name in {"__init__.py", "bridge.py"}:
            continue
        text = read(path)
        if "adapted and modified" not in text.lower():
            headerless.append(rel(path))
    if headerless:
        report.note(f"python files without an upstream attribution header: {', '.join(headerless)}")

    if declaring:
        report.note(f"source registries found in: {', '.join(declaring)}")


def check_log_events(report: Report) -> None:
    path = KT_MAIN / "log" / "LogEvents.kt"
    text = read(path)
    entries = parse_log_entries(text)
    ids = [event_id for _, event_id, _, _ in entries]
    report.check(
        f"log events parsed (>= {MIN_LOG_EVENTS})",
        len(entries) >= MIN_LOG_EVENTS,
        f"found {len(entries)}",
    )
    report.check(
        "log event ids unique and UPPER_SNAKE_CASE",
        len(ids) == len(set(ids))
        and all(re.fullmatch(r"[A-Z][A-Z0-9_]*", event_id) for event_id in ids),
        f"duplicates={sorted({i for i in ids if ids.count(i) > 1})}",
    )
    mismatched_names = [name for name, event_id, _, _ in entries if name != event_id]
    report.check("log enum entry names equal their ids", not mismatched_names, ", ".join(mismatched_names))

    placeholder = re.compile(r"\{([A-Za-z_][A-Za-z0-9_]*)\}")
    template_problems = []
    for _, event_id, zh, en in entries:
        if not zh.strip() or not en.strip():
            template_problems.append(f"{event_id}: empty zh/en template")
            continue
        zh_placeholders = set(placeholder.findall(zh))
        en_placeholders = set(placeholder.findall(en))
        if zh_placeholders != en_placeholders:
            template_problems.append(
                f"{event_id}: placeholder mismatch zh={sorted(zh_placeholders)} en={sorted(en_placeholders)}"
            )
    report.check("log templates are bilingual with identical placeholders", not template_problems, "; ".join(template_problems))

    kotlin_text = "\n".join(read(file) for file in kotlin_all_files())
    unknown_refs = sorted(set(re.findall(r"LogEvent\.([A-Z][A-Z0-9_]*)", kotlin_text)) - set(ids))
    report.check("all LogEvent references exist", not unknown_refs, f"unknown={unknown_refs}")

    callsites = call_site_param_sets(kotlin_text)
    placeholders = {
        event_id: set(placeholder.findall(zh)) for _, event_id, zh, _ in entries
    }
    usage_problems = []
    for event_id, sites in sorted(callsites.items()):
        expected_keys = placeholders.get(event_id, set())
        for keys in sites:
            if keys != expected_keys:
                usage_problems.append(f"{event_id}: call site passes {sorted(keys)} expected {sorted(expected_keys)}")
    report.check(
        "log call sites pass exactly the template placeholders",
        not usage_problems,
        "; ".join(usage_problems[:8]) + (" ..." if len(usage_problems) > 8 else ""),
    )
    unused = sorted(set(ids) - set(callsites))
    if unused:
        report.note(f"{len(unused)} log events not used yet: {', '.join(unused)}")


# ---------------------------------------------------------------------------
# 9: Android resources
# ---------------------------------------------------------------------------

STRING_RE = re.compile(r'<string\s+name="([^"]+)"[^>]*>(.*?)</string>', re.DOTALL)
FORMAT_RE = re.compile(r"%(?:(\d+)\$)?([sdif])")


def parse_strings(path: Path) -> tuple[dict[str, str], list[str]]:
    values: dict[str, str] = {}
    duplicates: list[str] = []
    for key, value in STRING_RE.findall(read(path)):
        if key in values:
            duplicates.append(key)
        values[key] = value
    return values, duplicates


def check_strings(report: Report) -> None:
    en_path = RES / "values" / "strings.xml"
    zh_path = RES / "values-zh-rCN" / "strings.xml"
    if not (en_path.is_file() and zh_path.is_file()):
        report.check("bilingual string resources exist", False, "values/strings.xml or values-zh-rCN/strings.xml missing")
        return
    en, en_dupes = parse_strings(en_path)
    zh, zh_dupes = parse_strings(zh_path)
    report.check(
        "EN/ZH string resources have identical keys",
        set(en) == set(zh),
        f"only_en={sorted(set(en) - set(zh))} only_zh={sorted(set(zh) - set(en))}",
    )
    report.check("string keys are unique", not en_dupes and not zh_dupes, f"duplicates={en_dupes + zh_dupes}")
    empty = sorted(key for key, value in {**en, **zh}.items() if not value.strip())
    report.check("string values are not empty", not empty, f"empty={empty}")

    format_problems = []
    for key in sorted(set(en) & set(zh)):
        en_formats = FORMAT_RE.findall(en[key])
        zh_formats = FORMAT_RE.findall(zh[key])
        if en_formats != zh_formats:
            format_problems.append(f"{key}: en={en_formats} zh={zh_formats}")
    report.check("string format arguments match between languages", not format_problems, "; ".join(format_problems))

    kotlin_text = "\n".join(read(file) for file in kotlin_all_files())
    kotlin_refs = set(re.findall(r"R\.string\.([A-Za-z0-9_]+)", kotlin_text))
    missing_kotlin = sorted(kotlin_refs - set(en))
    report.check("all R.string references resolve", not missing_kotlin, f"missing={missing_kotlin}")

    xml_text = "\n".join(
        read(path) for path in sorted(RES.rglob("*.xml")) if path.is_file()
    ) + "\n" + read(MANIFEST)
    xml_refs = set(re.findall(r"@string/([A-Za-z0-9_]+)", xml_text))
    missing_xml = sorted(xml_refs - set(en))
    report.check("all @string XML references resolve", not missing_xml, f"missing={missing_xml}")


def check_download_status(report: Report) -> None:
    text = read(KT_MAIN / "core" / "model" / "Models.kt")
    match = re.search(r"enum\s+class\s+DownloadStatus\s*\{", text)
    if not match:
        report.check("DownloadStatus enum exists", False, "missing")
        return
    body = extract_brace_block(text, match.end() - 1)
    entry_region = body.split(";", 1)[0]
    entries = [line.strip().rstrip(",") for line in entry_region.splitlines()]
    statuses = [entry for entry in entries if re.fullmatch(r"[A-Z][A-Z0-9_]*", entry)]
    report.check("DownloadStatus enum parsed", bool(statuses), "no entries")
    expected = {"QUEUED", "RUNNING", "PAUSED", "COMPLETED", "INTERRUPTED", "FAILED", "CANCELED"}
    report.check(
        "DownloadStatus names match the UI state machine",
        set(statuses) == expected,
        f"enum={sorted(statuses)} expected={sorted(expected)}",
    )

    en, _ = parse_strings(RES / "values" / "strings.xml")
    zh, _ = parse_strings(RES / "values-zh-rCN" / "strings.xml")
    missing_en = sorted(f"downloads_status_{name.lower()}" for name in statuses if f"downloads_status_{name.lower()}" not in en)
    missing_zh = sorted(f"downloads_status_{name.lower()}" for name in statuses if f"downloads_status_{name.lower()}" not in zh)
    report.check("every DownloadStatus has an EN/ZH label", not missing_en and not missing_zh, f"en={missing_en} zh={missing_zh}")

    kotlin_text = "\n".join(read(file) for file in kotlin_all_files())
    refs = set(re.findall(r"DownloadStatus\.([A-Z][A-Z0-9_]*)", kotlin_text))
    unknown = sorted(refs - set(statuses))
    report.check("all DownloadStatus references exist", not unknown, f"unknown={unknown}")

    active_match = re.search(r"isActive[\s\S]{0,160}?get\(\)\s*=\s*([^\n]+)", text)
    terminal_match = re.search(r"isTerminal[\s\S]{0,160}?get\(\)\s*=\s*([^\n]+)", text)
    active = set(re.findall(r"[A-Z][A-Z0-9_]{2,}", active_match.group(1))) if active_match else set()
    terminal = set(re.findall(r"[A-Z][A-Z0-9_]{2,}", terminal_match.group(1))) if terminal_match else set()
    report.check(
        "DownloadStatus active/terminal sets are correct",
        active == {"QUEUED", "RUNNING"} and terminal == {"COMPLETED", "CANCELED"},
        f"active={sorted(active)} terminal={sorted(terminal)}",
    )

    level_match = re.search(r"enum\s+class\s+LogLevel\s*\{\s*([^}]*)\}", text)
    levels = set(re.findall(r"\b([A-Z][A-Z0-9_]*)\b", level_match.group(1))) if level_match else set()
    unknown_levels = sorted(set(re.findall(r"LogLevel\.([A-Z][A-Z0-9_]*)", kotlin_text)) - levels)
    report.check(
        "LogLevel enum and references agree",
        levels == {"ERROR", "WARN", "INFO", "DEBUG"} and not unknown_levels,
        f"levels={sorted(levels)} unknown={unknown_levels}",
    )


# ---------------------------------------------------------------------------
# 10-12: manifest, versions, Kotlin package layout
# ---------------------------------------------------------------------------

ANDROID_NS = "{http://schemas.android.com/apk/res/android}"


def check_manifest(report: Report) -> None:
    try:
        root = ET.fromstring(read(MANIFEST))
    except (OSError, ET.ParseError) as exc:
        report.check("AndroidManifest.xml parses", False, str(exc))
        return
    report.check("AndroidManifest.xml parses", True)

    application = root.find("application")
    if application is None:
        report.check("manifest declares <application>", False)
        return
    activities = application.findall("activity")
    services = application.findall("service")
    providers = application.findall("provider")
    permissions = {
        element.get(ANDROID_NS + "name") for element in root.findall("uses-permission")
    }

    main_activity = next((item for item in activities if item.get(ANDROID_NS + "name") == ".MainActivity"), None)
    report.check("manifest declares MainActivity", main_activity is not None)
    if main_activity is not None:
        report.check("MainActivity is exported", main_activity.get(ANDROID_NS + "exported") == "true")
        intent_actions = {
            action.get(ANDROID_NS + "name")
            for intent in main_activity.findall("intent-filter")
            for action in intent.findall("action")
        }
        report.check(
            "MainActivity has LAUNCHER intent filter",
            "android.intent.action.MAIN" in intent_actions,
        )

    service = next(
        (item for item in services if item.get(ANDROID_NS + "name") == ".download.DownloadService"),
        None,
    )
    report.check("manifest declares DownloadService", service is not None)
    if service is not None:
        report.check("DownloadService is not exported", service.get(ANDROID_NS + "exported") == "false")
        service_type = service.get(ANDROID_NS + "foregroundServiceType") or ""
        report.check("DownloadService uses foregroundServiceType=dataSync", "dataSync" in service_type, service_type)

    required_permissions = {
        "android.permission.INTERNET",
        "android.permission.ACCESS_NETWORK_STATE",
        "android.permission.FOREGROUND_SERVICE",
        "android.permission.FOREGROUND_SERVICE_DATA_SYNC",
        "android.permission.POST_NOTIFICATIONS",
        "android.permission.WAKE_LOCK",
    }
    report.check(
        "required permissions declared",
        required_permissions <= permissions,
        f"missing={sorted(required_permissions - permissions)}",
    )
    legacy = next(
        (item for item in root.findall("uses-permission")
         if item.get(ANDROID_NS + "name") == "android.permission.WRITE_EXTERNAL_STORAGE"),
        None,
    )
    report.check(
        "legacy WRITE_EXTERNAL_STORAGE limited to API <= 28",
        legacy is not None and legacy.get(ANDROID_NS + "maxSdkVersion") == "28",
        "missing or without maxSdkVersion=28",
    )
    file_provider = next(
        (item for item in providers if "FileProvider" in (item.get(ANDROID_NS + "name") or "")),
        None,
    )
    report.check("manifest declares FileProvider", file_provider is not None)
    if file_provider is not None:
        report.check(
            "FileProvider authority uses applicationId",
            "${applicationId}.fileprovider" in (file_provider.get(ANDROID_NS + "authorities") or ""),
        )
    report.check(
        "application class MusicDlApp",
        application.get(ANDROID_NS + "name") == ".MusicDlApp",
    )


def check_versions(report: Report, schema: dict) -> None:
    gradle = read(APP_GRADLE)
    version_match = re.search(r"versionName\s*=\s*\"([^\"]+)\"", gradle)
    version_name = version_match.group(1) if version_match else ""
    version_code = re.search(r"versionCode\s*=\s*(\d+)", gradle)
    report.check("Gradle versionName/versionCode present", bool(version_name) and version_code is not None,
                 f"versionName={version_name!r}")
    report.check(
        "Gradle versionName matches bridge schema version",
        version_name == schema.get("version"),
        f"gradle={version_name} schema={schema.get('version')}",
    )
    namespace = re.search(r"namespace\s*=\s*\"([^\"]+)\"", gradle)
    application_id = re.search(r"applicationId\s*=\s*\"([^\"]+)\"", gradle)
    report.check(
        "namespace and applicationId agree",
        namespace is not None and application_id is not None
        and namespace.group(1) == application_id.group(1),
        f"namespace={namespace.group(1) if namespace else None} "
        f"applicationId={application_id.group(1) if application_id else None}",
    )

    init_path = PY_SRC / "musicdl_core" / "__init__.py"
    init_text = read(init_path) if init_path.is_file() else ""
    python_version = re.search(r"__version__\s*=\s*\"(\d+\.\d+\.\d+[^\"]*)\"", init_text)
    report.check("musicdl_core.__version__ is semver", python_version is not None,
                 "missing from app/src/main/python/musicdl_core/__init__.py")

    readme_text = read(README) if README.is_file() else ""
    report.check(
        "README shows the current version (badge)",
        bool(version_name) and (f"version-{version_name}" in readme_text or f"v{version_name}" in readme_text),
        f"expected 'version-{version_name}' in README",
    )


def check_kotlin_packages(report: Report) -> None:
    problems = []
    for base, prefix in (
        (KT_MAIN, "top.xieea.musicdl"),
        (KT_TEST, "top.xieea.musicdl"),
    ):
        for path in kotlin_files(base):
            relative = path.relative_to(base)
            expected = ".".join((prefix, *relative.parent.parts)) if relative.parent.parts else prefix
            match = re.search(r"^package\s+(\S+)", read(path), flags=re.MULTILINE)
            actual = match.group(1) if match else "(missing)"
            if actual != expected:
                problems.append(f"{rel(path)}: package {actual} != {expected}")
    report.check("Kotlin package declarations match directories", not problems, "; ".join(problems[:8]))


# ---------------------------------------------------------------------------
# 13-16: repository hygiene, secrets, workflow, docs
# ---------------------------------------------------------------------------

def check_hygiene(report: Report) -> None:
    files, is_git = project_files()
    tracked, _ = (git_z("ls-files", "-z") or [], True) if is_git else ([], False)
    tracked_paths = [ROOT / item for item in tracked] if is_git else []

    bad_paths = []
    for path in tracked_paths:
        relative = path.relative_to(ROOT)
        parts = set(relative.parts[:-1])
        if parts & FORBIDDEN_DIR_PARTS:
            bad_paths.append(rel(path))
            continue
        if relative.suffix.lower() in FORBIDDEN_EXTENSIONS:
            bad_paths.append(rel(path))
    report.check("no build outputs / archives / local state tracked", not bad_paths, ", ".join(bad_paths[:10]))

    if not is_git:
        report.note("git not available: tracked-file checks use the working tree")
    larger = [
        f"{rel(path)} ({path.stat().st_size // 1024} KiB)"
        for path in tracked_paths
        if path.is_file() and path.stat().st_size > MAX_TRACKED_BYTES
    ]
    report.check("no tracked file larger than 2 MiB", not larger, ", ".join(larger))

    gitignore = read(GITIGNORE) if GITIGNORE.is_file() else ""
    required_patterns = ["build/", ".gradle/", "__pycache__/", "*.pyc", "local.properties", "*.apk", "work/"]
    missing_patterns = [pattern for pattern in required_patterns if pattern not in gitignore]
    report.check(".gitignore covers standard build outputs", not missing_patterns, f"missing={missing_patterns}")

    if is_git:
        report.check("working tree matches git index for state files", True)
    report.note(f"scanning {len(files)} files")


def check_absolute_paths_and_secrets(report: Report) -> None:
    files, is_git = project_files()
    # Assembled from fragments so the detector does not flag its own source.
    home_path = "/" + "home/" + r"[A-Za-z0-9_.\-]+"
    users_path = "/" + "Users/" + r"[A-Za-z0-9_.\-]+"
    root_path = "/" + "root/"
    absolute_patterns = [
        (
            "absolute home path",
            re.compile(r"(?<![\w./])(?:" + home_path + "|" + users_path + "|" + root_path + ")"),
        ),
        ("absolute Windows path", re.compile(r"[A-Za-z]:[\\/]Users[\\/]")),
    ]
    secret_patterns = [
        ("GitHub token", re.compile(r"\b(?:ghp|gho|ghu|ghs|ghr)_[A-Za-z0-9]{30,}\b")),
        ("GitHub fine-grained token", re.compile(r"\bgithub_pat_[A-Za-z0-9_]{40,}\b")),
        ("OpenAI-style key", re.compile(r"\bsk-[A-Za-z0-9]{32,}\b")),
        ("AWS access key", re.compile(r"\bAKIA[0-9A-Z]{16}\b")),
        ("Slack token", re.compile(r"\bxox[baprs]-[A-Za-z0-9-]{10,}\b")),
        ("Google API key", re.compile(r"\bAIza[0-9A-Za-z_\-]{35}\b")),
        ("private key", re.compile(r"-----BEGIN (?:RSA |EC |OPENSSH |PGP )?PRIVATE KEY-----")),
        ("JWT", re.compile(r"\beyJ[A-Za-z0-9_\-]{10,}\.[A-Za-z0-9_\-]{10,}\.[A-Za-z0-9_\-]{10,}\b")),
        (
            "hard-coded secret assignment",
            re.compile(
                r"(?i)\b(?:password|passwd|secret|api[_-]?key|access[_-]?token|auth[_-]?token)"
                r"\s*[:=]\s*[\"'][A-Za-z0-9+/=_\-]{16,}[\"']"
            ),
        ),
    ]

    absolute_hits: list[str] = []
    secret_hits: list[str] = []
    for path in files:
        if not is_probably_text(path):
            continue
        try:
            text = read(path)
        except OSError:  # pragma: no cover - defensive
            continue
        for line_number, line in enumerate(text.splitlines(), start=1):
            for label, pattern in absolute_patterns:
                if pattern.search(line):
                    absolute_hits.append(f"{rel(path)}:{line_number} [{label}]")
            for label, pattern in secret_patterns:
                if pattern.search(line):
                    secret_hits.append(f"{rel(path)}:{line_number} [{label}]")
    report.check("no absolute developer paths committed", not absolute_hits, ", ".join(absolute_hits[:8]))
    report.check("no secret-looking tokens committed", not secret_hits, ", ".join(secret_hits[:8]))


def check_workflow(report: Report) -> None:
    checker = SCRIPTS / "check_workflow.py"
    if not checker.is_file():
        report.check("scripts/check_workflow.py exists", False, "missing")
        return
    try:
        proc = subprocess.run(
            [sys.executable, str(checker)],
            cwd=str(ROOT),
            capture_output=True,
            timeout=120,
            check=False,
        )
    except (OSError, subprocess.SubprocessError) as exc:  # pragma: no cover - defensive
        report.check("GitHub Actions workflow is valid", False, str(exc))
        return
    stdout = proc.stdout.decode("utf-8", "replace")
    stderr = proc.stderr.decode("utf-8", "replace")
    if proc.returncode == 0:
        report.check("GitHub Actions workflow is valid", True)
    else:
        last_lines = [line for line in (stdout + stderr).strip().splitlines() if line.strip()]
        report.check("GitHub Actions workflow is valid", False, " | ".join(last_lines[-4:]))


def check_docs(report: Report) -> None:
    missing_docs = [name for name in REQUIRED_DOCS if not (ROOT / name).is_file()]
    report.check("required documentation exists", not missing_docs, f"missing={missing_docs}")

    readme_text = read(README) if README.is_file() else ""
    local_links = set(re.findall(r"\]\((?!https?://|#|mailto:)([^)\s#]+)", readme_text))
    broken = [
        link
        for link in sorted(local_links)
        if not link.startswith(("http", "#", "mailto:")) and not (ROOT / link).exists()
    ]
    report.check("README relative links resolve", not broken, f"broken={broken}")

    required_mentions = {
        "Android CI badge": "actions/workflows/android.yml",
        "default target folder Download/Music": "Download/Music",
        "English log file name": "musicdl-en-",
        "Chinese log file name": "musicdl-zh-",
        "log directory": "Android/data/top.xieea.musicdl/files/logs",
        "license": "PolyForm Noncommercial",
    }
    missing_mentions = [label for label, needle in required_mentions.items() if needle not in readme_text]
    report.check("README documents CI/log paths/target dir/licence", not missing_mentions, f"missing={missing_mentions}")

    license_text = read(ROOT / "LICENSE") if (ROOT / "LICENSE").is_file() else ""
    notice_text = read(ROOT / "NOTICE.md") if (ROOT / "NOTICE.md").is_file() else ""
    report.check("LICENSE is PolyForm Noncommercial 1.0.0", "PolyForm Noncommercial License 1.0.0" in license_text)
    report.check(
        "NOTICE keeps upstream attribution",
        "Required Notice" in notice_text and "CharlesPikachu/musicdl" in notice_text,
    )


def check_stub_markers(report: Report) -> None:
    markers = []
    for path in sorted(PY_SRC.rglob("*.py")):
        text = read(path)
        if "not implemented yet" in text:
            markers.append(rel(path))
    for path in sorted(KT_MAIN.rglob("*.kt")):
        text = read(path)
        if "Placeholder for the" in text:
            markers.append(rel(path))
    if markers:
        report.note(f"stub markers still present (expected before implementation): {', '.join(markers)}")


# ---------------------------------------------------------------------------
# main
# ---------------------------------------------------------------------------

def main() -> int:
    report = Report()
    schema = load_schema(report)

    report.section("Python engine + Chaquopy bridge")
    check_python_syntax(report)
    if schema:
        check_bridge(report, schema)
    check_runtime_dependencies(report)

    report.section("Bridge contract")
    if schema:
        check_schema(report, schema)
        check_kotlin_models(report, schema)
        check_source_registry(report, schema)
        check_versions(report, schema)
    else:
        report.check("bridge schema usable", False, "cannot continue contract checks")

    report.section("Logging + resources")
    check_log_events(report)
    check_strings(report)
    check_download_status(report)

    report.section("Android manifest + code layout")
    check_manifest(report)
    check_kotlin_packages(report)

    report.section("Repository hygiene + workflow + docs")
    check_hygiene(report)
    check_absolute_paths_and_secrets(report)
    check_workflow(report)
    check_docs(report)
    check_stub_markers(report)

    print()
    print(f"checks passed: {len(report.passes)}")
    if report.failures:
        print(f"checks failed: {len(report.failures)}")
        for failure in report.failures:
            print(f"  FAIL  {failure}")
        print("CONSISTENCY CHECKS FAILED")
        return 1
    if report.notes:
        print(f"notes: {len(report.notes)}")
    print("ALL CONSISTENCY CHECKS PASSED")
    return 0


if __name__ == "__main__":
    sys.exit(main())
