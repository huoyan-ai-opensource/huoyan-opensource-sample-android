# 火眼留样通信客户端 2.0.1

单一 `huoyan-sample-client-2.0.1.jar` 同时提供物料与人脸接口，可由自有 Android App 引用。通信源码在本模块独立构建，不读取或重命名旧二进制 JAR；来源见 [SOURCE_ORIGINS.md](SOURCE_ORIGINS.md)。

[English](README.en.md) · [完整中文接入指南](INTEGRATION_GUIDE.md) · [English integration guide](INTEGRATION_GUIDE.en.md) · [Java 示例](samples/SampleClientExample.java)

## API 与范围

- `cc.huoyan.sample.sdk.client.HuoyanSampleClient`：同一后台线程串行使用的统一 facade，物料识别 / 学习 / 样本管理、人脸检测 / 注册 / 识别 / 样本管理、状态、激活和发现。
- `cc.huoyan.sdk.client.HuoyanSdkClient`：保留物料客户端的完整公开接口与模型，用于兼容现有物料业务调用。
- Java 11 / Android API 24+；本机 AIDL 需要 API 27+。WS 默认 `ws://127.0.0.1:18086/ws`，物料与人脸指向同一台 SDK。
- 不包含 Activity、相机、秤、打印机、业务库、识别引擎、模型或运行授权。普通 JAR 不合并 Manifest 或 Gradle 依赖。

## 构建任务

```powershell
.\gradlew.bat :huoyanSampleClient:clientJar
.\gradlew.bat :huoyanSampleClient:updateAppSdkJar
.\gradlew.bat :huoyanSampleClient:verifyAppSdkJar :huoyanSampleClient:compileExample
.\gradlew.bat :huoyanSampleClient:clientDistribution
```

在仓库根执行。Linux/macOS 使用 `bash gradlew`。JAR 位于 `build/outputs/jar/`，ZIP 位于 `build/distributions/`；App 引用 `../app/src/main/libs/huoyan-sample-client-2.0.1.jar`。普通 App 构建不会自动更新它。

`clientDistribution` 要求四份双语 Markdown 说明和两份 Word 指南存在，并编译示例、运行 Release 单元测试。ZIP 包含 JAR、完整运行库、`runtime-dependencies.json`、`docs/` 中两份 Word、示例、混淆规则和许可；宿主仍须配置 Manifest、权限及模型状态门禁。依赖清单记录本次解析的运行库坐标和 SHA-256，发布脚本逐文件核验。

Word 固定为 `huoyan-sample-client-2.0.1-integration-guide.zh-CN.docx` 和 `.en.docx`，由 `scripts/build-integration-guides.py` 从两份完整 Markdown 生成到 `app/src/main/libs/`。源码、ZIP `docs/` 和 Release Assets 保持同名同字节；文档内嵌规范化为 LF 的 Markdown 及来源摘要，修改指南须重新生成并审阅 Word。GitHub 发版的六项附件和校验步骤见[发布](../docs/releasing.md)，构建要求见[构建](../docs/build.md)和[测试](../docs/testing.md)。

迁移时删除旧 `huoyan-sdk-client-2.0.0.jar` 和 `huoyan-receipt-client-2.1.0.jar`，避免重复类。此前收菜 facade 的包改为 `cc.huoyan.sample.sdk.client`，类改为 `HuoyanSampleClient`；物料兼容接口包名不变。

自有源码沿用根 [LICENSE](../LICENSE)；第三方和供应商构件见 [THIRD_PARTY_NOTICES.md](../THIRD_PARTY_NOTICES.md)。SDK APK、模型和激活需另行取得。
