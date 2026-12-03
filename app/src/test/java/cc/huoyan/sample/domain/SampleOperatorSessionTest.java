package cc.huoyan.sample.domain;

import org.junit.Test;

import static org.junit.Assert.*;

/**
 * 连续留样复用身份，离开超时和换设备均不能延续旧身份。
 */
public final class SampleOperatorSessionTest {
    @Test
    public void foregroundActivityExtendsTheBatchButExpiredIdentityCannotBeRevived() {
        SampleOperatorSession session = new SampleOperatorSession(1, 100, "留样员", 1000, "sdk-a", 10);
        assertTrue(session.touch(SampleOperatorSession.AWAY_TIMEOUT_MS, "sdk-a"));
        assertTrue(session.valid(SampleOperatorSession.AWAY_TIMEOUT_MS + 100, "sdk-a"));
        long later = 2 * SampleOperatorSession.AWAY_TIMEOUT_MS + 1;
        assertFalse(session.touch(later, "sdk-a"));
        assertFalse(session.valid(later + 1, "sdk-a"));
    }

    @Test
    public void changingSdkOrResettingElapsedClockRequiresIdentification() {
        SampleOperatorSession session = new SampleOperatorSession(1, 100, "留样员", 1000, "sdk-a", 500);
        assertFalse(session.valid(501, "sdk-b"));
        assertFalse(session.touch(501, "sdk-b"));
        assertFalse(session.valid(10, "sdk-a"));
        assertTrue(session.valid(600, "sdk-a"));
    }
}
