package vurst.visual.client.modules.impl.utility;

import com.darkmagician6.eventapi.EventTarget;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.registry.Registries;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import vurst.visual.base.events.impl.player.EventUpdate;
import vurst.visual.base.events.impl.render.EventRender3D;
import vurst.visual.client.modules.api.Category;
import vurst.visual.client.modules.api.Module;
import vurst.visual.client.modules.api.ModuleAnnotation;
import vurst.visual.client.modules.api.setting.impl.MultiBooleanSetting;
import vurst.visual.client.modules.api.setting.impl.NumberSetting;
import vurst.visual.client.modules.impl.utility.minetest.OreHighlightRenderer;
import vurst.visual.client.modules.impl.utility.minetest.OreTarget;
import vurst.visual.utility.game.other.MessageUtil;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

@ModuleAnnotation(name = "MineHelper2", category = Category.MOVEMENT,
    description = "Подсвечивает выбранные руды в загруженных клиентом блоках.")
public final class MineHelper2 extends Module {
    public static final MineHelper2 INSTANCE = new MineHelper2();

    private static final String DIAMONDS = "Алмазы";
    private static final String GOLD = "Золото";
    private static final String IRON = "Железо";
    private static final String EMERALDS = "Изумруды";
    private static final String LAPIS = "Лазурит";
    private static final String REDSTONE = "Редстоун";
    private static final String COAL = "Уголь";
    private static final String COPPER = "Медь";
    private static final String QUARTZ = "Кварц";
    private static final String NETHER_GOLD = "Незерское золото";
    private static final String ANCIENT_DEBRIS = "Древние обломки";
    private static final long RESCAN_DELAY_MS = 1_000L;

    private final MultiBooleanSetting selectedOres = new MultiBooleanSetting("Выбранные руды",
        MultiBooleanSetting.Value.of(DIAMONDS, true),
        MultiBooleanSetting.Value.of(GOLD, true),
        MultiBooleanSetting.Value.of(IRON, false),
        MultiBooleanSetting.Value.of(EMERALDS, false),
        MultiBooleanSetting.Value.of(LAPIS, false),
        MultiBooleanSetting.Value.of(REDSTONE, false),
        MultiBooleanSetting.Value.of(COAL, false),
        MultiBooleanSetting.Value.of(COPPER, false),
        MultiBooleanSetting.Value.of(QUARTZ, false),
        MultiBooleanSetting.Value.of(NETHER_GOLD, false),
        MultiBooleanSetting.Value.of(ANCIENT_DEBRIS, false)
    );
    private final NumberSetting radius = new NumberSetting("Радиус", 48.0f, 8.0f, 128.0f, 8.0f);
    private final NumberSetting verticalRadius = new NumberSetting("Радиус по высоте", 32.0f, 8.0f, 64.0f, 4.0f);
    private final NumberSetting blocksPerTick = new NumberSetting("Блоков за тик", 3000.0f, 100.0f, 20_000.0f, 100.0f);

    private final MinecraftClient client = MinecraftClient.getInstance();
    private final Map<Long, HighlightedOre> highlighted = new HashMap<>();
    private ClientWorld scanWorld;
    private BlockPos scanCenter;
    private long scanCursor;
    private long scanTotal;
    private long nextRescanAt;
    private Iterator<BlockPos> scanIterator = Collections.emptyIterator();
    private boolean scanComplete;
    private boolean reportedInitialScan;
    private String selectionFingerprint = "";

    private MineHelper2() {}

    @Override
    public void onEnable() {
        super.onEnable();
        reportedInitialScan = false;
        resetScanner(true);
        // Do not resolve Render3DUtil here: configs are loaded before Minecraft initializes Tessellator.
        MessageUtil.displayInfo("MineHelper2: сканирование выбранных руд запущено");
    }

    @Override
    public void onDisable() {
        highlighted.clear();
        scanWorld = null;
        scanCenter = null;
        scanCursor = 0L;
        scanTotal = 0L;
        scanIterator = Collections.emptyIterator();
        scanComplete = false;
        super.onDisable();
    }

