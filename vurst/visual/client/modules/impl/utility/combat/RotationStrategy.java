package vurst.visual.client.modules.impl.utility.combat;

import net.minecraft.client.network.ClientPlayerEntity;

public interface RotationStrategy {
    RotationSession rotate(
            ClientPlayerEntity player,
            AimMath.AimRotation desired,
            CombatSettings settings,
            boolean attackWindowReady
    );

    default void release() {
    }
}
