package cc.huoyan.sample.sdk;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Rect;

import cc.huoyan.sdk.client.*;
import cc.huoyan.sdk.client.model.*;
import cc.huoyan.sample.data.SPManager;
import cc.huoyan.sample.device.camera.CameraFrame;
import cc.huoyan.sample.device.camera.MaterialRgbFrame;

import java.io.IOException;

/**
 * 直接复用识物客户端 JAR；连接重试由 JAR 管理，同步接口仅后台执行。
 */
public final class SampleSdk {
    private final Context context;
    private HuoyanSdkClient client;
    private String endpoint;
    private String selectedConnection;
    private boolean selectedAidl;
    private HuoyanSdkClient checkedClient;
    private final android.content.SharedPreferences.OnSharedPreferenceChangeListener configurationListener = (prefs, key) -> {
        if ("sdk_url".equals(key) || "sdk_local_aidl".equals(key)) startPersistentConnection();
    };

    public SampleSdk(Context context) {
        this.context = context.getApplicationContext();
        this.context.getSharedPreferences("sample_devices", Context.MODE_PRIVATE)
                .registerOnSharedPreferenceChangeListener(configurationListener);
    }

    public synchronized HuoyanSdkClient client() {
        java.util.Map<String, ?> values = context.getSharedPreferences("sample_devices", Context.MODE_PRIVATE).getAll();
        Object saved = values.get("sdk_url");
        String configured = saved == null ? SdkConfig.DEFAULT_WS_ENDPOINT : String.valueOf(saved);
        boolean local = Boolean.TRUE.equals(values.get("sdk_local_aidl"));
        String key = configured + "|" + local;
        boolean aidl = local && android.os.Build.VERSION.SDK_INT >= 27;
        if (client == null || !key.equals(selectedConnection)) {
            if (client != null) client.close();
            client = null;
            endpoint = configured;
            selectedConnection = key;
            selectedAidl = aidl;
            client = HuoyanSdkClient.create(context, aidl ? SdkConfig.aidl() : SdkConfig.websocket(endpoint));
            client.connect();
        }
        return client;
    }

    private synchronized boolean usesAidl(HuoyanSdkClient sdk) throws IOException {
        if (!isCurrent(sdk)) throw new IOException("SDK 连接已变化，请重新拍照");
        return selectedAidl;
    }

    /**
     * 应用启动和配置切换即连接，后台核验状态并上报宿主应用资料。
     */
    public void startPersistentConnection() {
        HuoyanSdkClient selected;
        try {
            synchronized (this) {
                selected = client();
                selected.connect();
                if (checkedClient == selected) return;
                checkedClient = selected;
                selected.startClientAppInfoReporting();
            }
        } catch (RuntimeException failure) {
            android.util.Log.d("SampleSdk", "SDK 启动连接未完成", failure);
            return;
        }
        cc.huoyan.sample.SampleApplication.getInstance().devices.execute(() -> {
            long until = android.os.SystemClock.elapsedRealtime() + 6000;
            try {
                while (isCurrent(selected) && !selected.isConnected()
                        && android.os.SystemClock.elapsedRealtime() < until) Thread.sleep(100);
                if (!isCurrent(selected) || !selected.isConnected()) return;
                selected.getCapabilities();
                if (isCurrent(selected)) selected.getStatus();
            } catch (InterruptedException failure) {
                Thread.currentThread().interrupt();
            } catch (RuntimeException failure) {
                android.util.Log.d("SampleSdk", "SDK 启动只读核验未完成", failure);
            }
        });
    }

    /**
     * 旧连接的启动任务不再读取新配置或发布状态。
     */
    private synchronized boolean isCurrent(HuoyanSdkClient selected) {
        return selected == client && connectionKey().equals(selectedConnection);
    }

    public String connectionKey() {
        java.util.Map<String, ?> values = context.getSharedPreferences("sample_devices", Context.MODE_PRIVATE).getAll();
        Object saved = values.get("sdk_url");
        String endpoint = saved == null ? SdkConfig.DEFAULT_WS_ENDPOINT : String.valueOf(saved);
        return endpoint + "|" + Boolean.TRUE.equals(values.get("sdk_local_aidl"));
    }

    public String endpoint() {
        return SPManager.getInstance().getString("sdk_url", SdkConfig.DEFAULT_WS_ENDPOINT);
    }

