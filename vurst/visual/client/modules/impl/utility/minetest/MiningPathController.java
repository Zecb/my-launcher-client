package vurst.visual.client.modules.impl.utility.minetest;

import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.fluid.Fluids;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import vurst.visual.VurstVisual;
import vurst.visual.base.rotation.RotationTarget;
import vurst.visual.base.rotation.mods.config.InterpolationRotationConfig;
import vurst.visual.client.modules.api.Module;
import vurst.visual.utility.game.player.rotation.Rotation;
import vurst.visual.utility.math.IntRange;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

public final class MiningPathController {
    private static final int MAX_SEARCH_NODES = 8_000;
    private static final Direction[] HORIZONTAL = {
        Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST
    };
    private static final InterpolationRotationConfig ROTATION = new InterpolationRotationConfig(
        new IntRange(18, 28), new IntRange(12, 20), new IntRange(20, 30), 0.35f
    );

    private final MinecraftClient client;
    private List<BlockPos> path = List.of();
    private int index;
    private BlockPos goal;
    private long lastProgressAt;
    private double lastDistance = Double.MAX_VALUE;

    public MiningPathController(MinecraftClient client) {
        this.client = client;
    }

    public PathResult buildPath(ClientWorld world, BlockPos start, BlockPos requestedGoal, MineRegion region) {
        stop();
        if (world == null || start == null || requestedGoal == null || region == null) return PathResult.failed("нет мира или области");
        NavigationBounds bounds = NavigationBounds.between(start, requestedGoal);
        BlockPos normalizedStart = findStandableNear(world, start, bounds);
        BlockPos normalizedGoal = findStandableNear(world, requestedGoal, bounds);
        if (normalizedStart == null || normalizedGoal == null) return PathResult.failed("нет безопасной позиции начала или конца");
        List<BlockPos> result = aStar(world, normalizedStart, normalizedGoal, bounds);
        if (result.isEmpty()) return PathResult.failed("безопасный маршрут не найден");
        path = result;
        goal = normalizedGoal;
        index = Math.min(1, path.size() - 1);
        lastProgressAt = System.currentTimeMillis();
        lastDistance = Double.MAX_VALUE;
        return PathResult.success(path.size(), normalizedGoal);
    }

    public PathResult buildPathToOre(ClientWorld world, BlockPos start, BlockPos ore, MineRegion region) {
        List<BlockPos> approaches = new ArrayList<>();
        for (BlockPos mutable : BlockPos.iterateOutwards(ore, 4, 3, 4)) {
            BlockPos candidate = mutable.toImmutable();
            if (!region.contains(candidate)) continue;
            if (candidate.getSquaredDistance(ore) > 18.0) continue;
            if (isStandable(world, candidate)) approaches.add(candidate);
        }
        approaches.sort(Comparator.comparingDouble(p -> p.getSquaredDistance(start)));
        String lastReason = "нет позиции в радиусе добычи";
        for (int i = 0; i < Math.min(24, approaches.size()); i++) {
            PathResult result = buildPath(world, start, approaches.get(i), region);
            if (result.success()) return result;
            lastReason = result.reason();
        }
        return PathResult.failed(lastReason);
    }

    public PathResult buildPathIntoRegion(ClientWorld world, BlockPos start, BlockPos requestedEntry, MineRegion region) {
        List<BlockPos> entries = new ArrayList<>();
        for (BlockPos mutable : BlockPos.iterateOutwards(requestedEntry, 5, 4, 5)) {
            BlockPos candidate = mutable.toImmutable();
            if (region.contains(candidate) && isStandable(world, candidate)) entries.add(candidate);
        }
        entries.sort(Comparator.comparingDouble(pos -> pos.getSquaredDistance(start)));
        String lastReason = "нет безопасной позиции внутри области";
        for (int i = 0; i < Math.min(32, entries.size()); i++) {
            PathResult result = buildPath(world, start, entries.get(i), region);
            if (result.success()) return result;
            lastReason = result.reason();
        }
        if (!world.isChunkLoaded(requestedEntry.getX() >> 4, requestedEntry.getZ() >> 4)) {
            return buildPathToward(world, start, requestedEntry, region);
        }
        return PathResult.failed(lastReason);
    }

    public PathResult buildPathToward(ClientWorld world, BlockPos start, BlockPos distantGoal, MineRegion region) {
        if (world.isChunkLoaded(distantGoal.getX() >> 4, distantGoal.getZ() >> 4)) {
            return buildPath(world, start, distantGoal, region);
        }
        double dx = distantGoal.getX() - start.getX();
        double dy = distantGoal.getY() - start.getY();
        double dz = distantGoal.getZ() - start.getZ();
        double length = Math.max(1.0, Math.hypot(dx, dz));
        PathResult best = PathResult.failed("путь к незагруженному участку не найден");
        int maxSteps = Math.min(96, (int) Math.ceil(length));
        for (int step = maxSteps; step >= 1; step--) {
            double factor = Math.min(1.0, step / length);
            BlockPos probe = BlockPos.ofFloored(start.getX() + dx * factor, start.getY() + dy * factor, start.getZ() + dz * factor);
            // The warp can be just outside post1..post2. Walking probes may therefore be outside
            // the scan region; only block scanning and mining remain region-restricted.
            if (!world.isChunkLoaded(probe.getX() >> 4, probe.getZ() >> 4)) continue;
            PathResult result = buildPath(world, start, probe, region);
            if (result.success()) return result;
            best = result;
        }
        return best;
    }

