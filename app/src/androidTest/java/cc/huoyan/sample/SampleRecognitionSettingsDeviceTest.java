package cc.huoyan.sample;

import android.app.Instrumentation;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Rect;
import android.os.Build;
import android.os.SystemClock;
import android.view.View;
import android.widget.CheckedTextView;
import android.widget.TextView;

import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import cc.huoyan.sample.common.LocalePreference;
import cc.huoyan.sample.data.RecognitionSettings;
import cc.huoyan.sample.sdk.SampleSdk;
import cc.huoyan.sample.sdk.SdkMonitor;
import cc.huoyan.sample.ui.MaintenanceActivity;
import cc.huoyan.sdk.client.HuoyanSdkClient;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.pressBack;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * 识别次数只验证本机设置；独立恢复三个设备键和语言键，不接触相机、电子秤或真实 SDK。
 */
@RunWith(AndroidJUnit4.class)
public final class SampleRecognitionSettingsDeviceTest {
    private static final String FACE = "face_recognition_confirmations";
    private static final String SAMPLE = "sample_recognition_confirmations";
    private static final String REVISION = "sample_face_revision";
    private static final String FACE_CHOICE = "sampleFaceConfirmations";
    private static final String SAMPLE_CHOICE = "sampleDishConfirmations";
    private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
    private final AtomicInteger sdkCalls = new AtomicInteger();
    private Context context;
    private SharedPreferences devices;
    private SharedPreferences language;
    private Map<String, Object> savedDevices;
    private Map<String, Object> savedLanguage;
    private SampleSdk originalSdk;
    private SdkMonitor originalMonitor;
    private boolean replacedRuntime;

    @Before
    public void isolateOnlySettingKeysAndSdkPolling() throws Exception {
        SampleFaceUiFixture.settle();
        SampleApplication app = SampleApplication.getInstance();
        app.devices.submit(() -> {
        }).get(10, TimeUnit.SECONDS);
        context = instrumentation.getTargetContext();
        devices = context.getSharedPreferences("sample_devices", Context.MODE_PRIVATE);
        language = context.getSharedPreferences("sample_language", Context.MODE_PRIVATE);
        savedDevices = snapshot(devices, FACE, SAMPLE, REVISION);
        savedLanguage = snapshot(language, "mode");
        assertTrue(devices.edit().remove(FACE).remove(SAMPLE).remove(REVISION).commit());
        LocalePreference.set(context, "zh");
        SampleSdk isolatedSdk = new SampleSdk(context);
        HuoyanSdkClient client = (HuoyanSdkClient) Proxy.newProxyInstance(HuoyanSdkClient.class.getClassLoader(),
                new Class<?>[]{HuoyanSdkClient.class}, (proxy, method, arguments) -> {
                    if ("toString".equals(method.getName())) return "识别次数设置的无网络客户端";
                    sdkCalls.incrementAndGet();
                    Class<?> type = method.getReturnType();
                    if (type == boolean.class) return false;
                    if (type == int.class) return 0;
                    if (type == long.class) return 0L;
                    return null;
                });
        setField(isolatedSdk, "client", client);
        setField(isolatedSdk, "endpoint", isolatedSdk.endpoint());
        setField(isolatedSdk, "localAidl", devices.getBoolean("sdk_local_aidl", false) && Build.VERSION.SDK_INT >= 27);
        instrumentation.runOnMainSync(() -> {
            originalSdk = app.sdk;
            originalMonitor = app.sdkState;
            SdkMonitor monitor = new SdkMonitor();
            // 设置页原有 LiveData 观察仍保留，但本测试不启动授权轮询或外部连接。
            setField(monitor, "running", true);
            app.sdk = isolatedSdk;
            app.sdkState = monitor;
            replacedRuntime = true;
        });
    }

    @After
    public void restoreOnlySettingKeysAndRuntime() throws Exception {
        try {
            SampleFaceUiFixture.settle();
            SampleApplication.getInstance().devices.submit(() -> {
            }).get(10, TimeUnit.SECONDS);
        } finally {
            if (replacedRuntime) instrumentation.runOnMainSync(() -> {
                SampleApplication app = SampleApplication.getInstance();
                app.sdk = originalSdk;
                app.sdkState = originalMonitor;
            });
            if (savedDevices != null) restore(devices, savedDevices, FACE, SAMPLE, REVISION);
            if (savedLanguage != null) {
                restore(language, savedLanguage, "mode");
                LocalePreference.set(context, LocalePreference.get(context));
                // 首次未设置语言时，恢复资源后再移除测试产生的默认键。
                restore(language, savedLanguage, "mode");
            }
        }
        assertEquals("识别次数设置不得调用 SDK、激活或识别接口", 0, sdkCalls.get());
    }

