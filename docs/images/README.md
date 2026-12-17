# 界面截图 / Screenshots

本目录保存火眼留样客户端v2.0.2 的公开展示截图。由 App 实际切换中文和英文后，在目标设备采集；示例资料和图像均为演示或合成内容，不使用设备真实人脸、留样记录或已有学习照片。

This directory contains public screenshots for FireEyes Food Sampling Client v2.0.2. The App runs in its actual Chinese and English language settings, with demonstration records and synthetic images. No private face photos, sample evidence or existing learning library is used.

截图可由 `SampleDocumentationScreenshotsDeviceTest` 重现：该设备夹具使用独立数据库、进程内只读 SDK 替身、随机回环图片服务和虚拟相机。餐盘与蔬菜由 Canvas 绘制并标记 `DEMO · SYNTHETIC IMAGE`；留样候选由测试受控装载，按钮不执行业务写入。所示就绪状态、重量和候选仅用于展示界面，不是实际识别、电子秤或打印回执。

Screens are reproducible with `SampleDocumentationScreenshotsDeviceTest`, using an isolated database, in-process read-only SDK substitute, loopback image server and virtual camera. Canvas-drawn dishes are marked `DEMO · SYNTHETIC IMAGE`. The test supplies the sampling candidate and disables business submission. The displayed readiness, weight and candidate illustrate the UI; they are not actual recognition, scale or printer results.

目标为已有相机权限的横屏设备，夹具不更改权限或系统语言。运行后十张 PNG 位于 App 私有 `cache/sample-documentation/`，维护者逐张审阅后复制至本目录；测试结束恢复原资料库、全量设备和语言偏好。

| 页面 / Screen | 中文 / Chinese | English |
| --- | --- | --- |
| 首页 / Home | ![首页](home-landscape.png) | ![Home](home-landscape-en.png) |
| 留样 / Sampling | ![留样](sampling-landscape.png) | ![Sampling](sampling-landscape-en.png) |
| 学习 / Learning | ![学习](learning-landscape.png) | ![Learning](learning-landscape-en.png) |
| 记录 / Records | ![记录](records-landscape.png) | ![Records](records-landscape-en.png) |
| 系统设置 / Maintenance | ![系统设置](maintenance-landscape.png) | ![Maintenance](maintenance-landscape-en.png) |

截图用于展示界面与流程，不表示真实模型精度、电子秤或物理打印均已验收。维护者在合入图片前检查设备标识、网络地址、授权信息、姓名及业务数据；不直接使用工作区 `codexFile/` 中的私有设备截图。

Screens illustrate the UI and workflow. They do not establish model accuracy, scale correctness or physical printing acceptance. Review device identifiers, network addresses, authorization details, names and business data before committing images.

[返回首页 / Back to README](../../README.md)
