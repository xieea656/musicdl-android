# 日志路径与格式 / Log files, paths & format

> 需求：磁盘上同时保留**一份英文日志 + 一份中文日志**，用户必须知道确切路径，并且能一键导出。
> Requirement: keep **one English and one Chinese log file on disk**, tell the user the exact paths,
> and provide an export button.

## 1. 日志文件位置 / Where the files are

**中文**

应用使用 Android 的 *external files dir* 的子目录 `logs/`。绝大多数设备上会解析为：

| 语言 / Language | 文件名 / File name | 完整路径 / Full path |
| --- | --- | --- |
| English | `musicdl-en-YYYY-MM-DD.log` | `/storage/emulated/0/Android/data/top.xieea.musicdl/files/logs/musicdl-en-YYYY-MM-DD.log` |
| 中文 | `musicdl-zh-YYYY-MM-DD.log` | `/storage/emulated/0/Android/data/top.xieea.musicdl/files/logs/musicdl-zh-YYYY-MM-DD.log` |

- 按**本地日期**每天一个文件；两个文件包含**同一批事件**，只是语言不同（事件 ID、时间戳、级别一一对应）。
- 若外部存储不可用，回退到内部目录：`/data/data/top.xieea.musicdl/files/logs/`（需 root 或 `run-as` 才能读取）。
- 单个文件超过 **8 MiB** 会把当天文件轮转为 `musicdl-en-YYYY-MM-DD.1.log` /
  `musicdl-zh-YYYY-MM-DD.1.log`，随后新写入重新创建当天文件。

**English**

The app writes into the `logs/` subdirectory of Android's *external files dir*, which resolves to the
paths above. One file per local day per language, same event sequence in both. If external storage is
unavailable the logger falls back to the internal app directory (`/data/data/...`). A file larger than
8 MiB is rotated once per day to `*.1.log` and recreated on the next write.

## 2. 日志行格式 / Line format

```
2026-12-11 21:42:07.123 INFO  APP_START App started: version=1.0.0, build=debug, python=musicdl_core 0.2.0
2026-12-11 21:42:07.123 信息  APP_START 应用启动：版本=1.0.0，构建=debug，Python=musicdl_core 0.2.0
```

| 字段 / Field | 说明 / Meaning |
| --- | --- |
| `2026-12-11 21:42:07.123` | 本地时间，毫秒精度 / local timestamp with milliseconds |
| `INFO` / `信息` | 级别：`ERROR`/`错误`、`WARN`/`警告`、`INFO`/`信息`、`DEBUG`/`调试` |
| `APP_START` | 事件 ID（中英完全一致，便于两份日志对照 / same id in both files） |
| `App started: version=…` | 由 `LogEvents.kt` 中的模板渲染，`{name}` 占位符替换为实际值 |

日志同时输出到 **logcat**，tag 固定为 `MusicDL`：

```bash
adb logcat -s MusicDL
```

## 3. 怎么找到/导出日志 / How to read & export

**中文**

1. **应用内**：设置 → **日志** 页面直接显示上面两个路径（英文/中文各一行，实时取当天文件名）。
2. **导出按钮**：设置 → 日志 → **导出日志**，会把 `logs/` 目录下所有 `.log` 文件复制到
   `Download/MusicdlLogs/`（真机文件管理器可见）；成功后写 `LOG_EXPORTED` 事件（含目录与文件数）。
3. **adb**：

```bash
adb shell ls  /sdcard/Android/data/top.xieea.musicdl/files/logs/
adb pull /sdcard/Android/data/top.xieea.musicdl/files/logs/ ./musicdl-logs/
```

4. Android 11+ 的系统文件管理器**不能**直接浏览 `Android/data/`（系统限制），请用应用内导出或 adb。

**English**

Settings → **Logs** shows both exact paths for today. **Export logs** copies every `.log` file to
`Download/MusicdlLogs/` (visible in file managers; `LOG_EXPORTED` is logged). Or use the adb commands
above. On Android 11+ file managers cannot browse `Android/data/`, so use the in-app export or adb.