    @Test
    public void defaultsAreThreeAndBrowsingDoesNotPersistDefaults() {
        assertEquals(3, RecognitionSettings.faceConfirmations());
        assertEquals(3, RecognitionSettings.sampleConfirmations());
        try (ActivityScenario<MaintenanceActivity> page = ActivityScenario.launch(MaintenanceActivity.class)) {
            assertRows(page, 3, 3);
            openChoice(page, R.id.recognitionSettingsFace, FACE_CHOICE, 3);
            cancelChoice();
            openChoice(page, R.id.recognitionSettingsSample, SAMPLE_CHOICE, 3);
            cancelChoice();
            page.recreate();
            assertRows(page, 3, 3);
        }
        try (ActivityScenario<MaintenanceActivity> page = ActivityScenario.launch(MaintenanceActivity.class)) {
            assertRows(page, 3, 3);
        }
        assertFalse(devices.contains(FACE));
        assertFalse(devices.contains(SAMPLE));
        assertFalse("浏览默认值不应使本批身份失效", devices.contains(REVISION));
    }

    @Test
    public void choicesPersistImmediatelyAndSurviveRecreationAndReentry() {
        assertTrue(devices.edit().putInt(REVISION, 41).commit());
        try (ActivityScenario<MaintenanceActivity> page = ActivityScenario.launch(MaintenanceActivity.class)) {
            openChoice(page, R.id.recognitionSettingsFace, FACE_CHOICE, 3);
            choose(page, 5);
            assertEquals(5, devices.getInt(FACE, -1));
            assertEquals(42, devices.getInt(REVISION, -1));
            assertFalse("修改人脸次数不能顺便写入菜品默认值", devices.contains(SAMPLE));
            assertRows(page, 5, 3);
            openChoice(page, R.id.recognitionSettingsSample, SAMPLE_CHOICE, 3);
            choose(page, 2);
            assertEquals(2, devices.getInt(SAMPLE, -1));
            assertEquals("菜品次数不改变人脸身份版本", 42, devices.getInt(REVISION, -1));
            assertRows(page, 5, 2);
            page.recreate();
            assertRows(page, 5, 2);
            openChoice(page, R.id.recognitionSettingsFace, FACE_CHOICE, 5);
            choose(page, 5);
            assertEquals("重复选择当前值不应使身份再次失效", 42, devices.getInt(REVISION, -1));
        }
        try (ActivityScenario<MaintenanceActivity> page = ActivityScenario.launch(MaintenanceActivity.class)) {
            assertRows(page, 5, 2);
        }
        assertEquals(5, RecognitionSettings.faceConfirmations());
        assertEquals(2, RecognitionSettings.sampleConfirmations());
        assertEquals(42, devices.getInt(REVISION, -1));
    }

    @Test
    public void cancellingRestoredChoicesNeverWritesSettings() {
        assertTrue(devices.edit().putInt(FACE, 5).putInt(SAMPLE, 2).putInt(REVISION, 17).commit());
        Map<String, Object> before = snapshot(devices, FACE, SAMPLE, REVISION);
        try (ActivityScenario<MaintenanceActivity> page = ActivityScenario.launch(MaintenanceActivity.class)) {
            openChoice(page, R.id.recognitionSettingsFace, FACE_CHOICE, 5);
            page.recreate();
            assertChoice(page, FACE_CHOICE, 5);
            cancelRestoredChoice(page);
            assertEquals(before, snapshot(devices, FACE, SAMPLE, REVISION));
            openChoice(page, R.id.recognitionSettingsSample, SAMPLE_CHOICE, 2);
            page.recreate();
            assertChoice(page, SAMPLE_CHOICE, 2);
            awaitDialogReady(page);
            onView(withId(R.id.selectCancel)).inRoot(isDialog()).perform(pressBack());
            awaitChoiceClosed(page);
            assertRows(page, 5, 2);
            assertEquals(before, snapshot(devices, FACE, SAMPLE, REVISION));
        }
    }

