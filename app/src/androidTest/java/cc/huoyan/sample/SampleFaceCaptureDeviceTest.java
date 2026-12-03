package cc.huoyan.sample;

import android.Manifest;
import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.graphics.YuvImage;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.fragment.app.Fragment;
import androidx.lifecycle.Lifecycle;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.ByteArrayOutputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

import cc.huoyan.sample.data.SampleStore;
import cc.huoyan.sample.data.SampleFaceProofStore;
import cc.huoyan.sample.data.RecognitionSettings;
import cc.huoyan.sample.device.camera.CameraController;
import cc.huoyan.sample.device.camera.CameraFrame;
import cc.huoyan.sample.device.camera.FaceCameraFixture;
import cc.huoyan.sample.domain.ConsecutiveFaceMatch;
import cc.huoyan.sample.domain.SampleOperatorSession;
import cc.huoyan.sample.ui.FaceActivity;

import static org.junit.Assert.*;

/**
 * 使用合成相机帧、随机回环协议桩和隔离数据库，不读取或改动真实人脸样本。
 */
@RunWith(AndroidJUnit4.class)
public final class SampleFaceCaptureDeviceTest {
    private static final String IDENTITY = "sample-face-identity";
    private final Instrumentation instrument = InstrumentationRegistry.getInstrumentation();
    private final SampleApplication app = (SampleApplication) instrument.getTargetContext().getApplicationContext();

    @Test
    public void configuredFiveMatchesKeepConfirmationHiddenAfterFourAndShowItOnlyAfterTheFifth() throws Exception {
        try (Fixture fixture = new Fixture()) {
            RecognitionSettings.setFaceConfirmations(5);
            CountDownLatch fifth = new CountDownLatch(1), release = new CountDownLatch(1);
            fixture.stub.beforeIdentifyReply = () -> {
                if (fixture.stub.count("identify") != 5) return;
                fifth.countDown();
                try {
                    if (!release.await(6, TimeUnit.SECONDS))
                        throw new IllegalStateException("隔离第五次人脸回执等待超时");
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("隔离第五次人脸回执等待被中断", interrupted);
                }
            };
            try (ActivityScenario<FaceActivity> page = fixture.launch(FaceActivity.IDENTIFY)) {
                try {
                    assertTrue("必须实际发送五张独立帧", fifth.await(8, TimeUnit.SECONDS));
                    await(page, activity -> matches(activity).count() == 4);
                    page.onActivity(activity -> {
                        assertEquals(5, matches(activity).requiredMatches());
                        assertNull("设置五次后，四次真实匹配不能显示本人确认", modal(activity, IDENTITY));
                    });
                } finally {
                    release.countDown();
                }
                await(page, activity -> modal(activity, IDENTITY) != null);
                page.onActivity(activity -> assertEquals(5, matches(activity).count()));
                assertEquals(5, fixture.stub.count("identify"));
                assertEquals(0, fixture.stub.count("register"));
            } finally {
                release.countDown();
            }
        }
    }

