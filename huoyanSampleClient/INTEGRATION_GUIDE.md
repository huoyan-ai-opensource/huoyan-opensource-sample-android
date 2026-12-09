# 火眼留样客户端接入指南

适用：客户端 JAR 2.0.2；配套完整 App 为火眼留样客户端v2.0.0（versionCode 1）。

[English](INTEGRATION_GUIDE.en.md) · [可编译 Java 示例](samples/SampleClientExample.java)

## 1. 交付与职责

| 项目 | 内容 |
| --- | --- |
| 通信 JAR | `huoyan-sample-client-2.0.2.jar`，同时含物料与人脸接口 |
| 交付 ZIP | JAR、运行库及摘要清单、双语 Markdown、`docs/` 中英文 Word、示例、混淆规则、许可 |
| 中文 Word | `huoyan-sample-client-2.0.2-integration-guide.zh-CN.docx` |
| English Word | `huoyan-sample-client-2.0.2-integration-guide.en.docx` |
| 推荐 facade | `cc.huoyan.sample.sdk.client.HuoyanSampleClient` |
| 兼容物料 API | `cc.huoyan.sdk.client.HuoyanSdkClient` 及原有模型 |
| 外部 SDK | 另行安装的 `cc.huoyan`；管理授权、模型、引擎和共享样本 |
| 宿主 | Android API 24+ / Java 11；本机 AIDL 要求 API 27+ |

