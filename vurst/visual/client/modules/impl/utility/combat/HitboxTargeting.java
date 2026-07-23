package vurst.visual.client.modules.impl.utility.combat;

import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import net.minecraft.entity.projectile.ProjectileUtil;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

import java.util.List;

/** Performs a local ray-vs-hitbox check; it does not create or alter network packets. */
public final class HitboxTargeting {
    private static final double HITBOX_EPSILON = 0.01;

    private final MinecraftClient client;
    private final VisibilityChecker visibility;

    public HitboxTargeting(MinecraftClient client, VisibilityChecker visibility) {
        this.client = client;
        this.visibility = visibility;
    }

    public boolean isAimedAt(PlayerEntity target, double range, boolean throughWalls, float yaw, float pitch) {
        if (target == null || client.player == null || client.world == null) return false;
        RayHit nearest = nearestLivingHit(range, throughWalls, yaw, pitch);
        return nearest != null && nearest.entity().getUuid().equals(target.getUuid());
    }

    public PlayerEntity findAimedPlayer(List<PlayerEntity> candidates, double range, boolean throughWalls) {
        if (client.player == null) return null;
        RayHit nearest = nearestLivingHit(range, throughWalls, client.player.getYaw(), client.player.getPitch());
        if (nearest == null || !(nearest.entity() instanceof PlayerEntity player)) return null;
        for (PlayerEntity candidate : candidates) {
            if (candidate.getUuid().equals(player.getUuid())) return candidate;
        }
        return null;
    }

    private RayHit nearestLivingHit(double range, boolean throughWalls, float yaw, float pitch) {
        Vec3d start = client.player.getEyePos();
        Vec3d direction = AimMath.direction(yaw, pitch);
        if (direction.lengthSquared() < 1.0E-12) return null;
        Vec3d end = start.add(direction.multiply(Math.max(0.0, range)));

        Box searchBox = client.player.getBoundingBox()
                .stretch(direction.multiply(Math.max(0.0, range)))
                .expand(1.0 + HITBOX_EPSILON);
        EntityHitResult hit = ProjectileUtil.raycast(
                client.player,
                start,
                end,
                searchBox,
                entity -> entity != client.player && !entity.isSpectator() && entity.canHit(),
                Math.max(0.0, range * range)
        );
        if (hit == null || !visibility.isPointVisible(hit.getPos(), throughWalls)) return null;
        return new RayHit(hit.getEntity(), hit.getPos());
    }

    private record RayHit(Entity entity, Vec3d point) {
    }
}
