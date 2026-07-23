package vurst.visual.client.modules.impl.utility.combat;

import net.minecraft.client.network.ClientPlayerEntity;

public final class NoneRotationStrategy implements RotationStrategy {
    @Override
    public RotationSession rotate(
            ClientPlayerEntity player,
            AimMath.AimRotation desired,
            CombatSettings settings,
            boolean attackWindowReady
    ) {
        return RotationSession.active();
    }
}
