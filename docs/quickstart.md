# 第一次运行 / Quick start

## 安装和连接

1. 安装火眼留样 App，并在运行识别的设备安装配套 SDK（包名 `cc.huoyan`）。向[火眼](https://www.huoyan.cc)确认设备、芯片、包名、授权和模型。
2. 打开 SDK 完成必要的初次启动。在 App 的 SDK 连接中选择本机或局域网地址。本机 AIDL 适用于 API 27+；API 24–26 使用 WebSocket，默认 `ws://127.0.0.1:18086/ws`。
3. 在系统设置的授权入口输入实际激活码，从真实模型列表选择所需模型。等待所需能力、授权和模型均就绪；不要仅凭“连接成功”开始采集。
4. 配置物料相机、电子秤和打印机。人脸相机单独配置。先在设置中验证当前设备、方向、镜像和实时重量。

## 维护资料和学习

在档口管理新增档口；在菜品管理新增菜品并按需关联档口。菜品有稳定的分类编码，改名不改变编码。进入该菜品的学习管理，放置菜品并拍照；App 对同帧检测框逐张裁小图并学习。查看返回的真实样本 UID 和图片，换角度补充样本。某框失败时保留此前成功项，先检查样本再决定下一步。

人员管理维护厨师和留样人。人脸核验默认关闭，可手选本批留样人；开启后须先给在职人员学习人脸，之后每次新登记自动识别并人工确认。人脸和留样连续确认次数分别可设 1–10，默认 3。

## 完成一份留样

1. 打开留样登记。开启人脸核验时先确认留样人。
2. 放上待留样菜品。秤读数稳定至少 600 ms 后，App 累计新帧识别，达到设定次数后冻结图片与重量。
3. 核对菜品、档口、餐次、厨师和留样人。餐次按当前本地时间推荐；本批可手改。厨师和留样人不跨批默认带入。
4. 点击“确认留样”。确认时改成另一菜品，会将同帧框内小图追加学习到修改后的分类；未改则不追加学习。
5. 保存结束本次登记，按自动打印开关发送一次标签。之后可在记录中查看原图、放大图片或手动补打。

新留样仅接受 2 秒内的新鲜稳定秤读数，最低有效重量为 20 g。候选锁定后稳定重量变化超过 5 g 会重新识别。读数失效、断秤或离开页面后不能保存旧候选。

标签发送成功只表示数据已交给 USB ESC/POS 通道，仍需检查实际出纸。当前不包含云同步、留样到期销毁管理或通用后台业务接口。

## English workflow

Install both the sampling App and the external SDK. Select the local or LAN connection, activate an actual model, and wait for the required capabilities and authorization to be ready. Configure the cameras, scale and printer; create stations, dishes and staff; then capture learning samples for each dish.

Open sampling, confirm the operator when face verification is enabled, and place the dish on the scale. After stable weight and the configured number of matching frames, review the frozen image and form, then confirm. The App saves the record, optionally sends one label and closes that entry. Records retain the original images for review and manual reprinting.

Connection success alone does not establish model readiness. Synthetic examples and transport-level print success do not establish real recognition accuracy or physical label output.
