package dlindustries.uk.daduncs.module.modules.sword;

final class SwordEntryTiming {
    static final int HORIZON_TICKS = 10;
    static final int GROUNDED_DECISION_TICKS = 3;
    static final int REENTRY_PROTECTION_TICKS = 10;
    private int lastTick = Integer.MIN_VALUE;
    private int groundedDecisionTick = Integer.MIN_VALUE;
    private int reentryTick = Integer.MIN_VALUE;
    private double previousClosingSpeed = Double.NaN;
    private double closingSpeed = Double.NaN;

    void reset() {
        lastTick = Integer.MIN_VALUE;
        previousClosingSpeed = Double.NaN;
        closingSpeed = Double.NaN;
        clearGroundedDecision();
        clearReentryProtection();
    }

    void observe(int tick, double observedClosingSpeed) {
        if ((long) tick - lastTick != 1 || !Double.isFinite(observedClosingSpeed) || observedClosingSpeed <= 0.0) {
            clearReentryProtection();
        }
        if ((long) tick - lastTick != 1 || !Double.isFinite(observedClosingSpeed)
                || observedClosingSpeed <= 0.12
                || (long) tick - groundedDecisionTick >= GROUNDED_DECISION_TICKS) {
            clearGroundedDecision();
        }
        previousClosingSpeed = (long) tick - lastTick == 1 ? closingSpeed : Double.NaN;
        closingSpeed = observedClosingSpeed;
        lastTick = tick;
    }

    boolean hasStableClosingSpeed() {
        return Double.isFinite(previousClosingSpeed) && Double.isFinite(closingSpeed)
                && previousClosingSpeed > 0.12 && closingSpeed > 0.12
                && Math.abs(closingSpeed - previousClosingSpeed) <= 0.10;
    }

    boolean shouldKeepGrounded(int firstContactTick, int firstCritTick) {
        return hasStableClosingSpeed() && firstContactTick >= 1 && firstContactTick <= 3
                && firstCritTick >= 1 && firstCritTick <= HORIZON_TICKS
                && firstCritTick - firstContactTick >= 2;
    }

    double getPreviousClosingSpeed() { return previousClosingSpeed; }

    void rememberGroundedDecision() {
        if (lastTick != Integer.MIN_VALUE) groundedDecisionTick = lastTick;
    }

    void clearGroundedDecision() { groundedDecisionTick = Integer.MIN_VALUE; }

    void protectReentry() {
        if (lastTick != Integer.MIN_VALUE) reentryTick = lastTick;
    }

    void clearReentryProtection() { reentryTick = Integer.MIN_VALUE; }

    boolean hasReentryProtection() {
        long age = (long) lastTick - reentryTick;
        return reentryTick != Integer.MIN_VALUE && age >= 0 && age < REENTRY_PROTECTION_TICKS;
    }

    int groundedDecisionTicksRemaining() {
        long age = (long) lastTick - groundedDecisionTick;
        return groundedDecisionTick != Integer.MIN_VALUE && age >= 0 && age < GROUNDED_DECISION_TICKS
                && Double.isFinite(closingSpeed) && closingSpeed > 0.12
                ? GROUNDED_DECISION_TICKS - (int) age : 0;
    }
}
