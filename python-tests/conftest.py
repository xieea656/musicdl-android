"""Test bootstrap: expose the on-device Python sources to pytest.

The Python code that ships in the APK lives in app/src/main/python; the same
code is imported here so CI can unit-test it on a normal CPython (3.12).

Everything in this suite runs **offline**.  An autouse fixture blocks the shared
HTTP layer and the audio probe, so a missing mock fails loudly instead of
reaching the network.  Tests that need canned responses use the helpers below
(``install_http_fakes`` / ``make_probe``) with the recorded fixtures in
``python-tests/fixtures/``.
"""

import json
import sys
from pathlib import Path

import pytest
import requests

ROOT = Path(__file__).resolve().parents[1]
PY_SRC = ROOT / "app" / "src" / "main" / "python"
FIXTURES = Path(__file__).resolve().parent / "fixtures"

if str(PY_SRC) not in sys.path:
    sys.path.insert(0, str(PY_SRC))


# --- fixture loading ------------------------------------------------------
def load_fixture(name):
    """Load a recorded JSON response from ``python-tests/fixtures``."""
    return json.loads((FIXTURES / name).read_text(encoding="utf-8"))


def load_fixture_text(name):
    return (FIXTURES / name).read_text(encoding="utf-8")


def load_fixture_bytes(name):
    import base64

    return base64.b64decode(load_fixture(name)["base64"])


# --- fake requests objects ------------------------------------------------
class FakeResponse:
    """Minimal ``requests.Response`` stand-in used by the mocked HTTP layer."""

    def __init__(
        self,
        json_data=None,
        *,
        text=None,
        content=None,
        status_code=200,
        headers=None,
        url="http://fake.local/resource",
    ):
        self._json = json_data
        if text is None and content is None and json_data is not None:
            text = json.dumps(json_data, ensure_ascii=False)
        if content is not None:
            self.content = content if isinstance(content, bytes) else str(content).encode("utf-8")
            self.text = text if text is not None else self.content.decode("utf-8", "ignore")
        else:
            self.text = text if text is not None else ""
            self.content = self.text.encode("utf-8")
        self.status_code = status_code
        self.headers = headers or {}
        self.url = url
        self.encoding = None

    def json(self):
        if self._json is None:
            raise ValueError("no JSON body")
        return self._json

    def raise_for_status(self):
        if self.status_code >= 400:
            raise requests.HTTPError("HTTP {}".format(self.status_code))

    def iter_content(self, chunk_size=4096):
        for start in range(0, len(self.content), chunk_size):
            yield self.content[start : start + chunk_size]

    def close(self):
        pass


class FakeSession:
    def __init__(self, response):
        self.response = response

    def get(self, *args, **kwargs):
        return self.response

    def head(self, *args, **kwargs):
        return self.response

    def post(self, *args, **kwargs):
        return self.response

    def request(self, *args, **kwargs):
        return self.response

    def close(self):
        pass


# --- fake audio probe -----------------------------------------------------
def fake_probe_result(*, ok=True, url="", ext="", size_bytes=0, bitrate=0, sample_rate=0, bit_depth=0):
    from musicdl_core import audio

    return audio.ProbeResult(
        ok=ok,
        url=url,
        finalUrl=url,
        ext=ext,
        sizeBytes=size_bytes,
        bitrateKbps=bitrate,
        sampleRateHz=sample_rate,
        bitDepth=bit_depth,
        contentType="",
        method="GET",
        codec=ext,
    )


def url_quality_probe(url, *_args, **_kwargs):
    """Default fake probe: infer quality from the URL suffix only."""
    from musicdl_core import audio

    ext = audio.ext_from_url(url)
    if ext == "flac":
        return fake_probe_result(url=url, ext="flac", size_bytes=55_397_039, bitrate=1647, sample_rate=44100, bit_depth=24)
    if ext == "mp3":
        bitrate = 320 if ("320" in url) else 128
        return fake_probe_result(url=url, ext="mp3", size_bytes=10_831_725 if bitrate == 320 else 4_317_292, bitrate=bitrate, sample_rate=44100)
    if ext in ("m4a", "ogg", "wav"):
        return fake_probe_result(url=url, ext=ext, size_bytes=4_000_000, bitrate=256, sample_rate=44100)
    return fake_probe_result(ok=False, url=url)


def make_probe(url_map=None, default=None):
    """Build a fake ``audio.probe_audio`` driven by URL fragments.

    ``url_map`` maps a URL fragment to a dict of ``fake_probe_result`` kwargs
    (``ext``, ``size_bytes``, ``bitrate``, ...).  Unmatched URLs fall back to
    ``default`` (a dict) or the suffix-based ``url_quality_probe``.
    """
    mapping = url_map or {}

    def _probe(url, headers=None, timeout=None, duration_sec=0):
        for fragment, spec in mapping.items():
            if fragment in url:
                return fake_probe_result(url=url, **spec)
        if default is not None:
            return fake_probe_result(url=url, **default)
        return url_quality_probe(url)

    return _probe


# --- fake shared HTTP layer ----------------------------------------------
def _response_for(value):
    if isinstance(value, FakeResponse):
        return value
    if isinstance(value, dict) or isinstance(value, list):
        return FakeResponse(value)
    if isinstance(value, bytes):
        return FakeResponse(content=value)
    if isinstance(value, str):
        return FakeResponse(text=value)
    raise AssertionError("unsupported fake response value: {!r}".format(value))


def install_http_fakes(monkeypatch, *, json_map=None, text_map=None, response_map=None):
    """Patch ``musicdl_core.http`` helpers with fragment -> canned data maps.

    A map value that is an Exception instance is raised, which lets a test
    exercise a failing fallback step.  Any unmapped URL raises AssertionError
    so accidental live calls can never slip through in CI.
    """
    from musicdl_core import http

    json_map = dict(json_map or {})
    text_map = dict(text_map or {})
    response_map = dict(response_map or {})

    def _lookup(mapping, url):
        for fragment, value in mapping.items():
            if fragment in url:
                if isinstance(value, Exception):
                    raise value
                return value
        raise AssertionError("unexpected HTTP call in unit test: {}".format(url))

    def _fake_json_get(url, **kwargs):
        return _lookup(json_map, url)

    def _fake_json_post(url, **kwargs):
        return _lookup(json_map, url)

    def _fake_text_get(url, **kwargs):
        return _lookup(text_map, url)

    def _fake_text_post(url, **kwargs):
        return _lookup(text_map, url)

    def _fake_get(url, **kwargs):
        mapping = response_map or json_map
        return _response_for(_lookup(mapping, url))

    def _fake_post(url, **kwargs):
        mapping = response_map or json_map
        return _response_for(_lookup(mapping, url))

    monkeypatch.setattr(http, "get_json", _fake_json_get)
    monkeypatch.setattr(http, "post_json", _fake_json_post)
    monkeypatch.setattr(http, "get_text", _fake_text_get)
    monkeypatch.setattr(http, "post_text", _fake_text_post)
    monkeypatch.setattr(http, "get", _fake_get)
    monkeypatch.setattr(http, "post", _fake_post)


# --- offline guard --------------------------------------------------------
@pytest.fixture(autouse=True)
def offline_http(monkeypatch):
    """Fail fast instead of touching the network from any test."""
    from musicdl_core import audio, http

    def _blocked(*args, **kwargs):
        raise requests.ConnectionError("network disabled in unit tests")

    monkeypatch.setattr(http, "request", _blocked)
    # audio.probe_audio talks to http.session() directly; blocking the session
    # makes it degrade to ok=False without reaching a socket.
    monkeypatch.setattr(http, "session", _blocked)
