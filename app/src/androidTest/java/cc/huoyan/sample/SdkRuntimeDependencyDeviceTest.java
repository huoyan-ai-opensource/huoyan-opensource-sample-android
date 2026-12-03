package cc.huoyan.sample;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.alibaba.fastjson.JSONObject;

import okhttp3.OkHttpClient;

import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.*;

/**
 * 验证识物普通 JAR 所需运行库实际进入宿主 APK，不连接网络或改动设备授权。
 */
@RunWith(AndroidJUnit4.class)
public final class SdkRuntimeDependencyDeviceTest {
    @Test
    public void aclasNativeDriverLoadsAndEnumeratesWithoutOpeningPorts() throws Exception {
        // 必须真实加载 JNI；仅有厂商 JAR 无法发现 APK 遗漏 .so 的问题。
        System.loadLibrary("AclasArmPos");
        try (cc.huoyan.sample.device.scale.ReceiptScale scale = new cc.huoyan.sample.device.scale.ReceiptScale(
                androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getTargetContext())) {
            java.util.List<String> paths = scale.aclasPaths();
            assertNotNull(paths);
            android.util.Log.i("SampleDriverTest", "顶尖驱动加载成功，可用串口：" + paths);
        }
    }

    @Test
    public void protocolAndDownloadDependenciesArePackaged() throws Exception {
        assertEquals(0, JSONObject.parseObject("{\"code\":0}").getIntValue("code"));
        assertNotNull(new OkHttpClient.Builder().build().dispatcher());
        assertNotNull(Class.forName("kotlin.jvm.internal.Intrinsics"));
        assertNotNull(Class.forName("okio.Buffer"));
        assertNotNull(Class.forName("org.java_websocket.client.WebSocketClient"));
    }
}
