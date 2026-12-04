package cc.huoyan.sample;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.SystemClock;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.oned.Code128Reader;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.function.Predicate;

import cc.huoyan.sample.common.AppText;
import cc.huoyan.sample.common.LocalePreference;
import cc.huoyan.sample.data.RecognitionSettings;
import cc.huoyan.sample.data.SampleStore;
import cc.huoyan.sample.device.print.LabelRenderer;
import cc.huoyan.sample.domain.SampleRecord;
import cc.huoyan.sample.ui.CatalogActivity;
import cc.huoyan.sample.ui.HomeActivity;
import cc.huoyan.sample.ui.LabelActivity;
import cc.huoyan.sample.ui.MainActivity;
import cc.huoyan.sample.ui.MaintenanceActivity;

import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.hasDescendant;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.junit.Assert.*;

/**
 * 英文界面跨页验收使用独立资料库和只读 SDK；餐次只转换显示，不改写业务值或发送打印数据。
 */
@RunWith(AndroidJUnit4.class)
public final class SampleEnglishUiDeviceTest {
    private SampleFaceUiFixture state;
    private SampleCatalogReadOnlySdkFixture sdk;
    private SampleStore.Entry dish;
    private SampleRecord history;

    @Before
    public void isolateLanguageRecordsAndExternalDevices() throws Exception {
        state = new SampleFaceUiFixture();
        state.blockEntryHardware();
        sdk = new SampleCatalogReadOnlySdkFixture(state.context);
        language("en");
        long station = state.store.putEntry("stall", "热菜档").id;
        state.store.putEntry("staff", "张师傅");
        dish = state.store.saveDish(0, "清炒青菜", station);
        history = new SampleRecord();
        history.stall = "热菜档";
        history.meal = "午餐";
        history.chef = "张师傅";
        history.operator = "测试留样员";
        history.dish = dish.name;
        history.clazz = dish.clazz;
        history.grams = "125";
        history.weightSource = "历史手工输入";
        state.store.save(history);
    }

    @After
    public void restoreOriginalLanguageDataAndPreferences() throws Exception {
        try {
            if (sdk != null) sdk.close();
        } finally {
            if (state != null) {
                try {
                    assertEquals("英文浏览与选择不能向外部 SDK 建立连接", 0, state.sdkGuard.connections());
                } finally {
                    state.close();
                }
            }
        }
    }

    @Test
    public void englishHomeMenusCatalogAndEntryKeepOriginalBusinessNames() throws Exception {
        try (ActivityScenario<HomeActivity> home = ActivityScenario.launch(HomeActivity.class)) {
            await(home, activity -> "Samples today: 1".equals(text(activity.findViewById(R.id.homeStoreSubtitle))));
            onView(withId(R.id.homeLearning)).check(matches(hasDescendant(withText("Dish management"))));
            onView(withId(R.id.homeShop)).check(matches(hasDescendant(withText("Serving station management"))));
            onView(withId(R.id.homeGoods)).check(matches(hasDescendant(withText("Staff management"))));
            home.recreate();
            await(home, activity -> "Samples today: 1".equals(text(activity.findViewById(R.id.homeStoreSubtitle))));
            onView(withId(R.id.homeLearning)).perform(click());
            SampleFaceUiFixture.settle();
            onView(withId(R.id.navTitle)).check(matches(withText("Dish management")));
            onView(withId(R.id.entryName)).check(matches(withText("清炒青菜")));
            onView(withId(R.id.entryEdit)).perform(click());
            SampleFaceUiFixture.settle();
            onView(withId(R.id.entryTitle)).inRoot(isDialog()).check(matches(withText("Edit dish")));
            onView(withId(R.id.entryInputLabel)).inRoot(isDialog()).check(matches(withText("Dish name")));
            onView(withId(R.id.entryInput)).inRoot(isDialog()).check(matches(withText("清炒青菜")));
            onView(withId(R.id.entryCancel)).inRoot(isDialog()).perform(click());
            onView(withId(R.id.navBack)).perform(click());
            await(home, activity -> "Samples today: 1".equals(text(activity.findViewById(R.id.homeStoreSubtitle))));
            assertEquals("取消英文表单不得翻译或重命名业务菜品", "清炒青菜", state.store.entry(dish.id).name);
            assertEquals("热菜档", state.store.entry(dish.id).stallName);
            assertEquals(1, state.store.list("").size());
        }
        try (ActivityScenario<CatalogActivity> station = ActivityScenario.launch(new Intent(state.context,
                CatalogActivity.class).putExtra("kind", "stall"))) {
            await(station, activity -> count(activity) == 1);
            station.onActivity(activity -> {
                assertFalse("档口页标题不能回退中文硬编码", containsChinese(text(activity.findViewById(R.id.navTitle))));
                activity.findViewById(R.id.managementAdd).performClick();
            });
            SampleFaceUiFixture.settle();
            station.onActivity(activity -> {
                Fragment entry = activity.getSupportFragmentManager().findFragmentByTag("entry");
                assertNotNull(entry);
                View root = entry.requireView();
                assertTrue(text(root.findViewById(R.id.entryTitle)).startsWith("Add "));
                assertFalse(containsChinese(text(root.findViewById(R.id.entryInputLabel))));
                assertFalse(containsChinese(((EditText) root.findViewById(R.id.entryInput)).getHint().toString()));
                assertTrue(root.findViewById(R.id.entryCancel).performClick());
            });
        }
    }

