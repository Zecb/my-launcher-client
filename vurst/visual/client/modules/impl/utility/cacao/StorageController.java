package vurst.visual.client.modules.impl.utility.cacao;

import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.Vec3d;

/** Uses the normal handled-screen clicks. Partial excess is moved one item per legal right-click. */
public final class StorageController {
    private static final long CLICK_DELAY_MS = 225L;
    private static final long OPEN_TIMEOUT_MS = 3_500L;
    private final MinecraftClient client;
    private long openedAt;
    private long lastClickAt;
    private int partialSource = -1;
    private int partialRemaining;
    private PartialPhase partialPhase = PartialPhase.NONE;
    private int deposited;
    private int expectedMaximumBeans = -1;
    private long acknowledgeDeadline;

    public StorageController(MinecraftClient client) { this.client = client; }

    public OpenResult tickOpen(StorageTarget storage) {
        if (client.player == null || client.interactionManager == null || client.world == null || storage == null) {
            return OpenResult.failed("хранилище недоступно");
        }
        if (hasContainerOpen()) return OpenResult.opened();
        if (openedAt != 0L && System.currentTimeMillis() - openedAt > OPEN_TIMEOUT_MS) {
            openedAt = 0L; return OpenResult.failed("сервер не подтвердил открытие хранилища");
        }
        boolean aimed = InteractionUtil.face(client, Vec3d.ofCenter(storage.position()), 18.0f, 14.0f);
        BlockHitResult hit = InteractionUtil.visibleHit(client, storage.position());
        if (!aimed || hit == null || !InteractionUtil.canReach(client, storage.position())) return OpenResult.waiting();
        if (openedAt == 0L) {
            client.interactionManager.interactBlock(client.player, Hand.MAIN_HAND, hit);
            client.player.swingHand(Hand.MAIN_HAND); openedAt = System.currentTimeMillis();
        }
        return OpenResult.waiting();
    }

    public DepositResult tickDeposit(int reserve, boolean cocoaAllowed) {
        if (client.player == null || !hasContainerOpen()) return DepositResult.failed("интерфейс хранилища закрыт");
        ScreenHandler handler = client.player.currentScreenHandler;
        PlayerInventory inventory = client.player.getInventory();
        if (!cocoaAllowed) return DepositResult.complete(deposited);
        if (expectedMaximumBeans >= 0) {
            int current = InventoryPolicy.count(inventory, Items.COCOA_BEANS);
            if (current <= expectedMaximumBeans) expectedMaximumBeans = -1;
            else if (System.currentTimeMillis() > acknowledgeDeadline) {
                expectedMaximumBeans = -1;
                return DepositResult.failed("сервер не подтвердил перемещение предметов");
            } else return DepositResult.working();
        }
        if (System.currentTimeMillis() - lastClickAt < CLICK_DELAY_MS) return DepositResult.working();
        if (partialPhase != PartialPhase.NONE) return tickPartial(handler, inventory);
        int total = InventoryPolicy.count(inventory, Items.COCOA_BEANS);
        int surplus = InventoryPolicy.depositableCount(total, reserve);
        if (surplus <= 0) return DepositResult.complete(deposited);
        int fullMove = findPlayerSlot(handler, inventory, stack -> stack.isOf(Items.COCOA_BEANS) && stack.getCount() <= surplus);
        if (fullMove >= 0) {
            int amount = handler.getSlot(fullMove).getStack().getCount();
            if (!hasCapacity(handler, inventory, amount)) return DepositResult.full();
            click(handler, fullMove, 0, SlotActionType.QUICK_MOVE); deposited += amount;
            expectedMaximumBeans = total - amount;
            acknowledgeDeadline = System.currentTimeMillis() + 1_750L;
            return DepositResult.working();
        }
        int source = findPlayerSlot(handler, inventory, stack -> stack.isOf(Items.COCOA_BEANS) && stack.getCount() > surplus);
        if (source < 0 || !hasCapacity(handler, inventory, surplus)) return DepositResult.full();
        partialSource = source; partialRemaining = surplus; partialPhase = PartialPhase.PICKING;
        click(handler, source, 0, SlotActionType.PICKUP);
        return DepositResult.working();
    }

