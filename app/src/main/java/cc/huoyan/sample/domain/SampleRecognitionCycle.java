package cc.huoyan.sample.domain;

import java.math.BigDecimal;

/**
 * 留样放置门禁：稳定后连续确认同一菜品，锁定候选供人工保存；重量变化再开始下一轮。
 */
public final class SampleRecognitionCycle {
    public static final int REQUIRED_MATCHES = 3;
    private static final BigDecimal MIN_WEIGHT_KG = new BigDecimal("0.020");
    private static final BigDecimal CHANGE_KG = new BigDecimal("0.005");
    private static final long SETTLE_MS = 600;
    private static final long WEIGHT_FRESH_MS = 2000;
    private static final long FRAME_FRESH_MS = 2000;
    private static final long RESULT_FRESH_MS = 5000;

    private final int requiredMatches;
    private BigDecimal weight;
    private BigDecimal lockedWeight;
    private boolean stable;
    private boolean locked;
    private long weightAt = -1;
    private long stableSince = -1;
    private long readingAfter = -1;
    private long generation;
    private long lastFrameAt = -1;
    private String code = "";
    private int count;

    public SampleRecognitionCycle() {
        this(REQUIRED_MATCHES);
    }

    public SampleRecognitionCycle(int requiredMatches) {
        if (requiredMatches < 1 || requiredMatches > 10)
            throw new IllegalArgumentException("菜品确认次数须为 1 到 10");
        this.requiredMatches = requiredMatches;
    }

    /**
     * 返回是否因本次稳定重量变化而解除候选锁；重新识别须从本次读数再等稳定窗口。
     */
    public boolean weight(BigDecimal kg, boolean isStable, long receivedAt, long now) {
        if (kg == null || receivedAt < 0 || receivedAt > now || now - receivedAt > WEIGHT_FRESH_MS) {
            unavailable();
            return false;
        }
        if (receivedAt <= readingAfter || (weightAt >= 0 && receivedAt < weightAt)) return false;
        boolean unlock = locked && isStable && (kg.compareTo(MIN_WEIGHT_KG) < 0
                || kg.subtract(lockedWeight).abs().compareTo(CHANGE_KG) > 0);
        boolean interrupted = weight == null || kg.compareTo(weight) != 0 || !stable || !isStable
                || weightAt < 0 || now - weightAt > WEIGHT_FRESH_MS;
        if (unlock) {
            clearProgress();
            locked = false;
            lockedWeight = null;
            stableSince = now;
        } else if (!locked && interrupted) {
            clearProgress();
            stableSince = now;
        }
        weight = kg;
        weightAt = receivedAt;
        stable = isStable;
        return unlock;
    }

    public void expire(long now) {
        if (weight != null && !hasFreshWeight(now)) unavailable();
    }

    /**
     * 断秤或生命周期中断后，候选及在途回执均失效，不能保存旧重量对应的图片。
     */
    public void unavailable() {
        if (weight != null || locked || count != 0) clearProgress();
        weight = null;
        weightAt = -1;
        stableSince = -1;
        stable = false;
        locked = false;
        lockedWeight = null;
    }

    public boolean hasFreshWeight(long now) {
        return weight != null && now >= weightAt && now - weightAt <= WEIGHT_FRESH_MS;
    }

    public boolean settled(long now) {
        return hasFreshWeight(now) && stable && stableSince >= 0 && now >= stableSince
                && now - stableSince >= SETTLE_MS && weight.compareTo(MIN_WEIGHT_KG) >= 0;
    }

    public boolean ready(long now, long frameAt) {
        return !locked && settled(now) && frameAt > lastFrameAt && frameAt >= stableSince + SETTLE_MS
                && now >= frameAt && now - frameAt <= FRAME_FRESH_MS;
    }

    public Ticket begin(long now, long frameAt) {
        return ready(now, frameAt) ? new Ticket(generation, frameAt, weight) : null;
    }

    /**
     * 人工选菜同样固定稳定重量和当次新帧，但不冒充自动识别已连续通过。
     */
    public Ticket lockManual(long now, long frameAt) {
        Ticket ticket = begin(now, frameAt);
        if (ticket == null) return null;
        clearProgress();
        ticket = new Ticket(generation, frameAt, weight);
        lastFrameAt = frameAt;
        locked = true;
        lockedWeight = ticket.kg;
        return ticket;
    }

    /**
     * 只有本轮稳定重量和独立新帧可累计；返回 true 仅锁定候选，不会自动保存留样。
     */
    public boolean accept(Ticket ticket, String clazz, long now) {
        if (!belongs(ticket) || locked || ticket.frameAt <= lastFrameAt) return false;
        lastFrameAt = ticket.frameAt;
        if (!settled(now) || now < ticket.frameAt || now - ticket.frameAt > RESULT_FRESH_MS
                || ticket.kg.compareTo(weight) != 0 || ticket.frameAt < stableSince + SETTLE_MS
                || clazz == null || clazz.trim().isEmpty()) {
            clearProgress();
            return false;
        }
        if (!clazz.equals(code)) {
            code = clazz;
            count = 0;
        }
        count = Math.min(requiredMatches, count + 1);
        if (count < requiredMatches) return false;
        locked = true;
        lockedWeight = ticket.kg;
        return true;
    }

    /**
     * 无菜品、多菜品或 SDK 错误清除累计；旧请求失败不能影响后来的放置周期。
     */
    public void reject(Ticket ticket) {
        if (!belongs(ticket) || locked || ticket.frameAt < lastFrameAt) return;
        lastFrameAt = ticket.frameAt;
        clearProgress();
    }

    public boolean canConfirm(long now) {
        return locked && stable && hasFreshWeight(now) && weight.compareTo(MIN_WEIGHT_KG) >= 0
                && weight.subtract(lockedWeight).abs().compareTo(CHANGE_KG) <= 0;
    }

    /**
     * 主动重新识别清除候选，点击前已收到的重量与图片不能直接用于新一轮。
     */
    public void restart(long now) {
        clearProgress();
        locked = false;
        lockedWeight = null;
        stable = false;
        stableSince = -1;
        readingAfter = now;
    }

    public long generation() {
        return generation;
    }

    public boolean isLocked() {
        return locked;
    }

    public BigDecimal lockedWeight() {
        return lockedWeight;
    }

    public int count() {
        return count;
    }

    public int requiredMatches() {
        return requiredMatches;
    }

    private boolean belongs(Ticket ticket) {
        return ticket != null && ticket.generation == generation;
    }

    private void clearProgress() {
        generation++;
        code = "";
        count = 0;
    }

    /**
     * 与固定识别帧一起传递，回执只可交回创建它的重量周期。
     */
    public static final class Ticket {
        public final long generation;
        public final long frameAt;
        public final BigDecimal kg;

        private Ticket(long generation, long frameAt, BigDecimal kg) {
            this.generation = generation;
            this.frameAt = frameAt;
            this.kg = kg;
        }
    }
}
