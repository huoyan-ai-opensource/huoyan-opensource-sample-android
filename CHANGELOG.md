# 版本记录 / Changelog

## 2.0.1 — 2026-12-16

- 留样 App `2.0.1`（`versionCode=2`），配套客户端 JAR `2.0.2`。
- 识物 SDK 覆盖升级后，留样 App 可自动恢复 AIDL 和本机 WebSocket 连接。
- 优化相机图像转换和传输，区分 AIDL 与 WebSocket 的图像大小限制。
- 调整打印回执、加载和确认弹窗的尺寸，完善 SDK 连接提示。

## 留样客户端 JAR 2.0.2 / Sample Client JAR 2.0.2

- 留样 App 在 WebSocket 上发送 JPEG，在本机 AIDL 上发送 RGB888。客户端保留调用方选择的 WS 图片格式，并在发送前校验载荷和几何尺寸。
- The sampling app sends JPEG over WebSocket and RGB888 over local AIDL. The client preserves the caller's chosen WS format and checks the payload and dimensions before sending it.

## 留样客户端 JAR 2.0.1 / Sample Client JAR 2.0.1

- 物料检测、识别和学习通过 AIDL 或 WebSocket 发送紧凑 RGB888。留样相机帧直接转换为 RGB888，凭证照片仍按原有方式生成。
- Material detection, recognition, and learning send packed RGB888 over AIDL or WebSocket. The sampling app converts camera frames directly to RGB888 and continues to generate evidence photos separately.

## 2.0.0 — 首次 GitHub 版本

- 留样 App 2.0.0，versionCode 1；支持中文与英文界面。
- 菜品、档口和人员资料管理；菜品学习逐框保存同帧小图，列表支持历史样本与头像。
- 新鲜稳定秤读数后连续识别并冻结原图，人工确认留样；详情保留菜品及可选人脸凭证。
- 可选留样人员人脸核验、独立确认次数配置、USB 标签打印与历史补打。
- 独立源码构建的 `huoyan-sample-client-2.0.0.jar` 同时提供物料与人脸通信；包括可编译示例、双语 Markdown / Word 指南和完整运行库 ZIP。
- 内联图片路径与 API 27+ 共享内存操作分开，保留原 AIDL 字段顺序，避免 Android API 24 的 WebSocket 通道解析 SharedMemory。
- 手动构建与发布工作流；六项同源附件、真实 APK / 签名校验、来源提交及 SHA-256 记录。

本次按新发行序列从 versionCode 1 开始。较高内部开发版本号或不同签名不能直接覆盖；升级和数据保留见[版本兼容](docs/version-compatibility.md)。默认公开 Demo 签名仅供非商业开源实验与测试。识别引擎、模型与激活由外部 SDK 提供。

First GitHub release: App and client JAR 2.0.0, versionCode 1. This version adds Chinese and English sampling flows, local dish/station/staff management, cropped learning samples, stable-weight recognition with user confirmation, retained dish and optional face evidence, and label printing. The source-built client ships with a compilable Java sample, complete bilingual Markdown/Word guides and runtime libraries. Manual workflows verify the six release assets, actual APK/signature, source commit and checksums. See [release requirements](docs/releasing.md) and [signature and upgrade compatibility](docs/version-compatibility.md).
