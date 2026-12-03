# 测试与验收范围

## 本地检查

```powershell
.\gradlew.bat :app:testDebugUnitTest :huoyanSampleClient:testDebugUnitTest
.\gradlew.bat :huoyanSampleClient:verifyAppSdkJar :huoyanSampleClient:compileExample
.\gradlew.bat :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug
```

JVM 报告位于各模块 `build/reports/tests/`，Lint 报告位于 `build/reports/`。通信源码和已提交 JAR 都应校验，不能只编译源码后继续交付旧 JAR。

设备测试由 AndroidJUnitRunner 执行。明确选择目标后安装同一构建的 App 和测试 APK；以下为运行一组测试的示例：

```shell
adb -s <serial> shell am instrument -w -e class cc.huoyan.sample.SampleDishImageHistoryDeviceTest cc.huoyan.opensource.sample.test/androidx.test.runner.AndroidJUnitRunner
```

运行全套前审阅测试和夹具的外设边界，不在真实 SDK 学习库、真实打印机或正式业务库上写演示数据。共享设备和模拟器先协调占用；已有同尺寸模拟器优先复用。

公开截图由 `SampleDocumentationScreenshotsDeviceTest` 单独生成，它是演示夹具而非算法验收。该测试需要已有相机权限的横屏设备，以虚拟相机替代实际相机、Canvas 图片替代照片，使用隔离资料和演示候选。输出位于 App 的 `cache/sample-documentation/`；复制前按[截图说明](images/README.md)审阅。

## 关键覆盖

| 范围 | 代表测试 |
| --- | --- |
| 稳定重量、连续独立帧、结果失效 | `SampleRecognitionCycleTest`、`SampleReceivingCaptureDeviceTest` |
| 人脸身份、次数、生命周期、固定最终帧 | `SampleFaceCaptureDeviceTest`、`SampleOperatorSessionDeviceTest` |
| 私有人脸令牌归属与图片校验 | `SampleFaceProofStoreDeviceTest` |
| 数据库升级、照片原字节和详情重试 | `SampleEvidenceStoreDeviceTest`、`SampleEvidenceUiDeviceTest` |
| 既有学习图片、分页失败、SDK 隔离、头像 | `SampleDishImageHistoryDeviceTest` |
| 菜品与档口关联、手工调整优先 | `SampleDishStoreDeviceTest`、`SampleDishManagementDeviceTest` |
| 小图逐框学习及未知结果不重放 | `SampleSmallLearningDeviceTest` |
| 连续次数设置、保存、取消和重建 | `SampleRecognitionSettingsDeviceTest` |
| 打印尝试、自动开关及重建 | `SamplePrintDeviceTest`、`SamplePrinterSettingsDeviceTest` |
| 英文菜单、餐次原值、诊断和标签 | `SampleEnglishUiDeviceTest` |

测试夹具使用独立数据库、随机回环端口、合成图像和客户端替身，备份恢复设备偏好，拦截真实打印发送。只清理该测试创建的图片和令牌，不扫描删除用户资料。

## 实际硬件验收

JVM、协议桩、PNG 下载和合成帧测试验证客户端契约与状态，不代表真实模型精度。目标设备仍需分别验证 UVC / Camera2、屏幕方向、秤协议及读数、USB 权限、物理打印，以及正确人员 / 陌生人员 / 多人 / 遮挡的真实识别表现。

公开验证记录写清源码提交、App/JAR/SDK 版本、设备、实际命令和结果，并将替身与真实硬件结论分开。App 2.0.0 的结果须来自 2.0.0 构建，不能复用旧版的测试结论。

本工作区的原始日志和分析属于 `codexFile/` 中间资料，不作为公开发布资产。公开截图只用经审核的演示数据和合成图像，不能包含业务照片、人脸、授权或设备私密标识。

## 2.0.0 本地验证

2026-12-03，使用 JBR 17、Gradle 7.5 和本机依赖缓存，Debug、Release APK 构建及 App、客户端的两种变体 Lint 均通过，Lint 0错误。App 的51项 JVM 测试、客户端288项 JVM 测试及9项发布脚本回归通过；客户端示例编译、完整六附件、Word 来源和分发 ZIP 及源码与 App 所用 JAR 的字节一致性检查通过。

C50D／rk3576_u、1920×1080 设备上51项定向回归通过，其中包括独立的公开截图演示夹具。覆盖英文跨页与重建、餐次显示和旧存储值、双语标签条码、菜品学习与头像、物料和人脸协议、连续确认、管理页和打印设置。设备原有数据库结构及全部记录一致，偏好和私有照片核对保留。十张公开截图均为该设备上实际运行的中英文界面，内容为合成演示。

以上不包含真实模型识别率、实体秤准确度、物理打印出纸或真竖屏验收；GitHub Actions 结果以该提交的实际运行记录为准。

发布前另外在 C50D 上运行2项真实 Android Parcel 回归，验证内联 RGB/JPEG 及 API 27+ SharedMemory 句柄、原字段顺序和图像字节传递。API 24 字节路径通过屏蔽 SharedMemory 类的 JVM 回归，避免低版本通道解析新平台类型；这不等同于 Android 7 设备实测。测试不连接真实 SDK、相机、秤或打印机，原记录、照片和偏好核对保留。
