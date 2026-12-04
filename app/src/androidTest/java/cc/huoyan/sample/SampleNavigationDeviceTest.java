package cc.huoyan.sample;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.TextView;
import android.util.Xml;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import cc.huoyan.sample.ui.*;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.xmlpull.v1.XmlSerializer;

import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.TimeUnit;

import static androidx.test.espresso.Espresso.*;
import static androidx.test.espresso.action.ViewActions.*;
import static androidx.test.espresso.assertion.ViewAssertions.*;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.junit.Assert.*;

/**
 * 只浏览本应用及重建页面，不清配置、不写业务资料、不调用真实激活或学习。
 */
@RunWith(AndroidJUnit4.class)
public class SampleNavigationDeviceTest {
    private void settle() throws Exception {
        SampleApplication.getInstance().worker.submit(() -> {
        }).get(10, TimeUnit.SECONDS);
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
    }

    @Test
    public void homeOpensEveryLocalPageAndReturns() throws Exception {
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            settle();
            capture("home-land");
            int[] entries = {R.id.homeRecognition, R.id.homePrint, R.id.homeLearning, R.id.homeShop, R.id.homeGoods, R.id.homeScale, R.id.homeCamera, R.id.homeSdk, R.id.homeMaintenance, R.id.aboutDevice};
            String[] titles = {"留样记录", "标签打印", "菜品管理", "档口管理", "人员管理", "电子秤", "相机设置", "SDK 连接", "系统设置", "系统设置"};
            String[] shots = {"records", "printer", "dishes", "stalls", "staff", "scale", "camera", "sdk", "system", "about"};
            for (int i = 0; i < entries.length; i++) {
                onView(withId(entries[i])).perform(click());
                settle();
                onView(withId(R.id.navTitle)).check(matches(withText(titles[i])));
                capture(shots[i]);
                onView(withId(R.id.navBack)).perform(click());
                settle();
                onView(withId(R.id.enterCheckout)).check(matches(isDisplayed()));
            }
            home.onActivity(activity -> activity.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT));
            settle();
            onView(withId(R.id.enterCheckout)).check(matches(isDisplayed()));
            capture("home-port");
        }
    }

    @Test
    public void manualRegistrationUsesTheSameActivationGate() throws Exception {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            settle();
            scenario.onActivity(activity -> {
                cc.huoyan.sample.sdk.SdkState state = SampleApplication.getInstance().sdkState.getValue();
                if (state == null || !state.ready())
                    assertFalse(activity.findViewById(R.id.saveSample).isEnabled());
            });
            capture("entry");
        }
        try (ActivityScenario<LearningActivity> scenario = ActivityScenario.launch(LearningActivity.class)) {
            settle();
            capture("learning");
        }
    }

    @Test
    public void activationInputAndModelChoiceSurviveRecreationWithoutSubmitting() throws Exception {
        try (SampleFaceUiFixture fixture = new SampleFaceUiFixture();
             ActivityScenario<MaintenanceActivity> scenario = ActivityScenario.launch(new Intent(InstrumentationRegistry.getInstrumentation().getTargetContext(), MaintenanceActivity.class).putExtra("authorization", true))) {
            SampleFaceUiFixture.settle();
            onView(withId(R.id.authorizationObject)).perform(click());
            scenario.onActivity(activity -> {
                View root = activity.getSupportFragmentManager().findFragmentByTag("activationInput").requireView();
                ((android.widget.EditText) root.findViewById(R.id.editText)).setText("1234ABCD");
            });
            scenario.recreate();
            SampleFaceUiFixture.settle();
            scenario.onActivity(activity -> {
                View root = activity.getSupportFragmentManager().findFragmentByTag("activationInput").requireView();
                assertEquals("1234ABCD", ((android.widget.EditText) root.findViewById(R.id.editText)).getText().toString());
                assertTrue("重建后的激活输入窗口必须限制在实际屏幕宽度内",
                        root.getWidth() > 0 && root.getWidth() <= activity.getResources().getDisplayMetrics().widthPixels);
            });
            capture("activation-input");
            onView(withId(R.id.cancel)).perform(click());
            SampleFaceUiFixture.settle();
            scenario.onActivity(activity -> {
                ActivationModel model = new androidx.lifecycle.ViewModelProvider(activity).get(ActivationModel.class);
                model.models = java.util.Collections.singletonList(new cc.huoyan.sdk.client.model.LicenseModel("test", "测试模型（不提交）", "test", false));
                model.stage.setValue(ActivationModel.Stage.CHOOSING);
            });
            scenario.recreate();
            scenario.onActivity(activity -> {
                ActivationModel model = new androidx.lifecycle.ViewModelProvider(activity).get(ActivationModel.class);
                assertEquals(ActivationModel.Stage.CHOOSING, model.stage.getValue());
                assertNotNull(activity.getSupportFragmentManager().findFragmentByTag("selectOption"));
                int choices = 0;
                for (androidx.fragment.app.Fragment fragment : activity.getSupportFragmentManager().getFragments())
                    if ("selectOption".equals(fragment.getTag())) choices++;
                assertEquals(1, choices);
                assertNull("恢复模型选择时不能再用授权等待窗遮挡操作", activity.getSupportFragmentManager().findFragmentByTag("work"));
            });
            onView(withId(R.id.selectCancel)).inRoot(androidx.test.espresso.matcher.RootMatchers.isDialog()).perform(click());
            scenario.onActivity(activity -> assertEquals(ActivationModel.Stage.IDLE, new androidx.lifecycle.ViewModelProvider(activity).get(ActivationModel.class).stage.getValue()));
        }
    }

    @Test
    public void cameraAndSdkPortraitPagesKeepActionsVisible() throws Exception {
        Intent camera = new Intent(InstrumentationRegistry.getInstrumentation().getTargetContext(), DeviceSettingsActivity.class).putExtra("page", "camera");
        try (ActivityScenario<DeviceSettingsActivity> scenario = ActivityScenario.launch(camera)) {
            scenario.onActivity(activity -> activity.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT));
            settle();
            onView(withId(R.id.settingsSave)).check(matches(isDisplayed()));
            capture("camera-port");
        }
        try (ActivityScenario<SdkActivity> scenario = ActivityScenario.launch(SdkActivity.class)) {
            scenario.onActivity(activity -> activity.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT));
            settle();
            onView(withId(R.id.sdkWs)).perform(click());
            onView(withId(R.id.confirm)).check(matches(isDisplayed()));
            capture("sdk-port");
        }
    }

    @Test
    public void sdkLanDraftSurvivesRecreationAndDiscardKeepsConnection() throws Exception {
        cc.huoyan.sample.data.SPManager prefs = cc.huoyan.sample.data.SPManager.getInstance();
        String saved = prefs.getString("sdk_url", cc.huoyan.sdk.client.SdkConfig.DEFAULT_WS_ENDPOINT);
        boolean aidl = prefs.getBoolean("sdk_local_aidl");
        try (ActivityScenario<SdkActivity> scenario = ActivityScenario.launch(SdkActivity.class)) {
            onView(withId(R.id.sdkWs)).perform(click());
            onView(withId(R.id.wsAddress)).perform(replaceText("192.168.1.999"), androidx.test.espresso.action.ViewActions.closeSoftKeyboard());
            onView(withId(R.id.wsProbe)).perform(click());
            onView(withId(R.id.wsAddress)).check(matches(hasErrorText(InstrumentationRegistry.getInstrumentation().getTargetContext().getString(R.string.ws_invalid))));
            scenario.recreate();
            onView(withId(R.id.wsAddress)).check(matches(withText("192.168.1.999")));
            capture("sdk-lan-draft");
            onView(withId(R.id.navBack)).perform(click());
            onView(withId(R.id.cancel)).inRoot(androidx.test.espresso.matcher.RootMatchers.isDialog()).perform(click());
        }
        assertEquals(saved, prefs.getString("sdk_url", cc.huoyan.sdk.client.SdkConfig.DEFAULT_WS_ENDPOINT));
        assertEquals(aidl, prefs.getBoolean("sdk_local_aidl"));
    }

    @Test
    public void authorizationAndSdkDownloadConfirmationUseObjectSdk() throws Exception {
        try (ActivityScenario<MaintenanceActivity> scenario = ActivityScenario.launch(MaintenanceActivity.class)) {
            onView(withId(R.id.maintenanceAuthorization)).perform(click());
            onView(withId(R.id.authorizationObject)).check(matches(isDisplayed()));
            onView(withId(R.id.authorizationRefresh)).perform(click());
            capture("authorization");
            onView(withId(R.id.navBack)).perform(click());
            onView(withId(R.id.maintenanceSdk)).perform(click());
            assertEquals("http://f.huoyan.cc/apk/object_sdk_lastest.apk", MaintenanceActivity.SDK_APK_URL);
            capture("sdk-download-confirm");
            onView(withId(R.id.cancel)).inRoot(androidx.test.espresso.matcher.RootMatchers.isDialog()).perform(click());
        }
    }

    @Test
    public void configuredC50dCameraActuallyDeliversFramesAfterEntry() throws Exception {
        org.junit.Assume.assumeTrue("C50D".equals(android.os.Build.MODEL));
        java.util.concurrent.CountDownLatch first = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.atomic.AtomicReference<cc.huoyan.sample.device.camera.CameraFrame> frame = new java.util.concurrent.atomic.AtomicReference<>();
        cc.huoyan.sample.device.camera.CameraController camera = cc.huoyan.sample.device.camera.CameraController.getInstance();
        String listener = "qa-camera-readonly";
        camera.addListener(listener, value -> {
            frame.set(value);
            first.countDown();
        });
        try (ActivityScenario<DeviceSettingsActivity> scenario = ActivityScenario.launch(new Intent(InstrumentationRegistry.getInstrumentation().getTargetContext(), DeviceSettingsActivity.class).putExtra("page", "camera"))) {
            assertTrue("进入相机设置后必须收到真实画面", first.await(20, TimeUnit.SECONDS));
            assertTrue(frame.get().getWidth() > 0 && frame.get().getHeight() > 0);
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            onView(withId(R.id.settingsPreviewEmpty)).check(matches(withEffectiveVisibility(Visibility.GONE)));
            capture("camera-live");
        } finally {
            camera.removeListener(listener);
        }
    }

    @Test
    public void aclasSettingsCanOpenPortChoiceWithoutChangingPreferences() throws Exception {
        org.junit.Assume.assumeTrue("顶尖 Aclas".equals(cc.huoyan.sample.data.SPManager.getInstance().getString("scale_transport", "")));
        String savedPath = cc.huoyan.sample.data.SPManager.getInstance().getString("scale_aclas_path", "");
        try (ActivityScenario<DeviceSettingsActivity> page = ActivityScenario.launch(new Intent(InstrumentationRegistry.getInstrumentation().getTargetContext(), DeviceSettingsActivity.class).putExtra("page", "scale"))) {
            onView(withId(R.id.settingsDevice)).perform(click());
            settle();
            onView(withId(R.id.choiceTitle)).check(matches(withText("顶尖秤串口")));
            onView(withId(R.id.choiceList)).check((view, error) -> {
                if (error != null) throw error;
                assertTrue(((androidx.recyclerview.widget.RecyclerView) view).getAdapter().getItemCount() > 0);
            });
            capture("aclas-port-choice");
            onView(withId(R.id.choiceCancel)).perform(click());
        }
        assertEquals(savedPath, cc.huoyan.sample.data.SPManager.getInstance().getString("scale_aclas_path", ""));
    }

    static void capture(String name) throws Exception {
        android.app.Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        File directory = new File(instrumentation.getTargetContext().getCacheDir(), "qa-v04");
        assertTrue(directory.isDirectory() || directory.mkdirs());
        Bitmap screenshot = instrumentation.getUiAutomation().takeScreenshot();
        if (screenshot != null)
            try (FileOutputStream stream = new FileOutputStream(new File(directory, name + ".png"))) {
                screenshot.compress(Bitmap.CompressFormat.PNG, 100, stream);
            } finally {
                screenshot.recycle();
            }
        AccessibilityNodeInfo node = instrumentation.getUiAutomation().getRootInActiveWindow();
        try (FileOutputStream stream = new FileOutputStream(new File(directory, name + ".xml"))) {
            XmlSerializer xml = Xml.newSerializer();
            xml.setOutput(stream, "UTF-8");
            xml.startDocument("UTF-8", true);
            xml.startTag(null, "hierarchy");
            if (node != null) dump(xml, node);
            xml.endTag(null, "hierarchy");
            xml.endDocument();
        }
        if (node != null) node.recycle();
    }

    private static void dump(XmlSerializer xml, AccessibilityNodeInfo node) throws Exception {
        Rect bounds = new Rect();
        node.getBoundsInScreen(bounds);
        xml.startTag(null, "node");
        xml.attribute(null, "text", node.getText() == null ? "" : node.getText().toString());
        xml.attribute(null, "resource-id", node.getViewIdResourceName() == null ? "" : node.getViewIdResourceName());
        xml.attribute(null, "bounds", bounds.toShortString());
        xml.attribute(null, "clickable", Boolean.toString(node.isClickable()));
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) {
                dump(xml, child);
                child.recycle();
            }
        }
        xml.endTag(null, "node");
    }
}
