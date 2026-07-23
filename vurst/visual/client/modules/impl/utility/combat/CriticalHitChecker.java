package vurst.visual.client.modules.impl.utility.combat;

import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.effect.StatusEffects;

/** Mirrors the vanilla conditions under which a cooled player attack is a real critical hit. */
public final class CriticalHitChecker {
    public boolean canCriticalHit(ClientPlayerEntity player) {
        return canCriticalHitIgnoringSprint(player) && !player.isSprinting();
    }

    public boolean canCriticalHitIgnoringSprint(ClientPlayerEntity player) {
        return canPrepareCriticalHitIgnoringSprint(player) && player.fallDistance > 0.0f;
    }

    public boolean canPrepareCriticalHitIgnoringSprint(ClientPlayerEntity player) {
        if (player == null || player.isOnGround()) return false;
        if (player.isClimbing() || player.isTouchingWater() || player.isSubmergedInWater()) return false;
        if (player.isInLava() || player.hasVehicle()) return false;
        if (player.getAbilities().flying || player.isGliding()) return false;
        return !player.hasStatusEffect(StatusEffects.BLINDNESS);
    }
}
