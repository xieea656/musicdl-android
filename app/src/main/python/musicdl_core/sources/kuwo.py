"""Kuwo Music catalogue search + deferred resolve.

Adapted and modified for MusicDL Android from upstream musicdl:

- ``musicdl/modules/sources/kuwo.py`` (``KuwoMusicClient`` catalogue search,
  ``_parsewithofficialapiv1`` mobi endpoint, ``_parsewithhaitangwapi`` fallback,
  lyric retrieval)
- ``musicdl/modules/utils/kuwoutils.py`` (KuwoMusicClientUtils DES/XOR helpers,
  lyric encryption and raw-LRC conversion)

Upstream: https://github.com/CharlesPikachu/musicdl
Upstream license: PolyForm Noncommercial License 1.0.0 (see NOTICE.md).

Only the lossless/MP3 download paths that work without a user account are
kept.  Search is a single catalogue request; the DES-encrypted mobi endpoint and
the public mirror are only called from ``resolve`` after the user picks a song.
"""

from __future__ import annotations

import base64
import time
import zlib
from functools import reduce
from itertools import accumulate
from operator import or_

from .. import http, util
from .base import SourceClient, SourceError

# --- KuwoMusicClientUtils (ported crypto helpers) -------------------------

MASK32 = (1 << 32) - 1
MASK64 = (1 << 64) - 1

SECRET_KEY_SONG = b"ylzsxkwm"
SECRET_KEY_LYRIC = b"yeelion"

