package vurst.visual.client.modules.impl.utility.cacao;

import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

public final class HarvestController {
    private static final long TIMEOUT_MS = 4_000L;
    private final MinecraftClient client;
    private final CocoaFarmHandler handler;
    private BlockPos target;
    private boolean started;
    private long startedAt;

    public HarvestController(MinecraftClient client, CocoaFarmHandler handler) {
        this.client = client; this.handler = handler;
    }

    public Result tick(CocoaPlant plant, CacaoRegion region) {
        if (client.player == null || client.world == null || client.interactionManager == null || plant == null) {
            return Result.failed("игрок, мир или цель недоступны");
        }
        BlockPos pos = plant.position();
        if (!region.contains(pos)) return Result.failed("растение вышло за пределы области");
        if (!client.world.isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4)) return Result.failed("чанк растения выгружен");
        BlockState state = client.world.getBlockState(pos);
        if (!handler.isHarvestable(state)) { stop(); return Result.gone(); }
        if (!client.world.getBlockState(plant.jungleLog()).isIn(BlockTags.JUNGLE_LOGS)) {
            return Result.failed("опорный блок джунглевого дерева отсутствует");
        }
        if (!InteractionUtil.canReach(client, pos)) return Result.failed("какао вне дистанции взаимодействия");
        boolean aimed = InteractionUtil.face(client, Vec3d.ofCenter(pos), 18.0f, 14.0f);
        BlockHitResult hit = InteractionUtil.visibleHit(client, pos);
        if (!aimed || hit == null) return Result.aiming();
        if (target == null || !target.equals(pos)) { target = pos.toImmutable(); started = false; }
        if (!started) {
            if (!client.interactionManager.attackBlock(pos, hit.getSide())) return Result.failed("игра отклонила начало сбора");
            client.player.swingHand(Hand.MAIN_HAND); started = true; startedAt = System.currentTimeMillis();
            return Result.breaking();
        }
        if (System.currentTimeMillis() - startedAt > TIMEOUT_MS) { stop(); return Result.failed("тайм-аут сбора какао"); }
        client.interactionManager.updateBlockBreakingProgress(pos, hit.getSide());
        if ((client.player.age & 3) == 0) client.player.swingHand(Hand.MAIN_HAND);
        return Result.breaking();
    }

    public void stop() {
        if (client.interactionManager != null) client.interactionManager.cancelBlockBreaking();
        if (client.options != null) client.options.attackKey.setPressed(false);
        target = null; started = false; startedAt = 0L;
    }

    public record Result(Status status, String reason) {
        static Result aiming() { return new Result(Status.AIMING, ""); }
        static Result breaking() { return new Result(Status.BREAKING, ""); }
        static Result gone() { return new Result(Status.COMPLETE, ""); }
        static Result failed(String reason) { return new Result(Status.FAILED, reason); }
    }
    public enum Status { AIMING, BREAKING, COMPLETE, FAILED }
}
