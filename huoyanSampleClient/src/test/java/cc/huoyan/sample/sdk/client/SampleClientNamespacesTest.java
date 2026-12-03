package cc.huoyan.sample.sdk.client;

import org.junit.Test;

import static org.junit.Assert.*;

/**
 * 合并交付保留两套公开类型，并确保它们使用同一 SDK 地址。
 */
public final class SampleClientNamespacesTest {
    @Test
    public void materialAndSampleFacadesShareTheDefaultEndpointWithoutOldReceiptClasses() throws Exception {
        assertEquals(cc.huoyan.sdk.client.SdkConfig.DEFAULT_WS_ENDPOINT, SdkConfig.ENDPOINT);
        assertEquals("cc.huoyan.sample.sdk.client.HuoyanSampleClient", HuoyanSampleClient.class.getName());
        assertEquals("cc.huoyan.sdk.client.HuoyanSdkClient", cc.huoyan.sdk.client.HuoyanSdkClient.class.getName());
        assertNotEquals(cc.huoyan.sdk.client.SdkConfig.class, SdkConfig.class);
        try {
            Class.forName("cc.huoyan.receipt.sdk.client.HuoyanReceiptClient", false, getClass().getClassLoader());
            fail("留样通信 JAR 不应再依赖旧收菜客户端");
        } catch (ClassNotFoundException expected) {
            // 独立源码模块不把旧 JAR 作为依赖，两个 AIDL 包可同时交付。
        }
    }

    @Test
    public void generatedObjectAndFaceBindingsKeepDistinctJavaNames() throws Exception {
        ClassLoader loader = getClass().getClassLoader();
        Class<?> material = Class.forName("cc.huoyan.app.aidl.ISdkCommService", false, loader);
        Class<?> sample = Class.forName("cc.huoyan.sample.sdk.client.internal.aidl.object.IObjectService", false, loader);
        Class<?> face = Class.forName("cc.huoyan.sample.sdk.client.internal.aidl.face.IFaceService", false, loader);
        assertNotEquals(material, sample);
        assertNotEquals(sample, face);
    }
}
