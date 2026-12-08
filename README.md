# 火眼留样客户端v2.0.0

面向食堂、餐饮与集中供餐场景的 Android 食品留样客户端。提供菜品学习与识别、稳定称重、留样人员核验、本地留样记录及标签打印；也可将同仓库的通信 JAR 接入自己的 Android 应用。

[English](README.en.md) · [GitHub](https://github.com/huoyan-ai-opensource/huoyan-opensource-sample-android) · [下载 v2.0.0](https://github.com/huoyan-ai-opensource/huoyan-opensource-sample-android/releases/tag/v2.0.0) · [第一次运行](docs/quickstart.md) · [文档导航](docs/README.md) · [官网与激活联系](https://www.huoyan.cc)

自有业务源码沿用仓库现有的 [Apache License 2.0](LICENSE)。识别引擎、模型和设备运行授权由另行安装的火眼 SDK 提供；第三方库、字体及秤驱动分别遵循[第三方声明](THIRD_PARTY_NOTICES.md)。

## 选择使用方式

| 目标 | 入口 |
| --- | --- |
| 运行完整 App | [快速开始](docs/quickstart.md)：安装 App 与 SDK → 连接并激活 → 配置相机与秤 → 维护菜品和人员 → 学习 → 留样 |
| 在自己的 App 中接入识别 | [中文接入指南](huoyanSampleClient/INTEGRATION_GUIDE.md) · [English guide](huoyanSampleClient/INTEGRATION_GUIDE.en.md) · [Java 示例](huoyanSampleClient/samples/SampleClientExample.java) |
| 修改或构建源码 | [构建](docs/build.md) → [架构](docs/architecture.md) → [测试](docs/testing.md) → [贡献](CONTRIBUTING.md) |

App 包名为 `cc.huoyan.opensource.sample`，versionName 为 `2.0.0`，versionCode 从 `1` 开始。单一通信包 `huoyan-sample-client-2.0.1.jar` 同时提供物料接口与人员接口，不包含相机界面、秤驱动、打印机、业务数据库、识别引擎或模型。配套 SDK 包名为 `cc.huoyan`，与 App 分别安装。

## 功能与界面

- 菜品、档口和人员本地管理；菜品可关联档口，识别或手选后带入，允许本次调整。
- 菜品学习按同一帧的检测框逐张裁出小图；已有 SDK 样本可分页查看、重试、删除和遗忘。列表头像使用当前 SDK 该菜品最早可用的小图。
- 秤读数稳定后连续识别同一菜品，达到设定次数再冻结原图、检测框与重量，由用户确认留样。人脸和留样确认次数分别可设 1–10，默认 3。
- 可选留样人脸核验，默认关闭；自动识别后人工确认姓名和小圆头像。本次确认的完整人脸帧随记录保存，人员学习头像不会代替本次凭证。
- 详情展示本次菜品原图和可选人脸原图，可放大；无照片的历史记录保留。记录支持搜索、今日筛选和手动补打。
- USB UVC / Camera2 相机、物料与人脸独立参数，USB / 设备串口及 Aclas 称重，USB ESC/POS 标签打印。
- 本机 AIDL 或局域网 WebSocket 接入、授权选模、模型状态、中文与英文界面。

| 首页 | 留样登记 |
| --- | --- |
| ![火眼留样首页](docs/images/home-landscape.png) | ![留样登记](docs/images/sampling-landscape.png) |

[更多中英文界面](docs/images/README.md)。公开截图使用演示资料和合成图像，截图中的设备状态不代表识别精度或物理打印验收结果。

## 运行条件

Android API 24+；本机 AIDL 需要 API 27+。WebSocket 默认地址为 `ws://127.0.0.1:18086/ws`。物料识别需要对应能力、有效授权及就绪模型；开启人脸核验时还须具备人脸能力。请通过[官网](https://www.huoyan.cc)确认设备、芯片、宿主包名、授权和模型支持。

连接、初始化或激活返回成功，均不能单独证明模型就绪。按[接入说明](docs/sdk-integration.md)读取真实状态后再开放相关入口。新留样仅使用新鲜稳定的电子秤读数，重量以 kg 精确计算、以 g 展示，不提供手工重量绕过入口。

## 构建与交付

使用 JDK/JBR 17、Android SDK 33、AGP 7.4.2 / Gradle 7.5，Java 11 源码。复制 `local.properties.example` 为本机 `local.properties` 后配置 Android SDK 路径。

```powershell
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:testDebugUnitTest :huoyanSampleClient:testDebugUnitTest
.\gradlew.bat :huoyanSampleClient:verifyAppSdkJar :huoyanSampleClient:compileExample
```

修改通信源码后先执行 `:huoyanSampleClient:updateAppSdkJar`，再校验并构建 App。JAR / ZIP 由 `huoyanSampleClient` 模块导出；完整命令、签名与附件约定见[构建](docs/build.md)和[发布](docs/releasing.md)。

GitHub `v2.0.0` 提供六项附件：签名 Release APK、客户端 ZIP、独立 JAR、中英文 Word 接入指南及 `SHA256SUMS`。两份 Word 来自完整接入指南，在源码 `app/src/main/libs/`、ZIP `docs/` 和 Release Assets 同名同字节。默认 APK 使用[公开 Demo 签名](signing/README.md)，用于非商业开源实验与测试；正式集成须配置自己的私有签名。

构建检查和版本发布均须手动运行 GitHub Actions；推送代码或 tag 不自动发版。发布脚本校验真实 APK 包名、版本及签名、JAR 一致性、完整运行库、文档来源与五个附件摘要，记录构建提交。变更记录见 [CHANGELOG.md](CHANGELOG.md)。

测试覆盖及硬件验收边界见[测试说明](docs/testing.md)。新版本的构建和真机结果以该版本实际报告为准，不将旧版或替身测试当作新版本真实模型验收。

## 文档与支持

[架构](docs/architecture.md) · [版本兼容](docs/version-compatibility.md) · [通信 JAR](huoyanSampleClient/README.md) · [截图](docs/images/README.md) · [安全反馈](SECURITY.md)

界面、相机和称重实现参考[火眼收菜开源 App](https://github.com/huoyan-ai-opensource/huoyan-opensource-receipt-android)；物料通信接口与部分硬件组件沿用火眼识物客户端。保留的 `receipt_*` 资源名用于统一控件规范，业务代码独立于收菜工程。

激活、包名登记、私密问题请通过[火眼官网](https://www.huoyan.cc)联系。普通问题请提供 App / JAR / SDK 版本、设备和脱敏日志；不要公开激活码、人脸、留样照片、业务记录或正式签名。
