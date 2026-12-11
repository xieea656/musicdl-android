# 构建与发布 / Build & release

> **重要：APK 只由 GitHub Actions 构建，本地不需要（也不应该）跑 Gradle。**
> **Important: APKs are built ONLY by GitHub Actions — no local Android toolchain is required.**

## 1. CI 流水线 / CI pipeline

`.github/workflows/android.yml`（`Android CI`）有三个 job：

| Job | 何时运行 / When | 内容 / What it does |
| --- | --- | --- |
| `python-tests` | 所有 push / PR / 手动触发 | `pytest python-tests` → `scripts/check_workflow.py` → `scripts/verify_consistency.py`（一致性 + 功能逻辑门禁） |
| `build-apk` | 与 `python-tests` **并行**（不依赖它） | JDK 17 + build-time Python 3.12 + 预装 Android SDK → `gradle :app:testDebugUnitTest` → `:app:assembleDebug` → 上传 artifact `musicdl-android-debug-apk`（保留 30 天） |
| `build-release` | **仅** `v*` tag | `needs: [python-tests, build-apk]`（两个门禁都通过才发版）→ 解码签名 keystore → `:app:assembleRelease` → 用 `softprops/action-gh-release@v2` 创建/更新 GitHub Release 并附加 APK + SHA256 |

两个构建 job 都使用：

- **Gradle 8.11.1** + `--no-parallel`（规避 Gradle 8.9 的 state-lock 崩溃，见 chaquo/chaquopy#1339、#1342）；
- runner **预装的 Android SDK**（`ubuntu-latest` 自带 platform 35 / build-tools 35，构建前会断言 SDK 目录存在）；
- `actions/setup-python` 提供的 **Python 3.12**（Chaquopy 要求 build-time Python 与 APP 内嵌版本一致）；
- `gradle/actions/setup-gradle` 的 Gradle 缓存 + `actions/cache` 的 Chaquopy/pip 缓存。

## 2. 安装调试版（Debug） / Install the debug build

