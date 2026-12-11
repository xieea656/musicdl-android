"""Mutagen-based tag writer for the downloaded files.

Written for MusicDL Android (new code, not copied from upstream musicdl; it
replaces the upstream ``SongInfoUtils.supplsonginfothensavelyricsthenwritetags``
flow, which depended on the CLI downloader).  Uses only ``mutagen`` from the
pinned runtime dependencies; the audio stream is never touched or re-encoded.

Supported containers:

* MP3          ID3v2.3 (TIT2/TPE1/TALB/TPE2/TRCK/TDRC/COMM/USLT/APIC/TXXX)
* FLAC         Vorbis comments + PICTURE block + LYRICS
* M4A/MP4      ©nam/©ART/©alb/aART/trkn/©day/©cmt/covr/©lyr
* OGG/Opus     Vorbis/Opus comments + METADATA_BLOCK_PICTURE
* WAV/AIFF     ID3 chunks (same frames as MP3)

The function returns the list of fields that were verified by re-opening the
file after saving, so the Kotlin layer can log exactly what was embedded.

License note: this file is part of MusicDL Android (PolyForm Noncommercial
License 1.0.0, see NOTICE.md); mutagen itself is GPL-2.0, used as a library.
"""

from __future__ import annotations

import base64
import os

COVER_MAX_BYTES = 8 * 1024 * 1024

_IMAGE_MIME = {
    "jpg": "image/jpeg",
    "jpeg": "image/jpeg",
    "png": "image/png",
    "webp": "image/webp",
    "bmp": "image/bmp",
    "gif": "image/gif",
}


def _ext_of(path: str) -> str:
    return os.path.splitext(str(path or ""))[1].lstrip(".").lower()


def _sniff_image_mime(data: bytes, fallback: str = "image/jpeg") -> str:
    if not data:
        return fallback
    if data[:3] == b"\xff\xd8\xff":
        return "image/jpeg"
    if data[:8] == b"\x89PNG\r\n\x1a\n":
        return "image/png"
    if data[:4] == b"RIFF" and data[8:12] == b"WEBP":
        return "image/webp"
    if data[:3] == b"GIF":
        return "image/gif"
    if data[:2] == b"BM":
        return "image/bmp"
    return fallback


def _read_cover(path) -> tuple:
    """Return ``(bytes, mime)`` for a local cover path; ``(b"", "")`` when none."""
    if not path:
        return b"", ""
    path = str(path)
    if not os.path.isfile(path):
        raise FileNotFoundError(path)
    size = os.path.getsize(path)
    if size <= 0 or size > COVER_MAX_BYTES:
        return b"", ""
    with open(path, "rb") as handle:
        data = handle.read()
    fallback = _IMAGE_MIME.get(_ext_of(path), "image/jpeg")
    return data, _sniff_image_mime(data, fallback)


def _clean(value) -> str:
    return str(value).strip() if value is not None else ""


def _collect(payload: dict) -> dict:
    """Normalise the bridge payload into the fields we write."""
    track_number = _clean(payload.get("trackNumber"))
    if track_number:
        # Accept "3", "03" or "3/12"; ID3/M4A store the number only.
        track_number = track_number.split("/", 1)[0].strip()
    fields = {
        "title": _clean(payload.get("title")),
        "artist": _clean(payload.get("artist")),
        "album": _clean(payload.get("album")),
        "albumArtist": _clean(payload.get("albumArtist")),
        "trackNumber": track_number,
        "year": _clean(payload.get("year")),
        "comment": _clean(payload.get("comment")),
        "lyrics": _clean(payload.get("lyrics")),
        "source": _clean(payload.get("source")),
    }
    return fields


def _apply_id3(tags, fields: dict, cover_data: bytes, cover_mime: str) -> list:
    from mutagen.id3 import APIC, COMM, TALB, TDRC, TIT2, TPE1, TPE2, TRCK, TXXX, USLT

    embedded = []

    def put(frame_id, frame):
        # Description/lang suffixes make the real ID3 key e.g. "USLT::chi" or
        # "APIC:Cover"; delete every matching prefixed frame so re-tagging
        # never accumulates duplicates.
        for key in [key for key in tags.keys() if key == frame_id or key.startswith(frame_id + ":")]:
            del tags[key]
        tags.add(frame)
        embedded.append(frame_id)

    if fields["title"]:
        put("TIT2", TIT2(encoding=3, text=fields["title"]))
    if fields["artist"]:
        put("TPE1", TPE1(encoding=3, text=fields["artist"]))
    if fields["album"]:
        put("TALB", TALB(encoding=3, text=fields["album"]))
    if fields["albumArtist"]:
        put("TPE2", TPE2(encoding=3, text=fields["albumArtist"]))
    if fields["trackNumber"]:
        put("TRCK", TRCK(encoding=3, text=fields["trackNumber"]))
    if fields["year"]:
        put("TDRC", TDRC(encoding=3, text=fields["year"]))
    if fields["comment"]:
        put("COMM", COMM(encoding=3, lang="chi", desc="", text=fields["comment"]))
    if fields["lyrics"]:
        put("USLT", USLT(encoding=3, lang="chi", desc="", text=fields["lyrics"]))
    if cover_data:
        put(
            "APIC",
            APIC(encoding=3, mime=cover_mime, type=3, desc="Cover", data=cover_data),
        )
    if fields["source"]:
        put(
            "TXXX:MusicDL-Source",
            TXXX(encoding=3, desc="MusicDL-Source", text=fields["source"]),
        )
    return embedded


