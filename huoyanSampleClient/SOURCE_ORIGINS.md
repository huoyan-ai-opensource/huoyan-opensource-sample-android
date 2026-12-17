# 客户端源码说明

留样通信客户端 `huoyan-sample-client-2.0.2.jar` 由本仓库 `huoyanSampleClient` 模块源码独立构建，不依赖外部兄弟项目或预编译通信二进制包。

- 物料兼容接口位于 `cc.huoyan.sdk.client`，保留 `cc.huoyan.app.aidl` AIDL 线契约与 WebSocket 通信实现。
- 留样与人脸统一入口位于 `cc.huoyan.sample.sdk.client.HuoyanSampleClient`，内部封装双域 AIDL / WebSocket 通信与协议校验。

模块本身不包含页面、业务数据库、相机、电子秤、打印代码、模型或原生引擎。发行包的许可证和第三方说明沿用仓库根目录及 `docs/licenses/`。
