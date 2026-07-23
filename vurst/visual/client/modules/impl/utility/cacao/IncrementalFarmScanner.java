package vurst.visual.client.modules.impl.utility.cacao;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.block.BarrelBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ChestBlock;
import net.minecraft.block.CocoaBlock;
import net.minecraft.block.ShulkerBoxBlock;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.inventory.Inventory;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

/** Walks a linear cursor through the cuboid; no tick scans more than the configured budget. */
public final class IncrementalFarmScanner {
    private final CocoaFarmHandler handler;
    private final List<CocoaPlant> mature = new ArrayList<>();
    private final List<CocoaPlant> all = new ArrayList<>();
    private final List<StorageTarget> storages = new ArrayList<>();
    private final List<BlockPos> jungleLogs = new ArrayList<>();
    private long cursor;
    private boolean complete;

    public IncrementalFarmScanner(CocoaFarmHandler handler) { this.handler = handler; }

    public void reset() {
        mature.clear(); all.clear(); storages.clear(); jungleLogs.clear(); cursor = 0L; complete = false;
    }

    public int scanTick(ClientWorld world, CacaoRegion region, CacaoSettings settings, Vec3d playerPos, int budget) {
        if (world == null || !region.isComplete() || complete) return 0;
        int checked = 0;
        while (checked < budget && cursor < region.volume()) {
            BlockPos pos = positionAt(region, cursor++);
            checked++;
            if (!world.isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4)) continue;
            BlockState state = world.getBlockState(pos);
            if (state.isIn(BlockTags.JUNGLE_LOGS)) jungleLogs.add(pos.toImmutable());
            if (state.isOf(Blocks.COCOA)) scanCocoa(world, pos, state);
            StorageTarget storage = scanStorage(world, pos, state, settings, playerPos);
            if (storage != null) storages.add(storage);
        }
        complete = cursor >= region.volume();
        return checked;
    }

    public CacaoScanSnapshot snapshot() {
        return new CacaoScanSnapshot(List.copyOf(mature), List.copyOf(all), List.copyOf(storages),
            List.copyOf(jungleLogs), complete);
    }

    private void scanCocoa(ClientWorld world, BlockPos pos, BlockState state) {
        Direction facing = state.get(CocoaBlock.FACING);
        Direction attachedSide = facing;
        BlockPos support = pos.offset(attachedSide);
        int age = state.get(CocoaBlock.AGE);
        boolean validSupport = world.getBlockState(support).isIn(BlockTags.JUNGLE_LOGS);
        // Vanilla stores the direction from cocoa to its supporting jungle log. The fallback
        // also handles migrated/custom farm states while still requiring a legal jungle-log tag.
        if (!validSupport) {
            for (Direction direction : Direction.Type.HORIZONTAL) {
                BlockPos candidate = pos.offset(direction);
                if (!world.getBlockState(candidate).isIn(BlockTags.JUNGLE_LOGS)) continue;
                attachedSide = direction;
                support = candidate;
                validSupport = true;
                break;
            }
        }
        boolean approachable = validSupport && hasStandingPlace(world, pos, 4);
        CocoaPlant plant = new CocoaPlant(pos.toImmutable(), attachedSide, age, support.toImmutable(),
            approachable, approachable, CocoaPlant.PlantingState.PRESENT);
        all.add(plant);
        if (handler.isHarvestable(state) && validSupport) mature.add(plant);
    }

    private StorageTarget scanStorage(ClientWorld world, BlockPos pos, BlockState state,
                                      CacaoSettings settings, Vec3d playerPos) {
        Block block = state.getBlock();
        StorageTarget.Type type;
        if (block instanceof ChestBlock) {
            if (!world.getBlockState(pos.up()).getCollisionShape(world, pos.up()).isEmpty()) return null;
            BlockPos otherHalf = adjacentChest(world, pos, block);
            if (otherHalf != null && !world.getBlockState(otherHalf.up()).getCollisionShape(world, otherHalf.up()).isEmpty()) return null;
            type = otherHalf != null ? StorageTarget.Type.DOUBLE_CHEST : StorageTarget.Type.CHEST;
        } else if (block instanceof BarrelBlock && settings.allowBarrels.isEnabled()) {
            type = StorageTarget.Type.BARREL;
        } else if (block instanceof ShulkerBoxBlock && settings.allowShulkerBoxes.isEnabled()) {
            type = StorageTarget.Type.SHULKER;
        } else return null;
        BlockEntity entity = world.getBlockEntity(pos);
        int free = entity instanceof Inventory inventory ? freeSlots(inventory) : 1;
        boolean accessible = hasStandingPlace(world, pos, 4);
        return new StorageTarget(pos.toImmutable(), type, free, playerPos.squaredDistanceTo(Vec3d.ofCenter(pos)), accessible, false);
    }

    private static BlockPos adjacentChest(ClientWorld world, BlockPos pos, Block block) {
        for (Direction direction : Direction.Type.HORIZONTAL) {
            BlockPos candidate = pos.offset(direction);
            if (world.getBlockState(candidate).isOf(block)) return candidate;
        }
        return null;
    }

    private static int freeSlots(Inventory inventory) {
        int free = 0;
        for (int i = 0; i < inventory.size(); i++) {
            ItemStack stack = inventory.getStack(i);
            if (stack.isEmpty() || stack.getCount() < stack.getMaxCount()) free++;
        }
        return free;
    }

    public static boolean hasStandingPlace(ClientWorld world, BlockPos target, int radius) {
        for (BlockPos mutable : BlockPos.iterateOutwards(target, radius, 3, radius)) {
            BlockPos feet = mutable.toImmutable();
            if (feet.getSquaredDistance(target) > radius * radius + 6) continue;
            if (isStandable(world, feet)) return true;
        }
        return false;
    }

    public static boolean isStandable(ClientWorld world, BlockPos feet) {
        if (!world.isChunkLoaded(feet.getX() >> 4, feet.getZ() >> 4)) return false;
        BlockState body = world.getBlockState(feet), head = world.getBlockState(feet.up()), floor = world.getBlockState(feet.down());
        return body.getCollisionShape(world, feet).isEmpty() && body.getFluidState().isEmpty()
            && head.getCollisionShape(world, feet.up()).isEmpty() && head.getFluidState().isEmpty()
            && !floor.getCollisionShape(world, feet.down()).isEmpty() && floor.getFluidState().isEmpty()
            && !floor.isOf(Blocks.MAGMA_BLOCK) && !floor.isOf(Blocks.CACTUS) && !floor.isOf(Blocks.FIRE)
            && !floor.isOf(Blocks.SOUL_FIRE);
    }

    private static BlockPos positionAt(CacaoRegion region, long index) {
        int sx = region.sizeX(), sz = region.sizeZ();
        int x = (int) (index % sx);
        long rest = index / sx;
        int z = (int) (rest % sz);
        int y = (int) (rest / sz);
        return new BlockPos(region.minX() + x, region.minY() + y, region.minZ() + z);
    }
}
