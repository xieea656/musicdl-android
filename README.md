# MusicDL Android

[![Android CI](https://github.com/xieea656/musicdl-android/actions/workflows/android.yml/badge.svg)](https://github.com/xieea656/musicdl-android/actions/workflows/android.yml)
[![version](https://img.shields.io/badge/version-1.0.0-blue.svg)](docs/RELEASE.md)
[![license](https://img.shields.io/badge/license-PolyForm%20Noncommercial%201.0.0-lightgrey.svg)](LICENSE)
[![python](https://img.shields.io/badge/python-3.12%20(Chaquopy)-yellow.svg)](docs/ARCHITECTURE.md)

个人自用的 Android 音乐下载器：把 [CharlesPikachu/musicdl](https://github.com/CharlesPikachu/musicdl)
的 CLI 引擎改造为 APK 内嵌的 Python 引擎（`musicdl_core`），外面套一层原生 Jetpack Compose 界面。
**APK 只由 GitHub Actions 构建**，本地不需要 Android 工具链。

A personal Android music downloader: the original CLI engine was adapted into an embedded Python
engine (`musicdl_core`, running inside the APK via Chaquopy) and wrapped in a native Jetpack Compose UI.
**APKs are built ONLY by GitHub Actions** — no local Android toolchain required.

> **许可证 / License**: PolyForm Noncommercial License 1.0.0 — 仅限个人、非商业用途。
> Personal, non-commercial use only. 见 [LICENSE](LICENSE) 与 [NOTICE.md](NOTICE.md)（上游署名）。

## 功能 / Features

| 需求 / Requirement | 实现 / Implementation |
| --- | --- |
| **每次搜索都保存**；历史一级页 → 二级页 → 选歌 → 下载 | 每次搜索在一个 Room 事务中写入 `search_records` + `recorded_songs`（含原始目录 JSON）；一级页列出历史，点开 `history/{recordId}` 二级页选中歌曲即可加入下载。重启后历史与可下载性都在 / every search is persisted atomically; level-1 history list → level-2 record page → select songs → download, survives restarts |
| **下载页**显示 完成 / 进行中 / 中断，支持暂停、取消，浏览其它页面时继续下载 | 前台 `DownloadService`（`dataSync`）+ `DownloadEngine`；任务状态存 Room，支持暂停/继续/取消/重试/清理，进程被杀后标记"中断"并可续传 / foreground service keeps downloading while you browse; pause/resume/cancel; interrupted tasks are recoverable |
| **设置**里可查看/修改目标目录，默认 `Download/Music`，扁平存放 | 三种写入模式：MediaStore `Download/Music`（Android 10+）、传统公共目录（8–9）、SAF 自选目录；文件扁平命名 `artist - title.ext`，同名自动 `" (2)"`，绝不覆盖 / default flat target `Download/Music`, changeable via system folder picker or reset to default |
| **标签**：歌手/封面/专辑/歌词写入文件，原始音质/码率保持不变 | 下载完成后用 mutagen 写入 ID3v2 / Vorbis / MP4 标签、封面与歌词；**只改标签容器、不重编码**，原始音频流、码率、采样率原样保留 / artist/cover/album/lyrics embedded with mutagen; the audio stream is never re-encoded so original quality/bitrate are preserved |
| **日志**：磁盘上一份英文 + 一份中文，明确告知路径，可一键导出 | `BilingualLog` 按天写两份日志；设置页直接显示当天两个完整路径，"导出日志"复制到 `Download/MusicdlLogs/` / one EN + one ZH log file per day, exact paths shown in Settings, one-tap export |
| **开源 + Actions 构建 + 一致性与功能逻辑校验** | 所有 APK 由 GitHub Actions 构建；`python-tests` job 跑 pytest + 工作流校验 + 一致性/功能逻辑门禁，发版必须两个构建 job 都通过 / open source, CI-built APKs, consistency + function-logic gates before any release |

## 安装 / Install

**调试版（最快）/ Debug build**

1. 打开 [Actions → Android CI](https://github.com/xieea656/musicdl-android/actions/workflows/android.yml)。
2. 选最近一次 `main` 的**绿色**构建，页面底部 **Artifacts** 下载 `musicdl-android-debug-apk`。
3. 解压得到 `app-debug.apk` → 手机上允许"安装未知来源应用"→ 安装。

**正式版 / Release build**：安装 [Releases](https://github.com/xieea656/musicdl-android/releases)
里 `v*` 版本附带的 APK（签名构建，永久保留）。发布流程见 [docs/RELEASE.md](docs/RELEASE.md)。

**设备要求 / Requirements**：arm64 设备（`arm64-v8a`）、Android 8.0+（API 26+）。

## 使用流程 / Usage

**中文**

1. **搜索**：输入歌名/歌手，勾选音乐源，点搜索。结果按来源分组展示；每次搜索都会自动存成一条历史记录。
2. **历史**：一级页是检索记录列表；点开某条进入二级页，勾选歌曲 →"下载选中"。历史可单条删除或清空。
3. **下载**：在任意页面加歌都可以；下载页分 完成 / 进行中 / 中断 展示，可暂停、继续、取消、重试、清理已完成。
   下载在后台继续，浏览页面/搜索都不影响。
4. **设置**：目标目录（默认 `Download/Music`，可改或重置为默认）、启用的音乐源、优先无损、
   保存 `.lrc`、内嵌封面/歌词、日志级别、日志路径与导出。

**English**

1. **Search** — enter a song/artist, pick sources, search. Every search is saved to History automatically.
2. **History** — level-1 list of search records; open one for the level-2 page, select songs and download.
3. **Downloads** — completed / in progress / interrupted, with pause, resume, cancel, retry and
   clear-finished. Downloads keep running in the background while you browse.
4. **Settings** — target folder (default `Download/Music`, changeable/resettable), enabled sources,
   prefer-lossless, `.lrc` sidecar, embed cover/lyrics, log level, log paths and export.

## 支持的平台 / Supported sources

| ID | 平台 / Platform | 默认 / Default | 说明 / Notes |
| --- | --- | --- | --- |
| `kuwo` | 酷我音乐 Kuwo | ✅ | 通常可解析无损 FLAC / lossless FLAC usually available |
| `kugou` | 酷狗音乐 Kugou | ✅ | 免费曲目多，无损需 VIP / lossless needs VIP for many tracks |
| `netease` | 网易云音乐 Netease | ✅ | 官方接口最高 320k MP3 / official endpoint up to 320k MP3 |
| `qianqian` | 千千音乐 Qianqian | ✅ | 可下载曲目提供 FLAC / FLAC when downloadable |
| `migu` | 咪咕音乐 Migu | ✅ | 免费曲目 320k MP3 / 320k MP3 for free tracks |
| `qq` | QQ 音乐 QQ Music | ⛔ 默认关闭 / off by default | 目录可用，下载走公开 vkey 镜像，稳定性一般 / catalogue works, download via public vkey mirror |

某个源失败不会影响其它源：失败会写入日志事件 `SOURCE_FAILED`，其它源结果照常显示。

## 日志路径 / Log paths（反馈问题用 / for bug reports）

| 语言 | 文件 | 完整路径 |
| --- | --- | --- |
| English | `musicdl-en-YYYY-MM-DD.log` | `/storage/emulated/0/Android/data/top.xieea.musicdl/files/logs/musicdl-en-YYYY-MM-DD.log` |
| 中文 | `musicdl-zh-YYYY-MM-DD.log` | `/storage/emulated/0/Android/data/top.xieea.musicdl/files/logs/musicdl-zh-YYYY-MM-DD.log` |

- 应用内：**设置 → 日志** 显示当天两个路径，**导出日志** 会把所有日志复制到
  `Download/MusicdlLogs/`（文件管理器可见）。
- adb：

```bash
adb shell ls /sdcard/Android/data/top.xieea.musicdl/files/logs/
adb pull /sdcard/Android/data/top.xieea.musicdl/files/logs/ ./musicdl-logs/
```

- Android 11+ 系统文件管理器不能浏览 `Android/data/`，请用应用内导出或 adb。
- 完整格式、事件表、级别与隐私说明见 [docs/LOG-PATHS.md](docs/LOG-PATHS.md)。

## 目标目录与命名 / Target folder & naming

- 默认：`Download/Music`，**扁平存放**（不加歌手/专辑子目录）。
- 命名：`<歌手> - <歌名>.<扩展名>`；非法字符清洗，同名追加 `" (2)"`、`" (3)"`，**不覆盖**。
- 设置里可通过系统目录选择器（SAF）换到任意文件夹，或一键重置为默认；选中的目录会持久授权。
- 可选：`保存 .lrc`（同名歌词文件）、`内嵌封面`、`内嵌歌词`（写入音频文件本身）。

## 构建 / Building

- **不要在本机跑 Gradle。** APK 全部由 GitHub Actions 构建。
- 每次 push 到 `main` / PR：`python-tests`（pytest + 工作流校验 + 一致性门禁）和
  `build-apk`（JVM 单测 + debug APK 上传）**并行**运行；`build-apk` 的产物是
  artifact `musicdl-android-debug-apk`（保留 30 天）。
- 推送 `v*` tag：`build-release` 需要 `python-tests` 与 `build-apk` 都通过，构建**签名** release APK
  并创建 GitHub Release（APK + `SHA256SUMS.txt` + 自动 changelog）。
- 签名使用仓库 Actions secrets：`MUSICDL_KEYSTORE_BASE64`、`MUSICDL_KEYSTORE_PASSWORD`、
  `MUSICDL_KEY_ALIAS`、`MUSICDL_KEY_PASSWORD`；未配置时回退 debug 签名（仍可安装）。
- 工具链：Gradle 8.11.1 · AGP 8.7.3 · JDK 17 · Android SDK 35 · Chaquopy 17.2（Python 3.12）。
  Gradle 固定 8.11.1 + `--no-parallel` 是为了规避 Gradle 8.9 的 state-lock 崩溃
  （chaquo/chaquopy#1339、#1342），请勿降级。
- 详细发布/回滚/排障见 [docs/RELEASE.md](docs/RELEASE.md)。

## 质量门 / Quality gates

```bash
python3 -m pytest python-tests -q          # Python 引擎单元测试（纯 CPython）
python3 scripts/check_workflow.py          # GitHub Actions 工作流结构校验（stdlib）
python3 scripts/verify_consistency.py      # 一致性 + 功能逻辑门禁（stdlib，< 10s）
```

CI 在 `python-tests` job 中依次运行这三个命令；任何 FAIL 会让该 job 变红（`build-release` 需要它通过）。
它检查桥契约（Kotlin ↔ Python）、来源注册表、日志事件双语/占位符、中英字符串资源、Manifest、
版本号、仓库卫生、密钥泄露、工作流结构、必需文档等。规则与常见修法见
[docs/CONSISTENCY-CHECK.md](docs/CONSISTENCY-CHECK.md)。

## 仓库结构 / Layout

```
app/src/main/python/                    内嵌 Python 引擎（musicdl_core）
app/src/main/python/musicdl_core/sources/  各平台目录搜索 + 延迟解析
app/src/main/java/top/xieea/musicdl/    Kotlin 应用
  ui/                                   Compose 页面 + ViewModel
  data/                                 Room / DataStore / 仓库实现 / 依赖装配
  download/                             下载引擎 + 前台服务
  storage/                              MediaStore / 传统目录 / SAF 目标目录
  log/                                  双语日志与事件表
  core/bridge/                          Chaquopy 桥（唯一 Kotlin→Python 入口）
python-tests/                           Python 单元测试（CI 运行）
app/src/test/                           Kotlin JVM 单元测试（CI 运行）
scripts/                                verify_consistency.py / check_workflow.py
docs/                                   架构 / 日志 / 一致性 / 发布文档 + bridge-schema.json
.github/workflows/android.yml           GitHub Actions APK 构建与发布
```

## 文档 / Documentation

- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — 分层架构、搜索→历史、下载→标签→落盘、线程与服务生命周期
- [docs/LOG-PATHS.md](docs/LOG-PATHS.md) — 日志路径、格式、级别、完整事件表、导出/adb 方法
- [docs/CONSISTENCY-CHECK.md](docs/CONSISTENCY-CHECK.md) — CI 校验项、单一事实来源、常见失败修法
- [docs/RELEASE.md](docs/RELEASE.md) — 安装、tag 发版、签名 secrets、版本号检查、排障
- [docs/bridge-schema.json](docs/bridge-schema.json) — Kotlin ↔ Python 桥契约（CI 强制）
- [NOTICE.md](NOTICE.md) / [LICENSE](LICENSE) — 上游署名与许可

## 已知限制 / Known limitations

- **仅 arm64**：Chaquopy 17 + Python 3.12 只打包 `arm64-v8a`；32 位设备不支持。
- **依赖公开接口**：各音乐平台 API 经常变动；某源失效时日志记录 `SOURCE_FAILED`，其余源照常工作。
  QQ 音乐默认关闭（公开 vkey 镜像不稳定）。
- **不绕过 DRM/付费**：VIP/数字版权曲目需要账号权限，本项目不提供破解或盗链，无法下载即失败并记录原因。
- **搜索是目录模式**：搜索阶段只请求列表（快），选中歌曲后才解析下载地址；个别曲目解析时才发现不可用。
- **本地不构建**：CI 是唯一构建途径；本机 2 核 3.6 GB 不适合跑 Gradle/Android 构建。

## 许可证 / License

本项目是 **musicdl**（© 2018-2030 Zhenchao Jin，PolyForm Noncommercial License 1.0.0）的派生作品，
因此同样以 **PolyForm Noncommercial License 1.0.0** 发布：**仅限个人、非商业用途**。
复制或分发任何部分时必须保留 [LICENSE](LICENSE) 与 [NOTICE.md](NOTICE.md)。
This project is distributed under the PolyForm Noncommercial License 1.0.0 (personal,
non-commercial use only). You must keep `LICENSE` and `NOTICE.md` when redistributing any part.
