#!/usr/bin/env python3
"""Structural validation of .github/workflows/android.yml (stdlib only).

Why this exists: the consistency gate must run in CI where PyYAML is not
installed, so this script implements a small, purpose-built YAML subset parser
(mappings, lists, flow lists, literal/folded block scalars, comments) and then
asserts the invariants the project depends on:

  * triggers: push to main + v* tags, pull_request, workflow_dispatch;
  * permissions: read-only by default, ``contents: write`` ONLY on the release
    job (needed to create the GitHub Release);
  * jobs python-tests -> build-apk -> build-release with a fail-fast ``needs``
    chain, per-job timeouts and the required steps;
  * Gradle is invoked without a repo wrapper (``gradle`` from
    gradle/actions/setup-gradle, version pinned to 8.11.1 with ``--no-parallel``
    to dodge the Gradle 8.9 state-lock bug, see chaquopy#1339/#1342);
  * Chaquopy build-time Python 3.12 is provisioned (``actions/setup-python``);
  * JDK 17, the runner-provided Android SDK, Gradle caching;
  * the debug/release APK artifact names stay stable (the user installs the CI
    artifact);
  * release job decodes the keystore secrets and publishes the APK with
    softprops/action-gh-release@v2;
  * no ``sudo``, no unpinned/unknown Actions, no secrets outside the release
    job, no ``./gradlew`` assumption.

Usage:
    python3 scripts/check_workflow.py [path/to/workflow.yml]
"""

from __future__ import annotations

import re
import sys
from pathlib import Path


class WorkflowError(Exception):
    """Raised when the YAML subset cannot be parsed."""


# ---------------------------------------------------------------------------
# minimal YAML subset parser
# ---------------------------------------------------------------------------

KEY_RE = re.compile(r"^([^:\s][^:]*?):(?:\s+(.*))?$")
FLOW_RE = re.compile(r"^\[(.*)\]$")
BLOCK_RE = re.compile(r"(?:^|:\s|-\s)([|>][-+]?)\s*$")


def _strip_comment(content: str) -> str:
    """Strip a trailing ' # comment' unless it is inside quotes or {{ }}."""
    quote = None
    depth = 0
    index = 0
    while index < len(content):
        char = content[index]
        if quote:
            if char == quote:
                quote = None
        elif char in "\"'":
            quote = char
        elif content.startswith("{{", index):
            depth += 1
            index += 1
        elif content.startswith("}}", index) and depth:
            depth -= 1
            index += 1
        elif char == "#" and depth == 0 and (index == 0 or content[index - 1] in " \t"):
            return content[:index].rstrip()
        index += 1
    return content.rstrip()


BLOCK_MARKERS = {"|", "|-", "|+", ">", ">-", ">+"}


def _dedent(lines: list[str]) -> str:
    non_empty = [line for line in lines if line.strip()]
    if not non_empty:
        return ""
    common = min(len(line) - len(line.lstrip(" ")) for line in non_empty)
    return "\n".join(line[common:] if line.strip() else "" for line in lines).rstrip("\n")


def tokenize(text: str) -> list[tuple[int, str, int, str | None]]:
    """Tokenise the YAML subset.

    Each token is ``(indent, content, line_number, block_scalar_content)``.
    Block scalar bodies (``run: |``, ``body: >-`` ...) are captured as their
    dedented text so that workflow steps can be searched by command.
    """
    tokens: list[tuple[int, str, int, str | None]] = []
    raw_lines = text.splitlines()
    index = 0
    while index < len(raw_lines):
        raw = raw_lines[index]
        line_number = index + 1
        leading = raw[: len(raw) - len(raw.lstrip(" \t"))]
        if "\t" in leading:
            raise WorkflowError(f"line {line_number}: tab characters are not allowed for YAML indentation")
        line = raw.rstrip()
        if not line.strip():
            index += 1
            continue
        stripped = line.lstrip(" ")
        indent = len(line) - len(stripped)
        if stripped.startswith("#"):
            index += 1
            continue
        content = _strip_comment(stripped)
        if not content:
            index += 1
            continue
        block_content = None
        if BLOCK_RE.search(content):
            collected: list[str] = []
            cursor = index + 1
            while cursor < len(raw_lines):
                following = raw_lines[cursor]
                if not following.strip():
                    collected.append("")
                    cursor += 1
                    continue
                following_indent = len(following) - len(following.lstrip(" "))
                if following_indent <= indent:
                    break
                collected.append(following)
                cursor += 1
            block_content = _dedent(collected)
            index = cursor
            tokens.append((indent, content, line_number, block_content))
            continue
        tokens.append((indent, content, line_number, None))
        index += 1
    return tokens


