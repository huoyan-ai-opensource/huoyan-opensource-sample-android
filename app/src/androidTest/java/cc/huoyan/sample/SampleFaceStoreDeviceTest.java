package cc.huoyan.sample;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.sqlite.SQLiteDatabase;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import cc.huoyan.sample.data.SampleStore;
import cc.huoyan.sample.domain.SampleRecord;
import cc.huoyan.sample.domain.SampleStaff;

import static org.junit.Assert.*;

/**
 * 独立数据库验证旧资料升级及可选人脸的保存门槛，不连接或写入真实 SDK。
 */
@RunWith(AndroidJUnit4.class)
public final class SampleFaceStoreDeviceTest {
    private final Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();

    @Test
    public void upgradingVersionTwoPreservesHistoryAndStableCatalogIdentities() {
        String database = "sample-face-migration-" + UUID.randomUUID() + ".db";
        try {
            try (SQLiteDatabase db = app.openOrCreateDatabase(database, 0, null)) {
                db.execSQL("CREATE TABLE samples (id TEXT PRIMARY KEY, stall TEXT, meal TEXT, chef TEXT, dish TEXT, operator TEXT, grams TEXT, source TEXT, clazz TEXT, created INTEGER, print_state TEXT)");
                db.execSQL("CREATE TABLE catalog (id INTEGER PRIMARY KEY AUTOINCREMENT, kind TEXT NOT NULL, name TEXT NOT NULL, clazz TEXT UNIQUE, UNIQUE(kind,name))");
                db.execSQL("CREATE TABLE learned_samples (uid INTEGER NOT NULL, endpoint TEXT NOT NULL, clazz TEXT NOT NULL, created INTEGER NOT NULL, PRIMARY KEY(endpoint,uid))");
                db.execSQL("INSERT INTO samples VALUES ('old-record','热菜档','午餐','厨师甲','红烧肉','留样员甲','125.5','电子秤','dish-code',1,'未打印')");
                db.execSQL("INSERT INTO catalog(id,kind,name,clazz) VALUES (7,'staff','留样员甲',NULL),(9,'dish','红烧肉','dish-code')");
                db.execSQL("INSERT INTO learned_samples VALUES(11,'old-endpoint','dish-code',1)");
                db.setVersion(2);
            }
            long personId;
            try (SampleStore store = new SampleStore(app, database)) {
                SampleRecord old = store.get("old-record");
                assertEquals("留样员甲", old.operator);
                assertEquals("125.5", old.grams);
                assertEquals("电子秤", old.weightSource);
                assertEquals("manual", old.operatorSource);
                assertEquals(0, old.operatorId);
                assertEquals(1, store.learnedCount("old-endpoint", "dish-code"));
                SampleStaff staff = store.staff(7);
                assertNotNull(staff);
                assertTrue(staff.active);
                personId = staff.personId;
                assertTrue(personId >= (1L << 52));
                assertTrue(personId < (1L << 53));
                store.updateStaff(7, "留样员新姓名", true);
                assertEquals(personId, store.staff(7).personId);
                assertEquals("留样员甲", store.get("old-record").operator);
                assertEquals("dish-code", store.putEntry("dish", "红烧肉").clazz);
            }
            try (SampleStore store = new SampleStore(app, database)) {
                assertEquals(personId, store.staff(7).personId);
                assertEquals("留样员新姓名", store.staffByPersonId(personId).name);
                assertEquals(6, store.getReadableDatabase().getVersion());
            }
        } finally {
            app.deleteDatabase(database);
        }
    }

    @Test
    public void enrollmentStateIsIsolatedByEndpointAndInactiveStaffCannotBeSelectedOrResurrected() {
        try (Fixture fixture = new Fixture()) {
            SampleStore store = fixture.store;
            long id = store.putEntry("staff", "人员甲").id;
            long personId = store.staff(id).personId;
            String first = SampleStore.faceConnectionKey();
            store.updateStaffFace(id, 101, first);
            assertEquals(101, store.staff(id).faceUid);
            fixture.preferences.edit().putString("sdk_url", "ws://192.0.2.55:18086/ws").commit();
            String second = SampleStore.faceConnectionKey();
            assertNotEquals(first, second);
            assertEquals(0, store.staff(id).faceUid);
            store.updateStaffFace(id, 202, second);
            assertEquals(202, store.staff(id).faceUid);
            fixture.preferences.edit().putString("sdk_url", "ws://127.0.0.1:18086/ws").commit();
            assertEquals(101, store.staff(id).faceUid);
            assertEquals(personId, store.staff(id).personId);
            store.setStaffActive(id, false);
            assertTrue(store.catalog("staff", "").isEmpty());
            assertTrue(store.staffList("", false).isEmpty());
            assertEquals(1, store.staffList("", true).size());
            expectFailure(() -> store.putEntry("staff", "人员甲"));
            assertFalse(store.staff(id).active);
            long other = store.putEntry("staff", "已占用姓名").id;
            expectFailure(() -> store.updateStaff(id, "已占用姓名", true));
            assertEquals("人员甲", store.staff(id).name);
            assertFalse("冲突编辑不能提前启用原人员", store.staff(id).active);
            assertTrue(store.staff(other).active);
            store.updateStaff(id, "人员乙", true);
            assertEquals(personId, store.staff(id).personId);
            assertEquals(101, store.staff(id).faceUid);
            assertEquals(2, store.catalog("staff", "").size());
            assertEquals("人员乙", store.staff(id).name);
        }
    }

