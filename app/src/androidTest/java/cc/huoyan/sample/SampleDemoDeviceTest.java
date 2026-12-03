package cc.huoyan.sample;

import android.graphics.Bitmap;
import android.database.Cursor;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import cc.huoyan.sample.data.SampleStore;
import cc.huoyan.sample.domain.SampleRecord;
import cc.huoyan.sample.device.print.LabelRenderer;
import cc.huoyan.sample.device.print.SamplePrinter;

import com.google.zxing.*;
import com.google.zxing.common.HybridBinarizer;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.IOException;

import static org.junit.Assert.*;

/**
 * 真实 Android 数据库与标签画布验收；不访问业务服务或真实打印设备。
 */
@RunWith(AndroidJUnit4.class)
public class SampleDemoDeviceTest {
    @Test
    public void differentFormValuesSurviveRecreation() throws Exception {
        try (SampleFaceUiFixture fixture = new SampleFaceUiFixture()) {
            fixture.blockEntryHardware();
            long stall = fixture.store.putEntry("stall", "热菜档").id;
            fixture.store.saveDish(0, "红烧肉", stall);
            fixture.store.putEntry("staff", "张师傅");
            fixture.store.putEntry("staff", "李老师");
            try (androidx.test.core.app.ActivityScenario<cc.huoyan.sample.ui.MainActivity> scenario =
                         androidx.test.core.app.ActivityScenario.launch(cc.huoyan.sample.ui.MainActivity.class)) {
                scenario.onActivity(activity -> {
                    for (String[] choice : new String[][]{{"pickstall", "热菜档"}, {"pickstaffChef", "张师傅"},
                            {"pickstaffOperator", "李老师"}, {"pickDish", "红烧肉"}}) {
                        android.os.Bundle result = new android.os.Bundle();
                        result.putString("id", choice[1]);
                        activity.getSupportFragmentManager().setFragmentResult(choice[0], result);
                    }
                });
                SampleFaceUiFixture.settle();
                scenario.onActivity(SampleDemoDeviceTest::assertChoiceForm);
                scenario.recreate();
                SampleFaceUiFixture.settle();
                scenario.onActivity(SampleDemoDeviceTest::assertChoiceForm);
            }
            assertEquals(0, fixture.sdkGuard.connections());
        }
    }

    private static void assertChoiceForm(cc.huoyan.sample.ui.MainActivity activity) {
        int[] values = {R.id.stallValue, R.id.chefValue, R.id.operatorValue, R.id.dishValue};
        String[] expected = {"热菜档", "张师傅", "李老师", "红烧肉"};
        for (int index = 0; index < values.length; index++) {
            android.view.View field = activity.findViewById(values[index]);
            assertNotNull("本批资料使用当前选择控件", field);
            assertFalse("资料不再提供自由输入框", field instanceof android.widget.EditText);
            assertEquals(expected[index], ((android.widget.TextView) field).getText().toString());
        }
        assertFalse(activity.findViewById(R.id.gramsValue) instanceof android.widget.EditText);
        for (String legacy : new String[]{"gramsField", "manualWeight"}) {
            int id = activity.getResources().getIdentifier(legacy, "id", activity.getPackageName());
            assertTrue("没有手工克数入口", id == 0 || activity.findViewById(id) == null);
        }
    }

    @Test
    public void savedRecordSurvivesReopenAndBarcodeMatches() throws Exception {
        try (SampleFaceUiFixture fixture = new SampleFaceUiFixture()) {
            checkSavedRecordAndBarcode(fixture);
        }
    }

    private static void checkSavedRecordAndBarcode(SampleFaceUiFixture fixture) throws Exception {
        android.content.Context context = fixture.context;
        SampleRecord row = new SampleRecord();
        row.stall = "风味档口";
        row.meal = "午餐";
        row.chef = "丁厨师";
        row.dish = "红烧肉";
        row.operator = "丁老师";
        row.grams = "143.5";
        row.weightSource = "演示手工输入";
        row.clazz = "";
        SampleStore store = fixture.store;
        row = store.save(row);
        String id = row.id;
        store.close();
        row = store.get(id);
        assertEquals("143.5", row.grams);
        assertEquals(1, store.list(id).size());
        Bitmap label = LabelRenderer.render(row);
        try {
            int[] pixels = new int[label.getWidth() * label.getHeight()];
            label.getPixels(pixels, 0, label.getWidth(), 0, 0, label.getWidth(), label.getHeight());
            BinaryBitmap image = new BinaryBitmap(new HybridBinarizer(new RGBLuminanceSource(label.getWidth(), label.getHeight(), pixels)));
            Result result = new MultiFormatReader().decode(image);
            assertEquals(id, result.getText());
        } finally {
            label.recycle();
        }
        // 未选择打印设备必须失败，失败不撤销或改写已经保存的留样记录。
        try {
            SamplePrinter.test(context, "");
            fail();
        } catch (IOException expected) {
        }
        assertEquals("红烧肉", store.get(id).dish);
        assertEquals("风味档口", store.get(id).stall);
        assertEquals("丁老师", store.get(id).operator);
        try (Cursor cursor = store.getReadableDatabase().query("samples", new String[]{"print_state"},
                "id=?", new String[]{id}, null, null, null)) {
            assertTrue(cursor.moveToFirst());
            assertTrue("新记录不再写入遗留打印字段", cursor.isNull(0));
        }
        assertEquals("今日已留样 1 份", store.overview());
        store.close();
        assertEquals("143.5", store.get(id).grams);
        assertEquals("红烧肉", store.get(id).dish);
        assertEquals("丁老师", store.get(id).operator);
        assertEquals(1, store.list("", row.createdAt, row.createdAt + 1).size());
    }
}

