package cc.huoyan.sample;

import android.Manifest;
import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.graphics.YuvImage;
import android.graphics.drawable.BitmapDrawable;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

import cc.huoyan.sample.data.SPManager;
import cc.huoyan.sample.data.SampleStore;
import cc.huoyan.sample.data.SampleFaceProofStore;
import cc.huoyan.sample.device.camera.CameraController;
import cc.huoyan.sample.device.camera.CameraFrame;
import cc.huoyan.sample.device.camera.FaceCameraFixture;
import cc.huoyan.sample.device.camera.SampleCaptureCameraFixture;
import cc.huoyan.sample.device.scale.ScaleReading;
import cc.huoyan.sample.device.print.SamplePrintJobs;
import cc.huoyan.sample.domain.SampleRecognitionCycle;
import cc.huoyan.sample.domain.SampleRecord;
import cc.huoyan.sample.domain.SampleStaff;
import cc.huoyan.sample.sdk.SampleSdk;
import cc.huoyan.sample.sdk.SdkState;
import cc.huoyan.sample.ui.LabelActivity;
import cc.huoyan.sample.ui.MainActivity;
import cc.huoyan.sample.ui.FaceActivity;
import cc.huoyan.sdk.client.HuoyanSdkClient;
import cc.huoyan.sdk.client.SdkImage;
import cc.huoyan.sample.device.camera.MaterialRgbFrame;
import cc.huoyan.sdk.client.model.BaseResult;
import cc.huoyan.sdk.client.model.DetectBox;
import cc.huoyan.sdk.client.model.DetectResult;
import cc.huoyan.sdk.client.model.LearnResult;
import cc.huoyan.sdk.client.model.RecognitionItem;
import cc.huoyan.sdk.client.model.RecognizeResult;
import cc.huoyan.sdk.client.model.StatusSnapshot;

import static org.junit.Assert.*;

/**
 * 隔离库、逐帧变化的合成相机及客户端替身验证留样锁图和纠错学习，不连接算法、实体秤或打印机。
 */
@RunWith(AndroidJUnit4.class)
public final class SampleReceivingCaptureDeviceTest {
    private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();

