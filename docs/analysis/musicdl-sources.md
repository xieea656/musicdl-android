# Python 引擎：上游溯源与各平台接口分析 / Python engine: provenance & per-source analysis

> 本文是 `app/src/main/python/musicdl_core/**` 的分析文档：每个文件改编自上游 musicdl 的哪个文件、
> 六个音乐源的搜索/解析走的是哪条接口、线上实测结果与已知脆弱点。
> This document records provenance (which upstream musicdl file each engine file was adapted from),
> the live API path used by each of the six sources, the recorded live-probe results and the known
> fragility. 契约的唯一权威仍然是 [`docs/bridge-schema.json`](../bridge-schema.json)。

## 1. 溯源 / Provenance

上游项目：**musicdl** by Zhenchao Jin (<https://github.com/CharlesPikachu/musicdl>),
**PolyForm Noncommercial License 1.0.0**, analysed snapshot **2.14.2** (master, 2025-11-20).
本仓库沿用同一许可证，见根目录 `LICENSE` 与 `NOTICE.md`。

每个改编文件头部都带有 `Adapted and modified for MusicDL Android from …` 注释；下表是完整清单。

| 本仓库文件 / adapted file | 上游来源 / upstream source | 说明 / notes |
| --- | --- | --- |
| `musicdl_core/http.py` | `modules/utils/misc.py` (`resp2json`, session setup), `modules/sources/base.py` (`_initsession`) | 仅保留 requests 会话、UA、超时、重试、JSON/文本助手 / trimmed HTTP plumbing |
| `musicdl_core/util.py` | `modules/utils/misc.py` (`legalizestring`, `safeextractfromdict`), `modules/utils/data.py` | 去 BeautifulSoup/bleach/emoji 依赖的轻量清洗 / dependency-free cleaning |
| `musicdl_core/audio.py` | `modules/utils/misc.py` (`AudioLinkTester`), `modules/utils/data.py` | 用一次 Range GET + 字节嗅探代替 ffprobe/filetype/puremagic / one ranged GET + byte sniffing |
| `musicdl_core/registry.py` | `modules/sources/__init__.py`, `BaseMusicClient` quality handling | 源注册表 + 全局码率策略 / registry + quality policy |
| `musicdl_core/sources/base.py` | `modules/sources/base.py` (`BaseMusicClient`) | catalogue-only 搜索 + 延迟解析 / catalogue-only search + deferred resolve |
| `musicdl_core/sources/kuwo.py` | `modules/sources/kuwo.py`, `modules/utils/kuwoutils.py` | 含上游 DES/XOR 移植（`encrypt_query` 与上游逐字节一致） / ported DES/XOR, byte-identical to upstream |
| `musicdl_core/sources/kugou.py` | `modules/sources/kugou.py`, `modules/utils/kugouutils.py` | trackercdn v2 + mobile getSongInfo 兜底 / tracker + mobile fallback |
| `musicdl_core/sources/netease.py` | `modules/sources/netease.py` | 官方 legacy player URL（无需 AES）+ 无损镜像 / legacy unencrypted endpoint + lossless mirror |
| `musicdl_core/sources/qianqian.py` | `modules/sources/qianqian.py` | md5 签名搜索 + tracklink / signed search + tracklink |
| `musicdl_core/sources/migu.py` | `modules/sources/migu.py` | XOR 混淆 listen-url 原样移植 / XOR-obfuscated listen-url kept as upstream |
| `musicdl_core/sources/qq.py` | `modules/sources/qq.py`, `modules/utils/qqutils.py` | musicu catalogue + smartbox 兜底 + 第三方 vkey 解析 / catalogue + smartbox fallback + public vkey resolve |
| `musicdl_core/lyrics.py` | `modules/utils/lyric.py` (`cleanlrc`, `LyricSearchClient`) | 精简 fallback 阶梯 / trimmed provider ladder |
| `musicdl_core/tagger.py` | 新实现（替代 `SongInfoUtils.supplsonginfothensavelyricsthenwritetags`） | 仅用 mutagen 写标签，绝不重编码 / new code: mutagen-only tagging, never re-encodes |
| `musicdl_core/api.py` | `musicdl.py` (`MusicClient` fan-out) , `sources/base.py` | 并发聚合 + 错误隔离 / parallel fan-out + error isolation |
| `bridge.py` | `musicdl/modules/musicdl.py` public facade | Kotlin 唯一调用面 / the only Kotlin-facing module |

参考但**未复制**：**musicdl-web** (<https://github.com/bilinili1416/musicdl-web>) 的
`fastsearch.py`——catalogue-only 搜索 + 用 `raw` 目录记录延迟解析的模式（本引擎按同样思路重写，
未使用其前端代码）。

## 2. 运行时结构 / Runtime shape

```
Kotlin PythonBridge ──► bridge.py (6 functions, always JSON strings, never raises)
                          ├── api.search_all(keyword, sources, limit)   # 并发、每源 1 次请求
                          │     └── registry.CLIENTS[*].search()       # catalogue-only
                          ├── api.resolve_song(payload)                # 仅用户选中的那首
                          │     └── client.resolve(raw_record)         # 质量策略探测
                          ├── api.fetch_lyrics(payload)                # 平台歌词 → lrclib → lyrics.ovh
                          └── tagger.tag_audio(payload)                # mutagen，绝不重编码
```

原则：

1. **搜索必须快**：每个源只发一次目录请求，`ThreadPoolExecutor(max_workers≤6)` 并行，
   不做逐首 URL 探测、不做歌词、不做码率测试。实测 6 源总耗时约 **1.1 s**。
2. **延迟解析（deferred resolve）**：搜索命中携带一个裁剪过的 `raw` 目录记录（JSON 字符串），
   用户点选后才用它解析具体下载地址。解析失败只影响该首，返回 `ok=false` + 中文原因。
3. **永不向 Kotlin 抛异常**：单源异常进入 `errors[]`；`bridge.*` 兜底 `{"ok": false, "message": …}`。
4. **只依赖 requests + mutagen**：不引入 curl_cffi / pycryptodome / cryptography / fake_useragent /
   BeautifulSoup；上游用到这些的路径改为等价的无账号实现或公共镜像。
5. **不重编码音频**：代码只下载原始音频流 + 用 mutagen 写标签；不得转码、不得改变码流。

## 3. 质量策略 / Quality policy

`musicdl_core/audio.py` + `registry.py`：

| 等级 / rank | 判定 / rule | 标签示例 |
| --- | --- | --- |
| 3 无损 | `flac/ape/wav/alac/aiff/wv/dsf/dff`（或 m4a 内 alac） | `FLAC 无损` |
| 2 高码率 | 有损且 bitrate ≥ 256 kbps | `MP3 320k` |
| 1 标准 | 其余有损 | `MP3 128k` |

`resolve(record, prefer_lossless)`：按源内候选顺序探测，命中目标等级（无损优先 → 3，否则 → 2）
立即停止；都达不到时返回已探测到的最佳候选。**探测即验证**：一次 Range GET（≤64 KiB）拿到真实
Content-Length / Content-Type / 首字节，用于判定 ext 与是否可下载，`validated=true` 才回给 Kotlin。
FLAC 解析 STREAMINFO 得到 sample rate / bit depth；MP3 解析帧头得到 bitrate / sample rate；
其余用 `size × 8 / duration` 估算。

## 4. 各源实测分析 / Per-source analysis（2026-12-11 本机实测）

### 4.1 酷我 Kuwo

- **搜索**：`GET http://www.kuwo.cn/search/searchMusicBykeyWord?...&all=<kw>&rn=<n>`，解析
  `abslist[]`。字段：`MUSICRID`(去掉 `MUSIC_` 前缀即 id)、`SONGNAME/ARTIST/ALBUM/DURATION`、
  `MVPIC|hts_MVPIC`（封面）、`MINFO`（可用音质清单，含 `format:flac` 时提示 FLAC）。
- **解析**：官方移动端点 `http://mobi.kuwo.cn/mobi.s?f=kuwo&q=<DES加密query>`（`format=flac|mp3`），
  返回文本 `url=` 行。DES 实现从上游 `kuwoutils.py` 移植，实测与上游 `encrypt_query` **逐字节一致**。
  兜底：`musicapi.haitangw.net/music/kw.php`（公共镜像）。
- **歌词**：`newlyric.kuwo.cn/newlyric.lrc`（XOR + zlib + base64 + gb18030），再经上游
  `convertrawlrc` 把字级 `<ms,ms>` 标记转成普通 LRC。
- **实测**：搜索 5 条 / 解析 FLAC 55.4 MB（44.1 kHz / 24 bit）/ 歌词 70 行。**本日最稳**。

### 4.2 酷狗 Kugou

- **搜索**：`GET https://songsearch.kugou.com/song_search_v2?...`，解析 `data.lists[]`。
  字段：`FileHash`（标准）、`HQFileHash`（320k）、`SQFileHash`（无损）、`Duration`、
  `SingerName/AlbumName`、`Image`（`{size}` 占位符替换为 300）。
- **解析**：`trackercdn.kugou.com/i/v2/` + `key=md5(hash+"kgcloudv2")` 返回 `status=1` 时带
  `url/extName/bitRate/fileSize`；不满足时退回 `m.kugou.com/app/i/getSongInfo.php`。VIP/付费曲
  （如周杰伦原版《晴天》）返回 `status=2` 或空 URL，此时优雅失败并提示需要 VIP。
- **歌词**：`krcs.kugou.com/search` + `lyrics.kugou.com/download`（base64 LRC）。
- **实测**：搜索 5 条；前 2 条 VIP 失败，第 3 条免费 Live 版解析 **MP3 128k 2.15 MB**；歌词 35 行。
  上游的 `gateway.kugou.com/v5/url`（md5-only 签名）本日对所有匿名请求返回 `errcode 20028`
  （需要设备验证），因此不作为主路径。

### 4.3 网易云 Netease

- **搜索**：`POST https://music.163.com/api/cloudsearch/pc`（`s/type/limit/offset`），解析
  `result.songs[]`；`privilege.maxBrLevel/maxbr` 生成 qualityHint，`al.picUrl` 封面，
  `publishTime` 年份。
- **解析**：官方 legacy 接口 `POST /api/song/enhance/player/url`（**无需 eapi/AES 加密**，
  免费曲最高 320k MP3）；无损优先时先试公共镜像 `api.byfuns.top`（返回真实 `.flac` URL），
  再兜底 `musicapi.haitangw.net/music/wy.php`。上游 eapi 需要 pycryptodome，本引擎不用。
- **歌词**：`interface3.music.163.com/api/song/lyric`。
- **实测**：搜索 5 条；无损镜像解析 **FLAC 21.9 MB（48 kHz / 16 bit）**，耗时 2.2 s；歌词 65 行。
  注意：周杰伦原唱在网易云无版权，搜索返回的是翻唱/其他版本——这是平台版权状态，不是引擎缺陷。

### 4.4 千千 Qianqian (91q / 百度太合)

- **搜索**：`GET https://music.91q.com/v1/search?word=...&type=1&pageNo=1&pageSize=n&appid=16073360&sign=<md5>`
  （md5(排序参数串 + 固定 secret)），解析 `data.typeTrack[]`；`allRate` 含 `3000` 时提示 FLAC。
- **解析**：`GET /v1/song/tracklink?TSID=...&rate=3000|320|128`，取 `data.path`
  （兜底 `data.trail_audio_info.path`）。付费曲 `path` 为空 → 优雅失败。
- **歌词**：记录里的 `lyric` 静态 LRC URL。
- **实测**：搜索 5 条；第 1 条《等晴天》付费失败，第 2 条解析 **FLAC 19.7 MB**；歌词 37 行。

### 4.5 咪咕 Migu

- **搜索**：`GET https://c.musicapp.migu.cn/v1.0/content/search_all.do?...`，解析
  `songResultData.result[]`；`rateFormats/newRateFormats/audioFormats` 给出可用音质，
  `imgItems` 封面，`lyricUrl` 歌词。
- **解析**：`GET https://c.musicapp.migu.cn/strategy/listen-url/h5/v2.4`（`signature: 1` 头），
  响应是 **XOR 混淆 JSON**（`MAGIC + seed`，key `Jk8qzuePiJ1qE3mDYhLQ3T73DtDoAhLP`），
  移植自上游 `_decryptresp`。免费曲返回 `MP3_128` 路径；沿用上游把路径里的
  `MP3_128_16_Stero` 改写为 `MP3_320_16_Stero` 的做法（实测 CDN 确实提供 320k 文件，
  10.79 MB ≈ 320 kbps）。付费/无损需 VIP，`Z3D` 为加密格式直接跳过。
- **歌词**：`lyricUrl` 静态 LRC。
- **实测**：搜索 5 条；解析 **MP3 320k 10.79 MB**，耗时 3.0 s（多档位探测）；歌词 65 行。

### 4.6 QQ 音乐

- **搜索**（主）：`GET https://u.y.qq.com/cgi-bin/musicu.fcg?data=<json>`，
  module `music.search.SearchCgiService` / method `DoSearchForQQMusicMobile`，
  **参数 `highlight=1` 是必须的**（`highlight=0` 时接口返回空列表/需登录）；
  解析 `…data.body.item_song[]`（`mid/title/singer/album/interval/time_public/file.size_*`）。
- **搜索**（兜底）：当 `item_song` 缺失（接口偶发 `code 2001` 要求登录/风控）时，
  退回 `c.y.qq.com/splcloud/fcgi-bin/smartbox_new.fcg?key=...`，解析
  `data.song.itemlist[]`（只有 `mid/name/singer`，无专辑/时长/封面）。
- **解析**：官方 `vkey` 端点现在对匿名请求返回 `104009 invalidq`（需要登录/签名），
  因此改用公共 vkey 镜像 `api.vkeys.cn/music/tencent/song/link?mid=…&quality=…`；
  `quality=10` 返回 `.flac`（实测 55.4 MB），按质量顺序依次尝试并探测。
- **歌词**：`c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg`（base64 LRC，需 Referer）。
- **实测**：搜索 1 条（smartbox 兜底）；解析 **FLAC 55.4 MB**；歌词 68 行。
  QQ 在 UI 中默认关闭（`SourceIds.DEFAULT_ENABLED`）。

## 5. 实测汇总 / Live probe summary

命令：在仓库外运行临时脚本 `live_probe.py "晴天 周杰伦"`（工作副本目录 `musicdl-android-work/`，
不提交）。2026-12-11 21:05–22:31 (Asia/Shanghai) 本机网络实测：

| 源 / source | 搜索命中 / hits | 解析结果 / resolved | 大小 / size | 歌词行数 / lyric lines | 备注 |
| --- | --- | --- | --- | --- | --- |
| kuwo | 5 | FLAC 44.1 kHz / 24 bit | 55.4 MB | 70 | 一次成功 |
| kugou | 5 | MP3 128k | 2.15 MB | 35 | 前 2 首 VIP；第 3 首免费可下 |
| netease | 5 | FLAC 48 kHz / 16 bit | 21.9 MB | 65 | 无损镜像 |
| qianqian | 5 | FLAC 44.1 kHz / 16 bit | 19.7 MB | 37 | 第 1 首付费；第 2 首成功 |
| migu | 5 | MP3 320k | 10.8 MB | 65 | 128→320 路径改写 |
| qq | 1 | FLAC 44.1 kHz / 24 bit | 55.4 MB | 68 | smartbox 兜底 + 公共 vkey |

搜索耗时：**6/6 源成功，共 26 条，约 1.1 s（并发）**。
Tagger 端到端（下载酷狗 2.15 MB MP3 → 写标签 → 用 mutagen 重新打开）：

```
TAGGER: ok=True ext=mp3
embedded=['title','artist','albumArtist','trackNumber','year','comment','lyrics','cover','source']
re-open: playable=True length=134.09s bitrate=128000
```

> 该次命中来自酷狗 Live 版，目录记录没有专辑名，因此 `album` 为空被跳过（9 项而不是 10 项）；
> 有专辑名的曲目会写满 10 项。填标签前后音频时长/码率完全一致，证明没有重编码。

## 6. 离线测试策略 / Offline test strategy

CI 无网络，`python-tests` 通过 `conftest.py` 的 autouse fixture 把 `musicdl_core.http.request` 与
`http.session()` 全部替换为立即失败的桩，任何漏 mock 的调用会以 `AssertionError` 暴露，而不是偷偷联网。

- `fixtures/*.json`：从上述真实接口录制的**裁剪**响应（只保留解析所需的字段，不含 cookie/token），
  共约 100 KB；`fixtures/audio/`：ffmpeg 生成的 1 s 静音 mp3/flac/m4a/ogg/wav + 16×16 封面，
  共约 52 KB。**fixtures 总计 < 200 KB**。
- `test_sources_catalog.py`：六个源的目录解析（含 QQ smartbox 兜底）。
- `test_sources_resolve.py`：六个源的解析链（含酷我 DES 路径、咪咕 128→320 改写与 XOR 解密、
  VIP 失败路径）；`audio.probe_audio` 用按 URL 推断音质的假实现替代。
- `test_audio.py`：扩展名/MIME/字节嗅探、FLAC STREAMINFO、MP3 帧头、质量分级与标签。
- `test_lyrics.py`：LRC 规范化、lrclib→lyrics.ovh 阶梯、六个源歌词解码。
- `test_tagger.py`：五种容器的写标签回归（含“MP3 重复写标签不产生重复帧”的回归测试）。
- `test_api.py` / `test_bridge_contract.py`：聚合、错误隔离、resolve 契约字段、bridge 形状。

运行：`python3 -m pytest python-tests -q`（当前 **139 passed**，约 3 s）。

## 7. 已知脆弱点 / Known fragility

| 风险 / risk | 影响 / impact | 现状处理 / mitigation |
| --- | --- | --- |
| 平台接口随时变更（路径/参数/风控） | 单源搜索或解析失败 | 单源隔离：`errors[]` + 其他源照常；`ok=false` 带中文原因 |
| 酷狗 VIP/付费曲无匿名下载地址 | 部分歌无法下载 | 明确提示“需要 VIP”；不会绕过 DRM |
| 网易云/QQ 无损依赖公共镜像 | 镜像下线时降级 | 先走官方（≥320k MP3），镜像只是无损优先；失败自动降级 |
| QQ 官方搜索偶发 `code 2001` 风控 | 命中变少 | smartbox 兜底（只有 mid/标题/歌手）；QQ 默认关闭 |
| QQ 解析依赖公共 vkey 镜像 | 镜像失效则 QQ 无法下载 | 优雅失败；QQ 默认关闭，用户可切换其他源 |
| 咪咕 128→320 改写是上游经验规则 | 个别曲目 320 URL 404 | 探测验证（Range GET），404 自动回退 128 |
| 第三方镜像可能返回低质或错误文件 | 音质/内容不符 | 统一 `probe_audio` 字节嗅探 + Content-Length 校验，`validated` 才返回 |
| 移动网络/运营商对 CN CDN 的差异 | 超时 | 统一超时 (5,12)/(4,8) + urllib3 重试（2 次） |
| Android 明文 HTTP（kuwo mobi / kugou fspc 等） | 系统级 cleartext 限制 | CPython 走原生 socket，不受 Android cleartext 策略限制；Kotlin/OkHttp 不使用这些 URL |

**许可与边界**：不绕过 DRM、不内置任何账号 cookie、不提供 VIP 破解；第三方镜像只用于公开可播放的
音频地址解析，是否会话级风控由各平台决定。项目仅供个人非商业使用（PolyForm Noncommercial 1.0.0）。
