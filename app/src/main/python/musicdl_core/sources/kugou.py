"""Kugou Music catalogue search + deferred resolve.

Adapted and modified for MusicDL Android from upstream musicdl:

- ``musicdl/modules/sources/kugou.py`` (``KugouMusicClient`` catalogue search,
  ``_parsewithofficialapiv1`` tracker fallback, lyric retrieval)
- ``musicdl/modules/utils/kugouutils.py`` (trackercdn URL construction)

Upstream: https://github.com/CharlesPikachu/musicdl
Upstream license: PolyForm Noncommercial License 1.0.0 (see NOTICE.md).

The upstream client signs the ``gateway.kugou.com/v5/url`` request with md5-only
Android parameters, but that endpoint now answers ``errcode 20028`` ("request
needs verification") for anonymous clients.  The public ``trackercdn`` v2
endpoint still works for freely playable tracks, so the resolve ladder uses it
and degrades to the mobile ``getSongInfo`` endpoint.  VIP-only tracks fail with
a clear message instead of raising.
"""

from __future__ import annotations

import base64
import hashlib

from .. import http, util
from .base import SourceClient, SourceError


def _tracker_candidate(hash_value: str):
    key = hashlib.md5((hash_value + "kgcloudv2").encode("utf-8")).hexdigest()
    data = http.get_json(
        "https://trackercdn.kugou.com/i/v2/",
        params={
            "cdnBackup": 1,
            "behavior": "download",
            "pid": 1,
            "cmd": 21,
            "appid": 1001,
            "hash": hash_value,
            "key": key,
        },
        headers={"User-Agent": http.DEFAULT_UA},
        timeout=(5, 12),
    )
    if util.to_int(data.get("status")) != 1:
        return None
    urls = data.get("url")
    if isinstance(urls, list):
        urls = urls[0] if urls else ""
    if not isinstance(urls, str) or not urls.startswith("http"):
        return None
    return {
        "url": urls,
        "headers": {"User-Agent": http.DEFAULT_UA},
        "expected_ext": util.clean_text(data.get("extName")),
    }


def _mobile_candidate(hash_value: str):
    data = http.get_json(
        "https://m.kugou.com/app/i/getSongInfo.php",
        params={"cmd": "playInfo", "hash": hash_value},
        headers={"User-Agent": http.DEFAULT_UA, "Referer": "https://m.kugou.com/"},
        timeout=(5, 12),
    )
    url = data.get("url") or ""
    if not isinstance(url, str) or not url.startswith("http"):
        return None
    return {"url": url, "headers": {"User-Agent": http.DEFAULT_UA}}


def _cover_url(record: dict) -> str:
    for key in ("Image", "AlbumImage", "cover_url"):
        value = util.clean_text(record.get(key))
        if not value:
            continue
        if value.startswith("http"):
            if "{size}" in value:
                return value.replace("{size}", "300")
            return value
        return "https://imge.kugou.com/stdmusic/300/" + value.lstrip("/")
    return ""


