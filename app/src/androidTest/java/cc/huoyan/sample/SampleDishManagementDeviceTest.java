package cc.huoyan.sample;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import androidx.fragment.app.Fragment;
import androidx.lifecycle.Lifecycle;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;

import cc.huoyan.sample.data.SPManager;
import cc.huoyan.sample.data.SampleStore;
import cc.huoyan.sample.device.camera.CameraController;
import cc.huoyan.sample.device.camera.FaceCameraFixture;
import cc.huoyan.sample.device.scale.ScaleReading;
import cc.huoyan.sample.domain.SampleRecord;
import cc.huoyan.sample.domain.SampleRecognitionCycle;
import cc.huoyan.sample.sdk.SampleSdk;
import cc.huoyan.sample.ui.CatalogActivity;
import cc.huoyan.sample.ui.EntryDialog;
import cc.huoyan.sample.ui.MainActivity;
import cc.huoyan.sdk.client.HuoyanSdkClient;
import cc.huoyan.sdk.client.model.BaseResult;
import cc.huoyan.sdk.client.model.RecognitionItem;
import cc.huoyan.sdk.client.model.RecognizeResult;
import cc.huoyan.sdk.client.model.StatusSnapshot;

import static org.junit.Assert.*;

/**
 * 本地资料与合成识别回执验收；不连接真实硬件、算法模型或 SDK 底库。
 */
@RunWith(AndroidJUnit4.class)
public final class SampleDishManagementDeviceTest {
    @Test
    public void addAndEditPersistOptionalStallAndRecreatedDraftKeepsItsSelectedIdentity() throws Exception {
        try (SampleFaceUiFixture fixture = new SampleFaceUiFixture();
             SampleCatalogReadOnlySdkFixture sdk = new SampleCatalogReadOnlySdkFixture(fixture.context)) {
            long hot = fixture.store.putEntry("stall", "热菜档").id;
            long noodle = fixture.store.putEntry("stall", "面点档").id;
            try (ActivityScenario<CatalogActivity> page = dishes(fixture)) {
                await(page, activity -> count(activity) == 0);
                page.onActivity(activity -> activity.findViewById(R.id.managementAdd).performClick());
                await(page, activity -> entry(activity) != null);
                page.onActivity(activity -> ((EditText) entry(activity).requireView()
                        .findViewById(R.id.entryInput)).setText("清炒青菜"));
                chooseDishStall(page, hot, "热菜档");
                page.recreate();
                await(page, activity -> entry(activity) != null
                        && "热菜档".equals(text(entry(activity).requireView(), R.id.entryDishStallValue)));
                page.onActivity(activity -> {
                    assertEquals("清炒青菜", text(entry(activity).requireView(), R.id.entryInput));
                    entry(activity).requireView().findViewById(R.id.entrySave).performClick();
                });
                await(page, activity -> entry(activity) == null && count(activity) == 1);
                SampleStore.Entry original = fixture.store.dishByName("清炒青菜");
                assertNotNull(original);
                assertEquals(hot, original.stallId);
                assertEquals("热菜档", original.stallName);
                page.onActivity(activity -> {
                    View row = row(activity, "清炒青菜");
                    assertNotNull(row);
                    assertEquals("样本量：0 张", text(row, R.id.entryInfo));
                    row.findViewById(R.id.entryEdit).performClick();
                });
                await(page, activity -> entry(activity) != null
                        && "热菜档".equals(text(entry(activity).requireView(), R.id.entryDishStallValue)));
                page.onActivity(activity -> ((EditText) entry(activity).requireView()
                        .findViewById(R.id.entryInput)).setText("家常青菜"));
                chooseDishStall(page, noodle, "面点档");
                page.recreate();
                await(page, activity -> entry(activity) != null
                        && "面点档".equals(text(entry(activity).requireView(), R.id.entryDishStallValue)));
                page.onActivity(activity -> {
                    assertEquals("家常青菜", text(entry(activity).requireView(), R.id.entryInput));
                    entry(activity).requireView().findViewById(R.id.entrySave).performClick();
                });
                await(page, activity -> entry(activity) == null && row(activity, "家常青菜") != null);
                assertEquals(original.id, fixture.store.dishByName("家常青菜").id);
                assertEquals("编辑资料不能更换学习分类", original.clazz, fixture.store.entry(original.id).clazz);
                assertEquals(noodle, fixture.store.entry(original.id).stallId);

                fixture.store.renameEntry(noodle, "蒸点档");
                page.recreate();
                await(page, activity -> row(activity, "家常青菜") != null
                        && "样本量：0 张".equals(text(row(activity, "家常青菜"), R.id.entryInfo)));
                assertEquals("改档口名后仍由原ID关联", noodle, fixture.store.entry(original.id).stallId);
                assertEquals("蒸点档", fixture.store.entry(original.id).stallName);
                page.onActivity(activity -> row(activity, "家常青菜").findViewById(R.id.entryEdit).performClick());
                await(page, activity -> entry(activity) != null
                        && "蒸点档".equals(text(entry(activity).requireView(), R.id.entryDishStallValue)));
                chooseDishStall(page, 0, "未设置");
                page.onActivity(activity -> entry(activity).requireView().findViewById(R.id.entrySave).performClick());
                await(page, activity -> entry(activity) == null && count(activity) == 1);
                assertEquals(0, fixture.store.entry(original.id).stallId);
                assertEquals("", fixture.store.entry(original.id).stallName);

                page.onActivity(activity -> activity.findViewById(R.id.managementAdd).performClick());
                await(page, activity -> entry(activity) != null);
                page.onActivity(activity -> {
                    assertEquals("未设置", text(entry(activity).requireView(), R.id.entryDishStallValue));
                    ((EditText) entry(activity).requireView().findViewById(R.id.entryInput)).setText("可选档口菜品");
                    entry(activity).requireView().findViewById(R.id.entrySave).performClick();
                });
                await(page, activity -> entry(activity) == null && count(activity) == 2);
                assertEquals("不选档口也允许新增", 0, fixture.store.dishByName("可选档口菜品").stallId);
                assertEquals(0, fixture.sdkGuard.connections());
            }
        }
    }

