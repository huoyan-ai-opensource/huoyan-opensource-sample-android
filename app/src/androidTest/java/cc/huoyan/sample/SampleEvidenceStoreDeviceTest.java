package cc.huoyan.sample;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Bitmap;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import cc.huoyan.sample.data.SampleStore;
import cc.huoyan.sample.domain.SampleRecord;
import cc.huoyan.sample.domain.SampleStaff;

import static org.junit.Assert.*;

/**
 * 独立业务库验证识别照片和记录绑定、旧库迁移与失败清理，不连接算法或修改正式资料。
 */
@RunWith(AndroidJUnit4.class)
public final class SampleEvidenceStoreDeviceTest {
    private final Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();

    @Test
    public void savedEvidenceKeepsExactRecognitionJpegAndRejectsChangedFilesOrForeignPaths() throws Exception {
        try (Fixture fixture = new Fixture()) {
            byte[] jpeg = jpeg(0xff226688);
            SampleRecord saved = fixture.store.save(record(fixture.store), jpeg);
            fixture.photos.add(saved.evidencePath);
            assertFalse(saved.evidencePath.isEmpty());
            assertTrue(saved.evidenceSha256.matches("[a-f0-9]{64}"));
            SampleRecord loaded = fixture.store.get(saved.id);
            assertEquals(saved.evidencePath, loaded.evidencePath);
            assertEquals(saved.evidenceSha256, loaded.evidenceSha256);
            assertArrayEquals("必须保存提交识别的原字节，不能重拍或重编码", jpeg, fixture.store.evidence(saved.id));
            assertArrayEquals(jpeg, fixture.store.evidence(saved.id));

            try (FileOutputStream stream = new FileOutputStream(new File(app.getFilesDir(), saved.evidencePath))) {
                stream.write(jpeg(0xffdd8844));
            }
            expectIOException(() -> fixture.store.evidence(saved.id));
            ContentValues path = new ContentValues();
            path.put("evidence_path", "../databases/samples.db");
            fixture.store.getWritableDatabase().update("samples", path, "id=?", new String[]{saved.id});
            expectIOException(() -> fixture.store.evidence(saved.id));
        }
    }

    @Test
    public void newSamplesRequireRealScaleSourceAndValidRecognitionJpeg() throws Exception {
        try (Fixture fixture = new Fixture()) {
            SampleRecord manual = record(fixture.store);
            manual.weightSource = "手工输入";
            try {
                fixture.store.save(manual, jpeg(0xff223344));
                fail("新留样不能保存手工克数");
            } catch (IllegalArgumentException expected) {
                assertTrue(expected.getMessage().contains("电子秤"));
            }
            expectIOException(() -> fixture.store.save(record(fixture.store), null));
            expectIOException(() -> fixture.store.save(record(fixture.store), new byte[]{1, 2, 3}));
            assertTrue(fixture.store.list("").isEmpty());
        }
    }

    @Test
    public void databaseInsertFailureRemovesOnlyTheNewPhotoAndDoesNotSaveAPartialRecord() throws Exception {
        try (Fixture fixture = new Fixture()) {
            fixture.store.getWritableDatabase().execSQL("CREATE TRIGGER reject_sample BEFORE INSERT ON samples BEGIN SELECT RAISE(ABORT, '照片回归拒绝写入'); END");
            SampleRecord failed = record(fixture.store);
            try {
                fixture.store.save(failed, jpeg(0xff223344));
                fail("测试写入须失败");
            } catch (android.database.SQLException expected) {
                assertFalse(new File(app.getFilesDir(), "evidence/samples/" + failed.id + ".jpg").exists());
                assertEquals("", failed.evidencePath);
                assertEquals("", failed.evidenceSha256);
            }
            assertTrue(fixture.store.list("").isEmpty());
        }
    }