def split_key(content: str) -> tuple[str, str | None] | None:
    match = KEY_RE.match(content)
    if not match:
        return None
    key = match.group(1).strip()
    value = match.group(2)
    return key, value.strip() if value is not None and value.strip() else None


def parse_scalar(value: str, block: str | None = None) -> object:
    value = value.strip()
    if value in BLOCK_MARKERS:
        return block or ""
    if len(value) >= 2 and value[0] == value[-1] and value[0] in "\"'":
        return value[1:-1]
    flow = FLOW_RE.match(value)
    if flow:
        inner = flow.group(1).strip()
        if not inner:
            return []
        return [parse_scalar(item) for item in _split_flow(inner)]
    number = re.fullmatch(r"-?\d+", value)
    if number:
        return int(value)
    if value in {"true", "True"}:
        return True
    if value in {"false", "False"}:
        return False
    if value in {"null", "~"}:
        return None
    return value


def _split_flow(inner: str) -> list[str]:
    items: list[str] = []
    buffer: list[str] = []
    quote = None
    for char in inner:
        if quote:
            buffer.append(char)
            if char == quote:
                quote = None
        elif char in "\"'":
            quote = char
            buffer.append(char)
        elif char == ",":
            items.append("".join(buffer).strip())
            buffer = []
        else:
            buffer.append(char)
    if buffer:
        items.append("".join(buffer).strip())
    return [item for item in items if item]


def parse_tokens(tokens: list[tuple[int, str, int, str | None]], position: int, indent: int) -> tuple[object, int]:
    if position >= len(tokens):
        return {}, position
    if tokens[position][0] != indent:
        raise WorkflowError(
            f"line {tokens[position][2]}: unexpected indentation {tokens[position][0]} (expected {indent})"
        )
    if tokens[position][1].startswith("- "):
        return parse_list(tokens, position, indent)
    return parse_mapping(tokens, position, indent)


def parse_mapping(tokens: list[tuple[int, str, int, str | None]], position: int, indent: int) -> tuple[dict, int]:
    result: dict[str, object] = {}
    while position < len(tokens):
        current_indent, content, line_number, block = tokens[position]
        if current_indent < indent:
            break
        if current_indent > indent:
            raise WorkflowError(f"line {line_number}: unexpected indentation")
        if content.startswith("- "):
            raise WorkflowError(f"line {line_number}: list item where mapping key expected")
        parsed = split_key(content)
        if parsed is None:
            raise WorkflowError(f"line {line_number}: expected 'key: value', got {content!r}")
        key, value = parsed
        if key in result:
            raise WorkflowError(f"line {line_number}: duplicate key {key!r}")
        position += 1
        if value is None:
            if position < len(tokens) and tokens[position][0] > indent:
                child, position = parse_tokens(tokens, position, tokens[position][0])
                result[key] = child
            else:
                result[key] = None
        elif value in BLOCK_MARKERS:
            result[key] = block or ""
        else:
            result[key] = parse_scalar(value)
    return result, position


