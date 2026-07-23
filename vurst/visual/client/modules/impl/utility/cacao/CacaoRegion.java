package vurst.visual.client.modules.impl.utility.cacao;

import com.google.gson.JsonObject;
import net.minecraft.util.math.BlockPos;

public final class CacaoRegion {
    private Point pos1;
    private Point pos2;

    public Point pos1() { return pos1; }
    public Point pos2() { return pos2; }
    public void setPos1(Point point) { pos1 = point; }
    public void setPos2(Point point) { pos2 = point; }
    public boolean isComplete() { return pos1 != null && pos2 != null; }
    public void clear() { pos1 = null; pos2 = null; }

    public boolean matches(ProfileKey key) {
        return isComplete() && pos1.key().equals(key) && pos2.key().equals(key);
    }

    public int minX() { return Math.min(pos1.x(), pos2.x()); }
    public int minY() { return Math.min(pos1.y(), pos2.y()); }
    public int minZ() { return Math.min(pos1.z(), pos2.z()); }
    public int maxX() { return Math.max(pos1.x(), pos2.x()); }
    public int maxY() { return Math.max(pos1.y(), pos2.y()); }
    public int maxZ() { return Math.max(pos1.z(), pos2.z()); }
    public int sizeX() { return isComplete() ? maxX() - minX() + 1 : 0; }
    public int sizeY() { return isComplete() ? maxY() - minY() + 1 : 0; }
    public int sizeZ() { return isComplete() ? maxZ() - minZ() + 1 : 0; }
    public long volume() { return isComplete() ? (long) sizeX() * sizeY() * sizeZ() : 0L; }
    public long chunkCount() {
        if (!isComplete()) return 0L;
        long x = (long) Math.floorDiv(maxX(), 16) - Math.floorDiv(minX(), 16) + 1L;
        long z = (long) Math.floorDiv(maxZ(), 16) - Math.floorDiv(minZ(), 16) + 1L;
        return x * z;
    }
    public boolean contains(BlockPos pos) {
        return isComplete() && pos.getX() >= minX() && pos.getX() <= maxX()
            && pos.getY() >= minY() && pos.getY() <= maxY()
            && pos.getZ() >= minZ() && pos.getZ() <= maxZ();
    }
    public BlockPos clamp(BlockPos pos) {
        return new BlockPos(Math.max(minX(), Math.min(maxX(), pos.getX())),
            Math.max(minY(), Math.min(maxY(), pos.getY())),
            Math.max(minZ(), Math.min(maxZ(), pos.getZ())));
    }
    public String dimensionsText() { return sizeX() + " x " + sizeY() + " x " + sizeZ(); }

    public JsonObject toJson() {
        JsonObject out = new JsonObject();
        if (pos1 != null) out.add("pos1", pos1.toJson());
        if (pos2 != null) out.add("pos2", pos2.toJson());
        return out;
    }

    public void fromJson(JsonObject object) {
        clear();
        if (object == null) return;
        if (object.has("pos1")) pos1 = Point.fromJson(object.getAsJsonObject("pos1"));
        if (object.has("pos2")) pos2 = Point.fromJson(object.getAsJsonObject("pos2"));
    }

    public record ProfileKey(String serverAddress, String worldIdentifier, String dimension) {
        public String serialized() { return serverAddress + "|" + worldIdentifier + "|" + dimension; }
    }

    public record Point(int x, int y, int z, ProfileKey key) {
        public BlockPos blockPos() { return new BlockPos(x, y, z); }
        public String coordinates() { return x + ", " + y + ", " + z; }
        JsonObject toJson() {
            JsonObject out = new JsonObject();
            out.addProperty("x", x); out.addProperty("y", y); out.addProperty("z", z);
            out.addProperty("serverAddress", key.serverAddress());
            out.addProperty("worldIdentifier", key.worldIdentifier());
            out.addProperty("dimension", key.dimension());
            return out;
        }
        static Point fromJson(JsonObject in) {
            ProfileKey key = new ProfileKey(in.get("serverAddress").getAsString(),
                in.get("worldIdentifier").getAsString(), in.get("dimension").getAsString());
            return new Point(in.get("x").getAsInt(), in.get("y").getAsInt(), in.get("z").getAsInt(), key);
        }
    }
}
