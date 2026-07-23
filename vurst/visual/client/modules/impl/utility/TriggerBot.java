package vurst.visual.client.modules.impl.utility;

import com.darkmagician6.eventapi.EventTarget;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.AxeItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.SwordItem;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.EntityHitResult;
import vurst.visual.base.events.impl.player.EventUpdate;
import vurst.visual.client.modules.api.Category;
import vurst.visual.client.modules.api.Module;
import vurst.visual.client.modules.api.ModuleAnnotation;
import vurst.visual.client.modules.api.setting.impl.BooleanSetting;
import vurst.visual.client.modules.api.setting.impl.MultiBooleanSetting;
import vurst.visual.client.modules.api.setting.impl.NumberSetting;

import java.util.Locale;

@ModuleAnnotation(name="TriggerBot", category=Category.MOVEMENT, description="Автоматически атакует подходящую цель под прицелом.")
public final class TriggerBot extends Module {
    public static final TriggerBot INSTANCE = new TriggerBot();

    private static final String TARGET_MOBS = "Мобы";
    private static final String TARGET_MONSTERS = "Монстры";
    private static final String TARGET_NPCS = "NPC";
    private static final String TARGET_NAKED_PLAYERS = "Игроки без брони";
    private static final String TARGET_ARMORED_PLAYERS = "Игроки в броне";

    private final NumberSetting range = new NumberSetting("Дистанция", 3.2f, 1.0f, 6.0f, 0.1f);
    private final BooleanSetting pauseInMenus = new BooleanSetting("Не бить в меню", true);
    private final BooleanSetting pauseWhileEating = new BooleanSetting("Не бить во время еды", true);
    private final BooleanSetting pauseWhileUsingItem = new BooleanSetting("Не бить при использовании предмета", false);
    private final BooleanSetting weaponOnly = new BooleanSetting("Только с оружием", true);
    private final BooleanSetting criticalOnly = new BooleanSetting("Только критические удары", false);
    private final BooleanSetting ignoreInvisible = new BooleanSetting("Не бить невидимых", true);
    private final MultiBooleanSetting targets = new MultiBooleanSetting("Цели",
            MultiBooleanSetting.Value.of(TARGET_MOBS, false),
            MultiBooleanSetting.Value.of(TARGET_MONSTERS, true),
            MultiBooleanSetting.Value.of(TARGET_NPCS, false),
            MultiBooleanSetting.Value.of(TARGET_NAKED_PLAYERS, true),
            MultiBooleanSetting.Value.of(TARGET_ARMORED_PLAYERS, true)
    );

    private final MinecraftClient client = MinecraftClient.getInstance();

    private TriggerBot() {
    }

    @EventTarget
    public void onUpdate(EventUpdate event) {
        if (client.player == null || client.world == null || client.interactionManager == null) return;
        if (pauseInMenus.isEnabled() && client.currentScreen != null) return;
        if (pauseWhileEating.isEnabled() && isEating()) return;
        if (pauseWhileUsingItem.isEnabled() && client.player.isUsingItem()) return;
        if (weaponOnly.isEnabled() && !isHoldingWeapon()) return;
        if (criticalOnly.isEnabled() && !canCriticalHit()) return;
        if (!(client.crosshairTarget instanceof EntityHitResult hit)) return;
        Entity entity = hit.getEntity();
        if (!(entity instanceof LivingEntity target) || !isValidTarget(target)) return;

        client.interactionManager.attackEntity(client.player, target);
        client.player.swingHand(Hand.MAIN_HAND);
    }

    private boolean isValidTarget(LivingEntity target) {
        if (target == client.player || !target.isAlive() || target.isRemoved() || target.isSpectator()) return false;
        double maxRange = range.getCurrent();
        if (client.player.squaredDistanceTo(target) > maxRange * maxRange) return false;
        if (ignoreInvisible.isEnabled() && target.isInvisible()) return false;
        return matchesSelectedType(target);
    }

    private boolean matchesSelectedType(LivingEntity entity) {
        if (entity instanceof PlayerEntity player) {
            if (isNpc(player)) return targets.isEnable(TARGET_NPCS);
            return hasArmor(player)
                    ? targets.isEnable(TARGET_ARMORED_PLAYERS)
                    : targets.isEnable(TARGET_NAKED_PLAYERS);
        }
        if (entity instanceof HostileEntity) return targets.isEnable(TARGET_MONSTERS);
        if (entity instanceof MobEntity) return targets.isEnable(TARGET_MOBS);
        return false;
    }

    private boolean isNpc(PlayerEntity player) {
        String name = player.getName().getString().toLowerCase(Locale.ROOT);
        if (name.contains("[npc]") || name.contains("[нпс]")) return true;
        if (client.getNetworkHandler() == null) return true;
        PlayerListEntry entry = client.getNetworkHandler().getPlayerListEntry(player.getUuid());
        return entry == null;
    }

    private boolean hasArmor(PlayerEntity player) {
        for (ItemStack stack : player.getArmorItems()) {
            if (stack != null && !stack.isEmpty()) return true;
        }
        return false;
    }

    private boolean isEating() {
        return client.player.isUsingItem()
                && client.player.getActiveItem().get(DataComponentTypes.FOOD) != null;
    }

    private boolean isHoldingWeapon() {
        ItemStack stack = client.player.getMainHandStack();
        return !stack.isEmpty() && (stack.getItem() instanceof SwordItem || stack.getItem() instanceof AxeItem);
    }

    private boolean canCriticalHit() {
        if (client.player.isOnGround() || client.player.fallDistance <= 0.0f) return false;
        if (client.player.isClimbing() || client.player.isTouchingWater() || client.player.isSubmergedInWater()) return false;
        if (client.player.isInLava() || client.player.hasVehicle() || client.player.isSprinting()) return false;
        if (client.player.getAbilities().flying || client.player.isGliding()) return false;
        return !client.player.hasStatusEffect(StatusEffects.BLINDNESS);
    }
}
