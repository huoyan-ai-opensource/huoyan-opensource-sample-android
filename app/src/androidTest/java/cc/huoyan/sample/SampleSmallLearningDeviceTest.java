package cc.huoyan.sample;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.SystemClock;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import cc.huoyan.sample.data.SampleStore;
import cc.huoyan.sample.device.camera.CameraController;
import cc.huoyan.sample.device.camera.FaceCameraFixture;
import cc.huoyan.sample.device.camera.MaterialSampleCrop;
import cc.huoyan.sample.sdk.SampleSdk;
import cc.huoyan.sample.ui.LearningActivity;
import cc.huoyan.sdk.client.HuoyanSdkClient;
import cc.huoyan.sdk.client.SdkImage;
import cc.huoyan.sdk.client.model.BaseResult;
import cc.huoyan.sdk.client.model.DetectBox;
import cc.huoyan.sdk.client.model.DetectResult;
import cc.huoyan.sdk.client.model.ItemClazzImagePage;
import cc.huoyan.sdk.client.model.LearnResult;
import cc.huoyan.sdk.client.model.StatusSnapshot;

import static org.junit.Assert.*;

/**
 * 合成相机与客户端替身验证实际提交的小图；不使用真实模型、照片或 SDK 底库。
 */
@RunWith(AndroidJUnit4.class)
public final class SampleSmallLearningDeviceTest {
    @Test
    public void normalizedCropKeepsOnlyTheDetectedMaterialAndLeavesOriginalUsable() {
        Bitmap original = Bitmap.createBitmap(80, 60, Bitmap.Config.ARGB_8888);
        original.eraseColor(0xFFFF0000);
        for (int y = 15; y < 45; y++)
            for (int x = 20; x < 60; x++) original.setPixel(x, y, 0xFF00FF00);
        try {
            byte[] jpeg = MaterialSampleCrop.jpeg(original, new float[]{.25f, .25f, .5f, .5f});
            Bitmap sample = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length);
            try {
                assertEquals(40, sample.getWidth());
                assertEquals(30, sample.getHeight());
                int center = sample.getPixel(20, 15);
                assertTrue(((center >> 8) & 255) > 200);
                assertTrue(((center >> 16) & 255) < 30);
            } finally {
                sample.recycle();
            }
            MaterialSampleCrop.jpeg(original, new float[]{0, 0, 1, 1});
            assertFalse("全图检测框也不能释放调用者原图", original.isRecycled());
            for (float[] invalid : new float[][]{{0, 0, 0, 1}, {Float.NaN, 0, 1, 1}, {2, 2, 1, 1}}) {
                try {
                    MaterialSampleCrop.jpeg(original, invalid);
                    fail("无效框禁止学习");
                } catch (IllegalStateException expected) {
                }
            }
        } finally {
            original.recycle();
        }
    }

    @Test
    public void captureRedetectsTheSameFrameAndSubmitsEachMaterialAsJpegSmallImage() throws Exception {
        try (Fixture fixture = new Fixture(); ActivityScenario<LearningActivity> page = fixture.launch()) {
            awaitReady(page);
            fixture.detected = Arrays.asList(new DetectBox(8, 6, 16, 12, .99), new DetectBox(32, 12, 16, 24, .99));
            page.onActivity(activity -> activity.findViewById(R.id.capture).performClick());
            awaitFinished(page, fixture, 2);
            assertEquals(2, fixture.learnCalls.get());
            assertImage(fixture.submitted.get(0), 16, 12);
            assertImage(fixture.submitted.get(1), 16, 24);
            assertEquals(2, fixture.state.store.learnedCount(fixture.sdk.endpoint(), fixture.dish.clazz));
        }
    }

    @Test
    public void noMaterialDoesNotLearnAndUnknownSecondWriteStopsTheRemainingCrops() throws Exception {
        try (Fixture fixture = new Fixture(); ActivityScenario<LearningActivity> page = fixture.launch()) {
            awaitReady(page);
            fixture.detected = Collections.emptyList();
            page.onActivity(activity -> activity.findViewById(R.id.capture).performClick());
            waitForIdle(page);
            assertEquals(0, fixture.learnCalls.get());
            fixture.detected = Arrays.asList(new DetectBox(0, 0, 16, 12, .99),
                    new DetectBox(16, 0, 16, 12, .99), new DetectBox(32, 0, 16, 12, .99));
            fixture.failAt = 2;
            page.onActivity(activity -> activity.findViewById(R.id.capture).performClick());
            awaitFinished(page, fixture, 2);
            assertEquals("未知结果不能重放，后续框不能继续发送", 2, fixture.learnCalls.get());
            assertEquals(1, fixture.state.store.learnedCount(fixture.sdk.endpoint(), fixture.dish.clazz));
        }
    }

    private static void assertImage(SdkImage image, int width, int height) {
        assertEquals(SdkImage.FORMAT_JPEG, image.getFormat());
        byte[] bytes = image.getBytes();
        Bitmap decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
        try {
            assertEquals(width, decoded.getWidth());
            assertEquals(height, decoded.getHeight());
        } finally {
            decoded.recycle();
        }
    }

    private static void awaitReady(ActivityScenario<LearningActivity> page) throws Exception {
        long deadline = SystemClock.elapsedRealtime() + 10000;
        while (SystemClock.elapsedRealtime() < deadline) {
            SampleFaceUiFixture.settle();
            boolean[] ready = {false};
            page.onActivity(activity -> ready[0] = activity.findViewById(R.id.capture).isEnabled()
                    && CameraController.getInstance().isCameraOpen()
                    && activity.getSupportFragmentManager().findFragmentByTag("work") == null);
            if (ready[0]) {
                SystemClock.sleep(250);
                return;
            }
            SystemClock.sleep(50);
        }
        fail("合成学习相机未就绪");
    }

    private static void awaitFinished(ActivityScenario<LearningActivity> page, Fixture fixture, int calls) throws Exception {
        long deadline = SystemClock.elapsedRealtime() + 10000;
        while (fixture.learnCalls.get() < calls && SystemClock.elapsedRealtime() < deadline) {
            SampleFaceUiFixture.settle();
            SystemClock.sleep(50);
        }
        assertEquals(calls, fixture.learnCalls.get());
        waitForIdle(page);
    }

    private static void waitForIdle(ActivityScenario<LearningActivity> page) throws Exception {
        SampleFaceUiFixture.settle();
        long deadline = SystemClock.elapsedRealtime() + 10000;
        while (SystemClock.elapsedRealtime() < deadline) {
            boolean[] done = {false};
            page.onActivity(activity -> done[0] = activity.getSupportFragmentManager().findFragmentByTag("work") == null);
            if (done[0]) return;
            SystemClock.sleep(50);
        }
        fail("学习请求未结束");
    }

    private static final class Fixture implements AutoCloseable {
        final SampleFaceUiFixture state = new SampleFaceUiFixture();
        final SampleApplication app = SampleApplication.getInstance();
        final SampleSdk previousSdk = app.sdk;
        final SampleSdk sdk = new SampleSdk(state.context);
        final SampleStore.Entry dish = state.store.putEntry("dish", "合成小图菜品");
        final AtomicInteger learnCalls = new AtomicInteger();
        final List<SdkImage> submitted = new CopyOnWriteArrayList<>();
        final FaceCameraFixture camera;
        volatile List<DetectBox> detected = Collections.emptyList();
        volatile int failAt;

        Fixture() throws Exception {
            assertTrue(state.preferences.edit().putString("camera_source", CameraController.CAMERA2)
                    .putString("material_camera_type", CameraController.CAMERA2)
                    .putString("material_camera_id", "isolated-face-camera").putString("material_resolution", "64*48")
                    .putString(cc.huoyan.sample.data.SPManager.SP_RECOGNIZE_AREA,
                            "{\"width\":64,\"height\":48,\"points\":[{\"x\":0,\"y\":0},{\"x\":64,\"y\":0},{\"x\":64,\"y\":48},{\"x\":0,\"y\":48}]}")
                    .commit());
            HuoyanSdkClient proxy = (HuoyanSdkClient) Proxy.newProxyInstance(HuoyanSdkClient.class.getClassLoader(),
                    new Class[]{HuoyanSdkClient.class}, (object, method, args) -> {
                        switch (method.getName()) {
                            case "isConnected":
                                return true;
                            case "initialize":
                                return new BaseResult(0, "");
                            case "getStatus":
                                return new StatusSnapshot(0, "", "fixture", "", "", "fixture", false,
                                        true, "READY", true, false, "", System.currentTimeMillis(), true);
                            case "detect":
                                return new DetectResult(0, "", detected);
                            case "listImages":
                                return new ItemClazzImagePage(0, "", 0, 1, 24, 0, Collections.emptyList());
                            case "learn":
                                submitted.add((SdkImage) args[0]);
                                int current = learnCalls.incrementAndGet();
                                return new LearnResult(current == failAt ? HuoyanSdkClient.RESULT_UNKNOWN : 0,
                                        current == failAt ? "学习结果未知" : "", current == failAt ? 0 : 9000 + current);
                            case "connect":
                            case "close":
                                return null;
                            case "toString":
                                return "隔离菜品客户端";
                            default:
                                throw new AssertionError("意外 SDK 方法：" + method.getName());
                        }
                    });
            set(sdk, "client", proxy);
            set(sdk, "endpoint", sdk.endpoint());
            set(sdk, "localAidl", false);
            FaceCameraFixture[] created = {null};
            InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
                try {
                    app.sdk = sdk;
                    CameraController.getInstance().selectType(CameraController.CAMERA2);
                    created[0] = new FaceCameraFixture();
                } catch (Exception failure) {
                    throw new AssertionError(failure);
                }
            });
            camera = created[0];
        }

        ActivityScenario<LearningActivity> launch() {
            return ActivityScenario.launch(new Intent(state.context, LearningActivity.class)
                    .putExtra("dish", dish.name).putExtra("clazz", dish.clazz));
        }

        private static void set(Object owner, String name, Object value) throws Exception {
            Field field = SampleSdk.class.getDeclaredField(name);
            field.setAccessible(true);
            field.set(owner, value);
        }

        @Override
        public void close() throws Exception {
            SampleFaceUiFixture.settle();
            InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
                try {
                    camera.close();
                    app.sdk = previousSdk;
                } catch (Exception failure) {
                    throw new AssertionError(failure);
                }
            });
            state.close();
        }
    }
}
