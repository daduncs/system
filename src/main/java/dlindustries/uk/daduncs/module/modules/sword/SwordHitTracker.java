package dlindustries.uk.daduncs.module.modules.sword;

final class SwordHitTracker {
    static final int HIT_DEALT = 1;
    static final int HIT_RECEIVED = 2;
    private static final int RECENT_HITS = 12;

    private final int[] recentHits = new int[RECENT_HITS];
    private int nextHit;
    private int recentHitCount;
    private int recentHitBalance;
    private int hitsDealt;
    private int hitsReceived;
    private int scoreDealt;
    private int scoreReceived;
    private int previousLocalHurt;
    private int previousTargetHurt;

    void reset(int localHurt, int targetHurt) {
        java.util.Arrays.fill(recentHits, 0);
        nextHit = 0;
        recentHitCount = 0;
        recentHitBalance = 0;
        hitsDealt = 0;
        hitsReceived = 0;
        scoreDealt = 0;
        scoreReceived = 0;
        previousLocalHurt = localHurt;
        previousTargetHurt = targetHurt;
    }

    int observe(int localHurt, int targetHurt, boolean attackPending, int ticksSinceAttack, int confirmationWindow) {
        return observe(localHurt, targetHurt, attackPending, ticksSinceAttack, confirmationWindow, false, false);
    }

    int observe(int localHurt, int targetHurt, boolean attackPending, int ticksSinceAttack, int confirmationWindow,
                boolean attackWasCrit, boolean enemyAttackWasCrit) {
        int events = 0;
        if (localHurt > 0 && localHurt > previousLocalHurt) {
            hitsReceived++;
            scoreReceived += enemyAttackWasCrit ? 3 : 2;
            record(-1);
            events |= HIT_RECEIVED;
        }

        if (targetHurt > 0 && targetHurt > previousTargetHurt && attackPending
                && ticksSinceAttack > 0 && ticksSinceAttack <= confirmationWindow) {
            hitsDealt++;
            scoreDealt += attackWasCrit ? 3 : 2;
            record(1);
            events |= HIT_DEALT;
        }
        previousLocalHurt = localHurt;
        previousTargetHurt = targetHurt;
        return events;
    }

    private void record(int value) {
        recentHitBalance -= recentHits[nextHit];
        recentHits[nextHit] = value;
        recentHitBalance += value;
        nextHit = (nextHit + 1) % RECENT_HITS;
        recentHitCount = Math.min(RECENT_HITS, recentHitCount + 1);
    }

    int getHitsDealt() { return hitsDealt; }
    int getHitsReceived() { return hitsReceived; }

    int getScoreBalance() { return scoreDealt - scoreReceived; }
    int getRecentHitBalance() { return recentHitBalance; }
    int getRecentHitCount() { return recentHitCount; }
    boolean hasDeficit() { return recentHitBalance <= -2; }
    boolean hasSignificantLead() { return recentHitBalance >= 3; }
}
