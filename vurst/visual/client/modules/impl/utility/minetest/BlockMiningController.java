package vurst.visual.client.modules.impl.utility.minetest;

import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.fluid.Fluids;
import net.minecraft.item.ItemStack;
import net.minecraft.item.PickaxeItem;
import net.minecraft.registry.Registries;
import net.minecraft.screen.slot.Slot;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

import java.util.Locale;

public final class BlockMiningController {
    private static final long MINING_TIMEOUT_MS = 20_000L;
    private final MinecraftClient client;
    private BlockPos target;
    private Direction face = Direction.UP;
    private boolean started;
    private long startedAt;
    private int selectedInventorySlot = -1;

    public BlockMiningController(MinecraftClient client) {
        this.client = client;
    }

    public ToolSelection findBestPickaxe(BlockState targetState, int minimumDurability) {
        if (client.player == null || targetState == null) return ToolSelection.missing("игрок или целевой блок недоступен");
        int bestSlot = -1;
        double bestScore = -1.0;
        int bestDurability = 0;
        int inventorySize = Math.min(36, client.player.getInventory().size());
        for (int slot = 0; slot < inventorySize; slot++) {
            ItemStack stack = client.player.getInventory().getStack(slot);
            if (stack.isEmpty() || !(stack.getItem() instanceof PickaxeItem)) continue;
            int remaining = stack.isDamageable() ? stack.getMaxDamage() - stack.getDamage() : Integer.MAX_VALUE;
            if (remaining < minimumDurability || !stack.isSuitableFor(targetState)) continue;
            double score = stack.getMiningSpeedMultiplier(targetState) * 1000.0
                + stack.getEnchantments().getSize() * 25.0 + Math.min(remaining, 10_000) / 1000.0;
            if (score > bestScore) {
                bestScore = score;
                bestSlot = slot;
                bestDurability = remaining;
            }
        }
        if (bestSlot < 0) return ToolSelection.missing("нет подходящей кирки с прочностью не ниже " + minimumDurability);
        return new ToolSelection(true, "", bestSlot, bestDurability, bestScore);
    }

