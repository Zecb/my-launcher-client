package vurst.visual.client.modules.impl.utility.test;

import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.LoreComponent;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import java.util.Locale;

public final class TestItemMatcher {
    private TestItemMatcher() {}

    public static String registryId(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return "minecraft:air";
        Identifier id = Registries.ITEM.getId(stack.getItem());
        return id == null ? "minecraft:air" : id.toString();
    }

    public static boolean isRegistry(ItemStack stack, String id) { return id.equals(registryId(stack)); }
    public static boolean isEmerald(ItemStack stack) { return isRegistry(stack, "minecraft:emerald"); }
    public static boolean isStick(ItemStack stack) { return isRegistry(stack, "minecraft:stick"); }
    public static boolean isPlank(ItemStack stack) { return stack != null && !stack.isEmpty() && (stack.isIn(ItemTags.PLANKS) || registryId(stack).endsWith("_planks")); }

    public static boolean isSupportedWood(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        String id = registryId(stack);
        return stack.isIn(ItemTags.LOGS) || stack.isIn(ItemTags.LOGS_THAT_BURN)
                || id.endsWith("_log") || id.endsWith("_wood") || id.endsWith("_stem") || id.endsWith("_hyphae");
    }

    public static boolean isEmeraldSword(ItemStack stack) {
        if (stack == null || stack.isEmpty() || stack.isOf(Items.AIR)) return false;
        String id = registryId(stack).toLowerCase(Locale.ROOT);
        String name = clean(stack.getName().getString()).toLowerCase(Locale.ROOT);
        if (id.contains("emerald_sword")) return true;
        boolean expectedName = name.equals("изумрудный меч") || name.contains("emerald sword");
        if (stack.getCustomName() == null || !expectedName) return false;
        String metadata = searchableMetadata(stack);
        return id.endsWith("_sword") || metadata.contains("изумруд") || metadata.contains("emerald") || !stack.getComponentChanges().isEmpty();
    }

    public static String searchableMetadata(ItemStack stack) {
        StringBuilder result = new StringBuilder(clean(stack.getName().getString()).toLowerCase(Locale.ROOT));
        LoreComponent lore = stack.get(DataComponentTypes.LORE);
        if (lore != null) for (Text line : lore.lines()) result.append(' ').append(clean(line.getString()).toLowerCase(Locale.ROOT));
        result.append(' ').append(stack.getComponentChanges().toString().toLowerCase(Locale.ROOT));
        return result.toString();
    }

    public static String clean(String value) {
        if (value == null) return "";
        return value.replaceAll("§[0-9A-FK-ORa-fk-or]", "").replaceAll("&[0-9A-FK-ORa-fk-or]", "").replaceAll("&#[0-9A-Fa-f]{6}", "").trim();
    }
}