ARRAYLS = [1, 1, 2, 2, 2, 2, 2, 2, 1, 2, 2, 2, 2, 2, 2, 1]
ARRAYLSMASK = [0, 0x100001, 0x300003]
ARRAYE = [
    31, 0, 1, 2, 3, 4, -1, -1, 3, 4, 5, 6, 7, 8, -1, -1, 7, 8, 9, 10, 11, 12, -1,
    -1, 11, 12, 13, 14, 15, 16, -1, -1, 15, 16, 17, 18, 19, 20, -1, -1, 19, 20, 21,
    22, 23, 24, -1, -1, 23, 24, 25, 26, 27, 28, -1, -1, 27, 28, 29, 30, 31, 30, -1,
    -1,
]
ARRAYIP1 = [
    39, 7, 47, 15, 55, 23, 63, 31, 38, 6, 46, 14, 54, 22, 62, 30, 37, 5, 45, 13, 53,
    21, 61, 29, 36, 4, 44, 12, 52, 20, 60, 28, 35, 3, 43, 11, 51, 19, 59, 27, 34, 2,
    42, 10, 50, 18, 58, 26, 33, 1, 41, 9, 49, 17, 57, 25, 32, 0, 40, 8, 48, 16, 56,
    24,
]
ARRAYIP2 = [
    57, 49, 41, 33, 25, 17, 9, 1, 59, 51, 43, 35, 27, 19, 11, 3, 61, 53, 45, 37, 29,
    21, 13, 5, 63, 55, 47, 39, 31, 23, 15, 7, 56, 48, 40, 32, 24, 16, 8, 0, 58, 50,
    42, 34, 26, 18, 10, 2, 60, 52, 44, 36, 28, 20, 12, 4, 62, 54, 46, 38, 30, 22,
    14, 6,
]
ARRAYMASK = [1 << n for n in range(64)]
ARRAYMASK[-1] = -ARRAYMASK[-1]
ARRAYP = [
    15, 6, 19, 20, 28, 11, 27, 16, 0, 14, 22, 25, 4, 17, 30, 9, 1, 7, 23, 13, 31,
    26, 2, 8, 18, 12, 29, 5, 21, 10, 3, 24,
]
ARRAYPC1 = [
    56, 48, 40, 32, 24, 16, 8, 0, 57, 49, 41, 33, 25, 17, 9, 1, 58, 50, 42, 34, 26,
    18, 10, 2, 59, 51, 43, 35, 62, 54, 46, 38, 30, 22, 14, 6, 61, 53, 45, 37, 29,
    21, 13, 5, 60, 52, 44, 36, 28, 20, 12, 4, 27, 19, 11, 3,
]
ARRAYPC2 = [
    13, 16, 10, 23, 0, 4, -1, -1, 2, 27, 14, 5, 20, 9, -1, -1, 22, 18, 11, 3, 25, 7,
    -1, -1, 15, 6, 26, 19, 12, 1, -1, -1, 40, 51, 30, 36, 46, 54, -1, -1, 29, 39,
    50, 44, 32, 47, -1, -1, 43, 48, 38, 55, 33, 52, -1, -1, 45, 41, 49, 35, 28, 31,
    -1, -1,
]
MATRIXNSBOX = [
    [14, 4, 3, 15, 2, 13, 5, 3, 13, 14, 6, 9, 11, 2, 0, 5, 4, 1, 10, 12, 15, 6, 9,
     10, 1, 8, 12, 7, 8, 11, 7, 0, 0, 15, 10, 5, 14, 4, 9, 10, 7, 8, 12, 3, 13, 1, 3,
     6, 15, 12, 6, 11, 2, 9, 5, 0, 4, 2, 11, 14, 1, 7, 8, 13],
    [15, 0, 9, 5, 6, 10, 12, 9, 8, 7, 2, 12, 3, 13, 5, 2, 1, 14, 7, 8, 11, 4, 0, 3,
     14, 11, 13, 6, 4, 1, 10, 15, 3, 13, 12, 11, 15, 3, 6, 0, 4, 10, 1, 7, 8, 4, 11,
     14, 13, 8, 0, 6, 2, 15, 9, 5, 7, 1, 10, 12, 14, 2, 5, 9],
    [10, 13, 1, 11, 6, 8, 11, 5, 9, 4, 12, 2, 15, 3, 2, 14, 0, 6, 13, 1, 3, 15, 4,
     10, 14, 9, 7, 12, 5, 0, 8, 7, 13, 1, 2, 4, 3, 6, 12, 11, 0, 13, 5, 14, 6, 8, 15,
     2, 7, 10, 8, 15, 4, 9, 11, 5, 9, 0, 14, 3, 10, 7, 1, 12],
    [7, 10, 1, 15, 0, 12, 11, 5, 14, 9, 8, 3, 9, 7, 4, 8, 13, 6, 2, 1, 6, 11, 12, 2,
     3, 0, 5, 14, 10, 13, 15, 4, 13, 3, 4, 9, 6, 10, 1, 12, 11, 0, 2, 5, 0, 13, 14,
     2, 8, 15, 7, 4, 15, 1, 10, 7, 5, 6, 12, 11, 3, 8, 9, 14],
    [2, 4, 8, 15, 7, 10, 13, 6, 4, 1, 3, 12, 11, 7, 14, 0, 12, 2, 5, 9, 10, 13, 0, 3,
     1, 11, 15, 5, 6, 8, 9, 14, 14, 11, 5, 6, 4, 1, 3, 10, 2, 12, 15, 0, 13, 2, 8, 5,
     11, 8, 0, 15, 7, 14, 9, 4, 12, 7, 10, 9, 1, 13, 6, 3],
    [12, 9, 0, 7, 9, 2, 14, 1, 10, 15, 3, 4, 6, 12, 5, 11, 1, 14, 13, 0, 2, 8, 7, 13,
     15, 5, 4, 10, 8, 3, 11, 6, 10, 4, 6, 11, 7, 9, 0, 6, 4, 2, 13, 1, 9, 15, 3, 8,
     15, 3, 1, 14, 12, 5, 11, 0, 2, 12, 14, 7, 5, 10, 8, 13],
    [4, 1, 3, 10, 15, 12, 5, 0, 2, 11, 9, 6, 8, 7, 6, 9, 11, 4, 12, 15, 0, 3, 10, 5,
     14, 13, 7, 8, 13, 14, 1, 2, 13, 6, 14, 9, 4, 1, 2, 14, 11, 13, 5, 0, 1, 10, 8,
     3, 0, 11, 3, 5, 9, 4, 15, 2, 7, 8, 12, 15, 10, 7, 6, 12],
    [13, 7, 10, 0, 6, 9, 5, 15, 8, 4, 3, 10, 11, 14, 12, 5, 2, 11, 9, 6, 15, 12, 0,
     3, 4, 1, 14, 13, 1, 2, 7, 8, 1, 2, 12, 15, 10, 4, 0, 3, 13, 14, 6, 9, 7, 8, 9, 6,
     15, 1, 5, 12, 3, 10, 14, 5, 8, 7, 11, 0, 4, 13, 2, 11],
]


