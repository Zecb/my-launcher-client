package vurst.visual.client.modules.impl.utility.combat;

import net.minecraft.entity.player.PlayerEntity;

import java.util.List;
import java.util.UUID;

/** Owns target-lock and switch-delay state so Combat never thrashes between equal candidates. */
public final class TargetSelector {
    private PlayerEntity current;
    private long lastSwitchAt;

    public PlayerEntity select(List<PlayerEntity> ranked, CombatSettings settings, long now) {
        PlayerEntity resolvedCurrent = resolveCurrent(ranked);
        if (ranked.isEmpty()) {
            clear();
            return null;
        }

        if (resolvedCurrent != null) {
            current = resolvedCurrent;
            if (settings.targetLock.isEnabled() || settings.targetPriority.is(CombatSettings.CURRENT_TARGET)) {
                return current;
            }
            if (now - lastSwitchAt < settings.switchDelayMillis()) return current;
        }

        int limit = Math.min(settings.maxTargets(), ranked.size());
        PlayerEntity best = ranked.subList(0, limit).getFirst();
        return switchTo(best, now);
    }

    public PlayerEntity selectAimed(PlayerEntity aimed, List<PlayerEntity> valid, CombatSettings settings, long now) {
        PlayerEntity resolvedCurrent = resolveCurrent(valid);
        if (resolvedCurrent != null) {
            current = resolvedCurrent;
            if (settings.targetLock.isEnabled()) return current;
        }
        if (aimed == null) return resolvedCurrent;
        if (sameEntity(aimed, resolvedCurrent)) return resolvedCurrent;
        if (resolvedCurrent != null && now - lastSwitchAt < settings.switchDelayMillis()) return resolvedCurrent;
        return switchTo(aimed, now);
    }

    public void reject(PlayerEntity rejected) {
        if (sameEntity(current, rejected)) clear();
    }

    public PlayerEntity current() {
        return current;
    }

    public void reset() {
        current = null;
        lastSwitchAt = 0L;
    }

    private PlayerEntity resolveCurrent(List<PlayerEntity> valid) {
        if (current == null) return null;
        for (PlayerEntity player : valid) {
            if (sameEntity(player, current)) return player;
        }
        return null;
    }

    private PlayerEntity switchTo(PlayerEntity target, long now) {
        if (!sameEntity(current, target)) lastSwitchAt = now;
        current = target;
        return current;
    }

    private void clear() {
        current = null;
    }

    private static boolean sameEntity(PlayerEntity first, PlayerEntity second) {
        UUID firstId = first == null ? null : first.getUuid();
        UUID secondId = second == null ? null : second.getUuid();
        return firstId != null && firstId.equals(secondId);
    }
}
