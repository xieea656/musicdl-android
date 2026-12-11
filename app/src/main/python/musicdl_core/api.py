"""Bridge-level API: the JSON payloads consumed by the Kotlin layer.

Adapted and modified for MusicDL Android from upstream musicdl
``musicdl/modules/musicdl.py`` (the ``MusicClient`` orchestration that fans out
searches across sources) and ``musicdl/modules/sources/base.py``.

Upstream: https://github.com/CharlesPikachu/musicdl
Upstream license: PolyForm Noncommercial License 1.0.0 (see NOTICE.md).

The shapes here are pinned by ``docs/bridge-schema.json`` and
``python-tests/test_bridge_contract.py``.  No function raises: every failure is
reported inside the response payload so the Kotlin side never sees a Python
exception.

Search is catalogue-only (one request per source, run in parallel); resolving a
download URL happens only for the song the user picked.
"""

from __future__ import annotations

import json
import time
from concurrent.futures import ThreadPoolExecutor, as_completed

from . import lyrics as lyrics_module
from . import registry, util

MAX_SEARCH_LIMIT = 50
MIN_SEARCH_LIMIT = 1


def _default_resolved() -> dict:
    return {
        "ok": False,
        "message": "",
        "source": "",
        "sourceId": "",
        "title": "",
        "artist": "",
        "album": "",
        "ext": "",
        "qualityLabel": "",
        "bitrateKbps": 0,
        "sampleRateHz": 0,
        "bitDepth": 0,
        "fileSizeBytes": 0,
        "durationSec": 0,
        "downloadUrl": "",
        "headers": {"userAgent": "", "referer": "", "cookies": ""},
        "coverUrl": "",
        "lyric": "",
        "lyricProvider": "",
        "validated": False,
    }


def _describe(exc: Exception) -> str:
    message = str(exc).strip()
    if not message:
        message = type(exc).__name__
    if len(message) > 180:
        message = message[:177] + "..."
    return message


def _normalise_sources(sources):
    """Return ``(known_ids, unknown_ids)`` preserving caller order."""
    if isinstance(sources, str):
        items = [item.strip().lower() for item in sources.split(",") if item.strip()]
    elif isinstance(sources, (list, tuple, set)):
        items = [str(item).strip().lower() for item in sources if str(item).strip()]
    elif sources is None:
        items = []
    else:
        items = []
    if not items:
        items = registry.default_sources()
    known, unknown = [], []
    for item in items:
        if item in registry.CLIENTS:
            if item not in known:
                known.append(item)
        elif item not in unknown:
            unknown.append(item)
    return known, unknown


def _parse_record(raw) -> dict:
    if isinstance(raw, dict):
        return raw
    if isinstance(raw, str) and raw.strip():
        try:
            parsed = json.loads(raw)
        except (TypeError, ValueError):
            return {}
        return parsed if isinstance(parsed, dict) else {}
    return {}


def _clamp_limit(limit) -> int:
    value = util.to_int(limit, 10)
    return max(MIN_SEARCH_LIMIT, min(MAX_SEARCH_LIMIT, value))