    @Test
    public void englishSettingsAndMealPickerSurviveRecreationWithoutChangingStoredMealTokens() throws Exception {
        try (ActivityScenario<MaintenanceActivity> settings = ActivityScenario.launch(MaintenanceActivity.class)) {
            settings.onActivity(activity -> {
                assertEquals("Consecutive face matches", setting(activity.findViewById(R.id.recognitionSettingsFace), R.id.recognitionSettingLabel));
                assertEquals("Consecutive sample matches", setting(activity.findViewById(R.id.recognitionSettingsSample), R.id.recognitionSettingLabel));
                assertEquals("3 times", setting(activity.findViewById(R.id.recognitionSettingsFace), R.id.recognitionSettingValue));
            });
            onView(withId(R.id.recognitionSettingsFace)).perform(scrollTo(), click());
            settings.onActivity(activity -> {
                Fragment dialog = activity.getSupportFragmentManager().findFragmentByTag("selectOption");
                RecyclerView options = dialog.requireView().findViewById(R.id.selectOptions);
                options.scrollToPosition(4);
            });
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            onView(withText("5 times")).inRoot(isDialog()).perform(click());
            assertEquals(5, RecognitionSettings.faceConfirmations());
            settings.recreate();
            settings.onActivity(activity -> assertEquals("5 times",
                    setting(activity.findViewById(R.id.recognitionSettingsFace), R.id.recognitionSettingValue)));
        }
        try (ActivityScenario<MainActivity> entry = ActivityScenario.launch(MainActivity.class)) {
            entry.onActivity(activity -> activity.findViewById(R.id.mealRow).performClick());
            await(entry, activity -> activity.getSupportFragmentManager().findFragmentByTag("pickMeal") != null);
            entry.onActivity(activity -> {
                Fragment picker = activity.getSupportFragmentManager().findFragmentByTag("pickMeal");
                assertArrayEquals(new String[]{"Breakfast", "Lunch", "Dinner", "Snack"}, picker.requireArguments().getStringArray("labels"));
                assertArrayEquals(new String[]{"早餐", "午餐", "晚餐", "加餐"}, picker.requireArguments().getStringArray("ids"));
            });
            await(entry, activity -> {
                Fragment picker = activity.getSupportFragmentManager().findFragmentByTag("pickMeal");
                RecyclerView choices = picker.requireView().findViewById(R.id.choiceList);
                RecyclerView.ViewHolder dinner = choices.findViewHolderForAdapterPosition(2);
                return dinner != null && dinner.itemView.isLaidOut() && !choices.isLayoutRequested();
            });
            entry.onActivity(activity -> {
                Fragment picker = activity.getSupportFragmentManager().findFragmentByTag("pickMeal");
                RecyclerView choices = picker.requireView().findViewById(R.id.choiceList);
                RecyclerView.ViewHolder dinner = choices.findViewHolderForAdapterPosition(2);
                assertNotNull(dinner);
                assertEquals("Dinner", text(dinner.itemView));
                // 验证真实餐次按钮的回传，不让相机空态 Toast 改变 Espresso 的窗口选择。
                assertTrue(dinner.itemView.performClick());
            });
            await(entry, activity -> "Dinner".equals(text(activity.findViewById(R.id.mealValue))));
            entry.recreate();
            entry.onActivity(activity -> {
                assertEquals("Dinner", text(activity.findViewById(R.id.mealValue)));
                assertEquals("晚餐", field(activity, "mealText"));
            });
            assertEquals("仅修改草稿不能新建留样", 1, state.store.list("").size());
        }
        try (ActivityScenario<LabelActivity> details = ActivityScenario.launch(new Intent(state.context,
                LabelActivity.class).putExtra("id", history.id))) {
            await(details, activity -> "Lunch".equals(setting(activity.findViewById(R.id.labelMeal), R.id.detailFieldValue)));
            details.onActivity(activity -> {
                assertEquals("Sample details", text(activity.findViewById(R.id.navTitle)));
                assertEquals("清炒青菜", setting(activity.findViewById(R.id.labelDish), R.id.detailFieldValue));
                assertEquals("Reprint", text(activity.findViewById(R.id.printLabel)));
            });
        }
        assertEquals("英文详情不得修改历史餐次", "午餐", state.store.get(history.id).meal);
    }

