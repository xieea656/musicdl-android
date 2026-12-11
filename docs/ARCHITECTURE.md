# 架构说明 / Architecture

> 本文描述 MusicDL Android 的运行时架构、数据流与线程模型。
> This document describes the runtime architecture, data flow and threading model.
> 契约的唯一权威是 [`docs/bridge-schema.json`](bridge-schema.json)，CI 会强制校验，见
> [`CONSISTENCY-CHECK.md`](CONSISTENCY-CHECK.md)。

## 1. 分层总览 / Layers

| 层 / Layer | 位置 / Path | 职责 / Responsibility |
| --- | --- | --- |
| UI (Jetpack Compose) | `app/src/main/java/top/xieea/musicdl/ui/**` | 搜索、历史（一级+二级）、下载、设置四个页面；只调用仓库接口 / four Compose screens + ViewModels |
| 依赖容器 / DI | `core/ServiceLocator.kt`, `data/DependencyGraph.kt` | 进程级 `AppContainer`：search / downloads / settings / targetStore / single wiring point |
| 领域契约 / Contracts | `core/contracts/Contracts.kt`, `core/model/Models.kt` | UI 与数据层之间唯一的接口与数据模型 / interfaces + serializable models |
| 数据层 / Data | `data/db/**`, `data/repo/**`, `data/settings/**` | Room 数据库（历史+下载任务）、DataStore 设置、仓库实现 / Room + DataStore repositories |
| 下载引擎 / Download | `download/**` | `DownloadEngine`（队列、续传、打标签、落盘）与前台 `DownloadService` / queue, resume, tag, publish |
| 存储 / Storage | `storage/**` | MediaStore / 传统公共目录 / SAF 三种目标目录；扁平命名与防覆盖 / target folder writers |
| 日志 / Logging | `log/BilingualLog.kt`, `log/LogEvents.kt` | 中英双语磁盘日志 + logcat；事件模板集中定义 / bilingual file logger |
| 桥 / Bridge | `core/bridge/PythonBridge.kt`, `app/src/main/python/bridge.py` | Chaquopy 调用面；**永不向 Kotlin 抛异常**，失败以 `ok=false` 返回 / the only Kotlin→Python surface |
| Python 引擎 / Engine | `app/src/main/python/musicdl_core/**` | 搜索 / 解析下载地址 / 歌词 / 标签 / search, resolve, lyrics, tagging |
| 质量门 / Quality gate | `scripts/verify_consistency.py`, `scripts/check_workflow.py`, `python-tests/**` | CI 一致性校验 / consistency + workflow gates |

**中文**：Kotlin 侧只通过 `PythonBridge` 调 Python；Python 侧只通过 `bridge.py` 暴露 6 个函数
（`version` / `probe_sources` / `search` / `resolve` / `fetch_lyrics` / `tag_audio`），全部收发 JSON 字符串，
契约钉死在 `docs/bridge-schema.json`。

**English**: Kotlin only talks to Python through `PythonBridge`; Python only exposes the six
functions in `bridge.py`, exchanging JSON strings pinned by `docs/bridge-schema.json`.

## 2. 启动流程 / Startup

`MusicDlApp.onCreate()`（Application）：

1. `BilingualLog.init(context)` → 建立日志目录并写 `APP_START`（版本/构建/Python 状态）。
2. 安装未捕获异常处理器（`APP_CRASH`，带堆栈）。
3. `ServiceLocator.install(DependencyGraph.build(this))` — Room / DataStore / 下载引擎 / 存储的唯一装配点。
4. 后台协程：`PythonBridge.ensureStarted()`（`Python.start(AndroidPlatform)` + `version()`），成功写 `PYTHON_READY`，失败写 `PYTHON_INIT_FAILED` 并保持可重试。
5. `downloads.recoverOnStartup()`：把上个进程遗留的 `RUNNING` 任务标记为 `INTERRUPTED`（`DOWNLOAD_RECOVERED`），用户可续传。
6. 读取设置并把 `logLevel` 应用到日志器。

引擎未就绪时应用不崩溃：搜索会返回友好错误，下载任务会以双语错误失败而不是永久排队。

## 3. 搜索与历史数据流 / Search → History

**中文**

