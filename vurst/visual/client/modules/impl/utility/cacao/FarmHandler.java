package vurst.visual.client.modules.impl.utility.cacao;

import net.minecraft.block.BlockState;
import net.minecraft.item.Item;
import net.minecraft.util.math.BlockPos;

public interface FarmHandler {
    boolean isHarvestable(BlockState state);
    boolean canReplant(BlockState state);
    void harvest(BlockPos pos);
    void replant(BlockPos pos);
    Item getRequiredTool();
    Item getPlantingItem();
}
