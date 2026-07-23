package vurst.visual.client.modules.impl.utility.combat;

import net.minecraft.client.network.ClientPlayerEntity;

/**
 * Performs a short vanilla sprint reset using only local player state. It never presses
 * movement keys, restarts sprinting, or sends a custom network packet.
 */
public final class SprintResetController {
    private ResetPhase phase = ResetPhase.IDLE;
    private boolean stopAppliedAtMovementTail;

    public void tick(ClientPlayerEntity player, boolean enabled) {
        if (!enabled) {
            reset();
            return;
        }
        if (phase == ResetPhase.WAITING_BEFORE_CRITICAL && player != null) {
            player.setSprinting(false);
        }
    }

    /**
     * A sprinting player cannot produce a vanilla critical hit. The first call stops sprint
     * and waits until the normal movement update has observed that state. A later tick may
     * attack, so STOP_SPRINTING is ordered before the standard attack instead of after it.
     */
    public boolean prepareCriticalAttack(
            ClientPlayerEntity player,
            boolean enabled,
            boolean preparationWindowWithoutSprint,
            boolean criticalWindowWithoutSprint
    ) {
        if (!enabled || !preparationWindowWithoutSprint || player == null) {
            if (phase == ResetPhase.WAITING_BEFORE_CRITICAL) reset();
            return true;
        }

        if (phase == ResetPhase.WAITING_BEFORE_CRITICAL) {
            player.setSprinting(false);
            if (!stopAppliedAtMovementTail) return false;
            if (!criticalWindowWithoutSprint) return false;
            phase = ResetPhase.IDLE;
            stopAppliedAtMovementTail = false;
            return true;
        }

        if (!player.isSprinting()) return true;
        player.setSprinting(false);
        phase = ResetPhase.WAITING_BEFORE_CRITICAL;
        stopAppliedAtMovementTail = false;
        return false;
    }

    public void afterSuccessfulAttack(ClientPlayerEntity player, boolean enabled) {
        if (!enabled || player == null || !player.isSprinting()) return;
        player.setSprinting(false);
        phase = ResetPhase.AFTER_ATTACK;
    }

    /** Called at tickMovement TAIL so vanilla auto-sprint cannot undo the reset in the same tick. */
    public void applyAtMovementTail(ClientPlayerEntity player, boolean enabled) {
        if (!enabled || player == null || phase == ResetPhase.IDLE) return;
        player.setSprinting(false);
        if (phase == ResetPhase.WAITING_BEFORE_CRITICAL) {
            stopAppliedAtMovementTail = true;
        } else {
            reset();
        }
    }

    public void reset() {
        phase = ResetPhase.IDLE;
        stopAppliedAtMovementTail = false;
    }

    private enum ResetPhase {
        IDLE,
        WAITING_BEFORE_CRITICAL,
        AFTER_ATTACK
    }
}
