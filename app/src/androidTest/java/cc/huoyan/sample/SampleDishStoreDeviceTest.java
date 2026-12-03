package cc.huoyan.sample;

import android.content.ContentValues;
import android.content.Context;
import android.database.sqlite.SQLiteDatabase;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.UUID;

import cc.huoyan.sample.data.SampleStore;
import cc.huoyan.sample.domain.SampleRecord;
import cc.huoyan.sample.domain.SampleStaff;

import static org.junit.Assert.*;

/**
 * 独立数据库验证菜品档口关联、旧库迁移及删除范围，不连接真实 SDK。
 */
@RunWith(AndroidJUnit4.class)
public final class SampleDishStoreDeviceTest {
    private final Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();

    @Test
    public void allPreviousSchemaVersionsKeepHistoryAndDoNotGuessDishStallRelations() {
        for (int version = 1; version <= 3; version++) {
            String database = "sample-dish-migration-" + version + "-" + UUID.randomUUID() + ".db";
            try {
                createOldDatabase(database, version);
                long personId;
                long dishId;
                String clazz;
                try (SampleStore store = new SampleStore(app, database)) {
                    assertEquals(6, store.getReadableDatabase().getVersion());
                    SampleRecord old = store.get("old-record");
                    assertEquals("原出餐档口", old.stall);
                    assertEquals("红烧肉", old.dish);
                    assertEquals("125.5", old.grams);
                    assertEquals("旧编码", old.clazz);
                    assertEquals("原留样人", old.operator);
                    assertEquals(version == 3 ? "face" : "manual", old.operatorSource);
                    if (version == 3) {
                        assertEquals(7, old.operatorId);
                        assertEquals((1L << 52) + 123, old.operatorPersonId);
                        assertEquals(123456, old.operatorVerifiedAt);
                        assertEquals(SampleStore.faceConnectionKey(), old.operatorEndpoint);
                    }
                    assertEquals(1, store.list("").size());
                    SampleStore.Entry dish = store.dishByName("红烧肉");
                    assertNotNull(dish);
                    assertEquals("升级不能从历史同名菜品猜测默认出餐档口", 0, dish.stallId);
                    assertEquals("", dish.stallName);
                    SampleStaff staff = store.staffList("原留样人", true).get(0);
                    assertTrue(staff.active);
                    personId = staff.personId;
                    assertTrue(personId >= (1L << 52));
                    if (version >= 2) {
                        assertEquals(9, dish.id);
                        assertEquals("stable-clazz", dish.clazz);
                        assertEquals(1, store.learnedCount("old-sdk", "stable-clazz"));
                    }
                    if (version == 3) {
                        assertEquals((1L << 52) + 123, personId);
                        assertEquals(555, staff.faceUid);
                    }
                    SampleStore.Entry stall = store.catalog("stall", "原出餐档口").get(0);
                    dish = store.saveDish(dish.id, dish.name, stall.id);
                    dishId = dish.id;
                    clazz = dish.clazz;
                    assertEquals(stall.id, dish.stallId);
                    assertEquals("原出餐档口", dish.stallName);
                    assertEquals("原出餐档口", store.get("old-record").stall);
                }
                try (SampleStore store = new SampleStore(app, database)) {
                    assertEquals(personId, store.staffList("原留样人", true).get(0).personId);
                    assertEquals(clazz, store.entry(dishId).clazz);
                    assertEquals("原出餐档口", store.dishByClass(clazz).stallName);
                    assertEquals("原出餐档口", store.catalog("dish", "红烧肉").get(0).stallName);
                }
            } finally {
                app.deleteDatabase(database);
            }
        }
    }

