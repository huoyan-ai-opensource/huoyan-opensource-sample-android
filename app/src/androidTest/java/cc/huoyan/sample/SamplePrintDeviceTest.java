package cc.huoyan.sample;

import android.app.Activity;
import android.graphics.Bitmap;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;
import android.widget.CompoundButton;

import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.LiveData;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry;
import androidx.test.runner.lifecycle.Stage;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.IOException;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.util.Collections;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;

import cc.huoyan.sample.device.print.SamplePrintJobs;
import cc.huoyan.sample.data.SPManager;
import cc.huoyan.sample.device.camera.CameraController;
import cc.huoyan.sample.device.camera.FaceCameraFixture;
import cc.huoyan.sample.device.scale.ScaleReading;
import cc.huoyan.sample.domain.SampleRecord;
import cc.huoyan.sample.sdk.SampleSdk;
import cc.huoyan.sample.sdk.SdkState;
import cc.huoyan.sample.ui.LabelActivity;
import cc.huoyan.sample.ui.MainActivity;
import cc.huoyan.sample.ui.RecordsActivity;
import cc.huoyan.sample.ui.SamplePrintDialog;
import cc.huoyan.sample.ui.SettingsActivity;
import cc.huoyan.sdk.client.HuoyanSdkClient;
import cc.huoyan.sdk.client.model.BaseResult;
import cc.huoyan.sdk.client.model.RecognitionItem;
import cc.huoyan.sdk.client.model.RecognizeResult;
import cc.huoyan.sdk.client.model.StatusSnapshot;

import static org.junit.Assert.*;

/**
 * 隔离打印替身只检查调用和回执，不连接 USB、不发打印数据，也不证明物理出纸。
 */
