"""Common base class for the six catalogue clients.

Adapted and modified for MusicDL Android from upstream musicdl
``musicdl/modules/sources/base.py`` (``BaseMusicClient``) and the per-source
``_parsewithofficialapiv1`` / ``_parsewiththirdpartapis`` dispatch pattern.

Upstream: https://github.com/CharlesPikachu/musicdl
Upstream license: PolyForm Noncommercial License 1.0.0 (see NOTICE.md).

The Android engine deliberately differs from upstream in two places:

* ``search`` is catalogue-only: exactly one request per source, no per-song
  URL probing, lyric fetching or quality testing.  Hits carry an opaque
  ``raw`` record that later feeds ``resolve`` (the deferred-resolve pattern
  also used by musicdl-web).
* ``resolve`` probes only the handful of candidate URLs the source can offer
  and returns the best-ranked one under the app's quality policy.
"""

from __future__ import annotations

from .. import audio, http, util


class SourceError(Exception):
    """Raised by a client when a source cannot fulfil a request."""


class SourceClient:
    id = ""
    name = ""
    #: Referer sent with download/probe requests (some CDNs require it).
    referer = ""
    #: Optional extra download headers.
    download_headers = {}
    #: Extra headers used for the catalogue search request.
    search_headers = {}

    # --- interface --------------------------------------------------------
    def search(self, keyword: str, limit: int) -> list:
        """Return catalogue hits; exactly one HTTP request."""
        raise NotImplementedError

    def resolve(self, record: dict, prefer_lossless: bool = True) -> dict:
        """Turn one catalogue record into a downloadable result dict."""
        raise NotImplementedError

    def fetch_lyric(self, record: dict):
        """Return ``(lrc_text, provider)`` or ``("", "")``; never raises."""
        return "", ""

    # --- helpers ----------------------------------------------------------
    def _headers(self, extra=None) -> dict:
        headers = {"User-Agent": http.DEFAULT_UA, "Accept": "*/*"}
        if self.referer:
            headers["Referer"] = self.referer
        headers.update(self.download_headers or {})
        headers.update(extra or {})
        return headers

    def _download_header_payload(self) -> dict:
        return {
            "userAgent": http.DEFAULT_UA,
            "referer": self.referer or "",
            "cookies": "",
        }

    def _hit(
        self,
        source_id,
        title,
        artist="",
        album="",
        duration_sec=0,
        cover_url="",
        year="",
        quality_hint="",
        record=None,
    ) -> dict:
        """Build one SearchHit dict (raw record serialised for the bridge)."""
        source_id = util.clean_text(source_id)
        title = util.clean_text(title)
        if not source_id or not title:
            return {}
        return {
            "id": f"{self.id}:{source_id}",
            "source": self.id,
            "sourceId": source_id,
            "title": title,
            "artist": util.clean_text(artist) or "未知歌手",
            "album": util.clean_text(album) or "",
            "durationSec": max(0, util.to_int(duration_sec)),
            "coverUrl": cover_url or "",
            "year": year or "",
            "qualityHint": quality_hint or "",
            "raw": util.compact_json(record if record is not None else {"id": source_id}),
        }

    def _probe_best(self, candidates: list, prefer_lossless: bool, duration_sec: int = 0):
        """Probe candidate URLs in order and return the best-ranked probe.

        ``candidates`` is a list of ``{"url": str, "headers": dict}`` dicts or
        zero-argument callables returning such a dict (or ``None``).  Callables
        are only invoked when the previous candidates were not good enough, so
        expensive resolve requests stay lazy.  The function stops at the first
        candidate that reaches the target quality rank; otherwise it returns
        the best candidate seen so far.  Returns ``(probe, candidate, rank)``
        or ``None``.
        """
        target = audio.target_rank(prefer_lossless)
        best = None
        best_rank = -1
        seen = set()
        for candidate in candidates:
            if callable(candidate):
                try:
                    candidate = candidate()
                except Exception:
                    continue
            if not candidate:
                continue
            url = (candidate.get("url") or "").strip()
            if not url.startswith("http") or url in seen:
                continue
            seen.add(url)
            probe = audio.probe_audio(
                url,
                headers=candidate.get("headers") or self._headers(),
                timeout=candidate.get("timeout") or (5, 12),
                duration_sec=duration_sec,
            )
            if not probe.get("ok"):
                continue
            rank = audio.quality_rank(probe.get("ext", ""), probe.get("bitrateKbps", 0))
            if rank > best_rank:
                best, best_rank = (probe, candidate, rank), rank
            if rank >= target:
                break
        return best

    def _resolved(
        self,
        probe,
        candidate,
        source_id,
        title,
        artist="",
        album="",
        duration_sec=0,
        cover_url="",
        lyric="",
        lyric_provider="",
    ) -> dict:
        """Build the ResolvedSong payload shared by every source."""
        duration = util.to_int(duration_sec)
        bitrate = util.to_int(probe.get("bitrateKbps"))
        return {
            "source": self.id,
            "sourceId": util.clean_text(source_id),
            "title": util.clean_text(title),
            "artist": util.clean_text(artist) or "未知歌手",
            "album": util.clean_text(album),
            "ext": probe.get("ext", ""),
            "qualityLabel": audio.quality_label(probe.get("ext", ""), bitrate),
            "bitrateKbps": bitrate,
            "sampleRateHz": util.to_int(probe.get("sampleRateHz")),
            "bitDepth": util.to_int(probe.get("bitDepth")),
            "fileSizeBytes": util.to_int(probe.get("sizeBytes")),
            "durationSec": duration,
            "downloadUrl": probe.get("finalUrl") or probe.get("url") or "",
            "headers": self._download_header_payload(),
            "coverUrl": cover_url or "",
            "lyric": lyric or "",
            "lyricProvider": lyric_provider or "",
            "validated": bool(probe.get("ok")),
        }

    def _cleanlrc(self, text) -> str:
        from ..lyrics import cleanlrc

        return cleanlrc(text)

    def _record_json(self, record) -> dict:
        if isinstance(record, dict):
            return record
        return {}
