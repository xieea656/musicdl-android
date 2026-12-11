"""Stub API module for the skeleton commit.

The Python workstream replaces this module with the real implementation while
keeping the exact JSON shapes pinned by ``python-tests/test_bridge_contract.py``
and ``docs/bridge-schema.json``:

    search_all(keyword, sources, limit) -> dict (SearchResponse)
    resolve_song(payload: dict) -> dict (ResolvedSong)
    fetch_lyrics(payload: dict) -> dict (LyricsResponse)
"""


def _empty_search(keyword):
    return {
        "ok": False,
        "keyword": keyword,
        "results": [],
        "errors": [{"source": "engine", "message": "musicdl_core.api is not implemented yet"}],
        "elapsedMs": 0,
        "message": "musicdl_core.api is not implemented yet",
    }


def _empty_song(payload=None):
    payload = payload or {}
    return {
        "ok": False,
        "message": "musicdl_core.api is not implemented yet",
        "source": payload.get("source", ""),
        "sourceId": payload.get("sourceId", ""),
        "title": "",
        "artist": "",
        "album": "",
        "ext": "",
        "qualityLabel": "",
        "bitrateKbps": 0,
        "sampleRateHz": 0,
        "bitDepth": 0,
        "fileSizeBytes": 0,
        "durationSec": 0,
        "downloadUrl": "",
        "headers": {"userAgent": "", "referer": "", "cookies": ""},
        "coverUrl": "",
        "lyric": "",
        "lyricProvider": "",
        "validated": False,
    }


def search_all(keyword, sources, limit):
    return _empty_search(keyword)


def resolve_song(payload):
    return _empty_song(payload)


def fetch_lyrics(payload):
    return {
        "ok": False,
        "lyrics": "",
        "provider": "",
        "message": "musicdl_core.api is not implemented yet",
    }
