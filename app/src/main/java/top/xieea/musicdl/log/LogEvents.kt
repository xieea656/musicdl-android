package top.xieea.musicdl.log

import top.xieea.musicdl.core.model.LogLevel

/**
 * Every log line the app emits goes through one of these events. Each event
 * carries a Chinese and an English message template so that the two log files
 * stay in sync (requirement: one log copy in Chinese, one in English).
 *
 * Contract with `scripts/verify_consistency.py`:
 *  - ids are unique and upper snake case;
 *  - every entry defines both `zh` and `en`;
 *  - placeholders use `{name}` and exactly match the call sites.
 */
enum class LogEvent(
    val id: String,
    val zh: String,
    val en: String,
    val baseLevel: LogLevel = LogLevel.INFO,
) {
    APP_START(
        "APP_START",
        "应用启动：版本={version}，构建={build}，Python={python}",
        "App started: version={version}, build={build}, python={python}",
    ),
    APP_CRASH(
        "APP_CRASH",
        "未捕获异常，线程={thread}，异常={error}",
        "Uncaught exception, thread={thread}, error={error}",
        LogLevel.ERROR,
    ),
    PYTHON_INIT(
        "PYTHON_INIT",
        "Python 引擎初始化开始",
        "Python engine initialisation started",
    ),
    PYTHON_READY(
        "PYTHON_READY",
        "Python 引擎就绪：版本={version}",
        "Python engine ready: version={version}",
    ),
    PYTHON_INIT_FAILED(
        "PYTHON_INIT_FAILED",
        "Python 引擎初始化失败：{error}",
        "Python engine initialisation failed: {error}",
        LogLevel.ERROR,
    ),

    SEARCH_START(
        "SEARCH_START",
        "开始搜索：关键词={keyword} 来源={sources} 每源数量={limit}",
        "Search started: keyword={keyword} sources={sources} limit={limit}",
    ),
    SEARCH_DONE(
        "SEARCH_DONE",
        "搜索完成：关键词={keyword} 结果={results} 失败源={failed} 耗时={elapsed}ms",
        "Search finished: keyword={keyword} results={results} failed={failed} elapsed={elapsed}ms",
    ),
    SEARCH_FAILED(
        "SEARCH_FAILED",
        "搜索失败：关键词={keyword} 原因={error}",
        "Search failed: keyword={keyword} reason={error}",
        LogLevel.ERROR,
    ),
    SOURCE_FAILED(
        "SOURCE_FAILED",
        "来源失败：来源={source} 原因={error}",
        "Source failed: source={source} reason={error}",
        LogLevel.WARN,
    ),
    HISTORY_SAVED(
        "HISTORY_SAVED",
        "检索记录已保存：记录={recordId} 关键词={keyword} 结果={results}",
        "Search record saved: record={recordId} keyword={keyword} results={results}",
        LogLevel.DEBUG,
    ),
    HISTORY_DELETED(
        "HISTORY_DELETED",
        "检索记录已删除：记录={recordId}",
        "Search record deleted: record={recordId}",
    ),
    HISTORY_CLEARED(
        "HISTORY_CLEARED",
        "已清空历史记录：共 {count} 条",
        "History cleared: {count} records",
    ),

    RESOLVE_START(
        "RESOLVE_START",
        "开始解析下载地址：来源={source} 歌曲={title} 歌手={artist}",
        "Resolving download URL: source={source} title={title} artist={artist}",
    ),
    RESOLVE_DONE(
        "RESOLVE_DONE",
        "解析成功：歌曲={title} 格式={ext} 音质={quality} 大小={sizeBytes}字节 码率={bitrate}kbps",
        "Resolve done: title={title} ext={ext} quality={quality} size={sizeBytes}B bitrate={bitrate}kbps",
    ),
    RESOLVE_FAILED(
        "RESOLVE_FAILED",
        "解析失败：歌曲={title} 来源={source} 原因={error}",
        "Resolve failed: title={title} source={source} reason={error}",
        LogLevel.ERROR,
    ),

    DOWNLOAD_ENQUEUED(
        "DOWNLOAD_ENQUEUED",
        "已加入下载队列：任务={taskId} 歌曲={title} 来源={source}",
        "Queued for download: task={taskId} title={title} source={source}",
    ),
    DOWNLOAD_START(
        "DOWNLOAD_START",
        "开始下载：任务={taskId} 歌曲={title}",
        "Download started: task={taskId} title={title}",
    ),
    DOWNLOAD_PROGRESS(
        "DOWNLOAD_PROGRESS",
        "下载进度：任务={taskId} 进度={percent}% 速度={speed}KB/s",
        "Download progress: task={taskId} percent={percent}% speed={speed}KB/s",
        LogLevel.DEBUG,
    ),
    DOWNLOAD_PAUSE(
        "DOWNLOAD_PAUSE",
        "下载已暂停：任务={taskId}",
        "Download paused: task={taskId}",
    ),
    DOWNLOAD_RESUME(
        "DOWNLOAD_RESUME",
        "下载已继续：任务={taskId} 断点={offsetBytes}字节",
        "Download resumed: task={taskId} offset={offsetBytes}B",
    ),
    DOWNLOAD_CANCEL(
        "DOWNLOAD_CANCEL",
        "下载已取消：任务={taskId}",
        "Download cancelled: task={taskId}",
    ),
    DOWNLOAD_DONE(
        "DOWNLOAD_DONE",
        "下载完成：任务={taskId} 歌曲={title} 文件={file} 大小={sizeBytes}字节 耗时={elapsed}ms",
        "Download finished: task={taskId} title={title} file={file} size={sizeBytes}B elapsed={elapsed}ms",
    ),
    DOWNLOAD_FAILED(
        "DOWNLOAD_FAILED",
        "下载失败：任务={taskId} 歌曲={title} 原因={error}",
        "Download failed: task={taskId} title={title} reason={error}",
        LogLevel.ERROR,
    ),
    DOWNLOAD_INTERRUPTED(
        "DOWNLOAD_INTERRUPTED",
        "下载中断：任务={taskId} 原因={reason}",
        "Download interrupted: task={taskId} reason={reason}",
        LogLevel.WARN,
    ),
    DOWNLOAD_RECOVERED(
        "DOWNLOAD_RECOVERED",
        "启动时恢复下载状态：{count} 个任务标记为中断",
        "Recovered download state on startup: {count} tasks marked interrupted",
        LogLevel.WARN,
    ),
    DOWNLOAD_CLEANED(
        "DOWNLOAD_CLEANED",
        "已清理下载记录：{count} 条",
        "Cleaned download records: {count}",
    ),

    COVER_DOWNLOAD_FAILED(
        "COVER_DOWNLOAD_FAILED",
        "封面下载失败：歌曲={title} 原因={error}",
        "Cover download failed: title={title} reason={error}",
        LogLevel.WARN,
    ),
    LYRICS_FOUND(
        "LYRICS_FOUND",
        "歌词已获取：歌曲={title} 来源={provider} 行数={lines}",
        "Lyrics found: title={title} provider={provider} lines={lines}",
        LogLevel.DEBUG,
    ),
    LYRICS_MISSING(
        "LYRICS_MISSING",
        "未找到歌词：歌曲={title}",
        "Lyrics not found: title={title}",
        LogLevel.WARN,
    ),
    TAG_START(
        "TAG_START",
        "开始写入标签：任务={taskId} 文件={file}",
        "Tagging started: task={taskId} file={file}",
        LogLevel.DEBUG,
    ),
    TAG_DONE(
        "TAG_DONE",
        "标签写入完成：任务={taskId} 已写入={fields}",
        "Tagging done: task={taskId} fields={fields}",
        LogLevel.DEBUG,
    ),
    TAG_FAILED(
        "TAG_FAILED",
        "标签写入失败：任务={taskId} 原因={error}",
        "Tagging failed: task={taskId} reason={error}",
        LogLevel.WARN,
    ),
    FILE_SAVED(
        "FILE_SAVED",
        "文件已写入目标目录：{path}",
        "File saved to target folder: {path}",
    ),
    TARGET_DIR_CHANGED(
        "TARGET_DIR_CHANGED",
        "目标目录已更改：模式={mode} 路径={path}",
        "Target folder changed: mode={mode} path={path}",
    ),
    SETTING_CHANGED(
        "SETTING_CHANGED",
        "设置已更改：{key}={value}",
        "Setting changed: {key}={value}",
        LogLevel.DEBUG,
    ),
    DOWNLOAD_SERVICE_START(
        "DOWNLOAD_SERVICE_START",
        "下载服务启动：活跃任务={active}",
        "Download service started: active={active}",
    ),
    DOWNLOAD_SERVICE_STOP(
        "DOWNLOAD_SERVICE_STOP",
        "下载服务停止",
        "Download service stopped",
    ),
    LOG_EXPORTED(
        "LOG_EXPORTED",
        "日志已导出：目录={dir} 文件数={count}",
        "Logs exported: dir={dir} files={count}",
    ),
    STORAGE_PERMISSION_DENIED(
        "STORAGE_PERMISSION_DENIED",
        "存储权限被拒绝：{permission}",
        "Storage permission denied: {permission}",
        LogLevel.WARN,
    ),
    NOTIFICATION_PERMISSION_DENIED(
        "NOTIFICATION_PERMISSION_DENIED",
        "通知权限被拒绝，下载进度将只在应用内显示",
        "Notification permission denied; download progress is shown in-app only",
        LogLevel.WARN,
    ),
    NETWORK_ERROR(
        "NETWORK_ERROR",
        "网络错误：地址={url} 状态={code} 原因={error}",
        "Network error: url={url} status={code} reason={error}",
        LogLevel.WARN,
    ),
    DOWNLOAD_RETRY(
        "DOWNLOAD_RETRY",
        "下载已重试：任务={taskId} 歌曲={title}",
        "Download retried: task={taskId} title={title}",
    ),
    DOWNLOAD_SERVICE_START_FAILED(
        "DOWNLOAD_SERVICE_START_FAILED",
        "下载服务启动失败：{error}",
        "Failed to start the download service: {error}",
        LogLevel.ERROR,
    ),
    LRC_WRITE_FAILED(
        "LRC_WRITE_FAILED",
        "歌词文件写入失败：任务={taskId} 原因={error}",
        "Failed to write the lyric file: task={taskId} reason={error}",
        LogLevel.WARN,
    ),
    SETTINGS_WRITE_FAILED(
        "SETTINGS_WRITE_FAILED",
        "设置保存失败：{key} 原因={error}",
        "Failed to save a setting: {key} reason={error}",
        LogLevel.WARN,
    ),
}
