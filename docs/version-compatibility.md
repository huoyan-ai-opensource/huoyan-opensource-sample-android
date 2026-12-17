# 版本兼容

| 组件 | 本次版本 / 标识 | 职责 |
| --- | --- | --- |
| 火眼留样客户端 | versionName 2.0.3 / versionCode 4 / `cc.huoyan.opensource.sample` | 留样流程、资料、图片、称重和打印 |
| 留样通信 JAR | 2.0.2 / `huoyan-sample-client-2.0.2.jar` | 物料和人脸通信 |
| 外部 SDK | `cc.huoyan`，版本以设备实际查询为准 | 授权、引擎、模型及共享样本 |
| 本地数据库 | v6 | 兼容已有留样和资料，不给历史记录伪造照片 |

App、通信 JAR 和 SDK 独立版本化。同号不是兼容证明，SDK 支持以真实能力与状态回执为准。JAR 不包含 SDK APK、模型或激活码。

留样 2.0.0 将物料客户端和人脸接口合并到唯一通信 JAR（`huoyan-sample-client-2.0.2.jar`），统一通过 `cc.huoyan.sample.sdk.client.HuoyanSampleClient` 提供留样与人脸入口，同时保留 `cc.huoyan.sdk.client` 物料兼容包。升级自早期双 JAR 版本时请移除旧版通信 JAR，避免重复类冲突。

Android API 24–26 使用 WS；API 27+ 可用本机 AIDL。WS 默认地址 `ws://127.0.0.1:18086/ws`，自定义端点必须由对应配置 API 校验。不要把其它 SDK 的端口或 1.0 Termux 接口接入此工程。

设备升级安装必须保持包名与签名，并提升 `versionCode`。数据迁移测试必须使用隔离库，实际升级先备份设备资料；不通过清数据证明兼容。

本次将 2.0.3 的 versionCode 升至 4。已安装过同包名、较高 versionCode 的内部开发 APK 时，Android 不能直接覆盖降级；维护者应另行准备保留数据的迁移方案，不要求用户卸载或清数据。后续该发行序列递增 versionCode。

v2.0.3 的实际构建、JAR 一致性、协议与设备结果由发布提交的报告确认，文档不继承旧版的“已通过”数量。