    @Test
    public void deleteCancellationKeepsDishAndConfirmationOnlyDeletesLocalCatalogAndCounts() throws Exception {
        try (SampleFaceUiFixture fixture = new SampleFaceUiFixture();
             SampleCatalogReadOnlySdkFixture sdk = new SampleCatalogReadOnlySdkFixture(fixture.context)) {
            long stallId = fixture.store.putEntry("stall", "热菜档").id;
            SampleStore.Entry dish = fixture.store.saveDish(0, "红烧肉", stallId);
            SampleStore.Entry other = fixture.store.saveDish(0, "清炒青菜", 0);
            String endpoint = SampleApplication.getInstance().sdk.endpoint();
            fixture.store.rememberLearned(endpoint, dish.clazz, 101);
            fixture.store.rememberLearned("ws://isolated-other-device", dish.clazz, 102);
            fixture.store.rememberLearned(endpoint, other.clazz, 201);
            SampleRecord history = history(fixture.store, dish);
            try (ActivityScenario<CatalogActivity> page = dishes(fixture)) {
                await(page, activity -> row(activity, dish.name) != null);
                page.onActivity(activity -> row(activity, dish.name).findViewById(R.id.entryDelete).performClick());
                await(page, activity -> modal(activity, "confirm") != null);
                page.onActivity(activity -> modal(activity, "confirm").findViewById(R.id.cancel).performClick());
                await(page, activity -> modal(activity, "confirm") == null);
                assertNotNull(fixture.store.entry(dish.id));
                assertEquals(1, fixture.store.learnedCount(endpoint, dish.clazz));

                page.onActivity(activity -> row(activity, dish.name).findViewById(R.id.entryDelete).performClick());
                await(page, activity -> modal(activity, "confirm") != null);
                page.onActivity(activity -> modal(activity, "confirm").findViewById(R.id.confirm).performClick());
                await(page, activity -> modal(activity, "confirm") == null && count(activity) == 1
                        && row(activity, other.name) != null);
                assertNull(fixture.store.entry(dish.id));
                assertNull(fixture.store.dishByClass(dish.clazz));
                assertEquals(0, fixture.store.learnedCount(endpoint, dish.clazz));
                assertEquals(0, fixture.store.learnedCount("ws://isolated-other-device", dish.clazz));
                assertEquals("其他菜品的本地学习数不能删", 1, fixture.store.learnedCount(endpoint, other.clazz));
                assertNotNull(fixture.store.entry(stallId));
                SampleRecord saved = fixture.store.get(history.id);
                assertEquals(history.dish, saved.dish);
                assertEquals(history.clazz, saved.clazz);
                assertEquals(history.stall, saved.stall);
                assertEquals(history.grams, saved.grams);
                assertEquals(history.operator, saved.operator);
                assertEquals(history.createdAt, saved.createdAt);
                assertEquals(1, fixture.store.list("").size());
                assertEquals("删除本机资料及头图读取不能连接或改写共享SDK", 0, fixture.sdkGuard.connections());
            }
        }
    }

