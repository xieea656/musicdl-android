"""Resolve tests: one selected catalogue record -> concrete download URL.

All HTTP is mocked; ``audio.probe_audio`` is replaced with a fake that infers
the candidate's quality from the URL (or from an explicit fragment map), so the
quality-policy ladder is exercised without touching the network.
"""

import pytest

from conftest import (
    FakeResponse,
    install_http_fakes,
    load_fixture,
    load_fixture_bytes,
    load_fixture_text,
    make_probe,
    url_quality_probe,
)

from musicdl_core import audio
from musicdl_core.sources import kugou, kuwo, migu, netease, qianqian, qq
from musicdl_core.sources.base import SourceError
from musicdl_core.sources.migu import _decrypt_response


KUWO_RECORD = {
    "MUSICRID": "MUSIC_228908",
    "SONGNAME": "晴天",
    "ARTIST": "周杰伦",
    "ALBUM": "叶惠美",
    "DURATION": "269",
    "hts_MVPIC": "https://img3.kuwo.cn/wmvpic/324/s4s75/52/1458871193.jpg",
}
KUGOU_RECORD = {
    "FileHash": "A925B6F4818F1F73FFD6B7E146010046",
    "SongName": "晴天 (Live)",
    "SingerName": "周杰伦",
    "AlbumName": "",
    "Duration": 134,
}
NETEASE_RECORD = {
    "id": 2668397359,
    "name": "晴天 (原唱 周杰伦)",
    "ar": [{"name": "RyaVocal"}],
    "al": {"name": "晴天", "picUrl": "http://p2.music.126.net/x.jpg"},
    "dt": 270738,
}
QIANQIAN_RECORD = {
    "TSID": "T10065639572",
    "title": "笑眼晴天",
    "artist": [{"name": "老康"}],
    "albumTitle": "笑眼晴天",
    "duration": 164,
    "pic": "https://img01.dmhmusic.com/x.jpg",
}
MIGU_RECORD = load_fixture("migu_search.json")["songResultData"]["result"][0]
QQ_RECORD = {"mid": "0039MnYb0qxYhV", "title": "晴天", "singer": [{"name": "周杰伦"}], "album": {"name": "叶惠美", "mid": "000MkMni19ClKG"}, "interval": 269}


def test_kuwo_resolve_returns_flac(monkeypatch):
    install_http_fakes(monkeypatch, text_map={"mobi.kuwo.cn": load_fixture_text("kuwo_mobi_flac.txt")})
    monkeypatch.setattr(
        audio,
        "probe_audio",
        make_probe({"kw-er.kuwo.cn": {"ext": "flac", "size_bytes": 55397039, "bitrate": 1647, "sample_rate": 44100, "bit_depth": 24}}),
    )
    result = kuwo.CLIENT.resolve(dict(KUWO_RECORD), prefer_lossless=True)
    assert result["ext"] == "flac"
    assert result["qualityLabel"] == "FLAC 无损"
    assert result["validated"] is True
    assert result["fileSizeBytes"] == 55397039
    assert result["bitrateKbps"] == 1647
    assert result["sampleRateHz"] == 44100
    assert result["bitDepth"] == 24
    assert ".flac" in result["downloadUrl"]
    assert result["headers"]["userAgent"]
    assert result["coverUrl"].startswith("https://img3.kuwo.cn/")
    assert result["durationSec"] == 269


def test_kuwo_resolve_unavailable_raises(monkeypatch):
    install_http_fakes(
        monkeypatch,
        text_map={"mobi.kuwo.cn": "format=flac\r\nurl=\r\n"},
        json_map={"haitangw": {}},
    )
    with pytest.raises(SourceError):
        kuwo.CLIENT.resolve(dict(KUWO_RECORD), prefer_lossless=True)


def test_kuwo_resolve_requires_id():
    with pytest.raises(SourceError):
        kuwo.CLIENT.resolve({"SONGNAME": "晴天"}, prefer_lossless=True)