def _u64(value: int) -> int:
    return value & MASK64


def _u32(value: int) -> int:
    return value & MASK32


def _bittransform(arr_int, count, value):
    result = 0
    for index in range(count):
        idx = arr_int[index]
        if idx >= 0 and (value & ARRAYMASK[idx]) != 0:
            result |= ARRAYMASK[index]
    return _u64(result)


def _des64(longs, value):
    p_r = [0] * 8
    p_source = [_u32(out := _bittransform(ARRAYIP2, 64, value)), _u32((out & 0xFFFFFFFF00000000) >> 32)]
    for i in range(16):
        mix = _bittransform(ARRAYE, 64, p_source[1]) ^ longs[i]
        for j in range(8):
            p_r[j] = (mix >> (j * 8)) & 0xFF
        s_out = 0
        for sbi in reversed(range(8)):
            s_out = (s_out << 4) | (MATRIXNSBOX[sbi][p_r[sbi]] & 0xF)
        p_source[0], p_source[1] = p_source[1], _u32(p_source[0] ^ _bittransform(ARRAYP, 32, s_out))
    p_source.reverse()
    out = ((p_source[1] << 32) & 0xFFFFFFFF00000000) | (p_source[0] & 0xFFFFFFFF)
    return _u64(_bittransform(ARRAYIP1, 64, out))


def _subkeys(key, longs, mode):
    l2 = _bittransform(ARRAYPC1, 56, key)

    def advance(state, rounds):
        mask = ARRAYLSMASK[rounds]
        return _u64(_u64((state & mask) << (28 - rounds)) | ((state & _u64(~mask)) >> rounds))

    states = list(accumulate((ARRAYLS[i] for i in range(16)), advance, initial=l2))
    longs[:16] = [_bittransform(ARRAYPC2, 64, state) for state in states[1:]]
    if mode == 1:
        longs[:] = longs[::-1]


def _crypt(message: bytes, key: bytes, mode: int) -> bytes:
    l_value = sum((key[i] & 0xFF) << (i * 8) for i in range(8))
    blocks = len(message) // 8
    longs = [0] * 16
    _subkeys(_u64(l_value), longs, mode)
    values = [
        _u64(int.from_bytes(bytes(message[n + m * 8] & 0xFF for n in range(8)), "little"))
        for m in range(blocks)
    ]
    output_values = [_des64(longs, values[i]) for i in range(blocks)] + [0]
    tail = message[blocks * 8 :]
    tail_value = int.from_bytes(bytes(b & 0xFF for b in message[blocks * 8 : blocks * 8 + (len(message) % 8)]), "little")
    tail_value = _u64(tail_value)
    if len(tail) != 0 or mode == 0:
        output_values[blocks] = _des64(longs, tail_value)
    return bytes((value >> (index * 8)) & 0xFF for value in output_values for index in range(8))


def _xorencrypt(data: bytes, key: bytes) -> bytes:
    return bytes(data[i] ^ key[i % len(key)] for i in range(len(data)))


def encrypt_query(query: str) -> str:
    return base64.b64encode(_crypt(query.encode("utf-8"), SECRET_KEY_SONG, 0)).decode("ascii")


def build_lyrics_params(music_id, with_lrcx: bool = True) -> str:
    params = f"user=12345,web,web,web&requester=localhost&req=1&rid=MUSIC_{music_id}"
    payload = (params + "&lrcx=1" if with_lrcx else params).encode("utf-8")
    return base64.b64encode(_xorencrypt(payload, SECRET_KEY_LYRIC)).decode("utf-8")