    @Test
    public void dishAssociationUsesStableStallIdAndUpdatesAreAtomicWithoutOverwritingOtherDishes() {
        try (Fixture fixture = new Fixture()) {
            SampleStore store = fixture.store;
            long first = store.putEntry("stall", "热菜档").id;
            long second = store.putEntry("stall", "面点档").id;
            long staff = store.putEntry("staff", "留样员").id;
            SampleStore.Entry dish = store.saveDish(0, "红烧肉", first);
            String clazz = dish.clazz;
            assertNotNull(clazz);
            assertEquals(first, dish.stallId);
            assertEquals("热菜档", dish.stallName);
            // 普通留样保存仍调用旧接口，不能因此擦掉菜品管理里的默认档口。
            assertEquals(first, store.putEntry("dish", "红烧肉").stallId);
            store.renameEntry(first, "热菜新档名");
            assertEquals(first, store.dishByClass(clazz).stallId);
            assertEquals("热菜新档名", store.entry(dish.id).stallName);
            assertEquals("热菜新档名", store.catalog("dish", "红烧肉").get(0).stallName);

            invalid(() -> store.saveDish(0, "红烧肉", second));
            assertEquals("新增重名不能静默覆盖原关联", first, store.entry(dish.id).stallId);
            invalid(() -> store.saveDish(dish.id, "错误改名", staff));
            invalid(() -> store.saveDish(dish.id, "错误改名", Long.MAX_VALUE));
            invalid(() -> store.saveDish(dish.id, "错误改名", -1));
            invalid(() -> store.saveDish(first, "错误资料类型", 0));
            assertEquals("红烧肉", store.entry(dish.id).name);
            assertEquals(first, store.entry(dish.id).stallId);
            SampleStore.Entry other = store.saveDish(0, "清炒青菜", second);
            invalid(() -> store.saveDish(dish.id, other.name, second));
            assertEquals("红烧肉", store.entry(dish.id).name);
            assertEquals(first, store.entry(dish.id).stallId);
            SampleStore.Entry moved = store.saveDish(dish.id, "家常红烧肉", second);
            assertEquals(clazz, moved.clazz);
            assertEquals(second, moved.stallId);
            assertEquals("面点档", moved.stallName);
            SampleStore.Entry cleared = store.saveDish(dish.id, "家常红烧肉", 0);
            assertEquals(clazz, cleared.clazz);
            assertEquals(0, cleared.stallId);
            assertEquals("", cleared.stallName);
            assertEquals(2, store.catalog("dish", "").size());
        }
    }

    @Test
    public void deletingDishOnlyRemovesItsLocalCatalogAndLearningCountersWhileHistoryRemainsReadable() {
        try (Fixture fixture = new Fixture()) {
            SampleStore store = fixture.store;
            long stall = store.putEntry("stall", "原出餐档口").id;
            long staff = store.putEntry("staff", "原留样人").id;
            SampleStore.Entry dish = store.saveDish(0, "红烧肉", stall);
            SampleStore.Entry other = store.saveDish(0, "清炒青菜", stall);
            store.rememberLearned("sdk-a", dish.clazz, 101);
            store.rememberLearned("sdk-b", dish.clazz, 102);
            store.rememberLearned("sdk-a", other.clazz, 103);
            insertHistory(store.getWritableDatabase(), dish.clazz);
            store.renameEntry(stall, "档口新名称");
            assertEquals("档口新名称", store.entry(dish.id).stallName);
            assertEquals("原出餐档口", store.get("old-record").stall);
            invalid(() -> store.deleteDish(stall));
            invalid(() -> store.deleteDish(staff));
            assertEquals(1, store.learnedCount("sdk-a", dish.clazz));
            store.deleteDish(dish.id);
            assertNull(store.entry(dish.id));
            assertNull(store.dishByClass(dish.clazz));
            assertNull(store.dishByName("红烧肉"));
            assertEquals(0, store.learnedCount("sdk-a", dish.clazz));
            assertEquals(0, store.learnedCount("sdk-b", dish.clazz));
            assertEquals(1, store.learnedCount("sdk-a", other.clazz));
            assertEquals(1, store.catalog("dish", "").size());
            assertEquals("清炒青菜", store.catalog("dish", "").get(0).name);
            assertEquals("档口新名称", store.entry(stall).name);
            assertNotNull(store.staff(staff));
            assertEquals("红烧肉", store.get("old-record").dish);
            assertEquals("原出餐档口", store.get("old-record").stall);
            assertEquals(dish.clazz, store.get("old-record").clazz);
            assertEquals(1, store.list("").size());
            SampleStore.Entry recreated = store.saveDish(0, "红烧肉", 0);
            assertNotEquals("删除后新增不能接管旧SDK分类", dish.clazz, recreated.clazz);
            assertNotEquals(dish.id, recreated.id);
            assertEquals(0, recreated.stallId);
        }
    }

