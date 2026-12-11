"""Source registry, availability metadata and the app-wide quality policy.

Adapted and modified for MusicDL Android from upstream musicdl
``musicdl/modules/sources/__init__.py`` / ``BaseMusicClient`` quality handling.

Upstream: https://github.com/CharlesPikachu/musicdl
Upstream license: PolyForm Noncommercial License 1.0.0 (see NOTICE.md).

Unlike upstream, the Android engine does not run "every parser for every song"
during search.  Search is catalogue-only; this registry resolves a source id to
the client that can search the catalogue and later resolve one selected record.
"""

from __future__ import annotations

from . import audio
from .sources import kugou, kuwo, migu, netease, qianqian, qq

SOURCE_ORDER = ("kuwo", "kugou", "netease", "qianqian", "migu", "qq")

CLIENTS = {
    kuwo.CLIENT.id: kuwo.CLIENT,
    kugou.CLIENT.id: kugou.CLIENT,
    netease.CLIENT.id: netease.CLIENT,
    qianqian.CLIENT.id: qianqian.CLIENT,
    migu.CLIENT.id: migu.CLIENT,
    qq.CLIENT.id: qq.CLIENT,
}

SOURCE_NAMES = {
    kuwo.CLIENT.id: kuwo.CLIENT.name,
    kugou.CLIENT.id: kugou.CLIENT.name,
    netease.CLIENT.id: netease.CLIENT.name,
    qianqian.CLIENT.id: qianqian.CLIENT.name,
    migu.CLIENT.id: migu.CLIENT.name,
    qq.CLIENT.id: qq.CLIENT.name,
}

# Notes surfaced by ``probe_sources``; they describe the live behaviour the app
# can expect today, not hard capabilities.
SOURCE_NOTES = {
    "kuwo": "Lossless FLAC usually available from the official mobile endpoint.",
    "kugou": "Lossless/320k tracks need a VIP account; free tracks resolve to 128k MP3.",
    "netease": "Official endpoint serves up to 320k MP3; lossless falls back to a mirror.",
    "qianqian": "Official endpoint serves FLAC when the track is downloadable.",
    "migu": "Official endpoint serves 320k MP3 for free tracks; lossless needs VIP.",
    "qq": "Catalogue works; downloads resolve through a public vkey mirror (off by default).",
}

SOURCE_CAPABILITIES = {
    "kuwo": ["search", "resolve", "lyrics", "cover"],
    "kugou": ["search", "resolve", "lyrics", "cover"],
    "netease": ["search", "resolve", "lyrics", "cover"],
    "qianqian": ["search", "resolve", "lyrics", "cover"],
    "migu": ["search", "resolve", "lyrics", "cover"],
    "qq": ["search", "resolve", "lyrics", "cover"],
}


def get_client(source_id):
    """Return the client for ``source_id`` or ``None`` when unknown."""
    return CLIENTS.get(str(source_id or "").strip().lower())


def source_infos() -> list:
    """Payload for ``probe_sources`` (list of SourceInfo dicts)."""
    infos = []
    for source_id in SOURCE_ORDER:
        client = CLIENTS[source_id]
        infos.append(
            {
                "id": source_id,
                "name": client.name,
                "capabilities": list(SOURCE_CAPABILITIES.get(source_id, [])),
                "notes": SOURCE_NOTES.get(source_id, ""),
            }
        )
    return infos


def default_sources() -> list:
    """Sources used when the caller does not pass an explicit list."""
    return list(SOURCE_ORDER)


# --- quality policy -------------------------------------------------------
# lossless (flac/ape/wav/alac/...)  >  high-bitrate lossy (>=256 kbps)
# >  standard lossy.  A resolve attempt collects the best candidate it can
# find and stops as soon as it reaches the target rank.

quality_rank = audio.quality_rank
quality_label = audio.quality_label
target_rank = audio.target_rank
RANK_LOSSLESS = audio.RANK_LOSSLESS
RANK_HIGH = audio.RANK_HIGH
RANK_STANDARD = audio.RANK_STANDARD


def is_lossless(ext: str, codec: str = "") -> bool:
    return quality_rank(ext, 0, codec) == RANK_LOSSLESS
