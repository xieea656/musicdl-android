"""Unit tests for the audio probing / quality policy layer."""

import pytest

from conftest import FakeResponse, FakeSession, fake_probe_result, make_probe

from musicdl_core import audio, http


def flac_sample(sample_rate=44100, channels=2, bits=16, total_samples=441000):
    """Build a minimal ``fLaC`` + STREAMINFO header for sniffing tests."""
    streaminfo = bytearray(34)
    packed = (sample_rate << 44) | (channels << 41) | ((bits - 1) << 36) | total_samples
    streaminfo[10:18] = packed.to_bytes(8, "big")
    return b"fLaC" + bytes([0x80, 0x00, 0x00, 0x22]) + bytes(streaminfo)


MP3_SAMPLE = b"ID3\x03\x00\x00\x00\x00\x00\x00" + b"\xff\xfb\x90\x00" + b"\x00" * 32


@pytest.mark.parametrize(
    ("raw", "expected"),
    [
        ("FLAC", "flac"),
        ("x-flac", "flac"),
        ("mpeg", "mp3"),
        ("MP4", "m4a"),
        ("oga", "ogg"),
        (".WAV", "wav"),
        ("", ""),
    ],
)
def test_normalize_ext(raw, expected):
    assert audio.normalize_ext(raw) == expected


def test_ext_from_url_strips_query():
    assert audio.ext_from_url("http://cdn.example.com/a/b/song.flac?token=1&x=2") == "flac"
    assert audio.ext_from_url("http://cdn.example.com/song.mp3") == "mp3"
    assert audio.ext_from_url("http://cdn.example.com/stream") == ""
    assert audio.ext_from_url("http://cdn.example.com/file.rar") == ""


@pytest.mark.parametrize(
    ("mime", "expected"),
    [
        ("audio/x-flac", "flac"),
        ("audio/mpeg", "mp3"),
        ("audio/mp4", "m4a"),
        ("application/octet-stream", ""),
        ("audio/x-ogg", "ogg"),
    ],
)
def test_ext_from_mime(mime, expected):
    assert audio.ext_from_mime(mime) == expected


@pytest.mark.parametrize(
    ("sample", "expected"),
    [
        (b"fLaC\x00\x00\x00\x22", "flac"),
        (b"ID3\x03\x00", "mp3"),
        (b"OggS\x00\x02", "ogg"),
        (b"RIFF\x00\x00\x00\x00WAVE", "wav"),
        (b"\x00\x00\x00\x20ftypM4A ", "m4a"),
        (b"MAC \x00\x00", "ape"),
        (b"wvpk\x00\x00", "wv"),
        (b"\xff\xfb\x90\x00", "mp3"),
        (b"", ""),
    ],
)
def test_sniff_ext(sample, expected):
    assert audio.sniff_ext(sample) == expected


def test_parse_flac_streaminfo_reads_sample_rate_and_depth():
    sample_rate, bit_depth = audio.parse_flac_streaminfo(flac_sample(48000, 2, 24, 480000))
    assert sample_rate == 48000
    assert bit_depth == 24


def test_parse_flac_streaminfo_ignores_non_flac():
    assert audio.parse_flac_streaminfo(b"ID3\x03\x00") == (0, 0)


def test_parse_mp3_frame_reads_bitrate_and_sample_rate():
    bitrate, sample_rate = audio.parse_mp3_frame(MP3_SAMPLE)
    assert bitrate == 128
    assert sample_rate == 44100


def test_probe_audio_flac_uses_range_headers(monkeypatch):
    url = "http://kw-er.example.com/F000000bYDlc2XxKLs.flac"
    response = FakeResponse(
        content=flac_sample(),
        headers={"Content-Type": "audio/x-flac", "Content-Range": "bytes 0-65535/55397039"},
        url=url,
    )
    monkeypatch.setattr(http, "session", lambda: FakeSession(response))
    result = audio.probe_audio(url, duration_sec=269)
    assert result["ok"] is True
    assert result["ext"] == "flac"
    assert result["sizeBytes"] == 55397039
    assert result["sampleRateHz"] == 44100
    assert result["bitDepth"] == 16
    assert result["finalUrl"].endswith(".flac")


