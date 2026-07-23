package vurst.visual.client.modules.impl.utility.cacao;

import net.minecraft.block.BlockState;
import net.minecraft.block.CocoaBlock;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

/** Cocoa-specific rules; the bot keeps navigation and inventory logic crop-agnostic. */
public final class CocoaFarmHandler implements FarmHandler {
    private final MinecraftClient client;

    public CocoaFarmHandler(MinecraftClient client) { this.client = client; }

    @Override
    public boolean isHarvestable(BlockState state) {
        return state.isOf(Blocks.COCOA) && CocoaAgePolicy.isMature(state.get(CocoaBlock.AGE), CocoaBlock.MAX_AGE);
    }

    @Override
    public boolean canReplant(BlockState state) { return state.isAir(); }

    @Override
    public void harvest(BlockPos pos) {
        if (client.player == null || client.interactionManager == null || client.world == null) return;
        BlockState state = client.world.getBlockState(pos);
        if (!isHarvestable(state)) return;
        Direction side = directionToward(pos);
        client.interactionManager.attackBlock(pos, side);
        client.player.swingHand(Hand.MAIN_HAND);
    }

    @Override
    public void replant(BlockPos pos) {
        if (client.player == null || client.interactionManager == null || client.world == null) return;
        for (Direction fromCocoaToLog : Direction.Type.HORIZONTAL) {
            BlockPos log = pos.offset(fromCocoaToLog);
            if (!client.world.getBlockState(log).isIn(BlockTags.JUNGLE_LOGS)) continue;
            Direction clickedFace = fromCocoaToLog.getOpposite();
            Vec3d hit = Vec3d.ofCenter(log).add(Vec3d.of(clickedFace.getVector()).multiply(0.5));
            client.interactionManager.interactBlock(client.player, Hand.MAIN_HAND,
                new BlockHitResult(hit, clickedFace, log, false));
            client.player.swingHand(Hand.MAIN_HAND);
            return;
        }
    }

    @Override public Item getRequiredTool() { return Items.WOODEN_AXE; }
    @Override public Item getPlantingItem() { return Items.COCOA_BEANS; }

    private Direction directionToward(BlockPos pos) {
        Vec3d delta = Vec3d.ofCenter(pos).subtract(client.player.getEyePos());
        return Direction.getFacing(delta.x, delta.y, delta.z);
    }
}
