"""MusicDL Android embedded Python engine.

Adapted and modified from the musicdl project by CharlesPikachu
(https://github.com/CharlesPikachu/musicdl, PolyForm Noncommercial License
1.0.0).  Only the catalogue search / deferred resolve / lyrics / tagging pieces
needed by the Android app are kept; the CLI, rich terminal UI and optional
third-party dependencies were removed.  See NOTICE.md at the repository root.

Public bridge functions live in ``musicdl_core.api`` and are re-exported by the
top-level ``bridge`` module that Kotlin calls through Chaquopy.
"""

__version__ = "0.2.0"

SOURCE_IDS = ("kuwo", "kugou", "netease", "qianqian", "migu", "qq")

SOURCE_NAMES = {
    "kuwo": "酷我音乐",
    "kugou": "酷狗音乐",
    "netease": "网易云音乐",
    "qianqian": "千千音乐",
    "migu": "咪咕音乐",
    "qq": "QQ 音乐",
}
