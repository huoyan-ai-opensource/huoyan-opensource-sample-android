package cc.huoyan.sample;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.os.SystemClock;
import android.view.View;
import android.widget.CompoundButton;
import android.widget.TextView;

import androidx.fragment.app.Fragment;
import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;

import cc.huoyan.sample.ui.SettingsActivity;
import cc.huoyan.sample.common.ui.LoadingDialog;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.junit.Assert.*;

/**
 * 只触摸自动打印开关和纸宽选项并恢复原偏好，不连接打印机、不发送打印数据、不写业务资料。
 */
@RunWith(AndroidJUnit4.class)
public final class SamplePrinterSettingsDeviceTest {
    private static final String PAPER = "printer_paper";
    private static final String AUTO_PRINT = "printer_auto_print";
    private Context context;
    private SharedPreferences preferences;
    private Map<String, ?> originalPreferences;
    private Map<String, ?> otherPreferences;

    @Before
    public void rememberTheOriginalPrintPreferences() {
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        preferences = context.getSharedPreferences("sample_devices", Context.MODE_PRIVATE);
        originalPreferences = new HashMap<>(preferences.getAll());
        Map<String, ?> snapshot = new HashMap<>(originalPreferences);
        snapshot.remove(PAPER);
        snapshot.remove(AUTO_PRINT);
        otherPreferences = snapshot;
        assertTrue(preferences.edit().putInt(PAPER, 58).remove(AUTO_PRINT).commit());
    }

    @After
    public void restoreTheOriginalPrintValuesAndTypes() {
        if (preferences == null) return;
        try {
            Map<String, ?> current = new HashMap<>(preferences.getAll());
            current.remove(PAPER);
            current.remove(AUTO_PRINT);
            assertEquals("打印选项测试不能改动打印机或其他设备偏好", otherPreferences, current);
        } finally {
            SharedPreferences.Editor editor = preferences.edit().clear();
            for (Map.Entry<String, ?> entry : originalPreferences.entrySet())
                restoreValue(editor, entry.getKey(), entry.getValue());
            assertTrue("测试结束必须恢复原打印偏好", editor.commit());
            assertEquals(originalPreferences, preferences.getAll());
        }
    }

    private void restoreValue(SharedPreferences.Editor editor, String key, Object original) {
        if (original == null) editor.remove(key);
        else if (original instanceof String) editor.putString(key, (String) original);
        else if (original instanceof Integer) editor.putInt(key, (Integer) original);
        else if (original instanceof Long) editor.putLong(key, (Long) original);
        else if (original instanceof Float) editor.putFloat(key, (Float) original);
        else if (original instanceof Boolean) editor.putBoolean(key, (Boolean) original);
        else if (original instanceof Set) {
            Set<String> value = new HashSet<>();
            for (Object item : (Set<?>) original) value.add((String) item);
            editor.putStringSet(key, value);
        } else throw new AssertionError("无法恢复原打印偏好类型：" + original);
    }

