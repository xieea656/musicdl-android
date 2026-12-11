"""API-layer tests: fan-out aggregation, error isolation and bridge payloads."""

import pytest

from musicdl_core import SOURCE_IDS, api, registry, util
from musicdl_core.sources import kugou, kuwo, netease, qq
from musicdl_core.sources.base import SourceError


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


def _hit(source, source_id="1"):
    return {
        "id": "{}:{}".format(source, source_id),
        "source": source,
        "sourceId": source_id,
        "title": "晴天",
        "artist": "周杰伦",
        "album": "叶惠美",
        "durationSec": 269,
        "coverUrl": "",
        "year": "2003",
        "qualityHint": "FLAC",
        "raw": '{"id":%s}' % source_id,
    }


# --- search_all -----------------------------------------------------------
def test_search_all_aggregates_sources_in_order(monkeypatch):
    monkeypatch.setattr(kuwo.CLIENT, "search", lambda keyword, limit: [_hit("kuwo", "1")])
    monkeypatch.setattr(netease.CLIENT, "search", lambda keyword, limit: [_hit("netease", "2")])
    payload = api.search_all("晴天 周杰伦", "kuwo,netease", 3)
    assert REQUIRED_SEARCH_KEYS <= set(payload)
    assert payload["ok"] is True
    assert payload["keyword"] == "晴天 周杰伦"
    assert [hit["source"] for hit in payload["results"]] == ["kuwo", "netease"]
    assert payload["errors"] == []
    assert isinstance(payload["elapsedMs"], int)


def test_search_all_isolates_one_failing_source(monkeypatch):
    monkeypatch.setattr(kuwo.CLIENT, "search", lambda keyword, limit: (_ for _ in ()).throw(RuntimeError("boom")))
    monkeypatch.setattr(netease.CLIENT, "search", lambda keyword, limit: [_hit("netease", "2")])
    payload = api.search_all("晴天", "kuwo,netease", 2)
    assert payload["ok"] is True
    assert len(payload["results"]) == 1
    assert payload["results"][0]["source"] == "netease"
    assert [error["source"] for error in payload["errors"]] == ["kuwo"]
    assert "boom" in payload["errors"][0]["message"]


def test_search_all_all_sources_fail(monkeypatch):
    monkeypatch.setattr(kuwo.CLIENT, "search", lambda keyword, limit: (_ for _ in ()).throw(SourceError("接口异常")))
    monkeypatch.setattr(netease.CLIENT, "search", lambda keyword, limit: (_ for _ in ()).throw(SourceError("接口异常")))
    payload = api.search_all("晴天", "kuwo,netease", 2)
    assert payload["ok"] is False
    assert payload["results"] == []
    assert len(payload["errors"]) == 2
    assert "失败" in payload["message"]


def test_search_all_empty_result_is_still_ok(monkeypatch):
    monkeypatch.setattr(kuwo.CLIENT, "search", lambda keyword, limit: [])
    payload = api.search_all("没有这首歌", "kuwo", 5)
    assert payload["ok"] is True
    assert payload["results"] == []
    assert "没有找到" in payload["message"]


def test_search_all_unknown_source_is_reported(monkeypatch):
    monkeypatch.setattr(kuwo.CLIENT, "search", lambda keyword, limit: [_hit("kuwo")])
    payload = api.search_all("晴天", "kuwo,napster", 2)
    assert [error["source"] for error in payload["errors"]] == ["napster"]
    assert len(payload["results"]) == 1


def test_search_all_empty_keyword(monkeypatch):
    payload = api.search_all("   ", "kuwo", 5)
    assert payload["ok"] is False
    assert payload["message"]


def test_search_all_clamps_limit(monkeypatch):
    seen = {}

    def fake_search(keyword, limit):
        seen["limit"] = limit
        return []

    monkeypatch.setattr(kuwo.CLIENT, "search", fake_search)
    api.search_all("晴天", "kuwo", 999)
    assert seen["limit"] == api.MAX_SEARCH_LIMIT
    api.search_all("晴天", "kuwo", 0)
    assert seen["limit"] == api.MIN_SEARCH_LIMIT


def test_search_all_defaults_to_all_sources(monkeypatch):
    calls = []
    for source_id in SOURCE_IDS:
        client = registry.get_client(source_id)
        monkeypatch.setattr(client, "search", lambda keyword, limit, sid=source_id: calls.append(sid) or [])
    api.search_all("晴天", None, 1)
    assert sorted(calls) == sorted(SOURCE_IDS)


# --- resolve_song ---------------------------------------------------------
def _resolved_payload():
    return {
        "source": "kuwo",
        "sourceId": "228908",
        "title": "晴天",
        "artist": "周杰伦",
        "album": "叶惠美",
        "ext": "flac",
        "qualityLabel": "FLAC 无损",
        "bitrateKbps": 1647,
        "sampleRateHz": 44100,
        "bitDepth": 24,
        "fileSizeBytes": 55397039,
        "durationSec": 269,
        "downloadUrl": "http://kw-er.kuwo.cn/song.flac",
        "headers": {"userAgent": "UA", "referer": "https://www.kuwo.cn/", "cookies": ""},
        "coverUrl": "https://img3.kuwo.cn/x.jpg",
        "lyric": "[00:00.00]晴天",
        "lyricProvider": "kuwo",
        "validated": True,
    }


