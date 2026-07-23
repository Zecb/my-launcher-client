package vurst.visual.client.screens.accounts;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.session.Session;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

public final class OfflineProfileManager {
    private static final Pattern VALID_NAME = Pattern.compile("^[A-Za-z0-9_]{3,16}$");
    private OfflineProfileManager() {}

    public static boolean isValidUsername(String username) { return username != null && VALID_NAME.matcher(username).matches(); }
    public static UUID offlineUuid(String username) { return UUID.nameUUIDFromBytes(("OfflinePlayer:" + username).getBytes(StandardCharsets.UTF_8)); }

    public static List<Profile> load(MinecraftClient client) {
        List<Profile> result = new ArrayList<>();
        Path path = storagePath(client);
        if (!Files.isRegularFile(path)) return result;
        try {
            for (String line : Files.readAllLines(path, StandardCharsets.UTF_8)) {
                String name = line.trim();
                if (isValidUsername(name) && result.stream().noneMatch(p -> p.username().equals(name))) result.add(new Profile(name, offlineUuid(name)));
            }
        } catch (IOException ignored) {}
        return result;
    }

    public static void save(MinecraftClient client, List<Profile> profiles) throws IOException {
        Files.write(storagePath(client), profiles.stream().map(Profile::username).toList(), StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
    }

    public static SwitchResult switchTo(MinecraftClient client, Profile profile) {
        if (client.world != null || client.getNetworkHandler() != null || client.player != null) return new SwitchResult(false, "Disconnect to the main menu before switching profiles.");
        try {
            Session localSession = new Session(profile.username(), profile.uuid(), "offline", Optional.empty(), Optional.empty(), Session.AccountType.LEGACY);
            Field field = MinecraftClient.class.getDeclaredField("session");
            field.setAccessible(true);
            field.set(client, localSession);
            return new SwitchResult(true, "Active offline profile: " + profile.username());
        } catch (ReflectiveOperationException exception) {
            return new SwitchResult(false, "Could not activate the local profile.");
        }
    }

    private static Path storagePath(MinecraftClient client) { return client.runDirectory.toPath().resolve("offline-profiles.txt"); }
    public record Profile(String username, UUID uuid) {}
    public record SwitchResult(boolean success, String message) {}
}
