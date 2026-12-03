package cc.huoyan.sample.domain;

import org.junit.Test;

import static org.junit.Assert.*;

/**
 * 沿用收菜的身份确认约束，重复帧、换人和采集中断不得凑成三帧。
 */
public final class ConsecutiveFaceMatchTest {
    @Test
    public void repeatedOrOutOfOrderFramesCannotConfirmAnotherPerson() {
        ConsecutiveFaceMatch match = new ConsecutiveFaceMatch();
        assertFalse(match.accept(10, 100));
        assertFalse(match.accept(10, 100));
        assertFalse(match.accept(20, 99));
        assertFalse(match.accept(10, 200));
        assertTrue(match.accept(10, 300));
        assertEquals(3, match.count());
    }

    @Test
    public void switchingPeopleStartsANewConfirmation() {
        ConsecutiveFaceMatch match = new ConsecutiveFaceMatch();
        assertFalse(match.accept(10, 100));
        assertFalse(match.accept(10, 200));
        assertFalse(match.accept(20, 300));
        assertFalse(match.accept(20, 400));
        assertTrue(match.accept(20, 500));
        assertFalse(match.accept(10, 600));
    }

    @Test
    public void normalSlowInferenceStillConfirmsThreeDistinctFrames() {
        ConsecutiveFaceMatch match = new ConsecutiveFaceMatch();
        assertFalse(match.accept(10, 0));
        assertFalse(match.accept(10, 1500));
        assertTrue(match.accept(10, 3000));
    }

    @Test
    public void invalidFacesAndLifecycleInterruptionsRequireThreeNewFrames() {
        for (int reason = 0; reason < 3; reason++) {
            ConsecutiveFaceMatch match = new ConsecutiveFaceMatch();
            assertFalse(match.accept(10, 100));
            assertFalse(match.accept(10, 200));
            if (reason == 0) match.reset();
            else assertFalse(match.accept(reason == 1 ? 0 : 10, reason == 1 ? 300 : -1));
            assertFalse(match.accept(10, 1500));
            assertFalse(match.accept(10, 3000));
            assertTrue(match.accept(10, 4500));
        }
    }
}
