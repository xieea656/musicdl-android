"""Migu Music catalogue search + deferred resolve.

Adapted and modified for MusicDL Android from upstream musicdl
``musicdl/modules/sources/migu.py`` (``MiguMusicClient`` catalogue search,
``_decryptresp`` XOR decryption, ``_parsewithofficialapiv1`` listen-url
endpoint and lyric retrieval).

Upstream: https://github.com/CharlesPikachu/musicdl
Upstream license: PolyForm Noncommercial License 1.0.0 (see NOTICE.md).

The official listen-url endpoint answers with a single XOR-obfuscated JSON
payload (no AES/RSA), so it runs unchanged with the stdlib + requests.  Free
tracks come back as ``MP3_128``; the 128 -> 320 path rewrite proven by upstream
is kept because the CDN serves the 320k file at the rewritten URL.
"""

from __future__ import annotations

import json
import re

from .. import http, util
from .base import SourceClient, SourceError

MAGIC = b"\xab\xcd\x01"
MIGU_KEY = b"Jk8qzuePiJ1qE3mDYhLQ3T73DtDoAhLP"
LOSSLESS_FORMATS = {"SQ", "ZQ", "ZQ24", "ZQ32"}
SKIP_FORMATS = {"Z3D"}

BASE_HEADERS = {
    "User-Agent": http.DEFAULT_UA,
    "Accept": "application/json, text/plain, */*",
    "Origin": "https://h5.nf.migu.cn",
    "Referer": "https://h5.nf.migu.cn/",
    "ua": "Android_migu",
    "version": "6.8.8",
    "channel": "014021I",
    "subchannel": "014021I",
}


def _decrypt_response(response) -> dict:
    raw = response.content
    if response.headers.get("signature") == "1" or raw.startswith(MAGIC):
        seed = raw[3]
        plain = bytes((byte + seed - MIGU_KEY[i % len(MIGU_KEY)]) & 0xFF for i, byte in enumerate(raw[4:]))
        try:
            return json.loads(plain.decode("utf-8"))
        except Exception:
            return {}
    try:
        return response.json()
    except Exception:
        return {}


def _cover_url(record: dict) -> str:
    images = record.get("imgItems") or []
    candidates = []
    if isinstance(images, list):
        for item in images:
            if isinstance(item, dict):
                candidates.append(item.get("img"))
    candidates.extend(record.get(key) for key in ("img3", "img2", "img1"))
    for value in reversed(candidates):
        value = util.clean_text(value)
        if not value:
            continue
        if value.startswith("//"):
            return "https:" + value
        if value.startswith("http"):
            return value
        return "https://d.musicapp.migu.cn" + value if value.startswith("/") else "https://d.musicapp.migu.cn/" + value
    return ""


def _format_list(record: dict) -> list:
    """Normalise rateFormats/newRateFormats/audioFormats into one ranked list."""
    formats = []
    for key in ("rateFormats", "newRateFormats", "audioFormats"):
        for item in record.get(key) or []:
            if not isinstance(item, dict):
                continue
            format_type = util.clean_text(item.get("formatType") or item.get("format"))
            resource_type = util.clean_text(item.get("resourceType"))
            if not format_type or not resource_type or format_type in SKIP_FORMATS:
                continue
            formats.append(
                {
                    "formatType": format_type,
                    "resourceType": resource_type,
                    "size": util.to_int(item.get("size") or item.get("isize") or item.get("asize")),
                    "fileType": util.clean_text(item.get("fileType")),
                }
            )
    return formats


def _ordered_formats(formats: list, prefer_lossless: bool) -> list:
    """Order formats (lossless-friendly first), de-duplicated by size/type."""
    seen = set()
    unique = []
    for item in sorted(formats, key=lambda entry: entry.get("size") or 0, reverse=True):
        marker = (item.get("size"), item.get("fileType"), item.get("formatType"))
        if marker in seen:
            continue
        seen.add(marker)
        unique.append(item)
    if prefer_lossless:
        return unique
    lossy = [item for item in unique if item.get("formatType") not in LOSSLESS_FORMATS]
    lossless = [item for item in unique if item.get("formatType") in LOSSLESS_FORMATS]
    return lossy + lossless


