"""Unit tests for the source registry and the app-wide quality policy."""

import pytest

from musicdl_core import SOURCE_IDS, SOURCE_NAMES, registry


def test_registry_covers_every_declared_source():
    assert tuple(registry.CLIENTS.keys()) == SOURCE_IDS
    assert registry.SOURCE_ORDER == SOURCE_IDS
    assert set(registry.SOURCE_NAMES) == set(SOURCE_IDS)


def test_source_ids_and_names_are_consistent():
    for source_id in SOURCE_IDS:
        assert registry.SOURCE_NAMES[source_id] == registry.CLIENTS[source_id].name
        assert registry.CLIENTS[source_id].id == source_id


def test_get_client_is_case_insensitive():
    assert registry.get_client("kuwo") is registry.CLIENTS["kuwo"]
    assert registry.get_client(" KuWo ") is registry.CLIENTS["kuwo"]
    assert registry.get_client("napster") is None
    assert registry.get_client(None) is None


def test_default_sources_lists_all_six():
    assert registry.default_sources() == list(SOURCE_IDS)


def test_source_infos_have_the_bridge_shape():
    infos = registry.source_infos()
    assert len(infos) == len(SOURCE_IDS)
    assert [info["id"] for info in infos] == list(SOURCE_IDS)
    for info in infos:
        assert set(info) == {"id", "name", "capabilities", "notes"}
        assert info["name"]
        assert "search" in info["capabilities"]
        assert "resolve" in info["capabilities"]
        assert "lyrics" in info["capabilities"]
        assert isinstance(info["notes"], str)


@pytest.mark.parametrize(
    ("ext", "expected"),
    [
        ("flac", registry.RANK_LOSSLESS),
        ("ape", registry.RANK_LOSSLESS),
        ("wav", registry.RANK_LOSSLESS),
        ("MP3", registry.RANK_HIGH if False else registry.RANK_STANDARD),
    ],
)
def test_quality_rank_reexport(ext, expected):
    # mp3 without bitrate information ranks as standard quality.
    assert registry.quality_rank(ext, 0) == expected


def test_is_lossless():
    assert registry.is_lossless("flac") is True
    assert registry.is_lossless("mp3", "mp3") is False
    assert registry.is_lossless("m4a", "alac") is True
    assert registry.quality_label("flac", 1647) == "FLAC 无损"
    assert registry.target_rank(True) == registry.RANK_LOSSLESS
    assert registry.target_rank(False) == registry.RANK_HIGH
