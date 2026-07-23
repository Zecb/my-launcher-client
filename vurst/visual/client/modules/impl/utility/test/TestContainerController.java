package vurst.visual.client.modules.impl.utility.test;

import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import java.util.Objects;
import java.util.function.Predicate;

public final class TestContainerController {
    private static final long CLICK_DELAY_MS = 275L;
    private static final long ACK_TIMEOUT_MS = 1_750L;
    private final MinecraftClient client;
    private PendingClick pending;
    private long lastClickAt;
    private boolean failed;

    public TestContainerController(MinecraftClient client) { this.client = client; }

    public void tick() {
        if (pending == null) return;
        ScreenHandler current = currentHandler();
        if (current == null || current.syncId != pending.syncId) {
            pending = null;
            return;
        }
        if (pending.slotId < 0 || pending.slotId >= current.slots.size()) {
            failPending();
            return;
        }
        Slot slot = current.getSlot(pending.slotId);
        if (current.getRevision() != pending.revision || !sameStack(pending.before, slot.getStack())) {
            pending = null;
            return;
        }
        if (System.currentTimeMillis() - pending.sentAt > ACK_TIMEOUT_MS) failPending();
    }

    public boolean click(ScreenHandler handler, int slotId, int button, SlotActionType action,
                         Predicate<ItemStack> expected, String description) {
        if (isBusy() || handler == null || client.player == null || client.interactionManager == null) return false;
        if (System.currentTimeMillis() - lastClickAt < CLICK_DELAY_MS) return false;
        if (handler != currentHandler() || slotId < 0 || slotId >= handler.slots.size()) return false;
        Slot slot = handler.getSlot(slotId);
        ItemStack stack = slot.getStack();
        if (expected != null && !expected.test(stack)) return false;
        pending = new PendingClick(handler.syncId, handler.getRevision(), slotId, stack.copy(), System.currentTimeMillis(), description);
        lastClickAt = System.currentTimeMillis();
        client.interactionManager.clickSlot(handler.syncId, slotId, button, action, client.player);
        return true;
    }

    public boolean isBusy() { return pending != null; }
    public String pendingDescription() { return pending == null ? "" : pending.description; }
    public boolean consumeFailure() { boolean value = failed; failed = false; return value; }
    public void reset() { pending = null; failed = false; lastClickAt = 0L; }

    public static int containerSlotCount(ScreenHandler handler, PlayerInventory inventory) {
        if (handler == null) return 0;
        for (int i = 0; i < handler.slots.size(); i++) if (handler.getSlot(i).inventory == inventory) return i;
        return handler.slots.size();
    }

    public static int findPlayerSlot(ScreenHandler handler, PlayerInventory inventory, Predicate<ItemStack> predicate) {
        if (handler == null) return -1;
        for (Slot slot : handler.slots) if (slot.inventory == inventory && slot.hasStack() && predicate.test(slot.getStack())) return slot.id;
        return -1;
    }

    public static int findContainerSlot(ScreenHandler handler, PlayerInventory inventory, int start, int end, Predicate<ItemStack> predicate) {
        int count = containerSlotCount(handler, inventory);
        int from = Math.max(0, start);
        int to = Math.min(count - 1, end);
        for (int i = from; i <= to; i++) {
            Slot slot = handler.getSlot(i);
            if (slot.hasStack() && predicate.test(slot.getStack())) return i;
        }
        return -1;
    }

    private ScreenHandler currentHandler() { return client.player == null ? null : client.player.currentScreenHandler; }
    private void failPending() { pending = null; failed = true; }
    private static boolean sameStack(ItemStack a, ItemStack b) {
        return a.getCount() == b.getCount() && ItemStack.areItemsAndComponentsEqual(a, b);
    }

    private record PendingClick(int syncId, int revision, int slotId, ItemStack before, long sentAt, String description) {
        private PendingClick { Objects.requireNonNull(before); }
    }
}