class MiguClient(SourceClient):
    id = "migu"
    name = "咪咕音乐"
    referer = "https://h5.nf.migu.cn/"
    SEARCH_URL = "https://c.musicapp.migu.cn/v1.0/content/search_all.do"
    LISTEN_URL = "https://c.musicapp.migu.cn/strategy/listen-url/h5/v2.4"
    FALLBACK_URL = "https://app.pd.nf.migu.cn/MIGUM3.0/v1.0/content/sub/listenSong.do"

    # --- search -----------------------------------------------------------
    def search(self, keyword: str, limit: int) -> list:
        data = http.get_json(
            self.SEARCH_URL,
            params={
                "text": keyword,
                "pageNo": 1,
                "pageSize": max(limit, 1),
                "isCopyright": 1,
                "sort": 1,
                "searchSwitch": '{"song":1,"album":0,"singer":0,"tagSong":1,"mvSong":0,"bestShow":1}',
            },
            headers={**BASE_HEADERS, "Accept": "application/json, text/plain, */*"},
            timeout=http.SEARCH_TIMEOUT,
        )
        rows = util.safe_get(data, ["songResultData", "result"])
        if not isinstance(rows, list):
            raise SourceError("咪咕搜索接口返回异常")
        hits = []
        for row in rows[: max(limit, 1)]:
            if not isinstance(row, dict):
                continue
            formats = _format_list(row)
            if any(item.get("formatType") in LOSSLESS_FORMATS for item in formats):
                quality_hint = "FLAC"
            elif any(item.get("formatType") in ("HQ", "PQ") for item in formats):
                quality_hint = "320k"
            else:
                quality_hint = ""
            record = {
                "contentId": row.get("contentId"),
                "copyrightId": row.get("copyrightId"),
                "name": row.get("name") or row.get("songName"),
                "singers": row.get("singers") or row.get("singerList"),
                "albums": row.get("albums") or row.get("album"),
                "duration": row.get("duration"),
                "imgItems": row.get("imgItems"),
                "img1": row.get("img1"),
                "img2": row.get("img2"),
                "img3": row.get("img3"),
                "lyricUrl": row.get("lyricUrl"),
                "rateFormats": _trim_formats(row.get("rateFormats")),
                "newRateFormats": _trim_formats(row.get("newRateFormats")),
                "audioFormats": _trim_formats(row.get("audioFormats")),
            }
            hit = self._hit(
                source_id=row.get("contentId"),
                title=row.get("name") or row.get("songName"),
                artist=util.join_artists(row.get("singers") or row.get("singerList")),
                album=(row.get("album") if isinstance(row.get("album"), str) else "")
                or util.join_artists(row.get("albums")),
                duration_sec=row.get("duration"),
                cover_url=_cover_url(row),
                year="",
                quality_hint=quality_hint,
                record=record,
            )
            if hit:
                hits.append(hit)
        return hits

    # --- resolve ----------------------------------------------------------
    def _listen(self, content_id, copyright_id, format_type, resource_type):
        params = [
            ("contentId", content_id),
            ("copyrightId", copyright_id),
            ("resourceType", resource_type),
            ("netType", "01"),
            ("toneFlag", format_type),
            ("scene", ""),
            ("lowerQualityContentId", content_id),
        ]
        response = http.get(
            self.LISTEN_URL,
            params=params,
            headers={
                **BASE_HEADERS,
                "Content-Type": "application/json;charset=UTF-8",
                "birth": "h5page",
                "signature": "1",
            },
            timeout=(5, 12),
        )
        response.raise_for_status()
        data = _decrypt_response(response)
        payload = data.get("data") or {}
        url = payload.get("url") or ""
        if not isinstance(url, str) or not url.startswith("http"):
            url = (
                f"{self.FALLBACK_URL}?channel=mx&copyrightId={copyright_id}&contentId={content_id}"
                f"&toneFlag={format_type}&resourceType={resource_type}"
                "&userId=15548614588710179085069&netType=00"
            )
        duration = util.to_int(util.safe_get(payload, ["song", "duration"]))
        return url, duration

    def resolve(self, record: dict, prefer_lossless: bool = True) -> dict:
        record = self._record_json(record)
        content_id = util.clean_text(record.get("contentId"))
        copyright_id = util.clean_text(record.get("copyrightId"))
        title = record.get("name")
        if not content_id or not copyright_id or not util.clean_text(title):
            raise SourceError("咪咕歌曲信息不完整，请重新搜索")
        formats = _ordered_formats(_format_list(record), prefer_lossless)
        if not formats:
            formats = [{"formatType": "PQ", "resourceType": "2", "size": 0, "fileType": "mp3"}]
        duration = util.to_int(record.get("duration"))
        cache = {}

        def _fetch(fmt):
            key = (fmt.get("formatType"), fmt.get("resourceType"))
            if key not in cache:
                try:
                    cache[key] = self._listen(content_id, copyright_id, fmt.get("formatType"), fmt.get("resourceType"))
                except Exception:
                    cache[key] = ("", 0)
            return cache[key]

        def _candidate(fmt, rewrite: bool):
            def build():
                url, _duration = _fetch(fmt)
                if not url:
                    return None
                if rewrite:
                    rewritten = re.sub(r"(?<=/)MP3_128_16_Stero(?=/)", "MP3_320_16_Stero", url)
                    if rewritten == url:
                        return None
                    url = rewritten
                return {"url": url, "headers": {"User-Agent": http.DEFAULT_UA, "Referer": self.referer}}

            return build

        candidates = []
        for fmt in formats:
            candidates.append(_candidate(fmt, True))
            candidates.append(_candidate(fmt, False))
        best = self._probe_best(candidates, prefer_lossless, duration)
        if not best:
            raise SourceError("咪咕该歌曲暂无可用链接（可能为付费/版权受限歌曲）")
        probe, candidate, _rank = best
        # The listen payload knows the exact duration; use it when the
        # catalogue did not provide one.
        for _key, (url, item_duration) in cache.items():
            if url and item_duration:
                duration = duration or item_duration
                break
        lyric, lyric_provider = self.fetch_lyric(record)
        return self._resolved(
            probe,
            candidate,
            source_id=content_id,
            title=title,
            artist=util.join_artists(record.get("singers") or record.get("singerList")),
            album=(record.get("album") if isinstance(record.get("album"), str) else "")
            or util.join_artists(record.get("albums")),
            duration_sec=duration,
            cover_url=_cover_url(record),
            lyric=lyric,
            lyric_provider=lyric_provider,
        )

    # --- lyrics -----------------------------------------------------------
    def fetch_lyric(self, record: dict):
        record = self._record_json(record)
        url = util.clean_text(record.get("lyricUrl"))
        if not url.startswith("http"):
            return "", ""
        try:
            response = http.get(url, headers={"User-Agent": http.DEFAULT_UA}, timeout=(4, 10))
            response.raise_for_status()
            response.encoding = "utf-8"
            text = self._cleanlrc(response.text)
            if text.strip():
                return text, "migu"
        except Exception:
            pass
        return "", ""


def _trim_formats(items):
    trimmed = []
    for item in items or []:
        if not isinstance(item, dict):
            continue
        trimmed.append(
            {
                "formatType": item.get("formatType"),
                "resourceType": item.get("resourceType"),
                "size": item.get("size") or item.get("isize") or item.get("asize"),
                "fileType": item.get("fileType"),
            }
        )
    return trimmed


CLIENT = MiguClient()