    public PrepareResult prepare(OreTarget ore, MineRegion region, int minimumDurability, boolean avoidLava) {
        if (client.player == null || client.world == null || client.interactionManager == null || ore == null) {
            return PrepareResult.failed("мир, игрок или цель недоступны");
        }
        BlockPos pos = ore.position();
        if (!region.contains(pos)) return PrepareResult.failed("цель находится за пределами области");
        if (!client.world.isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4)) return PrepareResult.failed("чанк цели не загружен");
        BlockState state = client.world.getBlockState(pos);
        if (!matchesTarget(state, ore)) return PrepareResult.failed("подсвеченная руда уже исчезла или изменилась");
        if (!isSafeToBreak(state)) return PrepareResult.failed("блок запрещено разрушать");
        if (avoidLava && hasAdjacentLava(client.world, pos)) return PrepareResult.failed("рядом с рудой обнаружена лава");
        if (!isWithinReach(pos)) return PrepareResult.failed("цель вне допустимой дистанции");
        Direction visibleFace = visibleFace(pos);
        if (visibleFace == null) return PrepareResult.failed("цель не видна с законной позиции");
        ToolSelection pickaxe = findBestPickaxe(state, minimumDurability);
        if (!pickaxe.available()) return PrepareResult.failed(pickaxe.reason());
        if (!selectTool(pickaxe.inventorySlot())) return PrepareResult.failed("не удалось выбрать кирку");
        target = pos.toImmutable();
        face = visibleFace;
        selectedInventorySlot = pickaxe.inventorySlot();
        started = false;
        startedAt = 0L;
        return PrepareResult.ready(pickaxe);
    }

    public MineResult tick(OreTarget ore, MineRegion region, int minimumDurability) {
        if (client.player == null || client.world == null || client.interactionManager == null || target == null) {
            return MineResult.failed("контроллер разрушения не подготовлен");
        }
        if (!client.player.isAlive()) return MineResult.failed("игрок умер");
        if (!region.contains(target)) return MineResult.failed("цель вышла за пределы области");
        if (!client.world.isChunkLoaded(target.getX() >> 4, target.getZ() >> 4)) return MineResult.failed("чанк цели выгружен");
        BlockState state = client.world.getBlockState(target);
        if (!matchesTarget(state, ore)) {
            reset(false);
            return MineResult.complete();
        }
        ToolSelection pickaxe = findBestPickaxe(state, minimumDurability);
        if (!pickaxe.available()) return MineResult.failed(pickaxe.reason());
        if (client.player.getInventory().selectedSlot != pickaxe.inventorySlot() && pickaxe.inventorySlot() < 9) {
            if (!selectTool(pickaxe.inventorySlot())) return MineResult.failed("не удалось удержать выбранную кирку");
        }
        if (!isWithinReach(target) || visibleFace(target) == null) return MineResult.failed("потеряна дистанция или видимость цели");
        if (!started) {
            if (!client.interactionManager.attackBlock(target, face)) return MineResult.failed("сервер не принял начало разрушения");
            client.player.swingHand(Hand.MAIN_HAND);
            started = true;
            startedAt = System.currentTimeMillis();
            return MineResult.mining();
        }
        if (System.currentTimeMillis() - startedAt > MINING_TIMEOUT_MS) {
            reset(true);
            return MineResult.failed("таймаут подтверждения разрушения");
        }
        client.interactionManager.updateBlockBreakingProgress(target, face);
        if ((client.player.age & 3) == 0) client.player.swingHand(Hand.MAIN_HAND);
        return MineResult.mining();
    }

    public void stop() {
        reset(true);
    }

    public boolean isSafeToBreak(BlockState state) {
        if (state == null || state.isAir() || state.hasBlockEntity()) return false;
        String id = Registries.BLOCK.getId(state.getBlock()).toString().toLowerCase(Locale.ROOT);
        if (id.equals("minecraft:bedrock") || id.equals("minecraft:barrier") || id.contains("command_block")
            || id.contains("structure_block") || id.contains("jigsaw") || id.contains("end_portal")
            || id.contains("gateway") || id.contains("spawner") || id.contains("vault")) return false;
        if (id.contains("chest") || id.contains("shulker") || id.contains("barrel") || id.contains("furnace")
            || id.contains("hopper") || id.contains("dispenser") || id.contains("dropper")
            || id.contains("crafting_table") || id.contains("sign") || id.contains("lectern")) return false;
        return true;
    }

    public int selectedInventorySlot() { return selectedInventorySlot; }

    private boolean selectTool(int inventorySlot) {
        if (client.player == null || inventorySlot < 0 || inventorySlot >= 36) return false;
        if (inventorySlot < 9) {
            client.player.getInventory().setSelectedSlot(inventorySlot);
            return client.player.getInventory().selectedSlot == inventorySlot;
        }
        Slot slot = client.player.currentScreenHandler.slots.stream()
            .filter(candidate -> candidate.inventory == client.player.getInventory() && candidate.getIndex() == inventorySlot)
            .findFirst().orElse(null);
        if (slot == null) return false;
        client.interactionManager.clickSlot(client.player.currentScreenHandler.syncId, slot.id,
            client.player.getInventory().selectedSlot, net.minecraft.screen.slot.SlotActionType.SWAP, client.player);
        return client.player.getMainHandStack().getItem() instanceof PickaxeItem;
    }

    private boolean isWithinReach(BlockPos pos) {
        double range = Math.min(5.0, client.player.getBlockInteractionRange());
        return client.player.getEyePos().squaredDistanceTo(Vec3d.ofCenter(pos)) <= range * range;
    }

    private Direction visibleFace(BlockPos pos) {
        Vec3d start = client.player.getEyePos();
        Vec3d end = Vec3d.ofCenter(pos);
        HitResult hit = client.world.raycast(new RaycastContext(start, end,
            RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, client.player));
        if (hit instanceof BlockHitResult blockHit && blockHit.getBlockPos().equals(pos)) return blockHit.getSide();
        return null;
    }

    private boolean hasAdjacentLava(ClientWorld world, BlockPos pos) {
        for (Direction direction : Direction.values()) {
            BlockState neighbor = world.getBlockState(pos.offset(direction));
            if (neighbor.getFluidState().isOf(Fluids.LAVA) || neighbor.getFluidState().isOf(Fluids.FLOWING_LAVA)) return true;
        }
        return false;
    }

    private boolean matchesTarget(BlockState state, OreTarget ore) {
        if (state == null || ore == null) return false;
        return Registries.BLOCK.getId(state.getBlock()).toString().equals(ore.registryId());
    }

    private void reset(boolean cancel) {
        if (cancel && client.interactionManager != null) client.interactionManager.cancelBlockBreaking();
        client.options.attackKey.setPressed(false);
        target = null;
        face = Direction.UP;
        started = false;
        startedAt = 0L;
        selectedInventorySlot = -1;
    }

    public record ToolSelection(boolean available, String reason, int inventorySlot, int remainingDurability, double score) {
        public static ToolSelection missing(String reason) { return new ToolSelection(false, reason, -1, 0, 0.0); }
    }

    public record PrepareResult(boolean ready, String reason, ToolSelection tool) {
        public static PrepareResult ready(ToolSelection tool) { return new PrepareResult(true, "", tool); }
        public static PrepareResult failed(String reason) { return new PrepareResult(false, reason, null); }
    }

    public record MineResult(Status status, String reason) {
        public static MineResult mining() { return new MineResult(Status.MINING, ""); }
        public static MineResult complete() { return new MineResult(Status.COMPLETE, ""); }
        public static MineResult failed(String reason) { return new MineResult(Status.FAILED, reason); }
    }

    public enum Status { MINING, COMPLETE, FAILED }
}