def parse_list(tokens: list[tuple[int, str, int, str | None]], position: int, indent: int) -> tuple[list, int]:
    result: list[object] = []
    while position < len(tokens):
        current_indent, content, line_number, block = tokens[position]
        if current_indent != indent or not content.startswith("- "):
            break
        item_text = content[2:].strip()
        position += 1
        if not item_text:
            if position < len(tokens) and tokens[position][0] > indent:
                child, position = parse_tokens(tokens, position, tokens[position][0])
                result.append(child)
            else:
                result.append(None)
            continue
        parsed = split_key(item_text)
        if parsed is None or (":" in item_text and not re.search(r":(\s|$)", item_text)):
            result.append(parse_scalar(item_text))
            continue
        key, value = parsed
        item: dict[str, object] = {}
        if value is None:
            if position < len(tokens) and tokens[position][0] > indent:
                child, position = parse_tokens(tokens, position, tokens[position][0])
                item[key] = child
            else:
                item[key] = None
        elif value in BLOCK_MARKERS:
            item[key] = block or ""
        else:
            item[key] = parse_scalar(value)
        # further keys of the same list item (indented deeper than "- ")
        while position < len(tokens) and tokens[position][0] > indent:
            extra_indent = tokens[position][0]
            extra, position = parse_mapping(tokens, position, extra_indent)
            item.update(extra)
        result.append(item)
    return result, position


def parse_workflow(text: str) -> dict:
    tokens = tokenize(text)
    if not tokens:
        raise WorkflowError("workflow is empty")
    if tokens[0][0] != 0:
        raise WorkflowError(f"line {tokens[0][2]}: top-level keys must not be indented")
    document, position = parse_mapping(tokens, 0, 0)
    if position != len(tokens):
        raise WorkflowError(f"line {tokens[position][2]}: unexpected trailing content")
    return document


# ---------------------------------------------------------------------------
# validation
# ---------------------------------------------------------------------------

GRADLE_VERSION = "8.11.1"
PYTHON_VERSION = "3.12"
JAVA_VERSION = "17"
DEBUG_ARTIFACT = "musicdl-android-debug-apk"
RELEASE_ARTIFACT = "musicdl-android-release-apk"
REQUIRED_JOBS = ("python-tests", "build-apk", "build-release")
ALLOWED_ACTIONS = {
    "actions/checkout",
    "actions/setup-python",
    "actions/setup-java",
    "actions/upload-artifact",
    "actions/cache",
    "gradle/actions/setup-gradle",
    "softprops/action-gh-release",
}
RELEASE_SECRETS = (
    "MUSICDL_KEYSTORE_BASE64",
    "MUSICDL_KEYSTORE_PASSWORD",
    "MUSICDL_KEY_ALIAS",
    "MUSICDL_KEY_PASSWORD",
)


class Report:
    def __init__(self) -> None:
        self.passes: list[str] = []
        self.failures: list[str] = []

    def check(self, name: str, ok: bool, detail: str = "") -> bool:
        if ok:
            self.passes.append(name)
            print(f"  PASS  {name}")
        else:
            message = f"{name}: {detail}" if detail else name
            self.failures.append(message)
            print(f"  FAIL  {message}")
        return ok


def flatten(value: object) -> list[str]:
    strings: list[str] = []
    if isinstance(value, str):
        strings.append(value)
    elif isinstance(value, dict):
        for item in value.values():
            strings.extend(flatten(item))
    elif isinstance(value, list):
        for item in value:
            strings.extend(flatten(item))
    return strings


def steps_of(job: dict) -> list[dict]:
    steps = job.get("steps")
    if not isinstance(steps, list):
        return []
    return [step for step in steps if isinstance(step, dict)]


def step_text(step: dict) -> str:
    return " ".join(flatten(step))


def has_step(job: dict, needle: str) -> bool:
    return any(needle in step_text(step) for step in steps_of(job))


def uses_of(job: dict) -> list[str]:
    return [step["uses"] for step in steps_of(job) if isinstance(step.get("uses"), str)]


def run_steps(job: dict) -> list[str]:
    return [step["run"] for step in steps_of(job) if isinstance(step.get("run"), str)]


def with_values(job: dict) -> dict[str, object]:
    merged: dict[str, object] = {}
    for step in steps_of(job):
        with_block = step.get("with")
        if isinstance(with_block, dict):
            merged.update(with_block)
    return merged