    @Test
    public void englishDiagnosticsAndPrintableLabelPreserveDetailsAndBarcode() throws Exception {
        assertEquals("Recognition ready", AppText.diagnostic("识别服务已就绪"));
        assertEquals("The dish does not exist", AppText.diagnostic("菜品资料不存在"));
        String original = "设备返回未知错误 E900";
        assertTrue("外部原诊断必须保留用于排错", AppText.diagnostic(original).contains(original));
        assertTrue(AppText.diagnostic(original).startsWith("Service or device details: "));
        String remote = "设备返回：档口“关闭窗口”中的菜品“电子秤炖菜”提示“菜品资料不存在” E900";
        assertEquals("远端未知诊断中的业务名及已知词组必须原样保留",
                AppText.text(R.string.sample_core_external_details, remote), AppText.diagnostic(remote));
        String business = "菜品名称：关闭电子秤饭";
        assertEquals("打印字段标题不是诊断前缀，不能递归替换业务名称",
                AppText.text(R.string.sample_core_external_details, business), AppText.diagnostic(business));
        assertEquals(AppText.text(R.string.sample_core_message_117) + "E900",
                AppText.diagnostic("原生相机打开失败：E900"));
        assertEquals(AppText.text(R.string.sample_core_message_115) + "7)",
                AppText.diagnostic("原生相机打开失败（7）"));
        assertEquals(AppText.text(R.string.sample_core_message_039) + AppText.text(R.string.sample_core_message_011),
                AppText.diagnostic("设备已停用，请在 SDK 连接页检查激活和模型"));
        assertEquals("Recognition ready\nThe dish does not exist",
                AppText.diagnostic("识别服务已就绪\n菜品资料不存在"));
        assertEquals(AppText.text(R.string.sample_core_external_details, "Recognition ready\n" + remote),
                AppText.diagnostic("识别服务已就绪\n" + remote));
        assertEquals("Lunch", AppText.meal(history.meal));
        Bitmap english = null, chinese = null;
        try {
            english = LabelRenderer.render(history);
            assertEquals(320, english.getWidth());
            assertTrue("英文固定标签应包含标题和正文", english.getHeight() >= 300);
            assertTrue("标签标题区域不能为空白", ink(english, 0, 48) > 100);
            assertEquals("英文打印模板的条码必须仍为原记录ID", history.id, barcode(english));
            int[] englishHeader = header(english);
            language("zh");
            assertEquals("识别服务已就绪", AppText.diagnostic("识别服务已就绪"));
            chinese = LabelRenderer.render(history);
            assertFalse("切换语言后固定标签标题应重新渲染", Arrays.equals(englishHeader, header(chinese)));
            assertEquals(history.id, barcode(chinese));
            assertEquals("渲染标签不得改动餐次业务值", "午餐", history.meal);
            assertEquals("清炒青菜", history.dish);
            assertEquals(1, state.store.list("").size());
        } finally {
            if (english != null) english.recycle();
            if (chinese != null) chinese.recycle();
            language("en");
        }
    }

    private void language(String mode) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> LocalePreference.set(state.context, mode));
    }

    private static String text(View view) {
        return ((TextView) view).getText().toString();
    }

    private static String setting(View root, int id) {
        return text(root.findViewById(id));
    }

    private static int count(CatalogActivity activity) {
        RecyclerView list = activity.findViewById(R.id.managementList);
        return list.getAdapter() == null ? -1 : list.getAdapter().getItemCount();
    }

    private static boolean containsChinese(String text) {
        for (int i = 0; i < text.length(); i++)
            if (Character.UnicodeScript.of(text.charAt(i)) == Character.UnicodeScript.HAN)
                return true;
        return false;
    }

    private static Object field(Object owner, String name) {
        try {
            Field field = owner.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(owner);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    private static int[] header(Bitmap bitmap) {
        int[] pixels = new int[bitmap.getWidth() * 48];
        bitmap.getPixels(pixels, 0, bitmap.getWidth(), 0, 0, bitmap.getWidth(), 48);
        return pixels;
    }

    private static int ink(Bitmap bitmap, int from, int height) {
        int total = 0;
        for (int y = from; y < from + height; y++)
            for (int x = 0; x < bitmap.getWidth(); x++)
                if (Color.red(bitmap.getPixel(x, y)) < 128) total++;
        return total;
    }

    private static String barcode(Bitmap bitmap) throws Exception {
        int width = bitmap.getWidth(), height = 110;
        int[] pixels = new int[width * height];
        bitmap.getPixels(pixels, 0, width, 0, bitmap.getHeight() - height, width, height);
        Map<DecodeHintType, Object> hints = new EnumMap<>(DecodeHintType.class);
        hints.put(DecodeHintType.POSSIBLE_FORMATS, Collections.singletonList(BarcodeFormat.CODE_128));
        return new Code128Reader().decode(new BinaryBitmap(new HybridBinarizer(new RGBLuminanceSource(width, height, pixels))), hints).getText();
    }

    private static <T extends Activity> void await(ActivityScenario<T> page, Predicate<T> ready) {
        long deadline = SystemClock.uptimeMillis() + 10000;
        while (SystemClock.uptimeMillis() < deadline) {
            boolean[] complete = {false};
            page.onActivity(activity -> complete[0] = ready.test(activity));
            if (complete[0]) return;
            SystemClock.sleep(50);
        }
        fail("英文界面未达到预期状态");
    }
}
