"""Contract tests for the Kotlin <-> Python bridge.

These tests run on plain CPython in CI (no Android, no network). They pin the
JSON shape consumed by Kotlin's kotlinx.serialization models, so a rename on
either side breaks the build instead of silently producing empty screens.
"""

import json

import bridge


REQUIRED_SEARCH_KEYS = {"ok", "keyword", "results", "errors", "elapsedMs", "message"}
REQUIRED_RESOLVE_KEYS = {
    "ok",
    "message",
    "source",
    "sourceId",
    "title",
    "artist",
    "album",
    "ext",
    "qualityLabel",
    "bitrateKbps",
    "sampleRateHz",
    "bitDepth",
    "fileSizeBytes",
    "durationSec",
    "downloadUrl",
    "headers",
    "coverUrl",
    "lyric",
    "lyricProvider",
    "validated",
}
REQUIRED_TAG_KEYS = {"ok", "message", "ext", "embedded"}
REQUIRED_LYRICS_KEYS = {"ok", "lyrics", "provider", "message"}


def test_version_is_reported():
    value = bridge.version()
    assert value.startswith("musicdl_core ")


def test_probe_sources_shape():
    payload = json.loads(bridge.probe_sources())
    assert isinstance(payload, list)
    ids = {item["id"] for item in payload}
    assert {"kuwo", "kugou", "netease", "qianqian", "migu", "qq"} <= ids
    for item in payload:
        assert set(item) >= {"id", "name", "capabilities", "notes"}


def test_search_response_shape():
    payload = json.loads(bridge.search("test", "kuwo", 1))
    assert REQUIRED_SEARCH_KEYS <= set(payload)
    assert isinstance(payload["results"], list)
    assert isinstance(payload["errors"], list)


def test_resolve_response_shape():
    payload = json.loads(
        bridge.resolve(json.dumps({"source": "kuwo", "sourceId": "1", "raw": "{}", "preferLossless": True}))
    )
    assert REQUIRED_RESOLVE_KEYS <= set(payload)


def test_lyrics_response_shape():
    payload = json.loads(bridge.fetch_lyrics(json.dumps({"title": "t", "artist": "a"})))
    assert REQUIRED_LYRICS_KEYS <= set(payload)


def test_tag_response_shape():
    payload = json.loads(bridge.tag_audio(json.dumps({"path": "/nonexistent"})))
    assert REQUIRED_TAG_KEYS <= set(payload)
