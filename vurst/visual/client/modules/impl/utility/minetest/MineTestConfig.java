package vurst.visual.client.modules.impl.utility.minetest;

import com.google.gson.JsonObject;

import java.util.List;

public final class MineTestConfig {
    public static final String DATA_KEY = "MineTestData";
    public static final List<Integer> ANARCHIES = List.of(
        101, 102, 103, 104, 105, 106, 107, 108, 109, 110, 111, 112, 113, 114, 115,
        201, 202, 203, 204, 205, 206, 207, 208, 209, 210,
        301, 302, 303, 304, 305, 306, 307, 308
    );

    private MineTestConfig() {}

    public static void saveRegion(JsonObject moduleObject, MineRegion region) {
        JsonObject data = new JsonObject();
        if (region.post1() != null) data.add("post1", savePoint(region.post1()));
        if (region.post2() != null) data.add("post2", savePoint(region.post2()));
        moduleObject.add(DATA_KEY, data);
    }

    public static void loadRegion(JsonObject moduleObject, MineRegion region) {
        if (moduleObject == null || !moduleObject.has(DATA_KEY)) return;
        JsonObject data = moduleObject.getAsJsonObject(DATA_KEY);
        region.setPost1(readPoint(data, "post1"));
        region.setPost2(readPoint(data, "post2"));
    }

    private static JsonObject savePoint(MineRegion.Point point) {
        JsonObject value = new JsonObject();
        value.addProperty("x", point.x());
        value.addProperty("y", point.y());
        value.addProperty("z", point.z());
        value.addProperty("dimension", point.dimension());
        if (point.serverId() != null) value.addProperty("server", point.serverId());
        return value;
    }

    private static MineRegion.Point readPoint(JsonObject data, String name) {
        if (data == null || !data.has(name)) return null;
        try {
            JsonObject point = data.getAsJsonObject(name);
            String server = point.has("server") ? point.get("server").getAsString() : null;
            return new MineRegion.Point(
                point.get("x").getAsInt(), point.get("y").getAsInt(), point.get("z").getAsInt(),
                point.get("dimension").getAsString(), server
            );
        } catch (RuntimeException ignored) {
            return null;
        }
    }
}
