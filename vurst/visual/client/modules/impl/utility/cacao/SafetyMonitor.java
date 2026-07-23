package vurst.visual.client.modules.impl.utility.cacao;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.entity.Entity;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.player.PlayerEntity;

public final class SafetyMonitor {
    private final MinecraftClient client;
    private float previousHealth = Float.NaN;

    public SafetyMonitor(MinecraftClient client) { this.client = client; }

    public Decision check(CacaoSettings settings, CacaoBotState state) {
        if (client.player == null || client.world == null || client.getNetworkHandler() == null) {
            return settings.pauseOnDisconnect.isEnabled() ? Decision.pause("соединение потеряно") : Decision.stop("соединение потеряно");
        }
        if (!client.player.isAlive()) return Decision.stop("игрок умер");
        float health = client.player.getHealth();
        boolean damaged = client.player.hurtTime > 0 || !Float.isNaN(previousHealth) && health < previousHealth;
        previousHealth = health;
        if (settings.pauseOnDamage.isEnabled() && damaged) return Decision.pause("игрок получил урон");
        boolean ownContainer = state == CacaoBotState.OPENING_CHEST || state == CacaoBotState.DEPOSITING;
        if (!ownContainer && client.currentScreen instanceof ChatScreen && settings.pauseOnChat.isEnabled()) return Decision.pause("открыт чат");
        if (!ownContainer && client.currentScreen instanceof HandledScreen<?> && settings.pauseOnInventoryScreen.isEnabled()) {
            return Decision.pause("открыт интерфейс инвентаря");
        }
        if (!ownContainer && client.currentScreen != null && !(client.currentScreen instanceof ChatScreen)
            && !(client.currentScreen instanceof HandledScreen<?>)) return Decision.pause("открыто меню");
        double radiusSq = settings.safetyRadius.getCurrent() * settings.safetyRadius.getCurrent();
        if (settings.pauseOnPlayerNearby.isEnabled()) {
            for (PlayerEntity player : client.world.getPlayers()) if (player != client.player && player.isAlive()
                && player.squaredDistanceTo(client.player) <= radiusSq) return Decision.pause("рядом появился игрок");
        }
        if (settings.pauseOnHostileMob.isEnabled()) {
            for (Entity entity : client.world.getEntities()) if (entity instanceof HostileEntity hostile && hostile.isAlive()
                && hostile.squaredDistanceTo(client.player) <= radiusSq) return Decision.pause("рядом опасный моб");
        }
        if (client.options.attackKey.isPressed() && client.crosshairTarget instanceof net.minecraft.util.hit.EntityHitResult) {
            return Decision.pause("обнаружено ручное боевое действие");
        }
        return Decision.safe();
    }

    public void reset() { previousHealth = Float.NaN; }
    public record Decision(Action action, String reason) {
        static Decision safe() { return new Decision(Action.SAFE, ""); }
        static Decision pause(String reason) { return new Decision(Action.PAUSE, reason); }
        static Decision stop(String reason) { return new Decision(Action.STOP, reason); }
        public enum Action { SAFE, PAUSE, STOP }
    }
}
