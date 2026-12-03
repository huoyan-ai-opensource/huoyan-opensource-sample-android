package cc.huoyan.sample.domain;

import java.security.SecureRandom;

/**
 * 留样人员资料与当前 SDK 的人脸样本状态，姓名修改不改变身份编号。
 */
public final class SampleStaff {
    private static final long PERSON_ID_BASE = 1L << 52;
    private static final SecureRandom RANDOM = new SecureRandom();

    public long id;
    public long personId;
    public String name = "";
    public boolean active = true;
    public long faceUid;
    public String faceEndpoint = "";

    public boolean enrolled() {
        return faceUid > 0;
    }

    /**
     * 随机正整数在 JSON 精确范围内，避免与其他 App 的顺序人员主键碰撞。
     */
    public static long newPersonId() {
        return PERSON_ID_BASE | (RANDOM.nextLong() & (PERSON_ID_BASE - 1));
    }
}
