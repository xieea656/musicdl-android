"""QQ Music catalogue search + deferred resolve.

Adapted and modified for MusicDL Android from upstream musicdl:

- ``musicdl/modules/sources/qq.py`` (``QQMusicClient`` catalogue search via
  ``musicu.fcg``, ``_parsewithofficialapiv1`` vkey flow, lyric retrieval)
- ``musicdl/modules/utils/qqutils.py`` (request envelope / search parameters)

Upstream: https://github.com/CharlesPikachu/musicdl
Upstream license: PolyForm Noncommercial License 1.0.0 (see NOTICE.md).

The Android runtime does not ship cryptography/pycryptodome, so upstream's
signed ``music.vkey.GetEVkey`` flow is not used: the official vkey endpoints now
reject anonymous clients (``104009 invalidq``).  Search still works against the
plain ``musicu.fcg`` catalogue endpoint; downloads resolve through a public vkey
mirror that returns the same ``ws.stream.qqmusic.qq.com`` file URLs.  QQ is kept
off by default in the UI.
"""

from __future__ import annotations

import base64
import json

from .. import http, util
from .base import SourceClient, SourceError

COMM = {
    "ct": "19",
    "cv": "1859",
    "v": "1859",
    "tmeAppID": "qqmusic",
    "format": "json",
    "inCharset": "utf-8",
    "outCharset": "utf-8",
    "uid": "3931641530",
}
SEARCH_MODULE = "music.search.SearchCgiService"
SEARCH_METHOD = "DoSearchForQQMusicMobile"
VKEYS_URL = "https://api.vkeys.cn/music/tencent/song/link"


def _singer_names(value) -> str:
    return util.join_artists(value)


def _cover_url(record: dict) -> str:
    album_mid = util.clean_text(util.safe_get(record, ["album", "mid"]))
    if album_mid:
        return f"https://y.gtimg.cn/music/photo_new/T002R800x800M000{album_mid}.jpg"
    return ""


def _vkeys_candidate(song_mid: str, quality):
    data = http.get_json(
        VKEYS_URL,
        params={"mid": song_mid, "quality": quality},
        headers={"User-Agent": http.DEFAULT_UA, "Referer": "https://y.qq.com/"},
        timeout=(5, 14),
    )
    if util.to_int(data.get("code"), -1) != 0:
        return None
    url = util.safe_get(data, ["data", "url"], "")
    if not isinstance(url, str) or not url.startswith("http"):
        return None
    if url.startswith("//"):
        url = "https:" + url
    return {"url": url, "headers": {"User-Agent": http.DEFAULT_UA, "Referer": "https://y.qq.com/"}}


