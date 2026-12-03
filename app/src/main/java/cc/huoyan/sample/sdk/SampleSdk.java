package cc.huoyan.sample.sdk;

import android.content.Context;
import android.graphics.Bitmap;

import cc.huoyan.sdk.client.*;
import cc.huoyan.sdk.client.model.*;
import cc.huoyan.sample.data.SPManager;

import java.io.IOException;

/**
 * 直接复用识物客户端 JAR；连接重试由 JAR 管理，同步接口仅后台执行。
 */
public final class SampleSdk {
    private final Context context;
    private HuoyanSdkClient client;
    private String endpoint;
    private boolean localAidl;

    public SampleSdk(Context context) {
        this.context = context.getApplicationContext();
    }

    public synchronized HuoyanSdkClient client() {
        String configured = endpoint();
        boolean aidl = SPManager.getInstance().getBoolean("sdk_local_aidl") && android.os.Build.VERSION.SDK_INT >= 27;
        if (client == null || !configured.equals(endpoint) || aidl != localAidl) {
            if (client != null) client.close();
            endpoint = configured;
            localAidl = aidl;
            client = HuoyanSdkClient.create(context, aidl ? SdkConfig.aidl() : SdkConfig.websocket(endpoint));
            client.connect();
        }
        return client;
    }

    public String connectionKey() {
        return endpoint() + "|" + SPManager.getInstance().getBoolean("sdk_local_aidl");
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
     * 已按同帧检测框裁出的 JPEG 小图，直接作为 SDK 样本保存，不重新提交整帧。
     */
    public long learn(byte[] jpeg, String clazz) throws Exception {
        return learn(jpeg, clazz, connectionKey());
    }

    public long learn(byte[] jpeg, String clazz, String expectedConnection) throws Exception {
        if (!connectionKey().equals(expectedConnection))
            throw new IOException("SDK 连接已变化，请重新拍照");
        String target = endpoint();
        HuoyanSdkClient sdk = model();
        if (!connectionKey().equals(expectedConnection))
            throw new IOException("SDK 连接已变化，请重新拍照");
        LearnResult result = sdk.learn(SdkImage.encoded(jpeg, 0, 0, SdkImage.FORMAT_JPEG), clazz);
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
        DetectResult result = model().detect(bitmap);
        java.util.List<float[]> boxes = new java.util.ArrayList<>();
        if (result == null || result.getCode() != 0)
            throw new IOException(result == null ? "检测结果未确认，请重拍" : result.getReason());
        if (result.getBoxes() == null) return boxes;
        float iw = Math.max(1, bitmap.getWidth());
        float ih = Math.max(1, bitmap.getHeight());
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
        RecognizeResult result = model().recognize(bitmap);
        if (result == null || result.getCode() != 0)
            throw new IOException(result == null ? "识别未收到回执" : result.getReason());
        return result;
    }

    public String[] recognize(Bitmap bitmap) throws Exception {
        HuoyanSdkClient sdk = model();
        RecognizeResult result = sdk.recognize(bitmap);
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
}

