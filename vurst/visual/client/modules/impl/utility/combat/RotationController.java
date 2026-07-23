package vurst.visual.client.modules.impl.utility.combat;

import net.minecraft.client.network.ClientPlayerEntity;

import java.util.LinkedHashMap;
import java.util.Map;

public final class RotationController {
    private final Map<String, RotationStrategy> strategies = new LinkedHashMap<>();

    public RotationController() {
        register(CombatSettings.SNAP, new SnapRotationStrategy());
        register(CombatSettings.LEGIT, new LegitRotationStrategy());
        register(CombatSettings.SMOOTH, new SmoothRotationStrategy());
        register(CombatSettings.NONE, new NoneRotationStrategy());
    }

    public void register(String mode, RotationStrategy strategy) {
        strategies.put(mode, strategy);
    }

    public RotationSession rotate(
            String mode,
            ClientPlayerEntity player,
            AimMath.AimRotation desired,
            CombatSettings settings,
            boolean attackWindowReady
    ) {
        RotationStrategy strategy = strategies.getOrDefault(mode, strategies.get(CombatSettings.NONE));
        return strategy.rotate(player, desired, settings, attackWindowReady);
    }

    public void release() {
        strategies.values().forEach(RotationStrategy::release);
    }
}