    @Test
    public void paperSelectionSavesImmediatelyAndBackReentryKeepsItWithoutASaveButton() throws Exception {
        try (ActivityScenario<SettingsActivity> page = open()) {
            page.onActivity(activity -> activity.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE));
            await(page, activity -> activity.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE
                    && activity.findViewById(R.id.printerPaperLayout).getWidth() > 0);
            page.onActivity(activity -> {
                assertNoSaveButton(activity);
                assertNoPreview(activity);
                assertNotNull(activity.findViewById(R.id.printerModelLayout));
                assertNotNull(activity.findViewById(R.id.communicationTest));
                assertNotNull(activity.findViewById(R.id.printTest));
            });
            assertPaper(page, 58);
            onView(withId(R.id.printerPaperLayout)).perform(click());
            onView(withText(R.string.printer_paper_80)).inRoot(isDialog()).perform(click());
            assertEquals("选择纸宽后立即保存，无须额外确认", 80, preferences.getInt(PAPER, -1));
            assertPaper(page, 80);
            capture("printer-settings-paper-80");
            onView(withId(R.id.navBack)).perform(click());
            long deadline = SystemClock.uptimeMillis() + 5000;
            while (page.getState() != Lifecycle.State.DESTROYED && SystemClock.uptimeMillis() < deadline)
                SystemClock.sleep(80);
            assertEquals(Lifecycle.State.DESTROYED, page.getState());
        }
        try (ActivityScenario<SettingsActivity> reopened = open()) {
            assertPaper(reopened, 80);
            reopened.onActivity(this::assertNoSaveButton);
            reopened.recreate();
            assertPaper(reopened, 80);
            assertEquals(80, preferences.getInt(PAPER, -1));
        }
    }

    @Test
    public void cancellingChoiceDoesNotWriteAndRecreatedChoiceStillSavesTheSelectedPaper() throws Exception {
        try (ActivityScenario<SettingsActivity> page = open()) {
            onView(withId(R.id.printerPaperLayout)).perform(click());
            onView(withId(R.id.selectCancel)).inRoot(isDialog()).perform(click());
            assertEquals(58, preferences.getInt(PAPER, -1));
            assertPaper(page, 58);
            onView(withId(R.id.printerPaperLayout)).perform(click());
            page.recreate();
            await(page, this::hasPaperChoice);
            assertEquals("打开或重建选项不能自动改动纸宽", 58, preferences.getInt(PAPER, -1));
            capture("printer-settings-paper-choice-restored");
            onView(withText(R.string.printer_paper_80)).inRoot(isDialog()).perform(click());
            assertEquals("重建后的选项仍须交给当前页面即时保存", 80, preferences.getInt(PAPER, -1));
            assertPaper(page, 80);
            onView(withId(R.id.printerPaperLayout)).perform(click());
            page.recreate();
            await(page, this::hasPaperChoice);
            onView(withId(R.id.selectCancel)).inRoot(isDialog()).perform(click());
            assertEquals("重建后取消也不能回退已保存的纸宽", 80, preferences.getInt(PAPER, -1));
            onView(withId(R.id.printerPaperLayout)).perform(click());
            onView(withText(R.string.printer_paper_58)).inRoot(isDialog()).perform(click());
            assertEquals(58, preferences.getInt(PAPER, -1));
            assertPaper(page, 58);
        }
    }

    @Test
    public void autoPrintDefaultsToEnabledAndEachSwitchChangePersistsAcrossRecreationAndReentry() throws Exception {
        assertFalse(preferences.contains(AUTO_PRINT));
        try (ActivityScenario<SettingsActivity> page = open()) {
            page.onActivity(activity -> {
                assertTrue("未配置时保持此前确认后自动打印行为",
                        ((CompoundButton) activity.findViewById(R.id.printModule)).isChecked());
                assertNoPreview(activity);
            });
            onView(withId(R.id.printModule)).perform(click());
            assertFalse("关闭开关后立即保存", preferences.getBoolean(AUTO_PRINT, true));
            page.recreate();
            page.onActivity(activity -> assertFalse(((CompoundButton) activity.findViewById(R.id.printModule)).isChecked()));
            onView(withId(R.id.printModule)).perform(click());
            assertTrue("打开开关后立即保存", preferences.getBoolean(AUTO_PRINT, false));
            page.recreate();
            page.onActivity(activity -> assertTrue(((CompoundButton) activity.findViewById(R.id.printModule)).isChecked()));
        }
        try (ActivityScenario<SettingsActivity> reopened = open()) {
            reopened.onActivity(activity -> assertTrue(((CompoundButton) activity.findViewById(R.id.printModule)).isChecked()));
            onView(withId(R.id.printModule)).perform(click());
            assertFalse(preferences.getBoolean(AUTO_PRINT, true));
        }
        try (ActivityScenario<SettingsActivity> reopened = open()) {
            reopened.onActivity(activity -> assertFalse(((CompoundButton) activity.findViewById(R.id.printModule)).isChecked()));
        }
    }

    @Test
    public void recreatedOrphanProgressDialogIsDismissedWithoutPrintingOrChangingPreferences() throws Exception {
        AtomicInteger connections = new AtomicInteger(), prints = new AtomicInteger();
        Map<String, ?> before = new HashMap<>(preferences.getAll());
        try (ActivityScenario<SettingsActivity> page = open()) {
            page.onActivity(activity -> {
                try {
                    Field presenterField = SettingsActivity.class.getDeclaredField("presenter");
                    presenterField.setAccessible(true);
                    Object presenter = presenterField.get(activity);
                    Method busy = presenter.getClass().getDeclaredMethod("isBusy");
                    busy.setAccessible(true);
                    assertEquals("夹具只允许在没有设备任务时模拟遗留等待窗", false, busy.invoke(presenter));
                    Field deviceField = presenter.getClass().getDeclaredField("device");
                    deviceField.setAccessible(true);
                    Class<?> boundary = deviceField.getType();
                    Object isolatedDevice = Proxy.newProxyInstance(boundary.getClassLoader(),
                            new Class[]{boundary}, (proxy, method, arguments) -> {
                                switch (method.getName()) {
                                    case "list":
                                        return Collections.emptyList();
                                    case "selected":
                                        return null;
                                    case "connect":
                                        connections.incrementAndGet();
                                        return null;
                                    case "print":
                                        prints.incrementAndGet();
                                        return null;
                                    case "toString":
                                        return "孤立等待窗回归的无硬件设备";
                                    default:
                                        throw new AssertionError("意外设备调用：" + method.getName());
                                }
                            });
                    // ViewModel 会跨配置重建保留此替身，潜在的错误恢复也不能触达实体设备。
                    deviceField.set(presenter, isolatedDevice);
                    LoadingDialog orphan = new LoadingDialog(activity.getString(R.string.printer_working));
                    orphan.setCancelable(false);
                    orphan.showNow(activity.getSupportFragmentManager(), "printerProgress");
                    assertNotNull(activity.getSupportFragmentManager().findFragmentByTag("printerProgress"));
                } catch (ReflectiveOperationException failure) {
                    throw new AssertionError("孤立等待窗夹具初始化失败", failure);
                }
            });
            page.recreate();
            await(page, activity -> activity.getSupportFragmentManager().findFragmentByTag("printerProgress") == null
                    && activity.findViewById(R.id.printModule).isEnabled()
                    && activity.findViewById(R.id.printerPaperLayout).isEnabled()
                    && activity.findViewById(R.id.communicationTest).isEnabled()
                    && activity.findViewById(R.id.printTest).isEnabled());
            // 恢复后仍能打开普通配置，取消后不改动任何业务或设备参数。
            onView(withId(R.id.printerPaperLayout)).perform(click());
            onView(withId(R.id.selectCancel)).inRoot(isDialog()).perform(click());
            assertPaper(page, 58);
            assertEquals(0, connections.get());
            assertEquals("遗留等待窗恢复不得重放测试打印", 0, prints.get());
            assertEquals(before, preferences.getAll());
        }
    }

    private ActivityScenario<SettingsActivity> open() {
        return ActivityScenario.launch(new Intent(context, SettingsActivity.class).putExtra("page", "printer"));
    }

    private void assertPaper(ActivityScenario<SettingsActivity> page, int paper) {
        await(page, activity -> {
            String value = ((TextView) activity.findViewById(R.id.printerPaperWidth)).getText().toString();
            return value.contains(Integer.toString(paper)) && value.toLowerCase(java.util.Locale.ROOT).contains("mm");
        });
    }

    private void assertNoPreview(SettingsActivity activity) {
        for (String name : new String[]{"printerPreview", "labelImage"}) {
            int id = activity.getResources().getIdentifier(name, "id", activity.getPackageName());
            View legacy = id == 0 ? null : activity.findViewById(id);
            assertTrue("设置页不再显示标签预览：" + name, legacy == null || legacy.getVisibility() != View.VISIBLE);
        }
    }

    private void assertNoSaveButton(SettingsActivity activity) {
        int legacyId = activity.getResources().getIdentifier("saveSettings", "id", activity.getPackageName());
        assertTrue("打印设置页已即时保存，不应保留底部保存按钮",
                legacyId == 0 || activity.findViewById(legacyId) == null);
    }

    private boolean hasPaperChoice(SettingsActivity activity) {
        for (Fragment fragment : activity.getSupportFragmentManager().getFragments())
            if (fragment.getView() != null && fragment.getArguments() != null
                    && "printerPaper".equals(fragment.getArguments().getString("key")))
                return fragment.getView().findViewById(R.id.selectOptions) != null;
        return false;
    }

    private void await(ActivityScenario<SettingsActivity> page, Predicate<SettingsActivity> condition) {
        long deadline = SystemClock.uptimeMillis() + 10000;
        AtomicBoolean ready = new AtomicBoolean();
        while (SystemClock.uptimeMillis() < deadline) {
            page.onActivity(activity -> ready.set(condition.test(activity)));
            if (ready.get()) return;
            SystemClock.sleep(80);
        }
        fail("打印设置页面未达到预期状态");
    }

    private void capture(String name) throws Exception {
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        File directory = new File(context.getExternalFilesDir(null), "qa");
        assertTrue(directory.isDirectory() || directory.mkdirs());
        Bitmap screenshot = InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();
        assertNotNull("应能采集打印设置截图", screenshot);
        try (FileOutputStream output = new FileOutputStream(new File(directory, name + ".png"))) {
            assertTrue(screenshot.compress(Bitmap.CompressFormat.PNG, 100, output));
        } finally {
            screenshot.recycle();
        }
    }
}
