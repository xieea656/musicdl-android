"""Tagger round-trip tests on tiny generated audio fixtures.

The fixtures in ``fixtures/audio`` are 1 second of silence encoded by ffmpeg
when the suite was recorded (they are committed, so CI needs no encoder).  The
tests assert that metadata/cover/lyrics are embedded **without re-encoding**:
the decoded audio length and bitrate must be identical before and after
tagging, and the file must still be readable by mutagen.
"""

import shutil

import pytest
from mutagen import File as MutagenFile
from mutagen.flac import FLAC
from mutagen.id3 import ID3
from mutagen.mp4 import MP4

from conftest import FIXTURES

from musicdl_core.tagger import tag_audio

AUDIO_DIR = FIXTURES / "audio"
COVER = AUDIO_DIR / "cover.jpg"
EXTS = ("mp3", "flac", "m4a", "ogg", "wav")

LYRICS = "[00:00.00]晴天\n[00:02.00]故事的小黄花\n"

EXPECTED_FIELDS = {
    "title",
    "artist",
    "album",
    "albumArtist",
    "trackNumber",
    "year",
    "comment",
    "lyrics",
    "cover",
    "source",
}


def _payload(path, **overrides):
    payload = {
        "path": str(path),
        "title": "晴天",
        "artist": "周杰伦",
        "album": "叶惠美",
        "albumArtist": "周杰伦",
        "trackNumber": "3",
        "year": "2003",
        "source": "kuwo",
        "comment": "MusicDL",
        "coverPath": str(COVER),
        "lyrics": LYRICS,
    }
    payload.update(overrides)
    return payload


def _copy_sample(ext, tmp_path):
    target = tmp_path / "song.{}".format(ext)
    shutil.copy(AUDIO_DIR / "sample.{}".format(ext), target)
    return target


def _audio_info(path):
    audio = MutagenFile(path)
    assert audio is not None, "tagged file is no longer readable"
    return audio.info


@pytest.mark.parametrize("ext", EXTS)
def test_tag_audio_round_trip(ext, tmp_path):
    path = _copy_sample(ext, tmp_path)
    before = _audio_info(path)
    response = tag_audio(_payload(path))
    assert response["ok"] is True, response["message"]
    assert response["ext"] == ext
    assert set(response["embedded"]) == EXPECTED_FIELDS
    assert "已写入 10 项标签" in response["message"]

    after = _audio_info(path)
    # Tagging must never re-encode: duration and bitrate stay identical.
    assert after.length == pytest.approx(before.length, abs=1e-6)
    assert after.bitrate == pytest.approx(before.bitrate, rel=1e-6)


def test_mp3_tag_frames_contain_cover_and_lyrics(tmp_path):
    path = _copy_sample("mp3", tmp_path)
    tag_audio(_payload(path))
    tags = ID3(path)
    assert len(tags.getall("USLT")) == 1
    assert len(tags.getall("APIC")) == 1
    assert tags.getall("TIT2")[0].text[0] == "晴天"
    assert tags.getall("TPE1")[0].text[0] == "周杰伦"
    assert tags.getall("USLT")[0].text.strip() == LYRICS.strip()
    with open(COVER, "rb") as handle:
        cover_bytes = handle.read()
    assert tags.getall("APIC")[0].data == cover_bytes


def test_mp3_retagging_does_not_duplicate_frames(tmp_path):
    """Regression: suffixed keys (USLT::chi, APIC:Cover) must be replaced."""
    path = _copy_sample("mp3", tmp_path)
    first = tag_audio(_payload(path))
    second = tag_audio(_payload(path, title="晴天 (Live)"))
    assert first["ok"] and second["ok"]
    assert set(second["embedded"]) == EXPECTED_FIELDS
    tags = ID3(path)
    assert len(tags.getall("USLT")) == 1
    assert len(tags.getall("APIC")) == 1
    assert len(tags.getall("COMM")) == 1
    assert tags.getall("TIT2")[0].text[0] == "晴天 (Live)"
    # Suffixed keys are expected, exact duplicates are not.
    assert sorted(key for key in tags.keys() if key.startswith("USLT")) == ["USLT::chi"]
    assert sorted(key for key in tags.keys() if key.startswith("APIC")) == ["APIC:Cover"]


def test_flac_picture_and_vorbis_comments(tmp_path):
    path = _copy_sample("flac", tmp_path)
    tag_audio(_payload(path))
    audio = FLAC(path)
    assert audio["title"] == ["晴天"]
    assert audio["lyrics"][0].strip() == LYRICS.strip()
    assert len(audio.pictures) == 1
    assert audio.pictures[0].mime == "image/jpeg"


def test_m4a_atoms(tmp_path):
    path = _copy_sample("m4a", tmp_path)
    tag_audio(_payload(path))
    audio = MP4(path)
    assert audio["\xa9nam"] == ["晴天"]
    assert audio["\xa9ART"] == ["周杰伦"]
    assert audio["\xa9lyr"][0].strip() == LYRICS.strip()
    assert len(audio["covr"]) == 1
    assert tuple(audio["trkn"][0])[:2] == (3, 0)


def test_ogg_vorbis_metadata_block_picture(tmp_path):
    path = _copy_sample("ogg", tmp_path)
    tag_audio(_payload(path))
    audio = MutagenFile(path)
    assert audio["title"] == ["晴天"]
    assert audio["lyrics"][0].strip() == LYRICS.strip()
    assert "metadata_block_picture" in audio


def test_wav_id3_chunk(tmp_path):
    path = _copy_sample("wav", tmp_path)
    tag_audio(_payload(path))
    audio = MutagenFile(path)
    assert audio.tags is not None
    assert audio.tags.getall("TIT2")[0].text[0] == "晴天"


def test_missing_cover_file_is_skipped(tmp_path):
    path = _copy_sample("mp3", tmp_path)
    response = tag_audio(_payload(path, coverPath=str(tmp_path / "missing.jpg")))
    assert response["ok"] is True
    assert "cover" not in response["embedded"]
    assert len(response["embedded"]) == 9


def test_missing_audio_file_reports_failure(tmp_path):
    response = tag_audio(_payload(tmp_path / "nope.mp3"))
    assert response["ok"] is False
    assert "不存在" in response["message"]


def test_unsupported_container_reports_failure(tmp_path):
    path = tmp_path / "song.ape"
    path.write_bytes(b"MAC \x00\x00\x00\x00")
    response = tag_audio(_payload(path))
    assert response["ok"] is False
    assert "不支持" in response["message"]


def test_tag_audio_tolerates_empty_payload():
    response = tag_audio({})
    assert response["ok"] is False
    assert response["embedded"] == []