    @Test
    public void manualDishSelectionUsesItsCurrentStallAllowsOverrideAndClearsPreviousDishDefault() throws Exception {
        try (SampleFaceUiFixture fixture = new SampleFaceUiFixture()) {
            fixture.blockEntryHardware();
            long hot = fixture.store.putEntry("stall", "热菜档").id;
            long noodle = fixture.store.putEntry("stall", "面点档").id;
            fixture.store.saveDish(0, "红烧肉", hot);
            fixture.store.saveDish(0, "包子", noodle);
            fixture.store.saveDish(0, "水果", 0);
            try (ActivityScenario<MainActivity> page = ActivityScenario.launch(MainActivity.class)) {
                result(page, "pickDish", "红烧肉");
                await(page, activity -> "红烧肉".equals(text(activity, R.id.dishValue))
                        && "热菜档".equals(text(activity, R.id.stallValue)));
                result(page, "pickstall", "临时出餐档");
                page.onActivity(activity -> assertEquals("临时出餐档", text(activity, R.id.stallValue)));
                page.recreate();
                await(page, activity -> "红烧肉".equals(text(activity, R.id.dishValue))
                        && "临时出餐档".equals(text(activity, R.id.stallValue)));
                result(page, "pickDish", "包子");
                await(page, activity -> "包子".equals(text(activity, R.id.dishValue))
                        && "面点档".equals(text(activity, R.id.stallValue)));
                result(page, "pickDish", "水果");
                await(page, activity -> "水果".equals(text(activity, R.id.dishValue))
                        && "未设置".equals(text(activity, R.id.stallValue)));

                CountDownLatch release = new CountDownLatch(1), waiting = new CountDownLatch(1);
                SampleApplication.getInstance().worker.execute(() -> {
                    waiting.countDown();
                    try {
                        release.await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    }
                });
                assertTrue(waiting.await(5, TimeUnit.SECONDS));
                try {
                    result(page, "pickDish", "红烧肉");
                    page.onActivity(activity -> {
                        assertTrue("关联读取完成前必须锁住保存", (Boolean) field(activity, "loadingDishSelection"));
                        assertFalse(activity.findViewById(R.id.saveSample).isEnabled());
                        invoke(activity, "save");
                        assertNull("加载中的直接提交也不能创建保存任务", activity.getSupportFragmentManager().findFragmentByTag("work"));
                    });
                    assertTrue("异步关联尚未返回时不能写留样", fixture.store.list("").isEmpty());
                    result(page, "pickstall", "后选手工档口");
                } finally {
                    release.countDown();
                }
                SampleFaceUiFixture.settle();
                await(page, activity -> "红烧肉".equals(text(activity, R.id.dishValue))
                        && "后选手工档口".equals(text(activity, R.id.stallValue))
                        && !(Boolean) field(activity, "loadingDishSelection"));
                assertEquals("资料选择不调用SDK", 0, fixture.sdkGuard.connections());
            }
        }
    }

