package cc.huoyan.sample;

import android.content.Context;
import android.content.Intent;
import android.content.ContentValues;
import android.content.SharedPreferences;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import cc.huoyan.sample.data.SampleStore;
import cc.huoyan.sample.domain.SampleRecord;
import cc.huoyan.sample.ui.*;

import org.junit.*;
import org.junit.runner.RunWith;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.Espresso.pressBack;
import static androidx.test.espresso.action.ViewActions.*;
import static androidx.test.espresso.assertion.ViewAssertions.*;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.junit.Assert.*;

/**
 * 使用独立数据库和临时关闭的人脸校验浏览管理页，结束后恢复原偏好，不改真实资料或 SDK 学习数据。
 */
@RunWith(AndroidJUnit4.class)
public class SampleManagementDeviceTest {
    private SampleStore original, fixture;
    private Context context;
    private String database;
    private SampleCatalogReadOnlySdkFixture readOnlySdk;
    private SharedPreferences preferences;
    private Object savedFaceEnabled;
    private boolean facePreferenceSaved, storeReplaced;

    @Before
    public void prepare() throws Exception {
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        SampleApplication app = SampleApplication.getInstance();
        app.worker.submit(() -> {
        }).get(10, TimeUnit.SECONDS);
        preferences = context.getSharedPreferences("sample_devices", Context.MODE_PRIVATE);
        savedFaceEnabled = preferences.getAll().get("sample_face_enabled");
        facePreferenceSaved = true;
        assertTrue(preferences.edit().putBoolean("sample_face_enabled", false).commit());
        readOnlySdk = new SampleCatalogReadOnlySdkFixture(context);
        database = "sample-management-test-" + UUID.randomUUID() + ".db";
        fixture = new SampleStore(context, database);
        fixture.putEntry("dish", "清炒青菜");
        SampleStore.Entry dish = fixture.putEntry("dish", "红烧肉");
        fixture.rememberLearned(app.sdk.endpoint(), dish.clazz, 1001);
        fixture.putEntry("stall", "热菜档");
        fixture.putEntry("stall", "面点档");
        record("红烧肉", "150", true);
        record("清炒青菜", "125", false);
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            original = app.store;
            app.store = fixture;
            storeReplaced = true;
        });
    }

    @After
    public void restore() throws Exception {
        try {
            SampleApplication app = SampleApplication.getInstance();
            app.worker.submit(() -> {
            }).get(10, TimeUnit.SECONDS);
        } finally {
            try {
                if (storeReplaced) InstrumentationRegistry.getInstrumentation().runOnMainSync(
                        () -> SampleApplication.getInstance().store = original);
                if (fixture != null) fixture.close();
                if (database != null) context.deleteDatabase(database);
            } finally {
                try {
                    if (readOnlySdk != null) readOnlySdk.close();
                } finally {
                    restoreFacePreference();
                }
            }
        }
    }

    private void restoreFacePreference() {
        if (!facePreferenceSaved) return;
        String key = "sample_face_enabled";
        SharedPreferences.Editor editor = preferences.edit().remove(key);
        if (savedFaceEnabled instanceof Boolean) editor.putBoolean(key, (Boolean) savedFaceEnabled);
        else if (savedFaceEnabled instanceof String)
            editor.putString(key, (String) savedFaceEnabled);
        else if (savedFaceEnabled instanceof Integer)
            editor.putInt(key, (Integer) savedFaceEnabled);
        else if (savedFaceEnabled instanceof Long) editor.putLong(key, (Long) savedFaceEnabled);
        else if (savedFaceEnabled instanceof Float) editor.putFloat(key, (Float) savedFaceEnabled);
        else if (savedFaceEnabled instanceof Set) {
            Set<String> copy = new HashSet<>();
            for (Object value : (Set<?>) savedFaceEnabled) copy.add((String) value);
            editor.putStringSet(key, copy);
        } else if (savedFaceEnabled != null) throw new AssertionError("不支持恢复的人脸开关类型");
        assertTrue("管理页测试必须恢复原人脸开关值及类型", editor.commit());
    }

    private void record(String dish, String grams, boolean today) {
        SampleRecord row = new SampleRecord();
        row.stall = "热菜档";
        row.meal = "午餐";
        row.chef = "演示厨师";
        row.operator = "演示留样人";
        row.dish = dish;
        row.grams = grams;
        row.weightSource = "演示手工输入";
        row.clazz = fixture.putEntry("dish", dish).clazz;
        fixture.save(row);
        if (!today) {
            ContentValues value = new ContentValues();
            value.put("created", row.createdAt - TimeUnit.DAYS.toMillis(1));
            fixture.getWritableDatabase().update("samples", value, "id=?", new String[]{row.id});
        }
    }

    private void rows(ActivityScenario<?> scenario, int count) throws Exception {
        long deadline = android.os.SystemClock.elapsedRealtime() + 10000;
        AtomicInteger actual = new AtomicInteger(-1);
        do {
            SampleApplication.getInstance().worker.submit(() -> {
            }).get(10, TimeUnit.SECONDS);
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(activity -> {
                RecyclerView list = activity.findViewById(R.id.managementList);
                actual.set(list.getAdapter() == null ? -1 : list.getAdapter().getItemCount());
            });
            if (actual.get() == count) return;
            Thread.sleep(100);
        } while (android.os.SystemClock.elapsedRealtime() < deadline);
        assertEquals("列表应按当前条件刷新", count, actual.get());
    }

    @Test
    public void dishesSearchRenameAndOpenLearningWithoutSdkWrites() throws Exception {
        try (ActivityScenario<CatalogActivity> page = ActivityScenario.launch(new Intent(context, CatalogActivity.class).putExtra("kind", "dish"))) {
            rows(page, 2);
            SampleNavigationDeviceTest.capture("dishes-filled");
            onView(withId(R.id.managementSearch)).perform(replaceText("青菜"), closeSoftKeyboard());
            rows(page, 1);
            page.recreate();
            rows(page, 1);
            onView(withId(R.id.managementSearch)).check(matches(withText("青菜")));
            String clazz = fixture.catalog("dish", "青菜").get(0).clazz;
            onView(withId(R.id.entryEdit)).perform(click());
            SampleNavigationDeviceTest.capture("dish-edit");
            onView(withId(R.id.entryInput)).perform(replaceText("家常青菜"), closeSoftKeyboard());
            onView(withId(R.id.entrySave)).perform(click());
            SampleApplication.getInstance().worker.submit(() -> {
            }).get(10, TimeUnit.SECONDS);
            onView(withId(R.id.managementSearch)).perform(replaceText("家常"), closeSoftKeyboard());
            rows(page, 1);
            onView(withId(R.id.entryName)).check(matches(withText("家常青菜")));
            assertEquals(clazz, fixture.catalog("dish", "家常").get(0).clazz);
            assertEquals(1, fixture.list("清炒青菜").size());
            onView(withId(R.id.entryAction)).perform(click());
            onView(withId(R.id.navTitle)).check(matches(withText(R.string.learning_title)));
            SampleApplication.getInstance().worker.submit(() -> {
            }).get(10, TimeUnit.SECONDS);
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            onView(withId(R.id.capture)).check(matches(isDisplayed()));
            onView(withId(R.id.clearStudy)).check(matches(isDisplayed()));
            SampleNavigationDeviceTest.capture("dish-learning-detail");
            pressBack();
        }
    }

    @Test
    public void stallsSearchEmptyStateAndAddDialogUseSharedLayout() throws Exception {
        try (ActivityScenario<CatalogActivity> page = ActivityScenario.launch(new Intent(context, CatalogActivity.class).putExtra("kind", "stall"))) {
            rows(page, 2);
            SampleNavigationDeviceTest.capture("stalls-filled");
            onView(withId(R.id.managementSearch)).perform(replaceText("面点档"), closeSoftKeyboard());
            rows(page, 1);
            onView(withId(R.id.entryAction)).check(matches(withEffectiveVisibility(Visibility.GONE)));
            onView(withId(R.id.entryInfo)).check(matches(withEffectiveVisibility(Visibility.GONE)));
            onView(withId(R.id.entryEdit)).check(matches(isDisplayed()));
            long stallId = fixture.catalog("stall", "面点档").get(0).id;
            onView(withId(R.id.entryEdit)).perform(click());
            onView(withId(R.id.entryTitle)).check(matches(withText("编辑档口")));
            onView(withId(R.id.entryInput)).perform(replaceText("蒸点档"), closeSoftKeyboard());
            onView(withId(R.id.entrySave)).perform(click());
            rows(page, 0);
            onView(withId(R.id.managementSearch)).perform(replaceText("蒸点档"), closeSoftKeyboard());
            rows(page, 1);
            onView(withId(R.id.entryName)).check(matches(withText("蒸点档")));
            onView(withId(R.id.entryAction)).check(matches(withEffectiveVisibility(Visibility.GONE)));
            onView(withId(R.id.entryInfo)).check(matches(withEffectiveVisibility(Visibility.GONE)));
            assertEquals("档口编辑应保留原资料ID", stallId, fixture.catalog("stall", "蒸点档").get(0).id);
            onView(withId(R.id.managementSearch)).perform(replaceText("不存在"), closeSoftKeyboard());
            rows(page, 0);
            onView(withId(R.id.managementEmpty)).check(matches(isDisplayed()));
            SampleNavigationDeviceTest.capture("stalls-filter-empty");
            onView(withId(R.id.managementAdd)).perform(click());
            onView(withId(R.id.entryTitle)).check(matches(withText("新增档口")));
            onView(withId(R.id.entrySave)).check(matches(isDisplayed()));
            SampleNavigationDeviceTest.capture("stall-add");
            onView(withId(R.id.entryCancel)).perform(click());
        }
    }

    @Test
    public void recordsFilterRecreateSearchAndPreviewWithoutPrinting() throws Exception {
        try (ActivityScenario<RecordsActivity> page = ActivityScenario.launch(RecordsActivity.class)) {
            rows(page, 2);
            SampleNavigationDeviceTest.capture("records-filled");
            onView(withId(R.id.managementSort)).perform(click());
            onView(withText("仅看今日")).perform(click());
            rows(page, 1);
            onView(withId(R.id.managementPricing)).check(matches(withEffectiveVisibility(Visibility.GONE)));
            onView(withId(R.id.recordReprint)).check(matches(isDisplayed()));
            page.onActivity(activity -> {
                String info = ((TextView) activity.findViewById(R.id.recordInfo)).getText().toString();
                assertFalse("记录行不再展示打印状态", info.contains("打印") || info.contains("已发送"));
            });
            page.recreate();
            rows(page, 1);
            onView(withId(R.id.managementSort)).check(matches(withText("仅看今日")));
            onView(withId(R.id.managementPricing)).check(matches(withEffectiveVisibility(Visibility.GONE)));
            SampleNavigationDeviceTest.capture("records-filtered");
            onView(withId(R.id.recordLabel)).perform(click());
            onView(withId(R.id.navTitle)).check(matches(withText(R.string.sample_records_label_title)));
            SampleApplication.getInstance().worker.submit(() -> {
            }).get(10, TimeUnit.SECONDS);
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            onView(withId(R.id.printLabel)).check(matches(isDisplayed()));
            onView(withText("继续留样")).check(doesNotExist());
            onView(withText(org.hamcrest.Matchers.containsString("打印状态"))).check(doesNotExist());
            SampleNavigationDeviceTest.capture("record-label-detail");
            pressBack();
            rows(page, 1);
            onView(withId(R.id.managementSearch)).perform(replaceText("清炒青菜"), closeSoftKeyboard());
            rows(page, 0);
            onView(withId(R.id.managementEmpty)).check(matches(isDisplayed()));
            onView(withId(R.id.managementSort)).perform(click());
            onView(withText("全部日期")).perform(click());
            rows(page, 1);
            onView(withId(R.id.recordDish)).check(matches(withText("清炒青菜 · 125 g")));
            onView(withId(R.id.recordReprint)).check(matches(isDisplayed()));
        }
    }
}
