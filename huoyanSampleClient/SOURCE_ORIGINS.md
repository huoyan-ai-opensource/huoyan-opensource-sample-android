# 客户端源码来源

留样客户端 2.0.0 从本工作区已有客户端源码独立构建，不读取或重命名旧二进制 JAR。

- 物料接口、WS/AIDL 传输、模型、配置资源和对应测试来自 `huoyan-opensource-retail-android/huoyan-sdk-client`。复制时该仓库 HEAD 为 `58babde8fcc9810d6da593951eff59cb49bcc671`；保留 `cc.huoyan.sdk.client` 与 `cc.huoyan.app.aidl` 的现有接口及服务线契约。
- 留样统一入口与人脸接口、WS/AIDL 传输、模型和对应测试来自 `huoyan-opensource-receipt-android/huoyanReceiptClient`。复制时该仓库 HEAD 为 `2ece6d9dda9781c32f73b1a4f7211fdb64658993`；Java 包迁为 `cc.huoyan.sample.sdk.client`，入口改为 `HuoyanSampleClient`。客户端内部 AIDL 类型同步迁包，`@Descriptor`、事务编号与 Parcelable 线格式保持原样。
- 上述 HEAD 只用于追溯来源；复制包含当时工作树的源码文件。后续留样修订仅维护本模块，构建不依赖兄弟项目。

模块本身不包含页面、业务数据库、相机、电子秤、打印代码、模型或原生引擎。发行包的许可证和第三方说明沿用仓库根目录及 `docs/licenses/`。
