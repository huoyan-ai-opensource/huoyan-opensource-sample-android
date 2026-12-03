package cc.huoyan.sample.data;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import java.util.UUID;

/**
 * 留样识别照片只保存在应用私有目录；先完整落盘再关联记录，不覆盖任何既有照片。
 */
public final class SampleEvidenceStore {
    private static final String DIRECTORY = "evidence/samples";
    private static final int MAX_BYTES = 16 * 1024 * 1024;
    private static final Object FILE_LOCK = new Object();
    private final File files;

    public SampleEvidenceStore(Context context) {
        files = context.getApplicationContext().getFilesDir();
    }

    public static final class Saved {
        public final String path, sha256;

        private Saved(String path, String sha256) {
            this.path = path;
            this.sha256 = sha256;
        }
    }

    /**
     * 调用者传入的 JPEG 就是本轮识别帧，不重新拍照或重新编码。
     */
    Saved write(String recordId, byte[] jpeg) throws IOException {
        return write(recordId, jpeg, false);
    }

    Saved writeFace(String recordId, byte[] jpeg) throws IOException {
        return write(recordId, jpeg, true);
    }

    private Saved write(String recordId, byte[] jpeg, boolean face) throws IOException {
        if (recordId == null || !recordId.matches("[0-9]{18}"))
            throw new IOException("留样照片编号无效");
        // 文件和摘要共用同一份独立字节，不受调用者后续释放或复用缓冲区影响。
        if (jpeg != null) jpeg = jpeg.clone();
        validateJpeg(jpeg);
        String path = DIRECTORY + "/" + recordId + (face ? "-face.jpg" : ".jpg");
        File target = resolve(path);
        File directory = target.getParentFile();
        synchronized (FILE_LOCK) {
            if (!directory.isDirectory() && !directory.mkdirs())
                throw new IOException("留样照片目录创建失败");
            if (target.exists()) throw new IOException("留样照片已存在，不能覆盖");
            File temporary = new File(directory, recordId + "-" + UUID.randomUUID() + ".tmp");
            try {
                try (FileOutputStream stream = new FileOutputStream(temporary)) {
                    stream.write(jpeg);
                    stream.flush();
                    stream.getFD().sync();
                }
                if (!temporary.renameTo(target)) throw new IOException("留样照片保存失败");
                return new Saved(path, hash(jpeg));
            } finally {
                if (temporary.exists()) temporary.delete();
            }
        }
    }

    byte[] read(String path, String sha256) throws IOException {
        if (sha256 == null || !sha256.matches("[a-f0-9]{64}"))
            throw new IOException("留样照片校验信息缺失");
        File target = resolve(path);
        if (!target.isFile()) throw new IOException("留样照片不存在或已丢失");
        if (target.length() <= 0 || target.length() > MAX_BYTES)
            throw new IOException("留样照片文件大小无效");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (FileInputStream stream = new FileInputStream(target)) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = stream.read(buffer)) != -1) {
                if (bytes.size() + count > MAX_BYTES) throw new IOException("留样照片文件过大");
                bytes.write(buffer, 0, count);
            }
        }
        byte[] image = bytes.toByteArray();
        if (!sha256.equals(hash(image))) throw new IOException("留样照片校验失败，文件已变化");
        validateJpeg(image);
        return image;
    }

    /**
     * 只清理尚未插入记录的本次新文件，不能由任意外部路径删除应用文件。
     */
    void discard(Saved saved) {
        if (saved == null) return;
        synchronized (FILE_LOCK) {
            try {
                File target = resolve(saved.path);
                if (target.isFile()) target.delete();
            } catch (IOException ignored) {
                // 路径不符合本仓储约定时不尝试删除其他文件。
            }
        }
    }

    private File resolve(String path) throws IOException {
        if (path == null || !path.matches("evidence/samples/[0-9]{18}(-face)?\\.jpg"))
            throw new IOException("留样照片路径无效");
        File directory = new File(files, DIRECTORY).getCanonicalFile();
        File target = new File(files, path).getCanonicalFile();
        if (!directory.equals(target.getParentFile())
                || !directory.getPath().startsWith(files.getCanonicalPath() + File.separator))
            throw new IOException("留样照片路径超出私有目录");
        return target;
    }

    private static void validateJpeg(byte[] jpeg) throws IOException {
        if (jpeg == null || jpeg.length == 0 || jpeg.length > MAX_BYTES)
            throw new IOException("本次留样识别照片无效，请重新识别");
        BitmapFactory.Options size = new BitmapFactory.Options();
        size.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, size);
        if (!"image/jpeg".equals(size.outMimeType) || size.outWidth <= 0 || size.outHeight <= 0
                || size.outWidth > 8192 || size.outHeight > 8192)
            throw new IOException("本次留样识别照片无法解码，请重新识别");
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = 1;
        while (size.outWidth / options.inSampleSize > 1024 || size.outHeight / options.inSampleSize > 1024)
            options.inSampleSize *= 2;
        Bitmap decoded = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, options);
        if (decoded == null) throw new IOException("本次留样识别照片无法解码，请重新识别");
        decoded.recycle();
    }

    private static String hash(byte[] bytes) throws IOException {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder result = new StringBuilder(64);
            for (byte value : hash) result.append(String.format(Locale.ROOT, "%02x", value & 0xff));
            return result.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IOException("留样照片校验不可用", impossible);
        }
    }
}
