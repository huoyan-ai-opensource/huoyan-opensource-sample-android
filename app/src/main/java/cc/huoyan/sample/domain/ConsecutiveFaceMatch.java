package cc.huoyan.sample.domain;

/**
 * 同一采集会话内的连续有效人脸结果；重复帧和正常推理延迟不能增加或打断确认。
 */
public final class ConsecutiveFaceMatch {
    private final int requiredMatches;
    private long candidateId;
    private long lastCapturedAt = -1;
    private int matches;

    public ConsecutiveFaceMatch() {
        this(3);
    }

    public ConsecutiveFaceMatch(int requiredMatches) {
        if (requiredMatches < 1) throw new IllegalArgumentException("人脸确认次数必须为正数");
        this.requiredMatches = requiredMatches;
    }

    public boolean accept(long staffId, long capturedAt) {
        if (staffId <= 0 || capturedAt < 0) {
            reset();
            return false;
        }
        if (lastCapturedAt >= 0 && capturedAt <= lastCapturedAt) return false;
        if (staffId != candidateId) {
            candidateId = staffId;
            matches = 0;
        }
        lastCapturedAt = capturedAt;
        if (matches < requiredMatches) matches++;
        return matches >= requiredMatches;
    }

    public int count() {
        return matches;
    }

    public int requiredMatches() {
        return requiredMatches;
    }

    public void reset() {
        candidateId = 0;
        lastCapturedAt = -1;
        matches = 0;
    }
}