def check_trigger(report: Report, document: dict) -> None:
    triggers = document.get("on")
    report.check("workflow has an 'on' trigger block", isinstance(triggers, dict))
    if not isinstance(triggers, dict):
        return
    push = triggers.get("push")
    branches: object = None
    tags: object = None
    if isinstance(push, dict):
        branches = push.get("branches")
        tags = push.get("tags")
    report.check(
        "push trigger covers main",
        branches == ["main"] or (isinstance(branches, list) and "main" in branches),
        f"branches={branches!r}",
    )
    report.check(
        "push trigger covers v* tags",
        isinstance(tags, list) and any(str(tag).startswith("v") for tag in tags),
        f"tags={tags!r}",
    )
    report.check("pull_request trigger present", "pull_request" in triggers)
    report.check("workflow_dispatch trigger present", "workflow_dispatch" in triggers)


def check_permissions(report: Report, document: dict) -> None:
    permissions = document.get("permissions")
    report.check(
        "default token permissions are read-only",
        isinstance(permissions, dict) and permissions.get("contents") == "read",
        f"permissions={permissions!r}",
    )
    concurrency = document.get("concurrency")
    report.check(
        "concurrency group is per ref with cancellation",
        isinstance(concurrency, dict)
        and isinstance(concurrency.get("group"), str)
        and "github.ref" in concurrency["group"]
        and concurrency.get("cancel-in-progress") is not None,
        f"concurrency={concurrency!r}",
    )


def check_jobs_common(report: Report, document: dict) -> dict:
    jobs = document.get("jobs")
    report.check("workflow declares a jobs mapping", isinstance(jobs, dict))
    if not isinstance(jobs, dict):
        return {}
    for job_name in REQUIRED_JOBS:
        report.check(f"job '{job_name}' exists", job_name in jobs)
    for job_name, job in sorted(jobs.items()):
        if not isinstance(job, dict):
            report.check(f"job '{job_name}' is a mapping", False)
            continue
        report.check(f"job '{job_name}' runs on ubuntu-latest", job.get("runs-on") == "ubuntu-latest")
        timeout = job.get("timeout-minutes")
        report.check(
            f"job '{job_name}' has a sane timeout-minutes",
            isinstance(timeout, int) and 5 <= timeout <= 90,
            f"timeout-minutes={timeout!r}",
        )
        report.check(f"job '{job_name}' declares steps", len(steps_of(job)) >= 3)
        actions = uses_of(job)
        unpinned = [
            action
            for action in actions
            if "@" not in action or not re.fullmatch(r"[^@]+@(v\d+(?:\.\d+){0,2}|[0-9a-f]{40})", action)
        ]
        report.check(f"job '{job_name}' pins every action to a version", not unpinned, ", ".join(unpinned))
        unknown = sorted({action.split("@")[0] for action in actions} - ALLOWED_ACTIONS)
        report.check(f"job '{job_name}' only uses vetted actions", not unknown, f"unknown={unknown}")
        for run in run_steps(job):
            report.check(f"job '{job_name}' does not call a local gradle wrapper", "./gradlew" not in run and not re.search(r"(^|\s)gradlew\s", run) and "/gradlew" not in run)
            report.check(f"job '{job_name}' does not use sudo", "sudo " not in run)
    return jobs


def check_python_tests_job(report: Report, jobs: dict) -> None:
    job = jobs["python-tests"]
    report.check(
        "python-tests checks out the repository",
        any(action.startswith("actions/checkout@") for action in uses_of(job)),
    )
    with_block = with_values(job)
    report.check(
        "python-tests provisions Python 3.12",
        str(with_block.get("python-version")) == PYTHON_VERSION,
        f"python-version={with_block.get('python-version')!r}",
    )
    report.check("python-tests runs pytest", any("pytest" in run for run in run_steps(job)))
    report.check(
        "python-tests runs the workflow validator",
        has_step(job, "scripts/check_workflow.py"),
    )
    report.check(
        "python-tests runs the consistency gate",
        has_step(job, "scripts/verify_consistency.py"),
    )
    for label in ("python-tests", "build-apk"):
        if label in jobs:
            report.check(
                f"{label} does not reference repository secrets",
                "secrets." not in " ".join(flatten(jobs[label])),
            )


