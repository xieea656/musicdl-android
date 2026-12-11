"""Audio link probing and quality policy helpers.

Written for MusicDL Android; the probing strategy is adapted and modified from
upstream musicdl ``musicdl/modules/utils/misc.py`` (``AudioLinkTester``) and
``musicdl/modules/utils/data.py`` (``SongInfo`` quality fields).

Upstream: https://github.com/CharlesPikachu/musicdl
Upstream license: PolyForm Noncommercial License 1.0.0 (see NOTICE.md).

The upstream tester shells out to ffprobe, filetype and puremagic.  The Android
engine must run with ``requests`` + ``mutagen`` only, so this module:

* performs a single ranged GET per URL (64 KiB max) to obtain the real
  Content-Length, Content-Type and the first bytes for sniffing;
* infers the audio extension from magic bytes, then URL suffix, then MIME type;
* parses FLAC STREAMINFO / MP3 frame headers for sample rate, bit depth and
  bitrate where possible, and otherwise estimates the bitrate from size and
  duration;
* ranks the result with the app's quality policy (lossless > 320k mp3 >
  standard) so a single resolve call can choose the best available candidate.

No audio is ever re-encoded here; this module only inspects bytes.
"""

from __future__ import annotations

import re
from urllib.parse import unquote, urlsplit

import requests

from . import http

# Extensions we are willing to download.  Deliberately conservative: only
# formats normal Android players can play and mutagen can tag.
AUDIO_EXTS = {
    "aac",
    "aiff",
    "aif",
    "alac",
    "ape",
    "dff",
    "dsf",
    "flac",
    "m4a",
    "mp3",
    "ogg",
    "opus",
    "wav",
    "wv",
}

LOSSLESS_EXTS = {"aiff", "aif", "alac", "ape", "dff", "dsf", "flac", "wav", "wv"}

# Codecs that are lossless even when wrapped in an m4a container.
LOSSLESS_CODECS = {"flac", "alac"}

EXT_ALIASES = {
    "mpeg": "mp3",
    "mpga": "mp3",
    "x-mp3": "mp3",
    "wave": "wav",
    "x-wav": "wav",
    "oga": "ogg",
    "x-ogg": "ogg",
    "x-flac": "flac",
    "x-aac": "aac",
    "mp4": "m4a",
    "mp4a": "m4a",
    "x-m4a": "m4a",
    "x-m4p": "m4a",
    "3ga": "m4a",
}

MIME_TO_EXT = {
    "audio/mpeg": "mp3",
    "audio/mp3": "mp3",
    "audio/wav": "wav",
    "audio/wave": "wav",
    "audio/x-wav": "wav",
    "audio/flac": "flac",
    "audio/x-flac": "flac",
    "audio/aac": "aac",
    "audio/x-aac": "aac",
    "audio/ogg": "ogg",
    "audio/x-ogg": "ogg",
    "audio/opus": "opus",
    "audio/mp4": "m4a",
    "audio/x-m4a": "m4a",
    "audio/x-m4p": "m4a",
    "video/mp4": "m4a",
    "application/flac": "flac",
    "application/x-flac": "flac",
    "application/ogg": "ogg",
}

# Mate of (offset, bytes, extension) magic signatures.
_MAGIC = (
    (0, b"fLaC", "flac"),
    (0, b"ID3", "mp3"),
    (0, b"OggS", "ogg"),
    (0, b"RIFF", "wav"),
    (0, b"MAC ", "ape"),
    (0, b"wvpk", "wv"),
    (0, b"DSD ", "dsf"),
    (0, b"FORM", "aiff"),
    (4, b"ftyp", "m4a"),
)

_MPEG1_L3_BITRATES = (0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 0)
_MPEG2_L3_BITRATES = (0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160, 0)
_SAMPLE_RATES = {3: (44100, 48000, 32000), 2: (22050, 24000, 16000), 0: (11025, 12000, 8000)}

RANK_LOSSLESS = 3
RANK_HIGH = 2  # >= 256 kbps lossy (a good 320k mp3 / 256k m4a)
RANK_STANDARD = 1


def normalize_ext(ext) -> str:
    if not ext:
        return ""
    value = str(ext).strip().lower().lstrip(".")
    return EXT_ALIASES.get(value, value)


def is_audio_ext(ext) -> bool:
    return normalize_ext(ext) in AUDIO_EXTS


def ext_from_url(url: str) -> str:
    if not url:
        return ""
    try:
        name = unquote(urlsplit(url).path or "").rsplit("/", 1)[-1]
    except ValueError:
        return ""
    if "." not in name:
        return ""
    ext = normalize_ext(name.rsplit(".", 1)[-1])
    return ext if ext in AUDIO_EXTS else ""


def ext_from_mime(content_type: str) -> str:
    if not content_type:
        return ""
    return MIME_TO_EXT.get(content_type.split(";", 1)[0].strip().lower(), "")


