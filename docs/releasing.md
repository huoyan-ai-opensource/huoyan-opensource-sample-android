# GitHub 版本交付

主仓库为 [huoyan-ai-opensource/huoyan-opensource-sample-android](https://github.com/huoyan-ai-opensource/huoyan-opensource-sample-android)。开发提交进入 `develop`，验证后合入 `main`；已公开 tag 不移动。App 默认版本、应用名称、README 和变更记录应一致。当前 App 为 2.0.3（versionCode 4），客户端 JAR 为 2.0.2，由客户端模块独立维护。

## 六项附件

| Release Asset 原始文件名 | 内容 |
| --- | --- |
| `huoyan-sample-2.0.3-release.apk` | 已签名的完整 App |
| `huoyan-sample-client-2.0.2.zip` | 客户端 JAR、全部运行库、依赖摘要、Markdown / Word、示例及许可 |
| `huoyan-sample-client-2.0.2.jar` | 唯一物料 / 人脸通信 JAR，宿主仍须提供运行库 |
| `huoyan-sample-client-2.0.2-integration-guide.zh-CN.docx` | 完整中文接入指南 |
| `huoyan-sample-client-2.0.2-integration-guide.en.docx` | 完整英文接入指南 |
| `SHA256SUMS` | 五个实际附件的 SHA-256，清单不包含自身 |

发布附件包含签名 Release APK、完整客户端 ZIP、独立 JAR、中英文 Word 接入指南及 `SHA256SUMS`，分别使用 App 和客户端 JAR 的版本号。GitHub Assets 不设置自定义展示名，不混入 Debug APK、测试 APK、校验报告或额外压缩包。

两份 Word 的源文件位于 `app/src/main/libs/`，从完整 Markdown 生成；ZIP 的 `docs/` 和 Release Assets 必须同名同字节，不能单独另存或再转换。Word 内 `META-INF/source.json` 记录版本、语言、源码路径及 LF 规范化 Markdown 的 SHA-256，`META-INF/source.md` 保存同一份规范化正文。

## 本地准备与校验

先明确[签名](../signing/README.md)和[升级兼容](version-compatibility.md)。默认 Debug / Release 使用公开的 `signing/huoyan-sample-demo.jks`，仅供非商业开源实验与测试。正式 Release 必须在未入库的 `local.properties` 中完整配置四项私有签名参数；缺项构建直接失败。更换签名不能直接覆盖旧签名应用，不能用清数据掩盖问题。

```powershell
# 修改通信源码后显式更新，发布校验不会替换源码树中的 JAR。
.\gradlew.bat :huoyanSampleClient:updateAppSdkJar
python -B scripts/build-integration-guides.py
python -B scripts/build-integration-guides.py --check
.\gradlew.bat :app:testDebugUnitTest :huoyanSampleClient:testDebugUnitTest
.\gradlew.bat :huoyanSampleClient:verifyAppSdkJar :huoyanSampleClient:compileExample
.\gradlew.bat :huoyanSampleClient:clientDistribution :app:assembleRelease :app:assembleDebugAndroidTest
.\gradlew.bat :app:lintDebug :app:lintRelease :huoyanSampleClient:lintDebug :huoyanSampleClient:lintRelease
python -B -m unittest discover -s scripts/tests -p "test_*.py"
python -B scripts/prepare-release.py --output build/distributions/release
```

生成 Word 需要 Python 与 `python-docx`；修改 Markdown 后重新生成、逐页审阅再提交 Word。普通 Gradle 构建只消费已提交文档，不自动重新生成。Linux / macOS 使用 `bash gradlew`。

`prepare-release.py` 实际核对 APK 的 `output-metadata.json`、`aapt dump badging` 包名 / 版本、`apksigner verify` 签名；核对源码构建和 App 引用 JAR 的字节、JAR 版本与边界；核对 Word 正文和来源；核对 ZIP 内 JAR、Word、四份 Markdown、示例、混淆规则及许可的同源字节。ZIP 中 `runtime-dependencies.json` 记录本次解析的所有运行 JAR、坐标和摘要，逐项检查 Gson、WebSocket、SLF4J、fastjson、OkHttp、Okio、Kotlin 及其它传递依赖，拒绝漏包和清单外 JAR。

通过后脚本才整理六附件及五行摘要，并将源码提交、工作树状态、签名证书摘要、Word 来源和附件摘要写入 `build/reports/release-verification.json`。可用 `--report <路径>` 改变记录位置，记录必须位于六附件目录之外。本地审阅允许未提交工作树并如实标记；最终提交后以 `--require-clean` 重跑，发布 tag 校验再加 `--tag <发布标签>`。指定 tag 时必须已存在并指向当前提交。

维护当前工作区时，中间产物、日志及本机校验记录按 `AGENTS.md` 统一放在工作区 `codexFile/`，通过 `--output` / `--report` 和测试临时目录配置指定路径；正式源码、两份 Word 与发行 JAR 仍在项目内。

## 手动 GitHub Actions

- `build.yml`：仅 `workflow_dispatch`。从选择的分支提交执行单测、示例、App / 客户端 Lint、Debug / Release 打包和完整六附件校验，上传附件及独立报告，不创建 tag 或 Release。
- `release.yml`：支持推送 `vMAJOR.MINOR.PATCH` tag 自动触发，也支持 `workflow_dispatch` 手动输入现有 tag 触发。检出该 tag，核对它与 App 默认版本，执行全量测试、打包与六项附件校验，自动从 `CHANGELOG.md` 提取当前版本更新内容并创建/更新 GitHub Release。

所有外部 Actions 均固定到明确提交哈希。推送代码或 tag 都不会自动发布；发布权限只授予 `publish` job，检出不保留凭证。没有真实运行结果时，不把静态校验或本地结果写成 GitHub CI 已通过。

维护者也可先手动运行 `build.yml`，确认该提交的 CI 后按 App 发布版本创建新标签，将同一提交本地校验的六份附件上传到 GitHub Draft Release，逐项复核后发布；此时不再重复运行 `release.yml`。上传必须保留原始文件名，label 留空，复核 Release `target_commitish` / tag 提交、附件数量与下载后的 SHA-256。

## 公开内容与修订

截图遵循[截图说明](images/README.md)，只使用合成图与演示资料。附件不包含业务数据库、设备偏好、真实人脸或留样图、激活码、正式密钥。源码中公开 Demo 密钥已明确标识，不代表生产签名或 SDK 运行授权。

摘要从最终附件计算；PowerShell 用 `Get-FileHash -Algorithm SHA256 <文件>`，Linux 用 `sha256sum -c SHA256SUMS`。SHA-256 不能代替 APK 签名校验。已经公开的附件不静默替换，修订内容应使用新的版本并重新记录来源与摘要。
