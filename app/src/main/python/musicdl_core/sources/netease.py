"""Netease Cloud Music catalogue search + deferred resolve.

Adapted and modified for MusicDL Android from upstream musicdl:

- ``musicdl/modules/sources/netease.py`` (``NeteaseMusicClient`` catalogue
  search, ``_parsewithofficialapiv1`` eapi player URL, third-party fallbacks,
  lyric retrieval)

Upstream: https://github.com/CharlesPikachu/musicdl
Upstream license: PolyForm Noncommercial License 1.0.0 (see NOTICE.md).

The upstream resolve path encrypts an eapi payload with pycryptodome /
cryptography, which the Android runtime does not ship.  However the legacy
``api/song/enhance/player/url`` endpoint still returns a playable URL without
encryption (up to 320k MP3 for freely playable tracks).  Lossless audio is
attempted through a public mirror first when the user prefers lossless.
"""

from __future__ import annotations

from .. import http, util
from .base import SourceClient, SourceError


def _artist_names(value) -> str:
    return util.join_artists(value)


def _official_candidate(song_id):
    data = http.post_json(
        "https://music.163.com/api/song/enhance/player/url",
        data={"ids": f"[{song_id}]", "br": 999000},
        headers={"User-Agent": http.DEFAULT_UA, "Referer": "https://music.163.com/"},
        timeout=(5, 12),
    )
    items = data.get("data")
    if not isinstance(items, list) or not items:
        return None
    item = items[0]
    if not isinstance(item, dict):
        return None
    url = item.get("url") or ""
    if not isinstance(url, str) or not url.startswith("http"):
        return None
    return {"url": url, "headers": {"User-Agent": http.DEFAULT_UA, "Referer": "https://music.163.com/"}}


def _mirror_byfuns(song_id):
    text = http.get_text(
        "https://api.byfuns.top/1/",
        params={"id": song_id, "level": "lossless", "type": "json"},
        headers={"User-Agent": http.DEFAULT_UA},
        timeout=(6, 15),
    ).strip()
    url = text
    if text.startswith("{"):
        try:
            import json

            parsed = json.loads(text)
            url = util.safe_get(parsed, ["data", "url"], "") or util.safe_get(parsed, ["url"], "") or ""
        except Exception:
            url = ""
    if not isinstance(url, str) or not url.startswith("http"):
        return None
    return {"url": url, "headers": {"User-Agent": http.DEFAULT_UA}}


def _mirror_haitangw(song_id):
    data = http.get_json(
        "https://musicapi.haitangw.net/music/wy.php",
        params={"id": song_id, "level": "lossless", "type": "json"},
        headers={"User-Agent": http.DEFAULT_UA},
        timeout=(6, 15),
    )
    url = util.safe_get(data, ["data", "url"], "")
    if not isinstance(url, str) or not url.startswith("http"):
        return None
    return {"url": url, "headers": {"User-Agent": http.DEFAULT_UA}}