    @Test
    public void invalidStoredValuesFallBackAndSettersRejectWithoutWriting() {
        for (int invalid : new int[]{Integer.MIN_VALUE, -1, 0, 11, Integer.MAX_VALUE}) {
            assertTrue(devices.edit().putInt(FACE, invalid).putInt(SAMPLE, invalid).putInt(REVISION, 29).commit());
            Map<String, Object> before = snapshot(devices, FACE, SAMPLE, REVISION);
            assertEquals(3, RecognitionSettings.faceConfirmations());
            assertEquals(3, RecognitionSettings.sampleConfirmations());
            expectRejected(() -> RecognitionSettings.setFaceConfirmations(invalid));
            expectRejected(() -> RecognitionSettings.setSampleConfirmations(invalid));
            assertEquals("读取回退及被拒绝的设置都不得改写持久值", before, snapshot(devices, FACE, SAMPLE, REVISION));
        }
        assertTrue(devices.edit().putString(FACE, "非法次数").putBoolean(SAMPLE, true).commit());
        Map<String, Object> before = snapshot(devices, FACE, SAMPLE, REVISION);
        try (ActivityScenario<MaintenanceActivity> page = ActivityScenario.launch(MaintenanceActivity.class)) {
            assertRows(page, 3, 3);
            page.recreate();
            assertRows(page, 3, 3);
        }
        assertEquals(before, snapshot(devices, FACE, SAMPLE, REVISION));
    }

    private void assertRows(ActivityScenario<MaintenanceActivity> page, int face, int sample) {
        page.onActivity(activity -> {
            View faceRow = activity.findViewById(R.id.recognitionSettingsFace);
            View sampleRow = activity.findViewById(R.id.recognitionSettingsSample);
            assertNotNull(faceRow);
            assertNotNull(sampleRow);
            assertEquals(activity.getString(R.string.sample_recognition_settings_face),
                    ((TextView) faceRow.findViewById(R.id.recognitionSettingLabel)).getText().toString());
            assertEquals(activity.getString(R.string.sample_recognition_settings_sample),
                    ((TextView) sampleRow.findViewById(R.id.recognitionSettingLabel)).getText().toString());
            assertEquals(activity.getString(R.string.sample_recognition_settings_count, face),
                    ((TextView) faceRow.findViewById(R.id.recognitionSettingValue)).getText().toString());
            assertEquals(activity.getString(R.string.sample_recognition_settings_count, sample),
                    ((TextView) sampleRow.findViewById(R.id.recognitionSettingValue)).getText().toString());
        });
    }

    private void openChoice(ActivityScenario<MaintenanceActivity> page, int row, String key, int selected) {
        onView(withId(row)).perform(scrollTo(), click());
        assertChoice(page, key, selected);
    }

    private void assertChoice(ActivityScenario<MaintenanceActivity> page, String key, int selected) {
        instrumentation.waitForIdleSync();
        page.onActivity(activity -> {
            Fragment dialog = activity.getSupportFragmentManager().findFragmentByTag("selectOption");
            assertNotNull(dialog);
            assertEquals(key, dialog.requireArguments().getString("key"));
            assertEquals(String.valueOf(selected), dialog.requireArguments().getString("selected"));
            assertEquals(10, dialog.requireArguments().getStringArrayList("values").size());
            RecyclerView options = dialog.requireView().findViewById(R.id.selectOptions);
            assertEquals(10, options.getAdapter().getItemCount());
            RecyclerView.ViewHolder holder = options.findViewHolderForAdapterPosition(selected - 1);
            assertNotNull("当前次数应滚动到可见区域", holder);
            assertTrue(((CheckedTextView) holder.itemView).isChecked());
        });
    }

    private void choose(ActivityScenario<MaintenanceActivity> page, int count) {
        page.onActivity(activity -> {
            Fragment dialog = activity.getSupportFragmentManager().findFragmentByTag("selectOption");
            RecyclerView options = dialog.requireView().findViewById(R.id.selectOptions);
            options.scrollToPosition(count - 1);
        });
        instrumentation.waitForIdleSync();
        onView(withText(context.getString(R.string.sample_recognition_settings_count, count))).inRoot(isDialog()).perform(click());
        instrumentation.waitForIdleSync();
    }

    private void cancelChoice() {
        onView(withId(R.id.selectCancel)).inRoot(isDialog()).perform(click());
        instrumentation.waitForIdleSync();
    }