    @Test
    public void identityReceiptKeepsTheFinalMatchedFullFrameAfterTheLiveImageChanges() throws Exception {
        SampleFaceProofStore proofs = new SampleFaceProofStore(app);
        String owner = UUID.randomUUID().toString().replace("-", "");
        String token = null;
        try (Fixture fixture = new Fixture();
             ActivityScenario<FaceActivity> page = ActivityScenario.launchActivityForResult(new Intent(app, FaceActivity.class)
                     .putExtra(FaceActivity.MODE, FaceActivity.IDENTIFY).putExtra(FaceActivity.STAFF_ID, fixture.staffId))) {
            await(page, activity -> modal(activity, IDENTITY) != null);
            CameraFrame[] matched = {null};
            page.onActivity(activity -> {
                assertEquals(3, matches(activity).count());
                matched[0] = frame(activity, "candidateFrame");
            });
            assertNotNull("三次匹配后必须保留最后一次匹配完整帧", matched[0]);
            byte[] expected = fullJpeg(matched[0]);
            fixture.camera.luma(200);
            await(page, activity -> {
                CameraFrame latest = frame(activity, "latest");
                return latest != null && latest.getNv()[0] != matched[0].getNv()[0];
            });
            page.onActivity(activity -> {
                assertSame("弹窗期间的新帧不能替换最终匹配帧", matched[0], frame(activity, "candidateFrame"));
                modal(activity, IDENTITY).findViewById(R.id.faceIdentityConfirm).performClick();
            });
            Instrumentation.ActivityResult result = page.getResult();
            Intent data = result.getResultData();
            token = data == null ? null : data.getStringExtra(FaceActivity.PROOF_TOKEN);
            assertEquals(Activity.RESULT_OK, result.getResultCode());
            assertNotNull(data);
            assertEquals(fixture.staffId, data.getLongExtra(FaceActivity.STAFF_ID, 0));
            assertEquals(fixture.personId, data.getLongExtra(FaceActivity.PERSON_ID, 0));
            String connection = data.getStringExtra(FaceActivity.CONNECTION_KEY);
            long verified = data.getLongExtra(FaceActivity.VERIFIED_AT, 0);
            String sha256 = data.getStringExtra(FaceActivity.PROOF_SHA256);
            proofs.claim(token, sha256, fixture.staffId, fixture.personId, connection, verified, owner);
            SampleOperatorSession session = new SampleOperatorSession(fixture.staffId, fixture.personId,
                    data.getStringExtra(FaceActivity.NAME), verified, connection, SystemClock.elapsedRealtime(),
                    token, sha256, owner);
            byte[] original = proofs.read(session);
            assertArrayEquals("回执必须绑定最终匹配原帧JPEG95，不能截小图或取最新画面", expected, original);
            Bitmap image = BitmapFactory.decodeByteArray(original, 0, original.length);
            assertNotNull(image);
            try {
                assertEquals(FaceCameraFixture.WIDTH, image.getWidth());
                assertEquals(FaceCameraFixture.HEIGHT, image.getHeight());
            } finally {
                image.recycle();
            }
            assertEquals("身份识别成功也不能登记新样本", 0, fixture.stub.count("register"));
            assertTrue(fixture.stub.failures.toString(), fixture.stub.failures.isEmpty());
        } finally {
            if (token != null) {
                proofs.discard(token, owner);
                proofs.discardUnclaimed(token);
            }
        }
    }

    @Test
    public void identificationRequiresThreeFramesAndRetryPauseAndRecreationDiscardCandidates() throws Exception {
        try (Fixture fixture = new Fixture();
             ActivityScenario<FaceActivity> page = fixture.launch(FaceActivity.IDENTIFY)) {
            await(page, activity -> modal(activity, IDENTITY) != null);
            assertTrue("至少三个独立帧才能显示本人确认", fixture.stub.count("identify") >= 3);
            page.onActivity(activity -> {
                assertEquals(3, matches(activity).count());
                assertEquals("隔离留样人员", ((TextView) modal(activity, IDENTITY)
                        .findViewById(R.id.faceIdentityName)).getText().toString());
                assertFalse("身份识别不展示独立相机名称", activity.findViewById(R.id.faceCameraName).isShown());
                assertFalse("身份识别不展示拍照按钮", activity.findViewById(R.id.faceShutter).isShown());
                assertFalse("身份识别不展示底部操作栏", activity.findViewById(R.id.faceActions).isShown());
                assertFalse("身份识别不展示底部状态文本", activity.findViewById(R.id.faceStatus).isShown());
                assertTrue("识别提示应叠加显示在视频中", activity.findViewById(R.id.faceProgress).isShown());
            });
            captureIfRequested("face-identity-confirmation");

            fixture.stub.matched = false;
            page.onActivity(activity -> modal(activity, IDENTITY).findViewById(R.id.faceIdentityRetry).performClick());
            await(page, activity -> modal(activity, IDENTITY) == null && matches(activity).count() == 0);
            int starts = fixture.camera.starts.get();
            page.moveToState(Lifecycle.State.CREATED);
            instrument.runOnMainSync(() -> assertFalse("离开页面必须释放合成相机", fixture.camera.open()));
            page.moveToState(Lifecycle.State.RESUMED);
            await(page, activity -> fixture.camera.starts.get() > starts);

            fixture.stub.matched = true;
            await(page, activity -> modal(activity, IDENTITY) != null);
            fixture.stub.matched = false;
            page.recreate();
            await(page, activity -> modal(activity, IDENTITY) == null && matches(activity).count() == 0);
            page.onActivity(activity -> assertFalse("重建不能自动带回已确认身份", activity.isFinishing()));

            fixture.stub.matched = true;
            await(page, activity -> modal(activity, IDENTITY) != null);
            fixture.stub.matched = false;
            fixture.store.setStaffActive(fixture.staffId, false);
            page.onActivity(activity -> modal(activity, IDENTITY).findViewById(R.id.faceIdentityConfirm).performClick());
            await(page, activity -> modal(activity, IDENTITY) == null && !activity.isFinishing()
                    && activity.getString(R.string.sample_face_inactive).contentEquals(
                    ((TextView) activity.findViewById(R.id.faceProgress)).getText()));

            assertEquals("识别与重试不能偷偷登记样本", 0, fixture.stub.count("register"));
            assertEquals(0, fixture.stub.count("forgetByUid"));
            assertFaceFrameRoles(fixture.stub);
            assertTrue(fixture.stub.failures.toString(), fixture.stub.failures.isEmpty());
        }
    }

