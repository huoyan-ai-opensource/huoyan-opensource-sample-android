package cc.huoyan.sample;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import cc.huoyan.sample.data.SampleStore;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.UUID;

import static org.junit.Assert.*;

/**
 * 独立测试库验收升级和学习编码关联，不触碰实际记录、偏好及 SDK 授权。
 */
@RunWith(AndroidJUnit4.class)
public class SampleLocalFlowDeviceTest {
    @Test
    public void upgradeKeepsRecordsAndLinksLearnedDishAcrossRename() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String database = "sample-flow-test-" + UUID.randomUUID() + ".db";
        try {
            try (SQLiteDatabase db = context.openOrCreateDatabase(database, 0, null)) {
                db.execSQL("CREATE TABLE samples (id TEXT PRIMARY KEY, stall TEXT, meal TEXT, chef TEXT, dish TEXT, operator TEXT, grams TEXT, source TEXT, clazz TEXT, created INTEGER, print_state TEXT)");
                db.execSQL("INSERT INTO samples VALUES ('202611160000000001','热菜档','午餐','张师傅','红烧肉','李老师','125.5','演示手工输入','',1,'发送中')");
                db.setVersion(1);
            }
            String clazz;
            try (SampleStore store = new SampleStore(context, database)) {
                assertEquals("红烧肉", store.get("202611160000000001").dish);
                assertEquals("125.5", store.get("202611160000000001").grams);
                assertEquals(2, store.catalog("staff", "").size());
                assertEquals(1, store.catalog("stall", "").size());
                SampleStore.Entry dish = store.putEntry("dish", "红烧肉");
                clazz = dish.clazz;
                assertTrue(clazz.matches("[A-Za-z0-9]{1,50}"));
                assertEquals(clazz, store.putEntry("dish", "红烧肉").clazz);
                store.rememberLearned("ws://device-a:18086/ws", clazz, 101);
                assertEquals(1, store.learnedCount("ws://device-a:18086/ws", clazz));
                assertEquals(0, store.learnedCount("ws://device-b:18086/ws", clazz));
                store.renameEntry(dish.id, "家常红烧肉");
                assertEquals("家常红烧肉", store.dishName(clazz));
                assertEquals("红烧肉", store.get("202611160000000001").dish);
                assertEquals(1, store.list("热菜档", 0, 0).size());
                assertEquals(1, store.list("", 1, 2).size());
                assertTrue(store.list("", 2, 3).isEmpty());
                assertLegacyValueUnchanged(store);
            }
            try (SampleStore store = new SampleStore(context, database)) {
                assertEquals(clazz, store.putEntry("dish", "家常红烧肉").clazz);
                assertEquals(1, store.learnedCount("ws://device-a:18086/ws", clazz));
                assertEquals("红烧肉", store.list("", 0, 0).get(0).dish);
                assertLegacyValueUnchanged(store);
            }
        } finally {
            context.deleteDatabase(database);
        }
    }

    private static void assertLegacyValueUnchanged(SampleStore store) {
        try (Cursor cursor = store.getReadableDatabase().query("samples", new String[]{"print_state"},
                "id=?", new String[]{"202611160000000001"}, null, null, null)) {
            assertTrue(cursor.moveToFirst());
            assertEquals("打开和升级旧库不再解释或重写遗留打印字段", "发送中", cursor.getString(0));
        }
    }
}
