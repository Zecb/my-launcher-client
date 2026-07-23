package vurst.visual.client.modules.impl.utility.minetest;

import net.minecraft.client.MinecraftClient;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.scoreboard.ScoreboardDisplaySlot;
import net.minecraft.scoreboard.ScoreboardObjective;
import vurst.visual.VurstVisual;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class AnarchySwitcher {
    private static final Pattern ANARCHY_PATTERN = Pattern.compile("Анархия-(\\d+)");
    private final MinecraftClient client;
    private int requestedAnarchy = -1;
    private long sentAt;

    public AnarchySwitcher(MinecraftClient client) {
        this.client = client;
    }

    public boolean isSupportedServer() {
        if (VurstVisual.getInstance().getServerHandler() != null
            && VurstVisual.getInstance().getServerHandler().isCopyTime()) return true;
        if (client.getNetworkHandler() == null || client.getNetworkHandler().getServerInfo() == null) return false;
        String address = client.getNetworkHandler().getServerInfo().address;
        if (address == null) return false;
        String lower = address.toLowerCase(Locale.ROOT);
        return lower.contains("funtime") || lower.contains("funsky")
            || lower.contains("skytime") || lower.contains("space-times");
    }

    public int currentAnarchy() {
        int tracked;
        if (VurstVisual.getInstance().getServerHandler() != null
            && (tracked = VurstVisual.getInstance().getServerHandler().getAnarchy()) > 0) return tracked;
        if (client.world == null) return -1;
        Scoreboard scoreboard = client.world.getScoreboard();
        ScoreboardObjective objective = scoreboard.getObjectiveForSlot(ScoreboardDisplaySlot.SIDEBAR);
        if (objective == null || objective.getDisplayName() == null) return -1;
        Matcher matcher = ANARCHY_PATTERN.matcher(objective.getDisplayName().getString());
        if (!matcher.find()) return -1;
        try {
            return Integer.parseInt(matcher.group(1));
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }

    public boolean request(int anarchy, String template) {
        if (client.getNetworkHandler() == null || anarchy <= 0) return false;
        String command = formatCommand(template, anarchy);
        if (command == null) return false;
        client.getNetworkHandler().sendChatCommand(command.substring(1));
        requestedAnarchy = anarchy;
        sentAt = System.currentTimeMillis();
        return true;
    }

    public boolean isConfirmed() {
        return requestedAnarchy > 0 && currentAnarchy() == requestedAnarchy;
    }

    public void reset() {
        requestedAnarchy = -1;
        sentAt = 0L;
    }

    public int requestedAnarchy() { return requestedAnarchy; }
    public long sentAt() { return sentAt; }

    public static String formatCommand(String template, int anarchy) {
        if (template == null || template.isBlank() || !template.contains("{id}")) return null;
        String command = template.trim().replace("{id}", Integer.toString(anarchy));
        return command.startsWith("/") && command.length() > 1 ? command : null;
    }
}
