"""Shared HTTP plumbing for the embedded engine.

Adapted and modified for MusicDL Android from upstream musicdl:

- ``musicdl/modules/utils/misc.py`` (``resp2json``, session/timeout handling)
- ``musicdl/modules/sources/base.py`` (``BaseMusicClient`` session setup)

Upstream: https://github.com/CharlesPikachu/musicdl
Upstream license: PolyForm Noncommercial License 1.0.0 (see NOTICE.md).

Only the pieces needed by the Android engine are kept: a shared requests
session with a desktop UA, sane connect/read timeouts, gzip handling, a small
retry policy and tolerant JSON/text helpers. No proxies, curl_cffi, free-proxy
rotation or per-source logging is included.
"""

from __future__ import annotations

import json
import threading

import requests
from requests.adapters import HTTPAdapter
from urllib3.util.retry import Retry

# Desktop UA is required by several CN catalogue endpoints and by CDNs that
# reject the Python/requests default UA.
DEFAULT_UA = (
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
    "(KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36"
)

# (connect, read) timeouts. Search stays snappy; resolve may need a little
# more read time for the third-party mirrors.
DEFAULT_TIMEOUT = (5, 10)
SEARCH_TIMEOUT = (4, 8)

_thread_local = threading.local()


def _new_session() -> requests.Session:
    session = requests.Session()
    session.headers.update(
        {
            "User-Agent": DEFAULT_UA,
            "Accept-Encoding": "gzip, deflate",
            "Accept": "*/*",
            "Connection": "keep-alive",
        }
    )
    retry = Retry(
        total=2,
        connect=2,
        read=1,
        backoff_factor=0.2,
        status_forcelist=(429, 500, 502, 503, 504),
        allowed_methods=frozenset({"GET", "HEAD", "POST"}),
        raise_on_status=False,
    )
    adapter = HTTPAdapter(max_retries=retry, pool_connections=6, pool_maxsize=6)
    session.mount("http://", adapter)
    session.mount("https://", adapter)
    return session


def session() -> requests.Session:
    """Return this thread's reusable session (one per thread, cheap)."""
    current = getattr(_thread_local, "session", None)
    if current is None:
        current = _new_session()
        _thread_local.session = current
    return current


def reset_session() -> None:
    """Drop the thread's session (used by tests and after fatal errors)."""
    current = getattr(_thread_local, "session", None)
    if current is not None:
        try:
            current.close()
        except Exception:
            pass
    _thread_local.session = None


def request(method: str, url: str, *, timeout=None, headers=None, **kwargs) -> requests.Response:
    """Perform one HTTP request with the shared session and default timeout."""
    merged = dict(headers or {})
    response = session().request(
        method,
        url,
        timeout=timeout or DEFAULT_TIMEOUT,
        headers=merged,
        **kwargs,
    )
    return response


def get(url: str, *, params=None, headers=None, timeout=None, **kwargs) -> requests.Response:
    return request("GET", url, params=params, headers=headers, timeout=timeout, **kwargs)


def post(url: str, *, data=None, params=None, headers=None, timeout=None, **kwargs) -> requests.Response:
    return request("POST", url, data=data, params=params, headers=headers, timeout=timeout, **kwargs)


def _parse_json(response: requests.Response):
    try:
        return response.json()
    except Exception:
        pass
    # Some endpoints prepend a JSONP wrapper: ``callback({...})``.
    text = (response.text or "").strip()
    if text.startswith("{") or text.startswith("["):
        try:
            return json.loads(text)
        except Exception:
            return None
    start = min((pos for pos in (text.find("{"), text.find("[")) if pos >= 0), default=-1)
    if start >= 0:
        try:
            return json.loads(text[start:])
        except Exception:
            return None
    return None


def get_json(url: str, *, params=None, headers=None, timeout=None, **kwargs) -> dict:
    """GET and return parsed JSON (``{}`` when the body is not JSON)."""
    response = get(url, params=params, headers=headers, timeout=timeout or SEARCH_TIMEOUT, **kwargs)
    response.raise_for_status()
    parsed = _parse_json(response)
    return parsed if isinstance(parsed, dict) else {}


def post_json(url: str, *, data=None, params=None, headers=None, timeout=None, **kwargs) -> dict:
    response = post(url, data=data, params=params, headers=headers, timeout=timeout or SEARCH_TIMEOUT, **kwargs)
    response.raise_for_status()
    parsed = _parse_json(response)
    return parsed if isinstance(parsed, dict) else {}


def get_text(url: str, *, params=None, headers=None, timeout=None, **kwargs) -> str:
    response = get(url, params=params, headers=headers, timeout=timeout or DEFAULT_TIMEOUT, **kwargs)
    response.raise_for_status()
    return response.text or ""


def post_text(url: str, *, data=None, params=None, headers=None, timeout=None, **kwargs) -> str:
    response = post(url, data=data, params=params, headers=headers, timeout=timeout or DEFAULT_TIMEOUT, **kwargs)
    response.raise_for_status()
    return response.text or ""


def get_bytes(url: str, *, params=None, headers=None, timeout=None, limit: int = 65536, **kwargs) -> bytes:
    """GET only the first ``limit`` bytes (used for audio sniffing)."""
    response = get(
        url,
        params=params,
        headers={**(headers or {}), "Range": f"bytes=0-{max(int(limit) - 1, 0)}"},
        timeout=timeout or DEFAULT_TIMEOUT,
        stream=True,
        **kwargs,
    )
    try:
        response.raise_for_status()
        chunks = []
        total = 0
        for chunk in response.iter_content(4096):
            if not chunk:
                continue
            chunks.append(chunk)
            total += len(chunk)
            if total >= limit:
                break
        return b"".join(chunks)[:limit]
    finally:
        try:
            response.close()
        except Exception:
            pass
