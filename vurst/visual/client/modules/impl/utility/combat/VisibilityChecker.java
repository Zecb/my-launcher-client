package vurst.visual.client.modules.impl.utility.combat;

import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

import java.util.List;

public final class VisibilityChecker {
    private final MinecraftClient client;

    public VisibilityChecker(MinecraftClient client) {
        this.client = client;
    }

    public boolean isPointVisible(Vec3d point, boolean throughWalls) {
        if (throughWalls) return true;
        if (client.player == null || client.world == null || point == null) return false;
        Vec3d eye = client.player.getEyePos();
        BlockHitResult blockHit = client.world.raycast(new RaycastContext(
                eye, point,
                RaycastContext.ShapeType.COLLIDER,
                RaycastContext.FluidHandling.NONE,
                (Entity) client.player
        ));
        return blockHit.getType() == HitResult.Type.MISS;
    }

    public boolean hasVisiblePoint(PlayerEntity target, boolean throughWalls) {
        if (throughWalls) return true;
        if (client.player == null) return false;
        Box box = target.getBoundingBox();
        double x = (box.minX + box.maxX) * 0.5;
        double z = (box.minZ + box.maxZ) * 0.5;
        double height = Math.max(0.01, box.maxY - box.minY);
        Vec3d closest = closestPoint(client.player.getEyePos(), box, 0.015);
        List<Vec3d> samples = List.of(
                new Vec3d(x, box.maxY - height * 0.10, z),
                new Vec3d(x, box.minY + height * 0.62, z),
                new Vec3d(x, box.minY + height * 0.35, z),
                closest
        );
        return samples.stream().anyMatch(point -> isPointVisible(point, false));
    }

    public static double squaredDistanceToBox(Vec3d point, Box box) {
        double x = clamp(point.x, box.minX, box.maxX);
        double y = clamp(point.y, box.minY, box.maxY);
        double z = clamp(point.z, box.minZ, box.maxZ);
        return point.squaredDistanceTo(x, y, z);
    }

    public static Vec3d closestPoint(Vec3d point, Box box, double inset) {
        double safeInsetX = Math.min(Math.max(0.0, inset), Math.max(0.0, (box.maxX - box.minX) * 0.49));
        double safeInsetY = Math.min(Math.max(0.0, inset), Math.max(0.0, (box.maxY - box.minY) * 0.49));
        double safeInsetZ = Math.min(Math.max(0.0, inset), Math.max(0.0, (box.maxZ - box.minZ) * 0.49));
        return new Vec3d(
                clamp(point.x, box.minX + safeInsetX, box.maxX - safeInsetX),
                clamp(point.y, box.minY + safeInsetY, box.maxY - safeInsetY),
                clamp(point.z, box.minZ + safeInsetZ, box.maxZ - safeInsetZ)
        );
    }

    public static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