    @Test
    public void automaticRecognitionMapsClassToTheDishStallWithoutOverwritingAUserOverrideInFlight() throws Exception {
        try (SampleFaceUiFixture fixture = new SampleFaceUiFixture()) {
            fixture.blockEntryHardware();
            // 本项只验菜品与档口映射；连续确认次数另有专项回归，仍经过新读数和600ms稳定门禁。
            assertTrue(fixture.preferences.edit().putInt("sample_recognition_confirmations", 1).commit());
            long stall = fixture.store.putEntry("stall", "热菜档").id;
            SampleStore.Entry dish = fixture.store.saveDish(0, "红烧肉", stall);
            SampleStore.Entry unlinked = fixture.store.saveDish(0, "水果", 0);
            try (RecognitionFixture recognition = new RecognitionFixture(fixture);
                 ActivityScenario<MainActivity> page = ActivityScenario.launch(MainActivity.class)) {
                page.onActivity(activity -> invoke(activity, "startCamera"));
                await(page, activity -> field(activity, "latest") != null);
                recognition.clazz = dish.clazz;
                triggerRecognition(page);
                pumpStableWeight(page, "0.150", activity -> "红烧肉".equals(text(activity, R.id.dishValue))
                        && "热菜档".equals(text(activity, R.id.stallValue)));
                assertEquals(1, recognition.calls.get());

                page.moveToState(Lifecycle.State.CREATED);
                page.moveToState(Lifecycle.State.RESUMED);
                page.onActivity(activity -> invoke(activity, "startCamera"));
                await(page, activity -> field(activity, "latest") != null);
                setWeightAndAutoRecognize(page, "0.150");
                page.onActivity(activity -> {
                    assertNull("前台恢复不能复用离开前的图片候选", field(activity, "pending"));
                    assertEquals("恢复后须重新累计本轮稳定读数", 0,
                            ((SampleRecognitionCycle) field(activity, "cycle")).count());
                    assertEquals("红烧肉", text(activity, R.id.dishValue));
                });
                assertEquals("恢复后的单个非零读数不能越过稳定门禁", 1, recognition.calls.get());
                setWeightAndAutoRecognize(page, "0.000");
                page.onActivity(activity -> {
                    assertNull("归零后不允许保留可保存的图片候选", field(activity, "pending"));
                    assertFalse("零重量不应被视为稳定有效留样",
                            ((SampleRecognitionCycle) field(activity, "cycle")).settled(SystemClock.elapsedRealtime()));
                });
                assertEquals(1, recognition.calls.get());

                recognition.entered = new CountDownLatch(1);
                recognition.release = new CountDownLatch(1);
                try {
                    pumpStableWeight(page, "0.150", activity -> recognition.entered.getCount() == 0);
                    result(page, "pickstall", "识别期间手选档");
                } finally {
                    recognition.release.countDown();
                }
                pumpStableWeight(page, "0.150", activity -> !(Boolean) field(activity, "recognizing")
                        && field(activity, "pending") != null);
                page.onActivity(activity -> assertEquals("识别期间手选档", text(activity, R.id.stallValue)));
                assertEquals("归零后新份只完成一次映射", 2, recognition.calls.get());

                recognition.entered = null;
                recognition.release = null;
                recognition.clazz = unlinked.clazz;
                triggerRecognition(page);
                pumpStableWeight(page, "0.150", activity -> "水果".equals(text(activity, R.id.dishValue))
                        && "未设置".equals(text(activity, R.id.stallValue)));
                assertEquals(3, recognition.calls.get());
                assertEquals("客户端替身不允许学习、遗忘或底库写入", 0, recognition.writes.get());
                assertEquals(0, fixture.sdkGuard.connections());
            }
        }
    }

    private static SampleRecord history(SampleStore store, SampleStore.Entry dish) {
        SampleRecord row = new SampleRecord();
        row.stall = "历史热菜档";
        row.meal = "午餐";
        row.chef = "隔离厨师";
        row.operator = "隔离留样员";
        row.dish = dish.name;
        row.clazz = dish.clazz;
        row.grams = "150";
        row.weightSource = "手工输入";
        return store.save(row);
    }

    private static ActivityScenario<CatalogActivity> dishes(SampleFaceUiFixture fixture) {
        return ActivityScenario.launch(new Intent(fixture.context, CatalogActivity.class).putExtra("kind", "dish"));
    }

