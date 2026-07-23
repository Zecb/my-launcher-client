package vurst.visual.client.modules.impl.utility.combat;

import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

public final class AimMath {
    private static final double EPSILON = 1.0E-8;

    private AimMath() {
    }

    /**
     * Converts a world-space vector into Minecraft yaw/pitch. When the target is exactly
     * above or below the eye, the current yaw is retained to avoid an undefined atan2 angle.
     */
    public static AimRotation rotationTo(Vec3d from, Vec3d to, float fallbackYaw) {
        Vec3d delta = to.subtract(from);
        double horizontal = Math.hypot(delta.x, delta.z);
        float yaw = horizontal < EPSILON
                ? normalizeDegrees(fallbackYaw)
                : (float) Math.toDegrees(Math.atan2(delta.z, delta.x)) - 90.0f;
        float pitch = (float) -Math.toDegrees(Math.atan2(delta.y, Math.max(horizontal, EPSILON)));
        return new AimRotation(normalizeDegrees(yaw), MathHelper.clamp(pitch, -90.0f, 90.0f));
    }

    /** Normalizes an angle without accumulating full rotations. Result is in [-180, 180). */
    public static float normalizeDegrees(float angle) {
        if (!Float.isFinite(angle)) return 0.0f;
        float normalized = angle % 360.0f;
        if (normalized >= 180.0f) normalized -= 360.0f;
        if (normalized < -180.0f) normalized += 360.0f;
        return normalized;
    }

    public static float angleDelta(float target, float current) {
        return normalizeDegrees(target - current);
    }

    public static Vec3d direction(float yaw, float pitch) {
        double yawRadians = Math.toRadians(yaw);
        double pitchRadians = Math.toRadians(pitch);
        double horizontal = Math.cos(pitchRadians);
        return new Vec3d(
                -Math.sin(yawRadians) * horizontal,
                -Math.sin(pitchRadians),
                Math.cos(yawRadians) * horizontal
        );
    }

    public record AimRotation(float yaw, float pitch) {
    }
}