def test_kugou_resolve_free_track_tracker(monkeypatch):
    install_http_fakes(monkeypatch, json_map={"trackercdn.kugou.com": load_fixture("kugou_tracker.json")})
    monkeypatch.setattr(
        audio,
        "probe_audio",
        make_probe({"fspc.kugou.com": {"ext": "mp3", "size_bytes": 2145846, "bitrate": 128, "sample_rate": 44100}}),
    )
    result = kugou.CLIENT.resolve(dict(KUGOU_RECORD), prefer_lossless=True)
    assert result["ext"] == "mp3"
    assert result["qualityLabel"] == "MP3 128k"
    assert result["fileSizeBytes"] == 2145846
    assert result["validated"] is True


def test_kugou_resolve_vip_track_raises(monkeypatch):
    install_http_fakes(
        monkeypatch,
        json_map={
            "trackercdn.kugou.com": {"status": 2},
            "getSongInfo.php": {"url": ""},
        },
    )
    with pytest.raises(SourceError):
        kugou.CLIENT.resolve(
            {
                "FileHash": "B3A52A7A958BF0AED0EBFBA2E9A818B7",
                "SQFileHash": "0A69169202DE95AAF24A9944CCF0730D",
                "HQFileHash": "1B56126A8A03924F1DD066259C095CBC",
                "SongName": "晴天",
                "Duration": 269,
            },
            prefer_lossless=True,
        )


def test_netease_resolve_prefers_lossless_mirror(monkeypatch):
    install_http_fakes(
        monkeypatch,
        text_map={"api.byfuns.top": load_fixture_text("netease_byfuns.txt")},
        json_map={"api/song/enhance/player/url": load_fixture("netease_player.json")},
    )
    monkeypatch.setattr(
        audio,
        "probe_audio",
        make_probe(
            {
                "music.126.net": {"ext": "flac", "size_bytes": 21882106, "bitrate": 648, "sample_rate": 48000, "bit_depth": 16},
            }
        ),
    )
    result = netease.CLIENT.resolve(dict(NETEASE_RECORD), prefer_lossless=True)
    assert result["ext"] == "flac"
    assert result["qualityLabel"] == "FLAC 无损"
    assert ".flac" in result["downloadUrl"]
    assert result["validated"] is True


def test_netease_resolve_falls_back_to_official_320(monkeypatch):
    install_http_fakes(
        monkeypatch,
        text_map={"api.byfuns.top": ConnectionError("mirror down")},
        json_map={"api/song/enhance/player/url": load_fixture("netease_player.json")},
    )
    monkeypatch.setattr(
        audio,
        "probe_audio",
        make_probe({"music.126.net": {"ext": "mp3", "size_bytes": 10831725, "bitrate": 320, "sample_rate": 44100}}),
    )
    result = netease.CLIENT.resolve(dict(NETEASE_RECORD), prefer_lossless=True)
    assert result["ext"] == "mp3"
    assert result["qualityLabel"] == "MP3 320k"
    assert result["bitrateKbps"] == 320


def test_netease_resolve_unavailable_raises(monkeypatch):
    install_http_fakes(
        monkeypatch,
        text_map={"api.byfuns.top": ConnectionError("mirror down")},
        json_map={"api/song/enhance/player/url": {"data": [{"url": ""}]}, "haitangw": {}},
    )
    with pytest.raises(SourceError):
        netease.CLIENT.resolve(dict(NETEASE_RECORD), prefer_lossless=True)


def test_qianqian_resolve_returns_flac(monkeypatch):
    install_http_fakes(monkeypatch, json_map={"v1/song/tracklink": load_fixture("qianqian_tracklink.json")})
    monkeypatch.setattr(
        audio,
        "probe_audio",
        make_probe({"dmhmusic.com": {"ext": "flac", "size_bytes": 19668593, "bitrate": 937, "sample_rate": 44100}}),
    )
    result = qianqian.CLIENT.resolve(dict(QIANQIAN_RECORD), prefer_lossless=True)
    assert result["ext"] == "flac"
    assert result["qualityLabel"] == "FLAC 无损"
    assert result["durationSec"] == 164
    assert ".flac" in result["downloadUrl"]


