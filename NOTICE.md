# NOTICE — attribution and licensing

## Upstream project

MusicDL Android is a derivative work of **musicdl** by CharlesPikachu:

- Upstream: <https://github.com/CharlesPikachu/musicdl>
- Upstream license: **PolyForm Noncommercial License 1.0.0** (see `LICENSE`)
- Upstream version analysed: 2.14.2 (master, 2025-11-20 snapshot)

The Python engine shipped inside the APK (`app/src/main/python/musicdl_core/`)
contains code adapted (modified, trimmed and reorganised) from the upstream
`musicdl/modules/sources/*.py`, `musicdl/modules/utils/*.py` and
`musicdl/modules/sources/base.py`. Each adapted file carries a header naming
the upstream file it came from. The CLI, the rich terminal UI and the optional
third-party integrations were removed; the search/resolve/lyrics/tagging paths
were kept and rewired for the Android app.

## Reference material

The deferred search-then-resolve flow (catalogue-only search, resolving by the
opaque catalogue identifier instead of re-searching by title) was informed by
**musicdl-web** by bilinili1416:

- <https://github.com/bilinili1416/musicdl-web>
- Only its music-information-fetching logic was studied; none of its frontend
  code (HTML/CSS/JS) is used in this project.

## Licence terms for this repository

Because it embeds adapted musicdl code, this repository is distributed under
the same **PolyForm Noncommercial License 1.0.0**. It is intended for personal,
non-commercial use only. You must keep `LICENSE` and this NOTICE file when you
copy or distribute any part of the project.

Required notice, as requested by the upstream project:

> Required Notice: Copyright 2018-2030 Zhenchao Jin (https://github.com/CharlesPikachu/musicdl)

## Third-party runtime components

- Chaquopy (MIT) — embedded CPython runtime for Android
- requests (Apache-2.0), mutagen (GPL-2.0, used as a library), OkHttp (Apache-2.0)
- Jetpack Compose, Room, DataStore, Navigation (Apache-2.0)
