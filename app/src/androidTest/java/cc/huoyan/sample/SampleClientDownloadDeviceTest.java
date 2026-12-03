package cc.huoyan.sample;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.widget.TextView;

import androidx.fragment.app.Fragment;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import cc.huoyan.sample.common.LocalePreference;
import cc.huoyan.sample.ui.MaintenanceActivity;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static org.junit.Assert.*;

/**
 * 安装入口和目标包名回归；不下载服务器文件，不启动安装器，不写业务资料。
 */
@RunWith(AndroidJUnit4.class)
public final class SampleClientDownloadDeviceTest {
    private final Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();

    @Test
    public void clientAndSdkConfirmationsRemainSeparateInBothLanguagesAndCancelDoesNotDownload() throws Exception {
        try (LanguageBackup language = new LanguageBackup()) {
            Map<String, Long> before = cacheFiles();
            for (String mode : new String[]{"zh", "en"}) {
                language.select(mode);
                try (ActivityScenario<MaintenanceActivity> page = ActivityScenario.launch(MaintenanceActivity.class)) {
                    page.onActivity(activity -> {
                        assertEquals(activity.getString(R.string.land_install_client),
                                ((TextView) ((android.view.ViewGroup) activity.findViewById(R.id.maintenanceClient))
                                        .getChildAt(0)).getText().toString());
                        assertTrue(activity.findViewById(R.id.maintenanceClient).isShown());
                        assertTrue(activity.findViewById(R.id.maintenanceClient).isClickable());
                    });
                    onView(withId(R.id.maintenanceClient)).perform(click());
                    page.onActivity(activity -> {
                        Fragment dialog = activity.getSupportFragmentManager().findFragmentByTag("confirm");
                        assertNotNull(dialog);
                        String text = ((TextView) dialog.requireView().findViewById(R.id.textView)).getText().toString();
                        assertTrue(text.contains("http://f.huoyan.cc/apk/sample_app_lastest.apk"));
                        assertFalse(text.contains("object_sdk_lastest.apk"));
                    });
                    SampleNavigationDeviceTest.capture("sample-client-download-confirm-" + mode);
                    onView(withId(R.id.cancel)).inRoot(isDialog()).perform(click());
                    page.onActivity(activity -> {
                        assertNull(activity.getSupportFragmentManager().findFragmentByTag("confirm"));
                        assertNull(activity.getSupportFragmentManager().findFragmentByTag("work"));
                    });
                    onView(withId(R.id.maintenanceSdk)).perform(click());
                    page.onActivity(activity -> {
                        Fragment dialog = activity.getSupportFragmentManager().findFragmentByTag("confirm");
                        assertNotNull(dialog);
                        String text = ((TextView) dialog.requireView().findViewById(R.id.textView)).getText().toString();
                        assertTrue(text.contains(MaintenanceActivity.SDK_APK_URL));
                        assertFalse(text.contains("sample_app_lastest.apk"));
                    });
                    onView(withId(R.id.cancel)).inRoot(isDialog()).perform(click());
                }
            }
            assertEquals("取消确认不应创建或替换安装缓存", before, cacheFiles());
        }
    }

    @Test
    public void realArchivesAreValidatedAgainstTheSelectedTargetPackage() throws Exception {
        File directory = new File(app.getCacheDir(), "qa-install-target-" + UUID.randomUUID());
        assertTrue(directory.mkdir());
        try (ActivityScenario<MaintenanceActivity> page = ActivityScenario.launch(MaintenanceActivity.class)) {
            MaintenanceActivity[] activity = {null};
            page.onActivity(value -> activity[0] = value);
            Object client = target("CLIENT"), sdk = target("SDK");
            File clientApk = copy(app.getApplicationInfo().sourceDir, new File(directory, "client.apk"));
            File testApk = copy(InstrumentationRegistry.getInstrumentation().getContext().getApplicationInfo().sourceDir,
                    new File(directory, "different-package.apk"));
            validate(activity[0], clientApk, client);
            expectInvalid(activity[0], testApk, client, R.string.receipt_client_invalid_apk);
            expectInvalid(activity[0], clientApk, sdk, R.string.receipt_sdk_invalid_apk);
            try {
                String sdkSource = app.getPackageManager().getApplicationInfo("cc.huoyan", 0).sourceDir;
                File sdkApk = copy(sdkSource, new File(directory, "sdk.apk"));
                validate(activity[0], sdkApk, sdk);
                expectInvalid(activity[0], sdkApk, client, R.string.receipt_client_invalid_apk);
            } catch (PackageManager.NameNotFoundException ignored) {
                // 无真实 SDK 的设备仍检查 App 与测试 APK，不安装 SDK 或伪造包名。
            }
        } finally {
            File[] files = directory.listFiles();
            if (files != null) for (File file : files) assertTrue(file.delete());
            assertTrue(directory.delete());
        }
    }

