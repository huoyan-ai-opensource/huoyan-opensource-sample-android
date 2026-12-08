# 构建与客户端打包

## 工具链

| 项目 | 要求 |
| --- | --- |
| Java 运行构建 | JDK / JBR 17；Gradle 7.5 不支持 Java 21 |
| Gradle / AGP | Wrapper 7.5 / Android Gradle Plugin 7.4.2 |
| Android | compileSdk 33、minSdk 24、targetSdk 28 |
| 客户端 AIDL | Android Build Tools 34.0.0 |
| 源码兼容 | Java 11，App 使用 core library desugaring |
| Aclas JNI | `arm64-v8a` 与 `armeabi-v7a` 供应商库 |

在 Android Studio 打开仓库根目录。将 `local.properties.example` 复制为 `local.properties`，配置 `sdk.dir`；该文件不入库。首次解析依赖需要可用仓库，已有缓存可加 `--offline`。编译客户端不需要模型、激活码或运行中的 SDK。

现有 Windows 工作区必须使用 `D:/JDK` 中的 JDK 17、`GRADLE_USER_HOME=D:/Gradle`，先复用已存在的 Gradle 7.5 分发包，不重复下载。其他开发环境按本机路径配置。

```powershell
$env:JAVA_HOME = 'D:/JDK/jbr-17.0.14'
$env:GRADLE_USER_HOME = 'D:/Gradle'
.\gradlew.bat --offline :app:testDebugUnitTest :huoyanSampleClient:testDebugUnitTest
.\gradlew.bat --offline :huoyanSampleClient:verifyAppSdkJar :huoyanSampleClient:compileExample
.\gradlew.bat --offline :app:assembleDebug :app:assembleRelease :app:assembleDebugAndroidTest
.\gradlew.bat --offline :app:lintDebug :app:lintRelease
```

Linux / macOS 使用 `bash gradlew`。以上为命令示例，执行结果须以实际报告为准。

## 唯一通信 JAR

App 只引用 `app/src/main/libs/huoyan-sample-client-2.0.1.jar`，不会在普通 App 构建时自动更新通信源码。修改 `huoyanSampleClient/src` 后执行：

```powershell
.\gradlew.bat :huoyanSampleClient:updateAppSdkJar
.\gradlew.bat :huoyanSampleClient:verifyAppSdkJar :huoyanSampleClient:compileExample
.\gradlew.bat :huoyanSampleClient:clientDistribution
```

`verifyAppSdkJar` 校验源码输出与 App 引用的实际字节，并拒绝保留旧识物 / 收菜通信 JAR。AclasDriverSdk.jar 是独立供应商驱动，不是重复通信客户端。

| 产物 | 路径 |
| --- | --- |
| Debug APK | `app/build/outputs/apk/debug/huoyan-sample-2.0.0-debug.apk` |
| Release APK | `app/build/outputs/apk/release/`，文件名以实际签名构建输出为准 |
| 通信 JAR | `huoyanSampleClient/build/outputs/jar/huoyan-sample-client-2.0.1.jar` |
| 客户端 ZIP | `huoyanSampleClient/build/distributions/huoyan-sample-client-2.0.1.zip` |
| 中文 Word | `app/src/main/libs/huoyan-sample-client-2.0.1-integration-guide.zh-CN.docx` |
| 英文 Word | `app/src/main/libs/huoyan-sample-client-2.0.1-integration-guide.en.docx` |

Word 从模块的两份完整 Markdown 指南生成，修改指南时运行 `python -B scripts/build-integration-guides.py`，审阅排版后用 `--check` 核对来源与代码完整性。Gradle 只消费已提交 Word；`clientDistribution` 缺任一语言文档直接失败，复制到 ZIP `docs/` 时不转换。ZIP 同时包含本次解析的 `runtime-dependencies.json`，列出所有运行 JAR 的坐标及 SHA-256。

完整发布构建后执行 `python -B scripts/prepare-release.py --output build/distributions/release`。脚本调用 SDK Build Tools 的 `aapt` 和 `apksigner` 核对真实 APK，并核对 JAR、双 Word、ZIP、运行库及六附件摘要；本机通过 `ANDROID_HOME` / `ANDROID_SDK_ROOT` 或 `local.properties` 定位工具。`--report` 可指定六附件目录外的来源校验记录。完整发布顺序见[发布说明](releasing.md)。

## 签名

Debug 和默认 Release 使用本项目公开的 [Demo 签名](../signing/README.md)，仅供非商业开源实验与测试。Release 在未入库的 `local.properties` 中完整配置 `signing.storeFile`、`signing.storePassword`、`signing.keyAlias`、`signing.keyPassword` 时才使用正式签名；配置缺项直接失败，全部未配置才使用 Demo。不要提交本机调试密钥或正式私钥。未签名 APK 不能作为发布附件，公开 Demo 密钥不提供生产身份或 SDK 运行授权。

升级已安装应用时，包名、签名及递增的 `versionCode` 必须兼容。无法覆盖安装时先检查这些值，不用卸载或清数据来掩盖问题。

当前 2.0.0 发行序列从 versionCode 1 开始；曾安装更高安装版本号的内部开发包时，不能直接覆盖降级，见[版本兼容](version-compatibility.md)。中文安装名为“火眼留样客户端v2.0.0”，英文为“HuoYan Food Sampling Client v2.0.0”，构建按 versionName 生成。
