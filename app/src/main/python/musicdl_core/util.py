"""Small parsing/cleaning helpers shared by the source clients.

Adapted and modified for MusicDL Android from upstream musicdl:

- ``musicdl/modules/utils/misc.py`` (``safeextractfromdict``,
  ``legalizestring``, ``dedupkeeporder``)
- ``musicdl/modules/utils/data.py`` (duration/format helpers)

Upstream: https://github.com/CharlesPikachu/musicdl
Upstream license: PolyForm Noncommercial License 1.0.0 (see NOTICE.md).

The upstream ``legalizestring`` pulls in BeautifulSoup/bleach/emoji and the
CLI-era sanitisers.  The Android engine only needs a compact, dependency-free
version: HTML-unescape, strip highlighting tags, normalise whitespace and
never return the literal string "NULL".
"""

from __future__ import annotations

import html
import re
import time

NULL_STRINGS = {"", "null", "none", "nan", "undefined", "-"}

_TAG_RE = re.compile(r"</?(?:em|b|strong|font|span|i|u)(?:\s[^<>]*)?>", re.IGNORECASE)
_BREAK_RE = re.compile(r"<(?:br|/p)\s*/?>", re.IGNORECASE)
_WS_RE = re.compile(r"\s+")
_ZERO_WIDTH = dict.fromkeys(map(ord, "\ufeff\u200b\u200c\u200d\u2060\u00a0"), None)


def clean_text(value, default: str = "") -> str:
    """Return a display-safe string for catalogue metadata."""
    if value is None:
        return default
    if not isinstance(value, str):
        value = str(value)
    if value.strip().lower() in NULL_STRINGS:
        return default
    value = _BREAK_RE.sub(" ", value)
    value = _TAG_RE.sub("", value)
    try:
        value = html.unescape(value)
        if "&" in value:
            value = html.unescape(value)
    except Exception:
        pass
    value = value.translate(_ZERO_WIDTH)
    value = _WS_RE.sub(" ", value).strip()
    return value or default


def safe_get(data, keys, default=None):
    """Follow ``keys`` through nested dicts/lists; return default on any miss."""
    current = data
    try:
        for key in keys:
            current = current[key]
        return current
    except (KeyError, IndexError, TypeError):
        return default


def to_int(value, default: int = 0) -> int:
    try:
        if isinstance(value, bool):
            return int(value)
        if isinstance(value, (int,)):
            return value
        if isinstance(value, float):
            return int(value)
        text = str(value).strip()
        if not text:
            return default
        return int(float(text))
    except (TypeError, ValueError):
        return default


def to_float(value, default: float = 0.0) -> float:
    try:
        return float(str(value).strip())
    except (TypeError, ValueError):
        return default


def join_artists(value, fallback: str = "") -> str:
    """Normalise the many "artist" shapes used by the platforms."""
    if not value:
        return fallback
    if isinstance(value, str):
        return clean_text(value, fallback)
    names = []
    if isinstance(value, dict):
        value = [value]
    if isinstance(value, (list, tuple)):
        for item in value:
            if isinstance(item, dict):
                name = item.get("name") or item.get("artistName") or item.get("singerName")
            else:
                name = item
            name = clean_text(name)
            if name:
                names.append(name)
    return ", ".join(names) or fallback


def first_text(*values, default: str = "") -> str:
    for value in values:
        cleaned = clean_text(value)
        if cleaned:
            return cleaned
    return default


def year_from(value) -> str:
    """Extract a 4-digit year from epoch ms/s, ISO date or plain date strings."""
    if value in (None, ""):
        return ""
    text = str(value).strip()
    if text.isdigit():
        number = int(text)
        if number > 10**12:  # milliseconds
            number //= 1000
        if 0 < number < 4102444800:  # < 2100-01-01
            try:
                return time.strftime("%Y", time.localtime(number))
            except (OverflowError, OSError, ValueError):
                return ""
    match = re.search(r"(19|20)\d{2}", text)
    return match.group(0) if match else ""


def seconds_to_hms(seconds) -> str:
    total = max(0, to_int(seconds))
    return f"{total // 3600:02d}:{total % 3600 // 60:02d}:{total % 60:02d}"


def dedupe_keep_order(items, keyfunc):
    seen = set()
    result = []
    for item in items:
        try:
            key = keyfunc(item)
        except Exception:
            key = None
        if key in seen:
            continue
        seen.add(key)
        result.append(item)
    return result


def truncate(value: str, limit: int) -> str:
    value = value or ""
    return value if len(value) <= limit else value[:limit]


def compact_json(value, limit: int = 8000) -> str:
    """Serialise a record for the bridge; keep it small enough for Room."""
    import json

    text = json.dumps(value, ensure_ascii=False, separators=(",", ":"))
    if len(text) > limit:
        return text[:limit]
    return text