def check_build_apk_job(report: Report, jobs: dict) -> None:
    job = jobs["build-apk"]
    needs = job.get("needs")
    report.check(
        "build-apk waits for python-tests (fail fast)",
        (isinstance(needs, str) and needs == "python-tests")
        or (isinstance(needs, list) and "python-tests" in needs),
        f"needs={needs!r}",
    )
    with_block = with_values(job)
    report.check(
        "build-apk provisions Python 3.12 for Chaquopy",
        str(with_block.get("python-version")) == PYTHON_VERSION,
        f"python-version={with_block.get('python-version')!r}",
    )
    report.check(
        "build-apk uses JDK 17",
        str(with_block.get("java-version")) == JAVA_VERSION,
        f"java-version={with_block.get('java-version')!r}",
    )
    report.check(
        "build-apk provisions the pinned Gradle version",
        str(with_block.get("gradle-version")) == GRADLE_VERSION,
        f"gradle-version={with_block.get('gradle-version')!r}",
    )
    gradle_runs = [run for run in run_steps(job) if "gradle :app:" in run]
    report.check("build-apk runs unit tests", any(":app:testDebugUnitTest" in run for run in gradle_runs))
    report.check("build-apk assembles the debug APK", any(":app:assembleDebug" in run for run in gradle_runs))
    report.check(
        "build-apk gradle invocations set --no-parallel (Gradle state-lock workaround)",
        bool(gradle_runs) and all("--no-parallel" in run for run in gradle_runs),
        ", ".join(gradle_runs),
    )
    report.check(
        "build-apk gradle invocations use --no-daemon",
        bool(gradle_runs) and all("--no-daemon" in run for run in gradle_runs),
    )
    uploads = [step for step in steps_of(job) if str(step.get("uses", "")).startswith("actions/upload-artifact@")]
    debug_upload = [
        step for step in uploads
        if isinstance(step.get("with"), dict) and step["with"].get("name") == DEBUG_ARTIFACT
    ]
    report.check("build-apk uploads the stable debug artifact name", bool(debug_upload))
    if debug_upload:
        debug_with = debug_upload[0]["with"]
        report.check(
            "debug APK artifact path/if-no-files-found are correct",
            "apk/debug" in str(debug_with.get("path"))
            and debug_with.get("if-no-files-found") == "error",
            f"with={debug_with!r}",
        )
        retention = debug_with.get("retention-days")
        report.check(
            "debug APK artifact retention >= 30 days",
            isinstance(retention, int) and retention >= 30,
            f"retention-days={retention!r}",
        )
    report.check(
        "build-apk uploads test reports on failure",
        any(
            step.get("if") == "failure()"
            and str(step.get("uses", "")).startswith("actions/upload-artifact@")
            for step in steps_of(job)
        ),
    )
    report.check("build-apk caches Chaquopy/pip build artifacts", has_step(job, "actions/cache"))


