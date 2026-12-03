# 版本交付

## 发布前核对

App `versionName`、`versionCode`、应用名称、README 和截图描述应指向同一版本。通信 JAR 使用模块自己的 `clientVersion`；本次 App 与 JAR 都为 2.0.0，不意味着今后必须同步递增。实际 SDK 版本单独记录。

发布依据是已验证的源码提交、签名 APK、可编译示例和真实校验结果。没有实际远程工作流运行时，不写“GitHub CI 已通过”；本仓库的文档和本地构建也不会自动创建远程仓库或发布 Release。

仓库提供 `.github/workflows/build.yml`，在 GitHub Actions 中手动运行。它校验已提交 JAR、运行单测和 Lint、构建 Debug APK 及客户端分发包，并上传附件和 SHA256SUMS；不创建仓库、tag 或 Release，不使用正式签名。

## 本地准备

GitHub 主仓库为 [huoyan-ai-opensource/huoyan-opensource-sample-android](https://github.com/huoyan-ai-opensource/huoyan-opensource-sample-android)。首次以已验证的 2.0.0 源码快照初始化 main 和 develop；原 CNB 历史独立保留。后续开发提交到 develop，验证后合入 main；代码推送不自动创建 tag 或 Release。

```powershell
.\gradlew.bat :app:testDebugUnitTest :huoyanSampleClient:testDebugUnitTest
.\gradlew.bat :huoyanSampleClient:verifyAppSdkJar :huoyanSampleClient:compileExample
.\gradlew.bat :huoyanSampleClient:clientDistribution :app:assembleRelease :app:lintRelease
```

客户端源码改变时先单独运行 `:huoyanSampleClient:updateAppSdkJar`，提交实际 JAR 后重新检查。发布过程不应静默覆盖源码树中的 JAR。确认最终 Release APK 已签名、包名正确、版本可升级，并在指定设备做对应范围回归。

## 附件

| 文件 | 内容 |
| --- | --- |
| `huoyan-sample-2.0.0-release.apk` | 实际签名的完整 App；未签名产物须先完成签名与验证 |
| `huoyan-sample-client-2.0.0.jar` | 唯一物料 / 人脸通信 JAR，宿主仍需运行库 |
| `huoyan-sample-client-2.0.0.zip` | JAR、运行库、双语 Markdown 指南、示例、混淆规则和许可 |
| `SHA256SUMS` | 上述实际附件的 SHA-256，不包含清单自身 |

JAR ZIP 中保留 `README.md`、`README.en.md`、`INTEGRATION_GUIDE.md`、`INTEGRATION_GUIDE.en.md`、`samples/`、`consumer-rules.pro` 与第三方声明。不将原始业务库、设备配置、人脸、样本照片、激活码或正式私钥放进 ZIP。当前交付约定为 Markdown 指南；没有生成并验证的 Word 文件不得列为已有附件。

摘要必须从最终附件重新计算。PowerShell 可用 `Get-FileHash -Algorithm SHA256 <文件>`；Linux 用 `sha256sum`，macOS 用 `shasum -a 256`。检查 APK 签名与包名不能由 SHA-256 代替。

## 公开内容

截图按[截图说明](images/README.md)提供中文与英文版本，只使用合成图和演示记录。逐张检查人脸、留样照片、姓名、设备号、IP、授权信息及日志。

确认 README 相对链接和图片存在，许可证与供应商声明齐全，版本和签名说明与实际构建一致。未明确授权的供应商构件不因工程名带 opensource 而自动获得再分发权。

实际发布、推送、创建 tag 和公开仓库操作由维护者在验证完成后执行。已公开 tag 不移动，已下载的附件不静默替换；修订附件应重新计算摘要并明确说明。
