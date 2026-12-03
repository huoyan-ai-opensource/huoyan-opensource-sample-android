package cc.huoyan.sample;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.BitmapDrawable;
import android.os.SystemClock;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.fragment.app.Fragment;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;

import cc.huoyan.sample.device.print.SamplePrintJobs;
import cc.huoyan.sample.domain.SampleRecord;
import cc.huoyan.sample.domain.SampleStaff;
import cc.huoyan.sample.ui.LabelActivity;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static org.junit.Assert.*;

/**
 * 详情照片回归只使用隔离库及该库新建的合成图片，不移动或修改正式留样照片。
 */
@RunWith(AndroidJUnit4.class)
public final class SampleEvidenceUiDeviceTest {
    @Test
    public void historyWithoutEvidenceUsesGenericEmptyImageCardBesideTheDetails() throws Exception {
        try (Fixture fixture = new Fixture()) {
            SampleRecord history = fixture.save(false);
            try (ActivityScenario<LabelActivity> page = fixture.open(history)) {
                landscape(page);
                await(page, activity -> activity.getString(R.string.sample_evidence_empty)
                        .equals(text(activity, R.id.labelEvidenceStatus)));
                page.onActivity(activity -> {
                    assertLayout(activity);
                    assertEquals(View.VISIBLE, activity.findViewById(R.id.labelEvidenceEmpty).getVisibility());
                    assertTrue("无照片仍保留居中的图片空态图标", activity.findViewById(R.id.labelEvidenceEmptyIcon).isShown());
                    assertEquals(View.GONE, activity.findViewById(R.id.labelEvidenceImage).getVisibility());
                    assertEquals(View.GONE, activity.findViewById(R.id.labelEvidenceRetry).getVisibility());
                    assertEquals(View.GONE, activity.findViewById(R.id.labelEvidenceDescription).getVisibility());
                    assertEquals("历史身份记录也不能伪造人脸凭证卡", View.GONE,
                            activity.findViewById(R.id.labelFaceEvidenceCard).getVisibility());
                    assertFalse("不再区分旧历史或显示缺少证据的技术说明",
                            text(activity, R.id.labelEvidenceStatus).contains("历史"));
                });
                SampleNavigationDeviceTest.capture("sample-detail-empty-photo");
                page.recreate();
                await(page, activity -> activity.getString(R.string.sample_evidence_empty)
                        .equals(text(activity, R.id.labelEvidenceStatus)));
                page.onActivity(SampleEvidenceUiDeviceTest::assertLayout);
            }
            fixture.assertNoPrintOrSdkWrites();
        }
    }

    @Test
    public void confirmedFacePhotoIsShownOnlyForThatRecordAndStillEnlargesAfterRecreation() throws Exception {
        try (Fixture fixture = new Fixture()) {
            byte[] face = jpeg(48, 80, 31);
            SampleRecord saved = fixture.saveFace(face);
            try (ActivityScenario<LabelActivity> page = fixture.open(saved)) {
                landscape(page);
                await(page, SampleEvidenceUiDeviceTest::facePhotoLoaded);
                page.onActivity(activity -> {
                    assertTrue(activity.findViewById(R.id.labelFaceEvidenceCard).isShown());
                    assertPhoto(activity.findViewById(R.id.labelEvidenceImage), fixture.jpeg);
                    assertPhoto(activity.findViewById(R.id.labelFaceEvidenceImage), face);
                });
                page.recreate();
                await(page, SampleEvidenceUiDeviceTest::facePhotoLoaded);
                onView(withId(R.id.labelFaceEvidenceImage)).perform(scrollTo(), click());
                await(page, activity -> {
                    Fragment modal = activity.getSupportFragmentManager().findFragmentByTag("sampleFaceEvidence");
                    return modal != null && modal.getView() != null
                            && ((ImageView) modal.requireView().findViewById(R.id.sampleEvidenceImage)).getDrawable() != null;
                });
                page.onActivity(activity -> {
                    Fragment modal = activity.getSupportFragmentManager().findFragmentByTag("sampleFaceEvidence");
                    assertPhoto(modal.requireView().findViewById(R.id.sampleEvidenceImage), face);
                });
                SampleNavigationDeviceTest.capture("sample-detail-face-photo-enlarged");
                onView(withId(R.id.sampleEvidenceClose)).inRoot(isDialog()).perform(click());
                await(page, activity -> activity.getSupportFragmentManager().findFragmentByTag("sampleFaceEvidence") == null);
                assertArrayEquals(face, fixture.state.store.faceEvidence(saved.id));
            }
            SampleRecord manual = fixture.save(true);
            try (ActivityScenario<LabelActivity> page = fixture.open(manual)) {
                await(page, SampleEvidenceUiDeviceTest::photoLoaded);
                page.onActivity(activity -> assertEquals("手选留样人不展示人脸图片或空白占位", View.GONE,
                        activity.findViewById(R.id.labelFaceEvidenceCard).getVisibility()));
            }
            fixture.assertNoPrintOrSdkWrites();
        }
    }

