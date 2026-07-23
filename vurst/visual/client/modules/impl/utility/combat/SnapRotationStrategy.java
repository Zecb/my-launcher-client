package vurst.visual.client.modules.impl.utility.combat;

import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.util.math.MathHelper;

public final class SnapRotationStrategy implements RotationStrategy {
    @Override
    public RotationSession rotate(
            ClientPlayerEntity player,
            AimMath.AimRotation desired,
            CombatSettings settings,
            boolean attackWindowReady
    ) {
        // Snap only exists for the one ready attack window; this prevents visible idle flicker.
        if (!attackWindowReady) return RotationSession.inactive();

        float originalYaw = player.getYaw();
        float originalPitch = player.getPitch();
        float originalHeadYaw = player.getHeadYaw();

        player.setYaw(AimMath.normalizeDegrees(desired.yaw()));
        player.setPitch(MathHelper.clamp(desired.pitch(), -90.0f, 90.0f));
        player.setHeadYaw(player.getYaw());

        // Combat closes this session in finally, so both success and every rejected attack
        // restore the exact source angles without repeatedly adding/subtracting deltas.
        return RotationSession.restorable(() -> {
            player.setYaw(originalYaw);
            player.setPitch(originalPitch);
            player.setHeadYaw(originalHeadYaw);
        });
    }
}
