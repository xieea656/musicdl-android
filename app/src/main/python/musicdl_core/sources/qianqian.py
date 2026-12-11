"""Qianqian (Baidu Taihe / 91q) catalogue search + deferred resolve.

Adapted and modified for MusicDL Android from upstream musicdl
``musicdl/modules/sources/qianqian.py`` (``QianqianMusicClient`` catalogue
search, md5 request signing, ``_parsewithofficialapiv1`` track-link endpoint and
lyric retrieval).

Upstream: https://github.com/CharlesPikachu/musicdl
Upstream license: PolyForm Noncommercial License 1.0.0 (see NOTICE.md).

Search is a single signed catalogue request.  Resolve asks the official
track-link endpoint for the best rate (3000 = FLAC, 320, 128) and never probes
more than the selected song.
"""

from __future__ import annotations

import hashlib
import time

from .. import http, util
from .base import SourceClient, SourceError


def _artist_names(value) -> str:
    return util.join_artists(value)


class QianqianClient(SourceClient):
    id = "qianqian"
    name = "千千音乐"
    referer = "https://music.91q.com/player"
    APPID = "16073360"
    APP_SECRET = "0b50b02fd0d73a9c4c8c3a781c30845f"
    SEARCH_URL = "https://music.91q.com/v1/search"
    TRACKLINK_URL = "https://music.91q.com/v1/song/tracklink"
    MUSIC_QUALITIES = ("3000", "320", "128", "64")
    HEADERS = {
        "User-Agent": http.DEFAULT_UA,
        "Referer": "https://music.91q.com/player",
        "from": "web",
        "Accept": "*/*",
    }

    def _signed(self, params: dict) -> dict:
        params = {key: str(value) for key, value in params.items()}
        params["timestamp"] = str(int(time.time()))
        joined = "&".join(f"{key}={params[key]}" for key in sorted(params.keys()))
        params["sign"] = hashlib.md5((joined + self.APP_SECRET).encode("utf-8")).hexdigest()
        return params

    # --- search -----------------------------------------------------------
    def search(self, keyword: str, limit: int) -> list:
        data = http.get_json(
            self.SEARCH_URL,
            params=self._signed(
                {"word": keyword, "type": "1", "pageNo": "1", "pageSize": str(max(limit, 1)), "appid": self.APPID}
            ),
            headers=self.HEADERS,
            timeout=http.SEARCH_TIMEOUT,
        )
        rows = util.safe_get(data, ["data", "typeTrack"])
        if not isinstance(rows, list):
            raise SourceError("千千音乐搜索接口返回异常")
        hits = []
        for row in rows[: max(limit, 1)]:
            if not isinstance(row, dict):
                continue
            rates = row.get("allRate") or []
            if "3000" in rates:
                quality_hint = "FLAC"
            elif "320" in rates:
                quality_hint = "320k"
            else:
                quality_hint = ""
            record = {
                key: row.get(key)
                for key in (
                    "TSID",
                    "title",
                    "artist",
                    "albumTitle",
                    "duration",
                    "pic",
                    "releaseDate",
                    "lyric",
                    "allRate",
                    "rateFileInfo",
                    "pay_model",
                    "isVip",
                    "isPaid",
                )
            }
            hit = self._hit(
                source_id=row.get("TSID"),
                title=row.get("title"),
                artist=_artist_names(row.get("artist")),
                album=row.get("albumTitle"),
                duration_sec=row.get("duration"),
                cover_url=row.get("pic") or "",
                year=util.year_from(row.get("releaseDate")),
                quality_hint=quality_hint,
                record=record,
            )
            if hit:
                hits.append(hit)
        return hits

    # --- resolve ----------------------------------------------------------
    def _tracklink_candidate(self, tsid: str, rate: str):
        data = http.get_json(
            self.TRACKLINK_URL,
            params=self._signed({"TSID": tsid, "appid": self.APPID, "rate": rate}),
            headers=self.HEADERS,
            timeout=(5, 12),
        )
        payload = data.get("data") or {}
        url = payload.get("path") or util.safe_get(payload, ["trail_audio_info", "path"], "")
        if not isinstance(url, str) or not url.startswith("http"):
            return None
        return {"url": url, "headers": {"User-Agent": http.DEFAULT_UA, "Referer": self.referer}}

    def resolve(self, record: dict, prefer_lossless: bool = True) -> dict:
        record = self._record_json(record)
        tsid = util.clean_text(record.get("TSID") or record.get("id"))
        title = record.get("title")
        if not tsid or not util.clean_text(title):
            raise SourceError("千千音乐歌曲信息不完整，请重新搜索")
        if prefer_lossless:
            rates = self.MUSIC_QUALITIES
        else:
            rates = ("320", "3000", "128", "64")
        candidates = [lambda rate=rate: self._tracklink_candidate(tsid, rate) for rate in rates]
        duration = util.to_int(record.get("duration"))
        best = self._probe_best(candidates, prefer_lossless, duration)
        if not best:
            raise SourceError("千千音乐该歌曲暂无可用链接（可能为付费/版权受限歌曲）")
        probe, candidate, _rank = best
        lyric, lyric_provider = self.fetch_lyric(record)
        return self._resolved(
            probe,
            candidate,
            source_id=tsid,
            title=title,
            artist=_artist_names(record.get("artist")),
            album=record.get("albumTitle"),
            duration_sec=duration,
            cover_url=record.get("pic") or "",
            lyric=lyric,
            lyric_provider=lyric_provider,
        )

    # --- lyrics -----------------------------------------------------------
    def fetch_lyric(self, record: dict):
        record = self._record_json(record)
        url = util.clean_text(record.get("lyric"))
        if not url.startswith("http"):
            return "", ""
        try:
            response = http.get(url, headers={"User-Agent": http.DEFAULT_UA}, timeout=(4, 10))
            response.raise_for_status()
            response.encoding = "utf-8"
            text = self._cleanlrc(response.text)
            if text.strip():
                return text, "qianqian"
        except Exception:
            pass
        return "", ""


CLIENT = QianqianClient()
