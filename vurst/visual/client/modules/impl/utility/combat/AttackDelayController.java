package vurst.visual.client.modules.impl.utility.combat;

/** Adds a user delay after vanilla weapon recovery has completed. */
public final class AttackDelayController {
    private long cooldownReadySince = -1L;
    private long lastAttackAt = -1L;

    public boolean isReady(boolean vanillaCooldownReady, long additionalDelayMillis, long now) {
        if (!vanillaCooldownReady) {
            cooldownReadySince = -1L;
            return false;
        }
        if (cooldownReadySince < 0L) cooldownReadySince = now;
        if (lastAttackAt == now) return false;
        return now - cooldownReadySince >= Math.max(0L, additionalDelayMillis);
    }

    public void recordAttack(long now) {
        lastAttackAt = now;
        cooldownReadySince = -1L;
    }

    public void reset() {
        cooldownReadySince = -1L;
        lastAttackAt = -1L;
    }
}
