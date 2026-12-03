package cc.huoyan.sample;

import android.Manifest;
import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.SystemClock;
import android.widget.CompoundButton;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import cc.huoyan.sample.data.SPManager;
import cc.huoyan.sample.data.SampleStore;
import cc.huoyan.sample.device.camera.CameraController;
import cc.huoyan.sample.device.camera.CameraFrame;
import cc.huoyan.sample.domain.SampleStaff;
import cc.huoyan.sample.ui.CatalogActivity;
import cc.huoyan.sample.ui.DeviceSettingsActivity;
import cc.huoyan.sample.ui.FaceActivity;
import cc.huoyan.sample.ui.MaintenanceActivity;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.closeSoftKeyboard;
import static androidx.test.espresso.action.ViewActions.replaceText;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.assertion.ViewAssertions.doesNotExist;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.Visibility;
import static androidx.test.espresso.matcher.ViewMatchers.isChecked;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.isEnabled;
import static androidx.test.espresso.matcher.ViewMatchers.withEffectiveVisibility;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

/**
 * 人脸设置和人员管理使用独立数据库；学习入口拦截在导航处，不采集私照或调用真实 SDK。
 */
@RunWith(AndroidJUnit4.class)
public final class SampleFaceSettingsDeviceTest {
    private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
    private Context context;
    private SampleStore fixture;
    private SharedPreferences preferences;
    private SampleFaceUiFixture isolated;
    private SampleFaceUiFixture.SdkConnectionGuard sdkGuard;

    @Before
    public void isolateDataAndPreferences() throws Exception {
        isolated = new SampleFaceUiFixture();
        context = isolated.context;
        fixture = isolated.store;
        preferences = isolated.preferences;
        sdkGuard = isolated.sdkGuard;
    }

    @After
    public void restoreDataAndPreferences() throws Exception {
        if (isolated != null) isolated.close();
    }

    @Test
    public void switchDefaultsOffSurvivesRecreationAndKeepsPersonnelAndSampleLinks() throws Exception {
        long staffId = fixture.putEntry("staff", "测试留样人").id;
        SampleStaff originalStaff = fixture.staff(staffId);
        String connection = SampleApplication.getInstance().sdk.connectionKey();
        fixture.updateStaffFace(staffId, 431, connection);
        SampleStore.Entry dish = fixture.putEntry("dish", "测试菜品");
        fixture.rememberLearned(SampleApplication.getInstance().sdk.endpoint(), dish.clazz, 432);
        try (ActivityScenario<MaintenanceActivity> page = ActivityScenario.launch(MaintenanceActivity.class)) {
            onView(withId(R.id.maintenanceFaceSwitch)).check(matches(not(isChecked())));
            assertFalse("首次浏览不应把默认关闭误记为一次设置变更", preferences.contains("sample_face_revision"));
            page.recreate();
            assertRevision(false, 0);
            onView(withId(R.id.maintenanceFaceSwitch)).perform(click());
            assertRevision(true, 1);
            page.recreate();
            onView(withId(R.id.maintenanceFaceSwitch)).check(matches(isChecked()));
            assertRevision(true, 1);
            onView(withId(R.id.maintenanceFaceSwitch)).perform(click());
            assertRevision(false, 2);
            page.recreate();
            onView(withId(R.id.maintenanceFaceSwitch)).check(matches(not(isChecked())));
            assertRevision(false, 2);
        }
        SampleStaff retained = fixture.staff(staffId);
        assertNotNull(retained);
        assertEquals(originalStaff.personId, retained.personId);
        assertEquals("测试留样人", retained.name);
        assertTrue(retained.active);
        assertEquals(431, retained.faceUid);
        assertEquals(connection, retained.faceEndpoint);
        assertEquals(1, fixture.learnedCount(SampleApplication.getInstance().sdk.endpoint(), dish.clazz));
        assertEquals("开关操作只更新本地偏好，不应连接 SDK", 0, sdkGuard.connections());
    }

