package cc.huoyan.sample;

import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.TextView;

import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.espresso.Root;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.hamcrest.Matcher;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;

import cc.huoyan.sample.data.SampleStore;
import cc.huoyan.sample.ui.CatalogActivity;
import cc.huoyan.sample.ui.SampleDishPickerDialog;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.closeSoftKeyboard;
import static androidx.test.espresso.action.ViewActions.replaceText;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.RootMatchers.withDecorView;
import static androidx.test.espresso.matcher.ViewMatchers.hasDescendant;
import static androidx.test.espresso.matcher.ViewMatchers.isDescendantOfA;
import static androidx.test.espresso.matcher.ViewMatchers.isEnabled;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.Assert.*;

/**
 * 在隔离资料库中真实触摸菜品选择弹窗；不连接真实 SDK，不采集相机或提交留样。
 */
@RunWith(AndroidJUnit4.class)
public final class SampleDishPickerDeviceTest {
    private static final String TAG = "sampleDishPickerTest";

    @Test
    public void categoryInitialSearchAndRecreationKeepSelectionUntilExplicitConfirmation() throws Exception {
        try (SampleFaceUiFixture fixture = new SampleFaceUiFixture();
             SampleCatalogReadOnlySdkFixture sdk = new SampleCatalogReadOnlySdkFixture(fixture.context)) {
            long hot = fixture.store.putEntry("stall", "热菜档").id;
            long cold = fixture.store.putEntry("stall", "凉菜档").id;
            SampleStore.Entry selected = fixture.store.saveDish(0, "红烧肉", hot);
            fixture.store.saveDish(0, "清炒青菜", hot);
            fixture.store.saveDish(0, "凉拌黄瓜", cold);
            Result result = new Result();
            try (ActivityScenario<CatalogActivity> page = host(fixture)) {
                open(page, "", result);
                await(page, activity -> itemCount(activity) == 3 && categoryCount(activity) == 3);
                onView(withId(R.id.materialPickerConfirm)).inRoot(pickerWindow()).check(matches(not(isEnabled())));
                category("热菜档");
                await(page, activity -> itemCount(activity) == 2);
                search("HSR");
                await(page, activity -> itemCount(activity) == 1 && itemNamed(activity, "红烧肉"));
                assertEquals("搜索与分类本身不能提交选择", 0, result.calls.get());
                dish("红烧肉");
                onView(withId(R.id.materialPickerSelected)).inRoot(pickerWindow())
                        .check(matches(withText("已选择：红烧肉")));
                assertEquals("触摸卡片只选中，底部确认前不能回传", 0, result.calls.get());
                page.recreate();
                listen(page, result);
                await(page, activity -> itemCount(activity) == 1
                        && "HSR".equals(text(activity, R.id.materialPickerSearch))
                        && "已选择：红烧肉".equals(text(activity, R.id.materialPickerSelected)));
                onView(withId(R.id.materialPickerConfirm)).inRoot(pickerWindow()).check(matches(isEnabled()));
                assertEquals("重建不能擅自确认菜品", 0, result.calls.get());
                onView(withId(R.id.materialPickerConfirm)).inRoot(pickerWindow()).perform(click());
                await(page, activity -> result.calls.get() == 1 && picker(activity) == null);
                assertResult(result, selected.id, selected.name, selected.clazz);
                assertEquals(0, fixture.sdkGuard.connections());
                assertTrue(fixture.store.list("").isEmpty());
            }
        }
    }

    @Test
    public void confirmationReloadsSelectedIdAfterRenameInsteadOfChoosingReplacementName() throws Exception {
        try (SampleFaceUiFixture fixture = new SampleFaceUiFixture();
             SampleCatalogReadOnlySdkFixture sdk = new SampleCatalogReadOnlySdkFixture(fixture.context)) {
            SampleStore.Entry original = fixture.store.saveDish(0, "红烧肉", 0);
            Result result = new Result();
            try (ActivityScenario<CatalogActivity> page = host(fixture)) {
                open(page, original.name, result);
                await(page, activity -> itemCount(activity) == 1
                        && "已选择：红烧肉".equals(text(activity, R.id.materialPickerSelected)));
                fixture.store.renameEntry(original.id, "家常红烧肉");
                SampleStore.Entry replacement = fixture.store.saveDish(0, original.name, 0);
                assertNotEquals(original.id, replacement.id);
                onView(withId(R.id.materialPickerConfirm)).inRoot(pickerWindow()).perform(click());
                await(page, activity -> result.calls.get() == 1 && picker(activity) == null);
                assertResult(result, original.id, "家常红烧肉", original.clazz);
                assertEquals("同名新菜品必须仍是独立资料", replacement.clazz,
                        fixture.store.dishByName("红烧肉").clazz);
                assertEquals(0, fixture.sdkGuard.connections());
            }
        }
    }