def test_resolve_song_dispatches_and_fills_contract(monkeypatch):
    monkeypatch.setattr(kuwo.CLIENT, "resolve", lambda record, prefer_lossless=True: _resolved_payload())
    payload = api.resolve_song({"source": "kuwo", "sourceId": "228908", "raw": '{"MUSICRID":"MUSIC_228908"}', "preferLossless": True})
    assert REQUIRED_RESOLVE_KEYS <= set(payload)
    assert payload["ok"] is True
    assert payload["ext"] == "flac"
    assert payload["downloadUrl"] == "http://kw-er.kuwo.cn/song.flac"
    assert payload["headers"] == {"userAgent": "UA", "referer": "https://www.kuwo.cn/", "cookies": ""}
    assert payload["validated"] is True


def test_resolve_song_prefers_lossless_flag_is_forwarded(monkeypatch):
    seen = {}
    monkeypatch.setattr(
        kuwo.CLIENT,
        "resolve",
        lambda record, prefer_lossless=True: seen.setdefault("prefer", prefer_lossless) or _resolved_payload(),
    )
    api.resolve_song({"source": "kuwo", "sourceId": "1", "raw": "{}", "preferLossless": False})
    assert seen["prefer"] is False


def test_resolve_song_unknown_source():
    payload = api.resolve_song({"source": "napster", "sourceId": "1", "raw": "{}"})
    assert payload["ok"] is False
    assert "不支持" in payload["message"]
    assert REQUIRED_RESOLVE_KEYS <= set(payload)


def test_resolve_song_missing_record_uses_source_id(monkeypatch):
    seen = {}

    def fake_resolve(record, prefer_lossless=True):
        seen.update(record)
        return _resolved_payload()

    monkeypatch.setattr(netease.CLIENT, "resolve", fake_resolve)
    api.resolve_song({"source": "netease", "sourceId": "2668397359", "raw": ""})
    assert seen["id"] == "2668397359"


def test_resolve_song_missing_source_id_fails():
    payload = api.resolve_song({"source": "kuwo", "raw": ""})
    assert payload["ok"] is False
    assert "缺少歌曲信息" in payload["message"]


def test_resolve_song_propagates_source_error(monkeypatch):
    monkeypatch.setattr(
        kugou.CLIENT,
        "resolve",
        lambda record, prefer_lossless=True: (_ for _ in ()).throw(SourceError("酷狗该歌曲需要 VIP")),
    )
    payload = api.resolve_song({"source": "kugou", "sourceId": "hash", "raw": "{}"})
    assert payload["ok"] is False
    assert payload["message"] == "酷狗该歌曲需要 VIP"


def test_resolve_song_without_download_url_fails(monkeypatch):
    monkeypatch.setattr(kuwo.CLIENT, "resolve", lambda record, prefer_lossless=True: {})
    payload = api.resolve_song({"source": "kuwo", "sourceId": "1", "raw": "{}"})
    assert payload["ok"] is False
    assert payload["downloadUrl"] == ""


# --- fetch_lyrics ---------------------------------------------------------
def test_fetch_lyrics_uses_source_provider(monkeypatch):
    monkeypatch.setattr(netease.CLIENT, "fetch_lyric", lambda record: ("[00:01.00]晴天", "netease"))
    payload = api.fetch_lyrics({"source": "netease", "sourceId": "1", "title": "晴天", "artist": "周杰伦", "raw": '{"id": 1}'})
    assert payload["ok"] is True
    assert payload["provider"] == "netease"
    assert payload["lyrics"] == "[00:01.00]晴天"


def test_fetch_lyrics_falls_back_to_public_ladder(monkeypatch):
    monkeypatch.setattr(kuwo.CLIENT, "fetch_lyric", lambda record: ("", ""))
    monkeypatch.setattr(
        api.lyrics_module,
        "fallback_lyrics",
        lambda title, artist: ("[00:02.00]故事的小黄花", "lrclib.net"),
    )
    payload = api.fetch_lyrics({"source": "kuwo", "sourceId": "1", "title": "晴天", "artist": "周杰伦", "raw": "{}"})
    assert payload["ok"] is True
    assert payload["provider"] == "lrclib.net"


def test_fetch_lyrics_not_found(monkeypatch):
    monkeypatch.setattr(qq.CLIENT, "fetch_lyric", lambda record: ("", ""))
    monkeypatch.setattr(api.lyrics_module, "fallback_lyrics", lambda title, artist: ("", ""))
    payload = api.fetch_lyrics({"source": "qq", "sourceId": "1", "title": "晴天", "artist": "周杰伦", "raw": "{}"})
    assert payload["ok"] is False
    assert payload["lyrics"] == ""
    assert "未找到" in payload["message"]


def test_clean_text_is_used_for_keywords():
    assert util.clean_text("  晴天 &amp; 周杰伦  ") == "晴天 & 周杰伦"
    assert util.clean_text("NULL") == ""
