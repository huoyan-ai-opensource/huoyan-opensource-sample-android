# 代码结构与数据边界

```text
app/                         Android 页面、业务状态与设备接入
  data/                      SQLite、偏好、图片及私有人脸凭证
  domain/                    稳定重量/连续确认、人员会话、餐次与记录
  sdk/                       当前连接、授权模型状态、物料/人脸适配
  ui/                        XML 页面、RecyclerView 列表与图片加载
  device/                    相机、电子秤、USB ESC/POS
huoyanSampleClient/          可独立导出的纯通信 JAR 与示例
docs/                       构建、接入、测试、发布及公开截图
```

## 调用关系

```mermaid
flowchart LR
    UI[留样 App / 自有 Android App] --> JAR[huoyan-sample-client]
    JAR -->|同机 AIDL / 局域网 WS| SDK[外部 SDK cc.huoyan]
    UI --> DB[(本机业务库与照片)]
    UI --> DEV[相机 / 电子秤 / 打印机]
    SDK --> ENGINE[识别引擎与模型]
```

App 不将模型或原生识别引擎装入自己的进程。JAR 不依赖页面、相机、电子秤、打印机或业务库。物料公开接口保留 `cc.huoyan.sdk.client`；单线程业务 facade 位于 `cc.huoyan.sample.sdk.client`。两者合并于一个通信 JAR，具体线程与结果契约见[接入指南](../huoyanSampleClient/INTEGRATION_GUIDE.md)。

## 页面与状态

`HomeActivity` 展示当前 SDK 状态与入口；`MainActivity` 负责一份留样；`CatalogActivity` 管理菜品、档口和人员；`LearningActivity` 管理菜品样本；`FaceActivity` 采集人脸；`RecordsActivity` 与 `LabelActivity` 查看记录和图片；设备与维护页面负责相机、秤、打印、授权和语言设置。

耗时通信、图片解码、裁图和磁盘操作在后台执行。页面、所选 SDK、菜品或采集代次改变后丢弃旧回调。学习、遗忘、激活、打印等写入结果未知时不自动重发。

## 留样与图片

`SampleRecognitionCycle` 使用 BigDecimal kg：新鲜稳定重量保持 600 ms 后，只累计独立的新帧；相同菜品达到配置次数才锁定原图与重量。候选锁定后发生稳定重量变化、断秤或生命周期中断，候选失效。用户改菜只学习同帧检测框小图；原大图继续作为本次记录图。

菜品学习先从相机 RGB888 帧裁出识别区域，再按同帧检测框裁出 RGB888 小图，逐框提交并保留真实 UID。分页图片和头像来自所选 SDK；本地学习回执计数不替代共享底库列表。删除确认固定原连接及客户端，防止切换 SDK 后操作另一底库。

人脸检测和识别使用完整 RGB888 图；学习按单脸框外扩 15% 裁出小图。身份确认固定最终匹配原帧，通过绑定人员、连接、时间、登记 owner 与摘要的私有短期令牌交给登记页，完整图片不进入 Intent / Bundle。保存前再次核对归属和摘要，详情不会用学习头像回填人脸凭证。

## 本地存储

`SampleStore` 当前数据库版本为 6。菜品和档口使用稳定 ID，菜品分类编码在改名后保持不变；历史记录保留当时名称、身份和重量快照。升级保留原行和设备偏好，历史记录缺少的图片列为空。

菜品与人脸存档位于 App 私有 `files/evidence/samples/`，路径和 SHA-256 随记录保存，读取核对摘要。临时身份凭证位于 `files/pending-face-proofs/`；它们与正式记录照片分开管理。打印尝试凭证另存，记录本身不维护“已打印 / 未打印”状态。

## 界面资源

XML 提供横屏和竖屏布局，RecyclerView 展示列表。字体、尺寸限定符、背景与圆角遵循项目统一视觉规范，`receipt_corners.xml` 为圆角尺寸唯一来源。图片展示在后台加载，缓存与在途请求按所选 SDK 隔离。默认头像不表示已成功学习或识别。
