# MusicDL Android

[![Android CI](https://github.com/xieea656/musicdl-android/actions/workflows/android.yml/badge.svg)](https://github.com/xieea656/musicdl-android/actions/workflows/android.yml)

A personal Android music downloader built from
[CharlesPikachu/musicdl](https://github.com/CharlesPikachu/musicdl): the original
CLI downloader was modified into an embedded Python engine (`musicdl_core`) and
wrapped in a native Jetpack Compose frontend.

> **License**: PolyForm Noncommercial 1.0.0 — personal, non-commercial use only.
> See [LICENSE](LICENSE) and [NOTICE.md](NOTICE.md).
> The APK is built by GitHub Actions; no local toolchain is required.

## Features

- **Search** across Kuwo, Kugou, Netease, Qianqian, Migu (and QQ, off by default)
- **History**: every search is persisted; open a record on a level-2 page and
  select any songs to download
- **Downloads**: foreground-service downloads continue while you browse;
  statuses 完成 / 进行中 / 中断 (completed / in progress / interrupted) with
  pause / resume / cancel
- **Settings**: target folder (default `Download/Music`, flat storage), music
  sources, lossless preference, lyric/cover embedding, log paths, log export
- **Tagging on device**: artist / album / title / cover / lyrics are written
  into the audio file itself (mutagen), the original audio stream and bitrate
  are never re-encoded
- **Bilingual logs**: one English and one Chinese log file on disk

## Install

1. Open the latest successful [CI run](https://github.com/xieea656/musicdl-android/actions/workflows/android.yml)
   and download the `musicdl-android-debug-apk` artifact, or install the APK attached
   to a release tag.
2. Allow installation from unknown sources and install the APK (arm64 device,
   Android 8.0+).

## Log paths (for bug reports)

Both logs are written per day and contain the same events in two languages:

| File | Path |
| --- | --- |
| English | `/storage/emulated/0/Android/data/top.xieea.musicdl/files/logs/musicdl-en-YYYY-MM-DD.log` |
| Chinese | `/storage/emulated/0/Android/data/top.xieea.musicdl/files/logs/musicdl-zh-YYYY-MM-DD.log` |

Inside the app: **Settings → Logs** shows the live paths and has an
**Export logs** button that copies both files to
`Download/MusicdlLogs/` (visible to file managers on Android 11+).

Adb access:

```bash
adb shell ls /sdcard/Android/data/top.xieea.musicdl/files/logs/
adb pull /sdcard/Android/data/top.xieea.musicdl/files/logs/
```

## Repository layout

```
app/src/main/python/          embedded Python engine (adapted from musicdl)
app/src/main/python/musicdl_core/sources/   per-platform search + resolve
app/src/main/java/top/xieea/musicdl/        Kotlin app (Compose UI, Room, service)
python-tests/                 pytest suite for the Python engine (runs in CI)
app/src/test/                 JVM unit tests (run in CI)
scripts/verify_consistency.py consistency + function-logic gate (runs in CI)
docs/                         bridge contract, analysis notes
.github/workflows/android.yml GitHub Actions APK build
```

## Building

GitHub Actions runs the whole pipeline on every push (`python-tests` then
`build-apk`). To build a signed release APK, push a `v*` tag after adding these
repository secrets:

- `MUSICDL_KEYSTORE_BASE64`, `MUSICDL_KEYSTORE_PASSWORD`,
  `MUSICDL_KEY_ALIAS`, `MUSICDL_KEY_PASSWORD`

## Known limitations

- 64-bit ARM only (Chaquopy Python 3.12 ABI restriction).
- Search/download depends on public platform APIs which change often; if a
  source stops working it is logged as `SOURCE_FAILED` and the other sources are
  still shown. QQ Music is disabled by default because its public API is
  currently unreliable.
- DRM-protected / VIP-only tracks cannot be downloaded without a user account;
  this project does not bypass any DRM or paywall.
