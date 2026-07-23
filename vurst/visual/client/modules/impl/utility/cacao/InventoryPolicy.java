package vurst.visual.client.modules.impl.utility.cacao;

import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

public final class InventoryPolicy {
    private InventoryPolicy() {}

    public static int depositableCount(int total, int reserved) {
        return Math.max(0, total - Math.max(0, reserved));
    }

    public static int count(PlayerInventory inventory, Item item) {
        int total = 0;
        for (int i = 0; i < inventory.size(); i++) {
            ItemStack stack = inventory.getStack(i);
            if (stack.isOf(item)) total += stack.getCount();
        }
        return total;
    }

    public static int freeMainSlots(PlayerInventory inventory) {
        int free = 0;
        for (int i = 0; i < Math.min(36, inventory.size()); i++) if (inventory.getStack(i).isEmpty()) free++;
        return free;
    }
}
