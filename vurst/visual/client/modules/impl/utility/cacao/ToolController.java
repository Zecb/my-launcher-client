package vurst.visual.client.modules.impl.utility.cacao;

import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.item.AxeItem;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;

public final class ToolController {
    private final MinecraftClient client;

    public ToolController(MinecraftClient client) { this.client = client; }

    public ToolSelection selectAxe(BlockState cocoaState, String mode, int minimumDurability) {
        if (client.player == null || client.interactionManager == null) return ToolSelection.missing("игрок недоступен");
        int selected = client.player.getInventory().selectedSlot;
        if (mode.equals(CacaoSettings.TOOL_HAND) || mode.equals(CacaoSettings.TOOL_SELECTED)) {
            ItemStack held = client.player.getMainHandStack();
            return usable(held, minimumDurability)
                ? new ToolSelection(true, "", selected, remaining(held), score(held, cocoaState))
                : ToolSelection.missing("в выбранной руке нет подходящего топора с безопасной прочностью");
        }
        ToolSelection best = ToolSelection.missing("нет топора с прочностью не ниже " + minimumDurability);
        for (int slot = 0; slot < Math.min(36, client.player.getInventory().size()); slot++) {
            ItemStack stack = client.player.getInventory().getStack(slot);
            if (!usable(stack, minimumDurability)) continue;
            ToolSelection candidate = new ToolSelection(true, "", slot, remaining(stack), score(stack, cocoaState));
            if (mode.equals(CacaoSettings.TOOL_ANY) || !best.available() || candidate.score() > best.score()) best = candidate;
            if (mode.equals(CacaoSettings.TOOL_ANY)) break;
        }
        if (best.available() && !switchTo(best.inventorySlot())) return ToolSelection.missing("не удалось выбрать топор");
        return best;
    }

    public boolean selectCocoaBeans() {
        if (client.player == null || client.interactionManager == null) return false;
        for (int slot = 0; slot < Math.min(36, client.player.getInventory().size()); slot++) {
            if (client.player.getInventory().getStack(slot).isOf(net.minecraft.item.Items.COCOA_BEANS)) return switchTo(slot);
        }
        return false;
    }

    private boolean switchTo(int inventorySlot) {
        if (inventorySlot < 0 || inventorySlot >= 36) return false;
        if (inventorySlot < 9) {
            client.player.getInventory().setSelectedSlot(inventorySlot);
            return client.player.getInventory().selectedSlot == inventorySlot;
        }
        Slot slot = client.player.currentScreenHandler.slots.stream()
            .filter(candidate -> candidate.inventory == client.player.getInventory() && candidate.getIndex() == inventorySlot)
            .findFirst().orElse(null);
        if (slot == null) return false;
        client.interactionManager.clickSlot(client.player.currentScreenHandler.syncId, slot.id,
            client.player.getInventory().selectedSlot, SlotActionType.SWAP, client.player);
        return true;
    }

    private static boolean usable(ItemStack stack, int minimumDurability) {
        return !stack.isEmpty() && stack.getItem() instanceof AxeItem && remaining(stack) >= minimumDurability;
    }
    private static int remaining(ItemStack stack) {
        return stack.isDamageable() ? stack.getMaxDamage() - stack.getDamage() : Integer.MAX_VALUE;
    }
    private static double score(ItemStack stack, BlockState state) {
        double cursePenalty = hasVanishingCurse(stack) ? 100_000.0 : 0.0;
        return stack.getMiningSpeedMultiplier(state) * 1000.0 + stack.getEnchantments().getSize() * 25.0
            + Math.min(remaining(stack), 10_000) / 1000.0 - cursePenalty;
    }
    private static boolean hasVanishingCurse(ItemStack stack) {
        for (RegistryEntry<Enchantment> enchantment : stack.getEnchantments().getEnchantments()) {
            if (enchantment.matchesKey(Enchantments.VANISHING_CURSE)) return true;
        }
        return false;
    }

    public record ToolSelection(boolean available, String reason, int inventorySlot, int remainingDurability, double score) {
        static ToolSelection missing(String reason) { return new ToolSelection(false, reason, -1, 0, 0.0); }
    }
}