    public HuoyanSdkClient model() throws Exception {
        HuoyanSdkClient sdk = ready();
        StatusSnapshot status = sdk.getStatus();
        SdkState state = new SdkState(status, "", sdk.isConnected());
        if (!state.ready()) throw new IOException(state.title() + "，请在 SDK 连接页检查激活和模型");
        if (status != null && Boolean.TRUE.equals(status.getBusy()))
            throw new IOException("识别服务忙碌，请稍后再试");
        return sdk;
    }

    /**
     * 已保存的同帧小图在 WS 原样提交；AIDL 解码一次后以 RGB888 学习。
     */
    public long learn(byte[] jpeg, String clazz) throws Exception {
        return learn(jpeg, clazz, connectionKey());
    }

    public long learn(byte[] jpeg, String clazz, String expectedConnection) throws Exception {
        if (jpeg == null || jpeg.length == 0 || jpeg.length > SdkImage.MAX_TRANSPORT_BYTES)
            throw new IOException(context.getString(cc.huoyan.sample.R.string.sample_core_message_126));
        HuoyanSdkClient sdk = model();
        if (!usesAidl(sdk))
            return learn(sdk, SdkImage.encoded(jpeg, 0, 0, SdkImage.FORMAT_JPEG), clazz, expectedConnection);
        android.graphics.BitmapFactory.Options info = new android.graphics.BitmapFactory.Options();
        info.inJustDecodeBounds = true;
        android.graphics.BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, info);
        if (info.outWidth <= 0 || info.outHeight <= 0 || !SdkImage.isEncodedSizeAllowed(info.outWidth, info.outHeight))
            throw new IOException("学习图像尺寸无效或超过传输限制");
        Bitmap bitmap = android.graphics.BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length);
        if (bitmap == null)
            throw new IOException(context.getString(cc.huoyan.sample.R.string.sample_core_message_126));
        try {
            return learn(sdk, image(sdk, bitmap), clazz, expectedConnection);
        } finally {
            bitmap.recycle();
        }
    }

    /**
     * 同帧裁图直接提取 RGB888；调用方继续拥有位图，写入未知时不自动重发。
     */
    public long learn(Bitmap bitmap, String clazz, String expectedConnection) throws Exception {
        HuoyanSdkClient sdk = model();
        return learn(sdk, image(sdk, bitmap), clazz, expectedConnection);
    }

    /**
     * 原尺寸相机小图直接传 RGB888，保留学习连接快照与未知写入边界。
     */
    public long learnRgb(byte[] rgb, int width, int height, String clazz, String expectedConnection) throws Exception {
        HuoyanSdkClient sdk = model();
        return learn(sdk, image(sdk, rgb, width, height), clazz, expectedConnection);
    }

    private long learn(HuoyanSdkClient sdk, SdkImage image, String clazz, String expectedConnection) throws Exception {
        if (!connectionKey().equals(expectedConnection))
            throw new IOException("SDK 连接已变化，请重新拍照");
        String target = endpoint();
        if (!isCurrent(sdk) || !connectionKey().equals(expectedConnection))
            throw new IOException("SDK 连接已变化，请重新拍照");
        LearnResult result = sdk.learn(image, clazz);
        if (result == null || result.getCode() != 0)
            throw new IOException(result == null ? "学习结果未知，请查看样本后再操作" : result.getReason());
        if (result.getUid() <= 0) throw new IOException("未检测到菜品，请调整摆放后重拍");
        // UID 与本次固定连接一起保存，后续换地址不会把样本数混到其他设备。
        cc.huoyan.sample.SampleApplication.getInstance().store.rememberLearned(target, clazz, result.getUid());
        return result.getUid();
    }

    /**
     * 等待异步通道建立，不在主线程调用，也不自动重放写请求。
     */
    public HuoyanSdkClient ready() throws Exception {
        HuoyanSdkClient sdk = client();
        long until = android.os.SystemClock.elapsedRealtime() + 6000;
        while (!sdk.isConnected() && android.os.SystemClock.elapsedRealtime() < until)
            Thread.sleep(100);
        if (!sdk.isConnected()) throw new IOException("未连接识物 SDK，请检查安装与连接地址");
        BaseResult init = sdk.initialize();
        if (init == null || init.getCode() != 0)
            throw new IOException(init == null ? "SDK 初始化未收到回执" : init.getReason());
        return sdk;
    }

    public StatusSnapshot status() throws Exception {
        StatusSnapshot status = ready().getStatus();
        if (status == null || status.getCode() != 0)
            throw new IOException(status == null ? "SDK 状态未收到回执" : status.getReason());
        return status;
    }


    /**
     * 预览检测：返回归一化框（x, y, w, h），与 LearningBoundsView 约定一致。
     */
    public java.util.List<float[]> detect(android.graphics.Bitmap bitmap) throws Exception {
        HuoyanSdkClient sdk = model();
        DetectResult result = sdk.detect(image(sdk, bitmap));
        return detectionBoxes(result, bitmap.getWidth(), bitmap.getHeight());
    }

    /**
     * 相机裁图在 AIDL 使用 RGB888，WS 选用 JPEG。
     */
    public java.util.List<float[]> detectRgb(byte[] rgb, int width, int height) throws Exception {
        HuoyanSdkClient sdk = model();
        return detectionBoxes(sdk.detect(image(sdk, rgb, width, height)), width, height);
    }

    /**
     * WS 从 NV21 按识别区直接编码；过大帧先缩到 SDK 限制内。
     */
    public MaterialInput material(CameraFrame frame) throws Exception {
        HuoyanSdkClient sdk = model();
        int width = frame.getWidth(), height = frame.getHeight();
        if (!usesAidl(sdk) && (width & 1) == 0 && (height & 1) == 0
                && width > 0 && height > 0 && SdkImage.isEncodedSizeAllowed(width, height)) {
            Rect area = MaterialRgbFrame.recognitionArea(width, height);
            // NV21 的色度按 2×2 采样。以编码器实用的偶数区域映射检测回执。
            Rect crop = new Rect(area.left & ~1, area.top & ~1,
                    (area.right + 1) & ~1, (area.bottom + 1) & ~1);
            SdkImage jpeg = SdkImage.encoded(SampleImageEncoding.cameraJpeg(frame, crop),
                    crop.width(), crop.height(), SdkImage.FORMAT_JPEG);
            return new MaterialInput(sdk, frame, null, jpeg, crop, width, height);
        }
        MaterialRgbFrame full = MaterialRgbFrame.fromCamera(frame);
        Rect crop = full.recognitionArea();
        MaterialRgbFrame area = full.crop(crop);
        return new MaterialInput(sdk, frame, full, image(sdk, area.pixels, area.width, area.height),
                crop, full.width, full.height);
    }

    public final class MaterialInput {
        private final HuoyanSdkClient sdk;
        private final CameraFrame frame;
        private final MaterialRgbFrame preparedRgb;
        private final SdkImage payload;
        public final Rect crop;
        public final int width;
        public final int height;

        private MaterialInput(HuoyanSdkClient sdk, CameraFrame frame, MaterialRgbFrame rgb,
                              SdkImage payload, Rect crop, int width, int height) {
            this.sdk = sdk;
            this.frame = frame;
            this.preparedRgb = rgb;
            this.payload = payload;
            this.crop = crop;
            this.width = width;
            this.height = height;
        }

        public java.util.List<float[]> detect() throws IOException {
            if (!isCurrent(sdk)) throw new IOException("SDK 连接已变化，请重新拍照");
            return detectionBoxes(sdk.detect(payload), crop.width(), crop.height());
        }

        public RecognizeResult recognize() throws IOException {
            if (!isCurrent(sdk)) throw new IOException("SDK 连接已变化，请重新拍照");
            return requireRecognized(sdk.recognize(payload));
        }

        public MaterialRgbFrame fullRgb() {
            return preparedRgb != null ? preparedRgb : MaterialRgbFrame.fromCamera(frame);
        }
    }

    private java.util.List<float[]> detectionBoxes(DetectResult result, int width, int height) throws IOException {
        java.util.List<float[]> boxes = new java.util.ArrayList<>();
        if (result == null || result.getCode() != 0)
            throw new IOException(result == null ? "检测结果未确认，请重拍" : result.getReason());
        if (result.getBoxes() == null) return boxes;
        float iw = Math.max(1, width);
        float ih = Math.max(1, height);
        for (DetectBox box : result.getBoxes()) {
            // SDK 返回像素坐标，绘制层用归一化比例
            boxes.add(new float[]{box.getX() / iw, box.getY() / ih, box.getW() / iw, box.getH() / ih});
        }
        return boxes;
    }

    /**
     * 已学习样本分页。
     */
    public ItemClazzImagePage listImages(String clazz, int page, int size) throws Exception {
        ItemClazzImagePage result = model().listImages(clazz, page, size);
        if (result == null || result.getCode() != 0)
            throw new IOException(result == null ? "样本列表未收到回执" : result.getReason());
        return result;
    }

    /**
     * 遗忘某个分类下的全部样本。
     */
    public void forgetClass(String clazz) throws Exception {
        BaseResult result = model().forgetClass(clazz);
        if (result == null || result.getCode() != 0)
            throw new IOException(result == null ? "遗忘未收到回执" : result.getReason());
    }

    /**
     * 删除单张学习样本。
     */
    public void forgetSample(long uid) throws Exception {
        BaseResult result = model().forgetSample(uid);
        if (result == null || result.getCode() != 0)
            throw new IOException(result == null ? "删除未收到回执" : result.getReason());
    }

    /**
     * 原始识别回执：留样需要判断识别到几张菜品，不能在这里直接抛多品错误。
     */
    public RecognizeResult recognizeItems(Bitmap bitmap) throws Exception {
        HuoyanSdkClient sdk = model();
        return requireRecognized(sdk.recognize(image(sdk, bitmap)));
    }

    /**
     * 原尺寸 RGB888 单次识别；仍返回全部物料框供原业务判定。
     */
    public RecognizeResult recognizeItemsRgb(byte[] rgb, int width, int height) throws Exception {
        HuoyanSdkClient sdk = model();
        return requireRecognized(sdk.recognize(image(sdk, rgb, width, height)));
    }

    private static RecognizeResult requireRecognized(RecognizeResult result) throws IOException {
        if (result == null || result.getCode() != 0)
            throw new IOException(result == null ? "识别未收到回执" : result.getReason());
        return result;
    }

    public String[] recognize(Bitmap bitmap) throws Exception {
        HuoyanSdkClient sdk = model();
        RecognizeResult result = sdk.recognize(image(sdk, bitmap));
        if (result == null || result.getCode() != 0)
            throw new IOException(result == null ? "识别未收到回执" : result.getReason());
        if (result.getItems().size() != 1)
            throw new IOException("请只放置一道菜品，也可手工填写菜品名称");
        String clazz = result.getItems().get(0).getClazz();
        if (clazz == null || clazz.trim().isEmpty()) throw new IOException("未识别到已学习菜品");
        String name = cc.huoyan.sample.SampleApplication.getInstance().store.dishName(clazz);
        if (name != null) return new String[]{clazz, name};
        // SDK 分类编码与商品 PLU 对应，不能把分类编码直接当商品 ID 查询。
        GoodsQueryResult goods = sdk.queryGoods(null, null, clazz, -1, 1, 10, null, null);
        if (goods == null || goods.getCode() != 0)
            throw new IOException("识别编码 " + clazz + "，菜名读取失败，请手工确认");
        for (Goods g : goods.getRecords())
            if (clazz.equals(g.getPlu())) {
                if (name != null) throw new IOException("分类编码对应多个菜品，请手工确认");
                name = g.getName();
            }
        if (name == null) throw new IOException("识别编码 " + clazz + " 尚无对应菜名，请手工确认");
        return new String[]{clazz, name};
    }

    private SdkImage image(HuoyanSdkClient sdk, Bitmap bitmap) throws IOException {
        if (!SdkImage.isEncodedSizeAllowed(bitmap.getWidth(), bitmap.getHeight()))
            throw new IOException("SDK 图像尺寸超过传输限制");
        return usesAidl(sdk) ? SdkImage.rgb888(bitmap) : SdkImage.jpeg(bitmap);
    }

    private SdkImage image(HuoyanSdkClient sdk, byte[] rgb, int width, int height) throws IOException {
        if (!SdkImage.isEncodedSizeAllowed(width, height))
            throw new IOException("SDK 图像尺寸超过传输限制");
        return usesAidl(sdk) ? SdkImage.rgb888(rgb, width, height) : SampleImageEncoding.jpeg(rgb, width, height);
    }
}

