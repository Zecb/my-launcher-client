package vurst.visual.client.modules.impl.utility.combat;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

public final class TargetPrioritizer {
    private final MinecraftClient client;
    private final CombatSettings settings;

    public TargetPrioritizer(MinecraftClient client, CombatSettings settings) {
        this.client = client;
        this.settings = settings;
    }

    public List<PlayerEntity> sort(List<PlayerEntity> candidates, PlayerEntity current) {
        ClientPlayerEntity local = client.player;
        if (local == null || candidates.isEmpty()) return List.of();
        List<PlayerEntity> result = new ArrayList<>(candidates);
        String priority = settings.targetPriority.get();
        Comparator<PlayerEntity> comparator = switch (priority) {
            case CombatSettings.LOWEST_HEALTH -> Comparator.comparingDouble(this::health);
            case CombatSettings.LOWEST_ARMOR -> Comparator.comparingInt(PlayerEntity::getArmor);
            case CombatSettings.SCREEN_CENTER -> Comparator.comparingDouble(this::screenCenterDistance);
            case CombatSettings.CURRENT_TARGET -> Comparator.<PlayerEntity>comparingInt(
                    target -> sameEntity(target, current) ? 0 : 1
            ).thenComparingDouble(target -> distanceSquared(local, target));
            default -> Comparator.comparingDouble(target -> distanceSquared(local, target));
        };

        // UUID makes equal-priority sorting stable instead of changing with world iteration order.
        result.sort(comparator.thenComparing(target -> target.getUuid().toString()));
        return result;
    }

    private double health(PlayerEntity player) {
        return Math.max(0.0, player.getHealth() + player.getAbsorptionAmount());
    }

    private double screenCenterDistance(PlayerEntity target) {
        ClientPlayerEntity local = client.player;
        Box box = target.getBoundingBox();
        Vec3d center = new Vec3d(
                (box.minX + box.maxX) * 0.5,
                (box.minY + box.maxY) * 0.5,
                (box.minZ + box.maxZ) * 0.5
        );
        AimMath.AimRotation rotation = AimMath.rotationTo(local.getEyePos(), center, local.getYaw());
        float yawDelta = AimMath.angleDelta(rotation.yaw(), local.getYaw());
        float pitchDelta = rotation.pitch() - local.getPitch();
        return Math.hypot(yawDelta, pitchDelta);
    }

    private static double distanceSquared(ClientPlayerEntity local, PlayerEntity target) {
        return VisibilityChecker.squaredDistanceToBox(local.getEyePos(), target.getBoundingBox());
    }

    private static boolean sameEntity(PlayerEntity first, PlayerEntity second) {
        UUID firstId = first == null ? null : first.getUuid();
        UUID secondId = second == null ? null : second.getUuid();
        return firstId != null && firstId.equals(secondId);
    }
}
