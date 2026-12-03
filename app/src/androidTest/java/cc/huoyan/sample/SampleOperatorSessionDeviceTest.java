package cc.huoyan.sample;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.SystemClock;
import android.widget.TextView;

import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import cc.huoyan.sample.data.SampleFaceProofStore;
import cc.huoyan.sample.domain.SampleOperatorSession;
import cc.huoyan.sample.domain.SampleStaff;
import cc.huoyan.sample.ui.FaceActivity;
import cc.huoyan.sample.ui.MainActivity;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.isEnabled;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.hamcrest.Matchers.not;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertNotNull;

/**
 * 仅模拟人脸 ActivityResult 验证登记页身份门槛；不是算法验收，不打开人脸页或写入留样。
 */
@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion = 26)
public final class SampleOperatorSessionDeviceTest {
    private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
    private SampleFaceUiFixture fixture;
    private FaceResultMonitor face;
    private final List<String> proofTokens = new ArrayList<>();
    private File proofRoot;
    private byte[] proofImage;

    @Before
    public void isolateMainEntry() throws Exception {
        fixture = new SampleFaceUiFixture();
        fixture.blockEntryHardware();
        face = new FaceResultMonitor();
        instrumentation.addMonitor(face);
    }

    @After
    public void restoreEntry() throws Exception {
        if (face != null) instrumentation.removeMonitor(face);
        try {
            if (fixture != null) fixture.close();
        } finally {
            if (proofRoot != null) {
                File live = new File(instrumentation.getTargetContext().getFilesDir(), "pending-face-proofs");
                File staged = new File(proofRoot, "pending-face-proofs");
                for (String token : proofTokens)
                    for (String suffix : new String[]{".jpg", ".json", ".json.bak", ".json.new"}) {
                        new File(live, token + suffix).delete();
                        new File(staged, token + suffix).delete();
                    }
                staged.delete();
                proofRoot.delete();
            }
        }
    }

    @Test
    public void disabledFeatureKeepsManualStaffOnlyWithinCurrentBatch() throws Exception {
        assertTrue(fixture.preferences.edit().putString("stall", "原默认档口")
                .putString("chef", "原默认厨师").putString("operator", "原默认留样人").commit());
        fixture.store.putEntry("stall", "本批手选档口");
        fixture.store.putEntry("staff", "本批手选厨师");
        fixture.store.putEntry("staff", "本批手选留样人");
        try (ActivityScenario<MainActivity> page = ActivityScenario.launch(MainActivity.class)) {
            SampleFaceUiFixture.settle();
            onView(withId(R.id.stallValue)).check(matches(withText("未设置")));
            onView(withId(R.id.chefValue)).check(matches(withText("未设置")));
            onView(withId(R.id.operatorValue)).check(matches(withText("未设置")));
            assertEquals(0, face.calls.get());
            page.onActivity(activity -> {
                Bundle stallChoice = new Bundle();
                stallChoice.putString("id", "本批手选档口");
                activity.getSupportFragmentManager().setFragmentResult("pickstall", stallChoice);
                Bundle chefChoice = new Bundle();
                chefChoice.putString("id", "本批手选厨师");
                activity.getSupportFragmentManager().setFragmentResult("pickstaffChef", chefChoice);
                Bundle manualChoice = new Bundle();
                manualChoice.putString("id", "本批手选留样人");
                activity.getSupportFragmentManager().setFragmentResult("pickstaffOperator", manualChoice);
            });
            awaitOperator(page, "本批手选留样人");
            onView(withId(R.id.stallValue)).check(matches(withText("本批手选档口")));
            onView(withId(R.id.chefValue)).check(matches(withText("本批手选厨师")));
            page.recreate();
            awaitOperator(page, "本批手选留样人");
            onView(withId(R.id.stallValue)).check(matches(withText("本批手选档口")));
            onView(withId(R.id.chefValue)).check(matches(withText("本批手选厨师")));
            page.moveToState(Lifecycle.State.CREATED);
            page.moveToState(Lifecycle.State.RESUMED);
            awaitOperator(page, "本批手选留样人");
            onView(withId(R.id.stallValue)).check(matches(withText("本批手选档口")));
            onView(withId(R.id.chefValue)).check(matches(withText("本批手选厨师")));
            assertEquals(0, face.calls.get());
        }
        assertEquals("本批手选档口不应写入默认偏好", "原默认档口", fixture.preferences.getString("stall", ""));
        assertEquals("本批手选厨师不应写入默认偏好", "原默认厨师", fixture.preferences.getString("chef", ""));
        assertEquals("本批手选人员不应写入默认偏好", "原默认留样人", fixture.preferences.getString("operator", ""));
        try (ActivityScenario<MainActivity> nextBatch = ActivityScenario.launch(MainActivity.class)) {
            SampleFaceUiFixture.settle();
            onView(withId(R.id.stallValue)).check(matches(withText("未设置")));
            onView(withId(R.id.chefValue)).check(matches(withText("未设置")));
            onView(withId(R.id.operatorValue)).check(matches(withText("未设置")));
            assertEquals("关闭人脸时新批次不应打开人脸页面", 0, face.calls.get());
        }
        assertEquals("新批次不应读取或改写旧默认档口", "原默认档口", fixture.preferences.getString("stall", ""));
        assertEquals("新批次不应读取或改写旧默认厨师", "原默认厨师", fixture.preferences.getString("chef", ""));
        assertEquals("新批次不应读取或改写旧默认留样人", "原默认留样人", fixture.preferences.getString("operator", ""));
        assertNoWritesOrSdkCalls();
    }

