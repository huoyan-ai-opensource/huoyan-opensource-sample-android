package cc.huoyan.sample;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.test.platform.app.InstrumentationRegistry;

import java.io.IOException;
import java.lang.reflect.Field;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import cc.huoyan.sample.common.LocalePreference;
import cc.huoyan.sample.data.SampleStore;
import cc.huoyan.sample.device.camera.CameraController;
import cc.huoyan.sample.sdk.SdkMonitor;

import static org.junit.Assert.assertTrue;

/**
 * 人脸页面测试共用隔离数据和无 SDK 回执的回环端口，结束后恢复原资料和设备偏好。
 */
final class SampleFaceUiFixture implements AutoCloseable {
    final Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
    final SharedPreferences preferences = context.getSharedPreferences("sample_devices", Context.MODE_PRIVATE);
    final SampleStore store;
    final SdkConnectionGuard sdkGuard;
    private final SharedPreferences languagePreferences = context.getSharedPreferences("sample_language", Context.MODE_PRIVATE);
    private final Map<String, ?> savedPreferences = new HashMap<>(preferences.getAll());
    private final Map<String, ?> savedLanguage = new HashMap<>(languagePreferences.getAll());
    private final String database = "sample-face-ui-test-" + UUID.randomUUID() + ".db";
    private SampleStore originalStore;
    private SdkMonitor originalMonitor;

    SampleFaceUiFixture() throws Exception {
        settle();
        LocalePreference.set(context, "zh");
        sdkGuard = new SdkConnectionGuard();
        assertTrue(preferences.edit().remove("sample_face_enabled").remove("sample_face_revision")
                .putInt("face_recognition_confirmations", 3).putInt("sample_recognition_confirmations", 3)
                .putString("sdk_url", sdkGuard.endpoint()).putBoolean("sdk_local_aidl", false)
                .putString("chef", "").putString("operator", "").commit());
        store = new SampleStore(context, database);
        store.getWritableDatabase();
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            SampleApplication app = SampleApplication.getInstance();
            originalStore = app.store;
            originalMonitor = app.sdkState;
            app.store = store;
            // 页面原有状态观察会启动轮询；此处只验证本地身份交互，不伪造 SDK 就绪。
            SdkMonitor isolatedMonitor = new SdkMonitor();
            try {
                Field running = SdkMonitor.class.getDeclaredField("running");
                running.setAccessible(true);
                running.setBoolean(isolatedMonitor, true);
            } catch (ReflectiveOperationException failure) {
                throw new AssertionError(failure);
            }
            app.sdkState = isolatedMonitor;
        });
    }

    /**
     * 登记页不连接真实电子秤，也不采集实际相机画面。
     */
    void blockEntryHardware() {
        assertTrue(preferences.edit().putString("scale_transport", "关闭")
                .putString("material_camera_type", CameraController.CAMERA2)
                .putString("material_camera_id", "qa-no-camera-" + UUID.randomUUID()).commit());
    }

    static void settle() throws Exception {
        // 第一轮排空主线程事件，第二轮等待事件新提交的数据库任务及其 UI 回调。
        for (int pass = 0; pass < 2; pass++) {
            SampleApplication.getInstance().worker.submit(() -> {
            }).get(10, TimeUnit.SECONDS);
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        }
    }

    @Override
    public void close() throws Exception {
        try {
            settle();
        } finally {
            InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
                SampleApplication app = SampleApplication.getInstance();
                app.store = originalStore;
                app.sdkState = originalMonitor;
                Object originalType = savedPreferences.get("camera_source");
                CameraController.getInstance().selectType(CameraController.CAMERA2.equals(originalType)
                        ? CameraController.CAMERA2 : CameraController.UVC);
            });
            store.close();
            context.deleteDatabase(database);
            restore(preferences, savedPreferences);
            restore(languagePreferences, savedLanguage);
            LocalePreference.set(context, LocalePreference.get(context));
            // 恢复资源语言后再还原偏好，首次未设置语言的设备不应被测试写入默认项。
            restore(languagePreferences, savedLanguage);
            sdkGuard.close();
        }
    }

    private static void restore(SharedPreferences preferences, Map<String, ?> snapshot) {
        SharedPreferences.Editor editor = preferences.edit().clear();
        for (Map.Entry<String, ?> entry : snapshot.entrySet()) {
            String key = entry.getKey();
            Object value = entry.getValue();
            if (value instanceof String) editor.putString(key, (String) value);
            else if (value instanceof Boolean) editor.putBoolean(key, (Boolean) value);
            else if (value instanceof Integer) editor.putInt(key, (Integer) value);
            else if (value instanceof Long) editor.putLong(key, (Long) value);
            else if (value instanceof Float) editor.putFloat(key, (Float) value);
            else if (value instanceof Set) {
                Set<String> copy = new HashSet<>();
                for (Object item : (Set<?>) value) copy.add((String) item);
                editor.putStringSet(key, copy);
            } else throw new AssertionError("不支持恢复的配置类型：" + key);
        }
        assertTrue("测试后必须还原原设备偏好", editor.commit());
    }

    /**
     * 误触发的连接只到本机测试端口，不接收图片、不提供协议成功回执。
     */
    static final class SdkConnectionGuard implements AutoCloseable {
        private final ServerSocket server;
        private final AtomicInteger connections = new AtomicInteger();
        private final Thread listener;

        SdkConnectionGuard() throws IOException {
            server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
            listener = new Thread(() -> {
                while (!server.isClosed()) {
                    try (Socket ignored = server.accept()) {
                        connections.incrementAndGet();
                    } catch (SocketException closed) {
                        if (!server.isClosed()) connections.incrementAndGet();
                        return;
                    } catch (IOException failure) {
                        connections.incrementAndGet();
                        return;
                    }
                }
            }, "sample-ui-sdk-guard");
            listener.start();
        }

        String endpoint() {
            return "ws://127.0.0.1:" + server.getLocalPort() + "/sdk";
        }

        int connections() {
            return connections.get();
        }

        @Override
        public void close() throws Exception {
            server.close();
            listener.join(1000);
        }
    }
}
