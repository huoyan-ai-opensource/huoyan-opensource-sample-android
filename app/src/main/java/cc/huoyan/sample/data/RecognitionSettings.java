package cc.huoyan.sample.data;

/**
 * 本机连续确认次数；与收菜一致，默认三次，可选一至十次。
 */
public final class RecognitionSettings {
    public static final int DEFAULT_CONFIRMATIONS = 3;
    public static final int MIN_CONFIRMATIONS = 1;
    public static final int MAX_CONFIRMATIONS = 10;
    private static final String FACE = "face_recognition_confirmations";
    private static final String SAMPLE = "sample_recognition_confirmations";

    private RecognitionSettings() {
    }

    public static int faceConfirmations() {
        return read(FACE);
    }

    public static int sampleConfirmations() {
        return read(SAMPLE);
    }

    public static void setFaceConfirmations(int count) {
        validate(count);
        if (faceConfirmations() == count) return;
        SPManager prefs = SPManager.getInstance();
        prefs.putInt(FACE, count);
        // 调高确认要求后，原登记中的身份不能绕过新的人脸确认门槛。
        prefs.putInt("sample_face_revision", prefs.getInt("sample_face_revision", 0) + 1);
    }

    public static void setSampleConfirmations(int count) {
        validate(count);
        SPManager.getInstance().putInt(SAMPLE, count);
    }

    private static int read(String key) {
        int count = SPManager.getInstance().getInt(key, DEFAULT_CONFIRMATIONS);
        return count >= MIN_CONFIRMATIONS && count <= MAX_CONFIRMATIONS ? count : DEFAULT_CONFIRMATIONS;
    }

    private static void validate(int count) {
        if (count < MIN_CONFIRMATIONS || count > MAX_CONFIRMATIONS)
            throw new IllegalArgumentException("识别确认次数须在 1 至 10 之间");
    }
}
