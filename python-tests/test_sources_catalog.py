"""Catalogue-search parsing tests, one per platform (mocked HTTP, no network).

Each test feeds the trimmed response recorded from the live endpoint into the
client's ``search`` and pins the resulting SearchHit fields, including the
opaque ``raw`` record that the deferred resolve step needs later.
"""

import json

import pytest

from conftest import install_http_fakes, load_fixture

from musicdl_core.sources import kugou, kuwo, migu, netease, qianqian, qq
from musicdl_core.sources.base import SourceError


def _raw(hit):
    return json.loads(hit["raw"])


def test_kuwo_catalogue_parses(monkeypatch):
    install_http_fakes(monkeypatch, json_map={"searchMusicBykeyWord": load_fixture("kuwo_search.json")})
    hits = kuwo.CLIENT.search("晴天 周杰伦", 5)
    assert len(hits) == 3
    first = hits[0]
    assert first["id"] == "kuwo:228908"
    assert first["source"] == "kuwo"
    assert first["sourceId"] == "228908"
    assert first["title"] == "晴天"
    assert first["artist"] == "周杰伦"
    assert first["album"] == "叶惠美"
    assert first["durationSec"] == 269
    assert first["coverUrl"] == "https://img3.kuwo.cn/wmvpic/324/s4s75/52/1458871193.jpg"
    assert first["qualityHint"] == "FLAC"
    assert _raw(first)["MUSICRID"] == "MUSIC_228908"
    assert _raw(first)["MINFO"]


def test_kuwo_catalogue_rejects_malformed_response(monkeypatch):
    install_http_fakes(monkeypatch, json_map={"searchMusicBykeyWord": {}})
    with pytest.raises(SourceError):
        kuwo.CLIENT.search("晴天", 3)


def test_kugou_catalogue_parses(monkeypatch):
    install_http_fakes(monkeypatch, json_map={"song_search_v2": load_fixture("kugou_search.json")})
    hits = kugou.CLIENT.search("晴天 周杰伦", 5)
    assert len(hits) == 3
    first = hits[0]
    assert first["sourceId"] == "B3A52A7A958BF0AED0EBFBA2E9A818B7"
    assert first["title"] == "晴天"
    assert first["artist"] == "周杰伦"
    assert first["album"] == "叶惠美"
    assert first["durationSec"] == 269
    assert first["qualityHint"] == "FLAC"  # SQFileHash present
    assert first["coverUrl"] == "http://imge.kugou.com/stdmusic/300/20230920/20230920142503632013.jpg"
    assert _raw(first)["FileHash"]
    third = hits[2]
    assert third["qualityHint"] == "128k"  # no SQ/HQ hashes for this one


def test_kugou_catalogue_rejects_malformed_response(monkeypatch):
    install_http_fakes(monkeypatch, json_map={"song_search_v2": {"data": {}}})
    with pytest.raises(SourceError):
        kugou.CLIENT.search("晴天", 3)


def test_netease_catalogue_parses(monkeypatch):
    install_http_fakes(monkeypatch, json_map={"cloudsearch/pc": load_fixture("netease_search.json")})
    hits = netease.CLIENT.search("晴天 周杰伦", 5)
    assert len(hits) == 3
    first = hits[0]
    assert first["sourceId"] == "2668397359"
    assert first["title"] == "晴天 (原唱 周杰伦)"
    assert first["artist"] == "RyaVocal"
    assert first["album"] == "晴天"
    assert first["durationSec"] == 270
    assert first["qualityHint"] == "FLAC"
    assert first["year"] == "2025"
    assert first["coverUrl"].startswith("http://p2.music.126.net/")


def test_netease_catalogue_rejects_malformed_response(monkeypatch):
    install_http_fakes(monkeypatch, json_map={"cloudsearch/pc": {"result": {}}})
    with pytest.raises(SourceError):
        netease.CLIENT.search("晴天", 3)


def test_qianqian_catalogue_parses(monkeypatch):
    install_http_fakes(monkeypatch, json_map={"v1/search": load_fixture("qianqian_search.json")})
    hits = qianqian.CLIENT.search("晴天 周杰伦", 5)
    assert len(hits) == 3
    first = hits[0]
    assert first["sourceId"] == "T10065400429"
    assert first["title"] == "等晴天"
    assert first["artist"] == "周深"
    assert first["album"] == "等晴天"
    assert first["durationSec"] == 268
    assert first["qualityHint"] == "FLAC"
    assert first["year"] == "2026"
    assert _raw(first)["lyric"].startswith("https://")


def test_qianqian_catalogue_rejects_malformed_response(monkeypatch):
    install_http_fakes(monkeypatch, json_map={"v1/search": {"data": {}}})
    with pytest.raises(SourceError):
        qianqian.CLIENT.search("晴天", 3)


def test_migu_catalogue_parses(monkeypatch):
    install_http_fakes(monkeypatch, json_map={"search_all.do": load_fixture("migu_search.json")})
    hits = migu.CLIENT.search("晴天 周杰伦", 5)
    assert len(hits) == 3
    first = hits[0]
    assert first["sourceId"] == "600902000006889366"
    assert first["title"] == "晴天"
    assert first["artist"] == "周杰伦"
    assert first["album"] == "叶惠美"
    assert first["durationSec"] == 0  # catalogue omits duration; resolve fills it in
    assert first["qualityHint"] == "FLAC"
    assert first["coverUrl"].startswith("https://d.musicapp.migu.cn/")
    assert _raw(first)["copyrightId"] == "60054701923"


def test_migu_catalogue_rejects_malformed_response(monkeypatch):
    install_http_fakes(monkeypatch, json_map={"search_all.do": {"songResultData": {}}})
    with pytest.raises(SourceError):
        migu.CLIENT.search("晴天", 3)


def test_qq_catalogue_parses_musicu_module(monkeypatch):
    install_http_fakes(
        monkeypatch,
        json_map={
            "musicu.fcg": load_fixture("qq_search.json"),
            "smartbox_new": load_fixture("qq_smartbox.json"),
        },
    )
    hits = qq.CLIENT.search("晴天 周杰伦", 5)
    assert len(hits) == 2
    first = hits[0]
    assert first["sourceId"] == "0039MnYb0qxYhV"
    assert first["title"] == "晴天"  # <em> highlight stripped
    assert first["artist"] == "周杰伦"
    assert first["album"] == "叶惠美"
    assert first["durationSec"] == 269
    assert first["year"] == "2003"
    assert first["qualityHint"] == "FLAC"
    assert first["coverUrl"] == "https://y.gtimg.cn/music/photo_new/T002R800x800M000000MkMni19ClKG.jpg"
    assert _raw(first)["file"]["size_flac"] == 55397039


def test_qq_catalogue_falls_back_to_smartbox(monkeypatch):
    """The mobile search module sometimes answers "login required" (code 2001)."""
    install_http_fakes(
        monkeypatch,
        json_map={
            "musicu.fcg": {"music.search.SearchCgiService": {"code": 2001, "data": {"body": {}}}},
            "smartbox_new": load_fixture("qq_smartbox.json"),
        },
    )
    hits = qq.CLIENT.search("晴天 周杰伦", 5)
    assert len(hits) == 1
    assert hits[0]["sourceId"] == "0039MnYb0qxYhV"
    assert hits[0]["title"] == "晴天"
    assert hits[0]["artist"] == "周杰伦"
    assert hits[0]["durationSec"] == 0
