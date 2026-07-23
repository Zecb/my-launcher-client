package vurst.visual.client.modules.impl.utility.cacao;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.util.math.BlockPos;

/** Coordinates are keyed by server, world and dimension, so profiles cannot bleed across worlds. */
public final class CacaoProfileStore {
    private final Map<String, Profile> profiles = new HashMap<>();

    public Profile getOrCreate(CacaoRegion.ProfileKey key) {
        return profiles.computeIfAbsent(key.serialized(), ignored -> new Profile(key, new CacaoRegion(), null));
    }
    public Profile get(CacaoRegion.ProfileKey key) { return profiles.get(key.serialized()); }
    public void clear(CacaoRegion.ProfileKey key) { profiles.remove(key.serialized()); }

    public JsonObject toJson() {
        JsonObject root = new JsonObject();
        for (Map.Entry<String, Profile> entry : profiles.entrySet()) {
            JsonObject value = new JsonObject();
            value.addProperty("serverAddress", entry.getValue().key.serverAddress());
            value.addProperty("worldIdentifier", entry.getValue().key.worldIdentifier());
            value.addProperty("dimension", entry.getValue().key.dimension());
            value.add("region", entry.getValue().region.toJson());
            if (entry.getValue().manualChest != null) value.addProperty("manualChest", entry.getValue().manualChest.asLong());
            root.add(entry.getKey(), value);
        }
        return root;
    }

    public void fromJson(JsonObject root) {
        profiles.clear();
        if (root == null) return;
        for (Map.Entry<String, JsonElement> entry : root.entrySet()) {
            try {
                JsonObject value = entry.getValue().getAsJsonObject();
                CacaoRegion.ProfileKey key = new CacaoRegion.ProfileKey(value.get("serverAddress").getAsString(),
                    value.get("worldIdentifier").getAsString(), value.get("dimension").getAsString());
                CacaoRegion region = new CacaoRegion();
                region.fromJson(value.getAsJsonObject("region"));
                BlockPos chest = value.has("manualChest") ? BlockPos.fromLong(value.get("manualChest").getAsLong()) : null;
                profiles.put(key.serialized(), new Profile(key, region, chest));
            } catch (RuntimeException ignored) { }
        }
    }

    public static final class Profile {
        private final CacaoRegion.ProfileKey key;
        private final CacaoRegion region;
        private BlockPos manualChest;
        Profile(CacaoRegion.ProfileKey key, CacaoRegion region, BlockPos manualChest) {
            this.key = key; this.region = region; this.manualChest = manualChest;
        }
        public CacaoRegion.ProfileKey key() { return key; }
        public CacaoRegion region() { return region; }
        public BlockPos manualChest() { return manualChest; }
        public void setManualChest(BlockPos pos) { manualChest = pos == null ? null : pos.toImmutable(); }
    }
}