def sniff_ext(sample: bytes) -> str:
    if not sample:
        return ""
    for offset, magic, ext in _MAGIC:
        if sample[offset : offset + len(magic)] == magic:
            return ext
    # Bare MP3 frame (no ID3 tag) or ADTS AAC: both start with 0xFFEx.
    if len(sample) >= 2 and sample[0] == 0xFF and (sample[1] & 0xE0) == 0xE0:
        # ADTS AAC rarely appears without an extension hint; MP3 is far more
        # common for CN platform links, and mutagen sniffs the real codec.
        return "mp3"
    return ""


def _header_size(response: requests.Response) -> int:
    content_range = response.headers.get("Content-Range") or ""
    if "/" in content_range:
        total = content_range.rsplit("/", 1)[-1].strip()
        if total.isdigit():
            return int(total)
    length = response.headers.get("Content-Length")
    if length and str(length).strip().isdigit():
        return int(length)
    return 0


def _read_some(response: requests.Response, limit: int = 65536) -> bytes:
    chunks = []
    total = 0
    try:
        for chunk in response.iter_content(4096):
            if not chunk:
                continue
            chunks.append(chunk)
            total += len(chunk)
            if total >= limit:
                break
    except Exception:
        pass
    return b"".join(chunks)[:limit]


def parse_flac_streaminfo(sample: bytes):
    """Return (sample_rate, bit_depth) from a FLAC STREAMINFO block."""
    if len(sample) < 42 or sample[:4] != b"fLaC":
        return 0, 0
    offset = 4
    while offset + 4 <= len(sample):
        header = sample[offset]
        block_type = header & 0x7F
        length = int.from_bytes(sample[offset + 1 : offset + 4], "big")
        if block_type == 0 and offset + 4 + 34 <= len(sample):
            data = sample[offset + 4 : offset + 4 + 34]
            bits = int.from_bytes(data[10:18], "big")
            sample_rate = bits >> 44
            bit_depth = (bits >> 36) & 0x1F
            return sample_rate, bit_depth + 1 if bit_depth else 0
        offset += 4 + length
        if header & 0x80:
            break
    return 0, 0


def _skip_id3(sample: bytes) -> int:
    if len(sample) >= 10 and sample[:3] == b"ID3":
        size = (
            ((sample[6] & 0x7F) << 21)
            | ((sample[7] & 0x7F) << 14)
            | ((sample[8] & 0x7F) << 7)
            | (sample[9] & 0x7F)
        )
        return 10 + size
    return 0


def parse_mp3_frame(sample: bytes):
    """Best-effort (bitrate_kbps, sample_rate) from the first MPEG audio frame."""
    start = _skip_id3(sample)
    for index in range(start, min(len(sample) - 4, start + 65536)):
        if sample[index] != 0xFF or (sample[index + 1] & 0xE0) != 0xE0:
            continue
        header = int.from_bytes(sample[index : index + 4], "big")
        version_bits = (header >> 19) & 0x03  # 3=MPEG1, 2=MPEG2, 0=MPEG2.5
        layer_bits = (header >> 17) & 0x03  # 1=Layer III
        bitrate_index = (header >> 12) & 0x0F
        sample_index = (header >> 10) & 0x03
        if layer_bits != 1 or bitrate_index in (0, 15) or sample_index == 3:
            continue
        table = _MPEG1_L3_BITRATES if version_bits == 3 else _MPEG2_L3_BITRATES
        bitrate = table[bitrate_index]
        rates = _SAMPLE_RATES.get(version_bits, (44100, 48000, 32000))
        return bitrate, rates[sample_index]
    return 0, 0


def quality_rank(ext: str, bitrate_kbps: int = 0, codec: str = "") -> int:
    ext = normalize_ext(ext)
    if ext in LOSSLESS_EXTS or codec.lower() in LOSSLESS_CODECS:
        return RANK_LOSSLESS
    if bitrate_kbps >= 256:
        return RANK_HIGH
    return RANK_STANDARD


def target_rank(prefer_lossless: bool) -> int:
    """Rank a resolve attempt should try to reach before it stops probing."""
    return RANK_LOSSLESS if prefer_lossless else RANK_HIGH


