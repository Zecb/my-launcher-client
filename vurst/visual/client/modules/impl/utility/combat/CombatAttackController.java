package vurst.visual.client.modules.impl.utility.combat;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.AxeItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.MaceItem;
import net.minecraft.item.SwordItem;
import net.minecraft.item.TridentItem;
import net.minecraft.util.Hand;

public final class CombatAttackController {
    private static final float READY_COOLDOWN = 0.99f;

    private final MinecraftClient client;
    private final CombatSettings settings;
    private final CriticalHitChecker criticals;
    private final AttackDelayController delays;

    public CombatAttackController(
            MinecraftClient client,
            CombatSettings settings,
            CriticalHitChecker criticals,
            AttackDelayController delays
    ) {
        this.client = client;
        this.settings = settings;
        this.criticals = criticals;
        this.delays = delays;
    }

    public boolean isReady(long now) {
        if (!isReadyWithoutCritical(now)) return false;
        return !settings.criticalsOnly.isEnabled() || criticals.canCriticalHit(client.player);
    }

    public boolean isReadyWithoutCritical(long now) {
        ClientPlayerEntity player = client.player;
        if (player == null || client.world == null || client.interactionManager == null || !player.isAlive()) {
            return false;
        }
        if (settings.pauseInMenu.isEnabled() && client.currentScreen != null) return false;
        if (settings.pauseWhileUsingItem.isEnabled() && player.isUsingItem()) return false;
        if (settings.weaponOnly.isEnabled() && !isHoldingWeapon(player.getMainHandStack())) return false;

        boolean cooldownReady = player.getAttackCooldownProgress(0.5f) >= READY_COOLDOWN;
        return delays.isReady(cooldownReady, settings.attackDelayMillis(), now);
    }

    public boolean canCriticalHitIgnoringSprint() {
        return criticals.canCriticalHitIgnoringSprint(client.player);
    }

    public boolean canPrepareCriticalHitIgnoringSprint() {
        return criticals.canPrepareCriticalHitIgnoringSprint(client.player);
    }

    public double effectiveAttackRange() {
        ClientPlayerEntity player = client.player;
        if (player == null) return 0.0;
        return Math.max(0.0, Math.min(settings.attackRange.getCurrent(), player.getEntityInteractionRange()));
    }

    public boolean attack(PlayerEntity target, boolean aimedAtTarget, long now) {
        ClientPlayerEntity player = client.player;
        if (!aimedAtTarget || target == null || player == null || !isReady(now)) return false;
        if (target == player || target.isRemoved() || !target.isAlive() || target.isSpectator()) return false;
        if (!player.canInteractWithEntity(target, 0.0)) return false;

        double range = effectiveAttackRange();
        if (VisibilityChecker.squaredDistanceToBox(player.getEyePos(), target.getBoundingBox()) > range * range) {
            return false;
        }

        client.interactionManager.attackEntity(player, target);
        player.swingHand(Hand.MAIN_HAND);
        delays.recordAttack(now);
        return true;
    }

    public void reset() {
        delays.reset();
    }

    private boolean isHoldingWeapon(ItemStack stack) {
        if (stack.isEmpty()) return false;
        return stack.getItem() instanceof SwordItem
                || stack.getItem() instanceof AxeItem
                || stack.getItem() instanceof TridentItem
                || stack.getItem() instanceof MaceItem;
    }
}
