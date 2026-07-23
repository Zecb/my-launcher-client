package vurst.visual.client.modules.impl.utility.combat;

import net.minecraft.client.network.ClientPlayerEntity;

public final class SmoothRotationStrategy extends AbstractSmoothRotationStrategy {
    @Override
    public RotationSession rotate(
            ClientPlayerEntity player,
            AimMath.AimRotation desired,
            CombatSettings settings,
            boolean attackWindowReady
    ) {
        float speed = settings.smoothSpeed.getCurrent();
        return interpolate(
                player, desired,
                speed,
                speed * 0.80f,
                Math.max(1.0f, settings.smoothing.getCurrent() * 0.55f),
                settings.maxAnglePerUpdate.getCurrent()
        );
    }
}