def _tag_mp3(path: str, fields: dict, cover_data: bytes, cover_mime: str) -> list:
    from mutagen.id3 import ID3, ID3NoHeaderError

    try:
        tags = ID3(path)
    except ID3NoHeaderError:
        tags = ID3()
    embedded = _apply_id3(tags, fields, cover_data, cover_mime)
    tags.save(path, v2_version=3)
    return embedded


def _tag_id3_container(path: str, fields: dict, cover_data: bytes, cover_mime: str, kind: str) -> list:
    """WAV/AIFF keep their metadata in an embedded ID3 chunk."""
    if kind == "wav":
        from mutagen.wave import WAVE

        audio = WAVE(path)
    else:
        from mutagen.aiff import AIFF

        audio = AIFF(path)
    if not audio.tags:
        audio.add_tags()
    tags = audio.tags
    embedded = _apply_id3(tags, fields, cover_data, cover_mime)
    audio.save()
    return embedded


def _tag_flac(path: str, fields: dict, cover_data: bytes, cover_mime: str) -> list:
    from mutagen.flac import FLAC, Picture

    audio = FLAC(path)
    embedded = []

    def put(key, value):
        if not value:
            return
        audio[key] = [value]
        embedded.append(key)

    put("TITLE", fields["title"])
    put("ARTIST", fields["artist"])
    put("ALBUM", fields["album"])
    put("ALBUMARTIST", fields["albumArtist"])
    put("TRACKNUMBER", fields["trackNumber"])
    put("DATE", fields["year"])
    put("COMMENT", fields["comment"])
    put("LYRICS", fields["lyrics"])
    if fields["source"]:
        audio["MusicDL-Source"] = [fields["source"]]
        embedded.append("MusicDL-Source")
    if cover_data:
        picture = Picture()
        picture.type = 3
        picture.mime = cover_mime
        picture.desc = "Cover"
        picture.data = cover_data
        audio.clear_pictures()
        audio.add_picture(picture)
        embedded.append("PICTURE")
    audio.save()
    return embedded


def _tag_mp4(path: str, fields: dict, cover_data: bytes, cover_mime: str) -> list:
    from mutagen.mp4 import MP4, MP4Cover

    audio = MP4(path)
    embedded = []

    def put(key, value):
        if not value:
            return
        audio[key] = [value]
        embedded.append(key)

    put("\xa9nam", fields["title"])
    put("\xa9ART", fields["artist"])
    put("\xa9alb", fields["album"])
    put("aART", fields["albumArtist"])
    put("\xa9day", fields["year"])
    put("\xa9cmt", fields["comment"])
    put("\xa9lyr", fields["lyrics"])
    if fields["trackNumber"]:
        try:
            number = int(fields["trackNumber"])
        except ValueError:
            number = 0
        if number:
            audio["trkn"] = [(number, 0)]
            embedded.append("trkn")
    if fields["source"]:
        # Freeform MP4 atoms must store UTF-8 bytes, not str.
        audio["----:top.xieea.musicdl:source"] = [fields["source"].encode("utf-8")]
        embedded.append("MusicDL-Source")
    if cover_data:
        image_format = MP4Cover.FORMAT_PNG if cover_mime == "image/png" else MP4Cover.FORMAT_JPEG
        audio["covr"] = [MP4Cover(cover_data, imageformat=image_format)]
        embedded.append("covr")
    audio.save()
    return embedded


def _tag_vorbis(path: str, fields: dict, cover_data: bytes, cover_mime: str, kind: str) -> list:
    from mutagen.flac import Picture

    if kind == "opus":
        from mutagen.oggopus import OggOpus

        audio = OggOpus(path)
    else:
        from mutagen.oggvorbis import OggVorbis

        audio = OggVorbis(path)
    embedded = []

    def put(key, value):
        if not value:
            return
        audio[key] = [value]
        embedded.append(key)

    put("TITLE", fields["title"])
    put("ARTIST", fields["artist"])
    put("ALBUM", fields["album"])
    put("ALBUMARTIST", fields["albumArtist"])
    put("TRACKNUMBER", fields["trackNumber"])
    put("DATE", fields["year"])
    put("COMMENT", fields["comment"])
    put("LYRICS", fields["lyrics"])
    if fields["source"]:
        audio["MusicDL-Source"] = [fields["source"]]
        embedded.append("MusicDL-Source")
    if cover_data:
        picture = Picture()
        picture.type = 3
        picture.mime = cover_mime
        picture.desc = "Cover"
        picture.data = cover_data
        audio["METADATA_BLOCK_PICTURE"] = [base64.b64encode(picture.write()).decode("ascii")]
        embedded.append("METADATA_BLOCK_PICTURE")
    audio.save()
    return embedded