class NeteaseClient(SourceClient):
    id = "netease"
    name = "网易云音乐"
    referer = "https://music.163.com/"
    SEARCH_URL = "https://music.163.com/api/cloudsearch/pc"
    LYRIC_URL = "https://interface3.music.163.com/api/song/lyric"

    # --- search -----------------------------------------------------------
    def search(self, keyword: str, limit: int) -> list:
        data = http.post_json(
            self.SEARCH_URL,
            data={"s": keyword, "type": 1, "limit": max(limit, 1), "offset": 0},
            headers={"User-Agent": http.DEFAULT_UA, "Referer": self.referer},
            timeout=http.SEARCH_TIMEOUT,
        )
        rows = util.safe_get(data, ["result", "songs"])
        if not isinstance(rows, list):
            raise SourceError("网易云搜索接口返回异常")
        hits = []
        for row in rows[: max(limit, 1)]:
            if not isinstance(row, dict):
                continue
            privilege = row.get("privilege") or {}
            max_level = str(privilege.get("maxBrLevel") or "")
            if max_level in ("hires", "lossless", "sky", "jymaster"):
                quality_hint = "FLAC"
            elif max_level == "exhigh" or util.to_int(privilege.get("maxbr")) >= 320000:
                quality_hint = "320k"
            else:
                quality_hint = ""
            record = {
                "id": row.get("id"),
                "name": row.get("name"),
                "ar": row.get("ar") or row.get("artists"),
                "al": row.get("al") or row.get("album"),
                "dt": row.get("dt") or row.get("duration"),
                "publishTime": row.get("publishTime"),
                "fee": row.get("fee"),
                "privilege": {
                    "maxBrLevel": privilege.get("maxBrLevel"),
                    "maxbr": privilege.get("maxbr"),
                    "fl": privilege.get("fl"),
                    "dl": privilege.get("dl"),
                },
                "hr": util.safe_get(row, ["hr", "br"]),
                "sq": util.safe_get(row, ["sq", "br"]),
            }
            hit = self._hit(
                source_id=row.get("id"),
                title=row.get("name"),
                artist=_artist_names(row.get("ar") or row.get("artists")),
                album=util.safe_get(row, ["al", "name"]) or util.safe_get(row, ["album", "name"]),
                duration_sec=util.to_int(row.get("dt") or row.get("duration")) // 1000,
                cover_url=util.safe_get(row, ["al", "picUrl"]) or util.safe_get(row, ["album", "picUrl"]) or "",
                year=util.year_from(row.get("publishTime")),
                quality_hint=quality_hint,
                record=record,
            )
            if hit:
                hits.append(hit)
        return hits

    # --- resolve ----------------------------------------------------------
    def resolve(self, record: dict, prefer_lossless: bool = True) -> dict:
        record = self._record_json(record)
        song_id = util.clean_text(record.get("id"))
        title = record.get("name")
        if not song_id or not util.clean_text(title):
            raise SourceError("网易云歌曲信息不完整，请重新搜索")
        duration = util.to_int(record.get("dt")) // 1000
        official = lambda: _official_candidate(song_id)
        byfuns = lambda: _mirror_byfuns(song_id)
        haitangw = lambda: _mirror_haitangw(song_id)
        if prefer_lossless:
            candidates = [byfuns, official, haitangw]
        else:
            candidates = [official, byfuns, haitangw]
        best = self._probe_best(candidates, prefer_lossless, duration)
        if not best:
            raise SourceError("网易云该歌曲暂无可用链接（可能为付费/版权受限歌曲）")
        probe, candidate, _rank = best
        lyric, lyric_provider = self.fetch_lyric(record)
        return self._resolved(
            probe,
            candidate,
            source_id=song_id,
            title=title,
            artist=_artist_names(record.get("ar") or record.get("artists")),
            album=util.safe_get(record, ["al", "name"]),
            duration_sec=duration,
            cover_url=util.safe_get(record, ["al", "picUrl"]) or "",
            lyric=lyric,
            lyric_provider=lyric_provider,
        )

    # --- lyrics -----------------------------------------------------------
    def fetch_lyric(self, record: dict):
        record = self._record_json(record)
        song_id = util.clean_text(record.get("id"))
        if not song_id:
            return "", ""
        try:
            data = http.post_json(
                self.LYRIC_URL,
                data={
                    "id": song_id,
                    "cp": "false",
                    "tv": "0",
                    "lv": "0",
                    "rv": "0",
                    "kv": "0",
                    "yv": "0",
                    "ytv": "0",
                    "yrv": "0",
                },
                headers={"User-Agent": http.DEFAULT_UA, "Referer": self.referer},
                timeout=(4, 10),
            )
            text = self._cleanlrc(util.safe_get(data, ["lrc", "lyric"], "") or "")
            if text.strip():
                return text, "netease"
        except Exception:
            pass
        return "", ""


CLIENT = NeteaseClient()
