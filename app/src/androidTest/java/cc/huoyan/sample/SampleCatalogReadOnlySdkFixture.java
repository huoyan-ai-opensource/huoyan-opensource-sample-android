package cc.huoyan.sample;

import android.content.Context;
import android.os.Build;

import androidx.test.platform.app.InstrumentationRegistry;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import cc.huoyan.sample.data.SPManager;
import cc.huoyan.sample.sdk.SampleSdk;
import cc.huoyan.sample.sdk.SdkMonitor;
import cc.huoyan.sdk.client.HuoyanSdkClient;
import cc.huoyan.sdk.client.model.BaseResult;
import cc.huoyan.sdk.client.model.DetectResult;
import cc.huoyan.sdk.client.model.ItemClazzImagePage;
import cc.huoyan.sdk.client.model.StatusSnapshot;

import static org.junit.Assert.assertNull;

/**
 * 本地资料测试允许头图与学习页只读查询空样本，所有请求都留在进程内，不改连接偏好。
 */
final class SampleCatalogReadOnlySdkFixture implements AutoCloseable {
    final AtomicInteger imageReads = new AtomicInteger();
    private final SampleApplication app = SampleApplication.getInstance();
    private final SampleSdk previousSdk;
    private final SdkMonitor previousMonitor;
    private final AtomicReference<String> unexpected = new AtomicReference<>();

    SampleCatalogReadOnlySdkFixture(Context context) throws Exception {
        SampleFaceUiFixture.settle();
        app.devices.submit(() -> {
        }).get(10, TimeUnit.SECONDS);
        previousSdk = app.sdk;
        previousMonitor = app.sdkState;
        SampleSdk sdk = new SampleSdk(context);
        HuoyanSdkClient client = (HuoyanSdkClient) Proxy.newProxyInstance(HuoyanSdkClient.class.getClassLoader(),
                new Class<?>[]{HuoyanSdkClient.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "isConnected":
                            return true;
                        case "initialize":
                            return new BaseResult(0, "");
                        case "getStatus":
                            return new StatusSnapshot(0, "", "catalog-fixture", "", "", "catalog-fixture", false,
                                    true, "READY", true, false, "", System.currentTimeMillis(), true);
                        case "listImages":
                            imageReads.incrementAndGet();
                            return new ItemClazzImagePage(0, "", 0, (Integer) args[1], (Integer) args[2], 0,
                                    Collections.emptyList());
                        case "detect":
                            return new DetectResult(0, "", Collections.emptyList());
                        case "close":
                            return null;
                        case "toString":
                            return "本地资料管理的只读空样本客户端";
                        default:
                            unexpected.compareAndSet(null, method.getName());
                            Class<?> type = method.getReturnType();
                            if (type == boolean.class) return false;
                            if (type == int.class) return 0;
                            if (type == long.class) return 0L;
                            return null;
                    }
                });
        setField(sdk, "client", client);
        setField(sdk, "endpoint", sdk.endpoint());
        setField(sdk, "localAidl", SPManager.getInstance().getBoolean("sdk_local_aidl") && Build.VERSION.SDK_INT >= 27);
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            SdkMonitor monitor = new SdkMonitor();
            // 原页面的观察仍存在，只读列表测试不启动独立状态轮询。
            setField(monitor, "running", true);
            app.sdk = sdk;
            app.sdkState = monitor;
        });
    }

    @Override
    public void close() throws Exception {
        try {
            SampleFaceUiFixture.settle();
            app.devices.submit(() -> {
            }).get(10, TimeUnit.SECONDS);
        } finally {
            InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
                app.sdk = previousSdk;
                app.sdkState = previousMonitor;
            });
        }
        assertNull("本地资料管理不得调用 SDK 写操作或其他能力", unexpected.get());
    }

    private static void setField(Object owner, String name, Object value) {
        try {
            Field field = owner.getClass().getDeclaredField(name);
            field.setAccessible(true);
            field.set(owner, value);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError("只读菜品 SDK 夹具初始化失败", failure);
        }
    }
}
