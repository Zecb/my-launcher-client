package vurst.visual.client.modules.impl.utility.autoapple;

import com.google.gson.JsonObject;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.MinecraftClient;
import net.minecraft.util.math.BlockPos;

public final class FarmAnchor {
    private final Map<String, Point> points = new HashMap<>();

    public void set(Key key, BlockPos pos) {
        if (key != null && pos != null) points.put(key.serialized(), new Point(pos.toImmutable(), key));
    }

    public Point get(Key key) { return key == null ? null : points.get(key.serialized()); }
    public void reset(Key key) { if (key != null) points.remove(key.serialized()); }
    public void clear() { points.clear(); }

    /** The active anchor used by the standalone farm module. */
    public static FarmAnchor of(BlockPos pos) {
        FarmAnchor anchor = new FarmAnchor();
        anchor.set(new Key("manual", "manual", "unknown"), pos);
        return anchor;
    }
    public BlockPos pos() { return points.values().stream().findFirst().map(Point::position).orElse(null); }
    public static FarmAnchor fromJson(JsonObject root) { FarmAnchor a = new FarmAnchor(); a.loadJson(root); return a; }

    public JsonObject toJson() {
        JsonObject root = new JsonObject();
        for (Map.Entry<String, Point> entry : points.entrySet()) root.add(entry.getKey(), entry.getValue().toJson());
        return root;
    }

    public void loadJson(JsonObject root) {
        clear();
        if (root == null) return;
        for (Map.Entry<String, com.google.gson.JsonElement> entry : root.entrySet()) {
            try { points.put(entry.getKey(), Point.fromJson(entry.getValue().getAsJsonObject())); }
            catch (RuntimeException ignored) { }
        }
    }

    public static Key currentKey(MinecraftClient client) {
        if (client == null || client.world == null) return null;
        String dimension = client.world.getRegistryKey().getValue().toString();
        String address = client.getNetworkHandler() != null && client.getNetworkHandler().getServerInfo() != null
            ? client.getNetworkHandler().getServerInfo().address.toLowerCase(Locale.ROOT) : "singleplayer";
        String world = address;
        if (client.getServer() != null && client.getServer().getSaveProperties() != null) {
            world = client.getServer().getSaveProperties().getLevelName();
        }
        return new Key(address, world, dimension);
    }

    public record Key(String serverAddress, String worldIdentifier, String dimension) {
        public String serialized() { return serverAddress + "|" + worldIdentifier + "|" + dimension; }
    }

    public record Point(BlockPos position, Key key) {
        public boolean matches(Key other) { return key.equals(other); }
        private JsonObject toJson() {
            JsonObject out = new JsonObject();
            out.addProperty("x", position.getX()); out.addProperty("y", position.getY()); out.addProperty("z", position.getZ());
            out.addProperty("serverAddress", key.serverAddress()); out.addProperty("worldIdentifier", key.worldIdentifier());
            out.addProperty("dimension", key.dimension());
            return out;
        }
        private static Point fromJson(JsonObject in) {
            Key key = new Key(in.get("serverAddress").getAsString(), in.get("worldIdentifier").getAsString(),
                in.get("dimension").getAsString());
            return new Point(new BlockPos(in.get("x").getAsInt(), in.get("y").getAsInt(), in.get("z").getAsInt()), key);
        }
    }
}
