package vurst.visual.client.modules.impl.utility.cacao;

import java.util.Comparator;
import java.util.List;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.ItemEntity;
import net.minecraft.item.Items;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;

public final class DropCollector {
    private final MinecraftClient client;
    private long startedAt;

    public DropCollector(MinecraftClient client) { this.client = client; }
    public void begin() { startedAt = System.currentTimeMillis(); }
    public boolean timedOut(long timeoutMs) { return startedAt != 0L && System.currentTimeMillis() - startedAt >= timeoutMs; }

    public ItemEntity nearest(CacaoRegion region, double radius) {
        if (client.player == null || client.world == null || !region.isComplete()) return null;
        Box search = client.player.getBoundingBox().expand(radius);
        List<ItemEntity> entities = client.world.getEntitiesByClass(ItemEntity.class, search,
            entity -> entity.isAlive() && entity.getStack().isOf(Items.COCOA_BEANS)
                && region.contains(BlockPos.ofFloored(entity.getPos())));
        return entities.stream().min(Comparator.comparingDouble(e -> e.squaredDistanceTo(client.player))).orElse(null);
    }

    public void reset() { startedAt = 0L; }
}
