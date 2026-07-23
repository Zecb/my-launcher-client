package vurst.visual.client.modules.impl.utility.cacao;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.fluid.Fluids;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

/** Bounded A*: walking only, no block breaking, placement, doors or unsafe fluids. */
public final class SafePathController {
    private static final int MAX_SEARCH_NODES = 10_000;
    private static final Direction[] HORIZONTAL = { Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST };
    private final MinecraftClient client;
    private List<BlockPos> path = List.of();
    private int index;
    private BlockPos goal;
    private long lastProgressAt;
    private double lastDistance = Double.MAX_VALUE;

    public SafePathController(MinecraftClient client) { this.client = client; }

    public PathResult buildPathToInteract(ClientWorld world, BlockPos start, BlockPos target,
                                          int maxDistance, int maxFallHeight) {
        List<BlockPos> approaches = new ArrayList<>();
        for (BlockPos mutable : BlockPos.iterateOutwards(target, 4, 3, 4)) {
            BlockPos candidate = mutable.toImmutable();
            if (candidate.getSquaredDistance(start) > (double) maxDistance * maxDistance) continue;
            if (candidate.getSquaredDistance(target) > 24.0) continue;
            if (IncrementalFarmScanner.isStandable(world, candidate)) approaches.add(candidate);
        }
        approaches.sort(Comparator.comparingDouble(p -> p.getSquaredDistance(start)));
        String reason = "нет безопасной точки взаимодействия";
        for (int i = 0; i < Math.min(32, approaches.size()); i++) {
            PathResult result = buildPath(world, start, approaches.get(i), maxDistance, maxFallHeight);
            if (result.success()) return result;
            reason = result.reason();
        }
        return PathResult.failed(reason);
    }

    public PathResult buildPath(ClientWorld world, BlockPos start, BlockPos requestedGoal,
                                int maxDistance, int maxFallHeight) {
        stop();
        if (world == null || start == null || requestedGoal == null) return PathResult.failed("нет мира или цели");
        if (start.getSquaredDistance(requestedGoal) > (double) maxDistance * maxDistance) {
            return PathResult.failed("цель дальше MaxPathDistance");
        }
        Bounds bounds = Bounds.between(start, requestedGoal, maxDistance);
        BlockPos normalizedStart = findStandable(world, start, bounds);
        BlockPos normalizedGoal = findStandable(world, requestedGoal, bounds);
        if (normalizedStart == null || normalizedGoal == null) return PathResult.failed("нет безопасного начала или конца");
        List<BlockPos> result = aStar(world, normalizedStart, normalizedGoal, bounds, maxFallHeight);
        if (result.isEmpty()) return PathResult.failed("безопасный маршрут не найден");
        path = result; goal = normalizedGoal; index = Math.min(1, path.size() - 1);
        lastProgressAt = System.currentTimeMillis(); lastDistance = Double.MAX_VALUE;
        return PathResult.success(path.size(), normalizedGoal);
    }

    public FollowResult tick(long stuckTimeoutMs) {
        if (client.player == null || client.world == null || path.isEmpty() || goal == null) {
            releaseMovement(); return FollowResult.FAILED;
        }
        if (index >= path.size()) { releaseMovement(); return FollowResult.ARRIVED; }
        BlockPos next = path.get(index);
        if (!IncrementalFarmScanner.isStandable(client.world, next)) { releaseMovement(); return FollowResult.BLOCKED; }
        Vec3d target = Vec3d.ofBottomCenter(next);
        Vec3d current = client.player.getPos();
        double horizontal = Math.hypot(target.x - current.x, target.z - current.z);
        if (horizontal < 0.38 && Math.abs(target.y - current.y) < 1.3) {
            index++; lastProgressAt = System.currentTimeMillis(); lastDistance = Double.MAX_VALUE;
            if (index >= path.size()) { releaseMovement(); return FollowResult.ARRIVED; }
            next = path.get(index); target = Vec3d.ofBottomCenter(next);
            horizontal = Math.hypot(target.x - current.x, target.z - current.z);
        }
        Vec3d delta = target.subtract(client.player.getEyePos());
        float wantedYaw = (float) MathHelper.wrapDegrees(Math.toDegrees(Math.atan2(delta.z, delta.x)) - 90.0);
        float yawDelta = MathHelper.wrapDegrees(wantedYaw - client.player.getYaw());
        client.player.setYaw(client.player.getYaw() + MathHelper.clamp(yawDelta, -16.0f, 16.0f));
        client.options.forwardKey.setPressed(Math.abs(yawDelta) < 65.0f);
        client.options.backKey.setPressed(false); client.options.leftKey.setPressed(false); client.options.rightKey.setPressed(false);
        client.options.jumpKey.setPressed(next.getY() > Math.floor(client.player.getY()) && client.player.isOnGround());
        client.options.sprintKey.setPressed(Math.abs(yawDelta) < 18.0f && path.size() - index > 3
            && next.getY() <= Math.floor(client.player.getY()));
        if (horizontal + 0.04 < lastDistance) { lastDistance = horizontal; lastProgressAt = System.currentTimeMillis(); }
        else if (System.currentTimeMillis() - lastProgressAt > stuckTimeoutMs) {
            releaseMovement(); return FollowResult.BLOCKED;
        }
        return FollowResult.MOVING;
    }

