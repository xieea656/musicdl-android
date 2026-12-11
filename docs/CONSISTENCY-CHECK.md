# 一致性校验 / Consistency & function-logic gate

> 这是仓库的"代码一致性 + 功能逻辑验证"门禁：CI 在构建 APK **之前**运行，任何一项不一致都会让
> `python-tests` job 变红，从而阻止 APK 上传。
> This is the code-consistency + function-logic gate. CI runs it before building the APK; any
> inconsistency fails the `python-tests` job, so no APK is published.

## 1. 本地运行 / Run locally

```bash
cd musicdl-android

# 1) Python 单元测试（纯 CPython，无 Android、无网络）
python3 -m pip install -r python-tests/requirements.txt   # requests / mutagen / pytest
python3 -m pytest python-tests -q

# 2) GitHub Actions 工作流结构校验（stdlib YAML 子集解析器，不依赖 PyYAML）
python3 scripts/check_workflow.py

# 3) 一致性 + 功能逻辑校验（stdlib only，确定性，< 10 s）
python3 scripts/verify_consistency.py
```

三个脚本都是**只用标准库**、**不联网**、**确定性输出**；在 CI 的 `python-tests` job 中依次执行
（见 [`.github/workflows/android.yml`](../.github/workflows/android.yml)）。

## 2. CI 校验了什么 / What CI verifies

`scripts/verify_consistency.py`（约 70 项检查，输出 `PASS`/`FAIL` 行，任一 FAIL → 退出码 1）：

### Python 引擎与桥 / Python engine & bridge

| 检查 | 失败通常意味着 |
| --- | --- |
| 所有 `.py` 文件可编译 | 语法错误（含 `scripts/` 和 `python-tests/`） |
| `bridge.py` 暴露的函数 == `docs/bridge-schema.json.functions` | 增删桥函数没同步 schema 或反过来 |
| `bridge.py` 能在普通 CPython 上 import | 模块级代码依赖了 Android/重依赖 |
| `bridge.py` 模块级只 import 标准库 | 在文件顶部 import `requests`/`mutagen`/`musicdl_core`（会拖慢启动） |
| `PythonBridge.kt` 按名字调用每个 schema 函数 | Kotlin 侧漏接某个桥函数 |
| 引擎只用 stdlib + `requests` + `mutagen`（`urllib3` 为 requests 自带） | 引入新的第三方依赖 |
| Chaquopy pip 版本 == `python-tests/requirements.txt`（除 pytest） | 两处依赖版本漂移 |
| 每个 `<source>.py` 的 `CLIENT.id` == schema sources | 新增音乐源漏改 registry/契约 |

### 契约与模型 / Contract & models

| 检查 | 失败通常意味着 |
| --- | --- |
| `bridge-schema.json` 可解析、functions/types/sources/version 完整 | JSON 损坏或字段缺失 |
| 返回类型都已在 `types` 中定义 | 新类型没登记 |
| Kotlin `@Serializable` 模型字段集 == schema 字段集（`Models.kt`） | 桥字段改名/增删只改了一边 |
| Python `SOURCE_IDS`/`SOURCE_NAMES`、`registry.py`、Kotlin `SourceIds`、schema `sources` 完全一致 | 来源 ID 不同步 |
| Kotlin `DEFAULT_ENABLED ⊆ ALL`，QQ 默认关闭 | 默认来源配置错误 |
| Gradle `versionName` == schema `version`；README 徽章同版本 | 发版时漏改版本号 |
| `musicdl_core.__version__` 是 semver | 版本号被删/格式错误 |

### 日志 / Logging

| 检查 | 失败通常意味着 |
| --- | --- |
| 事件数 ≥ 10、ID 唯一、`UPPER_SNAKE_CASE`、枚举名 == ID | 事件定义写错 |
| 每个事件中文/英文模板都非空，且 `{placeholder}` 集合一致 | 中英模板漏参数 |
| 所有 `LogEvent.X` 引用都存在 | 调用了没定义的事件（先加事件再加调用点） |
| 调用点传入参数 == 模板占位符（逐调用点比对） | 少传/多传/写错参数名（日志里会留下未替换的 `{x}`） |
| `LogLevel` 枚举与引用一致 | 级别常量改名 |

### 字符串、Manifest、代码布局 / Strings, manifest, layout

| 检查 | 失败通常意味着 |
| --- | --- |
| `values/strings.xml` 与 `values-zh-rCN/strings.xml` key 集合、格式参数、非空值一致 | 只加了一种语言 |
| 所有 `R.string.x` 与 XML `@string/x` 引用都能解析 | 删了字符串但代码还在用 |
| 每个 `DownloadStatus` 都有 `downloads_status_<小写>` 中英文案；active/terminal 状态集合正确 | 状态机与 UI 文案不同步 |
| Manifest：MainActivity（exported+LAUNCHER）、DownloadService（`dataSync`、不导出）、权限、FileProvider、Application 类 | 组件被误删/改名 |
| 每个 `.kt` 的 `package` 与目录一致 | 文件放错目录或包名写错 |

