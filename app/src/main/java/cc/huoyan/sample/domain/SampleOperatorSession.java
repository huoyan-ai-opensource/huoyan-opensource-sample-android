package cc.huoyan.sample.domain;

/**
 * 一批连续留样只确认一次人员；长时间离开、换设备或重新进入后重新识别。
 */
public final class SampleOperatorSession {
    public static final long AWAY_TIMEOUT_MS = 30 * 60 * 1000L;

    public final long staffId, personId, verifiedAt;
    public final String name, connectionKey;
    /**
     * 本次确认帧的私有一次性凭证，只传小令牌，不通过页面参数传图片字节。
     */
    public final String proofToken, proofSha256, proofOwner;
    private long lastActive;

    public SampleOperatorSession(long staffId, long personId, String name, long verifiedAt,
                                 String connectionKey, long lastActive) {
        this(staffId, personId, name, verifiedAt, connectionKey, lastActive, "", "", "");
    }

    public SampleOperatorSession(long staffId, long personId, String name, long verifiedAt,
                                 String connectionKey, long lastActive,
                                 String proofToken, String proofSha256, String proofOwner) {
        if (staffId <= 0 || personId <= 0 || name == null || name.trim().isEmpty()
                || verifiedAt <= 0 || connectionKey == null || connectionKey.isEmpty() || lastActive < 0)
            throw new IllegalArgumentException("留样人脸身份不完整");
        this.staffId = staffId;
        this.personId = personId;
        this.name = name;
        this.verifiedAt = verifiedAt;
        this.connectionKey = connectionKey;
        this.lastActive = lastActive;
        this.proofToken = proofToken == null ? "" : proofToken;
        this.proofSha256 = proofSha256 == null ? "" : proofSha256;
        this.proofOwner = proofOwner == null ? "" : proofOwner;
    }

    public boolean valid(long now, String endpoint) {
        return connectionKey.equals(endpoint) && now >= lastActive && now - lastActive <= AWAY_TIMEOUT_MS;
    }

    /**
     * 前台操作延续本批身份；超时后不能用一次触摸重新激活旧身份。
     */
    public boolean touch(long now, String endpoint) {
        if (!valid(now, endpoint)) return false;
        lastActive = now;
        return true;
    }

    public long lastActive() {
        return lastActive;
    }

    public boolean hasProof() {
        return proofToken.matches("[a-f0-9]{32}") && proofSha256.matches("[a-f0-9]{64}")
                && proofOwner.matches("[a-f0-9]{32}");
    }
}