def decode_lyrics(buffer: bytes, with_lrcx: bool) -> str:
    if buffer[:10] != b"tp=content":
        return ""
    try:
        split_index = buffer.index(b"\r\n\r\n") + 4
        lrc_data = zlib.decompress(buffer[split_index:])
    except (ValueError, zlib.error):
        return ""
    if not with_lrcx:
        return lrc_data.decode("gb18030", errors="ignore")
    try:
        decoded = base64.b64decode(lrc_data.decode("utf-8"))
    except Exception:
        return ""
    return _xorencrypt(decoded, SECRET_KEY_LYRIC).decode("gb18030", errors="ignore")


def convert_raw_lrc(raw_lrc: str) -> str:
    """Convert Kuwo's word-timed LRC into a plain timestamped LRC."""
    import re

    if not raw_lrc:
        return ""
    line_pattern = re.compile(r"^\[(\d{2}:\d{2}\.\d{3})\](.*)$")
    word_pattern = re.compile(r"<(-?\d+),(-?\d+)>([^<]*)")
    chinese = re.compile(r"[\u4e00-\u9fa5]")
    lines = re.split(r"\r\n|\r|\n", raw_lrc)
    output = []
    index = 0
    while index < len(lines):
        match = line_pattern.match(lines[index])
        if not match:
            output.append(lines[index])
            index += 1
            continue
        payload = match.group(2)
        if not payload.replace("<0,0>", "").strip():
            index += 1
            continue
        if payload.startswith("<0,0>") and chinese.search(payload):
            index += 1
            continue
        words = list(word_pattern.finditer(payload))
        lyric = "".join(word.group(3) for word in words) if words else payload.replace("<0,0>", "").strip()
        translation = ""
        if index + 1 < len(lines):
            next_match = line_pattern.match(lines[index + 1])
            if next_match:
                next_payload = next_match.group(2)
                if next_payload.startswith("<0,0>") and chinese.search(next_payload):
                    translation = next_payload.replace("<0,0>", "").strip()
                    index += 1
        timestamp = match.group(1)
        output.append(f"[{timestamp}]{lyric}")
        if translation:
            output.append(f"[{timestamp}]{translation}")
        index += 1
    return "\n".join(output)


def _search_cover(record: dict) -> str:
    for key in ("hts_MVPIC", "MVPIC", "web_albumpic_short"):
        value = util.clean_text(record.get(key))
        if not value:
            continue
        if value.startswith("http"):
            return value
        return "https://img3.kuwo.cn/wmvpic/" + value.lstrip("/")
    return ""


def _quality_hint(record: dict) -> str:
    info = str(record.get("MINFO") or "")
    if "format:flac" in info:
        return "FLAC"
    if "bitrate:320" in info or "format:mp3" in info:
        return "320k"
    return ""