1. 打开 [Actions → Android CI](https://github.com/xieea656/musicdl-android/actions/workflows/android.yml)。
2. 选一次成功的 `main` 构建（绿色 ✓）→ 页面底部 **Artifacts** → 下载 `musicdl-android-debug-apk`。
3. 解压得到 `app-debug.apk`，传到手机（数据线 / 网盘均可）。
4. 手机设置里允许"安装未知来源应用"，点击安装即可（**arm64 设备，Android 8.0+**）。

## 3. 发布正式版（Tag 触发） / Publish a release (tag)

**中文**

发布完全由 tag 驱动，不需要手动上传任何文件：

```bash
# 1) 先确认版本号三处一致（见第 4 节）
# 2) 打 tag 并推送（本仓库 push 走镜像，由维护者执行）
git tag -a v1.0.0 -m "MusicDL Android v1.0.0"
git push origin v1.0.0
```

推送 tag 后 CI 自动：`build-release` 构建签名 APK → 生成 `SHA256SUMS.txt` →
在 GitHub **Releases** 页面创建 `MusicDL v1.0.0`，附加 `musicdl-android-v1.0.0.apk` 与校验文件，
正文包含版本、安装说明、日志路径、目标目录、commit 与自动 changelog（上一个 tag 以来的提交）。

- Release 页面：`https://github.com/xieea656/musicdl-android/releases`
- 带 `-` 的 tag（如 `v1.1.0-beta.1`）会自动标记为 **pre-release**。
- Debug artifact 不会自动删除（保留 30 天），**Release 附件永久保留**，用户装 Release 即可。

**English**

Releases are tag-driven. Push `v*` tag → `build-release` builds the signed APK, creates a GitHub
Release (title/body generated in the workflow) and attaches the APK plus `SHA256SUMS.txt`. Tags
containing `-` (e.g. `v1.1.0-beta.1`) are marked pre-release automatically.

## 4. 版本号 / Version bump checklist

发版前四处必须一致（CI 会检查前三处）：

1. `app/build.gradle.kts`：`versionName = "1.0.0"`，**同时递增 `versionCode`**；
2. `docs/bridge-schema.json`：`"version": "1.0.0"`；
3. `README.md`：顶部版本文档徽章 `version-1.0.0`；
4. git tag：`v1.0.0`（tag 名建议 = `v` + `versionName`）。

## 5. 签名密钥 / Signing secrets

仓库 **Settings → Secrets and variables → Actions** 中配置（已在仓库中配置好，换密钥时才需改）：

| Secret | 内容 |
| --- | --- |
| `MUSICDL_KEYSTORE_BASE64` | keystore 文件的 base64（`base64 -w0 release.keystore`） |
| `MUSICDL_KEYSTORE_PASSWORD` | keystore 密码 |
| `MUSICDL_KEY_ALIAS` | 密钥别名（当前为 `musicdl`） |
| `MUSICDL_KEY_PASSWORD` | 密钥密码 |

设置命令（示例，secrets 值从密码管理器读取，**不要写进仓库**）：

```bash
gh secret set MUSICDL_KEYSTORE_BASE64 -R xieea656/musicdl-android < keystore.b64
gh secret set MUSICDL_KEYSTORE_PASSWORD -R xieea656/musicdl-android
gh secret set MUSICDL_KEY_ALIAS -R xieea656/musicdl-android
gh secret set MUSICDL_KEY_PASSWORD -R xieea656/musicdl-android
```

- 若某个 secret 缺失，release 构建会**回退为 debug 签名**（仍可安装，但升级覆盖需同签名），
  并在 CI 里输出 `::warning::`；正式发布前确认 4 个 secret 都在。
- 本机仅保留一份 keystore 离线备份（不要提交到仓库，也不要放进任何构建产物）。

## 6. 校验与安装正式版 / Verify & install a release

```bash
# 下载后校验
sha256sum -c SHA256SUMS.txt

# 检查签名证书（需要 Android SDK build-tools）
apksigner verify --print-certs musicdl-android-v1.0.0.apk
```

安装：允许未知来源 → 安装 `musicdl-android-v1.0.0.apk`。
升级覆盖安装要求与前一个正式版**同一签名密钥**；若之前装的是 debug 版，需要先卸载。

## 7. 常见问题 / Troubleshooting

| 现象 | 原因 / 处理 |
| --- | --- |
| 构建报 `Couldn't find Python 3.12` | Chaquopy 需要 build-time Python 3.12；确认 `build-apk` 里的 `actions/setup-python` 没被删，且 `app/build.gradle.kts` 有 `buildPython("python3")` |
| `Current thread does not hold the state lock` | Gradle 8.9 已知 bug；保持 `gradle-version: "8.11.1"` + `--no-parallel`，不要降级 |
| `Android SDK ... not found` | runner 镜像问题；工作流已断言 SDK 目录存在，重跑即可；不要改回已损坏的 `setup-android` 方案 |
| Release job 403 / `Resource not accessible by integration` | release job 需要 `permissions: contents: write`（工作流已配置）；若组织策略更严，去 **Settings → Actions → General → Workflow permissions** 允许 "Read and write" |
| tag 推了但没触发 | 确认 tag 名以 `v` 开头（`v*`），且推送的是 tag 不是分支；`git ls-remote --tags origin` 检查 |
| 想重发同一个版本 | 删除 GitHub Release 与该 tag（`git push origin :refs/tags/v1.0.0`），重新打 tag 推送；Release 附件会被新构建覆盖 |
| Debug artifact 过期找不到 | artifact 保留 30 天；长期安装请用 Release 附件（永久保留） |
| 失败后想只重跑构建 | Actions 页面该 run → **Re-run failed jobs**；不会重复上传已成功的 artifact |

## 8. 仓库设置建议 / Repository settings

- **Actions 权限**：仓库当前默认是 *read*，工作流里 `build-release` job 单独声明 `contents: write`，
  因此无需修改全局设置即可发布 Release。若以后把发布拆到独立 workflow，记得显式声明该权限。
- **分支保护**（可选，推荐）：保护 `main`，要求 `python-tests` 与 `build-apk` 绿才能合并。
- **Artifact 保留期**：debug 30 天 / release artifact 90 天（见工作流 `retention-days`）；
  Release 附件不占 artifact 配额，长期有效。
- 不需要在仓库里存任何 keystore 或密码：全部走 Actions secrets。