    @Test
    public void cancellationPromptsOnceCannotUseOldManualResultAndAllowsExplicitRetry() throws Exception {
        enableFace();
        assertTrue(fixture.preferences.edit().putString("operator", "旧的手工人员").commit());
        try (ActivityScenario<MainActivity> page = ActivityScenario.launch(MainActivity.class)) {
            awaitPrompts(1);
            awaitOperator(page, fixture.context.getString(R.string.sample_operator_identify));
            onView(withId(R.id.saveSample)).check(matches(not(isEnabled())));
            assertEquals(FaceActivity.IDENTIFY, face.lastIntent.get().getStringExtra(FaceActivity.MODE));
            page.onActivity(activity -> {
                Bundle oldManualChoice = new Bundle();
                oldManualChoice.putString("id", "手工绕过人员");
                activity.getSupportFragmentManager().setFragmentResult("pickstaffOperator", oldManualChoice);
            });
            onView(withId(R.id.operatorValue)).check(matches(withText(R.string.sample_operator_identify)));
            page.recreate();
            SampleFaceUiFixture.settle();
            assertEquals("取消后重建不应反复自动弹窗", 1, face.calls.get());
            onView(withId(R.id.operatorRow)).perform(click());
            awaitPrompts(2);
            awaitOperator(page, fixture.context.getString(R.string.sample_operator_identify));
            onView(withId(R.id.saveSample)).check(matches(not(isEnabled())));
        }
        assertNoWritesOrSdkCalls();
    }

    @Test
    public void confirmedLocalStaffSurvivesRecreationAndReturningToTheSameBatch() throws Exception {
        enableFace();
        SampleStaff staff = enrolledStaff();
        face.reply = success(staff);
        try (ActivityScenario<MainActivity> page = ActivityScenario.launch(MainActivity.class)) {
            awaitPrompts(1);
            String confirmed = fixture.context.getString(R.string.sample_operator_confirmed, staff.name);
            awaitOperator(page, confirmed);
            page.recreate();
            awaitOperator(page, confirmed);
            AtomicReference<SampleOperatorSession> restored = new AtomicReference<>();
            page.onActivity(activity -> restored.set(operatorSession(activity)));
            assertNotNull("已确认人脸凭证必须随本次页面重建保留", restored.get());
            assertTrue(restored.get().hasProof());
            assertArrayEquals("登记页必须仍持有本次确认的人脸原图", proofImage,
                    new SampleFaceProofStore(fixture.context).read(restored.get()));
            assertEquals("同一批页面重建继续沿用已确认人员", 1, face.calls.get());
            page.moveToState(Lifecycle.State.CREATED);
            page.moveToState(Lifecycle.State.RESUMED);
            awaitOperator(page, confirmed);
            assertEquals("短暂离开返回同一批不应重新弹人脸页", 1, face.calls.get());

            // 切换 SDK 后再次进入时只能重新确认，不能把先前端点的身份当作有效。
            face.reply = cancelled();
            page.moveToState(Lifecycle.State.CREATED);
            assertTrue(fixture.preferences.edit().putString("sdk_url", fixture.sdkGuard.endpoint() + "?changed=1").commit());
            page.moveToState(Lifecycle.State.RESUMED);
            awaitPrompts(2);
            awaitOperator(page, fixture.context.getString(R.string.sample_operator_identify));
        }
        assertNoWritesOrSdkCalls();
    }