class QQClient(SourceClient):
    id = "qq"
    name = "QQ 音乐"
    referer = "https://y.qq.com/"
    SEARCH_URL = "https://u.y.qq.com/cgi-bin/musicu.fcg"
    SMARTBOX_URL = "https://c.y.qq.com/splcloud/fcgi-bin/smartbox_new.fcg"
    LYRIC_URL = "https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg"

    # --- search -----------------------------------------------------------
    def _search_via_musicu(self, keyword: str, limit: int) -> list:
        params = {
            "searchid": str(int(__import__("time").time() * 1000)),
            "query": keyword,
            "search_type": 0,
            "num_per_page": max(limit, 1),
            "page_num": 1,
            "highlight": 1,
            "grp": 1,
        }
        payload = {
            "comm": dict(COMM),
            f"{SEARCH_MODULE}.{SEARCH_METHOD}": {
                "module": SEARCH_MODULE,
                "method": SEARCH_METHOD,
                "param": params,
            },
        }
        data = http.get_json(
            self.SEARCH_URL,
            params={"data": json.dumps(payload, ensure_ascii=False, separators=(",", ":"))},
            headers={"User-Agent": http.DEFAULT_UA, "Referer": self.referer},
            timeout=http.SEARCH_TIMEOUT,
        )
        body = util.safe_get(
            data,
            [f"{SEARCH_MODULE}.{SEARCH_METHOD}", "data", "body"],
        )
        rows = (body or {}).get("item_song") if isinstance(body, dict) else None
        hits = []
        for row in (rows or [])[: max(limit, 1)]:
            if not isinstance(row, dict):
                continue
            file_info = row.get("file") or {}
            if file_info.get("size_flac"):
                quality_hint = "FLAC"
            elif file_info.get("size_320mp3"):
                quality_hint = "320k"
            else:
                quality_hint = ""
            record = {
                "mid": row.get("mid") or row.get("songmid"),
                "title": row.get("title") or row.get("name") or row.get("songname"),
                "singer": row.get("singer"),
                "album": row.get("album"),
                "interval": row.get("interval"),
                "time_public": row.get("time_public"),
                "file": {
                    "size_flac": file_info.get("size_flac"),
                    "size_320mp3": file_info.get("size_320mp3"),
                    "size_128mp3": file_info.get("size_128mp3"),
                },
                "pay": row.get("pay"),
            }
            hit = self._hit(
                source_id=row.get("mid") or row.get("songmid"),
                title=row.get("title") or row.get("name") or row.get("songname"),
                artist=_singer_names(row.get("singer")),
                album=util.safe_get(row, ["album", "name"]) or util.safe_get(row, ["album", "title"]),
                duration_sec=row.get("interval"),
                cover_url=_cover_url(row),
                year=util.year_from(row.get("time_public")),
                quality_hint=quality_hint,
                record=record,
            )
            if hit:
                hits.append(hit)
        return hits

    def _search_via_smartbox(self, keyword: str, limit: int) -> list:
        """Fallback catalogue used when the mobile search module asks for login."""
        data = http.get_json(
            self.SMARTBOX_URL,
            params={"key": keyword, "format": "json", "inCharset": "utf-8", "outCharset": "utf-8"},
            headers={"User-Agent": http.DEFAULT_UA, "Referer": self.referer},
            timeout=http.SEARCH_TIMEOUT,
        )
        rows = util.safe_get(data, ["data", "song", "itemlist"])
        hits = []
        for row in (rows or [])[: max(limit, 1)]:
            if not isinstance(row, dict):
                continue
            record = {
                "mid": row.get("mid"),
                "title": row.get("name"),
                "singer": row.get("singer"),
                "album": None,
                "interval": 0,
                "time_public": "",
                "file": {},
                "pay": None,
            }
            hit = self._hit(
                source_id=row.get("mid"),
                title=row.get("name"),
                artist=row.get("singer"),
                album="",
                duration_sec=0,
                cover_url="",
                quality_hint="",
                record=record,
            )
            if hit:
                hits.append(hit)
        return hits

    def search(self, keyword: str, limit: int) -> list:
        hits = self._search_via_musicu(keyword, limit)
        if hits:
            return hits
        return self._search_via_smartbox(keyword, limit)

    # --- resolve ----------------------------------------------------------
    def resolve(self, record: dict, prefer_lossless: bool = True) -> dict:
        record = self._record_json(record)
        song_mid = util.clean_text(record.get("mid") or record.get("songmid"))
        title = record.get("title") or record.get("name")
        if not song_mid or not util.clean_text(title):
            raise SourceError("QQ 音乐歌曲信息不完整，请重新搜索")
        if prefer_lossless:
            qualities = (10, 8, 4, 2)
        else:
            qualities = (8, 4, 10, 2)
        candidates = [lambda quality=quality: _vkeys_candidate(song_mid, quality) for quality in qualities]
        duration = util.to_int(record.get("interval"))
        best = self._probe_best(candidates, prefer_lossless, duration)
        if not best:
            raise SourceError("QQ 音乐该歌曲暂无可用链接（可能为付费/版权受限歌曲）")
        probe, candidate, _rank = best
        lyric, lyric_provider = self.fetch_lyric(record)
        return self._resolved(
            probe,
            candidate,
            source_id=song_mid,
            title=title,
            artist=_singer_names(record.get("singer")),
            album=util.safe_get(record, ["album", "name"]) or util.safe_get(record, ["album", "title"]),
            duration_sec=duration,
            cover_url=_cover_url(record),
            lyric=lyric,
            lyric_provider=lyric_provider,
        )

    # --- lyrics -----------------------------------------------------------
    def fetch_lyric(self, record: dict):
        record = self._record_json(record)
        song_mid = util.clean_text(record.get("mid") or record.get("songmid"))
        if not song_mid:
            return "", ""
        try:
            response = http.get(
                self.LYRIC_URL,
                params={
                    "songmid": song_mid,
                    "g_tk": "5381",
                    "loginUin": "0",
                    "hostUin": "0",
                    "format": "json",
                    "inCharset": "utf8",
                    "outCharset": "utf-8",
                    "platform": "yqq",
                },
                headers={"User-Agent": http.DEFAULT_UA, "Referer": "https://y.qq.com/portal/player.html"},
                timeout=(4, 10),
            )
            response.raise_for_status()
            try:
                data = response.json()
            except Exception:
                text = response.text or ""
                start = text.find("{")
                data = json.loads(text[start:]) if start >= 0 else {}
            encoded = (data or {}).get("lyric") or ""
            if not encoded:
                return "", ""
            raw = base64.b64decode(encoded).decode("utf-8", "ignore")
            text = self._cleanlrc(raw)
            if text.strip():
                return text, "qq"
        except Exception:
            pass
        return "", ""


CLIENT = QQClient()
