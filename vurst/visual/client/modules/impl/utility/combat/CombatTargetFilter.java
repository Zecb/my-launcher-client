package vurst.visual.client.modules.impl.utility.combat;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import vurst.visual.VurstVisual;
import vurst.visual.base.filemanager.impl.FriendManager;

import java.util.ArrayList;
import java.util.List;

public final class CombatTargetFilter {
    private final MinecraftClient client;
    private final CombatSettings settings;
    private final VisibilityChecker visibility;

    public CombatTargetFilter(MinecraftClient client, CombatSettings settings, VisibilityChecker visibility) {
        this.client = client;
        this.settings = settings;
        this.visibility = visibility;
    }

    public List<PlayerEntity> filter(List<PlayerEntity> candidates) {
        ClientPlayerEntity local = client.player;
        if (local == null) return List.of();
        List<PlayerEntity> accepted = new ArrayList<>();
        for (PlayerEntity candidate : candidates) {
            if (isValid(candidate, local)) accepted.add(candidate);
        }
        return accepted;
    }

    public boolean isValid(PlayerEntity target, ClientPlayerEntity local) {
        // These are hard safety invariants even if the UI safety toggle is changed.
        if (target == null || target == local || target.isRemoved() || !target.isAlive() || target.isSpectator()) {
            return false;
        }

        double range = Math.max(0.0, settings.attackRange.getCurrent());
        if (VisibilityChecker.squaredDistanceToBox(local.getEyePos(), target.getBoundingBox()) > range * range) {
            return false;
        }
        // Attack Range must not make a target look actionable beyond the player's actual
        // vanilla entity-interaction attribute.
        if (!local.canInteractWithEntity(target, 0.0)) return false;

        boolean invisible = target.isInvisible();
        if (invisible ? !settings.attackInvisible.isEnabled() : !settings.attackVisible.isEnabled()) {
            return false;
        }

        boolean armored = hasArmor(target);
        if (armored ? !settings.attackArmored.isEnabled() : !settings.attackUnarmored.isEnabled()) {
            return false;
        }

        boolean naked = !armored && target.getMainHandStack().isEmpty() && target.getOffHandStack().isEmpty();
        if (naked ? !settings.attackNaked.isEnabled() : !settings.attackEquipped.isEnabled()) {
            return false;
        }

        if (isFriend(target)) {
            if (settings.ignoreFriends.isEnabled() || !settings.attackFriends.isEnabled()) return false;
        }

        return visibility.hasVisiblePoint(target, settings.throughWalls.isEnabled());
    }

    private boolean hasArmor(PlayerEntity target) {
        for (ItemStack armor : target.getArmorItems()) {
            if (!armor.isEmpty()) return true;
        }
        return false;
    }

    private boolean isFriend(PlayerEntity target) {
        FriendManager manager = VurstVisual.getInstance().getFriendManager();
        return manager != null && manager.isFriend(target.getName().getString());
    }
}
