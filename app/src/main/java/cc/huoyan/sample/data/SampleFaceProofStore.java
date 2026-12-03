package cc.huoyan.sample.data;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Looper;
import android.util.AtomicFile;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import java.util.UUID;

import cc.huoyan.sample.domain.SampleOperatorSession;

/**
 * 本人确认帧的短期私有凭证；令牌只可归属于一次登记，图片从不进入 Intent 或 Bundle。
 */
public final class SampleFaceProofStore {
    private static final Object LOCK = new Object();
    private static final int MAX_BYTES = 16 * 1024 * 1024;
    private static final long MAX_AGE = 24 * 60 * 60 * 1000L;
    private final File directory;

    public SampleFaceProofStore(Context context) {
        directory = new File(context.getApplicationContext().getFilesDir(), "pending-face-proofs");
    }

    public static final class Proof {
        public final String token, sha256;

        private Proof(String token, String sha256) {
            this.token = token;
            this.sha256 = sha256;
        }
    }

    /**
     * 输入必须是待本人确认的最终匹配帧，不能重新读取实时相机。
     */
    public Proof create(long staffId, long personId, String connection, long verifiedAt, byte[] jpeg) throws IOException {
        background();
        if (staffId <= 0 || personId <= 0 || connection == null || connection.isEmpty() || verifiedAt <= 0)
            throw new IOException("人脸身份凭证不完整");
        byte[] image = jpeg == null ? null : jpeg.clone();
        validateJpeg(image);
        String token = UUID.randomUUID().toString().replace("-", "");
        String sha256 = hash(image);
        synchronized (LOCK) {
            if (!directory.isDirectory() && !directory.mkdirs())
                throw new IOException("人脸凭证目录创建失败");
            prune();
            File photo = file(token, ".jpg"), metadata = file(token, ".json");
            try {
                try (FileOutputStream stream = new FileOutputStream(photo)) {
                    stream.write(image);
                    stream.flush();
                    stream.getFD().sync();
                }
                JSONObject value = new JSONObject().put("staff", staffId).put("person", personId)
                        .put("connection", connection).put("verified", verifiedAt).put("sha256", sha256)
                        .put("created", System.currentTimeMillis()).put("owner", "");
                writeMetadata(metadata, value);
                return new Proof(token, sha256);
            } catch (Exception failure) {
                photo.delete();
                new AtomicFile(metadata).delete();
                throw asIo(failure);
            }
        }
    }

    /**
     * 首次接收回执时认领；相同页面重建沿用 owner，其他登记不能复用这张脸。
     */
    public void claim(String token, String sha256, long staffId, long personId,
                      String connection, long verifiedAt, String owner) throws IOException {
        background();
        validateOwner(owner);
        synchronized (LOCK) {
            JSONObject value = verify(token, sha256, staffId, personId, connection, verifiedAt);
            String existing = value.optString("owner");
            if (!existing.isEmpty() && !owner.equals(existing))
                throw new IOException("人脸凭证已被其他登记使用");
            readImage(token, sha256);
            try {
                value.put("owner", owner);
                writeMetadata(file(token, ".json"), value);
            } catch (Exception failure) {
                throw asIo(failure);
            }
        }
    }

    /**
     * 保存前再次校验身份、设备、归属及原图摘要，文件缺失不能借用另一张照片。
     */
    public byte[] read(SampleOperatorSession session) throws IOException {
        background();
        if (session == null || !session.hasProof())
            throw new IOException("本次留样尚未保存人脸识别图片，请重新识别");
        synchronized (LOCK) {
            JSONObject value = verify(session.proofToken, session.proofSha256, session.staffId,
                    session.personId, session.connectionKey, session.verifiedAt);
            if (!session.proofOwner.equals(value.optString("owner")))
                throw new IOException("人脸凭证不属于本次登记");
            return readImage(session.proofToken, session.proofSha256);
        }
    }

    /**
     * 清理仅限当前登记已认领的令牌；不能删除其他登记或正式记录的照片。
     */
    public void discard(SampleOperatorSession session) {
        if (session != null) discard(session.proofToken, session.proofOwner, false);
    }

    /**
     * 取消或无效 ActivityResult 只能清理尚未认领的令牌。
     */
    public void discardUnclaimed(String token) {
        discard(token, "", true);
    }

    public void discard(String token, String owner) {
        discard(token, owner, false);
    }

    private void discard(String token, String owner, boolean unclaimed) {
        background();
        synchronized (LOCK) {
            try {
                JSONObject value = readMetadata(token);
                String existing = value.optString("owner");
                if (unclaimed ? !existing.isEmpty() : !existing.equals(owner)) return;
                file(token, ".jpg").delete();
                new AtomicFile(file(token, ".json")).delete();
            } catch (IOException ignored) {
                // 失效或缺失令牌无需清理；路径校验失败时不碰其他私有文件。
            }
        }
    }

