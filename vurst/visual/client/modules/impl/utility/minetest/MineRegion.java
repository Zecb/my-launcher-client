package vurst.visual.client.modules.impl.utility.minetest;

import net.minecraft.util.math.BlockPos;

import java.util.Objects;

public final class MineRegion {
    private Point post1;
    private Point post2;

    public Point post1() {
        return post1;
    }

    public Point post2() {
        return post2;
    }

    public void setPost1(Point point) {
        this.post1 = point;
    }

    public void setPost2(Point point) {
        this.post2 = point;
    }

    public boolean isComplete() {
        return post1 != null && post2 != null;
    }

    public boolean isSameDimension() {
        return isComplete() && Objects.equals(post1.dimension(), post2.dimension());
    }

    public int minX() { return Math.min(post1.x(), post2.x()); }
    public int maxX() { return Math.max(post1.x(), post2.x()); }
    public int minY() { return Math.min(post1.y(), post2.y()); }
    public int maxY() { return Math.max(post1.y(), post2.y()); }
    public int minZ() { return Math.min(post1.z(), post2.z()); }
    public int maxZ() { return Math.max(post1.z(), post2.z()); }

    public long volume() {
        if (!isComplete()) return 0L;
        long x = (long) maxX() - minX() + 1L;
        long y = (long) maxY() - minY() + 1L;
        long z = (long) maxZ() - minZ() + 1L;
        if (x > Long.MAX_VALUE / y || x * y > Long.MAX_VALUE / z) return Long.MAX_VALUE;
        return x * y * z;
    }

    public boolean contains(BlockPos pos) {
        return isComplete()
            && pos.getX() >= minX() && pos.getX() <= maxX()
            && pos.getY() >= minY() && pos.getY() <= maxY()
            && pos.getZ() >= minZ() && pos.getZ() <= maxZ();
    }

    public String dimension() {
        return isComplete() && isSameDimension() ? post1.dimension() : null;
    }

    public String serverId() {
        if (post1 != null && post1.serverId() != null && !post1.serverId().isBlank()) return post1.serverId();
        return post2 == null ? null : post2.serverId();
    }

    public void clear() {
        post1 = null;
        post2 = null;
    }

    public String boundsText() {
        if (!isComplete()) return "не задана";
        return "[" + minX() + ", " + minY() + ", " + minZ() + "]..["
            + maxX() + ", " + maxY() + ", " + maxZ() + "] (" + post1.dimension() + ")";
    }

    public record Point(int x, int y, int z, String dimension, String serverId) {
        public BlockPos blockPos() {
            return new BlockPos(x, y, z);
        }

        public String coordinates() {
            return x + ", " + y + ", " + z;
        }
    }
}