    @Test
    public void pendingClientInstallSurvivesRecreationWithoutBecomingSdkInstall() throws Exception {
        try (ActivityScenario<MaintenanceActivity> page = ActivityScenario.launch(MaintenanceActivity.class)) {
            page.onActivity(activity -> set(activity, "pendingApk", target("CLIENT")));
            page.recreate();
            page.onActivity(activity -> {
                assertEquals("CLIENT", ((Enum<?>) get(activity, "pendingApk")).name());
                assertFalse((Boolean) get(activity, "awaitingPermission"));
                assertNull(activity.getSupportFragmentManager().findFragmentByTag("work"));
                set(activity, "pendingApk", null);
            });
        }
    }

    private Map<String, Long> cacheFiles() {
        Map<String, Long> files = new HashMap<>();
        File[] entries = new File(app.getCacheDir(), "sdk-install").listFiles();
        if (entries != null) for (File file : entries) files.put(file.getName(), file.length());
        return files;
    }

    private static File copy(String source, File destination) throws IOException {
        try (FileInputStream input = new FileInputStream(source);
             FileOutputStream output = new FileOutputStream(destination)) {
            byte[] bytes = new byte[32768];
            int count;
            while ((count = input.read(bytes)) != -1) output.write(bytes, 0, count);
        }
        return destination;
    }

    private static Object target(String name) {
        try {
            Class<?> type = Class.forName(MaintenanceActivity.class.getName() + "$InstallTarget");
            for (Object value : type.getEnumConstants())
                if (((Enum<?>) value).name().equals(name)) return value;
            throw new AssertionError("缺少安装目标：" + name);
        } catch (ClassNotFoundException error) {
            throw new AssertionError(error);
        }
    }

    private static void validate(MaintenanceActivity activity, File file, Object target) throws Exception {
        Method method = MaintenanceActivity.class.getDeclaredMethod("validateApk", File.class, target.getClass());
        method.setAccessible(true);
        try {
            method.invoke(activity, file, target);
        } catch (InvocationTargetException error) {
            if (error.getCause() instanceof Exception) throw (Exception) error.getCause();
            throw new AssertionError(error.getCause());
        }
    }

    private static void expectInvalid(MaintenanceActivity activity, File file, Object target, int message) throws Exception {
        try {
            validate(activity, file, target);
            fail("不同包名的 APK 不应交给当前安装入口");
        } catch (IOException expected) {
            assertEquals(activity.getString(message), expected.getMessage());
        }
    }

    private static Object get(MaintenanceActivity activity, String name) {
        try {
            Field field = MaintenanceActivity.class.getDeclaredField(name);
            field.setAccessible(true);
            return field.get(activity);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    private static void set(MaintenanceActivity activity, String name, Object value) {
        try {
            Field field = MaintenanceActivity.class.getDeclaredField(name);
            field.setAccessible(true);
            field.set(activity, value);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    private final class LanguageBackup implements AutoCloseable {
        private final SharedPreferences preferences = app.getSharedPreferences("sample_language", Context.MODE_PRIVATE);
        private final Map<String, ?> saved = new HashMap<>(preferences.getAll());
        private final String original = LocalePreference.get(app);

        void select(String mode) {
            InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> LocalePreference.set(app, mode));
        }

        @Override
        public void close() {
            select(original);
            SharedPreferences.Editor editor = preferences.edit().clear();
            for (Map.Entry<String, ?> entry : saved.entrySet()) {
                Object value = entry.getValue();
                if (value instanceof String) editor.putString(entry.getKey(), (String) value);
                else if (value instanceof Boolean)
                    editor.putBoolean(entry.getKey(), (Boolean) value);
                else if (value instanceof Integer) editor.putInt(entry.getKey(), (Integer) value);
                else if (value instanceof Long) editor.putLong(entry.getKey(), (Long) value);
                else if (value instanceof Float) editor.putFloat(entry.getKey(), (Float) value);
                else if (value instanceof Set)
                    editor.putStringSet(entry.getKey(), new HashSet<>((Set<String>) value));
            }
            assertTrue("必须恢复原始语言偏好", editor.commit());
        }
    }
}
