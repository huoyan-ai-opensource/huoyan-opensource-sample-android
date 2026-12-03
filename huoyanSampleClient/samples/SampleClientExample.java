package example;

import android.content.Context;

import java.io.IOException;

import cc.huoyan.sample.sdk.client.HuoyanSampleClient;
import cc.huoyan.sample.sdk.client.SdkConfig;
import cc.huoyan.sample.sdk.client.SdkFaceIdentity;
import cc.huoyan.sample.sdk.client.SdkSnapshot;

/**
 * 宿主在同一后台串行线程创建、调用和关闭；相机、电子秤、资料与确认页面由宿主负责。
 */
public final class SampleClientExample {
    private SampleClientExample() {
    }

    /**
     * 初始化成功后仍检查模型和真实授权，不把连接成功当作可以留样。
     */
    public static HuoyanSampleClient open(Context context, boolean useAidl, String endpoint,
                                          boolean requireFace) throws Exception {
        SdkConfig config = useAidl ? SdkConfig.aidl() : SdkConfig.websocket(endpoint);
        HuoyanSampleClient client = new HuoyanSampleClient(context, config);
        try {
            if (!client.connect().objectConnected) throw new IOException("物料 SDK 未连接");
            client.initialize();
            SdkSnapshot state = client.inspect();
            if (!ready(state.object) || !state.object.recognize || !state.object.learn)
                throw new IOException("物料模型或授权未就绪，请先完成激活");
            if (requireFace && (!ready(state.face) || !state.face.detectFace))
                throw new IOException("人脸模型或授权未就绪，请先完成激活");
            return client;
        } catch (Exception failure) {
            client.close();
            throw failure;
        }
    }

    /**
     * 输入同次重量稳定后冻结的原图；分类编码须映射到宿主菜品档案并由用户确认。
     */
    public static String recognizeDish(HuoyanSampleClient client, byte[] frozenJpeg) throws Exception {
        return client.recognize(frozenJpeg);
    }

    /**
     * 只学习宿主按同帧检测框裁出的小图；超时或未知结果不能自动再次提交。
     */
    public static long learnDishCrop(HuoyanSampleClient client, String clazz, byte[] croppedJpeg) throws Exception {
        return client.learn(clazz, croppedJpeg);
    }

    /**
     * 人脸识别使用完整 RGB888 原图，并先排除无脸或多人。
     */
    public static SdkFaceIdentity identifyOperator(HuoyanSampleClient client, byte[] fullRgb,
                                                   int width, int height) throws Exception {
        client.detectSingleFaceBounds(fullRgb, width, height);
        return client.faceIdentify(fullRgb, width, height);
    }

    private static boolean ready(SdkSnapshot.Domain state) {
        return state != null && Boolean.TRUE.equals(state.modelReady)
                && Boolean.TRUE.equals(state.certificateValid) && !Boolean.TRUE.equals(state.keyLost)
                && ("READY".equals(state.state) || "OFFLINE".equals(state.state));
    }
}
