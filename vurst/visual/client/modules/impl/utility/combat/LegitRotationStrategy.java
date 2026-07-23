package vurst.visual.client.modules.impl.utility.combat;

import net.minecraft.client.network.ClientPlayerEntity;

public final class LegitRotationStrategy extends AbstractSmoothRotationStrategy {
    @Override
    public RotationSession rotate(
            ClientPlayerEntity player,
            AimMath.AimRotation desired,
            CombatSettings settings,
            boolean attackWindowReady
    ) {
        return interpolate(
                player, desired,
                settings.horizontalSpeed.getCurrent(),
                settings.verticalSpeed.getCurrent(),
                settings.smoothing.getCurrent(),
                settings.maxAnglePerUpdate.getCurrent()
        );
    }
}