    @EventTarget
    public void onUpdate(EventUpdate event) {
        if (client.player == null || client.world == null) return;
        String currentSelection = String.join("|", selectedOres.getSelectedNames());
        if (scanWorld != client.world || !currentSelection.equals(selectionFingerprint)) {
            selectionFingerprint = currentSelection;
            resetScanner(scanWorld != client.world);
        }
        if (scanCenter == null || movedAwayFromScanCenter()) resetScanner(false);
        pruneHighlights();
        if (selectedOres.getSelectedValues().isEmpty()) return;
        if (scanComplete) {
            if (System.currentTimeMillis() >= nextRescanAt) resetScanner(false);
            else return;
        }
        scanBlocks(Math.max(1, (int) blocksPerTick.getCurrent()));
    }

    @EventTarget
    public void onRender3D(EventRender3D event) {
        if (client.player == null || client.world == null || highlighted.isEmpty()) return;
        int distance = Math.max(8, (int) radius.getCurrent()) + 2;
        double maxDistanceSq = (double) distance * distance;
        for (HighlightedOre ore : new ArrayList<>(highlighted.values())) {
            BlockPos pos = ore.position();
            if (pos.getSquaredDistance(client.player.getX(), client.player.getY(), client.player.getZ()) > maxDistanceSq) continue;
            if (!client.world.isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4)) continue;
            OreKind actual = kindOf(client.world.getBlockState(pos));
            if (actual != ore.kind() || !isSelected(actual)) continue;
            OreHighlightRenderer.drawBox(new Box(pos).expand(0.002), ore.kind().color);
        }
    }

    public List<OreTarget> highlightedTargets() {
        if (client.player == null || client.world == null || highlighted.isEmpty()) return List.of();
        List<OreTarget> result = new ArrayList<>();
        for (HighlightedOre ore : new ArrayList<>(highlighted.values())) {
            BlockPos pos = ore.position();
            if (!client.world.isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4)) continue;
            BlockState state = client.world.getBlockState(pos);
            OreKind actual = kindOf(state);
            if (actual != ore.kind() || !isSelected(actual)) continue;
            String registryId = Registries.BLOCK.getId(state.getBlock()).toString();
            result.add(new OreTarget(pos.toImmutable(), actual.targetType(), registryId));
        }
        return List.copyOf(result);
    }

    public boolean isSelectedOre(BlockState state) {
        return isSelected(kindOf(state));
    }

    public boolean hasSelectedOres() {
        return !selectedOres.getSelectedValues().isEmpty();
    }

    public boolean isScanComplete() {
        return scanComplete;
    }

    public void removeHighlight(BlockPos pos) {
        if (pos != null) highlighted.remove(pos.asLong());
    }

    private void scanBlocks(int budget) {
        int horizontal = Math.max(8, (int) radius.getCurrent());
        int vertical = Math.max(8, (int) verticalRadius.getCurrent());
        int checked = 0;
        while (checked < budget && scanIterator.hasNext()) {
            BlockPos pos = scanIterator.next().toImmutable();
            scanCursor++;
            checked++;
            if (pos.getY() < client.world.getBottomY() || pos.getY() > client.world.getTopYInclusive()) continue;
            if (!client.world.isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4)) continue;
            OreKind kind = kindOf(client.world.getBlockState(pos));
            if (kind != null && isSelected(kind)) highlighted.put(pos.asLong(), new HighlightedOre(pos.toImmutable(), kind));
        }
        if (!scanIterator.hasNext()) {
            scanComplete = true;
            nextRescanAt = System.currentTimeMillis() + RESCAN_DELAY_MS;
            if (!reportedInitialScan) {
                reportedInitialScan = true;
                MessageUtil.displayInfo("MineHelper2: найдено выбранных руд: " + highlighted.size());
            }
        }
    }

    private void pruneHighlights() {
        int horizontal = Math.max(8, (int) radius.getCurrent()) + 4;
        int vertical = Math.max(8, (int) verticalRadius.getCurrent()) + 4;
        highlighted.values().removeIf(ore -> !isSelected(ore.kind())
            || Math.abs(ore.position().getX() - client.player.getBlockX()) > horizontal
            || Math.abs(ore.position().getY() - client.player.getBlockY()) > vertical
            || Math.abs(ore.position().getZ() - client.player.getBlockZ()) > horizontal
            || !client.world.isChunkLoaded(ore.position().getX() >> 4, ore.position().getZ() >> 4)
            || kindOf(client.world.getBlockState(ore.position())) != ore.kind());
    }

    private void resetScanner(boolean clearHighlights) {
        if (clearHighlights) highlighted.clear();
        scanWorld = client.world;
        if (client.player == null || client.world == null) {
            scanCenter = null;
            scanCursor = 0L;
            scanTotal = 0L;
            scanIterator = Collections.emptyIterator();
            scanComplete = false;
            return;
        }
        scanCenter = client.player.getBlockPos().toImmutable();
        int horizontal = Math.max(8, (int) radius.getCurrent());
        int vertical = Math.max(8, (int) verticalRadius.getCurrent());
        long width = horizontal * 2L + 1L;
        long height = vertical * 2L + 1L;
        scanTotal = width * width * height;
        scanCursor = 0L;
        scanIterator = BlockPos.iterateOutwards(scanCenter, horizontal, vertical, horizontal).iterator();
        scanComplete = false;
        nextRescanAt = 0L;
    }

    private boolean movedAwayFromScanCenter() {
        return Math.abs(client.player.getBlockX() - scanCenter.getX()) > 8
            || Math.abs(client.player.getBlockY() - scanCenter.getY()) > 6
            || Math.abs(client.player.getBlockZ() - scanCenter.getZ()) > 8;
    }

    private boolean isSelected(OreKind kind) {
        return kind != null && selectedOres.isEnable(kind.settingName);
    }

    private static OreKind kindOf(BlockState state) {
        if (state == null) return null;
        return OreKind.BY_ID.get(Registries.BLOCK.getId(state.getBlock()).toString());
    }

    private record HighlightedOre(BlockPos position, OreKind kind) {}

    private enum OreKind {
        DIAMOND(DIAMONDS, 0xFF38E8F0, "minecraft:diamond_ore", "minecraft:deepslate_diamond_ore"),
        GOLD(MineHelper2.GOLD, 0xFFFFC52E, "minecraft:gold_ore", "minecraft:deepslate_gold_ore"),
        IRON(MineHelper2.IRON, 0xFFE0C2A0, "minecraft:iron_ore", "minecraft:deepslate_iron_ore"),
        EMERALD(EMERALDS, 0xFF38F27A, "minecraft:emerald_ore", "minecraft:deepslate_emerald_ore"),
        LAPIS(MineHelper2.LAPIS, 0xFF3975FF, "minecraft:lapis_ore", "minecraft:deepslate_lapis_ore"),
        REDSTONE(MineHelper2.REDSTONE, 0xFFFF3A3A, "minecraft:redstone_ore", "minecraft:deepslate_redstone_ore"),
        COAL(MineHelper2.COAL, 0xFF686868, "minecraft:coal_ore", "minecraft:deepslate_coal_ore"),
        COPPER(MineHelper2.COPPER, 0xFFE77C45, "minecraft:copper_ore", "minecraft:deepslate_copper_ore"),
        QUARTZ(MineHelper2.QUARTZ, 0xFFF4E7D3, "minecraft:nether_quartz_ore"),
        NETHER_GOLD(MineHelper2.NETHER_GOLD, 0xFFFFA51F, "minecraft:nether_gold_ore"),
        ANCIENT_DEBRIS(MineHelper2.ANCIENT_DEBRIS, 0xFF9A6250, "minecraft:ancient_debris");

        private static final Map<String, OreKind> BY_ID = createIndex();
        private final String settingName;
        private final int color;
        private final Set<String> registryIds;

        OreKind(String settingName, int color, String... registryIds) {
            this.settingName = settingName;
            this.color = color;
            this.registryIds = Set.of(registryIds);
        }

        private static Map<String, OreKind> createIndex() {
            Map<String, OreKind> result = new HashMap<>();
            for (OreKind kind : values()) for (String id : kind.registryIds) result.put(id, kind);
            return result;
        }

        private OreTarget.Type targetType() {
            if (this == DIAMOND) return OreTarget.Type.DIAMOND;
            if (this == GOLD || this == NETHER_GOLD) return OreTarget.Type.GOLD;
            return OreTarget.Type.OTHER;
        }
    }
}
