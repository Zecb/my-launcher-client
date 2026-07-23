package vurst.visual.client.modules.impl.utility.minetest;

import net.minecraft.block.BlockState;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.registry.Registries;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public final class OreScanner {
    private final Map<Long, OreTarget> candidates = new LinkedHashMap<>();
    private final List<ChunkCursor> chunks = new ArrayList<>();
    private int schedulerIndex;
    private long checkedBlocks;
    private int loadedChunks;

    public void reset(MineRegion region) {
        candidates.clear();
        chunks.clear();
        schedulerIndex = 0;
        checkedBlocks = 0L;
        loadedChunks = 0;
        if (region == null || !region.isComplete()) return;
        int minChunkX = Math.floorDiv(region.minX(), 16);
        int maxChunkX = Math.floorDiv(region.maxX(), 16);
        int minChunkZ = Math.floorDiv(region.minZ(), 16);
        int maxChunkZ = Math.floorDiv(region.maxZ(), 16);
        boolean reverse = false;
        for (int chunkZ = minChunkZ; chunkZ <= maxChunkZ; chunkZ++) {
            if (!reverse) {
                for (int chunkX = minChunkX; chunkX <= maxChunkX; chunkX++) chunks.add(new ChunkCursor(chunkX, chunkZ, region));
            } else {
                for (int chunkX = maxChunkX; chunkX >= minChunkX; chunkX--) chunks.add(new ChunkCursor(chunkX, chunkZ, region));
            }
            reverse = !reverse;
        }
    }

    public int scanTick(ClientWorld world, MineRegion region, int budget,
                        boolean diamonds, boolean gold, boolean netherGold) {
        if (world == null || region == null || chunks.isEmpty() || budget <= 0) return 0;
        pruneInvalid(world, region, diamonds, gold, netherGold);
        int checkedThisTick = 0;
        int visitedWithoutWork = 0;
        while (checkedThisTick < budget && visitedWithoutWork < chunks.size()) {
            if (schedulerIndex >= chunks.size()) schedulerIndex = 0;
            ChunkCursor cursor = chunks.get(schedulerIndex++);
            if (cursor.done || !world.isChunkLoaded(cursor.chunkX, cursor.chunkZ)) {
                visitedWithoutWork++;
                continue;
            }
            visitedWithoutWork = 0;
            if (!cursor.countedLoaded) {
                cursor.countedLoaded = true;
                loadedChunks++;
            }
            BlockPos pos = cursor.next();
            if (pos == null) continue;
            checkedThisTick++;
            checkedBlocks++;
            BlockState state = world.getBlockState(pos);
            OreTarget.Type type = classify(state, diamonds, gold, netherGold);
            if (type != null) {
                String id = Registries.BLOCK.getId(state.getBlock()).toString();
                candidates.put(pos.asLong(), new OreTarget(pos.toImmutable(), type, id));
            }
        }
        return checkedThisTick;
    }

    public Optional<BlockPos> nextChunkWaypoint(ClientWorld world, MineRegion region, int preferredY) {
        if (world == null || region == null) return Optional.empty();
        for (ChunkCursor cursor : chunks) {
            if (cursor.done || world.isChunkLoaded(cursor.chunkX, cursor.chunkZ)) continue;
            int x = Math.max(region.minX(), Math.min(region.maxX(), cursor.chunkX * 16 + 8));
            int z = Math.max(region.minZ(), Math.min(region.maxZ(), cursor.chunkZ * 16 + 8));
            int y = Math.max(region.minY(), Math.min(region.maxY(), preferredY));
            return Optional.of(new BlockPos(x, y, z));
        }
        return Optional.empty();
    }

    public boolean hasPendingLoadedWork(ClientWorld world) {
        for (ChunkCursor cursor : chunks) {
            if (!cursor.done && world.isChunkLoaded(cursor.chunkX, cursor.chunkZ)) return true;
        }
        return false;
    }

    public boolean isComplete() {
        return chunks.stream().allMatch(cursor -> cursor.done);
    }

    public Collection<OreTarget> candidates() {
        return List.copyOf(candidates.values());
    }

    public void remove(BlockPos pos) {
        if (pos != null) candidates.remove(pos.asLong());
    }

    public void markChunkUnavailable(BlockPos waypoint) {
        if (waypoint == null) return;
        int chunkX = waypoint.getX() >> 4;
        int chunkZ = waypoint.getZ() >> 4;
        for (ChunkCursor cursor : chunks) {
            if (cursor.chunkX == chunkX && cursor.chunkZ == chunkZ) {
                cursor.done = true;
                return;
            }
        }
    }

    public long checkedBlocks() { return checkedBlocks; }
    public int loadedChunks() { return loadedChunks; }
    public long diamondCandidates() { return candidates.values().stream().filter(t -> t.type() == OreTarget.Type.DIAMOND).count(); }
    public long goldCandidates() { return candidates.values().stream().filter(t -> t.type() == OreTarget.Type.GOLD).count(); }

    public static boolean isConfiguredOre(BlockState state, boolean diamonds, boolean gold, boolean netherGold) {
        return classify(state, diamonds, gold, netherGold) != null;
    }

    private static OreTarget.Type classify(BlockState state, boolean diamonds, boolean gold, boolean netherGold) {
        String id = Registries.BLOCK.getId(state.getBlock()).toString();
        if (diamonds && (id.equals("minecraft:diamond_ore") || id.equals("minecraft:deepslate_diamond_ore"))) {
            return OreTarget.Type.DIAMOND;
        }
        if (gold && (id.equals("minecraft:gold_ore") || id.equals("minecraft:deepslate_gold_ore")
            || netherGold && id.equals("minecraft:nether_gold_ore"))) return OreTarget.Type.GOLD;
        return null;
    }

    private void pruneInvalid(ClientWorld world, MineRegion region, boolean diamonds, boolean gold, boolean netherGold) {
        candidates.values().removeIf(target -> !region.contains(target.position())
            || !world.isChunkLoaded(target.position().getX() >> 4, target.position().getZ() >> 4)
            || !isConfiguredOre(world.getBlockState(target.position()), diamonds, gold, netherGold));
    }

    private static final class ChunkCursor {
        private final int chunkX;
        private final int chunkZ;
        private final int minX;
        private final int maxX;
        private final int minY;
        private final int maxY;
        private final int minZ;
        private final int maxZ;
        private final long sizeX;
        private final long sizeY;
        private final long total;
        private long index;
        private boolean done;
        private boolean countedLoaded;

        private ChunkCursor(int chunkX, int chunkZ, MineRegion region) {
            this.chunkX = chunkX;
            this.chunkZ = chunkZ;
            this.minX = Math.max(region.minX(), chunkX * 16);
            this.maxX = Math.min(region.maxX(), chunkX * 16 + 15);
            this.minY = region.minY();
            this.maxY = region.maxY();
            this.minZ = Math.max(region.minZ(), chunkZ * 16);
            this.maxZ = Math.min(region.maxZ(), chunkZ * 16 + 15);
            this.sizeX = (long) maxX - minX + 1L;
            this.sizeY = (long) maxY - minY + 1L;
            this.total = sizeX * sizeY * ((long) maxZ - minZ + 1L);
        }

        private BlockPos next() {
            if (done) return null;
            if (index >= total) {
                done = true;
                return null;
            }
            long value = index++;
            int x = minX + (int) (value % sizeX);
            value /= sizeX;
            int y = minY + (int) (value % sizeY);
            int z = minZ + (int) (value / sizeY);
            if (index >= total) done = true;
            return new BlockPos(x, y, z);
        }
    }
}
