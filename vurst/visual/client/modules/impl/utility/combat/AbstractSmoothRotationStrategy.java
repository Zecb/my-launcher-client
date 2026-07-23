package vurst.visual.client.modules.impl.utility.combat;

import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.util.math.MathHelper;

abstract class AbstractSmoothRotationStrategy implements RotationStrategy {
    protected RotationSession interpolate(
            ClientPlayerEntity player,
            AimMath.AimRotation desired,
            float horizontalSpeed,
            float verticalSpeed,
            float smoothing,
            float maximumChange
    ) {
        float yawDelta = AimMath.angleDelta(desired.yaw(), player.getYaw());
        float pitchDelta = desired.pitch() - player.getPitch();
        float divisor = Math.max(1.0f, smoothing);

        float yawStep = MathHelper.clamp(yawDelta / divisor, -horizontalSpeed, horizontalSpeed);
        float pitchStep = MathHelper.clamp(pitchDelta / divisor, -verticalSpeed, verticalSpeed);

        // Limit the combined angular vector, not each axis independently, so diagonal
        // movement cannot exceed Max Angle Per Update by sqrt(2).
        double combined = Math.hypot(yawStep, pitchStep);
        float safeMaximum = Math.max(0.01f, maximumChange);
        if (combined > safeMaximum) {
            float scale = (float) (safeMaximum / combined);
            yawStep *= scale;
            pitchStep *= scale;
        }

        float nextYaw = Math.abs(yawDelta) < 0.001f
                ? desired.yaw()
                : AimMath.normalizeDegrees(player.getYaw() + yawStep);
        float nextPitch = Math.abs(pitchDelta) < 0.001f
                ? desired.pitch()
                : MathHelper.clamp(player.getPitch() + pitchStep, -90.0f, 90.0f);
        player.setYaw(nextYaw);
        player.setPitch(nextPitch);
        player.setHeadYaw(nextYaw);
        return RotationSession.active();
    }
}