    @Test
    public void inactiveWrongPersonAndForeignEndpointReceiptsCannotConfirmAnOperator() throws Exception {
        enableFace();
        SampleStaff staff = enrolledStaff();
        fixture.store.setStaffActive(staff.id, false);
        face.reply = success(staff);
        assertRejectedReceipt();
        fixture.store.setStaffActive(staff.id, true);
        face.reply = success(staff, new Intent(identity(staff)).putExtra(FaceActivity.PERSON_ID, staff.personId + 1));
        assertRejectedReceipt();
        face.reply = success(staff, new Intent(identity(staff)).putExtra(FaceActivity.CONNECTION_KEY, "foreign-sdk"));
        assertRejectedReceipt();
        Intent noProof = identity(staff);
        noProof.removeExtra(FaceActivity.PROOF_TOKEN);
        noProof.removeExtra(FaceActivity.PROOF_SHA256);
        face.reply = success(staff, noProof);
        assertRejectedReceipt();
        assertNoWritesOrSdkCalls();
    }

    @Test
    public void changingFeatureRevisionWhileFacePageIsOpenRejectsItsOldReceipt() throws Exception {
        enableFace();
        SampleStaff staff = enrolledStaff();
        face.reply = success(staff);
        // 模拟识别页打开期间关闭后重新开启；回执的人员和端点都仍相同。
        face.beforeReply = () -> {
            assertTrue(fixture.preferences.edit().putBoolean("sample_face_enabled", true)
                    .putInt("sample_face_revision", 3).commit());
            // 只让第一次返回旧配置回执；新配置要求再次确认时，模拟用户取消。
            face.reply = cancelled();
        };
        try (ActivityScenario<MainActivity> page = ActivityScenario.launch(MainActivity.class)) {
            awaitPrompts(2);
            awaitOperator(page, fixture.context.getString(R.string.sample_operator_identify));
            onView(withId(R.id.saveSample)).check(matches(not(isEnabled())));
        }
        assertNoWritesOrSdkCalls();
    }

    private void assertRejectedReceipt() throws Exception {
        int expectedPrompts = face.calls.get() + 1;
        try (ActivityScenario<MainActivity> page = ActivityScenario.launch(MainActivity.class)) {
            awaitPrompts(expectedPrompts);
            awaitOperator(page, fixture.context.getString(R.string.sample_operator_identify));
            onView(withId(R.id.saveSample)).check(matches(not(isEnabled())));
        }
    }

    private void enableFace() {
        assertTrue(fixture.preferences.edit().putBoolean("sample_face_enabled", true).putInt("sample_face_revision", 1).commit());
    }

    private SampleStaff enrolledStaff() {
        long id = fixture.store.putEntry("staff", "模拟确认留样人").id;
        fixture.store.updateStaffFace(id, 731, SampleApplication.getInstance().sdk.connectionKey());
        return fixture.store.staff(id);
    }

    private Intent identity(SampleStaff staff) throws IOException {
        long verified = System.currentTimeMillis();
        SampleFaceProofStore.Proof proof = createProof(staff, verified);
        return new Intent().putExtra(FaceActivity.STAFF_ID, staff.id).putExtra(FaceActivity.PERSON_ID, staff.personId)
                .putExtra(FaceActivity.NAME, staff.name).putExtra(FaceActivity.VERIFIED_AT, verified)
                .putExtra(FaceActivity.CONNECTION_KEY, staff.faceEndpoint)
                .putExtra(FaceActivity.PROOF_TOKEN, proof.token).putExtra(FaceActivity.PROOF_SHA256, proof.sha256);
    }

    private Instrumentation.ActivityResult success(SampleStaff staff) throws IOException {
        return success(staff, identity(staff));
    }