def test_probe_audio_mp3_without_content_range(monkeypatch):
    response = FakeResponse(
        content=MP3_SAMPLE,
        headers={"Content-Type": "audio/mpeg", "Content-Length": "4317292"},
    )
    monkeypatch.setattr(http, "session", lambda: FakeSession(response))
    result = audio.probe_audio("http://fspc.example.com/song.mp3", duration_sec=269)
    assert result["ok"] is True
    assert result["ext"] == "mp3"
    assert result["sizeBytes"] == 4317292
    assert result["bitrateKbps"] == 128


def test_probe_audio_sniffs_when_url_has_no_extension(monkeypatch):
    response = FakeResponse(content=flac_sample(), headers={"Content-Type": "application/octet-stream", "Content-Length": "55397039"})
    monkeypatch.setattr(http, "session", lambda: FakeSession(response))
    result = audio.probe_audio("http://cdn.example.com/download?id=1")
    assert result["ok"] is True
    assert result["ext"] == "flac"


def test_probe_audio_rejects_http_error(monkeypatch):
    response = FakeResponse(text="not found", status_code=404, headers={"Content-Type": "text/html"})
    monkeypatch.setattr(http, "session", lambda: FakeSession(response))
    result = audio.probe_audio("http://cdn.example.com/missing.flac")
    assert result["ok"] is False


def test_probe_audio_rejects_non_audio(monkeypatch):
    response = FakeResponse(content=b'<html><body>error</body></html>', headers={"Content-Type": "text/html", "Content-Length": "30"})
    monkeypatch.setattr(http, "session", lambda: FakeSession(response))
    result = audio.probe_audio("http://cdn.example.com/page")
    assert result["ok"] is False


@pytest.mark.parametrize(
    ("ext", "bitrate", "rank"),
    [
        ("flac", 900, audio.RANK_LOSSLESS),
        ("ape", 800, audio.RANK_LOSSLESS),
        ("wav", 1411, audio.RANK_LOSSLESS),
        ("mp3", 320, audio.RANK_HIGH),
        ("m4a", 256, audio.RANK_HIGH),
        ("mp3", 128, audio.RANK_STANDARD),
        ("aac", 64, audio.RANK_STANDARD),
    ],
)
def test_quality_rank(ext, bitrate, rank):
    assert audio.quality_rank(ext, bitrate) == rank


def test_quality_rank_uses_codec_for_m4a():
    assert audio.quality_rank("m4a", 900, codec="alac") == audio.RANK_LOSSLESS
    assert audio.quality_rank("m4a", 320, codec="aac") == audio.RANK_HIGH


@pytest.mark.parametrize(
    ("ext", "bitrate", "label"),
    [
        ("flac", 1647, "FLAC 无损"),
        ("mp3", 320, "MP3 320k"),
        ("mp3", 128, "MP3 128k"),
        ("m4a", 256, "M4A 256k"),
        ("ogg", 192, "OGG 192k"),
    ],
)
def test_quality_label(ext, bitrate, label):
    assert audio.quality_label(ext, bitrate) == label


def test_target_rank_follows_preference():
    assert audio.target_rank(True) == audio.RANK_LOSSLESS
    assert audio.target_rank(False) == audio.RANK_HIGH


def test_make_probe_helper_matches_fragments():
    probe = make_probe({"flac": {"ext": "flac", "size_bytes": 10}}, default={"ext": "mp3"})
    assert probe("http://x/song.flac")["ext"] == "flac"
    assert probe("http://x/song.bin")["ext"] == "mp3"


def test_fake_probe_result_can_mark_failure():
    assert fake_probe_result(ok=False)["ok"] is False