    @Test
    public void enrollmentShowsWideCardsLearnsAndDeletesOnlyAfterConfirmationAndStopsOnStalledFrames() throws Exception {
        try (Fixture fixture = new Fixture();
             ActivityScenario<FaceActivity> page = fixture.launch(FaceActivity.ENROLL)) {
            await(page, activity -> sampleCount(activity) == 2 && activity.findViewById(R.id.faceShutter).isEnabled());
            page.onActivity(activity -> {
                assertEquals("人脸学习应采用完整页面宽度", ViewGroup.LayoutParams.MATCH_PARENT,
                        activity.getWindow().getAttributes().width);
                assertEquals("人脸学习应采用完整页面高度", ViewGroup.LayoutParams.MATCH_PARENT,
                        activity.getWindow().getAttributes().height);
                assertEquals(activity.getString(R.string.sample_face_learning_title),
                        ((TextView) activity.findViewById(R.id.navTitle)).getText().toString());
                assertTrue(activity.findViewById(R.id.faceClose).isShown());
                assertTrue(activity.findViewById(R.id.faceSamplesClear).isShown());
            });
            captureIfRequested("face-enrollment-samples");
            int startsBeforeLearning = fixture.camera.starts.get();
            long[] lastFrameAt = {0};
            CountDownLatch submitted = new CountDownLatch(1), release = new CountDownLatch(1);
            fixture.stub.beforeNextRegisterReply = () -> {
                submitted.countDown();
                try {
                    if (!release.await(6, TimeUnit.SECONDS))
                        throw new IllegalStateException("隔离注册回执等待超时");
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("隔离注册回执等待被中断", interrupted);
                }
            };
            page.onActivity(activity -> {
                RecyclerView samples = activity.findViewById(R.id.faceSamples);
                View card = samples.findViewHolderForAdapterPosition(0).itemView;
                assertTrue(card.isShown());
                assertEquals("人脸样本卡片采用正方形，完整展示学习小图", 1f,
                        card.getWidth() / (float) card.getHeight(), .08f);
                assertEquals(ImageView.ScaleType.FIT_CENTER, ((ImageView) card.findViewById(R.id.img)).getScaleType());
                lastFrameAt[0] = latestAt(activity);
                activity.findViewById(R.id.faceShutter).performClick();
            });
            try {
                assertTrue("必须实际发送一张隔离人脸注册小图", submitted.await(5, TimeUnit.SECONDS));
                await(page, activity -> latestAt(activity) > lastFrameAt[0] + 200);
                page.onActivity(activity -> {
                    assertEquals("注册等待期间不能重开相机造成黑屏", startsBeforeLearning, fixture.camera.starts.get());
                    assertTrue("注册等待期间相机继续供帧", fixture.camera.open());
                    assertTrue(activity.findViewById(R.id.facePreview).isShown());
                    assertFalse("注册中必须阻止重复学习", activity.findViewById(R.id.faceShutter).isEnabled());
                });
                captureIfRequested("face-learning-continuous-preview");
            } finally {
                release.countDown();
            }
            await(page, activity -> fixture.stub.count("register") == 1 && sampleCount(activity) == 3);
            assertEquals(fixture.personId, (long) fixture.stub.samples.get(9202L));
            assertEquals("学习状态必须采用SDK真实返回的样本UID", 9202, fixture.store.staff(fixture.staffId).faceUid);
            assertEquals(fixture.personId, fixture.store.staff(fixture.staffId).personId);
            await(page, activity -> {
                RecyclerView samples = activity.findViewById(R.id.faceSamples);
                RecyclerView.ViewHolder saved = samples.findViewHolderForAdapterPosition(2);
                return saved != null && saved.itemView.findViewById(R.id.newPicture).getVisibility() == View.VISIBLE;
            });
            page.onActivity(activity -> {
                RecyclerView samples = activity.findViewById(R.id.faceSamples);
                RecyclerView.ViewHolder saved = samples.findViewHolderForAdapterPosition(2);
                assertNotNull(saved);
                assertEquals(activity.getString(R.string.sample_face_sample_description, 9202),
                        saved.itemView.findViewById(R.id.img).getContentDescription().toString());
                assertEquals("新样本标记须对应实际UID", View.VISIBLE,
                        saved.itemView.findViewById(R.id.newPicture).getVisibility());
            });

            clickFirstDelete(page);
            await(page, activity -> modal(activity, "confirm") != null);
            page.onActivity(activity -> modal(activity, "confirm").findViewById(R.id.cancel).performClick());
            await(page, activity -> modal(activity, "confirm") == null && sampleCount(activity) == 3);
            assertEquals("取消删除不能调用SDK写接口", 0, fixture.stub.count("forgetByUid"));

            clickFirstDelete(page);
            await(page, activity -> modal(activity, "confirm") != null);
            page.onActivity(activity -> modal(activity, "confirm").findViewById(R.id.confirm).performClick());
            await(page, activity -> fixture.stub.count("forgetByUid") == 1 && sampleCount(activity) == 2);
            assertFalse(fixture.stub.samples.containsKey(9102L));
            assertTrue(fixture.stub.samples.containsKey(9104L));
            assertTrue(fixture.stub.samples.containsKey(9202L));

            // 列表更新完成可能早于检测重新启用按钮，须先等到真实可拍状态再模拟停帧。
            await(page, activity -> activity.findViewById(R.id.faceShutter).isEnabled());
            long registersBeforeStall = fixture.stub.count("register");
            fixture.camera.pauseFrames(true);
            await(page, "相机真正停帧后禁用学习", activity -> latestAt(activity) > 0
                    && SystemClock.elapsedRealtime() - latestAt(activity) > 1500
                    && !activity.findViewById(R.id.faceShutter).isEnabled());
            page.onActivity(activity -> activity.findViewById(R.id.faceShutter).performClick());
            drainFaceWorker(page);
            assertEquals("停帧时不能提交学习", registersBeforeStall, fixture.stub.count("register"));
            fixture.camera.pauseFrames(false);
            await(page, activity -> activity.findViewById(R.id.faceShutter).isEnabled());
            int starts = fixture.camera.starts.get();
            page.moveToState(Lifecycle.State.CREATED);
            instrument.runOnMainSync(() -> assertFalse(fixture.camera.open()));
            page.moveToState(Lifecycle.State.RESUMED);
            await(page, activity -> fixture.camera.starts.get() > starts
                    && activity.findViewById(R.id.faceShutter).isEnabled());
            long registersBeforeRecreation = fixture.stub.count("register");
            page.recreate();
            await(page, "学习页重建后恢复两张样本及学习按钮", activity -> sampleCount(activity) == 2
                    && activity.findViewById(R.id.faceShutter).isEnabled());
            assertEquals("学习页面重建只能读取样本，不能重放注册", registersBeforeRecreation, fixture.stub.count("register"));
            page.onActivity(activity -> {
                assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, activity.getWindow().getAttributes().width);
                RecyclerView samples = activity.findViewById(R.id.faceSamples);
                assertNotNull(samples.getAdapter());
                assertEquals(2, samples.getAdapter().getItemCount());
            });
            assertTrue("重建后保留SDK的实际样本UID", fixture.stub.samples.containsKey(9202L));
            assertEquals(9202, fixture.store.staff(fixture.staffId).faceUid);
            captureIfRequested("face-learning-recreated");
            assertEquals(0, fixture.stub.count("forget"));
            assertFaceFrameRoles(fixture.stub);
            assertTrue(fixture.stub.failures.toString(), fixture.stub.failures.isEmpty());
        }
    }

    private static void assertFaceFrameRoles(SampleFaceSdkStub stub) {
        assertFalse(stub.frames.isEmpty());
        for (SampleFaceSdkStub.Frame frame : stub.frames) {
            int width = frame.params.get("width").getAsInt();
            int height = frame.params.get("height").getAsInt();
            assertEquals("传输的RGB必须紧凑且与尺寸一致", width * height * 3, frame.rgb.length);
            if ("register".equals(frame.command)) {
                // 桩框(.1,.2,.5,.6)在64×48原图每边外扩15%，边界取整后为[1,5,44,43]。
                assertEquals("底库注册必须发送真实裁图", 43, width);
                assertEquals(38, height);
            } else {
                assertTrue("只允许人脸检测或识别图像命令", "detectFace".equals(frame.command) || "identify".equals(frame.command));
                assertEquals("检测及身份识别仍使用完整相机原图", FaceCameraFixture.WIDTH, width);
                assertEquals(FaceCameraFixture.HEIGHT, height);
            }
        }
    }

    /**
     * 仅显式请求时记录隔离色块相机与测试人员界面，导出清理由测试调用方完成。
     */
    private void captureIfRequested(String name) throws Exception {
        if (!Boolean.parseBoolean(InstrumentationRegistry.getArguments()
                .getString("sampleFaceScreenshots", "false"))) return;
        instrument.waitForIdleSync();
        SystemClock.sleep(400);
        captureDiagnostic(name);
    }

    /**
     * 超时必须留下当前画面，不能因为未开启常规截图参数而失去故障证据。
     */
    private void captureDiagnostic(String name) throws Exception {
        Bitmap screenshot = instrument.getUiAutomation().takeScreenshot();
        assertNotNull("隔离人脸界面截图失败", screenshot);
        try {
            File directory = new File(app.getExternalFilesDir(null), "codex-face-qa");
            assertTrue(directory.isDirectory() || directory.mkdirs());
            try (FileOutputStream output = new FileOutputStream(new File(directory, name + ".png"))) {
                assertTrue(screenshot.compress(Bitmap.CompressFormat.PNG, 100, output));
            }
        } finally {
            screenshot.recycle();
        }
    }

    private static ConsecutiveFaceMatch matches(FaceActivity activity) {
        try {
            Field field = FaceActivity.class.getDeclaredField("matches");
            field.setAccessible(true);
            return (ConsecutiveFaceMatch) field.get(activity);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    private static long latestAt(FaceActivity activity) {
        try {
            Field latest = FaceActivity.class.getDeclaredField("latest");
            latest.setAccessible(true);
            Object frame = latest.get(activity);
            if (frame == null) return 0;
            Field capturedAt = frame.getClass().getDeclaredField("capturedAt");
            capturedAt.setAccessible(true);
            return capturedAt.getLong(frame);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError("读取隔离人脸帧时间失败", error);
        }
    }

    private static CameraFrame frame(FaceActivity activity, String name) {
        try {
            Field field = FaceActivity.class.getDeclaredField(name);
            field.setAccessible(true);
            Object frame = field.get(activity);
            if (frame == null) return null;
            Field value = frame.getClass().getDeclaredField("value");
            value.setAccessible(true);
            return (CameraFrame) value.get(frame);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError("读取隔离人脸匹配帧失败", error);
        }
    }

    private static byte[] fullJpeg(CameraFrame frame) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        assertTrue(new YuvImage(frame.getNv(), ImageFormat.NV21, frame.getWidth(), frame.getHeight(), null)
                .compressToJpeg(new Rect(0, 0, frame.getWidth(), frame.getHeight()), 95, bytes));
        return bytes.toByteArray();
    }

    private static View modal(FaceActivity activity, String tag) {
        Fragment fragment = activity.getSupportFragmentManager().findFragmentByTag(tag);
        return fragment == null ? null : fragment.getView();
    }

    private static int sampleCount(FaceActivity activity) {
        RecyclerView grid = activity.findViewById(R.id.faceSamples);
        return grid == null || grid.getAdapter() == null ? -1 : grid.getAdapter().getItemCount();
    }

    private void clickFirstDelete(ActivityScenario<FaceActivity> page) {
        await(page, activity -> {
            RecyclerView grid = activity.findViewById(R.id.faceSamples);
            RecyclerView.ViewHolder holder = grid.findViewHolderForAdapterPosition(0);
            return holder != null && holder.itemView.findViewById(R.id.del).isEnabled();
        });
        page.onActivity(activity -> {
            RecyclerView grid = activity.findViewById(R.id.faceSamples);
            grid.findViewHolderForAdapterPosition(0).itemView.findViewById(R.id.del).performClick();
        });
    }

    private void await(ActivityScenario<FaceActivity> page, Predicate<FaceActivity> condition) {
        await(page, "隔离人脸界面未达到预期状态", condition);
    }

    private void await(ActivityScenario<FaceActivity> page, String label, Predicate<FaceActivity> condition) {
        long deadline = SystemClock.elapsedRealtime() + 15000;
        while (SystemClock.elapsedRealtime() < deadline) {
            boolean[] ready = {false};
            page.onActivity(activity -> ready[0] = condition.test(activity));
            if (ready[0]) return;
            SystemClock.sleep(80);
        }
        String[] snapshot = {"页面状态不可读取"};
        try {
            page.onActivity(activity -> snapshot[0] = describe(activity));
        } catch (RuntimeException | AssertionError error) {
            snapshot[0] = "读取页面失败：" + error.getClass().getSimpleName() + ":" + error.getMessage();
        }
        String screenshot = "face-await-timeout-" + SystemClock.elapsedRealtime();
        try {
            captureDiagnostic(screenshot);
        } catch (Exception | AssertionError error) {
            snapshot[0] += "; 截图失败=" + error.getClass().getSimpleName() + ":" + error.getMessage();
        }
        throw new AssertionError(label + "; " + snapshot[0] + "; 截图=" + screenshot + ".png");
    }

    private static String describe(FaceActivity activity) {
        StringBuilder text = new StringBuilder("sampleCount=").append(sampleCount(activity))
                .append(", shutterEnabled=").append(activity.findViewById(R.id.faceShutter).isEnabled())
                .append(", title=").append(text(activity, R.id.faceTitle))
                .append(", status=").append(text(activity, R.id.faceStatus))
                .append(", progress=").append(text(activity, R.id.faceProgress));
        for (String name : new String[]{"samplesVerified", "samplesLoading", "writing", "detecting", "session",
                "activeConnection", "samplesConnection", "resumed", "nextDetection", "nextSamples", "interruptedAt"}) {
            try {
                Field field = FaceActivity.class.getDeclaredField(name);
                field.setAccessible(true);
                text.append(", ").append(name).append('=').append(field.get(activity));
            } catch (ReflectiveOperationException error) {
                text.append(", ").append(name).append("=<读取失败:").append(error.getClass().getSimpleName()).append('>');
            }
        }
        long latest = latestAt(activity), now = SystemClock.elapsedRealtime();
        return text.append(", latestAt=").append(latest).append(", now=").append(now)
                .append(", latestAge=").append(latest == 0 ? -1 : now - latest).toString();
    }

    private static String text(FaceActivity activity, int id) {
        View view = activity.findViewById(id);
        return view instanceof TextView ? ((TextView) view).getText().toString() : "<无文本控件>";
    }

    private void drainFaceWorker(ActivityScenario<FaceActivity> page) throws Exception {
        java.util.concurrent.ExecutorService[] worker = {null};
        page.onActivity(activity -> {
            try {
                Field field = FaceActivity.class.getDeclaredField("worker");
                field.setAccessible(true);
                worker[0] = (java.util.concurrent.ExecutorService) field.get(activity);
            } catch (ReflectiveOperationException error) {
                throw new AssertionError("读取人脸隔离任务队列失败", error);
            }
        });
        worker[0].submit(() -> {
        }).get(10, TimeUnit.SECONDS);
        instrument.waitForIdleSync();
    }

    private final class Fixture implements AutoCloseable {
        final SharedPreferences preferences = app.getSharedPreferences("sample_devices", Context.MODE_PRIVATE);
        final Map<String, ?> before = new HashMap<>(preferences.getAll());
        final SampleStore previousStore = app.store;
        final String database = "sample-face-ui-" + UUID.randomUUID() + ".db";
        final SampleStore store = new SampleStore(app, database);
        final SampleFaceSdkStub stub = new SampleFaceSdkStub();
        final FaceCameraFixture camera;
        final long staffId;
        final long personId;

        Fixture() throws Exception {
            if (app.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED)
                try (InputStream input = new ParcelFileDescriptor.AutoCloseInputStream(instrument.getUiAutomation()
                        .executeShellCommand("pm grant " + app.getPackageName() + " " + Manifest.permission.CAMERA))) {
                    while (input.read() != -1) {
                    }
                }
            assertTrue(preferences.edit().putString("sdk_url", stub.endpoint()).putBoolean("sdk_local_aidl", false)
                    .putString("camera_source", CameraController.CAMERA2).putString("face_camera_type", CameraController.CAMERA2)
                    .putString("face_camera_id", "isolated-face-camera").putString("face_resolution", "64*48")
                    .putInt("face_recognition_confirmations", 3).putInt("sample_recognition_confirmations", 3)
                    .putBoolean("sample_face_enabled", false).commit());
            app.store = store;
            staffId = store.putEntry("staff", "隔离留样人员").id;
            personId = store.staff(staffId).personId;
            stub.identifyPersonId = personId;
            stub.nextUid.set(9201);
            stub.samples.put(9102L, personId);
            stub.samples.put(9104L, personId);
            store.updateStaffFace(staffId, 9102, SampleStore.faceConnectionKey());
            FaceCameraFixture[] driver = {null};
            instrument.runOnMainSync(() -> {
                try {
                    driver[0] = new FaceCameraFixture();
                } catch (Exception error) {
                    throw new AssertionError(error);
                }
            });
            camera = driver[0];
        }

        ActivityScenario<FaceActivity> launch(String mode) {
            return ActivityScenario.launch(new Intent(app, FaceActivity.class)
                    .putExtra(FaceActivity.MODE, mode).putExtra(FaceActivity.STAFF_ID, staffId));
        }

        @Override
        public void close() throws Exception {
            instrument.runOnMainSync(() -> {
                try {
                    camera.close();
                } catch (Exception error) {
                    throw new AssertionError(error);
                }
            });
            app.store = previousStore;
            try {
                store.close();
                app.deleteDatabase(database);
                SharedPreferences.Editor restore = preferences.edit().clear();
                for (Map.Entry<String, ?> entry : before.entrySet()) {
                    Object value = entry.getValue();
                    if (value instanceof String) restore.putString(entry.getKey(), (String) value);
                    else if (value instanceof Boolean)
                        restore.putBoolean(entry.getKey(), (Boolean) value);
                    else if (value instanceof Integer)
                        restore.putInt(entry.getKey(), (Integer) value);
                    else if (value instanceof Long) restore.putLong(entry.getKey(), (Long) value);
                    else if (value instanceof Float)
                        restore.putFloat(entry.getKey(), (Float) value);
                    else if (value instanceof Set)
                        restore.putStringSet(entry.getKey(), new HashSet<>((Set<String>) value));
                }
                assertTrue("恢复原设备设置", restore.commit());
            } finally {
                stub.close();
            }
        }
    }
}