    private void cancelRestoredChoice(ActivityScenario<MaintenanceActivity> page) {
        awaitDialogReady(page);
        page.onActivity(activity -> {
            Fragment dialog = activity.getSupportFragmentManager().findFragmentByTag("selectOption");
            assertNotNull(dialog);
            // 重建回归验证真实取消按钮回调；触摸路径由其他用例覆盖，不依赖窗口入场动画坐标。
            assertTrue(dialog.requireView().findViewById(R.id.selectCancel).performClick());
        });
        awaitChoiceClosed(page);
    }

    private void awaitDialogReady(ActivityScenario<MaintenanceActivity> page) {
        long deadline = SystemClock.uptimeMillis() + 5000;
        Rect previous = null;
        int stable = 0;
        while (SystemClock.uptimeMillis() < deadline) {
            boolean[] ready = {false};
            Rect bounds = new Rect();
            page.onActivity(activity -> {
                Fragment fragment = activity.getSupportFragmentManager().findFragmentByTag("selectOption");
                if (!(fragment instanceof DialogFragment)) return;
                DialogFragment dialog = (DialogFragment) fragment;
                if (dialog.getDialog() == null || dialog.getDialog().getWindow() == null || dialog.getView() == null)
                    return;
                View decor = dialog.getDialog().getWindow().getDecorView();
                View cancel = dialog.requireView().findViewById(R.id.selectCancel);
                ready[0] = decor.hasWindowFocus() && decor.isShown() && !decor.isLayoutRequested()
                        && cancel.isLaidOut() && !cancel.isLayoutRequested() && cancel.getGlobalVisibleRect(bounds);
            });
            stable = ready[0] && bounds.equals(previous) ? stable + 1 : 0;
            if (stable >= 2) return;
            previous = ready[0] ? bounds : null;
            SystemClock.sleep(50);
        }
        fail("重建后的次数弹窗未取得焦点或完成稳定布局");
    }

    private void awaitChoiceClosed(ActivityScenario<MaintenanceActivity> page) {
        long deadline = SystemClock.uptimeMillis() + 5000;
        while (SystemClock.uptimeMillis() < deadline) {
            boolean[] closed = {false};
            page.onActivity(activity -> closed[0] = activity.getSupportFragmentManager().findFragmentByTag("selectOption") == null);
            if (closed[0]) return;
            SystemClock.sleep(50);
        }
        page.onActivity(activity -> assertNull("取消按钮或返回键应关闭重建后的次数选择弹窗",
                activity.getSupportFragmentManager().findFragmentByTag("selectOption")));
    }

    private static void expectRejected(Runnable update) {
        try {
            update.run();
            fail("越界次数必须拒绝保存");
        } catch (IllegalArgumentException expected) {
            assertFalse(expected.getMessage().isEmpty());
        }
    }

    private static Map<String, Object> snapshot(SharedPreferences preferences, String... keys) {
        Map<String, ?> all = preferences.getAll();
        Map<String, Object> result = new HashMap<>();
        for (String key : keys) if (all.containsKey(key)) result.put(key, all.get(key));
        return result;
    }

    private static void restore(SharedPreferences preferences, Map<String, Object> snapshot, String... keys) {
        SharedPreferences.Editor editor = preferences.edit();
        for (String key : keys) {
            editor.remove(key);
            Object value = snapshot.get(key);
            if (value instanceof Integer) editor.putInt(key, (Integer) value);
            else if (value instanceof String) editor.putString(key, (String) value);
            else if (value instanceof Boolean) editor.putBoolean(key, (Boolean) value);
            else if (value instanceof Long) editor.putLong(key, (Long) value);
            else if (value instanceof Float) editor.putFloat(key, (Float) value);
            else if (value instanceof Set) {
                Set<String> copy = new HashSet<>();
                for (Object item : (Set<?>) value) copy.add((String) item);
                editor.putStringSet(key, copy);
            } else if (value != null) throw new AssertionError("不支持恢复的设置类型：" + key);
        }
        assertTrue("识别次数测试必须恢复原偏好", editor.commit());
    }

    private static void setField(Object owner, String name, Object value) {
        try {
            Field field = owner.getClass().getDeclaredField(name);
            field.setAccessible(true);
            field.set(owner, value);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError("识别次数设置夹具初始化失败", failure);
        }
    }
}
