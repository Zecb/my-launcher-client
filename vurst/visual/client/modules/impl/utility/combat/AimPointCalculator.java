package vurst.visual.client.modules.impl.utility.combat;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Random;

public final class AimPointCalculator {
    private static final long RANDOM_POINT_PERIOD_MS = 750L;

    private final MinecraftClient client;
    private final CombatSettings settings;
    private final VisibilityChecker visibility;

    public AimPointCalculator(MinecraftClient client, CombatSettings settings, VisibilityChecker visibility) {
        this.client = client;
        this.settings = settings;
        this.visibility = visibility;
    }

    public Optional<Vec3d> calculate(PlayerEntity target, long now) {
        ClientPlayerEntity local = client.player;
        if (local == null || target == null) return Optional.empty();

        Box allowed = allowedAimBox(target.getBoundingBox());
        Vec3d eye = local.getEyePos();
        Vec3d base = switch (settings.aimPoint.get()) {
            case CombatSettings.AIM_BODY -> bodyPoint(allowed);
            case CombatSettings.AIM_NEAREST -> VisibilityChecker.closestPoint(eye, allowed, 0.005);
            case CombatSettings.AIM_RANDOM -> randomPoint(target, allowed, now);
            case CombatSettings.AIM_AUTO -> null;
            default -> headPoint(allowed);
        };

        boolean throughWalls = settings.throughWalls.isEnabled();
        if (base != null) return firstVisible(target, allowed, jitter(target, base, allowed, now), throughWalls);

        List<Vec3d> automatic = new ArrayList<>();
        automatic.add(headPoint(allowed));
        automatic.add(bodyPoint(allowed));
        automatic.add(VisibilityChecker.closestPoint(eye, allowed, 0.005));
        automatic.add(randomPoint(target, allowed, now));
        automatic.sort(Comparator.comparingDouble(point -> angularDistance(local, point)));
        for (Vec3d point : automatic) {
            Optional<Vec3d> visible = firstVisible(target, allowed, jitter(target, point, allowed, now), throughWalls);
            if (visible.isPresent()) return visible;
        }
        return Optional.empty();
    }

    private Optional<Vec3d> firstVisible(PlayerEntity target, Box box, Vec3d preferred, boolean throughWalls) {
        double width = Math.max(0.01, box.maxX - box.minX);
        double height = Math.max(0.01, box.maxY - box.minY);
        double depth = Math.max(0.01, box.maxZ - box.minZ);
        List<Vec3d> samples = List.of(
                preferred,
                clampToBox(preferred.add(width * 0.18, 0.0, 0.0), box),
                clampToBox(preferred.add(-width * 0.18, 0.0, 0.0), box),
                clampToBox(preferred.add(0.0, height * 0.10, depth * 0.12), box),
                clampToBox(preferred.add(0.0, -height * 0.10, -depth * 0.12), box)
        );
        for (Vec3d sample : samples) {
            if (visibility.isPointVisible(sample, throughWalls)) return Optional.of(sample);
        }
        return Optional.empty();
    }

    private Box allowedAimBox(Box box) {
        double fraction = VisibilityChecker.clamp(settings.hitboxAimArea.getCurrent() / 100.0, 0.20, 1.0);
        double centerX = (box.minX + box.maxX) * 0.5;
        double centerY = (box.minY + box.maxY) * 0.5;
        double centerZ = (box.minZ + box.maxZ) * 0.5;
        double halfX = Math.max(0.01, (box.maxX - box.minX) * 0.5 * fraction);
        double halfY = Math.max(0.02, (box.maxY - box.minY) * 0.5 * fraction);
        double halfZ = Math.max(0.01, (box.maxZ - box.minZ) * 0.5 * fraction);
        return new Box(centerX - halfX, centerY - halfY, centerZ - halfZ,
                centerX + halfX, centerY + halfY, centerZ + halfZ);
    }

    private Vec3d headPoint(Box box) {
        return new Vec3d(centerX(box), box.maxY - (box.maxY - box.minY) * 0.08, centerZ(box));
    }

    private Vec3d bodyPoint(Box box) {
        return new Vec3d(centerX(box), box.minY + (box.maxY - box.minY) * 0.58, centerZ(box));
    }

    private Vec3d randomPoint(PlayerEntity target, Box box, long now) {
        Random random = stableRandom(target, now, 0x632BE59BD9B4E019L);
        return new Vec3d(
                interpolate(box.minX, box.maxX, 0.08 + random.nextDouble() * 0.84),
                interpolate(box.minY, box.maxY, 0.08 + random.nextDouble() * 0.84),
                interpolate(box.minZ, box.maxZ, 0.08 + random.nextDouble() * 0.84)
        );
    }

    private Vec3d jitter(PlayerEntity target, Vec3d point, Box box, long now) {
        double amount = Math.max(0.0, settings.randomAimOffset.getCurrent());
        if (amount <= 0.0) return clampToBox(point, box);
        Random random = stableRandom(target, now, 0x9E3779B97F4A7C15L);
        return clampToBox(point.add(
                (random.nextDouble() * 2.0 - 1.0) * amount,
                (random.nextDouble() * 2.0 - 1.0) * amount,
                (random.nextDouble() * 2.0 - 1.0) * amount
        ), box);
    }

    private Random stableRandom(PlayerEntity target, long now, long salt) {
        long bucket = Math.max(0L, now / RANDOM_POINT_PERIOD_MS);
        long seed = target.getUuid().getMostSignificantBits()
                ^ target.getUuid().getLeastSignificantBits()
                ^ (bucket * salt);
        return new Random(seed);
    }

    private double angularDistance(ClientPlayerEntity player, Vec3d point) {
        AimMath.AimRotation rotation = AimMath.rotationTo(player.getEyePos(), point, player.getYaw());
        return Math.hypot(
                AimMath.angleDelta(rotation.yaw(), player.getYaw()),
                rotation.pitch() - player.getPitch()
        );
    }

    private Vec3d clampToBox(Vec3d point, Box box) {
        return new Vec3d(
                VisibilityChecker.clamp(point.x, box.minX, box.maxX),
                VisibilityChecker.clamp(point.y, box.minY, box.maxY),
                VisibilityChecker.clamp(point.z, box.minZ, box.maxZ)
        );
    }

    private static double centerX(Box box) {
        return (box.minX + box.maxX) * 0.5;
    }

    private static double centerZ(Box box) {
        return (box.minZ + box.maxZ) * 0.5;
    }

    private static double interpolate(double min, double max, double delta) {
        return min + (max - min) * delta;
    }
}
