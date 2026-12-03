package cc.huoyan.sample.domain;

import org.junit.Test;

import java.math.BigDecimal;

import static org.junit.Assert.*;

public final class SampleRecognitionCycleTest {
    private final SampleRecognitionCycle cycle = new SampleRecognitionCycle();

    @Test
    public void stableWindowAndThreeIndependentFramesLockOnlyForHumanConfirmation() {
        weight("0.124", true, 1000);
        assertNull(cycle.begin(1599, 1599));
        assertFalse(accept("dish-a", 1600));
        SampleRecognitionCycle.Ticket duplicate = cycle.begin(1600, 1600);
        assertNull(duplicate);
        assertEquals(1, cycle.count());
        assertFalse(accept("dish-a", 1700));
        assertTrue(accept("dish-a", 1800));
        assertTrue(cycle.isLocked());
        assertTrue(cycle.canConfirm(1800));
        assertEquals(new BigDecimal("0.124"), cycle.lockedWeight());
        assertNull(cycle.begin(1900, 1900));
    }

    @Test
    public void changedCodeEmptyOrFailedResultRestartsConsecutiveMatches() {
        weight("0.124", true, 1000);
        assertFalse(accept("dish-a", 1600));
        assertFalse(accept("dish-b", 1700));
        assertEquals(1, cycle.count());
        assertFalse(accept("", 1800));
        assertEquals(0, cycle.count());
        assertFalse(accept("dish-b", 1900));
        SampleRecognitionCycle.Ticket failed = cycle.begin(2000, 2000);
        assertNotNull(failed);
        cycle.reject(failed);
        assertEquals(0, cycle.count());
        assertNull(cycle.begin(2000, 2000));
        assertFalse(accept("dish-b", 2100));
    }

    @Test
    public void weightOrStabilityChangesDiscardOldRepliesAndSettleAgain() {
        weight("0.124", true, 1000);
        SampleRecognitionCycle.Ticket old = cycle.begin(1600, 1600);
        weight("0.125", true, 1700);
        assertFalse(cycle.accept(old, "dish-a", 1800));
        assertNull(cycle.begin(2299, 2299));
        assertFalse(accept("dish-a", 2300));
        weight("0.125", false, 2400);
        assertEquals(0, cycle.count());
        weight("0.125", true, 2500);
        assertNull(cycle.begin(3099, 3099));
        assertFalse(accept("dish-a", 3100));
    }

    @Test
    public void stableChangeAboveFiveGramsUnlocksAtAnyPositiveWeight() {
        lockAt124Grams();
        assertFalse(weight("0.129", true, 1900));
        assertTrue(cycle.isLocked());
        assertTrue(cycle.canConfirm(1900));
        assertFalse(weight("0.130", false, 2000));
        assertTrue(cycle.isLocked());
        assertFalse(cycle.canConfirm(2000));
        assertTrue(weight("0.130", true, 2100));
        assertFalse(cycle.isLocked());
        assertEquals(0, cycle.count());
        assertNull(cycle.begin(2699, 2699));
        assertFalse(accept("dish-b", 2700));
    }

    @Test
    public void belowTwentyGramsCannotRecognizeAndClearsLockedCandidate() {
        weight("0.019", true, 1000);
        assertNull(cycle.begin(1600, 1600));
        weight("0.020", true, 1700);
        assertFalse(accept("dish-a", 2300));
        assertFalse(accept("dish-a", 2400));
        assertTrue(accept("dish-a", 2500));
        assertTrue(weight("0.019", true, 2600));
        assertFalse(cycle.isLocked());
        assertNull(cycle.begin(3200, 3200));
    }

    @Test
    public void staleWeightsAndOldFramesCannotProduceConfirmation() {
        weight("0.124", true, 1000);
        assertNull(cycle.begin(4000, 4000));
        cycle.expire(4000);
        assertFalse(cycle.hasFreshWeight(4000));
        weight("0.124", true, 4100);
        assertNull(cycle.begin(4700, 4699));
        assertFalse(accept("dish-a", 4700));
        SampleRecognitionCycle.Ticket old = cycle.begin(4800, 4800);
        weight("0.124", true, 10001);
        assertFalse(cycle.accept(old, "dish-a", 10001));
        assertEquals(0, cycle.count());
        assertFalse(cycle.hasFreshWeight(999));
    }

    @Test
    public void slowReplyCanCountWhileContinuousWeightRemainsFresh() {
        weight("0.124", true, 1000);
        SampleRecognitionCycle.Ticket first = cycle.begin(1600, 1600);
        weight("0.124", true, 2800);
        assertFalse(cycle.accept(first, "dish-a", 2800));
        assertEquals(1, cycle.count());
        SampleRecognitionCycle.Ticket late = cycle.begin(2900, 2900);
        weight("0.124", true, 4500);
        weight("0.124", true, 6100);
        weight("0.124", true, 7700);
        weight("0.124", true, 8001);
        assertFalse(cycle.accept(late, "dish-a", 8001));
        assertEquals(0, cycle.count());
    }

    @Test
    public void explicitRetryNeedsPostClickReadingAndRejectsPriorGeneration() {
        weight("0.124", true, 1000);
        SampleRecognitionCycle.Ticket old = cycle.begin(1600, 1600);
        cycle.restart(1700);
        assertFalse(cycle.accept(old, "dish-a", 1800));
        weight("0.124", true, 1700);
        assertNull(cycle.begin(2300, 2300));
        weight("0.124", true, 1800);
        assertNull(cycle.begin(2399, 2399));
        assertFalse(accept("dish-b", 2400));
        cycle.reject(old);
        assertEquals(1, cycle.count());
        assertFalse(accept("dish-b", 2500));
        assertTrue(accept("dish-b", 2600));
        cycle.unavailable();
        assertFalse(cycle.isLocked());
        assertFalse(cycle.canConfirm(2600));
        assertEquals(0, cycle.count());
    }

    @Test
    public void manualChoiceLocksOnlyFreshStableFrameAndInvalidatesAutomaticReply() {
        weight("0.124", true, 1000);
        assertNull(cycle.lockManual(1599, 1599));
        SampleRecognitionCycle.Ticket automatic = cycle.begin(1600, 1600);
        SampleRecognitionCycle.Ticket manual = cycle.lockManual(1700, 1700);
        assertNotNull(manual);
        assertNotEquals(automatic.generation, manual.generation);
        assertTrue(cycle.isLocked());
        assertTrue(cycle.canConfirm(1700));
        assertEquals(0, cycle.count());
        assertFalse(cycle.accept(automatic, "old-dish", 1800));
        cycle.reject(automatic);
        assertTrue(cycle.isLocked());
        assertNull(cycle.lockManual(1800, 1800));
    }

    private void lockAt124Grams() {
        weight("0.124", true, 1000);
        assertFalse(accept("dish-a", 1600));
        assertFalse(accept("dish-a", 1700));
        assertTrue(accept("dish-a", 1800));
    }

    private boolean weight(String kg, boolean stable, long now) {
        return cycle.weight(new BigDecimal(kg), stable, now, now);
    }

    private boolean accept(String code, long at) {
        SampleRecognitionCycle.Ticket ticket = cycle.begin(at, at);
        assertNotNull(ticket);
        return cycle.accept(ticket, code, at);
    }
}
