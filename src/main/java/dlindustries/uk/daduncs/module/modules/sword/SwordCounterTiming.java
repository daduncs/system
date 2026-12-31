package dlindustries.uk.daduncs.module.modules.sword;

final class SwordCounterTiming {
    private static final double COOLDOWN_PER_TICK = 0.08;

    static boolean inJumpResetWindow(int hurtTime) {
        return hurtTime == 9 || hurtTime == 10;
    }

    static boolean canPrepareCritBeforeLanding(int ticksUntilLanding, float attackCooldown) {

        return ticksUntilLanding > 1 && Float.isFinite(attackCooldown) && attackCooldown >= 0.78f;
    }

    static boolean canPrepareCrit(int ticksUntilLanding, float attackCooldown, double distanceAfterRelease,
                                  double attackReach) {

        return canPrepareCritBeforeLanding(ticksUntilLanding, attackCooldown)
                && Double.isFinite(distanceAfterRelease) && distanceAfterRelease >= 0.0
                && Double.isFinite(attackReach) && attackReach > 0.0 && distanceAfterRelease <= attackReach;
    }

    static float cooldownOnSwing(int ticksSinceReceivedHit) {

        return ticksSinceReceivedHit >= 0 && ticksSinceReceivedHit <= 3
                ? (float) (ticksSinceReceivedHit * COOLDOWN_PER_TICK) : 0.0f;
    }

    static int counterWaitBudget(boolean counterPending, int ticksSinceReceivedHit,
                                 float opponentCooldown, int latencyTicks) {
        if (!counterPending || ticksSinceReceivedHit < 0 || ticksSinceReceivedHit > 6
                || !Float.isFinite(opponentCooldown) || opponentCooldown < 0.0f || opponentCooldown >= 0.70f) {
            return 0;
        }
        int ticksUntilThreat = (int) Math.ceil((0.70 - opponentCooldown) / COOLDOWN_PER_TICK - 0.000001);
        return Math.max(0, Math.min(8, ticksUntilThreat - Math.max(1, latencyTicks)));
    }
}