    private DepositResult tickPartial(ScreenHandler handler, PlayerInventory inventory) {
        ItemStack cursor = handler.getCursorStack();
        if (partialPhase == PartialPhase.PICKING) {
            if (cursor.isEmpty()) return DepositResult.working();
            partialPhase = PartialPhase.PLACING;
        }
        if (partialPhase == PartialPhase.PLACING) {
            if (partialRemaining <= 0 || cursor.isEmpty()) { partialPhase = PartialPhase.RETURNING; }
            else {
                int target = findContainerSlot(handler, inventory, cursor);
                if (target < 0) { partialPhase = PartialPhase.RETURNING; return DepositResult.full(); }
                click(handler, target, 1, SlotActionType.PICKUP); partialRemaining--; deposited++;
                return DepositResult.working();
            }
        }
        if (partialPhase == PartialPhase.RETURNING) {
            if (!cursor.isEmpty()) { click(handler, partialSource, 0, SlotActionType.PICKUP); return DepositResult.working(); }
            partialSource = -1; partialRemaining = 0; partialPhase = PartialPhase.NONE;
        }
        return DepositResult.working();
    }

    public boolean hasContainerOpen() {
        return client.player != null && client.player.currentScreenHandler != client.player.playerScreenHandler;
    }
    public void close() { if (client.player != null && hasContainerOpen()) client.player.closeHandledScreen(); reset(); }
    public void reset() {
        openedAt = 0L; lastClickAt = 0L; partialSource = -1; partialRemaining = 0;
        partialPhase = PartialPhase.NONE; deposited = 0; expectedMaximumBeans = -1; acknowledgeDeadline = 0L;
    }

    private void click(ScreenHandler handler, int slot, int button, SlotActionType action) {
        client.interactionManager.clickSlot(handler.syncId, slot, button, action, client.player);
        lastClickAt = System.currentTimeMillis();
    }
    private static int findPlayerSlot(ScreenHandler handler, PlayerInventory inventory, java.util.function.Predicate<ItemStack> test) {
        int best = -1, count = -1;
        for (Slot slot : handler.slots) if (slot.inventory == inventory && slot.hasStack() && test.test(slot.getStack())
            && slot.getStack().getCount() > count) { best = slot.id; count = slot.getStack().getCount(); }
        return best;
    }
    private static int findContainerSlot(ScreenHandler handler, PlayerInventory inventory, ItemStack carried) {
        for (Slot slot : handler.slots) {
            if (slot.inventory == inventory) break;
            ItemStack stack = slot.getStack();
            if (stack.isEmpty() || ItemStack.areItemsAndComponentsEqual(stack, carried) && stack.getCount() < stack.getMaxCount()) return slot.id;
        }
        return -1;
    }
    private static boolean hasCapacity(ScreenHandler handler, PlayerInventory inventory, int amount) {
        int capacity = 0;
        for (Slot slot : handler.slots) {
            if (slot.inventory == inventory) break;
            ItemStack stack = slot.getStack();
            if (stack.isEmpty()) capacity += Items.COCOA_BEANS.getMaxCount();
            else if (stack.isOf(Items.COCOA_BEANS)) capacity += stack.getMaxCount() - stack.getCount();
            if (capacity >= amount) return true;
        }
        return false;
    }

    private enum PartialPhase { NONE, PICKING, PLACING, RETURNING }
    public record OpenResult(Status status, String reason) {
        static OpenResult waiting() { return new OpenResult(Status.WAITING, ""); }
        static OpenResult opened() { return new OpenResult(Status.OPENED, ""); }
        static OpenResult failed(String reason) { return new OpenResult(Status.FAILED, reason); }
        public enum Status { WAITING, OPENED, FAILED }
    }
    public record DepositResult(Status status, String reason, int deposited) {
        static DepositResult working() { return new DepositResult(Status.WORKING, "", 0); }
        static DepositResult complete(int count) { return new DepositResult(Status.COMPLETE, "", count); }
        static DepositResult full() { return new DepositResult(Status.FULL, "хранилище заполнено", 0); }
        static DepositResult failed(String reason) { return new DepositResult(Status.FAILED, reason, 0); }
        public enum Status { WORKING, COMPLETE, FULL, FAILED }
    }
}