    private Instrumentation.ActivityResult success(SampleStaff ignored, Intent data) {
        return new Instrumentation.ActivityResult(Activity.RESULT_OK, data);
    }

    /**
     * 先在独立目录生成，避免测试凭证创建时清理正式登记的过期文件。
     */
    private SampleFaceProofStore.Proof createProof(SampleStaff staff, long verified) throws IOException {
        Context context = instrumentation.getTargetContext();
        if (proofRoot == null)
            proofRoot = new File(context.getCacheDir(), "sample-operator-proof-" + UUID.randomUUID());
        if (proofImage == null) {
            Bitmap bitmap = Bitmap.createBitmap(48, 80, Bitmap.Config.ARGB_8888);
            bitmap.eraseColor(0xff226688);
            ByteArrayOutputStream image = new ByteArrayOutputStream();
            assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 95, image));
            bitmap.recycle();
            proofImage = image.toByteArray();
        }
        Context isolated = new ContextWrapper(context) {
            @Override
            public Context getApplicationContext() {
                return this;
            }

            @Override
            public File getFilesDir() {
                return proofRoot;
            }
        };
        SampleFaceProofStore.Proof proof = new SampleFaceProofStore(isolated)
                .create(staff.id, staff.personId, staff.faceEndpoint, verified, proofImage);
        proofTokens.add(proof.token);
        File live = new File(context.getFilesDir(), "pending-face-proofs");
        assertTrue(live.isDirectory() || live.mkdirs());
        for (String suffix : new String[]{".jpg", ".json"})
            Files.copy(new File(proofRoot, "pending-face-proofs/" + proof.token + suffix).toPath(),
                    new File(live, proof.token + suffix).toPath());
        return proof;
    }

    private static SampleOperatorSession operatorSession(MainActivity activity) {
        try {
            Field field = MainActivity.class.getDeclaredField("operatorSession");
            field.setAccessible(true);
            return (SampleOperatorSession) field.get(activity);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError("读取隔离登记身份失败", error);
        }
    }

    private static Instrumentation.ActivityResult cancelled() {
        return new Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null);
    }

    private void awaitPrompts(int expected) throws Exception {
        long until = SystemClock.elapsedRealtime() + 10000;
        while (face.calls.get() < expected && SystemClock.elapsedRealtime() < until) {
            SampleFaceUiFixture.settle();
            Thread.sleep(50);
        }
        assertEquals("登记页应按身份状态打开一次人脸确认", expected, face.calls.get());
        SampleFaceUiFixture.settle();
    }

    private void awaitOperator(ActivityScenario<MainActivity> page, String expected) throws Exception {
        AtomicReference<String> actual = new AtomicReference<>();
        long until = SystemClock.elapsedRealtime() + 10000;
        do {
            SampleFaceUiFixture.settle();
            page.onActivity(activity -> actual.set(((TextView) activity.findViewById(R.id.operatorValue)).getText().toString()));
            if (expected.equals(actual.get())) return;
            Thread.sleep(50);
        } while (SystemClock.elapsedRealtime() < until);
        assertEquals("登记页应展示当前有效人员身份", expected, actual.get());
    }

    private void assertNoWritesOrSdkCalls() {
        assertEquals("身份页面测试不保存留样记录", 0, fixture.store.list("").size());
        assertEquals("身份回执模拟不应调用真实或测试 SDK", 0, fixture.sdkGuard.connections());
    }

    private static final class FaceResultMonitor extends Instrumentation.ActivityMonitor {
        final AtomicInteger calls = new AtomicInteger();
        final AtomicReference<Intent> lastIntent = new AtomicReference<>();
        volatile Instrumentation.ActivityResult reply = cancelled();
        volatile Runnable beforeReply;

        @Override
        public Instrumentation.ActivityResult onStartActivity(Intent intent) {
            if (intent.getComponent() == null || !FaceActivity.class.getName().equals(intent.getComponent().getClassName()))
                return null;
            lastIntent.set(new Intent(intent));
            calls.incrementAndGet();
            Instrumentation.ActivityResult currentReply = reply;
            Runnable action = beforeReply;
            beforeReply = null;
            if (action != null) action.run();
            return currentReply;
        }
    }
}