    public void stop() { releaseMovement(); path = List.of(); index = 0; goal = null; lastDistance = Double.MAX_VALUE; }
    public void releaseMovement() {
        client.options.forwardKey.setPressed(false); client.options.backKey.setPressed(false);
        client.options.leftKey.setPressed(false); client.options.rightKey.setPressed(false);
        client.options.jumpKey.setPressed(false); client.options.sprintKey.setPressed(false);
    }
    public BlockPos goal() { return goal; }

    private List<BlockPos> aStar(ClientWorld world, BlockPos start, BlockPos target, Bounds bounds, int maxFall) {
        PriorityQueue<Node> open = new PriorityQueue<>(Comparator.comparingDouble(Node::score));
        Map<Long, Node> best = new HashMap<>(); Set<Long> closed = new HashSet<>();
        Node first = new Node(start, null, 0.0, heuristic(start, target));
        open.add(first); best.put(start.asLong(), first);
        int expanded = 0;
        while (!open.isEmpty() && expanded++ < MAX_SEARCH_NODES) {
            Node current = open.poll();
            if (!closed.add(current.pos.asLong())) continue;
            if (current.pos.equals(target)) return reconstruct(current);
            for (BlockPos next : neighbors(world, current.pos, bounds, maxFall)) {
                if (closed.contains(next.asLong())) continue;
                double step = next.getY() == current.pos.getY() ? 1.0 : 1.35 + Math.abs(next.getY() - current.pos.getY()) * 0.25;
                double cost = current.cost + step;
                Node old = best.get(next.asLong());
                if (old != null && old.cost <= cost) continue;
                Node node = new Node(next, current, cost, cost + heuristic(next, target));
                best.put(next.asLong(), node); open.add(node);
            }
        }
        return List.of();
    }

    private List<BlockPos> neighbors(ClientWorld world, BlockPos current, Bounds bounds, int maxFall) {
        List<BlockPos> out = new ArrayList<>(8);
        for (Direction direction : HORIZONTAL) {
            BlockPos flat = current.offset(direction);
            if (bounds.contains(flat) && safe(world, flat)) { out.add(flat); continue; }
            BlockPos up = flat.up();
            if (bounds.contains(up) && safe(world, up) && passable(world, current.up(2))) { out.add(up); continue; }
            for (int drop = 1; drop <= maxFall; drop++) {
                BlockPos down = flat.down(drop);
                if (!bounds.contains(down)) break;
                if (safe(world, down)) {
                    boolean clear = true;
                    for (int i = 0; i < drop; i++) if (!passable(world, flat.down(i))) { clear = false; break; }
                    if (clear) out.add(down);
                    break;
                }
            }
        }
        return out;
    }

    private boolean safe(ClientWorld world, BlockPos feet) {
        return IncrementalFarmScanner.isStandable(world, feet) && !hazard(world, feet) && !hazard(world, feet.up());
    }
    private boolean passable(ClientWorld world, BlockPos pos) {
        BlockState state = world.getBlockState(pos);
        return state.getCollisionShape(world, pos).isEmpty() && state.getFluidState().isEmpty() && !hazard(world, pos);
    }
    private boolean hazard(ClientWorld world, BlockPos pos) {
        BlockState state = world.getBlockState(pos);
        return state.getFluidState().isOf(Fluids.LAVA) || state.getFluidState().isOf(Fluids.FLOWING_LAVA)
            || state.isOf(Blocks.FIRE) || state.isOf(Blocks.SOUL_FIRE) || state.isOf(Blocks.CACTUS)
            || state.isOf(Blocks.MAGMA_BLOCK);
    }
    private BlockPos findStandable(ClientWorld world, BlockPos requested, Bounds bounds) {
        if (bounds.contains(requested) && safe(world, requested)) return requested;
        for (BlockPos mutable : BlockPos.iterateOutwards(requested, 2, 3, 2)) {
            BlockPos pos = mutable.toImmutable(); if (bounds.contains(pos) && safe(world, pos)) return pos;
        }
        return null;
    }
    private static double heuristic(BlockPos a, BlockPos b) {
        return Math.abs(a.getX() - b.getX()) + Math.abs(a.getZ() - b.getZ()) + Math.abs(a.getY() - b.getY()) * 1.25;
    }
    private static List<BlockPos> reconstruct(Node node) {
        List<BlockPos> out = new ArrayList<>(); for (Node n = node; n != null; n = n.parent) out.add(n.pos);
        Collections.reverse(out); return out;
    }
    private record Node(BlockPos pos, Node parent, double cost, double score) {}
    private record Bounds(int minX, int maxX, int minY, int maxY, int minZ, int maxZ) {
        static Bounds between(BlockPos a, BlockPos b, int maxDistance) {
            int h = Math.min(8, Math.max(4, maxDistance / 8));
            return new Bounds(Math.min(a.getX(), b.getX()) - h, Math.max(a.getX(), b.getX()) + h,
                Math.min(a.getY(), b.getY()) - 5, Math.max(a.getY(), b.getY()) + 5,
                Math.min(a.getZ(), b.getZ()) - h, Math.max(a.getZ(), b.getZ()) + h);
        }
        boolean contains(BlockPos p) { return p.getX() >= minX && p.getX() <= maxX && p.getY() >= minY
            && p.getY() <= maxY && p.getZ() >= minZ && p.getZ() <= maxZ; }
    }

    public record PathResult(boolean success, String reason, int length, BlockPos goal) {
        static PathResult success(int length, BlockPos goal) { return new PathResult(true, "", length, goal); }
        static PathResult failed(String reason) { return new PathResult(false, reason, 0, null); }
    }
    public enum FollowResult { MOVING, ARRIVED, BLOCKED, FAILED }
}
