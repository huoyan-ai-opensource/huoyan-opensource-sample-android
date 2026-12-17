package cc.huoyan.sample.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import cc.huoyan.sample.domain.SampleRecord;
import cc.huoyan.sample.domain.SampleStaff;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.io.IOException;

/**
 * 本地留样记录；条码主键唯一，打印失败不撤销留样。仅后台线程访问。
 */
public final class SampleStore extends SQLiteOpenHelper {
    private final SampleEvidenceStore evidence;

    public SampleStore(Context context) {
        this(context, "samples.db");
    }

    public SampleStore(Context context, String databaseName) {
        super(context, databaseName, null, 6);
        evidence = new SampleEvidenceStore(context);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        // 仅保留旧列以兼容已有数据库；打印动作不再读写或推断持久状态。
        db.execSQL("CREATE TABLE samples (id TEXT PRIMARY KEY, stall TEXT, meal TEXT, chef TEXT, dish TEXT, operator TEXT, grams TEXT, source TEXT, clazz TEXT, created INTEGER, print_state TEXT)");
        createCatalog(db);
        addFaceSchema(db);
        addDishStallSchema(db);
        addEvidenceSchema(db);
        addFaceEvidenceSchema(db);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) createCatalog(db);
        if (oldVersion < 3) addFaceSchema(db);
        if (oldVersion < 4) addDishStallSchema(db);
        if (oldVersion < 5) addEvidenceSchema(db);
        if (oldVersion < 6) addFaceEvidenceSchema(db);
    }

    private void addFaceEvidenceSchema(SQLiteDatabase db) {
        // 仅本次实际识别的人脸整图可作为凭证，历史记录不回填人员学习头像。
        db.execSQL("ALTER TABLE samples ADD COLUMN face_evidence_path TEXT NOT NULL DEFAULT ''");
        db.execSQL("ALTER TABLE samples ADD COLUMN face_evidence_sha256 TEXT NOT NULL DEFAULT ''");
    }

    private void addEvidenceSchema(SQLiteDatabase db) {
        // 历史记录没有本次识别图，保留为空，不借用菜品学习图冒充留样凭证。
        db.execSQL("ALTER TABLE samples ADD COLUMN evidence_path TEXT NOT NULL DEFAULT ''");
        db.execSQL("ALTER TABLE samples ADD COLUMN evidence_sha256 TEXT NOT NULL DEFAULT ''");
    }

    private void addDishStallSchema(SQLiteDatabase db) {
        // 历史同名菜品可能来自多个档口，升级不猜测归属，由用户明确设置默认档口。
        db.execSQL("ALTER TABLE catalog ADD COLUMN stall_id INTEGER NOT NULL DEFAULT 0");
    }

    private void createCatalog(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE catalog (id INTEGER PRIMARY KEY AUTOINCREMENT, kind TEXT NOT NULL, name TEXT NOT NULL, clazz TEXT UNIQUE, UNIQUE(kind,name))");
        db.execSQL("CREATE TABLE learned_samples (uid INTEGER NOT NULL, endpoint TEXT NOT NULL, clazz TEXT NOT NULL, created INTEGER NOT NULL, PRIMARY KEY(endpoint,uid))");
        // 从已有留样提取资料，不修改历史单据；旧设备升级后仍能直接选择原资料。
        db.execSQL("INSERT OR IGNORE INTO catalog(kind,name) SELECT 'stall',stall FROM samples WHERE TRIM(stall)<>''");
        db.execSQL("INSERT OR IGNORE INTO catalog(kind,name) SELECT 'staff',chef FROM samples WHERE TRIM(chef)<>''");
        db.execSQL("INSERT OR IGNORE INTO catalog(kind,name) SELECT 'staff',operator FROM samples WHERE TRIM(operator)<>''");
        db.execSQL("INSERT OR IGNORE INTO catalog(kind,name) SELECT 'dish',dish FROM samples WHERE TRIM(dish)<>''");
    }

    private void addFaceSchema(SQLiteDatabase db) {
        db.execSQL("ALTER TABLE catalog ADD COLUMN active INTEGER NOT NULL DEFAULT 1");
        db.execSQL("ALTER TABLE catalog ADD COLUMN person_id INTEGER");
        db.execSQL("CREATE UNIQUE INDEX catalog_person_id ON catalog(person_id)");
        db.execSQL("CREATE TABLE staff_face_links (staff_id INTEGER NOT NULL, endpoint TEXT NOT NULL, uid INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(staff_id,endpoint))");
        db.execSQL("ALTER TABLE samples ADD COLUMN operator_id INTEGER NOT NULL DEFAULT 0");
        db.execSQL("ALTER TABLE samples ADD COLUMN operator_person_id INTEGER NOT NULL DEFAULT 0");
        db.execSQL("ALTER TABLE samples ADD COLUMN operator_verified_at INTEGER NOT NULL DEFAULT 0");
        db.execSQL("ALTER TABLE samples ADD COLUMN operator_endpoint TEXT NOT NULL DEFAULT ''");
        db.execSQL("ALTER TABLE samples ADD COLUMN operator_source TEXT NOT NULL DEFAULT 'manual'");
        // 旧人员保留原资料 ID；人脸底库使用独立随机身份，不沿用可能冲突的小整数。
        List<Long> ids = new ArrayList<>();
        try (Cursor cursor = db.rawQuery("SELECT id FROM catalog WHERE kind='staff'", null)) {
            while (cursor.moveToNext()) ids.add(cursor.getLong(0));
        }
        for (long id : ids) ensurePersonId(db, id);
    }

    private long ensurePersonId(SQLiteDatabase db, long staffId) {
        try (Cursor cursor = db.rawQuery("SELECT person_id FROM catalog WHERE id=? AND kind='staff'",
                new String[]{Long.toString(staffId)})) {
            if (!cursor.moveToFirst()) throw new IllegalArgumentException("人员资料不存在");
            if (!cursor.isNull(0) && cursor.getLong(0) > 0) return cursor.getLong(0);
        }
        long personId;
        while (true) {
            personId = SampleStaff.newPersonId();
            try (Cursor cursor = db.rawQuery("SELECT 1 FROM catalog WHERE person_id=?",
                    new String[]{Long.toString(personId)})) {
                if (!cursor.moveToFirst()) break;
            }
        }
        ContentValues value = new ContentValues();
        value.put("person_id", personId);
        if (db.update("catalog", value, "id=? AND kind='staff'", new String[]{Long.toString(staffId)}) != 1)
            throw new IllegalStateException("人员身份编号保存失败");
        return personId;
    }

    public static final class Entry {
        public long id;
        public String kind, name, clazz;
        public boolean active = true;
        public long stallId;
        public String stallName = "";
    }

    public List<Entry> catalog(String kind, String keyword) {
        List<Entry> rows = new ArrayList<>();
        try (Cursor c = entryQuery("c.kind=? AND c.name LIKE ?"
                        + ("staff".equals(kind) ? " AND c.active=1" : ""),
                new String[]{kind, "%" + (keyword == null ? "" : keyword) + "%"}, " ORDER BY c.id DESC")) {
            while (c.moveToNext()) rows.add(readEntry(c));
        }
        return rows;
    }

    public Entry entry(long id) {
        return findEntry("c.id=?", Long.toString(id));
    }

    public Entry dishByClass(String clazz) {
        return clazz == null ? null : findEntry("c.kind='dish' AND c.clazz=?", clazz);
    }

    public Entry dishByName(String name) {
        return name == null ? null : findEntry("c.kind='dish' AND c.name=?", name.trim());
    }

    private Entry findEntry(String condition, String argument) {
        try (Cursor cursor = entryQuery(condition, new String[]{argument}, "")) {
            return cursor.moveToFirst() ? readEntry(cursor) : null;
        }
    }

    private Cursor entryQuery(String condition, String[] arguments, String order) {
        return getReadableDatabase().rawQuery("SELECT c.id,c.kind,c.name,c.clazz,c.active,c.stall_id,"
                        + "COALESCE(s.name,'') FROM catalog c LEFT JOIN catalog s "
                        + "ON c.kind='dish' AND s.id=c.stall_id AND s.kind='stall' WHERE " + condition + order,
                arguments);
    }

    private Entry readEntry(Cursor cursor) {
        Entry row = new Entry();
        row.id = cursor.getLong(0);
        row.kind = cursor.getString(1);
        row.name = cursor.getString(2);
        row.clazz = cursor.getString(3);
        row.active = cursor.getInt(4) != 0;
        row.stallId = cursor.getLong(5);
        row.stallName = cursor.getString(6);
        return row;
    }

    public Entry putEntry(String kind, String name) {
        if (!java.util.Arrays.asList("dish", "staff", "stall").contains(kind))
            throw new IllegalArgumentException("资料类型无效");
        name = name.trim();
        if (name.isEmpty() || name.length() > 50)
            throw new IllegalArgumentException("名称须为1至50个字符");
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            ContentValues v = new ContentValues();
            v.put("kind", kind);
            v.put("name", name);
            db.insertWithOnConflict("catalog", null, v, SQLiteDatabase.CONFLICT_IGNORE);
            Entry row = null;
            try (Cursor cursor = db.query("catalog", null, "kind=? AND name=?",
                    new String[]{kind, name}, null, null, null)) {
                if (cursor.moveToFirst()) {
                    row = new Entry();
                    row.id = cursor.getLong(0);
                    row.kind = cursor.getString(1);
                    row.name = cursor.getString(2);
                    row.clazz = cursor.getString(3);
                    row.active = cursor.getInt(cursor.getColumnIndexOrThrow("active")) != 0;
                }
            }
            if (row == null) throw new IllegalStateException("保存资料失败");
            if ("staff".equals(kind) && !row.active)
                throw new IllegalArgumentException("该人员已停用，请在人员管理中启用");
            if ("dish".equals(kind) && row.clazz == null) {
                row.clazz = "S" + UUID.randomUUID().toString().replace("-", "");
                ContentValues code = new ContentValues();
                code.put("clazz", row.clazz);
                db.update("catalog", code, "id=?", new String[]{Long.toString(row.id)});
            }
            if ("staff".equals(kind)) ensurePersonId(db, row.id);
            row = entry(row.id);
            db.setTransactionSuccessful();
            return row;
        } finally {
            db.endTransaction();
        }
    }

    public String dishName(String clazz) {
        Entry dish = dishByClass(clazz);
        return dish == null ? null : dish.name;
    }

    /**
     * 菜品名和默认出餐档口一起保存；重复新增不覆盖既有菜品的学习编码与关联。
     */
    public Entry saveDish(long id, String name, long stallId) {
        if (id < 0) throw new IllegalArgumentException("菜品资料编号无效");
        name = name == null ? "" : name.trim();
        if (name.isEmpty() || name.length() > 50)
            throw new IllegalArgumentException("名称须为1至50个字符");
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            Entry stall = stallId == 0 ? null : entry(stallId);
            if (stallId < 0 || (stallId != 0 && (stall == null || !"stall".equals(stall.kind))))
                throw new IllegalArgumentException("请选择有效的出餐档口");
            Entry existing = id == 0 ? null : entry(id);
            if (id != 0 && (existing == null || !"dish".equals(existing.kind)))
                throw new IllegalArgumentException("菜品资料不存在");
            Entry sameName = dishByName(name);
            if (sameName != null && sameName.id != id)
                throw new IllegalArgumentException("已存在同名菜品，请编辑原菜品");
            ContentValues value = new ContentValues();
            value.put("name", name);
            value.put("stall_id", stallId);
            if (existing == null || existing.clazz == null)
                value.put("clazz", "S" + UUID.randomUUID().toString().replace("-", ""));
            if (id == 0) {
                value.put("kind", "dish");
                id = db.insertOrThrow("catalog", null, value);
            } else if (db.update("catalog", value, "id=? AND kind='dish'", new String[]{Long.toString(id)}) != 1)
                throw new IllegalStateException("菜品资料保存失败");
            Entry saved = entry(id);
            db.setTransactionSuccessful();
            return saved;
        } catch (android.database.sqlite.SQLiteConstraintException failure) {
            throw new IllegalArgumentException("已存在同名菜品，请编辑原菜品", failure);
        } finally {
            db.endTransaction();
        }
    }

    /**
     * 仅删除本机菜品资料与样本计数；历史快照及真实 SDK 底库始终由各自流程保留。
     */
    public void deleteDish(long id) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            Entry dish = entry(id);
            if (dish == null || !"dish".equals(dish.kind))
                throw new IllegalArgumentException("菜品资料不存在");
            if (dish.clazz != null)
                db.delete("learned_samples", "clazz=?", new String[]{dish.clazz});
            if (db.delete("catalog", "id=? AND kind='dish'", new String[]{Long.toString(id)}) != 1)
                throw new IllegalStateException("菜品删除失败");
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    /**
     * 删除本地档口并解除菜品的档口关联；历史留样记录快照保持不变。
     */
    public void deleteStall(long id) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            Entry stall = entry(id);
            if (stall == null || !"stall".equals(stall.kind))
                throw new IllegalArgumentException("档口资料不存在");
            ContentValues clear = new ContentValues();
            clear.putNull("stall_id");
            db.update("catalog", clear, "kind='dish' AND stall_id=?", new String[]{Long.toString(id)});
            if (db.delete("catalog", "id=? AND kind='stall'", new String[]{Long.toString(id)}) != 1)
                throw new IllegalStateException("档口删除失败");
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public void renameEntry(long id, String name) {
        name = name.trim();
        if (name.isEmpty() || name.length() > 50)
            throw new IllegalArgumentException("名称须为1至50个字符");
        ContentValues value = new ContentValues();
        value.put("name", name);
        // 只更新资料名，分类编码和历史留样快照保持稳定。
        try {
            if (getWritableDatabase().update("catalog", value, "id=?", new String[]{Long.toString(id)}) != 1)
                throw new IllegalArgumentException("资料不存在");
        } catch (android.database.sqlite.SQLiteConstraintException error) {
            throw new IllegalArgumentException("已存在同名资料");
        }
    }

    /**
     * 当前 SDK 的样本状态单独读取，不把另一台设备的录入状态当成本机可用。
     */
    public SampleStaff staff(long id) {
        return findStaff("c.id=?", Long.toString(id));
    }

    public SampleStaff staffByPersonId(long personId) {
        return findStaff("c.person_id=?", Long.toString(personId));
    }

    private SampleStaff findStaff(String condition, String argument) {
        String endpoint = faceConnectionKey();
        try (Cursor cursor = getReadableDatabase().rawQuery(
                "SELECT c.id,c.name,c.person_id,c.active,COALESCE(f.uid,0) FROM catalog c "
                        + "LEFT JOIN staff_face_links f ON f.staff_id=c.id AND f.endpoint=? "
                        + "WHERE c.kind='staff' AND " + condition,
                new String[]{endpoint, argument})) {
            return cursor.moveToFirst() ? readStaff(cursor, endpoint) : null;
        }
    }

    public List<SampleStaff> staffList(String keyword, boolean includeInactive) {
        String endpoint = faceConnectionKey();
        List<SampleStaff> result = new ArrayList<>();
        try (Cursor cursor = getReadableDatabase().rawQuery(
                "SELECT c.id,c.name,c.person_id,c.active,COALESCE(f.uid,0) FROM catalog c "
                        + "LEFT JOIN staff_face_links f ON f.staff_id=c.id AND f.endpoint=? "
                        + "WHERE c.kind='staff' AND c.name LIKE ?" + (includeInactive ? "" : " AND c.active=1")
                        + " ORDER BY c.active DESC,c.id DESC",
                new String[]{endpoint, "%" + (keyword == null ? "" : keyword) + "%"})) {
            while (cursor.moveToNext()) result.add(readStaff(cursor, endpoint));
        }
        return result;
    }

    private SampleStaff readStaff(Cursor cursor, String endpoint) {
        SampleStaff staff = new SampleStaff();
        staff.id = cursor.getLong(0);
        staff.name = cursor.getString(1);
        staff.personId = cursor.getLong(2);
        staff.active = cursor.getInt(3) != 0;
        staff.faceUid = cursor.getLong(4);
        staff.faceEndpoint = endpoint;
        return staff;
    }

    public void setStaffActive(long staffId, boolean active) {
        ContentValues value = new ContentValues();
        value.put("active", active ? 1 : 0);
        if (getWritableDatabase().update("catalog", value, "id=? AND kind='staff'",
                new String[]{Long.toString(staffId)}) != 1)
            throw new IllegalArgumentException("人员资料不存在");
    }

    /**
     * 姓名和在职状态一起提交，失败不能留下半份人员资料。
     */
    public void updateStaff(long staffId, String name, boolean active) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            if (staff(staffId) == null) throw new IllegalArgumentException("人员资料不存在");
            renameEntry(staffId, name);
            setStaffActive(staffId, active);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public void updateStaffFace(long staffId, long uid, String endpoint) {
        if (uid < 0 || endpoint == null || endpoint.trim().isEmpty())
            throw new IllegalArgumentException("人脸样本状态无效");
        if (staff(staffId) == null) throw new IllegalArgumentException("人员资料不存在");
        ContentValues value = new ContentValues();
        value.put("staff_id", staffId);
        value.put("endpoint", endpoint);
        value.put("uid", uid);
        getWritableDatabase().insertWithOnConflict("staff_face_links", null, value, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public static String faceConnectionKey() {
        return cc.huoyan.sample.SampleApplication.getInstance().sdk.connectionKey();
    }

    public void rememberLearned(String endpoint, String clazz, long uid) {
        if (uid <= 0) throw new IllegalArgumentException("未检测到菜品，请调整摆放后重拍");
        ContentValues v = new ContentValues();
        v.put("uid", uid);
        v.put("endpoint", endpoint);
        v.put("clazz", clazz);
        v.put("created", System.currentTimeMillis());
        getWritableDatabase().insertOrThrow("learned_samples", null, v);
    }

    public int learnedCount(String endpoint, String clazz) {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM learned_samples WHERE endpoint=? AND clazz=?", new String[]{endpoint, clazz})) {
            c.moveToFirst();
            return c.getInt(0);
        }
    }

    /**
     * 单张样本从 SDK 遗忘成功后，同步清理本地计数表记录。
     */
    public void forgetLearned(String endpoint, long uid) {
        if (endpoint == null || uid <= 0) return;
        getWritableDatabase().delete("learned_samples", "endpoint=? AND uid=?",
                new String[]{endpoint, Long.toString(uid)});
    }

    /**
     * 整类样本从 SDK 遗忘成功后，同步清空本地计数表记录。
     */
    public void forgetLearnedClazz(String endpoint, String clazz) {
        if (endpoint == null || clazz == null || clazz.isEmpty()) return;
        getWritableDatabase().delete("learned_samples", "endpoint=? AND clazz=?",
                new String[]{endpoint, clazz});
    }

    /**
     * 用 SDK 返回的真实样本 UID 列表校准本地计数表，避免删除后列表数量与详情不一致。
     */
    public void replaceLearnedSamples(String endpoint, String clazz, List<Long> uids) {
        if (endpoint == null || clazz == null || clazz.isEmpty()) return;
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete("learned_samples", "endpoint=? AND clazz=?", new String[]{endpoint, clazz});
            long now = System.currentTimeMillis();
            if (uids != null) {
                for (Long uid : uids) {
                    if (uid == null || uid <= 0) continue;
                    ContentValues v = new ContentValues();
                    v.put("uid", uid);
                    v.put("endpoint", endpoint);
                    v.put("clazz", clazz);
                    v.put("created", now);
                    db.insertWithOnConflict("learned_samples", null, v, SQLiteDatabase.CONFLICT_REPLACE);
                }
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public String overview() {
        java.util.Calendar today = java.util.Calendar.getInstance();
        today.set(java.util.Calendar.HOUR_OF_DAY, 0);
        today.set(java.util.Calendar.MINUTE, 0);
        today.set(java.util.Calendar.SECOND, 0);
        today.set(java.util.Calendar.MILLISECOND, 0);
        try (Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM samples WHERE created>=?", new String[]{Long.toString(today.getTimeInMillis())})) {
            c.moveToFirst();
            return cc.huoyan.sample.common.AppText.text(cc.huoyan.sample.R.string.sample_core_today_count, c.getInt(0));
        }
    }

    public SampleRecord save(SampleRecord row) {
        try {
            return save(row, null, null, false, false);
        } catch (IOException unexpected) {
            throw new IllegalStateException("留样记录保存失败", unexpected);
        }
    }

    /**
     * 新留样必须绑定本轮识别原图，称重来源由提交页固定为真实电子秤。
     */
    public SampleRecord save(SampleRecord row, byte[] recognitionJpeg) throws IOException {
        if (!"电子秤".equals(row.weightSource))
            throw new IllegalArgumentException("新留样必须使用电子秤重量");
        return save(row, recognitionJpeg, null, true, false);
    }

    /**
     * 人脸确认的新增留样同时保存本次身份识别整图，不借用人员底库头像。
     */
    public SampleRecord save(SampleRecord row, byte[] recognitionJpeg, byte[] faceJpeg) throws IOException {
        if (!"电子秤".equals(row.weightSource))
            throw new IllegalArgumentException("新留样必须使用电子秤重量");
        return save(row, recognitionJpeg, faceJpeg, true, true);
    }

    private SampleRecord save(SampleRecord row, byte[] recognitionJpeg, byte[] faceJpeg,
                              boolean requireEvidence, boolean requireFaceEvidence) throws IOException {
        row.validate();
        // 人脸识别和手动选择两种留样人方式均支持；仅当本次通过人脸核验确认时校验人脸身份与凭证。
        if ("face".equals(row.operatorSource)) {
            SampleStaff operator = staff(row.operatorId);
            if (operator == null || !operator.active || operator.personId != row.operatorPersonId
                    || operator.faceUid <= 0 || !faceConnectionKey().equals(row.operatorEndpoint)
                    || !"face".equals(row.operatorSource) || row.operatorVerifiedAt <= 0
                    || row.operatorVerifiedAt > System.currentTimeMillis() + 60000L)
                throw new IllegalStateException("请重新识别有效的留样人员");
            row.operator = operator.name;
        }
        row.createdAt = System.currentTimeMillis();
        // 18位数字适合 CODE128-C；唯一键冲突时返回失败，禁止覆盖旧记录。
        row.id = Long.toString(row.createdAt) + String.format(java.util.Locale.ROOT, "%05d",
                (UUID.randomUUID().getLeastSignificantBits() & Long.MAX_VALUE) % 100000);
        SampleEvidenceStore.Saved photo = null, facePhoto = null;
        try {
            if (requireEvidence) photo = evidence.write(row.id, recognitionJpeg);
            if (requireFaceEvidence && "face".equals(row.operatorSource))
                facePhoto = evidence.writeFace(row.id, faceJpeg);
        } catch (IOException failure) {
            evidence.discard(photo);
            evidence.discard(facePhoto);
            throw failure;
        }
        // 旧入口仅用于历史兼容，不接受借用另一次留样的照片路径。
        row.evidencePath = photo == null ? "" : photo.path;
        row.evidenceSha256 = photo == null ? "" : photo.sha256;
        row.faceEvidencePath = facePhoto == null ? "" : facePhoto.path;
        row.faceEvidenceSha256 = facePhoto == null ? "" : facePhoto.sha256;
        ContentValues v = new ContentValues();
        v.put("id", row.id);
        v.put("stall", row.stall);
        v.put("meal", row.meal);
        v.put("chef", row.chef);
        v.put("dish", row.dish);
        v.put("operator", row.operator);
        v.put("grams", row.grams);
        v.put("source", row.weightSource);
        v.put("clazz", row.clazz);
        v.put("created", row.createdAt);
        v.put("operator_id", row.operatorId);
        v.put("operator_person_id", row.operatorPersonId);
        v.put("operator_verified_at", row.operatorVerifiedAt);
        v.put("operator_endpoint", row.operatorEndpoint == null ? "" : row.operatorEndpoint);
        v.put("operator_source", row.operatorSource == null ? "manual" : row.operatorSource);
        v.put("evidence_path", row.evidencePath);
        v.put("evidence_sha256", row.evidenceSha256);
        v.put("face_evidence_path", row.faceEvidencePath);
        v.put("face_evidence_sha256", row.faceEvidenceSha256);
        try {
            getWritableDatabase().insertOrThrow("samples", null, v);
        } catch (RuntimeException failure) {
            evidence.discard(photo);
            evidence.discard(facePhoto);
            row.evidencePath = row.evidenceSha256 = "";
            row.faceEvidencePath = row.faceEvidenceSha256 = "";
            throw failure;
        }
        return row;
    }

    public byte[] evidence(String recordId) throws IOException {
        SampleRecord row = get(recordId);
        if (row.evidencePath == null || row.evidencePath.isEmpty())
            throw new IOException("这条历史留样没有保存识别照片");
        return evidence.read(row.evidencePath, row.evidenceSha256);
    }

    public byte[] faceEvidence(String recordId) throws IOException {
        SampleRecord row = get(recordId);
        if (row.faceEvidencePath == null || row.faceEvidencePath.isEmpty())
            throw new IOException("本次留样没有人脸识别图片");
        return evidence.read(row.faceEvidencePath, row.faceEvidenceSha256);
    }

    public SampleRecord get(String id) {
        try (Cursor c = getReadableDatabase().query("samples", null, "id=?", new String[]{id}, null, null, null)) {
            if (!c.moveToFirst()) throw new IllegalArgumentException("留样记录不存在");
            return read(c);
        }
    }

    public List<SampleRecord> list(String keyword) {
        return list(keyword, 0, 0);
    }

    public List<SampleRecord> list(String keyword, long start, long end) {
        List<SampleRecord> result = new ArrayList<>();
        String q = "%" + keyword + "%";
        String where = "(dish LIKE ? OR id LIKE ? OR operator LIKE ? OR stall LIKE ?)";
        List<String> args = new ArrayList<>(java.util.Arrays.asList(q, q, q, q));
        if (start > 0) {
            where += " AND created>=? AND created<?";
            args.add(Long.toString(start));
            args.add(Long.toString(end));
        }
        try (Cursor c = getReadableDatabase().query("samples", null,
                where, args.toArray(new String[0]), null, null, "created DESC", "500")) {
            while (c.moveToNext()) result.add(read(c));
        }
        return result;
    }

    private SampleRecord read(Cursor c) {
        SampleRecord r = new SampleRecord();
        r.id = c.getString(0);
        r.stall = c.getString(1);
        r.meal = c.getString(2);
        r.chef = c.getString(3);
        r.dish = c.getString(4);
        r.operator = c.getString(5);
        r.grams = c.getString(6);
        r.weightSource = c.getString(7);
        r.clazz = c.getString(8);
        r.createdAt = c.getLong(9);
        r.operatorId = c.getLong(c.getColumnIndexOrThrow("operator_id"));
        r.operatorPersonId = c.getLong(c.getColumnIndexOrThrow("operator_person_id"));
        r.operatorVerifiedAt = c.getLong(c.getColumnIndexOrThrow("operator_verified_at"));
        r.operatorEndpoint = c.getString(c.getColumnIndexOrThrow("operator_endpoint"));
        r.operatorSource = c.getString(c.getColumnIndexOrThrow("operator_source"));
        r.evidencePath = c.getString(c.getColumnIndexOrThrow("evidence_path"));
        r.evidenceSha256 = c.getString(c.getColumnIndexOrThrow("evidence_sha256"));
        r.faceEvidencePath = c.getString(c.getColumnIndexOrThrow("face_evidence_path"));
        r.faceEvidenceSha256 = c.getString(c.getColumnIndexOrThrow("face_evidence_sha256"));
        return r;
    }
}

