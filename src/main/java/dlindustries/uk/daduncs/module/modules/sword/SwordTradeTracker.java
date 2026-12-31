package dlindustries.uk.daduncs.module.modules.sword;

final class SwordTradeTracker {
    enum Priority { UNKNOWN, BOT_FIRST, OPPONENT_FIRST }

    private Priority priority = Priority.UNKNOWN;
    private int lastEventTick = -1000;
    private int lastReceivedTick = -1000;
    private int lastCritTick = -1000;
    private int lateCritCounters;
    private int lastInterruptAttempt = -1000;
    private int confirmedInterruptTick = -1000;
    private boolean interruptAwaitingHit;
    private boolean interruptTargetWasRising;
    private boolean risingInterruptTradedBack;

    void reset() {
        clearExchange();
        lastInterruptAttempt = -1000;
        risingInterruptTradedBack = false;
    }

    private void clearExchange() {
        priority = Priority.UNKNOWN;
        lastEventTick = -1000;
        lastReceivedTick = -1000;
        lastCritTick = -1000;
        lateCritCounters = 0;
        confirmedInterruptTick = -1000;
        interruptAwaitingHit = false;
        interruptTargetWasRising = false;
    }

    void observe(int tick, boolean dealt, boolean received, boolean localCrit, boolean localSprintKb) {
        expire(tick);
        if (!dealt && !received) return;
        if (received && interruptTargetWasRising && confirmedInterruptTick >= 0
                && tick > confirmedInterruptTick && tick - confirmedInterruptTick <= 8) {

            risingInterruptTradedBack = true;
        }
        if (dealt && received) {

            confirmedInterruptTick = -1000;
            interruptAwaitingHit = false;
            lastEventTick = tick;
            lastReceivedTick = tick;
            if (localCrit) lastCritTick = tick;
            return;
        }
        if (received) {
            if (priority == Priority.UNKNOWN || (priority == Priority.BOT_FIRST && lastReceivedTick > lastCritTick)) {
                priority = Priority.OPPONENT_FIRST;
                lateCritCounters = 0;
            }
            lastReceivedTick = tick;
        }
        if (dealt && localCrit) {
            if (lastReceivedTick < 0 || lastCritTick >= lastReceivedTick) {

                priority = Priority.BOT_FIRST;
                lateCritCounters = 0;
            } else if (priority == Priority.OPPONENT_FIRST && tick - lastReceivedTick >= 2
                    && tick - lastReceivedTick <= 16) {
                lateCritCounters++;
            }
            lastCritTick = tick;
        } else if (dealt && priority == Priority.BOT_FIRST) {

            priority = Priority.UNKNOWN;
            lateCritCounters = 0;
        }
        if (dealt && localSprintKb && interruptAwaitingHit && tick - lastInterruptAttempt <= 12) {
            confirmedInterruptTick = tick;
            interruptAwaitingHit = false;
        }
        lastEventTick = tick;
    }

    void advance(int tick, double eyeToBoxDistance) {
        expire(tick);
        if (interruptAwaitingHit && tick - lastInterruptAttempt > 12) interruptAwaitingHit = false;
        if (confirmedInterruptTick >= 0 && tick - confirmedInterruptTick <= 8
                && lastReceivedTick < confirmedInterruptTick && Double.isFinite(eyeToBoxDistance)
                && eyeToBoxDistance > 3.35) {

            clearExchange();
        }
    }

    private void expire(int tick) {
        if (lastEventTick >= 0 && (tick < lastEventTick || tick - lastEventTick > 32)) clearExchange();

        if (tick - lastReceivedTick > 24 || tick - lastCritTick > 24) lateCritCounters = 0;
    }

    boolean hasUnfavorableTrade(int tick) {
        return priority == Priority.OPPONENT_FIRST && lateCritCounters >= 2
                && tick >= lastEventTick && tick - lastReceivedTick <= 24 && tick - lastCritTick <= 24;
    }

    boolean shouldInterrupt(int tick) {
        return hasUnfavorableTrade(tick) && tick - lastInterruptAttempt >= 24;
    }

    boolean shouldInterrupt(int tick, boolean targetOnGround, double targetVerticalVelocity) {

        return shouldInterrupt(tick) && !(risingInterruptTradedBack
                && isRising(targetOnGround, targetVerticalVelocity));
    }

    private static boolean isRising(boolean targetOnGround, double targetVerticalVelocity) {
        return !targetOnGround && Double.isFinite(targetVerticalVelocity) && targetVerticalVelocity > 0.05;
    }

    void recordInterruptAttempt(int tick) {
        recordInterruptAttempt(tick, true, 0.0);
    }

    void recordInterruptAttempt(int tick, boolean targetOnGround, double targetVerticalVelocity) {
        lastInterruptAttempt = tick;
        confirmedInterruptTick = -1000;
        interruptAwaitingHit = true;
        interruptTargetWasRising = isRising(targetOnGround, targetVerticalVelocity);
    }

    Priority getPriority() { return priority; }
    int getLateCritCounters() { return lateCritCounters; }
    boolean hasRisingInterruptTradeback() { return risingInterruptTradedBack; }
}
