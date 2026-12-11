"""Unit tests for LRC normalisation, the lyric ladder and source lyrics."""

import base64

import pytest

from conftest import (
    FakeResponse,
    install_http_fakes,
    load_fixture,
    load_fixture_bytes,
    load_fixture_text,
)

from musicdl_core import http, lyrics
from musicdl_core.sources import kugou, kuwo, migu, netease, qianqian, qq


# --- normalisation --------------------------------------------------------
def test_cleanlrc_normalises_newlines_and_bom():
    raw = "\ufeff[ti:晴天]\r\n\r\n[00:00.00]  \r\n[00:01.00]故事的小黄花\r\n[00:02.00]从出生那年就飘着\r\n"
    cleaned = lyrics.cleanlrc(raw)
    assert "\r" not in cleaned
    assert "\ufeff" not in cleaned
    assert "[ti:晴天]" in cleaned
    assert "[00:01.00]故事的小黄花" in cleaned
    # pure timestamp / empty lines are dropped
    assert "[00:00.00]" not in cleaned


def test_cleanlrc_handles_non_string_and_empty():
    assert lyrics.cleanlrc(None) == ""
    assert lyrics.cleanlrc("") == ""
    assert lyrics.cleanlrc("NULL") == "NULL"


def test_has_lyric_content_distinguishes_tags_from_words():
    assert lyrics.has_lyric_content("[00:00.00]晴天 - 周杰伦") is True
    assert lyrics.has_lyric_content("[ti:晴天]\n[ar:周杰伦]") is False
    assert lyrics.has_lyric_content("") is False
    assert lyrics.has_lyric_content("[00:01.00]\n[00:02.00]") is False


# --- fallback ladder ------------------------------------------------------
def test_fallback_lyrics_prefers_lrclib_get(monkeypatch):
    install_http_fakes(monkeypatch, json_map={"lrclib.net/api/get": load_fixture("lrclib_get.json")})
    text, provider = lyrics.fallback_lyrics("晴天", "周杰伦")
    assert provider == "lrclib.net"
    assert "故事的小黃花" in text


def test_fallback_lyrics_uses_lrclib_search_when_get_misses(monkeypatch):
    install_http_fakes(
        monkeypatch,
        json_map={"lrclib.net/api/get": {}},
        response_map={
            "lrclib.net/api/search": FakeResponse(
                [{"syncedLyrics": "[00:01.00]故事的小黄花", "plainLyrics": None}]
            )
        },
    )
    text, provider = lyrics.fallback_lyrics("晴天", "周杰伦")
    assert provider == "lrclib.net"
    assert "故事的小黄花" in text


def test_fallback_lyrics_reaches_lyrics_ovh(monkeypatch):
    install_http_fakes(
        monkeypatch,
        json_map={"lrclib.net/api/get": {}, "lrclib.net/api/search": []},
        response_map={"api.lyrics.ovh": FakeResponse(load_fixture("lyricsovh.json"))},
    )
    text, provider = lyrics.fallback_lyrics("Bohemian Rhapsody", "Queen")
    assert provider == "lyrics.ovh"
    assert text.strip()


def test_fallback_lyrics_returns_empty_when_all_fail(monkeypatch):
    install_http_fakes(
        monkeypatch,
        json_map={"lrclib.net/api/get": {}, "lrclib.net/api/search": []},
        response_map={"api.lyrics.ovh": FakeResponse(text="not found", status_code=404)},
    )
    assert lyrics.fallback_lyrics("完全不存在的歌", "无名氏") == ("", "")


def test_fallback_lyrics_requires_title():
    assert lyrics.fallback_lyrics("", "周杰伦") == ("", "")


# --- source lyric providers ----------------------------------------------
def test_kuwo_lyric_decodes_encrypted_payload(monkeypatch):
    payload = load_fixture_bytes("kuwo_lyric.json")
    install_http_fakes(
        monkeypatch,
        response_map={"newlyric.kuwo.cn": FakeResponse(content=payload)},
    )
    text, provider = kuwo.CLIENT.fetch_lyric({"MUSICRID": "MUSIC_228908"})
    assert provider == "kuwo"
    assert "晴天" in text
    assert "[00:" in text


def test_kugou_lyric_decodes_base64_content(monkeypatch):
    install_http_fakes(
        monkeypatch,
        json_map={
            "krcs.kugou.com/search": load_fixture("kugou_lyric_search.json"),
            "lyrics.kugou.com/download": load_fixture("kugou_lyric_download.json"),
        },
    )
    text, provider = kugou.CLIENT.fetch_lyric({"FileHash": "A925B6F4818F1F73FFD6B7E146010046"})
    assert provider == "kugou"
    assert "晴天" in text


def test_netease_lyric_parses_lrc_payload(monkeypatch):
    install_http_fakes(monkeypatch, json_map={"api/song/lyric": load_fixture("netease_lyric.json")})
    text, provider = netease.CLIENT.fetch_lyric({"id": 2668397359})
    assert provider == "netease"
    assert "[00:" in text


def test_qianqian_lyric_fetches_lrc_url(monkeypatch):
    install_http_fakes(
        monkeypatch,
        response_map={"static-qianqian.taihe.com": FakeResponse(text="[ti:笑眼晴天]\n[00:01.00]晴天\n[00:02.00]笑眼\n")},
    )
    text, provider = qianqian.CLIENT.fetch_lyric({"lyric": "https://static-qianqian.taihe.com/a.lrc"})
    assert provider == "qianqian"
    assert "笑眼" in text


def test_migu_lyric_fetches_lrc_url(monkeypatch):
    install_http_fakes(
        monkeypatch,
        response_map={"d.musicapp.migu.cn/data/oss": FakeResponse(text="[00:01.00]晴天\n[00:02.00]故事的小黄花\n")},
    )
    text, provider = migu.CLIENT.fetch_lyric({"lyricUrl": "https://d.musicapp.migu.cn/data/oss/resource/x"})
    assert provider == "migu"
    assert "故事的小黄花" in text


def test_qq_lyric_decodes_base64(monkeypatch):
    install_http_fakes(monkeypatch, response_map={"fcg_query_lyric_new.fcg": FakeResponse(load_fixture("qq_lyric.json"))})
    text, provider = qq.CLIENT.fetch_lyric({"mid": "0039MnYb0qxYhV"})
    assert provider == "qq"
    assert "晴天" in text


def test_source_lyric_falls_back_to_public_ladder(monkeypatch):
    install_http_fakes(monkeypatch, json_map={"lrclib.net/api/get": load_fixture("lrclib_get.json")})

    class EmptyClient:
        id = "kuwo"

        def fetch_lyric(self, record):
            return "", ""

    text, provider = lyrics.source_lyric_first(EmptyClient(), {}, "晴天", "周杰伦")
    assert provider == "lrclib.net"
    assert text
