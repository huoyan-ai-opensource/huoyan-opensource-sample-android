package cc.huoyan.sample;

import android.content.Intent;
import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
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

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;

import cc.huoyan.sample.data.SampleStore;
import cc.huoyan.sample.sdk.SampleSdk;
import cc.huoyan.sample.ui.CatalogActivity;
import cc.huoyan.sample.ui.LearningActivity;
import cc.huoyan.sample.ui.DishAvatarLoader;
import cc.huoyan.sdk.client.HuoyanSdkClient;
import cc.huoyan.sdk.client.model.BaseResult;
import cc.huoyan.sdk.client.model.DetectResult;
import cc.huoyan.sdk.client.model.ItemClazzImage;
import cc.huoyan.sdk.client.model.ItemClazzImagePage;
import cc.huoyan.sdk.client.model.StatusSnapshot;

import static org.junit.Assert.*;

/**
 * 旧样本展示只读回归：隔离资料库、真实回环小图和 SDK 替身，不学习、不打印。
 */
@RunWith(AndroidJUnit4.class)
public final class SampleDishImageHistoryDeviceTest {
    @Test
    public void catalogUsesEarliestAvailableLearningThumbnailAndKeepsACompactDefaultForMissingImages() throws Exception {
        try (Fixture fixture = new Fixture(); SampleImageHttpFixture http = new SampleImageHttpFixture()) {
            SampleStore.Entry learned = fixture.state.store.putEntry("dish", "已有小图菜品");
            SampleStore.Entry missing = fixture.state.store.putEntry("dish", "暂无小图菜品");
            String red = http.image("/earliest.png", png(0xffcc3322)), green = http.image("/later.png", png(0xff228844));
            fixture.pages = request -> request.clazz.equals(learned.clazz)
                    ? page(1, 1, new ItemClazzImage(9300, true, green, "image/png"),
                    new ItemClazzImage(9100, false, null, null), new ItemClazzImage(9200, true, red, "image/png"))
                    : page(1, 1, new ItemClazzImage(9400, false, null, null));
            try (ActivityScenario<CatalogActivity> screen = ActivityScenario.launch(new Intent(fixture.state.context,
                    CatalogActivity.class).putExtra("kind", "dish"))) {
                awaitCatalog(screen, activity -> {
                    View row = catalogRow(activity, learned.name);
                    return row != null && pictureColor(row.findViewById(R.id.sampleDishAvatar), 0xffcc3322);
                });
                screen.onActivity(activity -> {
                    ImageView actual = catalogRow(activity, learned.name).findViewById(R.id.sampleDishAvatar);
                    ImageView fallback = catalogRow(activity, missing.name).findViewById(R.id.sampleDishAvatar);
                    assertEquals(activity.getString(R.string.sample_dish_avatar), actual.getContentDescription().toString());
                    assertEquals(activity.getString(R.string.sample_dish_avatar_default), fallback.getContentDescription().toString());
                    assertNotNull("无可用学习图仍有默认头图", fallback.getDrawable());
                    assertEquals(ImageView.ScaleType.CENTER_CROP, actual.getScaleType());
                    assertTrue("头像保持紧凑，不得挤占菜名", actual.getWidth() > 0
                            && actual.getWidth() <= activity.getResources().getDimensionPixelSize(R.dimen.dp_32));
                    assertEquals("圆形小头像宽高一致", actual.getWidth(), actual.getHeight());
                });
                assertEquals("最早可用小图之外的照片不应下载", 0, http.count("/later.png"));
                screen.recreate();
                awaitCatalog(screen, activity -> {
                    View row = catalogRow(activity, learned.name);
                    return row != null && pictureColor(row.findViewById(R.id.sampleDishAvatar), 0xffcc3322);
                });
                SampleNavigationDeviceTest.capture("sample-dish-earliest-avatars");
            }
            fixture.assertNoBusinessWrites();
        }
    }