class KuwoClient(SourceClient):
    id = "kuwo"
    name = "酷我音乐"
    referer = "https://www.kuwo.cn/"
    SEARCH_URL = "http://www.kuwo.cn/search/searchMusicBykeyWord"
    MOBI_URL = "http://mobi.kuwo.cn/mobi.s"
    LYRIC_URL = "http://newlyric.kuwo.cn/newlyric.lrc"
    MIRROR_URL = "https://musicapi.haitangw.net/music/kw.php"

    # --- search -----------------------------------------------------------
    def search(self, keyword: str, limit: int) -> list:
        params = {
            "vipver": "1",
            "client": "kt",
            "ft": "music",
            "cluster": "0",
            "strategy": "2012",
            "encoding": "utf8",
            "rformat": "json",
            "mobi": "1",
            "issubtitle": "1",
            "show_copyright_off": "1",
            "pn": "0",
            "rn": str(max(limit, 1)),
            "all": keyword,
        }
        data = http.get_json(
            self.SEARCH_URL,
            params=params,
            headers={"User-Agent": http.DEFAULT_UA, "Referer": self.referer},
            timeout=http.SEARCH_TIMEOUT,
        )
        rows = data.get("abslist")
        if not isinstance(rows, list):
            raise SourceError("酷我搜索接口返回异常")
        hits = []
        for row in rows[: max(limit, 1)]:
            if not isinstance(row, dict):
                continue
            record = {
                key: row.get(key)
                for key in (
                    "MUSICRID",
                    "SONGNAME",
                    "ARTIST",
                    "ALBUM",
                    "DURATION",
                    "MVPIC",
                    "hts_MVPIC",
                    "web_albumpic_short",
                    "MINFO",
                    "ALBUMID",
                    "PAY",
                    "FORMAT",
                )
            }
            hit = self._hit(
                source_id=str(row.get("MUSICRID") or "").removeprefix("MUSIC_"),
                title=row.get("SONGNAME") or row.get("NAME"),
                artist=row.get("ARTIST") or row.get("FARTIST"),
                album=row.get("ALBUM"),
                duration_sec=row.get("DURATION"),
                cover_url=_search_cover(row),
                year="",
                quality_hint=_quality_hint(row),
                record=record,
            )
            if hit:
                hits.append(hit)
        return hits

    # --- resolve ----------------------------------------------------------
    def _official_candidate(self, song_id: str, fmt: str):
        query = (
            f"user=0&corp=kuwo&source=kwplayer_ar_5.1.0.0_B_jiakong_vh.apk"
            f"&p2p=1&type=convert_url2&sig=0&format={fmt}&rid={song_id}"
        )
        text = http.get_text(
            self.MOBI_URL,
            params={"f": "kuwo", "q": encrypt_query(query)},
            headers={"user-agent": "okhttp/3.10.0"},
            timeout=(5, 12),
        )
        marker = "url="
        start = text.find(marker)
        if start < 0:
            return None
        url = text[start + len(marker) :].splitlines()[0].strip()
        if not url.startswith("http"):
            return None
        return {"url": url, "headers": self._headers()}

    def _mirror_candidate(self, song_id: str):
        data = http.get_json(
            self.MIRROR_URL,
            params={"id": song_id, "level": "lossless", "type": "json"},
            headers=self._headers(),
            timeout=(5, 12),
        )
        url = util.safe_get(data, ["data", "url"], "")
        if not isinstance(url, str) or not url.startswith("http"):
            return None
        return {"url": url, "headers": self._headers()}

    def resolve(self, record: dict, prefer_lossless: bool = True) -> dict:
        record = self._record_json(record)
        song_id = str(record.get("MUSICRID") or record.get("musicrid") or "").removeprefix("MUSIC_")
        title = record.get("SONGNAME") or record.get("title")
        if not song_id or not util.clean_text(title):
            raise SourceError("酷我歌曲信息不完整，请重新搜索")
        duration = util.to_int(record.get("DURATION"))
        if prefer_lossless:
            candidates = [
                lambda: self._official_candidate(song_id, "flac"),
                lambda: self._mirror_candidate(song_id),
                lambda: self._official_candidate(song_id, "mp3"),
            ]
        else:
            candidates = [
                lambda: self._mirror_candidate(song_id),
                lambda: self._official_candidate(song_id, "mp3"),
                lambda: self._official_candidate(song_id, "flac"),
            ]
        best = self._probe_best(candidates, prefer_lossless, duration)
        if not best:
            raise SourceError("酷我暂时没有可用下载链接（可能为付费/版权受限歌曲）")
        probe, candidate, _rank = best
        lyric, lyric_provider = self.fetch_lyric(record)
        return self._resolved(
            probe,
            candidate,
            source_id=song_id,
            title=title,
            artist=record.get("ARTIST"),
            album=record.get("ALBUM"),
            duration_sec=duration,
            cover_url=_search_cover(record),
            lyric=lyric,
            lyric_provider=lyric_provider,
        )

    # --- lyrics -----------------------------------------------------------
    def fetch_lyric(self, record: dict):
        record = self._record_json(record)
        song_id = str(record.get("MUSICRID") or record.get("musicrid") or "").removeprefix("MUSIC_")
        if not song_id:
            return "", ""
        try:
            response = http.get(f"{self.LYRIC_URL}?{build_lyrics_params(song_id, True)}", headers=self._headers(), timeout=(4, 8))
            response.raise_for_status()
            raw = decode_lyrics(response.content, True)
            text = self._cleanlrc(convert_raw_lrc(raw))
            if text.strip():
                return text, "kuwo"
        except Exception:
            pass
        return "", ""


CLIENT = KuwoClient()