def quality_label(ext: str, bitrate_kbps: int = 0) -> str:
    ext = normalize_ext(ext)
    if ext in ("flac", "ape", "wav", "aiff", "aif", "wv", "dsf", "dff", "alac"):
        names = {
            "flac": "FLAC 无损",
            "ape": "APE 无损",
            "wav": "WAV 无损",
            "aiff": "AIFF 无损",
            "aif": "AIFF 无损",
            "wv": "WavPack 无损",
            "dsf": "DSD 无损",
            "dff": "DSD 无损",
            "alac": "ALAC 无损",
        }
        return names.get(ext, "无损")
    if ext == "m4a":
        if bitrate_kbps >= 256:
            return f"M4A {bitrate_kbps}k"
        return "M4A"
    if ext == "ogg":
        return f"OGG {bitrate_kbps}k" if bitrate_kbps else "OGG"
    if ext == "opus":
        return f"Opus {bitrate_kbps}k" if bitrate_kbps else "Opus"
    if ext == "mp3":
        if bitrate_kbps >= 320:
            return "MP3 320k"
        if bitrate_kbps >= 256:
            return f"MP3 {bitrate_kbps}k"
        if bitrate_kbps:
            return f"MP3 {bitrate_kbps}k"
        return "MP3"
    if ext == "aac":
        return "AAC"
    return ext.upper() if ext else "未知音质"


class ProbeResult(dict):
    """Dict subclass with attribute access for convenience."""

    @property
    def ok(self) -> bool:
        return bool(dict.get(self, "ok"))


def probe_audio(url: str, headers=None, timeout=None, duration_sec: int = 0) -> ProbeResult:
    """Validate a candidate audio URL and infer its real format/quality.

    One ranged GET is enough for well-behaved CDNs; a HEAD request is used as a
    fallback when the GET is rejected.  Never raises: returns ``ok=False``.
    """
    result = ProbeResult(
        ok=False,
        url=url,
        finalUrl=url,
        ext="",
        sizeBytes=0,
        bitrateKbps=0,
        sampleRateHz=0,
        bitDepth=0,
        contentType="",
        method="",
    )
    if not url or not str(url).startswith("http"):
        return result

    request_headers = {"User-Agent": http.DEFAULT_UA, "Accept": "*/*"}
    if headers:
        request_headers.update({k: v for k, v in headers.items() if v})

    response = None
    sample = b""
    try:
        response = http.session().get(
            url,
            headers={**request_headers, "Range": "bytes=0-65535"},
            timeout=timeout or (5, 12),
            stream=True,
            allow_redirects=True,
        )
        if 200 <= response.status_code < 300:
            result["method"] = "GET(range)"
            result["finalUrl"] = str(response.url)
            result["contentType"] = (response.headers.get("Content-Type") or "").split(";", 1)[0].strip().lower()
            result["sizeBytes"] = _header_size(response)
            sample = _read_some(response)
    except Exception:
        response = None
    finally:
        if response is not None:
            try:
                response.close()
            except Exception:
                pass

    if not result["finalUrl"] or result["finalUrl"] == url:
        try:
            head = http.session().head(url, headers=request_headers, timeout=timeout or (5, 10), allow_redirects=True)
            head.close()
            if 200 <= head.status_code < 300:
                result["finalUrl"] = str(head.url)
                result["contentType"] = result["contentType"] or (
                    head.headers.get("Content-Type") or ""
                ).split(";", 1)[0].strip().lower()
                result["sizeBytes"] = result["sizeBytes"] or _header_size(head)
                result["method"] = result["method"] or "HEAD"
        except Exception:
            pass

    if not result["contentType"]:
        result["contentType"] = ext_from_mime("")

    ext = (
        sniff_ext(sample)
        or ext_from_url(result["finalUrl"])
        or ext_from_url(url)
        or ext_from_mime(result["contentType"])
    )
    subformat = ""
    if ext == "m4a":
        # `ftyp` only says "ISO BMFF"; distinguish audio-only m4a from a file
        # that promises ALAC/FLAC in the same container.
        subformat = "m4a"
    result["ext"] = ext

    if ext in ("flac", "m4a"):
        sample_rate, bit_depth = (0, 0)
        if ext == "flac":
            sample_rate, bit_depth = parse_flac_streaminfo(sample)
        if sample_rate:
            result["sampleRateHz"] = sample_rate
        if bit_depth:
            result["bitDepth"] = bit_depth

    if ext == "mp3":
        bitrate, sample_rate = parse_mp3_frame(sample)
        if bitrate:
            result["bitrateKbps"] = bitrate
        if sample_rate:
            result["sampleRateHz"] = sample_rate

    size_bytes = result["sizeBytes"]
    if not result["bitrateKbps"] and size_bytes and duration_sec:
        result["bitrateKbps"] = int(round(size_bytes * 8 / max(int(duration_sec), 1) / 1000))

    if not result["sampleRateHz"] and ext in LOSSLESS_EXTS:
        # Common CD-quality default; only used for presentation, never to
        # rewrite audio.
        result["sampleRateHz"] = 44100 if ext != "flac" else result["sampleRateHz"]

    result["ok"] = bool(ext and is_audio_ext(ext) and (size_bytes > 0 or sample))
    result["codec"] = result["ext"]
    if subformat:
        result["container"] = subformat
    return result


def is_playable_audio_path(path: str) -> bool:
    return bool(re.search(r"\.(?:{})(?:$|\?)".format("|".join(sorted(AUDIO_EXTS))), (path or "").lower()))