    @Test
    public void versionFourUpgradeKeepsHistoricalRowsAndLeavesTheirMissingEvidenceExplicit() throws Exception {
        String database = "sample-evidence-v4-" + UUID.randomUUID() + ".db";
        try {
            try (SQLiteDatabase db = app.openOrCreateDatabase(database, 0, null)) {
                db.execSQL("CREATE TABLE samples (id TEXT PRIMARY KEY, stall TEXT, meal TEXT, chef TEXT, dish TEXT, operator TEXT, grams TEXT, source TEXT, clazz TEXT, created INTEGER, print_state TEXT, operator_id INTEGER NOT NULL DEFAULT 0, operator_person_id INTEGER NOT NULL DEFAULT 0, operator_verified_at INTEGER NOT NULL DEFAULT 0, operator_endpoint TEXT NOT NULL DEFAULT '', operator_source TEXT NOT NULL DEFAULT 'manual')");
                db.execSQL("INSERT INTO samples(id,stall,meal,chef,dish,operator,grams,source,clazz,created,print_state) VALUES('old','原档口','午餐','原厨师','原菜品','原人员','124','电子秤','original',1,'未打印')");
                db.execSQL("CREATE TABLE catalog (id INTEGER PRIMARY KEY AUTOINCREMENT, kind TEXT NOT NULL, name TEXT NOT NULL, clazz TEXT UNIQUE, active INTEGER NOT NULL DEFAULT 1, person_id INTEGER, stall_id INTEGER NOT NULL DEFAULT 0, UNIQUE(kind,name))");
                db.execSQL("CREATE UNIQUE INDEX catalog_person_id ON catalog(person_id)");
                db.execSQL("CREATE TABLE learned_samples (uid INTEGER NOT NULL, endpoint TEXT NOT NULL, clazz TEXT NOT NULL, created INTEGER NOT NULL, PRIMARY KEY(endpoint,uid))");
                db.execSQL("CREATE TABLE staff_face_links (staff_id INTEGER NOT NULL, endpoint TEXT NOT NULL, uid INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(staff_id,endpoint))");
                db.execSQL("INSERT INTO catalog(id,kind,name,clazz,stall_id) VALUES(8,'stall','原档口',NULL,0),(9,'dish','原菜品','original',8)");
                db.execSQL("INSERT INTO learned_samples VALUES(33,'old-sdk','original',1)");
                db.setVersion(4);
            }
            try (SampleStore store = new SampleStore(app, database)) {
                assertEquals(6, store.getReadableDatabase().getVersion());
                SampleRecord old = store.get("old");
                assertEquals("原档口", old.stall);
                assertEquals("原菜品", old.dish);
                assertEquals("124", old.grams);
                assertEquals("电子秤", old.weightSource);
                assertEquals("", old.evidencePath);
                assertEquals("", old.evidenceSha256);
                assertEquals(8, store.dishByClass("original").stallId);
                assertEquals(1, store.learnedCount("old-sdk", "original"));
                expectIOException(() -> store.evidence("old"));
            }
        } finally {
            app.deleteDatabase(database);
        }
    }