class KugouClient(SourceClient):
    id = "kugou"
    name = "酷狗音乐"
    referer = "https://www.kugou.com/"
    SEARCH_URL = "https://songsearch.kugou.com/song_search_v2"
    LYRIC_SEARCH_URL = "https://krcs.kugou.com/search"
    LYRIC_DOWNLOAD_URL = "https://lyrics.kugou.com/download"

    # --- search -----------------------------------------------------------
    def search(self, keyword: str, limit: int) -> list:
        data = http.get_json(
            self.SEARCH_URL,
            params={
                "format": "json",
                "keyword": keyword,
                "platform": "WebFilter",
                "page": 1,
                "pagesize": max(limit, 1),
            },
            headers={"User-Agent": http.DEFAULT_UA, "Referer": self.referer},
            timeout=http.SEARCH_TIMEOUT,
        )
        rows = util.safe_get(data, ["data", "lists"])
        if not isinstance(rows, list):
            raise SourceError("酷狗搜索接口返回异常")
        hits = []
        for row in rows[: max(limit, 1)]:
            if not isinstance(row, dict):
                continue
            record = {
                key: row.get(key)
                for key in (
                    "SongName",
                    "FileName",
                    "SingerName",
                    "AlbumName",
                    "Duration",
                    "timelen",
                    "FileHash",
                    "FileSize",
                    "ExtName",
                    "HQFileHash",
                    "HQFileSize",
                    "HQExtName",
                    "HQBitrate",
                    "SQFileHash",
                    "SQFileSize",
                    "SQExtName",
                    "SQBitrate",
                    "Image",
                    "AlbumImage",
                    "AlbumID",
                    "PublishTime",
                    "PublishDate",
                    "PayType",
                    "Privilege",
                )
            }
            if record.get("SQFileHash"):
                quality_hint = "FLAC"
            elif record.get("HQFileHash"):
                quality_hint = "320k"
            else:
                quality_hint = "128k"
            duration = row.get("Duration") or util.to_int(row.get("timelen")) // 1000
            hit = self._hit(
                source_id=row.get("FileHash") or row.get("hash") or "",
                title=row.get("SongName") or row.get("FileName") or row.get("OriSongName"),
                artist=row.get("SingerName") or util.join_artists(row.get("Singers")),
                album=row.get("AlbumName"),
                duration_sec=duration,
                cover_url=_cover_url(row),
                year=util.year_from(row.get("PublishTime") or row.get("PublishDate")),
                quality_hint=quality_hint,
                record=record,
            )
            if hit:
                hits.append(hit)
        return hits

    # --- resolve ----------------------------------------------------------
    def resolve(self, record: dict, prefer_lossless: bool = True) -> dict:
        record = self._record_json(record)
        hashes = []
        if prefer_lossless:
            ordered = ("SQFileHash", "HQFileHash", "FileHash")
        else:
            ordered = ("HQFileHash", "FileHash", "SQFileHash")
        for key in ordered:
            value = util.clean_text(record.get(key))
            if value and value not in hashes:
                hashes.append(value)
        if not hashes:
            raise SourceError("酷狗歌曲信息不完整，请重新搜索")

        candidates = [lambda h=hash_value: _tracker_candidate(h) for hash_value in hashes]
        candidates.append(lambda: _mobile_candidate(hashes[-1]))
        duration = util.to_int(record.get("Duration") or util.to_int(record.get("timelen")) // 1000)
        best = self._probe_best(candidates, prefer_lossless, duration)
        if not best:
            raise SourceError("酷狗该歌曲需要 VIP 或暂时没有可用链接，可尝试其他平台")
        probe, candidate, _rank = best
        lyric, lyric_provider = self.fetch_lyric(record)
        return self._resolved(
            probe,
            candidate,
            source_id=hashes[0],
            title=record.get("SongName") or record.get("FileName") or record.get("OriSongName"),
            artist=record.get("SingerName") or util.join_artists(record.get("Singers")),
            album=record.get("AlbumName"),
            duration_sec=duration,
            cover_url=_cover_url(record),
            lyric=lyric,
            lyric_provider=lyric_provider,
        )

    # --- lyrics -----------------------------------------------------------
    def fetch_lyric(self, record: dict):
        record = self._record_json(record)
        hash_value = util.clean_text(record.get("FileHash") or record.get("HQFileHash") or record.get("SQFileHash"))
        keyword = util.clean_text(
            f"{record.get('SingerName') or ''} - {record.get('SongName') or ''}".strip(" -")
        )
        if not hash_value and not keyword:
            return "", ""
        try:
            search = http.get_json(
                self.LYRIC_SEARCH_URL,
                params={
                    "keyword": keyword,
                    "duration": str(record.get("Duration") or "-1"),
                    "hash": hash_value,
                    "ver": "1",
                    "man": "yes",
                    "client": "mobi",
                },
                headers={"User-Agent": http.DEFAULT_UA},
                timeout=(4, 8),
            )
            candidates = search.get("candidates") or []
            if not candidates:
                return "", ""
            candidate = candidates[0]
            download = http.get_json(
                self.LYRIC_DOWNLOAD_URL,
                params={
                    "ver": 1,
                    "client": "pc",
                    "id": candidate.get("id"),
                    "accesskey": candidate.get("accesskey"),
                    "fmt": "lrc",
                    "charset": "utf8",
                },
                headers={"User-Agent": http.DEFAULT_UA},
                timeout=(4, 8),
            )
            encoded = download.get("content") or ""
            if not encoded:
                return "", ""
            text = base64.b64decode(encoded).decode("utf-8", "ignore")
            text = self._cleanlrc(text)
            if text.strip():
                return text, "kugou"
        except Exception:
            pass
        return "", ""


CLIENT = KugouClient()
