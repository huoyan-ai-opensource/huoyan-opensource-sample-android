# 贡献指南 / Contributing

先阅读 [构建](docs/build.md)、[架构](docs/architecture.md)和 [AGENTS.md](AGENTS.md)。业务代码、注释和日志保持中文，面向用户的文案放入 Android 字符串资源并同时更新英文；不要把业务存储值改成随语言变化的展示文案。

提交应说明触发条件、实际行为、预期行为、修改范围及实际验证。修改状态、数据迁移、图片归属或 SDK 契约时，补充能验证外部行为的回归；改通信源码后同步唯一客户端 JAR 并运行字节一致性检查。页面与布局交付前按项目要求格式化。

请保留历史资料、签名兼容和设备偏好。设备测试使用隔离数据库、合成图像和本机协议桩，不连接真实学习库执行学习 / 遗忘，也不触发实体打印。不得提交正式授权、签名密钥、人脸、留样照片或用户资料。

For contributions, describe the reproduction steps, expected behavior, final change and checks actually run. Keep UI text in bilingual Android resources. Update and verify the single client JAR when its source changes. Use isolated data and synthetic images for tests; retain existing records and device preferences. Do not commit credentials, production keys, private photos or business data.

安全问题按 [SECURITY.md](SECURITY.md)私密反馈。识别模型、激活及设备授权问题通过[火眼官网](https://www.huoyan.cc)联系，不在普通问题中公开激活码。
