"""Chaquopy bridge: the only module imported from Kotlin.

Every function takes and returns plain strings/JSON so the Kotlin side never
depends on Python object semantics.  The contract is documented in
``docs/bridge-schema.json`` and enforced by ``scripts/verify_consistency.py``.

Functions exposed to Kotlin (called through ``bridge.<name>``)::

    version() -> str                       "musicdl_core 0.2.0"
    probe_sources() -> json                list[SourceInfo]
    search(keyword, sources, limit) -> json               SearchResponse
    resolve(payload_json) -> json                         ResolvedSong
    fetch_lyrics(payload_json) -> json                    LyricsResponse
    tag_audio(payload_json) -> json                       TagAudioResponse

Adapted and modified for MusicDL Android from upstream musicdl
``musicdl/modules/musicdl.py`` (public client facade).  Upstream license:
PolyForm Noncommercial License 1.0.0 (see NOTICE.md).
"""

import json
import traceback


def _dumps(payload):
    return json.dumps(payload, ensure_ascii=False)


def _error(message):
    return {"ok": False, "message": str(message)}


def version():
    try:
        from musicdl_core import __version__

        return "musicdl_core {}".format(__version__)
    except Exception:  # pragma: no cover - defensive, never raise into Kotlin
        return "musicdl_core unknown"


def probe_sources():
    """Return the list of supported sources and what each one can provide."""
    try:
        from musicdl_core.registry import source_infos

        return _dumps(source_infos())
    except Exception:
        traceback.print_exc()
        return _dumps([])


def search(keyword, sources, limit):
    """Search all requested sources' catalogues (no per-song URL probing)."""
    try:
        from musicdl_core.api import search_all

        return _dumps(search_all(keyword=keyword, sources=sources, limit=limit))
    except Exception as exc:  # pragma: no cover - defensive
        traceback.print_exc()
        return _dumps(_error(exc))


def resolve(payload):
    """Resolve the selected catalogue record into a download URL."""
    try:
        from musicdl_core.api import resolve_song

        return _dumps(resolve_song(json.loads(payload)))
    except Exception as exc:  # pragma: no cover - defensive
        traceback.print_exc()
        return _dumps(_error(exc))


def fetch_lyrics(payload):
    """Return LRC text for a song (platform lyric, then public providers)."""
    try:
        from musicdl_core.api import fetch_lyrics as _fetch_lyrics

        return _dumps(_fetch_lyrics(json.loads(payload)))
    except Exception as exc:  # pragma: no cover - defensive
        traceback.print_exc()
        return _dumps(_error(exc))


def tag_audio(payload):
    """Embed metadata/cover/lyrics with mutagen; the audio stream is untouched."""
    try:
        from musicdl_core.tagger import tag_audio as _tag_audio

        return _dumps(_tag_audio(json.loads(payload)))
    except Exception as exc:  # pragma: no cover - defensive
        traceback.print_exc()
        return _dumps(_error(exc))