def search_all(keyword, sources=None, limit=10) -> dict:
    """Search every requested source's catalogue in parallel (one request each)."""
    started = time.monotonic()
    keyword = util.clean_text(keyword)
    response = {
        "ok": False,
        "keyword": keyword,
        "results": [],
        "errors": [],
        "elapsedMs": 0,
        "message": "",
    }
    if not keyword:
        response["message"] = "搜索关键词为空"
        response["elapsedMs"] = int((time.monotonic() - started) * 1000)
        return response
    limit = _clamp_limit(limit)
    source_ids, unknown = _normalise_sources(sources)
    errors = [{"source": source_id, "message": "未知音乐源 / unknown source"} for source_id in unknown]

    def run_source(source_id):
        client = registry.get_client(source_id)
        try:
            hits = client.search(keyword, limit) or []
            return source_id, hits, None
        except Exception as exc:  # never let one source break the response
            return source_id, [], f"{client.name if client else source_id}搜索失败: {_describe(exc)}"

    results_by_source = {}
    if source_ids:
        with ThreadPoolExecutor(max_workers=min(len(source_ids), 6)) as pool:
            futures = {pool.submit(run_source, source_id): source_id for source_id in source_ids}
            for future in as_completed(futures):
                try:
                    source_id, hits, error = future.result()
                except Exception as exc:  # pragma: no cover - defensive
                    source_id, hits, error = futures[future], [], _describe(exc)
                results_by_source[source_id] = hits
                if error:
                    errors.append({"source": source_id, "message": error})

    ordered = []
    for source_id in source_ids:
        for hit in results_by_source.get(source_id) or []:
            if isinstance(hit, dict) and hit.get("raw"):
                ordered.append(hit)

    succeeded = sum(1 for source_id in source_ids if source_id not in {error["source"] for error in errors})
    response["results"] = ordered
    response["errors"] = errors
    if ordered:
        response["ok"] = True
        response["message"] = f"找到 {len(ordered)} 首歌曲（{succeeded}/{len(source_ids)} 个音乐源成功）"
    elif errors and succeeded == 0:
        response["ok"] = False
        response["message"] = "所有音乐源均搜索失败，请检查网络后重试"
    else:
        response["ok"] = True
        response["message"] = "没有找到匹配的歌曲"
    response["elapsedMs"] = int((time.monotonic() - started) * 1000)
    return response


def resolve_song(payload) -> dict:
    """Resolve one catalogue record into a concrete download URL."""
    payload = payload if isinstance(payload, dict) else {}
    result = _default_resolved()
    source = util.clean_text(payload.get("source")).lower()
    source_id = util.clean_text(payload.get("sourceId"))
    prefer_lossless = payload.get("preferLossless", True) is not False
    result["source"] = source
    result["sourceId"] = source_id
    client = registry.get_client(source)
    if client is None:
        result["message"] = f"不支持的平台: {source or '(空)'}"
        return result
    record = _parse_record(payload.get("raw"))
    if not record:
        if not source_id:
            result["message"] = "缺少歌曲信息，请重新搜索"
            return result
        record = {"id": source_id, "TSID": source_id, "contentId": source_id, "FileHash": source_id, "mid": source_id, "MUSICRID": f"MUSIC_{source_id}"}
    try:
        resolved = client.resolve(record, prefer_lossless=prefer_lossless)
    except Exception as exc:
        result["message"] = _describe(exc)
        return result
    if not isinstance(resolved, dict):
        result["message"] = "解析失败: 平台未返回有效结果"
        return result
    result.update({key: value for key, value in resolved.items() if key in result})
    headers = result.get("headers")
    if not isinstance(headers, dict):
        result["headers"] = {"userAgent": "", "referer": "", "cookies": ""}
    else:
        result["headers"] = {
            "userAgent": util.clean_text(headers.get("userAgent")),
            "referer": util.clean_text(headers.get("referer")),
            "cookies": util.clean_text(headers.get("cookies")),
        }
    if not result.get("downloadUrl"):
        result["message"] = result.get("message") or "平台未返回下载地址"
        return result
    result["ok"] = bool(result.get("validated")) or bool(result.get("downloadUrl"))
    result["message"] = f"已解析: {result.get('qualityLabel') or result.get('ext') or '音频'}"
    return result


def fetch_lyrics(payload) -> dict:
    """Return LRC for a song: platform lyric first, then key-free providers."""
    payload = payload if isinstance(payload, dict) else {}
    source = util.clean_text(payload.get("source")).lower()
    title = util.clean_text(payload.get("title"))
    artist = util.clean_text(payload.get("artist"))
    record = _parse_record(payload.get("raw"))
    response = {"ok": False, "lyrics": "", "provider": "", "message": ""}
    text, provider = "", ""
    client = registry.get_client(source)
    if client is not None and record:
        try:
            text, provider = client.fetch_lyric(record)
        except Exception:
            text, provider = "", ""
    if not lyrics_module.has_lyric_content(text):
        try:
            text, provider = lyrics_module.fallback_lyrics(title, artist)
        except Exception:
            text, provider = "", ""
    if lyrics_module.has_lyric_content(text):
        response.update(ok=True, lyrics=text, provider=provider or "unknown", message="已获取歌词")
    else:
        response["message"] = "未找到该歌曲的歌词"
    return response
