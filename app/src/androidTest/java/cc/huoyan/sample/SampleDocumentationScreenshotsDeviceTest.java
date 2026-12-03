package cc.huoyan.sample;

import android.Manifest;
import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Handler;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.lifecycle.LiveData;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.Assume;
import org.junit.runner.RunWith;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

import cc.huoyan.sample.common.LocalePreference;
import cc.huoyan.sample.data.SampleStore;
import cc.huoyan.sample.device.camera.AutoFitTextureView;
import cc.huoyan.sample.device.camera.CameraController;
import cc.huoyan.sample.device.camera.FaceCameraFixture;
import cc.huoyan.sample.device.print.SamplePrintJobs;
import cc.huoyan.sample.device.scale.ScaleReading;
import cc.huoyan.sample.domain.SampleRecognitionCycle;
import cc.huoyan.sample.domain.SampleRecord;
import cc.huoyan.sample.sdk.SampleSdk;
import cc.huoyan.sample.sdk.SdkMonitor;
import cc.huoyan.sample.sdk.SdkState;
import cc.huoyan.sample.ui.HomeActivity;
import cc.huoyan.sample.ui.LearningActivity;
import cc.huoyan.sample.ui.MainActivity;
import cc.huoyan.sample.ui.MaintenanceActivity;
import cc.huoyan.sample.ui.RecordsActivity;
import cc.huoyan.sdk.client.HuoyanSdkClient;
import cc.huoyan.sdk.client.model.BaseResult;
import cc.huoyan.sdk.client.model.DetectResult;
import cc.huoyan.sdk.client.model.ItemClazzImage;
import cc.huoyan.sdk.client.model.ItemClazzImagePage;
import cc.huoyan.sdk.client.model.StatusSnapshot;

import static org.junit.Assert.*;

/**
 * 公开文档截图夹具：只用隔离库、进程内 SDK 替身、合成餐盘和虚拟相机。
 * 展示用候选由测试装载，明确标记 DEMO，不代表真实相机、模型、电子秤或打印验收。
 */
@RunWith(AndroidJUnit4.class)
public final class SampleDocumentationScreenshotsDeviceTest {
    private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();

