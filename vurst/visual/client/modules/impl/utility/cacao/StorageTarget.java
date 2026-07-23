package vurst.visual.client.modules.impl.utility.cacao;

import net.minecraft.util.math.BlockPos;

public record StorageTarget(BlockPos position, Type type, int freeSlots, double distanceSquared,
                            boolean accessible, boolean manuallySelected) {
    public enum Type { CHEST, DOUBLE_CHEST, BARREL, SHULKER }
}