    @Test
    public void savedPhotoLoadsOnTheRightAndCanBeEnlargedAfterRecreation() throws Exception {
        try (Fixture fixture = new Fixture()) {
            SampleRecord saved = fixture.save(true);
            try (ActivityScenario<LabelActivity> page = fixture.open(saved)) {
                landscape(page);
                await(page, SampleEvidenceUiDeviceTest::photoLoaded);
                page.onActivity(activity -> {
                    assertLayout(activity);
                    assertEquals(View.GONE, activity.findViewById(R.id.labelEvidenceEmpty).getVisibility());
                    assertPhoto((ImageView) activity.findViewById(R.id.labelEvidenceImage), fixture.jpeg);
                });
                SampleNavigationDeviceTest.capture("sample-detail-photo-right");
                page.recreate();
                await(page, SampleEvidenceUiDeviceTest::photoLoaded);
                onView(withId(R.id.labelEvidenceImage)).perform(click());
                await(page, activity -> {
                    View modal = evidenceDialog(activity);
                    return modal != null && ((ImageView) modal.findViewById(R.id.sampleEvidenceImage)).getDrawable() != null;
                });
                page.onActivity(activity -> assertPhoto((ImageView) evidenceDialog(activity)
                        .findViewById(R.id.sampleEvidenceImage), fixture.jpeg));
                SampleNavigationDeviceTest.capture("sample-detail-photo-enlarged");
                onView(withId(R.id.sampleEvidenceClose)).inRoot(isDialog()).perform(click());
                await(page, activity -> evidenceDialog(activity) == null && photoLoaded(activity));
                assertArrayEquals("放大与页面重建不能更换留样原图", fixture.jpeg, fixture.state.store.evidence(saved.id));
            }
            fixture.assertNoPrintOrSdkWrites();
        }
    }

    @Test
    public void missingIsolatedPhotoShowsRetryAndLoadsTheSamePhotoWhenRestored() throws Exception {
        try (Fixture fixture = new Fixture()) {
            SampleRecord saved = fixture.save(true);
            File original = fixture.photo(saved);
            File moved = new File(original.getParentFile(), saved.id + "-qa-missing.jpg").getCanonicalFile();
            assertEquals(original.getParentFile(), moved.getParentFile());
            assertFalse(moved.exists());
            fixture.photos.add(moved);
            assertTrue("只临时移开本测试刚创建的照片", original.renameTo(moved));
            try (ActivityScenario<LabelActivity> page = fixture.open(saved)) {
                landscape(page);
                await(page, SampleEvidenceUiDeviceTest::photoRetryVisible);
                page.onActivity(activity -> {
                    assertLayout(activity);
                    assertTrue(activity.findViewById(R.id.labelEvidenceEmptyIcon).isShown());
                    assertEquals(activity.getString(R.string.sample_evidence_unavailable), text(activity, R.id.labelEvidenceStatus));
                    assertEquals(View.GONE, activity.findViewById(R.id.labelEvidenceImage).getVisibility());
                });
                SampleNavigationDeviceTest.capture("sample-detail-photo-retry");
                onView(withId(R.id.labelEvidenceRetry)).perform(click());
                await(page, SampleEvidenceUiDeviceTest::photoRetryVisible);
                assertTrue("照片仍缺失时重试不得伪造成功", moved.isFile());
                assertTrue(moved.renameTo(original));
                onView(withId(R.id.labelEvidenceRetry)).perform(click());
                await(page, SampleEvidenceUiDeviceTest::photoLoaded);
                page.onActivity(activity -> {
                    assertEquals(View.GONE, activity.findViewById(R.id.labelEvidenceEmpty).getVisibility());
                    assertPhoto((ImageView) activity.findViewById(R.id.labelEvidenceImage), fixture.jpeg);
                });
                SampleNavigationDeviceTest.capture("sample-detail-photo-recovered");
                assertArrayEquals(fixture.jpeg, fixture.state.store.evidence(saved.id));
            } finally {
                // 异常时也只恢复本测试路径，不扫描其他文件或修改正式照片。
                if (moved.exists() && !original.exists()) assertTrue(moved.renameTo(original));
            }
            fixture.assertNoPrintOrSdkWrites();
        }
    }

