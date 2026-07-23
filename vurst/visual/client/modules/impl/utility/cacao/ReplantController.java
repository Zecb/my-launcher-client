package vurst.visual.client.modules.impl.utility.cacao;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.item.Items;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

public final class ReplantController {
    private static final long RETRY_DELAY_MS = 450L;
    private final MinecraftClient client;
    private int attempts;
    private long lastAttemptAt;
    private long aimingStartedAt;
    private BlockPos target;

    public ReplantController(MinecraftClient client) { this.client = client; }

    public Result tick(CocoaPlant plant, CacaoRegion region, int maxAttempts) {
        if (client.player == null || client.world == null || client.interactionManager == null || plant == null) {
            return Result.failed("игрок, мир или посадка недоступны");
        }
        if (target == null || !target.equals(plant.position())) {
            target = plant.position(); attempts = 0; lastAttemptAt = 0L; aimingStartedAt = System.currentTimeMillis();
        }
        if (!region.contains(target)) return Result.failed("место посадки вне рабочей области");
        BlockState current = client.world.getBlockState(target);
        if (current.isOf(Blocks.COCOA)) { reset(); return Result.complete(); }
        if (!current.isAir()) return Result.failed("место посадки занято другим блоком");
        if (!client.world.getBlockState(plant.jungleLog()).isIn(BlockTags.JUNGLE_LOGS)) return Result.failed("блок джунглевого дерева исчез");
        if (!client.player.getMainHandStack().isOf(Items.COCOA_BEANS)) return Result.failed("какао-бобы не выбраны");
        if (!InteractionUtil.canReach(client, plant.jungleLog())) return Result.failed("бревно вне дистанции посадки");
        Direction clickedFace = plant.attachedSide().getOpposite();
        Vec3d point = Vec3d.ofCenter(plant.jungleLog()).add(Vec3d.of(clickedFace.getVector()).multiply(0.5));
        boolean aimed = InteractionUtil.face(client, point, 18.0f, 14.0f);
        BlockHitResult visible = InteractionUtil.visibleHit(client, plant.jungleLog(), point);
        if (!aimed || visible == null || visible.getSide() != clickedFace) {
            if (System.currentTimeMillis() - aimingStartedAt > 4_000L) {
                return Result.failed("нужная боковая грань бревна не видна с текущей позиции");
            }
            return Result.waiting();
        }
        if (attempts >= maxAttempts) return Result.failed("сервер не подтвердил посадку после " + attempts + " попыток");
        if (System.currentTimeMillis() - lastAttemptAt < RETRY_DELAY_MS) return Result.waiting();
        BlockHitResult hit = new BlockHitResult(point, clickedFace, plant.jungleLog(), false);
        ActionResult result = client.interactionManager.interactBlock(client.player, Hand.MAIN_HAND, hit);
        attempts++; lastAttemptAt = System.currentTimeMillis();
        if (result.isAccepted()) client.player.swingHand(Hand.MAIN_HAND);
        return Result.waiting();
    }

    public void reset() { attempts = 0; lastAttemptAt = 0L; aimingStartedAt = 0L; target = null; }
    public record Result(Status status, String reason) {
        static Result waiting() { return new Result(Status.WAITING, ""); }
        static Result complete() { return new Result(Status.COMPLETE, ""); }
        static Result failed(String reason) { return new Result(Status.FAILED, reason); }
    }
    public enum Status { WAITING, COMPLETE, FAILED }
}