## 4. 日志级别 / Log level

设置 → 日志级别 / Settings → log level：`DEBUG`（最详细）、`INFO`（默认）、`WARN`、`ERROR`。
该设置决定**写入文件的最低级别**；事件自身带基础级别（例如 `DOWNLOAD_PROGRESS` 是 DEBUG），
两者取较高者。排查问题时建议临时切到 `DEBUG` 复现一次。

## 5. 事件表 / Event reference

中英模板都在 `app/src/main/java/top/xieea/musicdl/log/LogEvents.kt` 中集中定义（CI 强制：ID 唯一、
双语非空、占位符一致且与调用点匹配）。下表按功能分组列出全部事件（以源码为准 / source of truth is
`LogEvents.kt`）：

| 事件 ID / Event | 级别 | 中文模板 | English template |
| --- | --- | --- | --- |
| `APP_START` | INFO | 应用启动：版本={version}，构建={build}，Python={python} | App started: version={version}, build={build}, python={python} |
| `APP_CRASH` | ERROR | 未捕获异常，线程={thread}，异常={error} | Uncaught exception, thread={thread}, error={error} |
| `PYTHON_INIT` | INFO | Python 引擎初始化开始 | Python engine initialisation started |
| `PYTHON_READY` | INFO | Python 引擎就绪：版本={version} | Python engine ready: version={version} |
| `PYTHON_INIT_FAILED` | ERROR | Python 引擎初始化失败：{error} | Python engine initialisation failed: {error} |
| `SEARCH_START` | INFO | 开始搜索：关键词={keyword} 来源={sources} 每源数量={limit} | Search started: keyword={keyword} sources={sources} limit={limit} |
| `SEARCH_DONE` | INFO | 搜索完成：关键词={keyword} 结果={results} 失败源={failed} 耗时={elapsed}ms | Search finished: keyword={keyword} results={results} failed={failed} elapsed={elapsed}ms |
| `SEARCH_FAILED` | ERROR | 搜索失败：关键词={keyword} 原因={error} | Search failed: keyword={keyword} reason={error} |
| `SOURCE_FAILED` | WARN | 来源失败：来源={source} 原因={error} | Source failed: source={source} reason={error} |
| `HISTORY_SAVED` | DEBUG | 检索记录已保存：记录={recordId} 关键词={keyword} 结果={results} | Search record saved: record={recordId} keyword={keyword} results={results} |
| `HISTORY_DELETED` | INFO | 检索记录已删除：记录={recordId} | Search record deleted: record={recordId} |
| `HISTORY_CLEARED` | INFO | 已清空历史记录：共 {count} 条 | History cleared: {count} records |
| `RESOLVE_START` | INFO | 开始解析下载地址：来源={source} 歌曲={title} 歌手={artist} | Resolving download URL: source={source} title={title} artist={artist} |
| `RESOLVE_DONE` | INFO | 解析成功：歌曲={title} 格式={ext} 音质={quality} 大小={sizeBytes}字节 码率={bitrate}kbps | Resolve done: title={title} ext={ext} quality={quality} size={sizeBytes}B bitrate={bitrate}kbps |
| `RESOLVE_FAILED` | ERROR | 解析失败：歌曲={title} 来源={source} 原因={error} | Resolve failed: title={title} source={source} reason={error} |
| `DOWNLOAD_ENQUEUED` | INFO | 已加入下载队列：任务={taskId} 歌曲={title} 来源={source} | Queued for download: task={taskId} title={title} source={source} |
| `DOWNLOAD_START` | INFO | 开始下载：任务={taskId} 歌曲={title} | Download started: task={taskId} title={title} |
| `DOWNLOAD_PROGRESS` | DEBUG | 下载进度：任务={taskId} 进度={percent}% 速度={speed}KB/s | Download progress: task={taskId} percent={percent}% speed={speed}KB/s |
| `DOWNLOAD_PAUSE` | INFO | 下载已暂停：任务={taskId} | Download paused: task={taskId} |
| `DOWNLOAD_RESUME` | INFO | 下载已继续：任务={taskId} 断点={offsetBytes}字节 | Download resumed: task={taskId} offset={offsetBytes}B |
| `DOWNLOAD_CANCEL` | INFO | 下载已取消：任务={taskId} | Download cancelled: task={taskId} |
| `DOWNLOAD_DONE` | INFO | 下载完成：任务={taskId} 歌曲={title} 文件={file} 大小={sizeBytes}字节 耗时={elapsed}ms | Download finished: task={taskId} title={title} file={file} size={sizeBytes}B elapsed={elapsed}ms |
| `DOWNLOAD_FAILED` | ERROR | 下载失败：任务={taskId} 歌曲={title} 原因={error} | Download failed: task={taskId} title={title} reason={error} |
| `DOWNLOAD_INTERRUPTED` | WARN | 下载中断：任务={taskId} 原因={reason} | Download interrupted: task={taskId} reason={reason} |
| `DOWNLOAD_RECOVERED` | WARN | 启动时恢复下载状态：{count} 个任务标记为中断 | Recovered download state on startup: {count} tasks marked interrupted |
| `DOWNLOAD_CLEANED` | INFO | 已清理下载记录：{count} 条 | Cleaned download records: {count} |
| `COVER_DOWNLOAD_FAILED` | WARN | 封面下载失败：歌曲={title} 原因={error} | Cover download failed: title={title} reason={error} |
| `LYRICS_FOUND` | DEBUG | 歌词已获取：歌曲={title} 来源={provider} 行数={lines} | Lyrics found: title={title} provider={provider} lines={lines} |
| `LYRICS_MISSING` | WARN | 未找到歌词：歌曲={title} | Lyrics not found: title={title} |
| `TAG_START` | DEBUG | 开始写入标签：任务={taskId} 文件={file} | Tagging started: task={taskId} file={file} |
| `TAG_DONE` | DEBUG | 标签写入完成：任务={taskId} 已写入={fields} | Tagging done: task={taskId} fields={fields} |
| `TAG_FAILED` | WARN | 标签写入失败：任务={taskId} 原因={error} | Tagging failed: task={taskId} reason={error} |
| `FILE_SAVED` | INFO | 文件已写入目标目录：{path} | File saved to target folder: {path} |
| `TARGET_DIR_CHANGED` | INFO | 目标目录已更改：模式={mode} 路径={path} | Target folder changed: mode={mode} path={path} |
| `SETTING_CHANGED` | DEBUG | 设置已更改：{key}={value} | Setting changed: {key}={value} |
| `DOWNLOAD_SERVICE_START` | INFO | 下载服务启动：活跃任务={active} | Download service started: active={active} |
| `DOWNLOAD_SERVICE_STOP` | INFO | 下载服务停止 | Download service stopped |
| `LOG_EXPORTED` | INFO | 日志已导出：目录={dir} 文件数={count} | Logs exported: dir={dir} files={count} |
| `STORAGE_PERMISSION_DENIED` | WARN | 存储权限被拒绝：{permission} | Storage permission denied: {permission} |
| `NOTIFICATION_PERMISSION_DENIED` | WARN | 通知权限被拒绝，下载进度将只在应用内显示 | Notification permission denied; download progress is shown in-app only |
| `NETWORK_ERROR` | WARN | 网络错误：地址={url} 状态={code} 原因={error} | Network error: url={url} status={code} reason={error} |

## 6. 隐私提示 / Privacy

**中文**：日志不记录 Cookie、账号密码或完整请求头；但可能包含**歌曲标题/歌手、下载 URL、目标文件路径**
等排障所需信息。把日志发到公开 issue 前请先浏览一遍，必要时删掉本机路径。
**English**: logs never contain cookies/passwords/full request headers, but they do contain song
titles/artists, download URLs and local paths. Skim (or redact local paths) before posting logs publicly.