1. `SearchScreen`（`SearchViewModel`）调用 `SearchRepositoryApi.search(keyword, sources, limit)`。
2. `DefaultSearchRepository` 归一化关键词、来源与每源数量（`SearchPolicies`），写 `SEARCH_START`。
3. `PythonBridge.search()` 在 `Dispatchers.IO` 上调用 `bridge.search` → `musicdl_core.api.search_all`：
   - **目录搜索（catalogue-only）**：每个源只发一次列表请求，用 `ThreadPoolExecutor(max_workers≤6)` 并行；
   - 单源异常被收集进 `errors[]`，不会拖垮其它源；
   - 返回 `SearchResponse`（`ok/keyword/results/errors/elapsedMs/message`）。
4. Kotlin 用 `kotlinx.serialization` 解码成 `SearchResponse`。**只有成功且有结果/合法空结果时才持久化**。
5. 持久化在一个 Room 事务内完成：写 `search_records`（关键词、时间、来源、结果数）+ `recorded_songs`
   （每个结果的字段 + 原始 `raw` JSON + 顺序）。因此 **每次搜索都会留下历史，重启后仍能重新下载**。
6. `history` / `songs(recordId)` 以 `Flow` 暴露；一级页 `HistoryScreen` 列表，二级页 `HistoryDetailScreen`
   （路由 `history/{recordId}`）选中歌曲后进入下载队列。

**English**

1. UI calls `SearchRepositoryApi.search(...)`.
2. `DefaultSearchRepository` normalises the keyword/sources/limit (see `SearchPolicies`).
3. `PythonBridge.search` → `bridge.search` → `api.search_all` performs a **catalogue-only** search:
   one list request per source, parallel (`ThreadPoolExecutor`, ≤6 workers); per-source failures go to
   `errors[]` and never break other sources.
4. The JSON response is decoded into `SearchResponse`.
5. A successful search is persisted atomically: one `search_records` row + its `recorded_songs` rows
   (all `SearchHit` fields plus the opaque `raw` catalogue record and position). Every search is kept,
   so the level-2 page can re-enqueue a download after a restart.
6. `Flow`s feed the History list; tapping a record opens the level-2 page and selected songs are enqueued.

## 4. 下载与打标签数据流 / Download → Tag → Target folder

**中文**

1. `DownloadsViewModel`（或在搜索页/历史二级页）调用 `DownloadRepositoryApi.enqueueAll(hits)`。
2. `DownloadEngine`（`DownloadRepositoryApi` 的唯一实现）把任务写入 Room（`download_tasks`，状态 `QUEUED`，
   保存 `raw`、解析出的 URL/headers、文件名、目标路径、双语错误等），然后启动前台 `DownloadService`
   并触发调度。
3. 调度器按设置 `maxConcurrentDownloads`（默认 2）取任务，`QUEUED → RUNNING`：
   - `PythonBridge.resolve(hit, preferLossless)` → `api.resolve_song` → 对应平台 `client.resolve(record)`；
     `audio.py` 对候选链接做一次 Range 探测（≤64 KiB），识别真实扩展名/size/码率/采样位深，按质量策略排序；
     返回 `ResolvedSong`（下载 URL + 请求头 + 封面/歌词 URL + 元数据）。
   - OkHttp 流式下载到 `cacheDir/downloads/<taskId>.part`；服务器支持 `Range` 时断点续传，否则重新解析 URL 后重启。
     进度节流写回 Room（约 500 ms 一次），UI 订阅 `tasks: Flow` 实时刷新。
   - 下载封面到 `cacheDir/covers/<taskId>.img`（失败只记录 `COVER_DOWNLOAD_FAILED`，不阻断）。
   - 按设置获取歌词（平台歌词，失败回退 lrclib.net / lyrics.ovh，`lyrics.py`）。
   - `PythonBridge.tagAudio(TagAudioRequest)` → `tagger.py` 用 mutagen **只改标签容器、绝不重编码音频流**：
     MP3（ID3v2.3/2.4：TIT2/TPE1/TALB/TPE2/APIC/USLT…）、FLAC（Vorbis Comment + PICTURE + LYRICS）、
     M4A/MP4（©nam/©ART/©alb/covr/©lyr…），返回实际写入的字段列表。**原始码率/采样率/音质保持不变**。
   - `TargetStoreApi.writeFile(...)` 写入目标目录（默认扁平 `Download/Music/artist - title.ext`，
     同名自动 `" (2)"` 后缀，绝不覆盖）；按设置同时写同名 `.lrc`；成功后 `COMPLETED` + `FILE_SAVED`。