def test_qianqian_resolve_vip_only_raises(monkeypatch):
    install_http_fakes(monkeypatch, json_map={"v1/song/tracklink": {"state": False, "data": {}}})
    with pytest.raises(SourceError):
        qianqian.CLIENT.resolve(dict(QIANQIAN_RECORD), prefer_lossless=True)


def test_migu_listen_response_is_xor_decrypted():
    response = FakeResponse(
        content=load_fixture_bytes("migu_listen_encrypted.json"),
        headers={"signature": "1"},
    )
    data = _decrypt_response(response)
    expected = load_fixture("migu_listen_decrypted.json")
    assert data["code"] == expected["code"]
    assert expected["url"][:80] in data["data"]["url"]


def test_migu_resolve_rewrites_128_to_320(monkeypatch):
    install_http_fakes(
        monkeypatch,
        response_map={
            "listen-url": FakeResponse(
                content=load_fixture_bytes("migu_listen_encrypted.json"),
                headers={"signature": "1"},
            )
        },
    )
    monkeypatch.setattr(
        audio,
        "probe_audio",
        make_probe(
            {
                "MP3_320": {"ext": "mp3", "size_bytes": 10792962, "bitrate": 320, "sample_rate": 44100},
                "MP3_128": {"ext": "mp3", "size_bytes": 4317311, "bitrate": 128, "sample_rate": 44100},
            },
            default=None,
        ),
    )
    result = migu.CLIENT.resolve(dict(MIGU_RECORD), prefer_lossless=True)
    assert result["ext"] == "mp3"
    assert result["qualityLabel"] == "MP3 320k"
    assert result["bitrateKbps"] == 320
    assert result["durationSec"] == 270  # filled from the listen payload


def test_migu_resolve_returns_flac_when_available(monkeypatch):
    monkeypatch.setattr(
        migu.CLIENT,
        "_listen",
        lambda *args, **kwargs: ("https://freetyst.nf.migu.cn/public/x/SQ.flac?channelid=02", 270),
    )
    monkeypatch.setattr(
        audio,
        "probe_audio",
        make_probe({"SQ.flac": {"ext": "flac", "size_bytes": 31529675, "bitrate": 937, "sample_rate": 44100}}),
    )
    result = migu.CLIENT.resolve(dict(MIGU_RECORD), prefer_lossless=True)
    assert result["ext"] == "flac"
    assert result["qualityLabel"] == "FLAC 无损"


def test_qq_resolve_returns_lossless(monkeypatch):
    install_http_fakes(monkeypatch, json_map={"api.vkeys.cn": load_fixture("qq_vkeys.json")})
    monkeypatch.setattr(
        audio,
        "probe_audio",
        make_probe({"ws.stream.qqmusic.qq.com": {"ext": "flac", "size_bytes": 55397039, "bitrate": 1644, "sample_rate": 44100}}),
    )
    result = qq.CLIENT.resolve(dict(QQ_RECORD), prefer_lossless=True)
    assert result["ext"] == "flac"
    assert result["qualityLabel"] == "FLAC 无损"
    assert result["fileSizeBytes"] == 55397039
    assert result["coverUrl"].endswith("000MkMni19ClKG.jpg")


def test_qq_resolve_unavailable_raises(monkeypatch):
    install_http_fakes(monkeypatch, json_map={"api.vkeys.cn": {"code": 1, "message": "no such song"}})
    with pytest.raises(SourceError):
        qq.CLIENT.resolve(dict(QQ_RECORD), prefer_lossless=True)


def test_url_quality_probe_defaults_to_lossless_for_flac_url():
    probe = url_quality_probe("http://example.com/a/song.flac")
    assert probe["ext"] == "flac"
    assert probe["ok"] is True
