package vurst.visual.client.modules.impl.utility.cacao;

import net.minecraft.block.BarrelBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.ChestBlock;
import net.minecraft.block.ShulkerBoxBlock;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.client.MinecraftClient;
import net.minecraft.inventory.Inventory;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

public final class StorageScanner {
    private StorageScanner() {}

    public static StorageTarget inspect(MinecraftClient client, BlockPos pos, CacaoSettings settings, boolean manual) {
        if (client.player == null || client.world == null || pos == null
            || !client.world.isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4)) return null;
        BlockState state = client.world.getBlockState(pos);
        Block block = state.getBlock();
        StorageTarget.Type type;
        if (block instanceof ChestBlock) {
            if (!client.world.getBlockState(pos.up()).getCollisionShape(client.world, pos.up()).isEmpty()) return null;
            BlockPos otherHalf = adjacentChest(client, pos, block);
            if (otherHalf != null && !client.world.getBlockState(otherHalf.up()).getCollisionShape(client.world, otherHalf.up()).isEmpty()) return null;
            type = otherHalf != null ? StorageTarget.Type.DOUBLE_CHEST : StorageTarget.Type.CHEST;
        } else if (block instanceof BarrelBlock && settings.allowBarrels.isEnabled()) type = StorageTarget.Type.BARREL;
        else if (block instanceof ShulkerBoxBlock && settings.allowShulkerBoxes.isEnabled()) type = StorageTarget.Type.SHULKER;
        else return null;
        BlockEntity blockEntity = client.world.getBlockEntity(pos);
        int free = blockEntity instanceof Inventory inventory ? freeSlots(inventory) : 1;
        boolean accessible = IncrementalFarmScanner.hasStandingPlace(client.world, pos, 4);
        return new StorageTarget(pos.toImmutable(), type, free,
            client.player.getPos().squaredDistanceTo(Vec3d.ofCenter(pos)), accessible, manual);
    }

    private static BlockPos adjacentChest(MinecraftClient client, BlockPos pos, Block block) {
        for (Direction direction : Direction.Type.HORIZONTAL) {
            BlockPos candidate = pos.offset(direction);
            if (client.world.getBlockState(candidate).isOf(block)) return candidate;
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
}
