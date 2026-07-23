package vurst.visual.client.screens.accounts;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public final class OfflineAccountsScreen extends Screen {
    private final Screen parent;
    private final List<OfflineProfileManager.Profile> profiles = new ArrayList<>();
    private TextFieldWidget usernameField;
    private String status = "Create or select a local profile";
    private int statusColor = 0xFF9AA4B2;

    public OfflineAccountsScreen(Screen parent) { super(Text.literal("Offline profiles only")); this.parent = parent; }

    @Override protected void init() {
        profiles.clear();
        profiles.addAll(OfflineProfileManager.load(client));
        int center = width / 2;
        int top = Math.max(70, height / 5);
        usernameField = new TextFieldWidget(textRenderer, center - 120, top + 56, 160, 20, Text.literal("Username"));
        usernameField.setMaxLength(16);
        usernameField.setPlaceholder(Text.literal("Minecraft username"));
        usernameField.setTextPredicate(value -> value.isEmpty() || value.matches("[A-Za-z0-9_]{0,16}"));
        addDrawableChild(usernameField);
        addDrawableChild(ButtonWidget.builder(Text.literal("Add profile"), button -> addProfile()).dimensions(center + 45, top + 56, 95, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Done"), button -> close()).dimensions(center - 50, Math.min(height - 30, top + 200), 100, 20).build());
        int rowY = top + 90;
        for (OfflineProfileManager.Profile profile : profiles) {
            int y = rowY;
            boolean active = client.getSession().getUsername().equals(profile.username())
                    && profile.uuid().equals(client.getSession().getUuidOrNull());
            String label = active ? profile.username() + "  [ACTIVE]" : profile.username();
            addDrawableChild(ButtonWidget.builder(Text.literal(label), button -> activate(profile)).dimensions(center - 140, y, 210, 20).build());
            addDrawableChild(ButtonWidget.builder(Text.literal("Remove"), button -> remove(profile)).dimensions(center + 75, y, 65, 20).build());
            rowY += 24;
            if (rowY > top + 170) break;
        }
    }

    private void addProfile() {
        String username = usernameField.getText().trim();
        if (!OfflineProfileManager.isValidUsername(username)) { setStatus("Username must be 3-16 characters: A-Z, a-z, 0-9 or _", false); return; }
        if (profiles.stream().anyMatch(profile -> profile.username().equals(username))) { setStatus("This offline profile already exists.", false); return; }
        profiles.add(new OfflineProfileManager.Profile(username, OfflineProfileManager.offlineUuid(username)));
        persistAndRefresh("Offline profile created: " + username);
    }

    private void activate(OfflineProfileManager.Profile profile) {
        OfflineProfileManager.SwitchResult result = OfflineProfileManager.switchTo(client, profile);
        setStatus(result.message(), result.success());
        if (result.success()) clearAndInit();
    }

    private void remove(OfflineProfileManager.Profile profile) { profiles.remove(profile); persistAndRefresh("Profile removed from the local list."); }

    private void persistAndRefresh(String message) {
        try { OfflineProfileManager.save(client, profiles); status = message; statusColor = 0xFF7EE787; clearAndInit(); }
        catch (IOException exception) { setStatus("Could not save the local profile list.", false); }
    }

    private void setStatus(String message, boolean success) { status = message; statusColor = success ? 0xFF7EE787 : 0xFFFF7B72; }

    @Override public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        renderBackground(context, mouseX, mouseY, delta);
        int center = width / 2;
        int top = Math.max(70, height / 5);
        context.fill(center - 155, top - 32, center + 155, Math.min(height - 40, top + 190), 0xD90A1018);
        context.drawCenteredTextWithShadow(textRenderer, title, center, top - 20, 0xFFFFFFFF);
        context.drawCenteredTextWithShadow(textRenderer, Text.literal("Local sessions for offline-mode play"), center, top, 0xFF9AA4B2);
        context.drawCenteredTextWithShadow(textRenderer, Text.literal(status), center, top + 28, statusColor);
        super.render(context, mouseX, mouseY, delta);
    }

    @Override public void close() { client.setScreen(parent); }
}