@RunWith(AndroidJUnit4.class)
public final class SamplePrintDeviceTest {
    @Test
    public void confirmingAStableRecognizedSampleSavesEvidencePrintsOnceAndFinishesTheEntryPage() throws Exception {
        try (Fixture fixture = new Fixture()) {
            setAutomaticPrintThroughSettings(fixture, true);
            try (MainInput input = new MainInput(fixture);
                 ActivityScenario<MainActivity> page = ActivityScenario.launch(MainActivity.class)) {
                LabelActivity[] label = {null};
                MainActivity[] entry = {null};
                try {
                    page.onActivity(activity -> {
                        entry[0] = activity;
                        for (String[] choice : new String[][]{{"pickstall", "隔离出餐档"},
                                {"pickstaffChef", "隔离厨师"}, {"pickstaffOperator", "隔离留样员"}}) {
                            Bundle value = new Bundle();
                            value.putString("id", choice[1]);
                            activity.getSupportFragmentManager().setFragmentResult(choice[0], value);
                        }
                        input.feed(activity);
                    });
                    await(page, activity -> field(activity, "pending") != null
                            && activity.findViewById(R.id.saveSample).isEnabled());
                    assertTrue("必须经过连续实际业务识别回执", input.recognitions.get() >= 3);
                    page.onActivity(activity -> {
                        assertEquals("150 g", ((TextView) activity.findViewById(R.id.gramsValue)).getText().toString());
                        assertEquals("识别菜品必须带出有效关联档口", "隔离出餐档",
                                ((TextView) activity.findViewById(R.id.stallValue)).getText().toString());
                        assertEquals("隔离红烧肉", ((TextView) activity.findViewById(R.id.dishValue)).getText().toString());
                        assertEquals("隔离厨师", ((TextView) activity.findViewById(R.id.chefValue)).getText().toString());
                        assertEquals("隔离留样员", ((TextView) activity.findViewById(R.id.operatorValue)).getText().toString());
                        activity.findViewById(R.id.saveSample).performClick();
                        activity.findViewById(R.id.saveSample).performClick();
                    });
                    fixture.awaitCalls(1);
                    label[0] = awaitResumedLabel(activity -> printView(activity) != null);
                    InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
                        assertTrue("保存后必须结束本次登记页", entry[0].isFinishing() || entry[0].isDestroyed());
                        assertRunningModal(label[0]);
                        assertNoVisibleView(label[0], "continueSample");
                    });
                    assertEquals("双击确认只保存一份新留样", 2, fixture.state.store.list("").size());
                    SampleRecord saved = fixture.state.store.list("").get(0);
                    assertNotEquals(fixture.record.id, saved.id);
                    assertEquals("电子秤", saved.weightSource);
                    assertEquals("150", saved.grams);
                    assertFalse("保存必须携带本次完整识别照片", saved.evidencePath.isEmpty());
                    assertTrue(fixture.state.store.evidence(saved.id).length > 0);
                    assertEquals("打印与Label自动挂接不能产生两次发送", 1, fixture.calls.get());
                    fixture.release();
                    awaitResumedLabel(activity -> printView(activity) != null
                            && activity.getString(R.string.sample_print_sent).equals(text(printView(activity), R.id.printTitle)));
                    InstrumentationRegistry.getInstrumentation().runOnMainSync(() ->
                            printView(label[0]).findViewById(R.id.printClose).performClick());
                    assertEquals(1, fixture.calls.get());
                    fixture.assertIsolated();
                } finally {
                    input.stop();
                    if (label[0] != null)
                        InstrumentationRegistry.getInstrumentation().runOnMainSync(label[0]::finish);
                }
            }
        }
    }

    @Test
    public void disablingAutomaticPrintThroughSettingsSavesNormallyAndAllowsOneExplicitReprint() throws Exception {
        try (Fixture fixture = new Fixture()) {
            setAutomaticPrintThroughSettings(fixture, false);
            try (MainInput input = new MainInput(fixture);
                 ActivityScenario<MainActivity> page = ActivityScenario.launch(MainActivity.class)) {
                LabelActivity[] label = {null};
                MainActivity[] entry = {null};
                try {
                    page.onActivity(activity -> {
                        entry[0] = activity;
                        for (String[] choice : new String[][]{{"pickstall", "隔离出餐档"},
                                {"pickstaffChef", "隔离厨师"}, {"pickstaffOperator", "隔离留样员"}}) {
                            Bundle value = new Bundle();
                            value.putString("id", choice[1]);
                            activity.getSupportFragmentManager().setFragmentResult(choice[0], value);
                        }
                        input.feed(activity);
                    });
                    await(page, activity -> field(activity, "pending") != null
                            && activity.findViewById(R.id.saveSample).isEnabled());
                    page.onActivity(activity -> {
                        activity.findViewById(R.id.saveSample).performClick();
                        activity.findViewById(R.id.saveSample).performClick();
                    });
                    label[0] = awaitResumedLabel(activity -> field(activity, "record") != null);
                    fixture.awaitPrinterIdle();
                    assertEquals("开关关闭后后台保存不能自动打印", 0, fixture.calls.get());
                    InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
                        assertTrue(entry[0].isFinishing() || entry[0].isDestroyed());
                        assertFalse(label[0].getIntent().getBooleanExtra("autoPrint", true));
                        assertNull("开关关闭后不能弹自动打印窗口", printView(label[0]));
                        assertNoVisibleView(label[0], "labelImage");
                    });
                    assertEquals(2, fixture.state.store.list("").size());
                    SampleRecord saved = fixture.state.store.list("").get(0);
                    assertNotEquals(fixture.record.id, saved.id);
                    assertEquals("电子秤", saved.weightSource);
                    assertTrue("关闭自动打印也必须保留识别照片", fixture.state.store.evidence(saved.id).length > 0);
                    InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
                        label[0].findViewById(R.id.printLabel).performClick();
                        label[0].findViewById(R.id.printLabel).performClick();
                    });
                    fixture.awaitCalls(1);
                    InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> assertRunningModal(label[0]));
                    fixture.release();
                    awaitResumedLabel(activity -> printView(activity) != null
                            && activity.getString(R.string.sample_print_sent).equals(text(printView(activity), R.id.printTitle)));
                    InstrumentationRegistry.getInstrumentation().runOnMainSync(() ->
                            printView(label[0]).findViewById(R.id.printClose).performClick());
                    assertEquals("只有明确补打才发送一次", 1, fixture.calls.get());
                    assertFalse(fixture.state.preferences.getBoolean("printer_auto_print", true));
                    fixture.assertIsolated();
                } finally {
                    input.stop();
                    if (label[0] != null)
                        InstrumentationRegistry.getInstrumentation().runOnMainSync(label[0]::finish);
                }
            }
        }
    }

    @Test
    public void automaticPrintSurvivesRecreationLocksTheModalAndNeverResendsWhenOpeningTheSameRecord() throws Exception {
        try (Fixture fixture = new Fixture()) {
            try (ActivityScenario<LabelActivity> page = fixture.label(true)) {
                fixture.awaitCalls(1);
                await(page, activity -> printView(activity) != null && !printView(activity).findViewById(R.id.printClose).isEnabled());
                page.onActivity(activity -> {
                    assertRunningModal(activity);
                    assertNoVisibleView(activity, "continueSample");
                    assertNoVisibleView(activity, "labelState");
                    SamplePrintDialog.show(activity.getSupportFragmentManager(), fixture.record.id, true);
                    SamplePrintDialog.show(activity.getSupportFragmentManager(), fixture.record.id, false);
                });
                captureIfRequested("print-running");
                assertEquals("在途显示与重复点击不能增加打印任务", 1, fixture.calls.get());
                page.recreate();
                await(page, activity -> printView(activity) != null);
                page.onActivity(SamplePrintDeviceTest::assertRunningModal);
                back();
                page.onActivity(activity -> {
                    assertFalse(activity.isFinishing());
                    assertNotNull(printView(activity));
                    assertFalse(printView(activity).findViewById(R.id.printClose).isEnabled());
                    printView(activity).findViewById(R.id.printClose).performClick();
                    assertNotNull("直接调用点击也不能绕过打印中关闭限制", printView(activity));
                });
                assertEquals("重建与返回键都不能重放", 1, fixture.calls.get());
                fixture.release();
                awaitTitle(page, R.string.sample_print_sent);
                captureIfRequested("print-sent");
                page.onActivity(activity -> {
                    View result = printView(activity);
                    assertTrue(result.findViewById(R.id.printClose).isEnabled());
                    assertEquals(View.GONE, result.findViewById(R.id.printProgress).getVisibility());
                    assertEquals(activity.getString(R.string.sample_print_sent_hint), text(result, R.id.printMessage));
                });
                back();
                SystemClock.sleep(250);
                page.onActivity(activity -> assertNotNull("结果必须保留到明确关闭", printView(activity)));
                close(page);
                page.recreate();
                await(page, activity -> activity.findViewById(R.id.labelEvidenceImage) != null);
                SampleFaceUiFixture.settle();
                page.onActivity(activity -> {
                    assertNull("已关闭的自动打印结果不能因重建再次弹出", printView(activity));
                    assertNoVisibleView(activity, "labelImage");
                });
            }
            try (ActivityScenario<LabelActivity> reopened = fixture.label(true)) {
                awaitTitle(reopened, R.string.sample_print_sent);
                assertEquals("重新打开同一初次请求只显示原回执", 1, fixture.calls.get());
                close(reopened);
            }
            assertEquals(1, fixture.state.store.list("").size());
            assertEquals(fixture.record.id, fixture.state.store.get(fixture.record.id).id);
            fixture.assertIsolated();
        }
    }

    private static void setAutomaticPrintThroughSettings(Fixture fixture, boolean enabled) {
        // 通过真实设置入口验证开关，而不是直接改偏好来伪造用户配置。
        assertTrue(fixture.state.preferences.edit().putBoolean("printer_auto_print", !enabled).commit());
        try (ActivityScenario<SettingsActivity> settings = ActivityScenario.launch(new Intent(fixture.state.context,
                SettingsActivity.class).putExtra("page", "printer"))) {
            settings.onActivity(activity -> {
                CompoundButton toggle = activity.findViewById(R.id.printModule);
                assertEquals(!enabled, toggle.isChecked());
            });
            androidx.test.espresso.Espresso.onView(androidx.test.espresso.matcher.ViewMatchers.withId(R.id.printModule))
                    .perform(androidx.test.espresso.action.ViewActions.click());
            settings.onActivity(activity -> assertEquals(enabled,
                    ((CompoundButton) activity.findViewById(R.id.printModule)).isChecked()));
            assertEquals("设置开关应即时落盘", enabled,
                    fixture.state.preferences.getBoolean("printer_auto_print", !enabled));
            settings.recreate();
            settings.onActivity(activity -> assertEquals(enabled,
                    ((CompoundButton) activity.findViewById(R.id.printModule)).isChecked()));
        }
    }

    @Test
    public void failureKeepsSpecificDetailsAndSavedRecordAndExplicitReprintStartsExactlyOneNewAttempt() throws Exception {
        try (Fixture fixture = new Fixture()) {
            fixture.failure = "隔离打印机缺纸：USB write failed -1";
            fixture.release();
            try (ActivityScenario<LabelActivity> page = fixture.label(true)) {
                awaitTitle(page, R.string.sample_print_failed);
                captureIfRequested("print-failed");
                page.onActivity(activity -> {
                    String message = text(printView(activity), R.id.printMessage);
                    assertTrue(message.contains("隔离打印机缺纸：USB write failed -1"));
                    assertTrue(message.contains(activity.getString(R.string.sample_print_failure_hint)));
                    assertTrue(printView(activity).findViewById(R.id.printClose).isEnabled());
                });
                assertEquals(1, fixture.calls.get());
                assertEquals("打印失败不能删除留样", fixture.record.dish, fixture.state.store.get(fixture.record.id).dish);
                page.recreate();
                awaitTitle(page, R.string.sample_print_failed);
                assertEquals("恢复异常详情不得自动重发", 1, fixture.calls.get());
                close(page);
                fixture.failure = null;
                fixture.block();
                page.onActivity(activity -> {
                    activity.findViewById(R.id.printLabel).performClick();
                    activity.findViewById(R.id.printLabel).performClick();
                });
                fixture.awaitCalls(2);
                page.onActivity(SamplePrintDeviceTest::assertRunningModal);
                page.recreate();
                await(page, activity -> printView(activity) != null);
                assertEquals("补打重建仍对应同一尝试", 2, fixture.calls.get());
                fixture.release();
                awaitTitle(page, R.string.sample_print_sent);
                close(page);
            }
            assertEquals("只有用户明确补打才新增一次", 2, fixture.calls.get());
            assertEquals(1, fixture.state.store.list("").size());
            fixture.assertIsolated();
        }
    }

    @Test
    public void recordsOfferExplicitReprintAndDisplayNoPersistentPrintStatusOrContinueAction() throws Exception {
        try (Fixture fixture = new Fixture();
             ActivityScenario<RecordsActivity> page = ActivityScenario.launch(RecordsActivity.class)) {
            await(page, activity -> firstRecord(activity) != null);
            page.onActivity(activity -> {
                assertEquals(View.GONE, activity.findViewById(R.id.managementPricing).getVisibility());
                String info = text(firstRecord(activity), R.id.recordInfo);
                assertFalse(info.contains("未打印"));
                assertFalse(info.contains("打印状态"));
                assertFalse(info.contains("已发送"));
                assertEquals(activity.getString(R.string.sample_print_reprint), text(firstRecord(activity), R.id.recordReprint));
                firstRecord(activity).findViewById(R.id.recordReprint).performClick();
                firstRecord(activity).findViewById(R.id.recordReprint).performClick();
            });
            fixture.awaitCalls(1);
            page.onActivity(SamplePrintDeviceTest::assertRunningModal);
            page.recreate();
            await(page, activity -> printView(activity) != null);
            assertEquals(1, fixture.calls.get());
            fixture.release();
            awaitTitle(page, R.string.sample_print_sent);
            close(page);
            page.onActivity(activity -> {
                assertNotNull(firstRecord(activity));
                assertNoVisibleView(activity, "continueSample");
                assertEquals(1, ((RecyclerView) activity.findViewById(R.id.managementList)).getAdapter().getItemCount());
            });
            assertEquals(fixture.record.id, fixture.state.store.get(fixture.record.id).id);
            fixture.assertIsolated();
        }
    }

    @Test
    public void recoveredRunningJournalShowsUnknownAndNeverCallsThePrinterUntilAnExplicitNewAttempt() throws Exception {
        try (Fixture fixture = new Fixture()) {
            String initial = "initial:" + fixture.record.id;
            JSONObject interrupted = new JSONObject().put("record", fixture.record.id).put("state", "RUNNING").put("detail", "");
            assertTrue(fixture.state.context.getSharedPreferences(fixture.journal, 0).edit()
                    .putString(initial, interrupted.toString()).commit());
            fixture.replaceJobs();
            try (ActivityScenario<LabelActivity> page = fixture.label(true)) {
                awaitTitle(page, R.string.sample_print_unknown);
                assertEquals("进程中断后的RUNNING凭证不能重放打印", 0, fixture.calls.get());
                page.recreate();
                awaitTitle(page, R.string.sample_print_unknown);
                close(page);
                fixture.release();
                page.onActivity(activity -> activity.findViewById(R.id.printLabel).performClick());
                awaitTitle(page, R.string.sample_print_sent);
                assertEquals(1, fixture.calls.get());
                close(page);
            }
            fixture.replaceJobs();
            try (ActivityScenario<LabelActivity> reopened = fixture.label(true)) {
                awaitTitle(reopened, R.string.sample_print_unknown);
                assertEquals("再次恢复也不能把初次未知任务自动重发", 1, fixture.calls.get());
                close(reopened);
            }
            fixture.assertIsolated();
        }
    }

    private static View firstRecord(RecordsActivity activity) {
        RecyclerView list = activity.findViewById(R.id.managementList);
        RecyclerView.ViewHolder holder = list.findViewHolderForAdapterPosition(0);
        return holder == null ? null : holder.itemView;
    }

    private static Fragment printFragment(androidx.fragment.app.FragmentActivity activity) {
        return activity.getSupportFragmentManager().findFragmentByTag(SamplePrintDialog.TAG);
    }

    private static View printView(androidx.fragment.app.FragmentActivity activity) {
        Fragment fragment = printFragment(activity);
        return fragment == null ? null : fragment.getView();
    }

    private static void assertRunningModal(androidx.fragment.app.FragmentActivity activity) {
        DialogFragment dialog = (DialogFragment) printFragment(activity);
        assertNotNull(dialog);
        assertFalse("打印结果只允许明确关闭", dialog.isCancelable());
        View root = dialog.requireView();
        assertFalse("打印进行中关闭按钮不可用", root.findViewById(R.id.printClose).isEnabled());
        assertEquals(View.VISIBLE, root.findViewById(R.id.printProgress).getVisibility());
        assertEquals(activity.getString(R.string.sample_print_working), text(root, R.id.printTitle));
        int flags = dialog.requireDialog().getWindow().getAttributes().flags;
        assertEquals("模态窗口必须拦截背景页面触摸", 0, flags & WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL);
        assertEquals("模态窗口必须接收按键", 0, flags & WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
    }

    private static void assertNoVisibleView(Activity activity, String name) {
        int id = activity.getResources().getIdentifier(name, "id", activity.getPackageName());
        View found = id == 0 ? null : activity.findViewById(id);
        assertTrue("不再提供旧控件：" + name, found == null || found.getVisibility() != View.VISIBLE);
    }

    private static String text(View root, int id) {
        return ((TextView) root.findViewById(id)).getText().toString();
    }

    private static void back() {
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
    }

    /**
     * 只在显式请求时输出合成资料界面，截图导出和清理由测试调用方负责。
     */
    private static void captureIfRequested(String name) throws Exception {
        if (!Boolean.parseBoolean(InstrumentationRegistry.getArguments()
                .getString("samplePrintScreenshots", "false"))) return;
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        SystemClock.sleep(400);
        Bitmap image = InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();
        assertNotNull("隔离打印截图失败", image);
        try {
            File directory = new File(SampleApplication.getInstance().getExternalFilesDir(null), "codex-print-qa");
            assertTrue(directory.isDirectory() || directory.mkdirs());
            try (FileOutputStream output = new FileOutputStream(new File(directory, name + ".png"))) {
                assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, output));
            }
        } finally {
            image.recycle();
        }
    }

    private static LabelActivity awaitResumedLabel(Predicate<LabelActivity> predicate) {
        long deadline = SystemClock.elapsedRealtime() + 10000;
        while (SystemClock.elapsedRealtime() < deadline) {
            LabelActivity[] found = {null};
            InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
                for (Activity activity : ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED))
                    if (activity instanceof LabelActivity && predicate.test((LabelActivity) activity))
                        found[0] = (LabelActivity) activity;
            });
            if (found[0] != null) return found[0];
            SystemClock.sleep(60);
        }
        throw new AssertionError("保存后未进入预期标签与打印窗口");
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

    private static <T extends androidx.fragment.app.FragmentActivity> void close(ActivityScenario<T> page) {
        page.onActivity(activity -> printView(activity).findViewById(R.id.printClose).performClick());
        await(page, activity -> printView(activity) == null);
    }

    private static <T extends androidx.fragment.app.FragmentActivity> void awaitTitle(ActivityScenario<T> page, int resource) {
        await(page, activity -> printView(activity) != null
                && activity.getString(resource).equals(text(printView(activity), R.id.printTitle)));
    }

    private static <T extends Activity> void await(ActivityScenario<T> page, Predicate<T> predicate) {
        long deadline = SystemClock.elapsedRealtime() + 10000;
        while (SystemClock.elapsedRealtime() < deadline) {
            boolean[] ready = {false};
            page.onActivity(activity -> ready[0] = predicate.test(activity));
            if (ready[0]) return;
            SystemClock.sleep(60);
        }
        throw new AssertionError("隔离打印流程未达到预期状态");
    }

    private static final class Fixture implements AutoCloseable {
        final SampleFaceUiFixture state = new SampleFaceUiFixture();
        final SampleApplication app = SampleApplication.getInstance();
        final SamplePrintJobs previous = app.printJobs;
        final String journal = "sample-print-device-test-" + UUID.randomUUID();
        final AtomicInteger calls = new AtomicInteger();
        final SampleRecord record;
        final SamplePrintJobs.Printer printer;
        volatile String failure;
        volatile CountDownLatch gate = new CountDownLatch(1);
        SamplePrintJobs jobs;

        Fixture() throws Exception {
            state.blockEntryHardware();
            record = new SampleRecord();
            record.stall = "隔离出餐档";
            record.meal = "午餐";
            record.chef = "隔离厨师";
            record.operator = "隔离留样员";
            record.dish = "隔离红烧肉";
            long stallId = state.store.putEntry("stall", record.stall).id;
            record.clazz = state.store.saveDish(0, record.dish, stallId).clazz;
            record.grams = "150";
            record.weightSource = "隔离称重回执";
            state.store.save(record);
            assertTrue(state.preferences.edit().putString("printer_device", "isolated-no-usb-device")
                    .putInt("printer_paper", 80).commit());
            printer = (context, device, paper, bitmap) -> {
                assertNotEquals("打印必须离开主线程", Looper.getMainLooper(), Looper.myLooper());
                assertEquals("isolated-no-usb-device", device);
                assertEquals(80, paper);
                assertNotNull(bitmap);
                assertFalse(bitmap.isRecycled());
                assertTrue(bitmap.getWidth() > 0 && bitmap.getHeight() > 0);
                CountDownLatch waiting = gate;
                calls.incrementAndGet();
                if (!waiting.await(40, TimeUnit.SECONDS)) throw new IOException("隔离打印等待超时");
                if (failure != null) throw new IOException(failure);
            };
            jobs = new SamplePrintJobs(state.context, printer, journal);
            InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> app.printJobs = jobs);
        }

        ActivityScenario<LabelActivity> label(boolean automatic) {
            return ActivityScenario.launch(new Intent(state.context, LabelActivity.class)
                    .putExtra("id", record.id).putExtra("autoPrint", automatic));
        }

        void block() {
            gate = new CountDownLatch(1);
        }

        void release() {
            gate.countDown();
        }

        void awaitCalls(int expected) {
            long deadline = SystemClock.elapsedRealtime() + 10000;
            while (SystemClock.elapsedRealtime() < deadline) {
                if (calls.get() == expected) return;
                SystemClock.sleep(40);
            }
            assertEquals("打印替身调用未达到预期；隔离库现有留样数=" + state.store.list("").size(), expected, calls.get());
        }

        void replaceJobs() {
            awaitPrinterIdle();
            jobs.close();
            jobs = new SamplePrintJobs(state.context, printer, journal);
            InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> app.printJobs = jobs);
        }

        void assertIsolated() {
            assertEquals("隔离打印不能触发真实SDK连接", 0, state.sdkGuard.connections());
        }

        void awaitPrinterIdle() {
            try {
                ((ExecutorService) field(jobs, "worker")).submit(() -> {
                }).get(10, TimeUnit.SECONDS);
                InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            } catch (Exception failure) {
                throw new AssertionError("隔离打印任务未结束", failure);
            }
        }

        @Override
        public void close() throws Exception {
            release();
            awaitPrinterIdle();
            jobs.close();
            SampleFaceUiFixture.settle();
            InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> app.printJobs = previous);
            state.context.deleteSharedPreferences(journal);
            // 仅清理本隔离数据库产生的合成照片，不能扫描或删除真实留样资料。
            for (SampleRecord saved : state.store.list("")) {
                if (saved.evidencePath != null && saved.evidencePath.equals("evidence/samples/" + saved.id + ".jpg")) {
                    File photo = new File(state.context.getFilesDir(), saved.evidencePath);
                    assertTrue(!photo.exists() || photo.delete());
                }
            }
            state.close();
        }
    }

    private static final class MainInput implements AutoCloseable {
        final Fixture fixture;
        final SampleApplication app = SampleApplication.getInstance();
        final SampleSdk previous = app.sdk;
        final AtomicInteger recognitions = new AtomicInteger();
        final Handler main = new Handler(Looper.getMainLooper());
        final FaceCameraFixture camera;
        MainActivity activity;
        boolean feeding;
        final Runnable readings = new Runnable() {
            @Override
            public void run() {
                if (!feeding || activity.isFinishing() || activity.isDestroyed()) return;
                set(activity, "reading", new ScaleReading(new BigDecimal("0.150"), true, SystemClock.elapsedRealtime()));
                set(activity, "stable", true);
                invoke(activity, "autoRecognize");
                main.postDelayed(this, 100);
            }
        };

        MainInput(Fixture fixture) throws Exception {
            this.fixture = fixture;
            assertTrue(fixture.state.preferences.edit().putString("camera_source", CameraController.CAMERA2)
                    .putString("material_camera_type", CameraController.CAMERA2)
                    .putString("material_camera_id", "isolated-face-camera").putString("material_resolution", "64*48")
                    .putString(SPManager.SP_RECOGNIZE_AREA,
                            "{\"width\":64,\"height\":48,\"points\":[{\"x\":0,\"y\":0},{\"x\":64,\"y\":0},{\"x\":64,\"y\":48},{\"x\":0,\"y\":48}]}").commit());
            SampleSdk sdk = new SampleSdk(fixture.state.context);
            StatusSnapshot status = new StatusSnapshot(0, "", "fixture", "", "", "fixture", false,
                    true, "READY", true, false, "", System.currentTimeMillis(), true);
            HuoyanSdkClient client = (HuoyanSdkClient) Proxy.newProxyInstance(HuoyanSdkClient.class.getClassLoader(),
                    new Class[]{HuoyanSdkClient.class}, (proxy, method, arguments) -> {
                        switch (method.getName()) {
                            case "isConnected":
                                return true;
                            case "initialize":
                                return new BaseResult(0, "");
                            case "getStatus":
                                return status;
                            case "recognize":
                                recognitions.incrementAndGet();
                                return new RecognizeResult(0, "", Collections.singletonList(
                                        new RecognitionItem(fixture.record.clazz, .01, 8, 6, 40, 36)));
                            case "connect":
                            case "close":
                                return null;
                            case "toString":
                                return "隔离打印流水识别客户端";
                            default:
                                throw new AssertionError("打印流水不能调用真实SDK或底库写入：" + method.getName());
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
                    Method publish = LiveData.class.getDeclaredMethod("setValue", Object.class);
                    publish.setAccessible(true);
                    publish.invoke(app.sdkState, new SdkState(status, "隔离打印测试回执", true));
                } catch (Exception failure) {
                    throw new AssertionError(failure);
                }
            });
            camera = created[0];
        }

        void feed(MainActivity activity) {
            this.activity = activity;
            feeding = true;
            invoke(activity, "startCamera");
            main.post(readings);
        }

        void stop() {
            InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
                feeding = false;
                main.removeCallbacksAndMessages(null);
            });
        }

        @Override
        public void close() throws Exception {
            stop();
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