def check_build_release_job(report: Report, jobs: dict) -> None:
    job = jobs["build-release"]
    report.check(
        "build-release only runs for v* tags",
        "refs/tags/v" in str(job.get("if", "")),
        f"if={job.get('if')!r}",
    )
    needs = job.get("needs")
    needed = {needs} if isinstance(needs, str) else set(needs or [])
    report.check(
        "build-release waits for python-tests and build-apk",
        {"python-tests", "build-apk"} <= needed,
        f"needs={needs!r}",
    )
    permissions = job.get("permissions")
    report.check(
        "build-release can write release contents",
        isinstance(permissions, dict) and permissions.get("contents") == "write",
        f"permissions={permissions!r}",
    )
    report.check(
        "only build-release has write permissions",
        all(
            not (isinstance(other.get("permissions"), dict) and other["permissions"].get("contents") == "write")
            for name, other in jobs.items()
            if name != "build-release"
        ),
    )
    with_block = with_values(job)
    report.check(
        "build-release provisions Python 3.12 for Chaquopy",
        str(with_block.get("python-version")) == PYTHON_VERSION,
    )
    report.check(
        "build-release provisions the pinned Gradle version",
        str(with_block.get("gradle-version")) == GRADLE_VERSION,
    )
    release_runs = [run for run in run_steps(job) if "gradle :app:" in run]
    report.check(
        "build-release assembles the release APK",
        any(":app:assembleRelease" in run for run in release_runs),
    )
    report.check(
        "build-release gradle invocations set --no-parallel/--no-daemon",
        bool(release_runs) and all("--no-parallel" in run and "--no-daemon" in run for run in release_runs),
        ", ".join(release_runs),
    )
    job_text = " ".join(flatten(job))
    missing_secrets = [name for name in RELEASE_SECRETS if f"secrets.{name}" not in job_text]
    report.check(
        "build-release wires all signing secrets",
        not missing_secrets,
        f"missing={missing_secrets}",
    )
    report.check(
        "build-release decodes the keystore into RUNNER_TEMP",
        any(
            "base64 -d" in run and "MUSICDL_KEYSTORE_PATH" in run
            for run in run_steps(job)
        ),
    )
    release_uploads = [
        step for step in steps_of(job)
        if str(step.get("uses", "")).startswith("actions/upload-artifact@")
        and isinstance(step.get("with"), dict)
        and step["with"].get("name") == RELEASE_ARTIFACT
    ]
    report.check("build-release uploads the stable release artifact name", bool(release_uploads))
    publish = [
        step for step in steps_of(job)
        if str(step.get("uses", "")).startswith("softprops/action-gh-release@")
    ]
    report.check("build-release publishes a GitHub Release", bool(publish))
    if publish:
        publish_with = publish[0].get("with")
        publish_with = publish_with if isinstance(publish_with, dict) else {}
        report.check(
            "GitHub Release attaches the APK",
            "apk" in str(publish_with.get("files")),
            f"files={publish_with.get('files')!r}",
        )
        report.check(
            "GitHub Release uses the repository token",
            str(publish_with.get("token", "github.token")).startswith("${{") or publish_with.get("token") in (None, ""),
            f"token={publish_with.get('token')!r}",
        )
    for job_name in ("python-tests", "build-apk"):
        if job_name in jobs:
            report.check(
                f"secrets are not referenced outside build-release (checked {job_name})",
                "secrets." not in " ".join(flatten(jobs[job_name])),
            )


def validate(document: dict) -> Report:
    report = Report()
    report.check("workflow top-level name is Android CI", document.get("name") == "Android CI")
    check_trigger(report, document)
    check_permissions(report, document)
    jobs = check_jobs_common(report, document)
    if set(REQUIRED_JOBS) <= set(jobs):
        check_python_tests_job(report, jobs)
        check_build_apk_job(report, jobs)
        check_build_release_job(report, jobs)
    return report


def main(argv: list[str]) -> int:
    default_path = Path(__file__).resolve().parents[1] / ".github" / "workflows" / "android.yml"
    path = Path(argv[1]) if len(argv) > 1 else default_path
    print(f"checking workflow: {path}")
    try:
        text = path.read_text(encoding="utf-8")
    except OSError as exc:
        print(f"  FAIL  workflow file readable: {exc}")
        print("WORKFLOW INVALID")
        return 1
    try:
        document = parse_workflow(text)
    except WorkflowError as exc:
        print(f"  FAIL  workflow YAML parses: {exc}")
        print("WORKFLOW INVALID")
        return 1
    print("  PASS  workflow YAML parses (stdlib subset parser)")
    report = validate(document)
    print()
    print(f"workflow checks passed: {len(report.passes) + 1}")
    if report.failures:
        print(f"workflow checks failed: {len(report.failures)}")
        for failure in report.failures:
            print(f"  FAIL  {failure}")
        print("WORKFLOW INVALID")
        return 1
    print("WORKFLOW OK")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