    @Test
    public void deletedSelectionCannotConfirmOrAutomaticallyChooseANewDishWithTheSameName() throws Exception {
        try (SampleFaceUiFixture fixture = new SampleFaceUiFixture();
             SampleCatalogReadOnlySdkFixture sdk = new SampleCatalogReadOnlySdkFixture(fixture.context)) {
            SampleStore.Entry original = fixture.store.saveDish(0, "红烧肉", 0);
            fixture.store.saveDish(0, "凉拌黄瓜", 0);
            Result result = new Result();
            try (ActivityScenario<CatalogActivity> page = host(fixture)) {
                open(page, original.name, result);
                await(page, activity -> itemCount(activity) == 2
                        && "已选择：红烧肉".equals(text(activity, R.id.materialPickerSelected)));
                AtomicInteger loaded = watchReloads(page, "2 道菜品");
                fixture.store.deleteDish(original.id);
                SampleStore.Entry replacement = fixture.store.saveDish(0, original.name, 0);
                onView(withId(R.id.materialPickerConfirm)).inRoot(pickerWindow()).perform(click());
                await(page, activity -> loaded.get() >= 1 && itemCount(activity) == 2
                        && "尚未选择菜品".equals(text(activity, R.id.materialPickerSelected)));
                assertEquals("旧菜品已删除时不能回传同名新菜品", 0, result.calls.get());
                onView(withId(R.id.materialPickerConfirm)).inRoot(pickerWindow()).check(matches(not(isEnabled())));
                // 再读一次清单也不能靠旧名称自动换成同名新 ID。
                onView(withId(R.id.materialPickerCount)).inRoot(pickerWindow()).perform(click());
                await(page, activity -> loaded.get() >= 2 && itemCount(activity) == 2
                        && "2 道菜品".equals(text(activity, R.id.materialPickerCount)));
                onView(withId(R.id.materialPickerConfirm)).inRoot(pickerWindow()).check(matches(not(isEnabled())));
                dish("红烧肉");
                assertEquals(0, result.calls.get());
                onView(withId(R.id.materialPickerConfirm)).inRoot(pickerWindow()).perform(click());
                await(page, activity -> result.calls.get() == 1 && picker(activity) == null);
                assertResult(result, replacement.id, replacement.name, replacement.clazz);
                assertEquals(0, fixture.sdkGuard.connections());
            }
        }
    }

    @Test
    public void emptyCatalogKeepsConfirmationDisabledAndClosingDoesNotReturnASelection() throws Exception {
        try (SampleFaceUiFixture fixture = new SampleFaceUiFixture();
             SampleCatalogReadOnlySdkFixture sdk = new SampleCatalogReadOnlySdkFixture(fixture.context)) {
            Result result = new Result();
            try (ActivityScenario<CatalogActivity> page = host(fixture)) {
                open(page, "", result);
                await(page, activity -> "0 道菜品".equals(text(activity, R.id.materialPickerCount)));
                onView(withId(R.id.materialPickerConfirm)).inRoot(pickerWindow()).check(matches(not(isEnabled())));
                onView(withId(R.id.materialPickerClose)).inRoot(pickerWindow()).perform(click());
                await(page, activity -> picker(activity) == null);
                assertEquals(0, result.calls.get());
                assertNull(result.value.get());
                assertEquals(0, fixture.sdkGuard.connections());
            }
        }
    }

    private static ActivityScenario<CatalogActivity> host(SampleFaceUiFixture fixture) {
        return ActivityScenario.launch(new Intent(fixture.context, CatalogActivity.class).putExtra("kind", "dish"));
    }

    private static void open(ActivityScenario<CatalogActivity> page, String selectedName, Result result) {
        listen(page, result);
        page.onActivity(activity -> SampleDishPickerDialog.create(selectedName)
                .show(activity.getSupportFragmentManager(), TAG));
    }