    @Test
    public void captureChineseAndEnglishPublicScreensWithSyntheticDataOnly() throws Exception {
        Assume.assumeTrue("目标设备须已有相机权限；截图夹具不弹权限框或更改设备授权",
                instrumentation.getTargetContext().checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED);
        for (String language : new String[]{"zh", "en"}) {
            try (Fixture fixture = new Fixture(language)) {
                String suffix = "en".equals(language) ? "-en" : "";
                try (ActivityScenario<HomeActivity> screen = fixture.open(HomeActivity.class)) {
                    SampleFaceUiFixture.settle();
                    screen.onActivity(activity -> {
                        setText(activity, R.id.homeStoreSubtitle, fixture.en ? "DEMO · Food sampling" : "DEMO · 食品留样演示");
                        setText(activity, R.id.homeSerial, "SN: DEMO");
                        setText(activity, R.id.homeClientVersion, "App: 2.0.0 · DEMO");
                        setText(activity, R.id.homeSdkVersion, "SDK: DEMO");
                        setText(activity, R.id.homeConnection, fixture.en ? "SDK: DEMO (isolated)" : "SDK：DEMO（隔离演示）");
                    });
                    capture("home-landscape" + suffix);
                }
                try (ActivityScenario<MaintenanceActivity> screen = fixture.open(MaintenanceActivity.class)) {
                    SampleFaceUiFixture.settle();
                    capture("maintenance-landscape" + suffix);
                }
                try (ActivityScenario<RecordsActivity> screen = fixture.open(RecordsActivity.class)) {
                    await(screen, activity -> {
                        RecyclerView list = activity.findViewById(R.id.managementList);
                        return list.getAdapter() != null && list.getAdapter().getItemCount() == 4;
                    });
                    capture("records-landscape" + suffix);
                }
                try (ActivityScenario<LearningActivity> screen = ActivityScenario.launch(new Intent(fixture.state.context,
                        LearningActivity.class).putExtra("dish", fixture.dish.name).putExtra("clazz", fixture.dish.clazz))) {
                    landscape(screen);
                    await(screen, activity -> {
                        RecyclerView grid = activity.findViewById(R.id.picRecycler);
                        if (grid.getAdapter() == null || grid.getAdapter().getItemCount() != 6)
                            return false;
                        RecyclerView.ViewHolder holder = grid.findViewHolderForAdapterPosition(0);
                        return holder != null && ((ImageView) holder.itemView.findViewById(R.id.img)).getDrawable() != null;
                    });
                    screen.onActivity(activity -> {
                        stopTick(activity, "main", "tick");
                        invoke(field(activity, "session"), "stop");
                        FrameLayout stage = activity.findViewById(R.id.learningCameraStage);
                        ImageView demo = new ImageView(activity);
                        demo.setScaleType(ImageView.ScaleType.FIT_CENTER);
                        demo.setImageBitmap(fixture.picture);
                        demo.setContentDescription("DEMO synthetic vegetables");
                        stage.addView(demo, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                        activity.findViewById(R.id.capture).setOnClickListener(view -> {
                        });
                    });
                    capture("learning-landscape" + suffix);
                }
                try (ActivityScenario<MainActivity> screen = fixture.open(MainActivity.class)) {
                    SampleFaceUiFixture.settle();
                    screen.onActivity(activity -> fixture.showSamplingDemo(activity));
                    capture("sampling-landscape" + suffix);
                }
                assertEquals("公开截图不得连接防护 SDK 端点", 0, fixture.state.sdkGuard.connections());
                assertEquals("截图只能保留夹具预置的四份演示记录", 4, fixture.state.store.list("").size());
                assertEquals("截图不得触发打印", 0, fixture.prints);
            }
        }
    }

    private void capture(String name) throws Exception {
        instrumentation.waitForIdleSync();
        SystemClock.sleep(180);
        File directory = new File(instrumentation.getTargetContext().getCacheDir(), "sample-documentation");
        assertTrue(directory.isDirectory() || directory.mkdirs());
        Bitmap screenshot = instrumentation.getUiAutomation().takeScreenshot();
        assertNotNull("文档截图必须来自当前测试设备画面", screenshot);
        try (FileOutputStream stream = new FileOutputStream(new File(directory, name + ".png"))) {
            assertTrue(screenshot.compress(Bitmap.CompressFormat.PNG, 100, stream));
        } finally {
            screenshot.recycle();
        }
    }

    private static <T extends Activity> void landscape(ActivityScenario<T> screen) {
        screen.onActivity(activity -> activity.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE));
        await(screen, activity -> activity.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE
                && activity.getWindow().getDecorView().getWidth() > 0);
    }

    private static <T extends Activity> void await(ActivityScenario<T> screen, Predicate<T> condition) {
        long until = SystemClock.elapsedRealtime() + 15000;
        while (SystemClock.elapsedRealtime() < until) {
            boolean[] ready = {false};
            screen.onActivity(activity -> ready[0] = condition.test(activity));
            if (ready[0]) return;
            SystemClock.sleep(60);
        }
        fail("公开演示截图页面未就绪");
    }

    private static void setText(Activity activity, int id, String text) {
        TextView view = activity.findViewById(id);
        if (view != null) view.setText(text);
    }