4. 失败 → `FAILED`（`errorZh`/`errorEn` 双语错误，UI 直接展示）；暂停 → `PAUSED` 保留 `.part`；
   取消 → `CANCELED` 删除 `.part`；重试 → 重新排队。清理只允许终态任务。
5. 进程被杀：启动时 `recoverOnStartup()` 把遗留 `RUNNING` 标记 `INTERRUPTED`；用户点继续后按 `.part` 续传。

状态机（`download/DownloadStateMachine.kt`）：

```
QUEUED ──▶ RUNNING ──▶ COMPLETED
   │           ├──▶ FAILED        ──▶ QUEUED (retry) / CANCELED
   │           ├──▶ INTERRUPTED   ──▶ QUEUED (resume/retry) / CANCELED
   │           ├──▶ PAUSED        ──▶ QUEUED (resume) / CANCELED
   │           └──▶ CANCELED
   ├──▶ PAUSED / CANCELED
COMPLETED / CANCELED = 终态（可被 "清理已完成" 删除）
```

**English**

1. UI calls `enqueueAll(hits)`.
2. `DownloadEngine` (the sole `DownloadRepositoryApi`) inserts `download_tasks` rows (`QUEUED`) with the raw
   catalogue record, resolved URL/headers, file name, target path and bilingual error fields, then starts
   the foreground `DownloadService` and schedules work.
3. Up to `maxConcurrentDownloads` (default 2) tasks move `QUEUED → RUNNING`:
   - `PythonBridge.resolve` → platform `client.resolve`, followed by a single Range probe in `audio.py`
     (≤64 KiB) to learn the real extension/size/bitrate; candidates are ranked lossless > 320k > standard.
   - OkHttp streams to `cacheDir/downloads/<taskId>.part` with HTTP `Range` resume; progress is written to
     Room at a throttled rate and observed by the UI as a `Flow`.
   - Cover art is downloaded to `cacheDir/covers/<taskId>.img` (failure is logged, never fatal).
   - Lyrics come from the platform first, then lrclib.net / lyrics.ovh (`lyrics.py`).
   - `PythonBridge.tagAudio` → `tagger.py` uses mutagen to write tags/cover/lyrics **without re-encoding the
     audio stream** (MP3/FLAC/M4A…); original bitrate/sample rate are preserved.
   - `TargetStoreApi.writeFile` publishes a flat `artist - title.ext` into `Download/Music` (or the user's SAF
     folder), never overwriting (collision suffix `" (2)"`); optional `.lrc` sidecar; then `COMPLETED`.
4. Failures become `FAILED` with bilingual error text; pause keeps the `.part`; cancel deletes it; retry
   re-queues. Stale `RUNNING` rows become `INTERRUPTED` on startup and can be resumed.

## 5. 线程模型 / Threading model

| 场景 / Work | 线程 / Dispatcher | 说明 / Notes |
| --- | --- | --- |
| Compose UI、ViewModel 状态 | main thread | `StateFlow` + `viewModelScope`；禁止主线程 IO |
| Python 搜索/解析/打标签 | `Dispatchers.IO`（`PythonBridge`） | `resolve`/`tagAudio` 经 `heavyCallMutex` 串行，避免 CPython 文件操作竞争 |
| 单次搜索的多源并发 | Python `ThreadPoolExecutor(max_workers≤6)` | 每源一次 HTTP 请求；`requests` 会话是 thread-local |
| 下载流 | 下载协程（IO）+ OkHttp | 并发数受设置限制；OkHttp 超时 30/60/60 s |
| 数据库 / 文件写入 | Room / `Dispatchers.IO` | 事务原子写；MediaStore 写入带 `IS_PENDING` |
| 日志落盘 | 调用线程 + `synchronized(lock)` | 每行 flush；按天轮转；>8 MiB 轮转为 `.1.log` |
| 前台下载服务 | Android Service（独立进程生命周期） | 有活动任务时启动，队列清空后停止 |

## 6. 前台服务生命周期 / Foreground service lifecycle