    @Test
    public void versionFiveUpgradeKeepsDishPhotoAndHistoricalFaceIdentityWithoutInventingAFaceImage() throws Exception {
        String database = "sample-evidence-v5-" + UUID.randomUUID() + ".db";
        String historicalId = Long.toString(System.currentTimeMillis()) + "98765";
        File oldPhoto = new File(app.getFilesDir(), "evidence/samples/" + historicalId + ".jpg").getCanonicalFile();
        assertEquals(new File(app.getFilesDir(), "evidence/samples").getCanonicalFile(), oldPhoto.getParentFile());
        byte[] image = jpeg(0xff195b93);
        String hash = sha256(image);
        Map<String, ?> beforePreferences = new HashMap<>(app.getSharedPreferences("sample_devices", Context.MODE_PRIVATE).getAll());
        try {
            assertFalse(oldPhoto.exists());
            assertTrue(oldPhoto.getParentFile().isDirectory() || oldPhoto.getParentFile().mkdirs());
            try (FileOutputStream stream = new FileOutputStream(oldPhoto)) {
                stream.write(image);
            }
            try (SQLiteDatabase db = app.openOrCreateDatabase(database, 0, null)) {
                db.execSQL("CREATE TABLE samples (id TEXT PRIMARY KEY, stall TEXT, meal TEXT, chef TEXT, dish TEXT, operator TEXT, grams TEXT, source TEXT, clazz TEXT, created INTEGER, print_state TEXT, operator_id INTEGER NOT NULL DEFAULT 0, operator_person_id INTEGER NOT NULL DEFAULT 0, operator_verified_at INTEGER NOT NULL DEFAULT 0, operator_endpoint TEXT NOT NULL DEFAULT '', operator_source TEXT NOT NULL DEFAULT 'manual', evidence_path TEXT NOT NULL DEFAULT '', evidence_sha256 TEXT NOT NULL DEFAULT '')");
                db.execSQL("INSERT INTO samples(id,stall,meal,chef,dish,operator,grams,source,clazz,created,print_state,operator_id,operator_person_id,operator_verified_at,operator_endpoint,operator_source,evidence_path,evidence_sha256) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                        new Object[]{historicalId, "原档口", "晚餐", "原厨师", "原菜品", "原人员", "125", "电子秤", "kept-clazz", 123456L, "旧打印快照", 7L, (1L << 52) + 77, 123400L, "old-face-sdk", "face", "evidence/samples/" + historicalId + ".jpg", hash});
                db.execSQL("CREATE TABLE catalog (id INTEGER PRIMARY KEY AUTOINCREMENT, kind TEXT NOT NULL, name TEXT NOT NULL, clazz TEXT UNIQUE, active INTEGER NOT NULL DEFAULT 1, person_id INTEGER, stall_id INTEGER NOT NULL DEFAULT 0, UNIQUE(kind,name))");
                db.execSQL("CREATE UNIQUE INDEX catalog_person_id ON catalog(person_id)");
                db.execSQL("CREATE TABLE learned_samples (uid INTEGER NOT NULL, endpoint TEXT NOT NULL, clazz TEXT NOT NULL, created INTEGER NOT NULL, PRIMARY KEY(endpoint,uid))");
                db.execSQL("CREATE TABLE staff_face_links (staff_id INTEGER NOT NULL, endpoint TEXT NOT NULL, uid INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(staff_id,endpoint))");
                db.execSQL("INSERT INTO catalog(id,kind,name,clazz,person_id,stall_id) VALUES(7,'staff','原人员',NULL,?,0),(8,'stall','原档口',NULL,NULL,0),(9,'dish','原菜品','kept-clazz',NULL,8)",
                        new Object[]{(1L << 52) + 77});
                db.execSQL("INSERT INTO learned_samples VALUES(33,'old-sdk','kept-clazz',1)");
                db.execSQL("INSERT INTO staff_face_links VALUES(7,'old-face-sdk',555)");
                db.setVersion(5);
            }
            try (SampleStore store = new SampleStore(app, database)) {
                assertEquals(6, store.getReadableDatabase().getVersion());
                SampleRecord old = store.get(historicalId);
                assertEquals("原菜品", old.dish);
                assertEquals("原档口", old.stall);
                assertEquals("face", old.operatorSource);
                assertEquals(7, old.operatorId);
                assertEquals((1L << 52) + 77, old.operatorPersonId);
                assertEquals("old-face-sdk", old.operatorEndpoint);
                assertEquals("evidence/samples/" + historicalId + ".jpg", old.evidencePath);
                assertEquals(hash, old.evidenceSha256);
                assertEquals("", old.faceEvidencePath);
                assertEquals("", old.faceEvidenceSha256);
                assertArrayEquals("v5原菜品识别照片和摘要须完整保留", image, store.evidence(historicalId));
                expectIOException(() -> store.faceEvidence(historicalId));
                assertEquals(9, store.dishByClass("kept-clazz").id);
                assertEquals(8, store.dishByClass("kept-clazz").stallId);
                assertEquals((1L << 52) + 77, store.staff(7).personId);
                assertEquals(1, store.learnedCount("old-sdk", "kept-clazz"));
                try (Cursor link = store.getReadableDatabase().rawQuery("SELECT uid FROM staff_face_links WHERE staff_id=7 AND endpoint='old-face-sdk'", null)) {
                    assertTrue(link.moveToFirst());
                    assertEquals(555, link.getLong(0));
                }
            }
            assertEquals("升级不能改变设备配置", beforePreferences,
                    app.getSharedPreferences("sample_devices", Context.MODE_PRIVATE).getAll());
        } finally {
            app.deleteDatabase(database);
            assertTrue(!oldPhoto.exists() || oldPhoto.delete());
        }
    }

    @Test
    public void faceConfirmedSampleSavesBothOriginalImagesWhileManualStaffNeverStoresAFacePhoto() throws Exception {
        try (Fixture fixture = new Fixture()) {
            byte[] dishJpeg = jpeg(0xff234767), faceJpeg = jpeg(0xffa57454);
            SampleRecord saved = fixture.store.save(record(fixture.store), dishJpeg, faceJpeg);
            fixture.photos.add(saved.evidencePath);
            fixture.photos.add(saved.faceEvidencePath);
            assertTrue(saved.faceEvidencePath.endsWith(saved.id + "-face.jpg"));
            assertArrayEquals(dishJpeg, fixture.store.evidence(saved.id));
            assertArrayEquals("人脸凭证必须是确认身份时的完整JPEG原字节", faceJpeg, fixture.store.faceEvidence(saved.id));
            SampleRecord reloaded = fixture.store.get(saved.id);
            assertEquals(saved.faceEvidencePath, reloaded.faceEvidencePath);
            assertEquals(sha256(faceJpeg), reloaded.faceEvidenceSha256);
            SampleRecord missingFace = record(fixture.store);
            expectIOException(() -> fixture.store.save(missingFace, dishJpeg, null));
            assertFalse("缺少人脸凭证时不能留下孤立菜品图", new File(app.getFilesDir(), "evidence/samples/" + missingFace.id + ".jpg").exists());
            try (FileOutputStream stream = new FileOutputStream(new File(app.getFilesDir(), saved.faceEvidencePath))) {
                stream.write(dishJpeg);
            }
            expectIOException(() -> fixture.store.faceEvidence(saved.id));
        }
        try (SampleFaceUiFixture isolated = new SampleFaceUiFixture()) {
            byte[] dishJpeg = jpeg(0xff234767), faceJpeg = jpeg(0xffa57454);
            SampleRecord manual = record(isolated.store);
            // 手工场景沿用现有偏好备份夹具，结束后恢复用户真实开关，不跳过此业务分支。
            manual.operatorSource = "manual";
            manual.operatorId = manual.operatorPersonId = manual.operatorVerifiedAt = 0;
            manual.operatorEndpoint = "";
            SampleRecord saved = isolated.store.save(manual, dishJpeg, faceJpeg);
            try {
                assertEquals("manual不能借传入图片伪造人脸凭证", "", saved.faceEvidencePath);
                assertEquals("", saved.faceEvidenceSha256);
                assertFalse(new File(app.getFilesDir(), "evidence/samples/" + saved.id + "-face.jpg").exists());
                expectIOException(() -> isolated.store.faceEvidence(saved.id));
            } finally {
                File photo = new File(app.getFilesDir(), saved.evidencePath).getCanonicalFile();
                assertEquals(new File(app.getFilesDir(), "evidence/samples").getCanonicalFile(), photo.getParentFile());
                assertTrue(!photo.exists() || photo.delete());
            }
        }
    }

    private SampleRecord record(SampleStore store) {
        SampleRecord row = new SampleRecord();
        row.stall = "照片测试档口";
        row.meal = "午餐";
        row.chef = "照片测试厨师";
        row.dish = "照片测试菜品";
        row.operator = "照片测试留样人";
        row.grams = "124";
        row.weightSource = "电子秤";
        row.clazz = "photo-test";
        // 即便真实设备开启人员验证，也只在独立库内构造身份，不改设备开关。
        long id = store.putEntry("staff", row.operator).id;
        String endpoint = SampleStore.faceConnectionKey();
        store.updateStaffFace(id, 123, endpoint);
        SampleStaff staff = store.staff(id);
        row.operatorId = id;
        row.operatorPersonId = staff.personId;
        row.operatorEndpoint = endpoint;
        row.operatorVerifiedAt = System.currentTimeMillis();
        row.operatorSource = "face";
        return row;
    }

    private static byte[] jpeg(int color) {
        Bitmap bitmap = Bitmap.createBitmap(80, 60, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(color);
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 95, bytes));
            return bytes.toByteArray();
        } finally {
            bitmap.recycle();
        }
    }

    private static String sha256(byte[] bytes) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
        StringBuilder text = new StringBuilder();
        for (byte value : digest)
            text.append(String.format(java.util.Locale.ROOT, "%02x", value & 0xff));
        return text.toString();
    }

    private static void expectIOException(IoWork work) throws Exception {
        try {
            work.run();
            fail("无效或缺失照片必须拒绝");
        } catch (IOException expected) {
            assertNotNull(expected.getMessage());
        }
    }

    private interface IoWork {
        void run() throws Exception;
    }

    private final class Fixture implements AutoCloseable {
        final String database = "sample-evidence-" + UUID.randomUUID() + ".db";
        final SampleStore store = new SampleStore(app, database);
        final List<String> photos = new ArrayList<>();

        @Override
        public void close() {
            store.close();
            app.deleteDatabase(database);
            for (String photo : photos) {
                File file = new File(app.getFilesDir(), photo);
                assertTrue(!file.exists() || file.delete());
            }
        }
    }
}