    @Test
    public void avatarFindsTheFirstUsablePageAndReusedViewsRejectLateDownloads() throws Exception {
        try (AvatarFixture fixture = new AvatarFixture(); SampleImageHttpFixture http = new SampleImageHttpFixture()) {
            String red = http.image("/slow.png", png(0xffcc3322)), blue = http.image("/blue.png", png(0xff2255bb));
            SampleImageHttpFixture.Gate slow = http.hold("/slow.png");
            fixture.pages = request -> {
                if (request.clazz.equals("Missing"))
                    return page(1, 1, new ItemClazzImage(10, false, null, null));
                if (request.clazz.equals("Blue"))
                    return page(1, 1, new ItemClazzImage(500, true, blue, "image/png"));
                return request.page == 1
                        ? page(1, 3, new ItemClazzImage(100, false, null, null), new ItemClazzImage(200, true, "/invalid", "image/png"))
                        : page(2, 3, new ItemClazzImage(450, true, blue, "image/png"), new ItemClazzImage(410, true, red, "image/png"));
            };
            fixture.bind("Old");
            assertTrue("最早可用小图应进入真实HTTP下载", slow.entered.await(5, TimeUnit.SECONDS));
            fixture.bind("Blue");
            fixture.awaitColor(0xff2255bb);
            slow.release.countDown();
            fixture.drain();
            fixture.assertColor(0xff2255bb);
            List<Integer> oldPages = new ArrayList<>();
            for (ListRequest request : fixture.requests)
                if (request.clazz.equals("Old")) oldPages.add(request.page);
            assertEquals("可用图在第二页，找到后不再请求第三页", Arrays.asList(1, 2), oldPages);
            fixture.bind("Missing");
            fixture.drain();
            InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
                assertEquals(fixture.view.getContext().getString(R.string.sample_dish_avatar_default),
                        fixture.view.getContentDescription().toString());
                assertNotNull(fixture.view.getDrawable());
                assertFalse("列表复用到无图菜品时不能残留上一菜品照片", pictureColor(fixture.view, 0xff2255bb));
            });
        }
    }

    @Test
    public void avatarCacheAndInFlightResponseAreIsolatedBySdkConnection() throws Exception {
        try (AvatarFixture fixture = new AvatarFixture(); SampleImageHttpFixture http = new SampleImageHttpFixture()) {
            String shared = http.image("/shared.png", png(0xffcc3322));
            fixture.pages = request -> page(1, 1, new ItemClazzImage(7100, true, shared, "image/png"));
            fixture.bind("SameClazz");
            fixture.awaitColor(0xffcc3322);
            http.image("/shared.png", png(0xff228844));
            fixture.connection.set("second-sdk");
            fixture.bind("SameClazz");
            fixture.awaitColor(0xff228844);
            assertEquals("同UID和地址换SDK后也要重新读取，不能命中另一底库缓存", 2, http.count("/shared.png"));
            CountDownLatch oldRequest = new CountDownLatch(1), release = new CountDownLatch(1);
            fixture.pages = request -> {
                if (request.connection.equals("second-sdk")) {
                    oldRequest.countDown();
                    if (!release.await(6, TimeUnit.SECONDS))
                        throw new IOException("隔离旧头像回执等待超时");
                    return page(1, 1, new ItemClazzImage(7101, true, shared, "image/png"));
                }
                return page(1, 1, new ItemClazzImage(7202, false, null, null));
            };
            fixture.bind("SlowClazz");
            try {
                assertTrue(oldRequest.await(5, TimeUnit.SECONDS));
                fixture.connection.set("third-sdk");
                fixture.bind("SlowClazz");
            } finally {
                release.countDown();
            }
            fixture.drain();
            InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> assertEquals(
                    fixture.view.getContext().getString(R.string.sample_dish_avatar_default),
                    fixture.view.getContentDescription().toString()));
            assertEquals("旧SDK迟到图片元数据不得发起新下载", 2, http.count("/shared.png"));
        }
    }

    @Test
    public void existingSamplesAppearOnEntryAndKeepRealUidsAfterRecreationAndDishSwitch() throws Exception {
        try (Fixture fixture = new Fixture(); SampleImageHttpFixture http = new SampleImageHttpFixture()) {
            SampleStore.Entry first = fixture.state.store.putEntry("dish", "历史菜品甲");
            SampleStore.Entry second = fixture.state.store.putEntry("dish", "历史菜品乙");
            long firstUid = (1L << 40) + 71, unavailableUid = firstUid + 1, secondUid = firstUid + 200;
            String red = http.image("/first.png", png(0xffcc3322)), green = http.image("/second.png", png(0xff228844));
            fixture.pages = request -> request.clazz.equals(first.clazz)
                    ? page(1, 1, new ItemClazzImage(firstUid, true, red, "image/png"),
                    new ItemClazzImage(unavailableUid, false, null, null))
                    : page(1, 1, new ItemClazzImage(secondUid, true, green, "image/png"));
            try (ActivityScenario<LearningActivity> screen = fixture.learning(first)) {
                awaitUids(screen, firstUid, unavailableUid);
                await(screen, activity -> pictureColor(firstPicture(activity), 0xffcc3322));
                screen.onActivity(activity -> {
                    RecyclerView grid = activity.findViewById(R.id.picRecycler);
                    View firstCard = grid.findViewHolderForAdapterPosition(0).itemView;
                    assertEquals(View.GONE, firstCard.findViewById(R.id.newPicture).getVisibility());
                    assertEquals(View.GONE, activity.findViewById(R.id.learningEmpty).getVisibility());
                    assertEquals("已学图片 " + firstUid, firstPicture(activity).getContentDescription().toString());
                });
                screen.recreate();
                awaitUids(screen, firstUid, unavailableUid);
                switchDish(screen, second.name);
                awaitUids(screen, secondUid);
                await(screen, activity -> pictureColor(firstPicture(activity), 0xff228844));
                screen.recreate();
                awaitUids(screen, secondUid);
                screen.onActivity(activity -> assertEquals("当前菜品：" + second.name,
                        ((TextView) activity.findViewById(R.id.selectedGoodsName)).getText().toString()));
                assertTrue("每次只读当前菜品的既有样本", fixture.requests.stream().anyMatch(request -> second.clazz.equals(request.clazz)));
                SampleNavigationDeviceTest.capture("sample-learning-existing-images");
            }
            fixture.assertNoBusinessWrites();
        }
    }

    @Test
    public void failedFirstPageAndNextPageStayRetryableWithoutInventingAnEmptyHistory() throws Exception {
        try (Fixture fixture = new Fixture()) {
            SampleStore.Entry dish = fixture.state.store.putEntry("dish", "分页历史菜品");
            AtomicBoolean failFirst = new AtomicBoolean(true), failSecond = new AtomicBoolean(true);
            fixture.pages = request -> {
                if (request.page == 1 && failFirst.get() || request.page == 2 && failSecond.get())
                    throw new IOException("隔离回归模拟样本分页失败");
                return page(request.page, 2, new ItemClazzImage(request.page == 1 ? 7101 : 7102, false, null, null));
            };
            try (ActivityScenario<LearningActivity> screen = fixture.learning(dish)) {
                await(screen, activity -> activity.findViewById(R.id.learningEmptyRetry).isShown());
                screen.onActivity(activity -> {
                    assertEquals("学习图片加载失败", text(activity, R.id.learningEmptyText));
                    assertTrue("失败不能伪造为没有历史样本", uids(activity).isEmpty());
                });
                failFirst.set(false);
                screen.onActivity(activity -> activity.findViewById(R.id.learningEmptyRetry).performClick());
                awaitUids(screen, 7101);
                screen.onActivity(activity -> activity.findViewById(R.id.learningMoreImages).performClick());
                await(screen, activity -> text(activity, R.id.learningMoreImages).equals("图片加载失败，点击重试")
                        && activity.findViewById(R.id.learningMoreImages).isEnabled());
                screen.onActivity(activity -> assertEquals(Collections.singletonList(7101L), uids(activity)));
                failSecond.set(false);
                screen.onActivity(activity -> activity.findViewById(R.id.learningMoreImages).performClick());
                awaitUids(screen, 7101, 7102);
                List<Integer> pages = new ArrayList<>();
                for (ListRequest request : fixture.requests) pages.add(request.page);
                assertEquals("失败重试原页，不得跳页或覆盖已显示UID", Arrays.asList(1, 1, 2, 2), pages);
            }
            fixture.assertNoBusinessWrites();
        }
    }

    @Test
    public void delayedResponseFromPreviousSdkCannotReplaceTheNewSdkHistory() throws Exception {
        try (Fixture fixture = new Fixture()) {
            SampleStore.Entry dish = fixture.state.store.putEntry("dish", "切换底库菜品");
            String originalConnection = fixture.sdk.connectionKey();
            CountDownLatch requested = new CountDownLatch(1), release = new CountDownLatch(1);
            fixture.pages = request -> {
                if (request.connection.equals(originalConnection)) {
                    requested.countDown();
                    if (!release.await(6, TimeUnit.SECONDS))
                        throw new IOException("隔离旧SDK回执等待超时");
                    return page(1, 1, new ItemClazzImage(8101, false, null, null));
                }
                return page(1, 1, new ItemClazzImage(8202, false, null, null));
            };
            try (ActivityScenario<LearningActivity> screen = fixture.learning(dish)) {
                try {
                    assertTrue("必须已向旧SDK请求历史样本", requested.await(5, TimeUnit.SECONDS));
                    fixture.switchConnection();
                    screen.moveToState(Lifecycle.State.CREATED);
                    screen.moveToState(Lifecycle.State.RESUMED);
                } finally {
                    release.countDown();
                }
                await(screen, activity -> {
                    List<Long> actual = uids(activity);
                    assertFalse("旧SDK迟到UID不得短暂混入新底库", actual.contains(8101L));
                    return actual.equals(Collections.singletonList(8202L));
                });
                assertTrue(fixture.requests.stream().anyMatch(request -> !request.connection.equals(originalConnection)));
            } finally {
                release.countDown();
            }
            fixture.assertNoBusinessWrites();
        }
    }

    @Test
    public void confirmedDeleteAndForgetStillUseTheCurrentSdkExactlyOnce() throws Exception {
        for (boolean wholeClass : new boolean[]{false, true}) {
            try (Fixture fixture = new Fixture()) {
                SampleStore.Entry dish = fixture.state.store.putEntry("dish", "当前底库删除菜品");
                String original = fixture.sdk.connectionKey();
                fixture.pages = request -> fixture.writes.isEmpty()
                        ? page(1, 1, new ItemClazzImage(10101, false, null, null)) : page(1, 0);
                try (ActivityScenario<LearningActivity> screen = fixture.learning(dish)) {
                    awaitUids(screen, 10101);
                    openSampleWriteDialog(screen, wholeClass);
                    confirmSampleWrite(screen);
                    await(screen, activity -> fixture.writes.size() == 1 && !(Boolean) field(activity, "busy")
                            && uids(activity).isEmpty());
                    SampleFaceUiFixture.settle();
                    assertEquals(Collections.singletonList(original + ":"
                            + (wholeClass ? "forgetClass:" + dish.clazz : "forgetSample:10101")), fixture.writes);
                }
                assertTrue("删除 SDK 样本不会创建留样记录", fixture.state.store.list("").isEmpty());
                assertEquals(0, fixture.state.sdkGuard.connections());
            }
        }
    }

    @Test
    public void changingSdkWhileADeleteOrForgetDialogIsOpenCancelsTheOldTarget() throws Exception {
        for (boolean wholeClass : new boolean[]{false, true}) {
            try (Fixture fixture = new Fixture()) {
                SampleStore.Entry dish = fixture.state.store.putEntry("dish", "确认后切底库菜品");
                String original = fixture.sdk.connectionKey();
                fixture.pages = request -> page(1, 1, new ItemClazzImage(
                        original.equals(request.connection) ? 8101 : 8202, false, null, null));
                try (ActivityScenario<LearningActivity> screen = fixture.learning(dish)) {
                    awaitUids(screen, 8101);
                    openSampleWriteDialog(screen, wholeClass);
                    fixture.switchConnection();
                    awaitUids(screen, 8202);
                    confirmSampleWrite(screen);
                    SampleFaceUiFixture.settle();
                    assertTrue("旧确认框不能向任一 SDK 删除旧 UID 或旧分类", fixture.writes.isEmpty());
                    awaitUids(screen, 8202);
                }
                fixture.assertNoBusinessWrites();
            }
        }
    }

    @Test
    public void changingSdkDuringModelValidationPreventsBothKindsOfForgetWrite() throws Exception {
        for (boolean wholeClass : new boolean[]{false, true}) {
            try (Fixture fixture = new Fixture()) {
                SampleStore.Entry dish = fixture.state.store.putEntry("dish", "后台切底库菜品");
                String original = fixture.sdk.connectionKey();
                fixture.pages = request -> page(1, 1, new ItemClazzImage(
                        original.equals(request.connection) ? 9101 : 9202, false, null, null));
                try (ActivityScenario<LearningActivity> screen = fixture.learning(dish)) {
                    awaitUids(screen, 9101);
                    openSampleWriteDialog(screen, wholeClass);
                    StatusWait wait = fixture.holdStatus();
                    try {
                        confirmSampleWrite(screen);
                        assertTrue("后台已进入原 SDK 的模型校验", wait.entered.await(5, TimeUnit.SECONDS));
                        fixture.switchConnection();
                        await(screen, activity -> !original.equals(field(activity, "imagesConnection")));
                    } finally {
                        wait.release.countDown();
                    }
                    awaitUids(screen, 9202);
                    SampleFaceUiFixture.settle();
                    assertTrue("model 返回前连接变更，不能继续调用已固定客户端的删除方法", fixture.writes.isEmpty());
                    assertTrue("旧回执仅刷新新 SDK 的只读样本", fixture.requests.stream()
                            .anyMatch(request -> !original.equals(request.connection)));
                    screen.onActivity(activity -> assertEquals(Collections.singletonList(9202L), uids(activity)));
                }
                fixture.assertNoBusinessWrites();
            }
        }
    }

    private static void openSampleWriteDialog(ActivityScenario<LearningActivity> screen, boolean wholeClass) {
        if (!wholeClass)
            await(screen, activity -> ((RecyclerView) activity.findViewById(R.id.picRecycler))
                    .findViewHolderForAdapterPosition(0) != null);
        screen.onActivity(activity -> {
            if (wholeClass) activity.findViewById(R.id.clearStudy).performClick();
            else
                ((RecyclerView) activity.findViewById(R.id.picRecycler)).findViewHolderForAdapterPosition(0)
                        .itemView.findViewById(R.id.del).performClick();
        });
        await(screen, activity -> {
            Fragment dialog = activity.getSupportFragmentManager().findFragmentByTag("confirm");
            return dialog != null && dialog.getView() != null;
        });
    }

    private static void confirmSampleWrite(ActivityScenario<LearningActivity> screen) {
        screen.onActivity(activity -> activity.getSupportFragmentManager().findFragmentByTag("confirm")
                .requireView().findViewById(R.id.confirm).performClick());
    }

    private static void switchDish(ActivityScenario<LearningActivity> screen, String name) {
        screen.onActivity(activity -> activity.findViewById(R.id.learningSwitchGoods).performClick());
        await(screen, activity -> {
            Fragment dialog = activity.getSupportFragmentManager().findFragmentByTag("learnDish");
            return dialog != null && dialog.getView() != null;
        });
        screen.onActivity(activity -> {
            Fragment dialog = activity.getSupportFragmentManager().findFragmentByTag("learnDish");
            RecyclerView choices = dialog.requireView().findViewById(R.id.choiceList);
            String[] labels = dialog.requireArguments().getStringArray("labels");
            for (int i = 0; i < labels.length; i++)
                if (name.equals(labels[i])) {
                    RecyclerView.ViewHolder holder = choices.findViewHolderForAdapterPosition(i);
                    assertNotNull("两项菜品均应在选择弹窗内可见", holder);
                    holder.itemView.performClick();
                    return;
                }
            fail("选择弹窗应包含目标菜品");
        });
    }

    private static View catalogRow(CatalogActivity activity, String name) {
        RecyclerView list = activity.findViewById(R.id.managementList);
        for (int i = 0; i < list.getChildCount(); i++) {
            View child = list.getChildAt(i);
            if (name.contentEquals(((TextView) child.findViewById(R.id.entryName)).getText()))
                return child;
        }
        return null;
    }

    private static void awaitCatalog(ActivityScenario<CatalogActivity> screen, Predicate<CatalogActivity> condition) {
        long until = SystemClock.elapsedRealtime() + 12000;
        while (SystemClock.elapsedRealtime() < until) {
            boolean[] ready = {false};
            screen.onActivity(activity -> ready[0] = condition.test(activity));
            if (ready[0]) return;
            SystemClock.sleep(60);
        }
        fail("菜品列表学习头图未达到预期状态");
    }

    private static void awaitUids(ActivityScenario<LearningActivity> screen, long... expected) {
        List<Long> wanted = new ArrayList<>();
        for (long uid : expected) wanted.add(uid);
        await(screen, activity -> uids(activity).equals(wanted));
    }

    private static List<Long> uids(LearningActivity activity) {
        List<Long> ids = new ArrayList<>();
        for (ItemClazzImage image : (List<ItemClazzImage>) field(activity, "images"))
            ids.add(image.getUid());
        RecyclerView grid = activity.findViewById(R.id.picRecycler);
        assertEquals("界面条数必须等于真实回执UID数", ids.size(), grid.getAdapter().getItemCount());
        return ids;
    }

    private static ImageView firstPicture(LearningActivity activity) {
        RecyclerView grid = activity.findViewById(R.id.picRecycler);
        RecyclerView.ViewHolder first = grid.findViewHolderForAdapterPosition(0);
        return first == null ? null : first.itemView.findViewById(R.id.img);
    }

    private static boolean pictureColor(ImageView view, int color) {
        if (view == null || !(view.getDrawable() instanceof BitmapDrawable)) return false;
        Bitmap image = ((BitmapDrawable) view.getDrawable()).getBitmap();
        return image.getWidth() == 24 && image.getHeight() == 18 && image.getPixel(12, 9) == color;
    }

    private static byte[] png(int color) {
        Bitmap image = Bitmap.createBitmap(24, 18, Bitmap.Config.ARGB_8888);
        image.eraseColor(color);
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, bytes));
            return bytes.toByteArray();
        } finally {
            image.recycle();
        }
    }

    private static ItemClazzImagePage page(int current, int pages, ItemClazzImage... images) {
        return new ItemClazzImagePage(0, "", images.length, current, 24, pages, Arrays.asList(images));
    }

    private static String text(LearningActivity activity, int id) {
        return ((TextView) activity.findViewById(id)).getText().toString();
    }

    private static void await(ActivityScenario<LearningActivity> screen, Predicate<LearningActivity> condition) {
        long until = SystemClock.elapsedRealtime() + 12000;
        while (SystemClock.elapsedRealtime() < until) {
            boolean[] ready = {false};
            screen.onActivity(activity -> ready[0] = condition.test(activity));
            if (ready[0]) return;
            SystemClock.sleep(60);
        }
        String[] state = {""};
        screen.onActivity(activity -> state[0] = "UID=" + uids(activity) + ", empty=" + text(activity, R.id.learningEmptyText)
                + ", more=" + text(activity, R.id.learningMoreImages) + ", class=" + field(activity, "clazz"));
        fail("历史学习图片未达到预期状态：" + state[0]);
    }

    private static Object field(Object owner, String name) {
        try {
            for (Class<?> type = owner.getClass(); type != null; type = type.getSuperclass()) {
                try {
                    Field field = type.getDeclaredField(name);
                    field.setAccessible(true);
                    return field.get(owner);
                } catch (NoSuchFieldException ignored) {
                    // 页面忙碌状态属于公共父类，其余采集状态仍由具体页面持有。
                }
            }
            throw new NoSuchFieldException(name);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    private interface Pages {
        ItemClazzImagePage get(ListRequest request) throws Exception;
    }

    private static final class ListRequest {
        final String connection, clazz;
        final int page, size;

        ListRequest(String connection, String clazz, int page, int size) {
            this.connection = connection;
            this.clazz = clazz;
            this.page = page;
            this.size = size;
        }
    }

    private static final class StatusWait {
        final String connection;
        final AtomicBoolean used = new AtomicBoolean();
        final CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);

        StatusWait(String connection) {
            this.connection = connection;
        }
    }

    private static final class AvatarFixture implements AutoCloseable {
        final AtomicReference<String> connection = new AtomicReference<>("first-sdk");
        final List<ListRequest> requests = new CopyOnWriteArrayList<>();
        final DishAvatarLoader loader;
        final ImageView view;
        volatile Pages pages;

        AvatarFixture() {
            loader = new DishAvatarLoader(new DishAvatarLoader.Source() {
                @Override
                public String connectionKey() {
                    return connection.get();
                }

                @Override
                public DishAvatarLoader.PageReader open(String expectedConnection) {
                    return (clazz, page, size) -> {
                        ListRequest request = new ListRequest(expectedConnection, clazz, page, size);
                        requests.add(request);
                        return pages.get(request);
                    };
                }
            });
            ImageView[] image = {null};
            InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> image[0] = new ImageView(
                    InstrumentationRegistry.getInstrumentation().getTargetContext()));
            view = image[0];
        }

        void bind(String clazz) {
            InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> loader.bind(view, clazz));
        }

        void awaitColor(int color) {
            long until = SystemClock.elapsedRealtime() + 10000;
            while (SystemClock.elapsedRealtime() < until) {
                boolean[] matches = {false};
                InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> matches[0] = pictureColor(view, color));
                if (matches[0]) return;
                SystemClock.sleep(50);
            }
            fail("回环学习小图未显示为预期像素");
        }

        void assertColor(int color) {
            InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> assertTrue("迟到头像不能覆盖列表新条目", pictureColor(view, color)));
        }

        void drain() {
            ThreadPoolExecutor worker = (ThreadPoolExecutor) field(loader, "worker");
            long until = SystemClock.elapsedRealtime() + 10000;
            while ((worker.getActiveCount() > 0 || !worker.getQueue().isEmpty()) && SystemClock.elapsedRealtime() < until)
                SystemClock.sleep(30);
            assertEquals("头像后台任务应结束", 0, worker.getActiveCount());
            assertTrue(worker.getQueue().isEmpty());
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        }

        @Override
        public void close() {
            InstrumentationRegistry.getInstrumentation().runOnMainSync(loader::close);
        }
    }

    private static final class Fixture implements AutoCloseable {
        final SampleFaceUiFixture state = new SampleFaceUiFixture();
        final SampleApplication app = SampleApplication.getInstance();
        final SampleSdk previous = app.sdk;
        final SampleSdk sdk = new SampleSdk(state.context);
        final List<ListRequest> requests = new CopyOnWriteArrayList<>();
        final List<String> writes = new CopyOnWriteArrayList<>();
        volatile Pages pages = request -> page(1, 0);
        volatile StatusWait statusWait;

        Fixture() throws Exception {
            state.blockEntryHardware();
            set("client", clientFor(sdk.connectionKey()));
            set("endpoint", sdk.endpoint());
            set("localAidl", false);
            InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> app.sdk = sdk);
        }

        private HuoyanSdkClient clientFor(String connection) {
            return (HuoyanSdkClient) Proxy.newProxyInstance(HuoyanSdkClient.class.getClassLoader(),
                    new Class[]{HuoyanSdkClient.class}, (proxy, method, args) -> {
                        switch (method.getName()) {
                            case "isConnected":
                                return true;
                            case "initialize":
                                return new BaseResult(0, "");
                            case "getStatus": {
                                StatusWait wait = statusWait;
                                if (wait != null && wait.connection.equals(connection) && wait.used.compareAndSet(false, true)) {
                                    wait.entered.countDown();
                                    if (!wait.release.await(6, TimeUnit.SECONDS))
                                        throw new IOException("隔离模型校验等待超时");
                                }
                                return new StatusSnapshot(0, "", "history-fixture", "", "", "history-fixture", false,
                                        true, "READY", true, false, "", System.currentTimeMillis(), true);
                            }
                            case "detect":
                                return new DetectResult(0, "", Collections.emptyList());
                            case "listImages": {
                                ListRequest request = new ListRequest(connection, (String) args[0], (Integer) args[1], (Integer) args[2]);
                                requests.add(request);
                                return pages.get(request);
                            }
                            case "forgetSample":
                            case "forgetClass":
                                writes.add(connection + ":" + method.getName() + ":" + args[0]);
                                return new BaseResult(0, "");
                            case "connect":
                            case "close":
                                return null;
                            case "toString":
                                return "只读历史样本客户端替身";
                            default:
                                throw new AssertionError("历史展示不得调用SDK写操作或其他能力：" + method.getName());
                        }
                    });
        }

        ActivityScenario<LearningActivity> learning(SampleStore.Entry dish) {
            return ActivityScenario.launch(new Intent(state.context, LearningActivity.class)
                    .putExtra("dish", dish.name).putExtra("clazz", dish.clazz));
        }

        void switchConnection() throws Exception {
            assertTrue(state.preferences.edit().putString("sdk_url", state.sdkGuard.endpoint() + "?history=another").commit());
            set("client", clientFor(sdk.connectionKey()));
            set("endpoint", sdk.endpoint());
        }

        StatusWait holdStatus() {
            return statusWait = new StatusWait(sdk.connectionKey());
        }

        private void set(String name, Object value) throws Exception {
            Field field = SampleSdk.class.getDeclaredField(name);
            field.setAccessible(true);
            field.set(sdk, value);
        }

        void assertNoBusinessWrites() {
            assertTrue("只读历史样本不得新建留样", state.store.list("").isEmpty());
            assertEquals("不得触发真实或防护端点连接", 0, state.sdkGuard.connections());
            assertTrue("历史读取或取消的旧确认不能删除任一底库样本：" + writes, writes.isEmpty());
            for (ListRequest request : requests) assertEquals(24, request.size);
        }

        @Override
        public void close() throws Exception {
            if (statusWait != null) statusWait.release.countDown();
            SampleFaceUiFixture.settle();
            InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> app.sdk = previous);
            state.close();
        }
    }
}