    private static void landscape(ActivityScenario<LabelActivity> page) {
        page.onActivity(activity -> activity.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE));
        await(page, activity -> activity.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE
                && activity.findViewById(R.id.labelDetailsCard) != null
                && activity.findViewById(R.id.labelImageCard).getWidth() > 0);
    }

    private static void assertLayout(LabelActivity activity) {
        View details = activity.findViewById(R.id.labelDetailsCard), image = activity.findViewById(R.id.labelImageCard);
        int[] left = new int[2], right = new int[2];
        details.getLocationOnScreen(left);
        image.getLocationOnScreen(right);
        assertTrue("留样资料在左，图片卡片在右", left[0] + details.getWidth() <= right[0]);
        assertEquals("横屏资料与图片沿用4:6分栏", 4f / 6f,
                details.getWidth() / (float) image.getWidth(), .025f);
        assertEquals("两栏上沿对齐", left[1], right[1]);
        int legacy = activity.getResources().getIdentifier("labelImage", "id", activity.getPackageName());
        assertTrue("详情不再显示标签样式预览", legacy == 0 || activity.findViewById(legacy) == null);
    }

    private static boolean photoLoaded(LabelActivity activity) {
        ImageView image = activity.findViewById(R.id.labelEvidenceImage);
        return image != null && image.getVisibility() == View.VISIBLE && image.getDrawable() != null;
    }

    private static boolean facePhotoLoaded(LabelActivity activity) {
        ImageView image = activity.findViewById(R.id.labelFaceEvidenceImage);
        return image != null && image.getVisibility() == View.VISIBLE && image.getDrawable() != null;
    }

    private static boolean photoRetryVisible(LabelActivity activity) {
        return activity.findViewById(R.id.labelEvidenceRetry).getVisibility() == View.VISIBLE
                && activity.getString(R.string.sample_evidence_unavailable).equals(text(activity, R.id.labelEvidenceStatus));
    }

    private static View evidenceDialog(LabelActivity activity) {
        Fragment fragment = activity.getSupportFragmentManager().findFragmentByTag("sampleEvidence");
        return fragment == null ? null : fragment.getView();
    }

    private static String text(Activity activity, int id) {
        return ((TextView) activity.findViewById(id)).getText().toString();
    }

    private static void assertPhoto(ImageView view, byte[] jpeg) {
        assertTrue(view.getDrawable() instanceof BitmapDrawable);
        Bitmap actual = ((BitmapDrawable) view.getDrawable()).getBitmap();
        Bitmap expected = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length);
        try {
            assertEquals(expected.getWidth(), actual.getWidth());
            assertEquals(expected.getHeight(), actual.getHeight());
            int[] a = new int[actual.getWidth() * actual.getHeight()], b = new int[a.length];
            actual.getPixels(a, 0, actual.getWidth(), 0, 0, actual.getWidth(), actual.getHeight());
            expected.getPixels(b, 0, expected.getWidth(), 0, 0, expected.getWidth(), expected.getHeight());
            assertArrayEquals("详情与放大使用这条记录的同一张原图", b, a);
        } finally {
            expected.recycle();
        }
    }

    private static <T extends Activity> void await(ActivityScenario<T> page, Predicate<T> ready) {
        long deadline = SystemClock.elapsedRealtime() + 12000;
        while (SystemClock.elapsedRealtime() < deadline) {
            boolean[] complete = {false};
            page.onActivity(activity -> complete[0] = ready.test(activity));
            if (complete[0]) return;
            SystemClock.sleep(60);
        }
        fail("留样照片界面回归等待超时");
    }

    private static byte[] jpeg() {
        return jpeg(80, 60, 0);
    }

    private static byte[] jpeg(int width, int height, int offset) {
        Bitmap image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        try {
            for (int y = 0; y < image.getHeight(); y++)
                for (int x = 0; x < image.getWidth(); x++)
                    image.setPixel(x, y, 0xff000000 | ((x * 3 + offset) % 256 << 16)
                            | ((y * 4 + offset) % 256 << 8) | ((x + y + offset) % 256));
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            assertTrue(image.compress(Bitmap.CompressFormat.JPEG, 95, bytes));
            return bytes.toByteArray();
        } finally {
            image.recycle();
        }
    }

    private static final class Fixture implements AutoCloseable {
        final SampleFaceUiFixture state = new SampleFaceUiFixture();
        final SampleApplication app = SampleApplication.getInstance();
        final SamplePrintJobs originalPrintJobs = app.printJobs;
        final String journal = "sample-evidence-ui-print-" + UUID.randomUUID();
        final AtomicInteger prints = new AtomicInteger();
        final SamplePrintJobs isolatedPrintJobs;
        final byte[] jpeg = jpeg();
        final List<File> photos = new ArrayList<>();

        Fixture() throws Exception {
            isolatedPrintJobs = new SamplePrintJobs(state.context, (context, device, paper, label) -> {
                prints.incrementAndGet();
                throw new IOException("图片详情回归禁止打印");
            }, journal);
            InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> app.printJobs = isolatedPrintJobs);
        }

        SampleRecord save(boolean withPhoto) throws Exception {
            SampleRecord row = record();
            SampleRecord saved = withPhoto ? state.store.save(row, jpeg) : state.store.save(row);
            if (withPhoto) photos.add(photo(saved));
            return saved;
        }

        SampleRecord saveFace(byte[] face) throws Exception {
            SampleRecord row = record();
            long staffId = state.store.putEntry("staff", row.operator).id;
            state.store.updateStaffFace(staffId, 775, SampleApplication.getInstance().sdk.connectionKey());
            SampleStaff staff = state.store.staff(staffId);
            row.operatorSource = "face";
            row.operatorId = staff.id;
            row.operatorPersonId = staff.personId;
            row.operatorEndpoint = staff.faceEndpoint;
            row.operatorVerifiedAt = System.currentTimeMillis();
            SampleRecord saved = state.store.save(row, jpeg, face);
            photos.add(photo(saved));
            File facePhoto = new File(state.context.getFilesDir(), saved.faceEvidencePath).getCanonicalFile();
            assertEquals("evidence/samples/" + saved.id + "-face.jpg", saved.faceEvidencePath);
            assertEquals(photo(saved).getParentFile(), facePhoto.getParentFile());
            photos.add(facePhoto);
            return saved;
        }

        private SampleRecord record() {
            SampleRecord row = new SampleRecord();
            row.stall = "隔离照片档口";
            row.meal = "午餐";
            row.chef = "隔离厨师";
            row.dish = "隔离照片菜品";
            row.operator = "隔离留样员";
            row.grams = "124";
            row.weightSource = "电子秤";
            row.clazz = "isolated-photo-dish";
            return row;
        }

        File photo(SampleRecord row) throws Exception {
            assertEquals("evidence/samples/" + row.id + ".jpg", row.evidencePath);
            File target = new File(state.context.getFilesDir(), row.evidencePath).getCanonicalFile();
            File directory = new File(state.context.getFilesDir(), "evidence/samples").getCanonicalFile();
            assertEquals(directory, target.getParentFile());
            return target;
        }

        ActivityScenario<LabelActivity> open(SampleRecord row) {
            return ActivityScenario.launch(new Intent(state.context, LabelActivity.class)
                    .putExtra("id", row.id).putExtra("autoPrint", false));
        }

        void assertNoPrintOrSdkWrites() {
            assertEquals("照片详情浏览不得自动打印", 0, prints.get());
            assertEquals("照片详情读取不得请求SDK", 0, state.sdkGuard.connections());
        }

        @Override
        public void close() throws Exception {
            try {
                SampleFaceUiFixture.settle();
                Field worker = SamplePrintJobs.class.getDeclaredField("worker");
                worker.setAccessible(true);
                ExecutorService tasks = (ExecutorService) worker.get(isolatedPrintJobs);
                tasks.submit(() -> {
                }).get(10, TimeUnit.SECONDS);
                isolatedPrintJobs.close();
                assertTrue(tasks.awaitTermination(10, TimeUnit.SECONDS));
            } finally {
                isolatedPrintJobs.close();
                InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> app.printJobs = originalPrintJobs);
                state.context.deleteSharedPreferences(journal);
                for (File photo : photos) assertTrue(!photo.exists() || photo.delete());
                state.close();
            }
        }
    }
}