**中文**：`DownloadService` 声明为 `android:foregroundServiceType="dataSync"`，由 `DownloadEngine`
在有活动任务时启动、队列清空后停止。服务创建通知渠道并展示总进度/当前歌曲，点击回到应用；
运行期间持有 `wake lock`，避免息屏中断。Service 只负责"让进程活着"，真正的任务状态全部在 Room 里，
因此用户切到任意页面（甚至回到桌面）下载都会继续；进程死亡后靠启动恢复标记中断。

**English**: `DownloadService` is declared as a `dataSync` foreground service. `DownloadEngine` starts it
while active tasks exist and stops it when the queue drains. The service owns the notification channel,
aggregate progress notification (tap returns to the app) and a wake lock. It only keeps the process
alive — all task state lives in Room, so downloads continue while the user browses any screen; after
process death `recoverOnStartup()` marks stale tasks interrupted.

## 7. 目标目录与命名 / Target folder & naming

| 模式 / Mode | 系统 / API | 写入方式 / Writer |
| --- | --- | --- |
| `MEDIASTORE_DOWNLOAD_MUSIC`（默认 / default） | Android 10+ (API 29+) | MediaStore Downloads 集合，`RELATIVE_PATH=Download/Music/`，`IS_PENDING` |
| `LEGACY_PUBLIC` | Android 8–9 (API 26–28) | 公共 `Download/Music`，需要 `WRITE_EXTERNAL_STORAGE` |
| `SAF_TREE` | 所有版本（用户自选） | `ACTION_OPEN_DOCUMENT_TREE` + 持久化 URI 权限，写入该目录 |

- 所有模式共用同一套扁平命名规则：`<artist> - <title>.<ext>`，非法字符清洗、UTF-8 截断 180 字节、
  同名追加 `" (2)"`、`" (3)"`…，**永不覆盖已有文件**（`storage/FileNames.kt`）。
- 默认路径在 UI 中显示为 `Download/Music`；日志导出到 `Download/MusicdlLogs/`。
- 设置页可通过系统目录选择器更换目标目录，并"重置为默认"。

## 8. Python 打包 / Python packaging

- **Chaquopy 17.2.0** 在 APK 内嵌 CPython **3.12**；只打包 `arm64-v8a`（安装包更小，Python 3.12+ 不再支持 32 位 ABI）。
- 构建机必须存在**同版本** build-time Python（Chaquopy 17 的硬性要求）；CI 用
  `actions/setup-python` 提供 3.12，并在构建前断言 `python3 == 3.12`。
- 运行时 pip 依赖仅 `requests==2.32.3` + `mutagen==1.47.0`（见 `app/build.gradle.kts` 的 `chaquopy` 块，
  CI 会核对 `python-tests/requirements.txt` 一致）。
- Python 源码在 `app/src/main/python/`，随 APK 打包；`python-tests/` 用普通 CPython 跑同一份代码的单元测试。
- `bridge.py` 在模块导入期只 import 标准库（`json`/`traceback`），重量级模块一律在函数内延迟导入，
  保证 Kotlin 首次调用前不会拖慢进程启动。

## 9. 扩展指南 / How to extend safely

| 变更 / Change | 必须同步修改 / Must update together |
| --- | --- |
| 新增/修改桥函数 | `docs/bridge-schema.json` → `bridge.py` → `PythonBridge.kt` → `python-tests/test_bridge_contract.py` |
| 修改返回字段 | `docs/bridge-schema.json` types → `core/model/Models.kt` → `api.py` → 契约测试 |
| 新增音乐源 | `musicdl_core/sources/<id>.py`（`CLIENT.id`）→ `registry.py` → `docs/bridge-schema.json` sources → `Models.kt` `SourceIds` → 单元测试 |
| 新增日志事件 | `log/LogEvents.kt` 中英双语模板（占位符必须一致）→ 调用点传同样参数 |
| 新增界面文案 | `res/values/strings.xml` + `res/values-zh-rCN/strings.xml`（key 与格式参数一致） |
| 版本号 | `app/build.gradle.kts` `versionName` == `bridge-schema.json` `version` == README 徽章；同时递增 `versionCode` |

以上任何一项不同步，`python scripts/verify_consistency.py`（CI 的 `python-tests` job）都会失败，
详细规则见 [`CONSISTENCY-CHECK.md`](CONSISTENCY-CHECK.md)。