    public FollowResult tickFollow(Module owner) {
        if (client.player == null || client.world == null || path.isEmpty() || goal == null) {
            releaseMovement();
            return FollowResult.FAILED;
        }
        if (index >= path.size()) {
            releaseMovement();
            return FollowResult.ARRIVED;
        }
        BlockPos next = path.get(index);
        if (!client.world.isChunkLoaded(next.getX() >> 4, next.getZ() >> 4) || !isStandable(client.world, next)) {
            releaseMovement();
            return FollowResult.BLOCKED;
        }
        Vec3d target = Vec3d.ofBottomCenter(next);
        Vec3d playerPos = client.player.getPos();
        double horizontal = Math.hypot(target.x - playerPos.x, target.z - playerPos.z);
        if (horizontal < 0.38 && Math.abs(target.y - playerPos.y) < 1.25) {
            index++;
            lastProgressAt = System.currentTimeMillis();
            lastDistance = Double.MAX_VALUE;
            if (index >= path.size()) {
                releaseMovement();
                return FollowResult.ARRIVED;
            }
            next = path.get(index);
            target = Vec3d.ofBottomCenter(next);
            horizontal = Math.hypot(target.x - playerPos.x, target.z - playerPos.z);
        }

        Rotation wanted = rotationTo(target.add(0.0, 0.8, 0.0), client.player.getEyePos());
        VurstVisual.getInstance().getRotationManager().setRotation(
            new RotationTarget(wanted, () -> wanted, ROTATION), 6, owner
        );
        float yawDelta = MathHelper.wrapDegrees(wanted.getYaw() - client.player.getYaw());
        float pitchDelta = MathHelper.wrapDegrees(wanted.getPitch() - client.player.getPitch());
        client.player.setYaw(client.player.getYaw() + MathHelper.clamp(yawDelta, -14.0f, 14.0f));
        client.player.setPitch(client.player.getPitch() + MathHelper.clamp(pitchDelta, -10.0f, 10.0f));

        client.options.forwardKey.setPressed(Math.abs(yawDelta) < 70.0f);
        client.options.backKey.setPressed(false);
        client.options.leftKey.setPressed(false);
        client.options.rightKey.setPressed(false);
        client.options.jumpKey.setPressed(next.getY() > Math.floor(client.player.getY()) && client.player.isOnGround());
        client.options.sprintKey.setPressed(path.size() - index > 3 && next.getY() <= Math.floor(client.player.getY()));

        if (horizontal + 0.04 < lastDistance) {
            lastDistance = horizontal;
            lastProgressAt = System.currentTimeMillis();
        } else if (System.currentTimeMillis() - lastProgressAt > 2_500L) {
            releaseMovement();
            return FollowResult.BLOCKED;
        }
        return FollowResult.MOVING;
    }

    public boolean canReach(ClientWorld world, BlockPos start, BlockPos ore, MineRegion region) {
        PathResult result = buildPathToOre(world, start, ore, region);
        stop();
        return result.success();
    }

    public void stop() {
        releaseMovement();
        path = List.of();
        index = 0;
        goal = null;
        lastDistance = Double.MAX_VALUE;
        lastProgressAt = 0L;
    }

    public void releaseMovement() {
        client.options.forwardKey.setPressed(false);
        client.options.backKey.setPressed(false);
        client.options.leftKey.setPressed(false);
        client.options.rightKey.setPressed(false);
        client.options.jumpKey.setPressed(false);
        client.options.sprintKey.setPressed(false);
    }

    public int pathLength() { return path.size(); }
    public BlockPos goal() { return goal; }

    private List<BlockPos> aStar(ClientWorld world, BlockPos start, BlockPos target, NavigationBounds bounds) {
        PriorityQueue<Node> open = new PriorityQueue<>(Comparator.comparingDouble(Node::score));
        Map<Long, Node> best = new HashMap<>();
        Set<Long> closed = new HashSet<>();
        Node initial = new Node(start, null, 0.0, heuristic(start, target));
        open.add(initial);
        best.put(start.asLong(), initial);
        int expanded = 0;
        while (!open.isEmpty() && expanded++ < MAX_SEARCH_NODES) {
            Node current = open.poll();
            if (!closed.add(current.pos.asLong())) continue;
            if (current.pos.equals(target)) return reconstruct(current);
            for (BlockPos next : neighbors(world, current.pos, bounds)) {
                if (closed.contains(next.asLong())) continue;
                double step = next.getY() == current.pos.getY() ? 1.0 : 1.35 + Math.abs(next.getY() - current.pos.getY()) * 0.25;
                double cost = current.cost + step;
                Node old = best.get(next.asLong());
                if (old != null && old.cost <= cost) continue;
                Node node = new Node(next, current, cost, cost + heuristic(next, target));
                best.put(next.asLong(), node);
                open.add(node);
            }
        }
        return List.of();
    }

