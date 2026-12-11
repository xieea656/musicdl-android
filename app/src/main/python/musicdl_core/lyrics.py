"""LRC normalisation and the lyric fallback ladder.

Adapted and modified for MusicDL Android from upstream musicdl
``musicdl/modules/utils/lyric.py`` (``cleanlrc`` and ``LyricSearchClient``).

Upstream: https://github.com/CharlesPikachu/musicdl
Upstream license: PolyForm Noncommercial License 1.0.0 (see NOTICE.md).

The ladder is deliberately short and key-free: the chosen platform's own lyric
first (handled by the source clients), then LRCLIB's exact ``/api/get``
lookup, then LRCLIB search, then lyrics.ovh.  All providers are public and
need no account.  Every step is best effort: no exception escapes.
"""

from __future__ import annotations

import re
from urllib.parse import quote

from . import http, util

_TIMESTAMP_LINE = re.compile(r"^\[(?:\d{1,2}:)?\d{1,2}:\d{2}(?:\.\d{1,3})?\]$")
_HEADER_TAG = re.compile(r"^\[(?:ar|ti|al|by|offset|re|ve|kuwo|kugou|hash|id|total|sign|qq):", re.IGNORECASE)


def cleanlrc(text) -> str:
    """Normalise an LRC payload: one line per entry, no BOM/zero-width junk."""
    if not text:
        return ""
    value = str(text).replace("\r\n", "\n").replace("\r", "\n")
    lines = []
    for raw_line in value.split("\n"):
        line = raw_line.strip("\ufeff\u200b\u200c\u200d\u2060\u00a0 \t")
        line = line.strip()
        if not line:
            continue
        if _TIMESTAMP_LINE.match(line):
            continue
        lines.append(line)
    return "\n".join(lines)


def has_lyric_content(text: str) -> bool:
    """True when a lyric has actual words (not just tags/empty timestamps)."""
    if not text:
        return False
    for line in text.splitlines():
        stripped = line.strip()
        if not stripped:
            continue
        if _TIMESTAMP_LINE.match(stripped):
            continue
        remainder = re.sub(r"^(?:\[\d{1,2}:\d{1,2}(?:\.\d{1,3})?\])+", "", stripped).strip()
        if remainder and not _HEADER_TAG.match(remainder):
            return True
    return False


def _lrclib_get(title: str, artist: str):
    data = http.get_json(
        "https://lrclib.net/api/get",
        params={"artist_name": artist, "track_name": title},
        headers={"User-Agent": http.DEFAULT_UA},
        timeout=(5, 12),
    )
    text = cleanlrc(data.get("syncedLyrics") or data.get("plainLyrics") or "")
    return text, "lrclib.net"


def _lrclib_search(title: str, artist: str):
    query = " ".join(part for part in (artist, title) if part)
    response = http.get(
        "https://lrclib.net/api/search",
        params={"q": query},
        headers={"User-Agent": http.DEFAULT_UA},
        timeout=(5, 12),
    )
    response.raise_for_status()
    items = response.json()
    if not isinstance(items, list):
        return "", "lrclib.net"
    for item in items[:5]:
        if not isinstance(item, dict):
            continue
        text = cleanlrc(item.get("syncedLyrics") or item.get("plainLyrics") or "")
        if has_lyric_content(text):
            return text, "lrclib.net"
    return "", "lrclib.net"


def _lyrics_ovh(title: str, artist: str):
    response = http.get(
        f"https://api.lyrics.ovh/v1/{quote(artist or '', safe='')}/{quote(title or '', safe='')}",
        headers={"User-Agent": http.DEFAULT_UA},
        timeout=(5, 12),
    )
    if response.status_code != 200:
        return "", "lyrics.ovh"
    data = response.json()
    text = cleanlrc(data.get("lyrics") or "")
    return text, "lyrics.ovh"


def fallback_lyrics(title: str, artist: str) -> tuple:
    """Try the key-free providers in order; return ``(lrc, provider)``."""
    title = util.clean_text(title)
    artist = util.clean_text(artist)
    if not title:
        return "", ""
    steps = (
        lambda: _lrclib_get(title, artist),
        lambda: _lrclib_search(title, artist),
        lambda: _lyrics_ovh(title, artist),
    )
    for step in steps:
        try:
            text, provider = step()
        except Exception:
            continue
        if has_lyric_content(text):
            return text, provider
    return "", ""


def source_lyric_first(client, record: dict, title: str, artist: str) -> tuple:
    """Prefer the platform lyric, then fall back to the key-free ladder."""
    try:
        text, provider = client.fetch_lyric(record)
    except Exception:
        text, provider = "", ""
    if has_lyric_content(text):
        return text, provider or client.id
    return fallback_lyrics(title, artist)