def _verify(path: str, ext: str) -> list:
    """Re-open the file and report which tag families are present."""
    from mutagen import File as MutagenFile

    try:
        audio = MutagenFile(path)
    except Exception:
        return []
    if audio is None or audio.tags is None:
        return []
    tags = audio.tags
    present = []

    def has_id3(frame_id):
        # Exact keys for TIT2/TPE1/...; prefix match for frames whose key
        # carries a description/language suffix (USLT::chi, APIC:Cover, ...).
        for key in tags.keys():
            if key == frame_id or key.startswith(frame_id + ":"):
                return bool(tags[key])
        return False

    if ext in ("mp3", "wav", "wave", "aiff", "aif"):
        checks = {
            "title": "TIT2",
            "artist": "TPE1",
            "album": "TALB",
            "albumArtist": "TPE2",
            "trackNumber": "TRCK",
            "year": "TDRC",
            "comment": "COMM",
            "lyrics": "USLT",
            "cover": "APIC",
            "source": "TXXX:MusicDL-Source",
        }
        for field, frame_id in checks.items():
            if has_id3(frame_id):
                present.append(field)
        return present

    keyed = {}
    if ext == "flac":
        keyed = {
            "title": "title",
            "artist": "artist",
            "album": "album",
            "albumArtist": "albumartist",
            "trackNumber": "tracknumber",
            "year": "date",
            "comment": "comment",
            "lyrics": "lyrics",
            "source": "musicdl-source",
        }
    elif ext in ("m4a", "mp4", "m4b"):
        keyed = {
            "title": "\xa9nam",
            "artist": "\xa9ART",
            "album": "\xa9alb",
            "albumArtist": "aART",
            "year": "\xa9day",
            "comment": "\xa9cmt",
            "lyrics": "\xa9lyr",
            "trackNumber": "trkn",
            "source": "----:top.xieea.musicdl:source",
        }
    elif ext in ("ogg", "oga", "opus"):
        keyed = {
            "title": "title",
            "artist": "artist",
            "album": "album",
            "albumArtist": "albumartist",
            "trackNumber": "tracknumber",
            "year": "date",
            "comment": "comment",
            "lyrics": "lyrics",
            "source": "musicdl-source",
        }
    for field, key in keyed.items():
        try:
            if tags.get(key):
                present.append(field)
        except Exception:
            continue
    if ext == "flac":
        try:
            if getattr(audio, "pictures", None):
                present.append("cover")
        except Exception:
            pass
    elif ext in ("m4a", "mp4", "m4b"):
        try:
            if tags.get("covr"):
                present.append("cover")
        except Exception:
            pass
    elif ext in ("ogg", "oga", "opus"):
        if tags.get("metadata_block_picture"):
            present.append("cover")
    return present


def tag_audio(payload) -> dict:
    """Bridge entrypoint: embed tags/cover/lyrics without re-encoding audio."""
    payload = payload if isinstance(payload, dict) else {}
    response = {"ok": False, "message": "", "ext": "", "embedded": []}
    path = str(payload.get("path") or "")
    ext = _ext_of(path)
    response["ext"] = ext
    if not path or not os.path.isfile(path):
        response["message"] = "音频文件不存在"
        return response
    if not os.access(path, os.R_OK | os.W_OK):
        response["message"] = "音频文件不可读写"
        return response

    fields = _collect(payload)
    try:
        cover_data, cover_mime = _read_cover(payload.get("coverPath"))
    except Exception:
        cover_data, cover_mime = b"", ""

    try:
        if ext == "mp3":
            _tag_mp3(path, fields, cover_data, cover_mime)
        elif ext == "flac":
            _tag_flac(path, fields, cover_data, cover_mime)
        elif ext in ("m4a", "mp4", "m4b"):
            _tag_mp4(path, fields, cover_data, cover_mime)
        elif ext in ("ogg", "oga"):
            _tag_vorbis(path, fields, cover_data, cover_mime, "vorbis")
        elif ext == "opus":
            _tag_vorbis(path, fields, cover_data, cover_mime, "opus")
        elif ext in ("wav", "wave"):
            _tag_id3_container(path, fields, cover_data, cover_mime, "wav")
        elif ext in ("aiff", "aif"):
            _tag_id3_container(path, fields, cover_data, cover_mime, "aiff")
        else:
            response["message"] = f"暂不支持写入 {ext or '未知'} 格式的标签"
            return response
    except Exception as exc:
        response["message"] = f"写入标签失败: {type(exc).__name__}: {exc}"
        return response

    embedded = _verify(path, ext)
    response["ok"] = True
    response["embedded"] = embedded
    response["message"] = f"已写入 {len(embedded)} 项标签"
    return response