    private void createOldDatabase(String database, int version) {
        try (SQLiteDatabase db = app.openOrCreateDatabase(database, 0, null)) {
            db.execSQL("CREATE TABLE samples (id TEXT PRIMARY KEY, stall TEXT, meal TEXT, chef TEXT, dish TEXT, operator TEXT, grams TEXT, source TEXT, clazz TEXT, created INTEGER, print_state TEXT)");
            insertHistory(db, "旧编码");
            if (version >= 2) {
                db.execSQL("CREATE TABLE catalog (id INTEGER PRIMARY KEY AUTOINCREMENT, kind TEXT NOT NULL, name TEXT NOT NULL, clazz TEXT UNIQUE, UNIQUE(kind,name))");
                db.execSQL("CREATE TABLE learned_samples (uid INTEGER NOT NULL, endpoint TEXT NOT NULL, clazz TEXT NOT NULL, created INTEGER NOT NULL, PRIMARY KEY(endpoint,uid))");
                db.execSQL("INSERT INTO catalog(id,kind,name,clazz) VALUES (7,'staff','原留样人',NULL),(8,'stall','原出餐档口',NULL),(9,'dish','红烧肉','stable-clazz')");
                db.execSQL("INSERT INTO learned_samples VALUES(11,'old-sdk','stable-clazz',1)");
            }
            if (version == 3) {
                db.execSQL("ALTER TABLE catalog ADD COLUMN active INTEGER NOT NULL DEFAULT 1");
                db.execSQL("ALTER TABLE catalog ADD COLUMN person_id INTEGER");
                db.execSQL("CREATE UNIQUE INDEX catalog_person_id ON catalog(person_id)");
                db.execSQL("CREATE TABLE staff_face_links (staff_id INTEGER NOT NULL, endpoint TEXT NOT NULL, uid INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(staff_id,endpoint))");
                db.execSQL("UPDATE catalog SET person_id=? WHERE id=7", new Object[]{(1L << 52) + 123});
                db.execSQL("INSERT INTO staff_face_links(staff_id,endpoint,uid) VALUES(7,?,555)",
                        new Object[]{SampleStore.faceConnectionKey()});
                db.execSQL("ALTER TABLE samples ADD COLUMN operator_id INTEGER NOT NULL DEFAULT 0");
                db.execSQL("ALTER TABLE samples ADD COLUMN operator_person_id INTEGER NOT NULL DEFAULT 0");
                db.execSQL("ALTER TABLE samples ADD COLUMN operator_verified_at INTEGER NOT NULL DEFAULT 0");
                db.execSQL("ALTER TABLE samples ADD COLUMN operator_endpoint TEXT NOT NULL DEFAULT ''");
                db.execSQL("ALTER TABLE samples ADD COLUMN operator_source TEXT NOT NULL DEFAULT 'manual'");
                db.execSQL("UPDATE samples SET operator_id=7,operator_person_id=?,operator_verified_at=123456,"
                                + "operator_endpoint=?,operator_source='face' WHERE id='old-record'",
                        new Object[]{(1L << 52) + 123, SampleStore.faceConnectionKey()});
            }
            db.setVersion(version);
        }
    }

    private static void insertHistory(SQLiteDatabase db, String clazz) {
        ContentValues row = new ContentValues();
        row.put("id", "old-record");
        row.put("stall", "原出餐档口");
        row.put("meal", "午餐");
        row.put("chef", "原厨师");
        row.put("dish", "红烧肉");
        row.put("operator", "原留样人");
        row.put("grams", "125.5");
        row.put("source", "电子秤");
        row.put("clazz", clazz);
        row.put("created", 1);
        row.put("print_state", "未打印");
        db.insertOrThrow("samples", null, row);
    }

    private static void invalid(Runnable work) {
        try {
            work.run();
            fail("无效菜品或档口不能修改资料");
        } catch (IllegalArgumentException expected) {
        }
    }

    private final class Fixture implements AutoCloseable {
        final String database = "sample-dish-store-" + UUID.randomUUID() + ".db";
        final SampleStore store = new SampleStore(app, database);

        @Override
        public void close() {
            store.close();
            app.deleteDatabase(database);
        }
    }
}