    private List<BlockPos> neighbors(ClientWorld world, BlockPos current, NavigationBounds bounds) {
        List<BlockPos> result = new ArrayList<>(8);
        for (Direction direction : HORIZONTAL) {
            BlockPos flat = current.offset(direction);
            if (bounds.contains(flat) && isStandable(world, flat)) {
                result.add(flat);
                continue;
            }
            BlockPos up = flat.up();
            if (bounds.contains(up) && isStandable(world, up) && isPassable(world, current.up(2))) {
                result.add(up);
                continue;
            }
            for (int drop = 1; drop <= 3; drop++) {
                BlockPos down = flat.down(drop);
                if (!bounds.contains(down)) break;
                if (isStandable(world, down)) {
                    boolean clearFall = true;
                    for (int offset = 0; offset < drop; offset++) {
                        if (!isPassable(world, flat.down(offset))) {
                            clearFall = false;
                            break;
                        }
                    }
                    if (clearFall) result.add(down);
                    break;
                }
            }
        }
        return result;
    }

    private BlockPos findStandableNear(ClientWorld world, BlockPos requested, NavigationBounds bounds) {
        if (bounds.contains(requested) && isStandable(world, requested)) return requested;
        for (BlockPos mutable : BlockPos.iterateOutwards(requested, 2, 3, 2)) {
            BlockPos pos = mutable.toImmutable();
            if (bounds.contains(pos) && isStandable(world, pos)) return pos;
        }
        return null;
    }

    private boolean isStandable(ClientWorld world, BlockPos feet) {
        if (!world.isChunkLoaded(feet.getX() >> 4, feet.getZ() >> 4)) return false;
        if (!isPassable(world, feet) || !isPassable(world, feet.up())) return false;
        BlockPos floor = feet.down();
        BlockState floorState = world.getBlockState(floor);
        return !floorState.getCollisionShape(world, floor).isEmpty()
            && floorState.getFluidState().isEmpty()
            && !isLava(world, feet) && !isLava(world, feet.up()) && !isLava(world, floor);
    }

    private boolean isPassable(ClientWorld world, BlockPos pos) {
        BlockState state = world.getBlockState(pos);
        return state.getCollisionShape(world, pos).isEmpty() && state.getFluidState().isEmpty();
    }

    private boolean isLava(ClientWorld world, BlockPos pos) {
        return world.getBlockState(pos).getFluidState().isOf(Fluids.LAVA)
            || world.getBlockState(pos).getFluidState().isOf(Fluids.FLOWING_LAVA);
    }

    private static double heuristic(BlockPos a, BlockPos b) {
        return Math.abs(a.getX() - b.getX()) + Math.abs(a.getZ() - b.getZ()) + Math.abs(a.getY() - b.getY()) * 1.25;
    }

    private static Rotation rotationTo(Vec3d target, Vec3d from) {
        Vec3d delta = target.subtract(from);
        double horizontal = Math.sqrt(delta.x * delta.x + delta.z * delta.z);
        float yaw = (float) MathHelper.wrapDegrees(Math.toDegrees(Math.atan2(delta.z, delta.x)) - 90.0);
        float pitch = (float) MathHelper.wrapDegrees(-Math.toDegrees(Math.atan2(delta.y, horizontal)));
        return new Rotation(yaw, pitch);
    }

    private static List<BlockPos> reconstruct(Node node) {
        List<BlockPos> result = new ArrayList<>();
        for (Node current = node; current != null; current = current.parent) result.add(current.pos);
        Collections.reverse(result);
        return result;
    }

    private record Node(BlockPos pos, Node parent, double cost, double score) {}

    private record NavigationBounds(int minX, int maxX, int minY, int maxY, int minZ, int maxZ) {
        private static NavigationBounds between(BlockPos start, BlockPos goal) {
            int horizontalMargin = 6;
            int verticalMargin = 4;
            return new NavigationBounds(
                Math.min(start.getX(), goal.getX()) - horizontalMargin,
                Math.max(start.getX(), goal.getX()) + horizontalMargin,
                Math.min(start.getY(), goal.getY()) - verticalMargin,
                Math.max(start.getY(), goal.getY()) + verticalMargin,
                Math.min(start.getZ(), goal.getZ()) - horizontalMargin,
                Math.max(start.getZ(), goal.getZ()) + horizontalMargin
            );
        }

        private boolean contains(BlockPos pos) {
            return pos.getX() >= minX && pos.getX() <= maxX
                && pos.getY() >= minY && pos.getY() <= maxY
                && pos.getZ() >= minZ && pos.getZ() <= maxZ;
        }
    }

    public record PathResult(boolean success, String reason, int length, BlockPos goal) {
        public static PathResult success(int length, BlockPos goal) { return new PathResult(true, "", length, goal); }
        public static PathResult failed(String reason) { return new PathResult(false, reason, 0, null); }
    }

    public enum FollowResult {
        MOVING,
        ARRIVED,
        BLOCKED,
        FAILED
    }
}