    @Test
    public void enabledFaceGateRequiresCurrentActiveIdentityAndSavedRecordsKeepTheirNameSnapshot() {
        try (Fixture fixture = new Fixture()) {
            SampleStore store = fixture.store;
            long id = store.putEntry("staff", "留样员甲").id;
            SampleStaff staff = store.staff(id);
            fixture.preferences.edit().putBoolean("sample_face_enabled", true).commit();
            expectFailure(() -> store.save(record()));
            SampleRecord face = record();
            face.operatorId = id;
            face.operatorPersonId = staff.personId;
            face.operatorVerifiedAt = System.currentTimeMillis();
            face.operatorEndpoint = SampleStore.faceConnectionKey();
            face.operatorSource = "face";
            expectFailure(() -> store.save(face));
            store.updateStaffFace(id, 301, face.operatorEndpoint);
            SampleRecord saved = store.save(face);
            assertEquals("留样员甲", saved.operator);
            assertEquals(id, store.get(saved.id).operatorId);
            assertEquals(staff.personId, store.get(saved.id).operatorPersonId);
            assertEquals("face", store.get(saved.id).operatorSource);
            store.renameEntry(id, "留样员乙");
            assertEquals("留样员甲", store.get(saved.id).operator);
            face.operatorEndpoint = "ws://another-device:18086/ws|false";
            expectFailure(() -> store.save(face));
            face.operatorEndpoint = SampleStore.faceConnectionKey();
            store.setStaffActive(id, false);
            expectFailure(() -> store.save(face));
            // 关闭开关恢复人工登记，历史已验证记录仍完整可读、可打印。
            fixture.preferences.edit().putBoolean("sample_face_enabled", false).commit();
            SampleRecord manual = store.save(record());
            assertEquals("manual", manual.operatorSource);
            assertEquals("face", store.get(saved.id).operatorSource);
            assertEquals(2, store.list("").size());
        }
    }

    private static SampleRecord record() {
        SampleRecord record = new SampleRecord();
        record.stall = "热菜档";
        record.meal = "午餐";
        record.chef = "厨师甲";
        record.dish = "红烧肉";
        record.operator = "人工选择留样员";
        record.grams = "125.5";
        record.weightSource = "手工输入";
        record.clazz = "dish-code";
        return record;
    }

    private static void expectFailure(Runnable work) {
        try {
            work.run();
            fail("无效身份或停用人员不能通过保存门槛");
        } catch (IllegalStateException | IllegalArgumentException expected) {
        }
    }

    private final class Fixture implements AutoCloseable {
        final SharedPreferences preferences = app.getSharedPreferences("sample_devices", Context.MODE_PRIVATE);
        final Map<String, ?> previous = new HashMap<>(preferences.getAll());
        final String database = "sample-face-store-" + UUID.randomUUID() + ".db";
        final SampleStore store = new SampleStore(app, database);

        Fixture() {
            assertTrue(preferences.edit().putString("sdk_url", "ws://127.0.0.1:18086/ws")
                    .putBoolean("sdk_local_aidl", false).putBoolean("sample_face_enabled", false).commit());
        }

        @Override
        public void close() {
            store.close();
            app.deleteDatabase(database);
            SharedPreferences.Editor restore = preferences.edit().clear();
            for (Map.Entry<String, ?> entry : previous.entrySet()) {
                Object value = entry.getValue();
                if (value instanceof String) restore.putString(entry.getKey(), (String) value);
                else if (value instanceof Boolean)
                    restore.putBoolean(entry.getKey(), (Boolean) value);
                else if (value instanceof Integer) restore.putInt(entry.getKey(), (Integer) value);
                else if (value instanceof Long) restore.putLong(entry.getKey(), (Long) value);
                else if (value instanceof Float) restore.putFloat(entry.getKey(), (Float) value);
                else if (value instanceof Set)
                    restore.putStringSet(entry.getKey(), new HashSet<>((Set<String>) value));
            }
            assertTrue("恢复原设备偏好", restore.commit());
        }
    }
}
