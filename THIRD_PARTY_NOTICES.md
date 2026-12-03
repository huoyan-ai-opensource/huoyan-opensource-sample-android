# 第三方组件与资源 / Third-party notices

本仓库自有业务源码沿用现有 [Apache License 2.0](LICENSE)。以下组件保留各自许可；本说明不另行授予外部 SDK 引擎、模型、激活、供应商构件或商标的使用权。

Application source retains the existing Apache 2.0 license. Dependencies and assets keep their own terms. This document does not grant rights to the external SDK engine, models, activation, vendor binaries or trademarks.

| 组件 / Component | 声明版本 / Declared version | 许可与来源 / License and source |
| --- | --- | --- |
| AndroidX AppCompat / RecyclerView / ConstraintLayout | 1.3.1 / 1.2.1 / 2.1.4 | Apache 2.0, AndroidX |
| Material Components | 1.4.0 | Apache 2.0, Google |
| Gson | 2.11.0 | Apache 2.0, Google |
| Java-WebSocket | 1.5.2 | MIT, Nathan Rajlich and contributors |
| SLF4J（传递依赖 / transitive） | 由实际依赖解析确定 / resolved transitively | MIT, QOS.ch |
| fastjson | 1.2.47 | Apache 2.0, Alibaba |
| OkHttp / Okio | 4.10.0 / 传递版本 | Apache 2.0, Square；以实际解析结果为准 / confirm resolved versions |
| Kotlin standard library | 1.8.20 | Apache 2.0, JetBrains |
| ZXing Core | 3.4.1 | Apache 2.0, ZXing authors |
| UVCAndroid | 1.0.6 | 顶层 Apache 2.0；原生组件分别授权 / native components retain separate terms |
| usb-serial-for-android | 3.8.0 | [MIT 原文](docs/licenses/USB_SERIAL_LICENSE.txt), [upstream](https://github.com/mik3y/usb-serial-for-android/tree/v3.8.0) |
| Android-SerialPort-API | 2.1.4 | Apache 2.0, [upstream](https://github.com/licheedev/Android-SerialPort-API) |
| AclasDriverSdk.jar / libAclasArmPos.so | 随 App 的供应商构件 / bundled vendor artifacts | 供应商授权；本仓库无独立许可文本 / vendor terms, no separate license text supplied |
| desugar_jdk_libs | 1.1.5 | 保留构件的原始版权及许可 / retain upstream notices |
| JUnit / AndroidX Test / Espresso | 4.13.2 / 1.1.5 / 3.5.1 | EPL 1.0 / Apache 2.0，仅测试 / tests only |
| Gradle Wrapper / Android Gradle Plugin | 7.5 / 7.4.2 | Apache 2.0，仅构建 / build tooling |

表格列出构建声明，不代替解析后的依赖树。运行 `:app:dependencies --configuration releaseRuntimeClasspath` 与 `:huoyanSampleClient:dependencies --configuration releaseRuntimeClasspath` 核对实际运行库；独立 JAR 的宿主也需要这些运行库。

UVCAndroid 的 libuvc、libusb、libjpeg-turbo、RapidJSON 分别保留 BSD、LGPL 2.1、IJG / BSD / zlib 和 MIT 等许可，见 [原文汇总](docs/licenses/THIRD_PARTY_LICENSES.txt)及 [UVCAndroid 1.0.6 源码](https://github.com/shiyinghan/UVCAndroid/tree/1.0.6/libuvccamera/src/main/jni)。This software is based in part on the work of the Independent JPEG Group.

App 对 UVCAndroid `USBMonitor` 的四处 USB 设备枚举作字节码转发，以避免后台枚举异常；未修改其原生库。共享 UI、相机和称重组件参考[火眼收菜开源 App](https://github.com/huoyan-ai-opensource/huoyan-opensource-receipt-android)，物料通信源码来源由 [SOURCE_ORIGINS.md](huoyanSampleClient/SOURCE_ORIGINS.md)记录。原始版权头与协议说明应随源码保留。

字体位于 `app/src/main/res/font/`。字体二进制内部名称及版权沿用原文件，使用 SIL Open Font License 1.1，见 [OFL 原文](docs/licenses/OFL.txt)；字体许可未改为 Apache。复制的许可原文来自同样使用这些组件的收菜工程，具体构件仍以本仓库实际依赖和供应商授权为准。

Aclas 驱动是供应商组件，不包含识别引擎。再分发其 JAR 与两种 ABI 的 native 库前，维护者须确认相应授权。本仓库的开源名称及业务源码许可不会替代该授权。
