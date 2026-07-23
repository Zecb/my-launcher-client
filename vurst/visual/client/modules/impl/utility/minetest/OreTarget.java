package vurst.visual.client.modules.impl.utility.minetest;

import net.minecraft.util.math.BlockPos;

public record OreTarget(BlockPos position, Type type, String registryId) {
    public enum Type {
        DIAMOND,
        GOLD,
        OTHER
    }

    public double squaredDistanceTo(double x, double y, double z) {
        return position.getSquaredDistance(x, y, z);
    }
}
