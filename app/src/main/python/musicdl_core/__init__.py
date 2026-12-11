# musicdl_core — embedded Python engine for the MusicDL Android app.
#
# This package is an adaptation of the musicdl project by CharlesPikachu
# (https://github.com/CharlesPikachu/musicdl, PolyForm Noncommercial 1.0.0).
# Only the search / resolve / lyric / tag pieces needed by the Android app are
# kept here; the CLI, rich terminal UI and optional third-party dependencies
# were removed. See NOTICE.md at the repository root.

__version__ = "0.1.0"

SOURCE_IDS = ("kuwo", "kugou", "netease", "qianqian", "migu", "qq")

SOURCE_NAMES = {
    "kuwo": "Kuwo Music",
    "kugou": "Kugou Music",
    "netease": "Netease Cloud Music",
    "qianqian": "Qianqian Music",
    "migu": "Migu Music",
    "qq": "QQ Music",
}