    @Test
    public void confirmedFaceReceiptTravelsThroughMainSaveAndShowsBothOriginalPhotos() throws Exception {
        try (SampleFaceUiFixture state = new SampleFaceUiFixture();
             SampleFaceSdkStub faceSdk = new SampleFaceSdkStub()) {
            state.blockEntryHardware();
            assertTrue(state.preferences.edit().putString("sdk_url", faceSdk.endpoint())
                    .putBoolean("sample_face_enabled", true).putInt("sample_face_revision", 1)
                    .putString("camera_source", CameraController.CAMERA2)
                    .putString("face_camera_type", CameraController.CAMERA2).putString("face_camera_id", "isolated-face-camera")
                    .putString("face_resolution", "64*48").putInt("face_rotation", 0).putBoolean("face_mirror", false).commit());
            long staffId = state.store.putEntry("staff", "本人确认留样员").id;
            state.store.updateStaffFace(staffId, 9102, SampleStore.faceConnectionKey());
            SampleStaff staff = state.store.staff(staffId);
            faceSdk.identifyPersonId = staff.personId;
            // 确认弹窗会读取头像并同步真实样本状态，回环底库必须与本地已学习人员一致。
            faceSdk.samples.put(9102L, staff.personId);
            faceSdk.samples.put(9104L, staff.personId);
            long stall = state.store.putEntry("stall", "人脸回执档口").id;
            SampleStore.Entry dish = state.store.saveDish(0, "回执菜品", stall);
            state.store.putEntry("staff", "回执厨师");
            String[] proofToken = {null};
            try {
                byte[][] faceOriginal = {null};
                Instrumentation.ActivityResult receipt = captureFaceReceipt(state, staffId, faceOriginal);
                Intent data = receipt.getResultData();
                proofToken[0] = data == null ? null : data.getStringExtra(FaceActivity.PROOF_TOKEN);
                assertEquals(Activity.RESULT_OK, receipt.getResultCode());
                assertNotNull(data);
                assertNotNull(proofToken[0]);
                try (RecognitionFixture sdk = new RecognitionFixture(state)) {
                    sdk.clazz = dish.clazz;
                    Instrumentation.ActivityMonitor identify = instrumentation.addMonitor(FaceActivity.class.getName(), receipt, true);
                    Instrumentation.ActivityMonitor label = instrumentation.addMonitor(LabelActivity.class.getName(),
                            new Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null), true);
                    byte[][] dishOriginal = {null};
                    try (ActivityScenario<MainActivity> page = ActivityScenario.launch(MainActivity.class)) {
                        String confirmed = state.context.getString(R.string.sample_operator_confirmed, staff.name);
                        await(page, activity -> confirmed.equals(text(activity, R.id.operatorValue)));
                        page.recreate();
                        await(page, activity -> confirmed.equals(text(activity, R.id.operatorValue)));
                        assertEquals("同一真实回执只能交付一次，重建沿用已认领凭证", 1, identify.getHits());
                        openCamera(page);
                        lock(page, sdk, "0.124");
                        result(page, "pickstaffChef", "回执厨师");
                        feed(page, "0.124", true);
                        page.onActivity(activity -> {
                            dishOriginal[0] = ((byte[]) field(field(activity, "pending"), "fullJpeg")).clone();
                            assertTrue(activity.findViewById(R.id.saveSample).isEnabled());
                            activity.findViewById(R.id.saveSample).performClick();
                        });
                        awaitCondition(() -> state.store.list("").size() == 1);
                        SampleFaceUiFixture.settle();
                    } finally {
                        instrumentation.removeMonitor(identify);
                        instrumentation.removeMonitor(label);
                    }
                    SampleRecord saved = state.store.list("").get(0);
                    assertEquals("face", saved.operatorSource);
                    assertEquals(staff.id, saved.operatorId);
                    assertEquals(staff.personId, saved.operatorPersonId);
                    assertArrayEquals("Main应归档本人确认的最终完整帧", faceOriginal[0], state.store.faceEvidence(saved.id));
                    assertArrayEquals("菜品仍保存本批重量锁定的另一张原图", dishOriginal[0], state.store.evidence(saved.id));
                    try (ActivityScenario<LabelActivity> detail = ActivityScenario.launch(new Intent(state.context,
                            LabelActivity.class).putExtra("id", saved.id).putExtra("autoPrint", false))) {
                        await(detail, activity -> {
                            ImageView face = activity.findViewById(R.id.labelFaceEvidenceImage);
                            ImageView object = activity.findViewById(R.id.labelEvidenceImage);
                            return face.isShown() && face.getDrawable() != null && object.getDrawable() != null;
                        });
                        detail.onActivity(activity -> assertImageBytes(activity.findViewById(R.id.labelFaceEvidenceImage), faceOriginal[0]));
                        SampleNavigationDeviceTest.capture("sample-confirm-face-and-dish-detail");
                    }
                    assertEquals(0, sdk.learnCalls.get());
                    assertEquals(0, state.sdkGuard.connections());
                }
                assertEquals("身份识别回执不允许写入学习样本", 0, faceSdk.count("register"));
                assertTrue(faceSdk.failures.toString(), faceSdk.failures.isEmpty());
            } finally {
                if (proofToken[0] != null)
                    new SampleFaceProofStore(state.context).discardUnclaimed(proofToken[0]);
                for (SampleRecord row : state.store.list("")) deleteFixturePhoto(state, row);
            }
        }
    }

    private Instrumentation.ActivityResult captureFaceReceipt(SampleFaceUiFixture state, long staffId,
                                                              byte[][] expected) throws Exception {
        if (state.context.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED)
            try (InputStream input = new ParcelFileDescriptor.AutoCloseInputStream(instrumentation.getUiAutomation()
                    .executeShellCommand("pm grant " + state.context.getPackageName() + " " + Manifest.permission.CAMERA))) {
                while (input.read() != -1) {
                }
            }
        FaceCameraFixture[] camera = {null};
        instrumentation.runOnMainSync(() -> {
            try {
                camera[0] = new FaceCameraFixture();
            } catch (Exception failure) {
                throw new AssertionError(failure);
            }
        });
        try (ActivityScenario<FaceActivity> page = ActivityScenario.launchActivityForResult(new Intent(state.context, FaceActivity.class)
                .putExtra(FaceActivity.MODE, FaceActivity.IDENTIFY).putExtra(FaceActivity.STAFF_ID, staffId))) {
            await(page, activity -> {
                androidx.fragment.app.Fragment dialog = activity.getSupportFragmentManager().findFragmentByTag("sample-face-identity");
                return dialog != null && dialog.getView() != null;
            });
            CameraFrame[] frame = {null};
            page.onActivity(activity -> frame[0] = (CameraFrame) field(field(activity, "candidateFrame"), "value"));
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            assertTrue(new YuvImage(frame[0].getNv(), ImageFormat.NV21, frame[0].getWidth(), frame[0].getHeight(), null)
                    .compressToJpeg(new Rect(0, 0, frame[0].getWidth(), frame[0].getHeight()), 95, bytes));
            expected[0] = bytes.toByteArray();
            camera[0].luma(200);
            await(page, activity -> ((CameraFrame) field(field(activity, "latest"), "value")).getNv()[0] != frame[0].getNv()[0]);
            assertEquals("头像读取不能把测试人员同步为无样本", 9102, state.store.staff(staffId).faceUid);
            page.onActivity(activity -> activity.getSupportFragmentManager().findFragmentByTag("sample-face-identity")
                    .requireView().findViewById(R.id.faceIdentityConfirm).performClick());
            awaitCondition(() -> page.getState() == Lifecycle.State.DESTROYED,
                    "有效人脸确认回执应结束识别页；请核对回环样本、人员状态和视频内错误提示");
            return page.getResult();
        } finally {
            instrumentation.runOnMainSync(() -> {
                try {
                    camera[0].close();
                } catch (Exception failure) {
                    throw new AssertionError(failure);
                }
            });
        }
    }

    private static void assertImageBytes(ImageView image, byte[] bytes) {
        Bitmap actual = ((BitmapDrawable) image.getDrawable()).getBitmap();
        Bitmap expected = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
        try {
            assertEquals(expected.getWidth(), actual.getWidth());
            assertEquals(expected.getHeight(), actual.getHeight());
            int[] wanted = new int[expected.getWidth() * expected.getHeight()], shown = new int[wanted.length];
            expected.getPixels(wanted, 0, expected.getWidth(), 0, 0, expected.getWidth(), expected.getHeight());
            actual.getPixels(shown, 0, actual.getWidth(), 0, 0, actual.getWidth(), actual.getHeight());
            assertArrayEquals("详情展示本次确认原图的实际像素", wanted, shown);
        } finally {
            expected.recycle();
        }
    }

    @Test
    public void confirmationProgressStaysVisibleWhileTheNextReplyIsPending() throws Exception {
        try (SampleFaceUiFixture state = new SampleFaceUiFixture()) {
            state.blockEntryHardware();
            long stall = state.store.putEntry("stall", "确认进度档口").id;
            SampleStore.Entry dish = state.store.saveDish(0, "确认进度菜品", stall);
            try (RecognitionFixture sdk = new RecognitionFixture(state);
                 ActivityScenario<MainActivity> page = ActivityScenario.launch(MainActivity.class)) {
                sdk.clazz = dish.clazz;
                openCamera(page);
                RecognitionCall first = nextCall(page, sdk, "0.124");
                page.onActivity(activity -> assertEquals("正在识别菜品…", text(activity, R.id.sampleHint)));
                first.release.countDown();
                pumpUntil(page, "0.124", activity -> cycle(activity).count() == 1);
                RecognitionCall second = nextCall(page, sdk, "0.124");
                // 第二次 SDK 回执保持阻塞，跨过两轮 600ms 刷新，同时接收新鲜稳定秤读数。
                long blockedUntil = SystemClock.elapsedRealtime() + 1300;
                do {
                    feed(page, "0.124", true);
                    page.onActivity(activity -> {
                        assertTrue((Boolean) field(activity, "recognizing"));
                        assertEquals("菜品确认中 1/3", text(activity, R.id.sampleHint));
                        assertNull("累计尚未完成时不能提前锁定图片", field(activity, "pending"));
                        assertFalse(activity.findViewById(R.id.saveSample).isEnabled());
                    });
                    SystemClock.sleep(100);
                } while (SystemClock.elapsedRealtime() < blockedUntil);
                second.release.countDown();
                pumpUntil(page, "0.124", activity -> cycle(activity).count() == 2);
                RecognitionCall third = nextCall(page, sdk, "0.124");
                page.onActivity(activity -> assertEquals("菜品确认中 2/3", text(activity, R.id.sampleHint)));
                third.release.countDown();
                pumpUntil(page, "0.124", activity -> field(activity, "pending") != null);
                page.onActivity(activity -> assertEquals("已锁定本次图片，请核对菜品和资料后确认留样",
                        text(activity, R.id.sampleHint)));
                assertTrue(state.store.list("").isEmpty());
                assertEquals(0, sdk.learnCalls.get());
                assertEquals(0, state.sdkGuard.connections());
            }
        }
    }

    @Test
    public void configuredConfirmationCountsRequireThatManyRepliesBeforeLocking() throws Exception {
        for (int required : new int[]{2, 5}) {
            try (SampleFaceUiFixture state = new SampleFaceUiFixture()) {
                state.blockEntryHardware();
                long stall = state.store.putEntry("stall", "确认次数档口").id;
                SampleStore.Entry dish = state.store.saveDish(0, "确认次数菜品", stall);
                try (RecognitionFixture sdk = new RecognitionFixture(state)) {
                    assertTrue(state.preferences.edit().putInt("sample_recognition_confirmations", required).commit());
                    sdk.clazz = dish.clazz;
                    try (ActivityScenario<MainActivity> page = ActivityScenario.launch(MainActivity.class)) {
                        openCamera(page);
                        page.onActivity(activity -> assertEquals(required, cycle(activity).requiredMatches()));
                        for (int matched = 1; matched <= required; matched++) {
                            RecognitionCall call = nextCall(page, sdk, "0.124");
                            page.onActivity(activity -> {
                                assertNull("满足配置次数之前不能锁图", field(activity, "pending"));
                                assertFalse(activity.findViewById(R.id.saveSample).isEnabled());
                            });
                            call.release.countDown();
                            int expected = matched;
                            pumpUntil(page, "0.124", activity -> expected == required
                                    ? field(activity, "pending") != null : cycle(activity).count() == expected);
                        }
                        assertEquals(required, sdk.recognitions.get());
                        page.onActivity(activity -> {
                            assertEquals(required, cycle(activity).count());
                            assertEquals("已锁定本次图片，请核对菜品和资料后确认留样", text(activity, R.id.sampleHint));
                        });
                        assertTrue("达到配置次数只锁定候选，仍须人工保存", state.store.list("").isEmpty());
                    }
                    assertEquals(0, sdk.learnCalls.get());
                    assertEquals(0, state.sdkGuard.connections());
                }
            }
        }
    }

    @Test
    public void threeNewFramesFreezePhotoAndWeightChangesDiscardOldCallbacks() throws Exception {
        try (SampleFaceUiFixture state = new SampleFaceUiFixture()) {
            state.blockEntryHardware();
            long stall = state.store.putEntry("stall", "热菜档").id;
            SampleStore.Entry firstDish = state.store.saveDish(0, "红烧肉", stall);
            SampleStore.Entry nextDish = state.store.saveDish(0, "清炒青菜", stall);
            try (RecognitionFixture sdk = new RecognitionFixture(state);
                 ActivityScenario<MainActivity> page = ActivityScenario.launch(MainActivity.class)) {
                sdk.clazz = firstDish.clazz;
                openCamera(page);
                long firstWeightAt = SystemClock.elapsedRealtime();
                while (SystemClock.elapsedRealtime() - firstWeightAt < 450) {
                    feed(page, "0.124", true);
                    assertEquals("稳定窗口未满不能发起识别", 0, sdk.recognitions.get());
                    SystemClock.sleep(60);
                }
                RecognitionCall first = nextCall(page, sdk, "0.124");
                page.onActivity(activity -> assertNull(field(activity, "pending")));
                first.release.countDown();
                pumpUntil(page, "0.124", activity -> cycle(activity).count() == 1);
                RecognitionCall second = nextCall(page, sdk, "0.124");
                second.release.countDown();
                pumpUntil(page, "0.124", activity -> cycle(activity).count() == 2);
                page.onActivity(activity -> assertNull("两帧尚不能锁图", field(activity, "pending")));
                RecognitionCall third = nextCall(page, sdk, "0.124");
                assertFalse("每次识别必须收到新画面", java.util.Arrays.equals(first.pixels, third.pixels));
                third.release.countDown();
                pumpUntil(page, "0.124", activity -> field(activity, "pending") != null);
                Object[] locked = {null};
                page.onActivity(activity -> {
                    locked[0] = field(activity, "pending");
                    assertFrozen(activity, firstDish.name, third);
                    assertEquals(3, cycle(activity).count());
                });
                SampleNavigationDeviceTest.capture("sample-confirm-locked");
                int callsAtLock = sdk.recognitions.get();
                for (int i = 0; i < 4; i++) {
                    feed(page, "0.124", true);
                    SystemClock.sleep(80);
                }
                assertEquals("同重量锁定期间不能重复识别", callsAtLock, sdk.recognitions.get());
                page.onActivity(activity -> assertSame(locked[0], field(activity, "pending")));

                // 选菜关联读取尚在排队时重量改变，旧回执被丢弃也不能永久卡住 loading。
                CountDownLatch readingBlocked = new CountDownLatch(1), releaseReading = new CountDownLatch(1);
                SampleApplication.getInstance().worker.execute(() -> {
                    readingBlocked.countDown();
                    try {
                        if (!releaseReading.await(5, TimeUnit.SECONDS))
                            throw new AssertionError("选菜关联读取等待超时");
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    }
                });
                assertTrue(readingBlocked.await(5, TimeUnit.SECONDS));
                sdk.clazz = firstDish.clazz;
                try {
                    result(page, "pickDish", nextDish.name);
                    page.onActivity(activity -> assertTrue((Boolean) field(activity, "loadingDishSelection")));
                    feed(page, "0.130", true);
                    page.onActivity(activity -> assertFalse("重量改变须解除已失效的选菜加载状态",
                            (Boolean) field(activity, "loadingDishSelection")));
                } finally {
                    releaseReading.countDown();
                }
                SampleFaceUiFixture.settle();
                page.onActivity(activity -> {
                    assertNull("变化超过5克后须解除旧图锁", field(activity, "pending"));
                    assertEquals(View.GONE, activity.findViewById(R.id.sampleFrozenImage).getVisibility());
                });
                RecognitionCall old = nextCall(page, sdk, "0.130");
                sdk.clazz = nextDish.clazz;
                feed(page, "0.160", true);
                old.release.countDown();
                pumpUntil(page, "0.160", activity -> !(Boolean) field(activity, "recognizing"));
                page.onActivity(activity -> {
                    assertNull("变化前的在途回执不能锁图", field(activity, "pending"));
                    assertEquals(0, cycle(activity).count());
                });
                RecognitionCall finalCall = lock(page, sdk, "0.160");
                page.onActivity(activity -> {
                    assertFrozen(activity, nextDish.name, finalCall);
                    assertEquals(new BigDecimal("0.160"), field(field(activity, "pending"), "weight"));
                });
                assertTrue(state.store.list("").isEmpty());
                assertEquals(0, sdk.learnCalls.get());
                assertEquals(0, state.sdkGuard.connections());
            }
        }
    }

    @Test
    public void confirmationSavesFrozenOriginalAndOnlyCorrectedDishLearnsItsSmallCrop() throws Exception {
        for (boolean correctDish : new boolean[]{false, true}) {
            try (SampleFaceUiFixture state = new SampleFaceUiFixture()) {
                state.blockEntryHardware();
                long stall = state.store.putEntry("stall", "热菜档").id;
                SampleStore.Entry original = state.store.saveDish(0, "红烧肉", stall);
                SampleStore.Entry corrected = state.store.saveDish(0, "清炒青菜", stall);
                state.store.putEntry("staff", "隔离厨师");
                state.store.putEntry("staff", "隔离留样员");
                SampleRecord saved = null;
                try (RecognitionFixture sdk = new RecognitionFixture(state)) {
                    sdk.clazz = original.clazz;
                    Instrumentation.ActivityMonitor label = instrumentation.addMonitor(LabelActivity.class.getName(),
                            new Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null), true);
                    byte[][] expected = {null, null};
                    try (ActivityScenario<MainActivity> page = ActivityScenario.launch(MainActivity.class)) {
                        openCamera(page);
                        lock(page, sdk, "0.124");
                        result(page, "pickstaffChef", "隔离厨师");
                        result(page, "pickstaffOperator", "隔离留样员");
                        if (correctDish) {
                            Object[] before = {null};
                            page.onActivity(activity -> before[0] = field(activity, "pending"));
                            result(page, "pickDish", corrected.name);
                            await(page, activity -> corrected.name.equals(text(activity, R.id.dishValue))
                                    && !(Boolean) field(activity, "loadingDishSelection"));
                            page.onActivity(activity -> {
                                assertSame("手工纠正菜品不能替换锁定图片", before[0], field(activity, "pending"));
                                assertTrue(cycle(activity).isLocked());
                            });
                            SampleNavigationDeviceTest.capture("sample-confirm-corrected");
                        }
                        feed(page, "0.124", true);
                        page.onActivity(activity -> {
                            Object pending = field(activity, "pending");
                            expected[0] = ((byte[]) field(pending, "fullJpeg")).clone();
                            expected[1] = ((MaterialRgbFrame) field(pending, "sampleRgb")).pixels.clone();
                            assertTrue(activity.findViewById(R.id.saveSample).isEnabled());
                            activity.findViewById(R.id.saveSample).performClick();
                        });
                        awaitCondition(() -> state.store.list("").size() == 1);
                        SampleFaceUiFixture.settle();
                        saved = state.store.list("").get(0);
                        assertEquals(correctDish ? corrected.clazz : original.clazz, saved.clazz);
                        assertEquals(correctDish ? corrected.name : original.name, saved.dish);
                        assertEquals("124", saved.grams);
                        assertEquals("电子秤", saved.weightSource);
                        assertArrayEquals("留样保存本轮锁定原图，不可在确认时另拍", expected[0], state.store.evidence(saved.id));
                        assertFalse(saved.evidencePath.isEmpty());
                        assertEquals(correctDish ? 1 : 0, sdk.learnCalls.get());
                        if (correctDish) {
                            assertEquals(corrected.clazz, sdk.learnedClass);
                            assertArrayEquals("纠错学习必须使用同帧框内小图", expected[1], sdk.learnedImage);
                            assertTrue(64 * 48 * 3 > expected[1].length);
                        }
                    } finally {
                        instrumentation.removeMonitor(label);
                    }
                    assertNotNull(saved);
                    try (ActivityScenario<LabelActivity> detail = ActivityScenario.launch(new Intent(state.context,
                            LabelActivity.class).putExtra("id", saved.id).putExtra("autoPrint", false))) {
                        await(detail, activity -> {
                            ImageView image = activity.findViewById(R.id.labelEvidenceImage);
                            return image != null && image.getVisibility() == View.VISIBLE && image.getDrawable() != null;
                        });
                        detail.onActivity(activity -> {
                            ImageView image = activity.findViewById(R.id.labelEvidenceImage);
                            Bitmap photo = ((BitmapDrawable) image.getDrawable()).getBitmap();
                            assertEquals(64, photo.getWidth());
                            assertEquals(48, photo.getHeight());
                        });
                        SampleNavigationDeviceTest.capture("sample-confirm-detail");
                    }
                    assertEquals(0, state.sdkGuard.connections());
                } finally {
                    // 即使保存后的断言中止，也只清理此隔离库创建的照片，避免遗留测试素材。
                    for (SampleRecord row : state.store.list(""))
                        if (row.evidencePath != null && !row.evidencePath.isEmpty())
                            deleteFixturePhoto(state, row);
                }
            }
        }
    }

    @Test
    public void oldManualGramsAndForgedFragmentResultCannotBypassMissingOrUnstableScale() throws Exception {
        try (SampleFaceUiFixture state = new SampleFaceUiFixture()) {
            state.blockEntryHardware();
            assertTrue(state.preferences.edit().putString("manual_grams", "999").commit());
            long stall = state.store.putEntry("stall", "热菜档").id;
            SampleStore.Entry dish = state.store.saveDish(0, "红烧肉", stall);
            try (RecognitionFixture sdk = new RecognitionFixture(state);
                 ActivityScenario<MainActivity> page = ActivityScenario.launch(MainActivity.class)) {
                sdk.clazz = dish.clazz;
                openCamera(page);
                result(page, "pickDish", dish.name);
                result(page, "pickstaffChef", "隔离厨师");
                result(page, "pickstaffOperator", "隔离留样员");
                Bundle fake = new Bundle();
                fake.putString("value", "999");
                page.onActivity(activity -> {
                    activity.getSupportFragmentManager().setFragmentResult("editGrams", fake);
                    invoke(activity, "save");
                    assertNull("断秤时不可创建保存任务", activity.getSupportFragmentManager().findFragmentByTag("work"));
                    assertFalse(activity.findViewById(R.id.saveSample).isEnabled());
                    assertFalse("旧手工重量不应显示为当前重量", text(activity, R.id.gramsValue).contains("999"));
                });
                feed(page, "0.124", false);
                page.onActivity(activity -> invoke(activity, "save"));
                assertTrue(state.store.list("").isEmpty());
                assertEquals(0, sdk.learnCalls.get());
                assertEquals(0, sdk.recognitions.get());
                page.onActivity(activity -> invoke(activity, "retryRecognize"));
                lock(page, sdk, "0.124");
                page.onActivity(activity -> {
                    set(activity, "reading", null);
                    set(activity, "stable", false);
                    invoke(activity, "save");
                    assertNull("已锁图但断秤也必须取消候选", field(activity, "pending"));
                    assertFalse(activity.findViewById(R.id.saveSample).isEnabled());
                });
                assertTrue(state.store.list("").isEmpty());
                assertEquals(0, sdk.learnCalls.get());
            }
        }
    }

    @Test
    public void correctionWriteWithUnknownResultCannotBeRetriedByConfirmingAgain() throws Exception {
        try (SampleFaceUiFixture state = new SampleFaceUiFixture()) {
            state.blockEntryHardware();
            long stall = state.store.putEntry("stall", "热菜档").id;
            SampleStore.Entry original = state.store.saveDish(0, "红烧肉", stall);
            SampleStore.Entry corrected = state.store.saveDish(0, "清炒青菜", stall);
            try (RecognitionFixture sdk = new RecognitionFixture(state);
                 ActivityScenario<MainActivity> page = ActivityScenario.launch(MainActivity.class)) {
                sdk.clazz = original.clazz;
                sdk.unknownLearn = true;
                openCamera(page);
                lock(page, sdk, "0.124");
                result(page, "pickstaffChef", "隔离厨师");
                result(page, "pickstaffOperator", "隔离留样员");
                result(page, "pickDish", corrected.name);
                await(page, activity -> corrected.name.equals(text(activity, R.id.dishValue))
                        && !(Boolean) field(activity, "loadingDishSelection"));
                feed(page, "0.124", true);
                page.onActivity(activity -> activity.findViewById(R.id.saveSample).performClick());
                await(page, activity -> sdk.learnCalls.get() == 1 && !(Boolean) field(activity, "busy"));
                page.onActivity(activity -> {
                    assertTrue((Boolean) field(field(activity, "pending"), "learningUnknown"));
                    invoke(activity, "save");
                    invoke(activity, "save");
                });
                SampleFaceUiFixture.settle();
                assertEquals("未知学习写入不得通过重复确认重放", 1, sdk.learnCalls.get());
                assertTrue("纠错学习未确认不能写入留样记录", state.store.list("").isEmpty());
                assertEquals(0, state.sdkGuard.connections());
            }
        }
    }

    private void openCamera(ActivityScenario<MainActivity> page) {
        page.onActivity(activity -> invoke(activity, "startCamera"));
        await(page, activity -> field(activity, "latest") != null);
    }

    private RecognitionCall lock(ActivityScenario<MainActivity> page, RecognitionFixture fixture, String kg) {
        RecognitionCall last = null;
        for (int index = 0; index < 3; index++) {
            last = nextCall(page, fixture, kg);
            last.release.countDown();
            final int expected = index + 1;
            pumpUntil(page, kg, activity -> expected == 3 ? field(activity, "pending") != null
                    : cycle(activity).count() == expected);
        }
        return last;
    }

    private RecognitionCall nextCall(ActivityScenario<MainActivity> page, RecognitionFixture fixture, String kg) {
        final RecognitionCall[] result = {null};
        pumpUntil(page, kg, activity -> {
            result[0] = fixture.queued.poll();
            return result[0] != null;
        });
        return result[0];
    }

    private void feed(ActivityScenario<MainActivity> page, String kg, boolean stable) {
        page.onActivity(activity -> {
            set(activity, "reading", new ScaleReading(new BigDecimal(kg), stable, SystemClock.elapsedRealtime()));
            set(activity, "stable", stable);
            invoke(activity, "autoRecognize");
            invoke(activity, "renderWeight");
        });
    }

    private void pumpUntil(ActivityScenario<MainActivity> page, String kg, Predicate<MainActivity> ready) {
        long deadline = SystemClock.elapsedRealtime() + 12000;
        do {
            feed(page, kg, true);
            boolean[] complete = {false};
            page.onActivity(activity -> complete[0] = ready.test(activity));
            if (complete[0]) return;
            SystemClock.sleep(60);
        } while (SystemClock.elapsedRealtime() < deadline);
        fail("留样锁图专项回归等待超时");
    }

    private static <T extends Activity> void await(ActivityScenario<T> page, Predicate<T> ready) {
        long deadline = SystemClock.elapsedRealtime() + 12000;
        do {
            boolean[] complete = {false};
            page.onActivity(activity -> complete[0] = ready.test(activity));
            if (complete[0]) return;
            SystemClock.sleep(60);
        } while (SystemClock.elapsedRealtime() < deadline);
        fail("留样页面未达到预期状态");
    }

    private static void awaitCondition(BooleanSupplier condition) {
        awaitCondition(condition, "留样保存未达到预期状态");
    }

    private static void awaitCondition(BooleanSupplier condition, String message) {
        long deadline = SystemClock.elapsedRealtime() + 12000;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (condition.getAsBoolean()) return;
            SystemClock.sleep(60);
        }
        fail(message);
    }

    private static SampleRecognitionCycle cycle(MainActivity activity) {
        return (SampleRecognitionCycle) field(activity, "cycle");
    }

    private static void result(ActivityScenario<MainActivity> page, String key, String value) {
        page.onActivity(activity -> {
            Bundle result = new Bundle();
            result.putString("id", value);
            activity.getSupportFragmentManager().setFragmentResult(key, result);
        });
    }

    private static void assertFrozen(MainActivity activity, String dish, RecognitionCall call) {
        Object pending = field(activity, "pending");
        assertNotNull(pending);
        assertEquals(dish, text(activity, R.id.dishValue));
        ImageView image = activity.findViewById(R.id.sampleFrozenImage);
        assertEquals(View.VISIBLE, image.getVisibility());
        Bitmap frozen = ((BitmapDrawable) image.getDrawable()).getBitmap();
        int[] pixels = new int[frozen.getWidth() * frozen.getHeight()];
        frozen.getPixels(pixels, 0, frozen.getWidth(), 0, 0, frozen.getWidth(), frozen.getHeight());
        assertArrayEquals("锁定图须来自同轮识别输入的原尺寸像素", call.pixels, pixels);
        Object boxes = field(activity, "boxes");
        assertEquals(dish, field(boxes, "label"));
        assertEquals(1, ((List<?>) field(boxes, "boxes")).size());
        MaterialRgbFrame small = (MaterialRgbFrame) field(pending, "sampleRgb");
        Bitmap cropped = Bitmap.createBitmap(frozen, 8, 6, 32, 30);
        try {
            assertEquals(32, small.width);
            assertEquals(30, small.height);
            assertArrayEquals("同轮小图必须准确裁出菜品框", SdkImage.rgb888(cropped).getBytes(), small.pixels);
        } finally {
            cropped.recycle();
        }
    }

    private static String text(Activity activity, int id) {
        return ((TextView) activity.findViewById(id)).getText().toString();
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
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError("读取专项回归状态失败：" + name, failure);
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

    private static void deleteFixturePhoto(SampleFaceUiFixture state, SampleRecord saved) throws Exception {
        assertTrue(saved.evidencePath.matches("evidence/samples/[0-9]{18}\\.jpg"));
        File path = new File(state.context.getFilesDir(), saved.evidencePath).getCanonicalFile();
        File directory = new File(state.context.getFilesDir(), "evidence/samples").getCanonicalFile();
        assertEquals(directory, path.getParentFile());
        assertTrue(!path.exists() || path.delete());
        if (saved.faceEvidencePath != null && !saved.faceEvidencePath.isEmpty()) {
            assertTrue(saved.faceEvidencePath.matches("evidence/samples/[0-9]{18}-face\\.jpg"));
            File face = new File(state.context.getFilesDir(), saved.faceEvidencePath).getCanonicalFile();
            assertEquals(directory, face.getParentFile());
            assertTrue(!face.exists() || face.delete());
        }
    }

    private static final class RecognitionCall {
        final String clazz;
        final int[] pixels;
        final CountDownLatch release = new CountDownLatch(1);

        RecognitionCall(String clazz, SdkImage image) {
            this.clazz = clazz;
            assertEquals(SdkImage.FORMAT_RGB888, image.getFormat());
            byte[] bytes = image.getBytes();
            pixels = new int[image.getWidth() * image.getHeight()];
            for (int index = 0, offset = 0; index < pixels.length; index++, offset += 3) {
                pixels[index] = 0xff000000 | (bytes[offset] & 255) << 16
                        | (bytes[offset + 1] & 255) << 8 | (bytes[offset + 2] & 255);
            }
        }
    }

    private final class RecognitionFixture implements AutoCloseable {
        final SampleApplication app = SampleApplication.getInstance();
        final SampleSdk previous = app.sdk;
        final SamplePrintJobs previousPrintJobs = app.printJobs;
        final String printJournal = "sample-capture-print-test-" + UUID.randomUUID();
        final SamplePrintJobs isolatedPrintJobs;
        final SampleFaceUiFixture state;
        final BlockingQueue<RecognitionCall> queued = new LinkedBlockingQueue<>();
        final List<RecognitionCall> allCalls = new CopyOnWriteArrayList<>();
        final AtomicInteger recognitions = new AtomicInteger(), learnCalls = new AtomicInteger();
        final AtomicInteger isolatedPrints = new AtomicInteger();
        final SampleCaptureCameraFixture camera;
        volatile String clazz;
        volatile String learnedClass;
        volatile byte[] learnedImage;
        volatile boolean unknownLearn;

        RecognitionFixture(SampleFaceUiFixture state) throws Exception {
            this.state = state;
            // 保存任务也可能自动发起打印；替换整个发送入口，不能只拦截详情页跳转。
            isolatedPrintJobs = new SamplePrintJobs(state.context, (context, device, paper, label) -> {
                assertNotNull("打印替身仅检查标签，不连接任何实体设备", label);
                assertFalse(label.isRecycled());
                isolatedPrints.incrementAndGet();
            }, printJournal);
            assertTrue(state.preferences.edit().putInt("sample_recognition_confirmations", 3)
                    .putString("camera_source", CameraController.CAMERA2)
                    .putString("material_camera_type", CameraController.CAMERA2)
                    .putString("material_camera_id", "isolated-sample-capture").putString("material_resolution", "64*48")
                    .putInt("material_rotation", 0).putBoolean("material_mirror", false)
                    .putString(SPManager.SP_RECOGNIZE_AREA, "{\"width\":64,\"height\":48,\"points\":[{\"x\":0,\"y\":0},{\"x\":64,\"y\":0},{\"x\":64,\"y\":48},{\"x\":0,\"y\":48}]}").commit());
            SampleSdk sdk = new SampleSdk(state.context);
            StatusSnapshot ready = new StatusSnapshot(0, "", "fixture", "", "", "fixture", false,
                    true, "READY", true, false, "", System.currentTimeMillis(), true);
            HuoyanSdkClient client = (HuoyanSdkClient) Proxy.newProxyInstance(HuoyanSdkClient.class.getClassLoader(),
                    new Class[]{HuoyanSdkClient.class}, (proxy, method, arguments) -> {
                        switch (method.getName()) {
                            case "isConnected":
                                return true;
                            case "initialize":
                                return new BaseResult(0, "");
                            case "getStatus":
                                return ready;
                            case "recognize": {
                                RecognitionCall call = new RecognitionCall(clazz, (SdkImage) arguments[0]);
                                allCalls.add(call);
                                recognitions.incrementAndGet();
                                queued.add(call);
                                if (!call.release.await(8, TimeUnit.SECONDS))
                                    throw new AssertionError("隔离菜品识别回执等待超时");
                                return new RecognizeResult(0, "", Collections.singletonList(
                                        new RecognitionItem(call.clazz, .99, 8, 6, 40, 36)));
                            }
                            case "detect":
                                return new DetectResult(0, "", Collections.singletonList(
                                        new DetectBox(8, 6, 32, 30, .99)));
                            case "learn":
                                learnCalls.incrementAndGet();
                                learnedImage = ((SdkImage) arguments[0]).getBytes().clone();
                                learnedClass = (String) arguments[1];
                                if (unknownLearn) throw new IOException("隔离回归模拟写入回执丢失");
                                return new LearnResult(0, "", 9000L + learnCalls.get());
                            case "connect":
                            case "close":
                                return null;
                            case "toString":
                                return "隔离留样识别客户端";
                            default:
                                throw new AssertionError("禁止专项回归调用外部能力：" + method.getName());
                        }
                    });
            set(sdk, "client", client);
            set(sdk, "endpoint", sdk.endpoint());
            set(sdk, "selectedConnection", sdk.connectionKey());
            SampleCaptureCameraFixture[] created = {null};
            instrumentation.runOnMainSync(() -> {
                try {
                    app.sdk = sdk;
                    app.printJobs = isolatedPrintJobs;
                    CameraController.getInstance().selectType(CameraController.CAMERA2);
                    created[0] = new SampleCaptureCameraFixture();
                    Method setValue = LiveData.class.getDeclaredMethod("setValue", Object.class);
                    setValue.setAccessible(true);
                    setValue.invoke(app.sdkState, new SdkState(ready, "", true));
                } catch (Exception failure) {
                    throw new AssertionError(failure);
                }
            });
            camera = created[0];
        }

        @Override
        public void close() throws Exception {
            for (RecognitionCall call : allCalls) call.release.countDown();
            try {
                SampleFaceUiFixture.settle();
                ExecutorService printWorker = (ExecutorService) field(isolatedPrintJobs, "worker");
                printWorker.submit(() -> {
                }).get(10, TimeUnit.SECONDS);
                isolatedPrintJobs.close();
                assertTrue("隔离打印线程必须结束后才恢复正式发送入口",
                        printWorker.awaitTermination(10, TimeUnit.SECONDS));
                instrumentation.waitForIdleSync();
            } finally {
                isolatedPrintJobs.close();
                instrumentation.runOnMainSync(() -> {
                    try {
                        camera.close();
                    } catch (Exception failure) {
                        throw new AssertionError(failure);
                    } finally {
                        app.sdk = previous;
                        app.printJobs = previousPrintJobs;
                    }
                });
                state.context.deleteSharedPreferences(printJournal);
            }
        }
    }
}