    private static void listen(ActivityScenario<CatalogActivity> page, Result result) {
        page.onActivity(activity -> activity.getSupportFragmentManager().setFragmentResultListener(
                SampleDishPickerDialog.RESULT, activity, (key, value) -> {
                    result.value.set(new Bundle(value));
                    result.calls.incrementAndGet();
                }));
    }

    private static void category(String name) {
        onView(allOf(withText(containsString(name)), isDescendantOfA(withId(R.id.materialPickerCategories))))
                .inRoot(pickerWindow()).perform(click());
    }

    private static void search(String value) {
        onView(withId(R.id.materialPickerSearch)).inRoot(pickerWindow()).perform(replaceText(value), closeSoftKeyboard());
    }

    private static AtomicInteger watchReloads(ActivityScenario<CatalogActivity> page, String completedText) {
        AtomicInteger completed = new AtomicInteger();
        page.onActivity(activity -> ((TextView) root(activity).findViewById(R.id.materialPickerCount))
                .addTextChangedListener(new TextWatcher() {
                    @Override
                    public void beforeTextChanged(CharSequence value, int start, int count, int after) {
                    }

                    @Override
                    public void onTextChanged(CharSequence value, int start, int before, int count) {
                        if (completedText.contentEquals(value)) completed.incrementAndGet();
                    }

                    @Override
                    public void afterTextChanged(Editable value) {
                    }
                }));
        return completed;
    }

    private static void dish(String name) {
        onView(allOf(withText(name), isDescendantOfA(withId(R.id.materialPickerItems))))
                .inRoot(pickerWindow()).perform(click());
    }

    private static Matcher<Root> pickerWindow() {
        // 自绘 Toast 也可能使用 APPLICATION 窗口类型，按选择器内容定位真正的弹窗。
        return withDecorView(hasDescendant(withId(R.id.materialPickerConfirm)));
    }

    private static void assertResult(Result result, long id, String name, String clazz) {
        Bundle saved = result.value.get();
        assertNotNull(saved);
        assertEquals(id, saved.getLong("entryId"));
        assertEquals(name, saved.getString("id"));
        assertEquals(clazz, saved.getString("clazz"));
    }

    private static SampleDishPickerDialog picker(CatalogActivity activity) {
        Fragment fragment = activity.getSupportFragmentManager().findFragmentByTag(TAG);
        return fragment instanceof SampleDishPickerDialog ? (SampleDishPickerDialog) fragment : null;
    }

    private static View root(CatalogActivity activity) {
        SampleDishPickerDialog dialog = picker(activity);
        return dialog == null ? null : dialog.getView();
    }

    private static String text(CatalogActivity activity, int id) {
        View root = root(activity);
        return root == null ? "" : ((TextView) root.findViewById(id)).getText().toString();
    }

    private static int itemCount(CatalogActivity activity) {
        return count(activity, R.id.materialPickerItems);
    }

    private static int categoryCount(CatalogActivity activity) {
        return count(activity, R.id.materialPickerCategories);
    }

    private static int count(CatalogActivity activity, int id) {
        View root = root(activity);
        if (root == null) return -1;
        RecyclerView list = root.findViewById(id);
        return list.getAdapter() == null ? -1 : list.getAdapter().getItemCount();
    }

    private static boolean itemNamed(CatalogActivity activity, String name) {
        View root = root(activity);
        if (root == null) return false;
        RecyclerView list = root.findViewById(R.id.materialPickerItems);
        for (int position = 0; position < list.getChildCount(); position++) {
            TextView value = list.getChildAt(position).findViewById(R.id.materialPickerItemName);
            if (value != null && name.contentEquals(value.getText())) return true;
        }
        return false;
    }

    private static void await(ActivityScenario<CatalogActivity> page, Predicate<CatalogActivity> condition) throws Exception {
        long deadline = SystemClock.uptimeMillis() + 10000;
        AtomicBoolean matches = new AtomicBoolean();
        do {
            SampleFaceUiFixture.settle();
            page.onActivity(activity -> matches.set(condition.test(activity)));
            if (matches.get()) return;
            SystemClock.sleep(40);
        } while (SystemClock.uptimeMillis() < deadline);
        fail("菜品选择弹窗等待超时");
    }

    private static final class Result {
        final AtomicInteger calls = new AtomicInteger();
        final AtomicReference<Bundle> value = new AtomicReference<>();
    }
}