App、JAR 与 SDK 版本独立。JAR 不提供相机 UI、电子秤、标签打印、业务数据库、重量门禁或人工确认；这些由宿主实现。先向[火眼](https://www.huoyan.cc)确认设备、芯片、宿主包名、授权和模型，再接入真实识别。

Word 由 `scripts/build-integration-guides.py` 从本指南及英文指南生成，源码交付位置为 `app/src/main/libs/`。客户端 ZIP 的 `docs/` 与 GitHub Release Assets 复制同名、同字节文档；`META-INF/source.json` 记录对应 Markdown 的 SHA-256。修改指南后先重新生成和审阅 Word，再运行 `clientDistribution`。发布脚本校验正文、版本、源摘要及三处内容一致性；Word 不另外转换或重命名。

标准发布包含签名 APK、客户端 ZIP、独立 JAR、两份 Word 和 `SHA256SUMS`。APK 文件名使用 App 版本，客户端附件使用 JAR 版本。摘要清单记录前五项附件。完整流程见[发布说明](../docs/releasing.md)。

## 2. 宿主配置

将唯一客户端 JAR 放入 `app/libs/`，不要同时引入旧识物或收菜通信 JAR。普通 JAR 没有运行时依赖元数据；选用下列 Gradle 依赖，或完整采用发行 ZIP 的 `libs/`，不能重复引入两套。

```groovy
android {
    compileSdk 33
    defaultConfig { minSdk 24 }
    compileOptions {
        sourceCompatibility JavaVersion.VERSION_11
        targetCompatibility JavaVersion.VERSION_11
        coreLibraryDesugaringEnabled true
    }
}
dependencies {
    implementation files('libs/huoyan-sample-client-2.0.2.jar')
    implementation 'com.google.code.gson:gson:2.11.0'
    implementation 'org.java-websocket:Java-WebSocket:1.5.2'
    implementation 'com.alibaba:fastjson:1.2.47'
    implementation 'com.squareup.okhttp3:okhttp:4.10.0'
    implementation 'org.jetbrains.kotlin:kotlin-stdlib-jdk8:1.8.20'
    coreLibraryDesugaring 'com.android.tools:desugar_jdk_libs:1.1.5'
}
```

Java-WebSocket、OkHttp 和 Kotlin 的传递依赖由 Gradle 解析。采用 ZIP 内 JAR 时连同所需运行库和许可一起保留；Android API 由宿主 Android SDK 提供。客户端不需要 App 的 Aclas、UVC 或打印组件。

Manifest 由宿主配置，JAR 不自动合并：

```xml
<uses-permission android:name="android.permission.INTERNET" />
<queries><package android:name="cc.huoyan" /></queries>
<application android:usesCleartextTraffic="true" />
```

以上 application 片段应合入现有节点。使用 `ws://` 或 SDK 返回的 HTTP 图片时，宿主网络安全配置须允许实际目标。相机权限由宿主自己的采集功能声明和申请。

启用 R8 / ProGuard 时应用随包 `consumer-rules.pro` 与 JAR 内 `META-INF/proguard` 规则。使用兼容物料 API 的宿主同时保留其公开接口和模型，例如：

```proguard
-keep class cc.huoyan.sample.sdk.client.** { *; }
-keep class cc.huoyan.sdk.client.** { *; }
-keep class cc.huoyan.app.aidl.** { *; }
```

## 3. 连接、线程与关闭

推荐 facade 的配置类是 `cc.huoyan.sample.sdk.client.SdkConfig`，不要与兼容物料包的同名类混淆。

| 配置 | 适用 |
| --- | --- |
| `SdkConfig.aidl()` / `localAidl()` | 同机 API 27+；传 Application Context |
| `SdkConfig.localWs()` | 已启动的本机服务，默认 `ws://127.0.0.1:18086/ws` |
| `SdkConfig.lan(ip)` | 局域网 IPv4，同端口和路径 |
| `SdkConfig.websocket(url)` | 显式 WS 地址，含主机与端口，无用户信息、查询参数或 fragment |

物料、人脸和公共授权指向同一台 SDK。AIDL 物料服务为 `cc.huoyan.app.comm.SdkCommService`，人脸服务为 `cc.huoyan.face.app.comm.SdkCommService`；客户端保留原始服务描述符。不要随宿主包名改协议类型，也不在某域失败后静默换设备。

一个 `HuoyanSampleClient` 实例从创建、调用到 `close()` 都在同一个后台线程串行执行；关闭后不可复用。UI 只接收仍属于当前页面和连接的结果。

```java
ExecutorService worker = Executors.newSingleThreadExecutor();
worker.execute(() -> {
    SdkConfig config = SdkConfig.websocket("ws://127.0.0.1:18086/ws");
    try (HuoyanSampleClient client = new HuoyanSampleClient(applicationContext, config)) {
        client.connect();
        client.initialize();
        SdkSnapshot state = client.inspect();
        // 核对所需能力、授权与模型；通过后再调用识别。
    } catch (Exception failure) {
        // 展示真实错误；写入未知时不要自动重发。
    }
});
```

示例需导入 `java.util.concurrent.*` 与上述 facade 包，`applicationContext` 由宿主提供。长页面可在同一串行队列持有实例并在生命周期结束时关闭；不要在主线程等待网络或图片解码。WS-only 构造器不启动 SDK，需先启动目标服务。AIDL 也要求 SDK 已安装且可绑定。

兼容 `HuoyanSdkClient` 的 `connect()` 是异步操作，远程方法同步阻塞；先等 `isConnected()`，后台执行 `initialize()`、`getStatus()`，再读取结果对象的 `code`。它与推荐 facade 的同步 `connect()` / 异常契约不同，不能混用判断方式。

## 4. 授权与模型门禁

`connect()`、`initialize()`、`activate()` 返回成功都不等于可识别。调用 `inspect()` 取得 `SdkSnapshot.object` 和 `.face`，逐域核对：

- 状态为 `READY` 或 `OFFLINE`。
- `certificateValid` 与 `modelReady` 明确为 `true`。
- `keyLost` 不为 `true`，错误字段不表明失败。
- 物料识别检查 `recognize`，学习检查 `learn`；人脸核验检查 `detectFace` 及对应模型。

未知字段不可补成成功。仅需物料的宿主不应凭人脸未就绪推定物料已失效；各域按实际业务入口核对。发现设备或只读连接测试不会替操作者激活。

激活先调用 `queryLicenseModels(SdkDomain.OBJECT, activationCode)`，展示真实模型列表，由操作者选定 `modelCode` 后调用 `activate(...)` 一次。再读 `inspect()` 等模型就绪。领域参数保留兼容形式，公共授权不创建两套独立设备身份。断线或超时先查询状态，不能自动重复提交激活。

## 5. 菜品识别、学习与图片

分类编码 `clazz` 是 1–50 位字母或数字，按字符串保留前导零；菜名、档口和业务资料由宿主管理。JPEG 字节非空且不超过 32 MiB；检测宽高对应输入 JPEG 的真实像素。

```java
List<float[]> boxes = client.detect(frozenJpeg, width, height);
String clazz = client.recognize(frozenJpeg);
long sampleUid = client.learn(selectedClazz, croppedJpeg);
SdkLearningPage history = client.learningImages(selectedClazz, 1, 24);
```

`detect()` 返回相对于本次输入的归一化 `[x,y,w,h]`；`recognize()` 要求单件，空结果或多件由宿主处理，不能任选一件假装已确认。框属于送检图：先裁识别区域时，映射到原图前要补区域偏移与缩放。

`learn()` 由宿主裁框。保留同帧原图和检测框，裁剪时左上向下取整、右下向上取整，再夹紧到图像边界。留样 App 的 AIDL 路径发送紧凑 RGB888，WS 路径发送 JPEG。正常尺寸的相机 NV21 帧在 WS 检测和识别时直接按识别区域编码 JPEG。App 另存同帧凭证，裁剪学习图使用该次检测框。

SDK 接受的 RGB888、JPEG 和 PNG 都限制为最长边 4096 像素、总像素最多 8388608。RGB888 紧凑帧最多 24 MiB，编码图最多 32 MiB；编码图超出 32 MiB 会在送入通道前拒绝。物料客户端可通过 `SdkImage.rgb888(...)` 或 `SdkImage.encoded(...)` 在 WS 保留 RGB888、JPEG 或 PNG 的调用方格式。JPEG/PNG 的宽高都为 0 表示由 SDK 从图像中读取。留样 App 在送检前按比例缩小超过尺寸限制的相机帧。AIDL 大图使用共享内存，建区失败时最多内联 256 KiB。

逐框学习遇失败后停止，保留此前已确认的样本 UID。超时或结果未知时先查询样本，再决定是否重新提交。

`learningImages(clazz,page,size)` 页码从 1 起，size 为 1–100。保留真实 `uid`，`available=false` 仍是存在的样本；图片仅用 SDK 返回的 HTTP(S) URL，不推测 SDK 私有路径。第一页失败显示失败和重试，不伪造空态；下一页失败保留已有项并重试原页。

`forgetImage(uid)` 删除单张，`forget(clazz)` 删除整类。操作前人工确认，并固定当时的连接与客户端；确认期间切设备就使原操作失效。

## 6. 人脸身份与样本

人脸 RGB888 接口使用紧凑 HWC 字节，长度必须等于 `width × height × 3`，并满足前述图像尺寸限制。WS 还可使用编码图像方法，传入 `jpeg` 或 `png`。直接调用 AIDL 时使用 RGB888。旋转和镜像由宿主处理。

| 方法 | 结果 / 职责 |
| --- | --- |
| `detectSingleFaceBounds(rgb,w,h)` | 恰好一张有效脸，返回归一化框；无脸或多人抛异常 |
| `faceRegister(rgb,w,h,personId)` | 将调用者提供的 RGB 图注册到正整数人员 ID，返回样本 UID |
| `faceIdentify(rgb,w,h)` | `SdkFaceIdentity`，`matched=false` 是正常陌生人结果 |
| `detectSingleFaceBoundsEncoded(image,format)` / `faceIdentifyEncoded(image,format)` | WS 编码图像检测 / 识别 |
| `faceRegisterEncoded(image,format,personId)` | WS 编码小图注册，返回样本 UID |
| `faceUserSamples(personId)` | 实际 UID 与可用图片地址，旧 SDK 可能仅提供 UID |
| `faceUserCount()` | SDK 人员数量，不能代替宿主在职人员表 |
| `faceForgetByUid(uid)` / `faceForget(personId)` | 删除单样本 / 人员全部样本，须人工确认 |

App 先用完整原图确认只有一张脸，再把同帧人脸框外扩 15% 裁出学习小图。识别使用完整帧，人脸检测和识别共享同帧图像。App 通过 AIDL 发送 RGB888，通过 WS 发送 JPEG。人员 `personId` 与样本 `uid` 各自保存。

识别命中后核对宿主人员存在、在职且属于当前 SDK；共享底库中的其它应用人员不能自动成为本次留样人。按配置累计独立新帧，达到次数后让用户核对姓名和小头像；确认保存的是最终匹配完整帧，不是学习头像或按钮点击时的新画面。

## 7. 宿主留样流程

完整 App 的稳定重量与人工确认在 App 层，不在 JAR：2 秒内有效秤读数、最低 20 g、稳定至少 600 ms，再按 1–10 次配置累计同一菜品的新帧；默认 3。锁定后重量稳定变化超过 5 g、断秤或离开页面会使旧候选失效。

宿主应固定本轮原图、检测框、重量、连接及人员归属。人工改菜品才将同帧框内小图追加学习；未改不追加。保存本次原图和可选人脸凭证，旧记录缺图不能用学习图补造。独立接入可参考完整 App，但不得把 SDK 成功回执当作业务保存或物理打印已完成。

## 8. 错误、取消与验证

推荐 facade 的 `SdkException.getCode()` 保留 SDK 错误码，通信错误可能为 null；`isResultUnknown()` 表示请求可能已执行。兼容物料 API 返回 `BaseResult`：`code=0` 为该请求成功，`40009 / RESULT_UNKNOWN` 为结果未知，`40010 / NOT_EXECUTED` 为明确未执行；null 回执不能推断未写入。

页面取消或线程中断不保证撤销已发送请求。读请求可在重新核对连接后按需重试；写请求未知先查授权、样本或业务结果，不自动重放。切菜、切 SDK、页面重建或旧帧过期后，丢弃旧 UI 回执。

先运行 `:huoyanSampleClient:testDebugUnitTest`、`:huoyanSampleClient:compileExample` 和 `verifyAppSdkJar`，再用隔离库、随机回环协议桩和合成图验证宿主。最后在目标 SDK、相机、秤及打印机实测；合成帧测试不证明真实模型精度。

更多：[源码模块](README.md) · [架构](../docs/architecture.md) · [构建](../docs/build.md) · [发布](../docs/releasing.md) · [第三方声明](../THIRD_PARTY_NOTICES.md)。