    @Test
    @SdkSuppress(minSdkVersion = 26)
    public void staffFiltersEditingAndLearningNavigationKeepTheSelectedIdentity() throws Exception {
        assertTrue(preferences.edit().putString("chef", "测试在职人员").putString("operator", "测试在职人员").commit());
        long activeId = fixture.putEntry("staff", "测试在职人员").id;
        long personId = fixture.staff(activeId).personId;
        fixture.putEntry("staff", "另一位在职人员");
        long inactiveId = fixture.putEntry("staff", "测试停用人员").id;
        fixture.setStaffActive(inactiveId, false);
        try (ActivityScenario<CatalogActivity> page = ActivityScenario.launch(
                new Intent(context, CatalogActivity.class).putExtra("kind", "staff"))) {
            rows(page, 3);
            selectFilter(R.string.sample_face_staff_inactive);
            rows(page, 1);
            onView(withId(R.id.entryName)).check(matches(withText("测试停用人员")));
            onView(withId(R.id.entryAction)).check(matches(not(isEnabled())));
            onView(withText(containsString("设为默认"))).check(doesNotExist());
            selectFilter(R.string.sample_face_staff_active);
            rows(page, 2);
            onView(withId(R.id.managementSearch)).perform(replaceText("测试在职"), closeSoftKeyboard());
            rows(page, 1);
            onView(withText(containsString("设为默认"))).check(doesNotExist());
            page.onActivity(activity -> assertFalse("即使旧偏好同名，人员状态也不能展示默认角色",
                    ((TextView) activity.findViewById(R.id.entryInfo)).getText().toString().contains("默认")));
            onView(withId(R.id.entryEdit)).perform(click());
            onView(withId(R.id.entryStaffActive)).check(matches(isChecked()));
            onView(withId(R.id.entryInput)).perform(replaceText("测试改名人员"), closeSoftKeyboard());
            onView(withId(R.id.entrySave)).perform(click());
            rows(page, 0);
            onView(withId(R.id.managementSearch)).perform(replaceText("测试改名"), closeSoftKeyboard());
            rows(page, 1);
            SampleStaff renamed = fixture.staff(activeId);
            assertEquals(personId, renamed.personId);
            assertEquals("测试改名人员", renamed.name);
            assertEquals(activeId, fixture.staffList("测试改名", true).get(0).id);
            assertEquals("人员改名不应同步旧厨师偏好", "测试在职人员", preferences.getString("chef", ""));
            assertEquals("人员改名不应同步旧留样人偏好", "测试在职人员", preferences.getString("operator", ""));
            page.recreate();
            rows(page, 1);
            onView(withId(R.id.managementSearch)).check(matches(withText("测试改名")));
            onView(withId(R.id.managementPricing)).check(matches(withText(R.string.sample_face_staff_active)));
            onView(withText(containsString("设为默认"))).check(doesNotExist());
            page.onActivity(activity -> {
                assertNull("人员管理不应再展示默认角色选择",
                        activity.getSupportFragmentManager().findFragmentByTag("staffDefault"));
                String info = ((TextView) activity.findViewById(R.id.entryInfo)).getText().toString();
                assertFalse("人员状态不再展示默认厨师或留样人", info.contains("默认"));
            });

            // 拦截学习页导航，验证人员参数，不打开会自动读取样本的人脸页面。
            AtomicReference<Intent> learning = new AtomicReference<>();
            Instrumentation.ActivityMonitor monitor = new Instrumentation.ActivityMonitor() {
                @Override
                public Instrumentation.ActivityResult onStartActivity(Intent intent) {
                    if (intent.getComponent() != null && FaceActivity.class.getName().equals(intent.getComponent().getClassName())) {
                        learning.set(new Intent(intent));
                        return new Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null);
                    }
                    return null;
                }
            };
            instrumentation.addMonitor(monitor);
            try {
                onView(withId(R.id.entryAction)).perform(click());
                instrumentation.waitForIdleSync();
                assertNotNull("人脸学习应打开所选人员的学习页", learning.get());
                assertEquals(FaceActivity.ENROLL, learning.get().getStringExtra(FaceActivity.MODE));
                assertEquals(activeId, learning.get().getLongExtra(FaceActivity.STAFF_ID, 0));
                onView(withId(R.id.managementList)).check(matches(isDisplayed()));
            } finally {
                instrumentation.removeMonitor(monitor);
            }
            onView(withId(R.id.entryEdit)).perform(click());
            onView(withId(R.id.entryStaffActive)).perform(click());
            onView(withId(R.id.entrySave)).perform(click());
            rows(page, 0);
            SampleStaff disabled = fixture.staff(activeId);
            assertEquals(personId, disabled.personId);
            assertFalse(disabled.active);
            assertEquals("停用人员不应清理旧厨师偏好", "测试在职人员", preferences.getString("chef", ""));
            assertEquals("停用人员不应清理旧留样人偏好", "测试在职人员", preferences.getString("operator", ""));
            selectFilter(R.string.sample_face_staff_inactive);
            rows(page, 1);
            onView(withId(R.id.entryName)).check(matches(withText("测试改名人员")));
            onView(withId(R.id.entryAction)).check(matches(not(isEnabled())));
        }
        assertEquals("管理人员及学习导航不应向 SDK 发送请求", 0, sdkGuard.connections());
    }

    @Test
    public void faceCameraRoleSurvivesRecreationWithoutCropBoxOrSdkConnection() throws Exception {
        assumeTrue("只在已授权的设备浏览真实预览，不修改权限", context.checkSelfPermission(Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED);
        CameraController camera = CameraController.getInstance();
        String listener = "qa-face-settings-" + UUID.randomUUID();
        CountDownLatch firstFrame = new CountDownLatch(1);
        AtomicReference<CameraFrame> actual = new AtomicReference<>();
        try (ActivityScenario<DeviceSettingsActivity> page = ActivityScenario.launch(new Intent(context,
                DeviceSettingsActivity.class).putExtra("page", "camera"))) {
            onView(withId(R.id.settingsFaceRole)).perform(click());
            onView(withId(R.id.settingsConfigHint)).check(matches(withText(R.string.sample_face_camera_hint)));
            onView(withId(R.id.settingsRecognizeArea)).check(matches(withEffectiveVisibility(Visibility.GONE)));
            String crop = SPManager.getInstance().getString(SPManager.SP_RECOGNIZE_AREA, "");
            camera.addListener(listener, frame -> {
                actual.set(frame);
                firstFrame.countDown();
            });
            // 无可用相机时仍检查配置；有真实帧时额外验证首帧不会恢复裁剪框。
            if (firstFrame.await(3, TimeUnit.SECONDS)) {
                assertTrue(actual.get().getWidth() > 0 && actual.get().getHeight() > 0);
                instrumentation.waitForIdleSync();
                onView(withId(R.id.settingsPreviewEmpty)).check(matches(withEffectiveVisibility(Visibility.GONE)));
                onView(withId(R.id.settingsRecognizeArea)).check(matches(withEffectiveVisibility(Visibility.GONE)));
            }
            page.recreate();
            settle();
            onView(withId(R.id.settingsConfigHint)).check(matches(withText(R.string.sample_face_camera_hint)));
            onView(withId(R.id.settingsRecognizeArea)).check(matches(withEffectiveVisibility(Visibility.GONE)));
            page.onActivity(activity -> assertEquals(SPManager.getInstance().getBoolean("face_mirror"),
                    ((CompoundButton) activity.findViewById(R.id.settingsMirror)).isChecked()));
            assertEquals("人脸预览不应重写物料识别区域", crop,
                    SPManager.getInstance().getString(SPManager.SP_RECOGNIZE_AREA, ""));
        } finally {
            camera.removeListener(listener);
        }
        assertEquals("相机设置只提供预览，不应自动调用 SDK", 0, sdkGuard.connections());
    }

    private void assertRevision(boolean enabled, int revision) {
        assertEquals(enabled, SPManager.getInstance().getBoolean("sample_face_enabled"));
        assertEquals(revision, SPManager.getInstance().getInt("sample_face_revision", 0));
    }

    private void selectFilter(int label) {
        onView(withId(R.id.managementPricing)).perform(click());
        onView(withText(label)).inRoot(isDialog()).perform(click());
    }

    private void rows(ActivityScenario<?> page, int expected) throws Exception {
        long until = SystemClock.elapsedRealtime() + 10000;
        AtomicInteger actual = new AtomicInteger(-1);
        do {
            settle();
            page.onActivity(activity -> {
                RecyclerView list = activity.findViewById(R.id.managementList);
                actual.set(list.getAdapter() == null ? -1 : list.getAdapter().getItemCount());
            });
            if (actual.get() == expected) return;
            Thread.sleep(100);
        } while (SystemClock.elapsedRealtime() < until);
        assertEquals("人员列表应按当前搜索和状态刷新", expected, actual.get());
    }

    private void settle() throws Exception {
        SampleFaceUiFixture.settle();
    }
}
