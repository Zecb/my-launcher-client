package vurst.visual.client.modules.impl.utility.combat;

import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.player.PlayerEntity;

import java.util.ArrayList;
import java.util.List;

/** Reads the current world only; all policy belongs to CombatTargetFilter. */
public final class CombatTargetScanner {
    private final MinecraftClient client;

    public CombatTargetScanner(MinecraftClient client) {
        this.client = client;
    }

    public List<PlayerEntity> scanPlayers() {
        if (client.world == null) return List.of();
        return new ArrayList<>(client.world.getPlayers());
    }
}