    private static EntryDialog entry(CatalogActivity activity) {
        Fragment fragment = activity.getSupportFragmentManager().findFragmentByTag("entry");
        return fragment instanceof EntryDialog && fragment.getView() != null ? (EntryDialog) fragment : null;
    }

    private static View modal(CatalogActivity activity, String tag) {
        Fragment fragment = activity.getSupportFragmentManager().findFragmentByTag(tag);
        return fragment == null ? null : fragment.getView();
    }

    private static int count(CatalogActivity activity) {
        RecyclerView grid = activity.findViewById(R.id.managementList);
        return grid.getAdapter() == null ? -1 : grid.getAdapter().getItemCount();
    }

    private static View row(CatalogActivity activity, String name) {
        RecyclerView grid = activity.findViewById(R.id.managementList);
        for (int index = 0; index < grid.getChildCount(); index++) {
            View child = grid.getChildAt(index);
            if (name.equals(text(child, R.id.entryName))) return child;
        }
        return null;
    }

    private static String text(View root, int id) {
        TextView view = root.findViewById(id);
        return view == null ? "" : view.getText().toString();
    }

    private static String text(Activity activity, int id) {
        return ((TextView) activity.findViewById(id)).getText().toString();
    }

    private static void chooseDishStall(ActivityScenario<CatalogActivity> page, long id, String name) {
        await(page, activity -> entry(activity) != null
                && entry(activity).requireView().findViewById(R.id.entryDishStallValue).isEnabled());
        page.onActivity(activity -> entry(activity).requireView().findViewById(R.id.entryDishStallValue).performClick());
        await(page, activity -> entry(activity).getChildFragmentManager().findFragmentByTag("dishStallChoice") != null);
        int[] position = {-1};
        page.onActivity(activity -> {
            Fragment picker = entry(activity).getChildFragmentManager().findFragmentByTag("dishStallChoice");
            String[] ids = picker.requireArguments().getStringArray("ids");
            position[0] = Arrays.asList(ids).indexOf(Long.toString(id));
            assertTrue("选择器使用稳定档口ID", position[0] >= 0);
            ((RecyclerView) picker.requireView().findViewById(R.id.choiceList)).scrollToPosition(position[0]);
        });
        await(page, activity -> {
            Fragment picker = entry(activity).getChildFragmentManager().findFragmentByTag("dishStallChoice");
            return picker != null && picker.getView() != null && ((RecyclerView) picker.requireView()
                    .findViewById(R.id.choiceList)).findViewHolderForAdapterPosition(position[0]) != null;
        });
        page.onActivity(activity -> {
            Fragment picker = entry(activity).getChildFragmentManager().findFragmentByTag("dishStallChoice");
            RecyclerView choices = picker.requireView().findViewById(R.id.choiceList);
            assertEquals(name, ((TextView) choices.findViewHolderForAdapterPosition(position[0]).itemView).getText().toString());
            choices.findViewHolderForAdapterPosition(position[0]).itemView.performClick();
        });
        await(page, activity -> name.equals(text(entry(activity).requireView(), R.id.entryDishStallValue))
                && entry(activity).requireView().findViewById(R.id.entrySave).isEnabled());
    }

    private static void result(ActivityScenario<MainActivity> page, String key, String value) {
        page.onActivity(activity -> {
            Bundle data = new Bundle();
            data.putString("id", value);
            activity.getSupportFragmentManager().setFragmentResult(key, data);
        });
    }

    private static void triggerRecognition(ActivityScenario<MainActivity> page) {
        page.onActivity(activity -> invoke(activity, "retryRecognize"));
    }

    private static void pumpStableWeight(ActivityScenario<MainActivity> page, String kilograms,
                                         Predicate<MainActivity> condition) {
        long deadline = SystemClock.elapsedRealtime() + 10000;
        while (SystemClock.elapsedRealtime() < deadline) {
            setWeightAndAutoRecognize(page, kilograms);
            boolean[] ready = {false};
            page.onActivity(activity -> ready[0] = condition.test(activity));
            if (ready[0]) return;
            SystemClock.sleep(60);
        }
        throw new AssertionError("新鲜稳定重量及新相机帧未完成菜品档口映射");
    }