    private JSONObject verify(String token, String sha256, long staffId, long personId,
                              String connection, long verifiedAt) throws IOException {
        JSONObject value = readMetadata(token);
        long age = System.currentTimeMillis() - value.optLong("created");
        if (sha256 == null || !sha256.matches("[a-f0-9]{64}") || !sha256.equals(value.optString("sha256"))
                || staffId != value.optLong("staff") || personId != value.optLong("person")
                || connection == null || !connection.equals(value.optString("connection"))
                || verifiedAt != value.optLong("verified") || age < -60000 || age > MAX_AGE)
            throw new IOException("人脸凭证与本次识别身份不一致，请重新识别");
        return value;
    }

    private JSONObject readMetadata(String token) throws IOException {
        File metadata = file(token, ".json");
        if (!metadata.isFile()) throw new IOException("人脸识别凭证不存在，请重新识别");
        try {
            byte[] data = new AtomicFile(metadata).readFully();
            if (data.length > 8192) throw new IOException("人脸凭证信息无效");
            return new JSONObject(new String(data, java.nio.charset.StandardCharsets.UTF_8));
        } catch (Exception failure) {
            throw asIo(failure);
        }
    }

    private byte[] readImage(String token, String sha256) throws IOException {
        File photo = file(token, ".jpg");
        if (!photo.isFile() || photo.length() <= 0 || photo.length() > MAX_BYTES)
            throw new IOException("本次人脸识别图片已丢失，请重新识别");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (FileInputStream stream = new FileInputStream(photo)) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = stream.read(buffer)) != -1) {
                if (bytes.size() + count > MAX_BYTES) throw new IOException("人脸识别图片过大");
                bytes.write(buffer, 0, count);
            }
        }
        byte[] image = bytes.toByteArray();
        if (!sha256.equals(hash(image))) throw new IOException("人脸识别图片校验失败，请重新识别");
        validateJpeg(image);
        return image;
    }

    private File file(String token, String suffix) throws IOException {
        if (token == null || !token.matches("[a-f0-9]{32}"))
            throw new IOException("人脸凭证令牌无效");
        File root = directory.getCanonicalFile(), target = new File(root, token + suffix).getCanonicalFile();
        if (!root.equals(target.getParentFile())) throw new IOException("人脸凭证路径无效");
        return target;
    }

    private void prune() {
        File[] files = directory.listFiles();
        if (files == null) return;
        long now = System.currentTimeMillis();
        for (File file : files)
            if (file.getName().matches("[a-f0-9]{32}\\.(jpg|json)(\\.bak|\\.new)?")
                    && now - file.lastModified() > MAX_AGE) file.delete();
    }

    private static void writeMetadata(File file, JSONObject value) throws IOException {
        AtomicFile atomic = new AtomicFile(file);
        FileOutputStream stream = null;
        try {
            stream = atomic.startWrite();
            stream.write(value.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            atomic.finishWrite(stream);
        } catch (IOException failure) {
            if (stream != null) atomic.failWrite(stream);
            throw failure;
        }
    }

    private static void validateJpeg(byte[] image) throws IOException {
        if (image == null || image.length == 0 || image.length > MAX_BYTES)
            throw new IOException("人脸识别图片无效");
        BitmapFactory.Options size = new BitmapFactory.Options();
        size.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(image, 0, image.length, size);
        if (!"image/jpeg".equals(size.outMimeType) || size.outWidth <= 0 || size.outHeight <= 0
                || size.outWidth > 8192 || size.outHeight > 8192)
            throw new IOException("人脸识别图片无法解码");
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = 1;
        while (size.outWidth / options.inSampleSize > 1024 || size.outHeight / options.inSampleSize > 1024)
            options.inSampleSize *= 2;
        Bitmap decoded = BitmapFactory.decodeByteArray(image, 0, image.length, options);
        if (decoded == null) throw new IOException("人脸识别图片无法解码");
        decoded.recycle();
    }

    private static String hash(byte[] bytes) throws IOException {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder result = new StringBuilder(64);
            for (byte value : digest)
                result.append(String.format(Locale.ROOT, "%02x", value & 0xff));
            return result.toString();
        } catch (NoSuchAlgorithmException failure) {
            throw new IOException("人脸识别图片校验不可用", failure);
        }
    }

    private static void validateOwner(String owner) throws IOException {
        if (owner == null || !owner.matches("[a-f0-9]{32}"))
            throw new IOException("本次留样凭证归属无效");
    }

    private static IOException asIo(Exception failure) {
        return failure instanceof IOException ? (IOException) failure : new IOException("人脸识别凭证处理失败", failure);
    }

    private static void background() {
        if (Looper.myLooper() == Looper.getMainLooper())
            throw new IllegalStateException("人脸凭证读写必须在后台执行");
    }
}