### 仓库卫生、密钥、工作流与文档 / Hygiene, secrets, workflow, docs

| 检查 | 失败通常意味着 |
| --- | --- |
| 没有跟踪构建产物/压缩包/`.apk`/`.class`/`__pycache__` 等 | 误 `git add` 了构建目录 |
| 没有 > 2 MiB 的跟踪文件 | 误提交大文件（APK/音频样本） |
| `.gitignore` 覆盖 `build/`、`.gradle/`、`__pycache__/`、`*.pyc`、`local.properties`、`*.apk`、`work/` | 忽略规则被删 |
| 没有绝对开发机路径（Linux home、macOS 用户目录、Windows 用户目录等本机路径） | 代码/文档里硬编码了本机路径 |
| 没有形如 GitHub token / AWS key / 私钥 / JWT 的字符串 | 把真实密钥写进了仓库 |
| 必需文档存在、README 相对链接可解析、README 写明 CI/日志路径/目标目录/许可证 | 文档缺失或链接失效 |
| `LICENSE` 是 PolyForm Noncommercial 1.0.0、`NOTICE.md` 保留上游署名 | 改坏了许可证 |
| `scripts/check_workflow.py` 通过 | 工作流 YAML 结构问题（见下节） |

`scripts/check_workflow.py` 用**标准库实现的 YAML 子集解析器**校验 `android.yml`（CI 环境没有
PyYAML）：触发器（main/v* tag/PR/manual）、默认只读权限、`python-tests → build-apk → build-release`
的 fail-fast `needs` 链、每个 job 的 `timeout-minutes`、JDK 17 / Python 3.12 / Gradle 8.11.1 固定版本、
`--no-parallel`（规避 Gradle 8.9 state-lock bug：chaquo/chaquopy#1339、#1342）、预装 Android SDK
校验、Chaquopy 缓存、稳定 artifact 名（`musicdl-android-debug-apk`）、release job 的
`contents: write` 与 `softprops/action-gh-release@v2` 发布配置、禁止 `sudo`/本地 wrapper/未知 Action。

## 3. 常见失败与修法 / Common failures & fixes

| 报错 / Failure | 修复 / Fix |
| --- | --- |
| `Kotlin models match bridge schema exactly ... missing/extra` | 同时改 `docs/bridge-schema.json` 和 `core/model/Models.kt`，并让 `api.py` 返回同名字段 |
| `python / Kotlin / schema source ids agree` | 四处来源列表（`musicdl_core/__init__.py`、`registry.py`、`Models.kt` SourceIds、schema `sources`）改为同一集合 |
| `all LogEvent references exist: unknown=[...]` | 在 `log/LogEvents.kt` 新增该事件（中英模板占位符一致），或修正调用点的 ID |
| `log call sites pass exactly the template placeholders` | 调用点 `"key" to value` 的参数名必须与模板 `{key}` 完全一致（含数量） |
| `EN/ZH string resources have identical keys` | 两个 `strings.xml` 同步增删 key；格式参数必须一致 |
| `all R.string references resolve` | 新增/删除字符串时同步所有引用 |
| `required documentation exists` | 恢复 `docs/ARCHITECTURE.md`、`LOG-PATHS.md`、`CONSISTENCY-CHECK.md`、`RELEASE.md` |
| `README shows the current version (badge)` | README 顶部版本徽章/版本行改成与 `versionName` 一致 |
| `no secret-looking tokens committed` | 立刻撤销该提交、**轮换泄露的密钥**，再清理 git 历史（`git filter-repo`），不要只删文件 |
| `GitHub Actions workflow is valid` | 按行号修 YAML；再跑 `python3 scripts/check_workflow.py` 看具体 FAIL |
| `stub markers still present`（仅 NOTE，不失败） | 占位实现尚未替换，属于开发中间态提示 |

## 4. 单一事实来源 / Single sources of truth

| 内容 | 权威位置 |
| --- | --- |
| Kotlin ↔ Python 契约（函数、字段、来源、版本） | `docs/bridge-schema.json` |
| 音乐源 ID | `musicdl_core/__init__.py` 的 `SOURCE_IDS` + `Models.kt` 的 `SourceIds`（必须一致） |
| 日志事件与双语文案 | `log/LogEvents.kt` |
| 界面文案 | `res/values/strings.xml`（英文）+ `res/values-zh-rCN/strings.xml`（中文） |
| 版本号 | `app/build.gradle.kts versionName` == `bridge-schema.json version` == README 徽章 |
| CI 行为 | `.github/workflows/android.yml`（由 `scripts/check_workflow.py` 守护） |
| 日志路径 | `log/BilingualLog.kt`（文档见 `docs/LOG-PATHS.md`） |

改动以上任一位置时，按第 2 节的检查项同步更新对应位置；本地跑一遍三个命令再提交。
更多发布流程见 [`RELEASE.md`](RELEASE.md)，运行架构见 [`ARCHITECTURE.md`](ARCHITECTURE.md)。