    private static void setWeightAndAutoRecognize(ActivityScenario<MainActivity> page, String kilograms) {
        page.onActivity(activity -> {
            set(activity, "reading", new ScaleReading(new BigDecimal(kilograms), true, SystemClock.elapsedRealtime()));
            set(activity, "stable", true);
            invoke(activity, "autoRecognize");
        });
    }

    private static Object field(Object owner, String name) {
        try {
            Field field = owner.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(owner);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    private static void set(Object owner, String name, Object value) {
        try {
            Field field = owner.getClass().getDeclaredField(name);
            field.setAccessible(true);
            field.set(owner, value);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    private static void invoke(Object owner, String name) {
        try {
            Method method = owner.getClass().getDeclaredMethod(name);
            method.setAccessible(true);
            method.invoke(owner);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    private static <T extends Activity> void await(ActivityScenario<T> page, Predicate<T> condition) {
        long deadline = SystemClock.elapsedRealtime() + 10000;
        while (SystemClock.elapsedRealtime() < deadline) {
            boolean[] ready = {false};
            page.onActivity(activity -> ready[0] = condition.test(activity));
            if (ready[0]) return;
            SystemClock.sleep(60);
        }
        throw new AssertionError("隔离菜品资料界面未达到预期状态");
    }

    private static final class RecognitionFixture implements AutoCloseable {
        final SampleApplication app = SampleApplication.getInstance();
        final SampleSdk previous = app.sdk;
        final SampleSdk sdk;
        final FaceCameraFixture camera;
        final AtomicInteger calls = new AtomicInteger(), writes = new AtomicInteger();
        volatile String clazz;
        volatile CountDownLatch entered, release;

        RecognitionFixture(SampleFaceUiFixture state) throws Exception {
            assertTrue(state.preferences.edit().putString("camera_source", CameraController.CAMERA2)
                    .putString("material_camera_type", CameraController.CAMERA2)
                    .putString("material_camera_id", "isolated-face-camera").putString("material_resolution", "64*48")
                    .putString(SPManager.SP_RECOGNIZE_AREA, "{\"width\":64,\"height\":48,\"points\":[{\"x\":0,\"y\":0},{\"x\":64,\"y\":0},{\"x\":64,\"y\":48},{\"x\":0,\"y\":48}]}").commit());
            sdk = new SampleSdk(state.context);
            HuoyanSdkClient client = (HuoyanSdkClient) Proxy.newProxyInstance(HuoyanSdkClient.class.getClassLoader(),
                    new Class[]{HuoyanSdkClient.class}, (proxy, method, arguments) -> {
                        switch (method.getName()) {
                            case "isConnected":
                                return true;
                            case "initialize":
                                return new BaseResult(0, "");
                            case "getStatus":
                                return new StatusSnapshot(0, "", "fixture", "", "", "fixture", false,
                                        true, "READY", true, false, "", System.currentTimeMillis(), true);
                            case "recognize":
                                calls.incrementAndGet();
                                CountDownLatch started = entered, wait = release;
                                if (started != null) started.countDown();
                                if (wait != null && !wait.await(5, TimeUnit.SECONDS))
                                    throw new AssertionError("隔离识别回执等待超时");
                                return new RecognizeResult(0, "", Collections.singletonList(
                                        new RecognitionItem(clazz, .01, 8, 6, 40, 36)));
                            case "learn":
                            case "forgetClass":
                            case "forgetSample":
                                writes.incrementAndGet();
                                throw new AssertionError("菜品管理不允许写真实或模拟底库");
                            case "connect":
                            case "close":
                                return null;
                            case "toString":
                                return "隔离菜品识别客户端";
                            default:
                                throw new AssertionError("意外SDK调用：" + method.getName());
                        }
                    });
            set(sdk, "client", client);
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

        @Override
        public void close() throws Exception {
            CountDownLatch wait = release;
            if (wait != null) wait.countDown();
            SampleFaceUiFixture.settle();
            InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
                try {
                    camera.close();
                    app.sdk = previous;
                } catch (Exception failure) {
                    throw new AssertionError(failure);
                }
            });
        }
    }
}