    private static Object field(Object owner, String name) {
        try {
            for (Class<?> type = owner.getClass(); type != null; type = type.getSuperclass()) {
                try {
                    Field field = type.getDeclaredField(name);
                    field.setAccessible(true);
                    return field.get(owner);
                } catch (NoSuchFieldException ignored) {
                }
            }
            throw new NoSuchFieldException(name);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    private static void set(Object owner, String name, Object value) {
        try {
            Field field = owner.getClass().getDeclaredField(name);
            field.setAccessible(true);
            field.set(owner, value);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    private static void invoke(Object owner, String name) {
        try {
            Method method = owner.getClass().getDeclaredMethod(name);
            method.setAccessible(true);
            method.invoke(owner);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    private static void stopTick(Object owner, String handlerName, String runnableName) {
        ((Handler) field(owner, handlerName)).removeCallbacks((Runnable) field(owner, runnableName));
    }

    /**
     * Canvas 绘制的餐盘示意；从不读取相机、图库或设备的业务照片。
     */
    private static Bitmap illustration(int variant) {
        Bitmap image = Bitmap.createBitmap(960, 540, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(image);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        canvas.drawColor(0xffe8eee8);
        paint.setColor(0xffd5ded2);
        canvas.drawRect(0, 360, 960, 540, paint);
        paint.setColor(0xffcbd4c8);
        canvas.drawOval(new RectF(128, 83, 842, 475), paint);
        paint.setColor(Color.WHITE);
        canvas.drawOval(new RectF(120, 65, 840, 450), paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(4);
        paint.setColor(0xffd8e2d9);
        canvas.drawOval(new RectF(156, 95, 804, 418), paint);
        paint.setStyle(Paint.Style.FILL);
        for (int i = 0; i < 10; i++) {
            float x = 305 + (i % 5) * 67 + variant * 3, y = 172 + (i / 5) * 70;
            paint.setColor(i % 2 == 0 ? 0xff75a65e : 0xff95bc70);
            canvas.save();
            canvas.rotate((i * 37 + variant * 11) % 70 - 35, x, y);
            canvas.drawOval(new RectF(x - 64, y - 25, x + 64, y + 25), paint);
            paint.setColor(0xffc6d89c);
            canvas.drawRoundRect(new RectF(x - 3, y - 4, x + 62, y + 4), 4, 4, paint);
            canvas.restore();
        }
        paint.setColor(0xffe69250);
        for (int i = 0; i < 5; i++) canvas.drawCircle(350 + i * 58, 300 + i % 2 * 15, 16, paint);
        paint.setColor(0xffd95d49);
        canvas.drawCircle(276, 286, 27, paint);
        canvas.drawCircle(669, 228, 22, paint);
        paint.setColor(0xff284735);
        paint.setTextSize(34);
        paint.setTypeface(android.graphics.Typeface.create(android.graphics.Typeface.SANS_SERIF, android.graphics.Typeface.BOLD));
        canvas.drawText("DEMO · SYNTHETIC IMAGE", 40, 495, paint);
        paint.setTextSize(20);
        paint.setTypeface(android.graphics.Typeface.DEFAULT);
        canvas.drawText("Illustration for UI documentation", 42, 525, paint);
        return image;
    }

    private static byte[] encode(Bitmap image) {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, output));
        return output.toByteArray();
    }

    private final class Fixture implements AutoCloseable {
        final SampleFaceUiFixture state = new SampleFaceUiFixture();
        final SampleImageHttpFixture http = new SampleImageHttpFixture();
        final SampleApplication app = SampleApplication.getInstance();
        final SampleSdk previousSdk = app.sdk;
        final SdkMonitor previousMonitor = app.sdkState;
        final SamplePrintJobs previousPrintJobs = app.printJobs;
        final String journal = "sample-documentation-print-" + UUID.randomUUID();
        final SamplePrintJobs printJobs;
        final Bitmap picture = illustration(0);
        final List<ItemClazzImage> samples = new ArrayList<>();
        final FaceCameraFixture camera;
        final boolean en;
        final String station;
        final SampleStore.Entry dish;
        volatile int prints;

        Fixture(String language) throws Exception {
            en = "en".equals(language);
            LocalePreference.set(state.context, language);
            state.blockEntryHardware();
            assertTrue(state.preferences.edit().putBoolean("sample_face_enabled", false)
                    .putBoolean("printer_auto_print", false).putString("camera_source", CameraController.CAMERA2)
                    .putString("material_camera_type", CameraController.CAMERA2).putString("material_camera_id", "isolated-face-camera")
                    .putString("material_resolution", "64*48").putInt("material_rotation", 0).putBoolean("material_mirror", false).commit());
            station = en ? "DEMO Hot dishes" : "演示热菜档";
            long stall = state.store.putEntry("stall", station).id;
            dish = state.store.saveDish(0, en ? "DEMO Seasonal vegetables" : "演示时蔬拼盘", stall);
            state.store.putEntry("staff", "DEMO Chef");
            state.store.putEntry("staff", "DEMO Operator");
            for (int index = 0; index < 6; index++) {
                Bitmap item = illustration(index);
                String url;
                try {
                    url = http.image("/demo-" + index + ".png", encode(item));
                } finally {
                    item.recycle();
                }
                samples.add(new ItemClazzImage(7001 + index, true, url, "image/png"));
                state.store.rememberLearned(app.sdk.endpoint(), dish.clazz, 7001 + index);
            }
            for (int i = 0; i < 4; i++) {
                SampleRecord row = new SampleRecord();
                row.stall = station;
                row.meal = i % 2 == 0 ? "午餐" : "晚餐";
                row.chef = "DEMO Chef";
                row.operator = "DEMO Operator";
                row.dish = en ? new String[]{"DEMO Seasonal vegetables", "DEMO Pumpkin soup", "DEMO Steamed rice", "DEMO Broccoli"}[i]
                        : new String[]{"演示时蔬拼盘", "演示南瓜汤", "演示米饭", "演示西兰花"}[i];
                row.clazz = dish.clazz;
                row.grams = Integer.toString(125 + i * 5);
                row.weightSource = "电子秤";
                SampleRecord saved = state.store.save(row);
                assertTrue("公开截图只创建演示记录", saved.dish.startsWith(en ? "DEMO " : "演示"));
            }
            SampleSdk sdk = new SampleSdk(state.context);
            StatusSnapshot ready = new StatusSnapshot(0, "", "DEMO", "", "", "DEMO", false,
                    true, "READY", true, false, "", System.currentTimeMillis(), true);
            HuoyanSdkClient client = (HuoyanSdkClient) Proxy.newProxyInstance(HuoyanSdkClient.class.getClassLoader(),
                    new Class<?>[]{HuoyanSdkClient.class}, (proxy, method, args) -> {
                        switch (method.getName()) {
                            case "isConnected":
                                return true;
                            case "initialize":
                                return new BaseResult(0, "");
                            case "getStatus":
                                return ready;
                            case "listImages":
                                return new ItemClazzImagePage(0, "", 6, (Integer) args[1], (Integer) args[2], 1, samples);
                            case "detect":
                                return new DetectResult(0, "", Collections.emptyList());
                            case "connect":
                            case "close":
                                return null;
                            case "toString":
                                return "公开文档只读演示客户端";
                            default:
                                throw new AssertionError("文档截图不得调用真实识别或底库写入：" + method.getName());
                        }
                    });
            set(sdk, "client", client);
            set(sdk, "endpoint", sdk.endpoint());
            set(sdk, "localAidl", false);
            printJobs = new SamplePrintJobs(state.context, (context, device, paper, label) -> {
                prints++;
                throw new IOException("公开文档夹具禁止打印");
            }, journal);
            FaceCameraFixture[] created = {null};
            instrumentation.runOnMainSync(() -> {
                app.sdk = sdk;
                app.printJobs = printJobs;
                SdkMonitor monitor = new SdkMonitor();
                set(monitor, "running", true);
                try {
                    Method setValue = LiveData.class.getDeclaredMethod("setValue", Object.class);
                    setValue.setAccessible(true);
                    setValue.invoke(monitor, new SdkState(ready, "DEMO", true));
                    app.sdkState = monitor;
                    CameraController.getInstance().selectType(CameraController.CAMERA2);
                    created[0] = new FaceCameraFixture();
                } catch (Exception failure) {
                    throw new AssertionError(failure);
                }
            });
            camera = created[0];
        }

        <T extends Activity> ActivityScenario<T> open(Class<T> type) {
            ActivityScenario<T> screen = ActivityScenario.launch(type);
            landscape(screen);
            return screen;
        }

        void showSamplingDemo(MainActivity activity) {
            stopTick(activity, "main", "freshness");
            CameraController control = CameraController.getInstance();
            control.removeListener((String) field(activity, "listener"));
            control.unbind((AutoFitTextureView) activity.findViewById(R.id.samplePreview));
            long now = SystemClock.elapsedRealtime();
            BigDecimal kg = new BigDecimal("0.125");
            SampleRecognitionCycle cycle = new SampleRecognitionCycle(3);
            cycle.weight(kg, true, now - 900, now - 900);
            cycle.weight(kg, true, now, now);
            SampleRecognitionCycle.Ticket ticket = cycle.lockManual(now, now - 30);
            assertNotNull(ticket);
            set(activity, "cycle", cycle);
            set(activity, "reading", new ScaleReading(kg, true, now));
            set(activity, "stable", true);
            set(activity, "dishText", dish.name);
            set(activity, "recognizedClass", dish.clazz);
            set(activity, "stallText", station);
            set(activity, "mealText", "午餐");
            set(activity, "chefText", "DEMO Chef");
            set(activity, "operatorText", "DEMO Operator");
            Bitmap demo = picture.copy(Bitmap.Config.ARGB_8888, false);
            try {
                Class<?> pendingType = Class.forName("cc.huoyan.sample.ui.MainActivity$PendingRecognition");
                Constructor<?> constructor = pendingType.getDeclaredConstructors()[0];
                constructor.setAccessible(true);
                Object pending = constructor.newInstance(encode(demo), encode(demo), demo, dish.clazz, dish.name,
                        kg, app.sdk.connectionKey(), ticket.generation);
                set(activity, "pending", pending);
                invoke(activity, "render");
                Method fit = MainActivity.class.getDeclaredMethod("fitPreview", int.class, int.class);
                fit.setAccessible(true);
                fit.invoke(activity, demo.getWidth(), demo.getHeight());
            } catch (Exception error) {
                demo.recycle();
                throw new AssertionError(error);
            }
            ImageView image = activity.findViewById(R.id.sampleFrozenImage);
            image.setImageBitmap(demo);
            image.setVisibility(View.VISIBLE);
            setText(activity, R.id.sampleHint, en ? "DEMO · Review the sample before confirming" : "DEMO · 请核对菜品和资料后确认留样");
            setText(activity, R.id.gramsValue, "125 g");
            activity.findViewById(R.id.saveSample).setOnClickListener(view -> {
            });
            activity.findViewById(R.id.reRecognize).setOnClickListener(view -> {
            });
        }

        @Override
        public void close() throws Exception {
            try {
                SampleFaceUiFixture.settle();
                ExecutorService printWorker = (ExecutorService) field(printJobs, "worker");
                printWorker.submit(() -> {
                }).get(10, TimeUnit.SECONDS);
                printJobs.close();
                assertTrue(printWorker.awaitTermination(10, TimeUnit.SECONDS));
            } finally {
                printJobs.close();
                instrumentation.runOnMainSync(() -> {
                    try {
                        camera.close();
                    } catch (Exception error) {
                        throw new AssertionError(error);
                    }
                    app.sdk = previousSdk;
                    app.sdkState = previousMonitor;
                    app.printJobs = previousPrintJobs;
                });
                state.context.deleteSharedPreferences(journal);
                http.close();
                picture.recycle();
                state.close();
            }
        }
    }
}
