package vurst.visual.client.modules.impl.utility;

import com.darkmagician6.eventapi.EventTarget;
import com.google.gson.JsonObject;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.ItemEntity;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import vurst.visual.VurstVisual;
import vurst.visual.base.events.impl.player.EventUpdate;
import vurst.visual.base.events.impl.render.EventRender3D;
import vurst.visual.client.modules.api.Category;
import vurst.visual.client.modules.api.Module;
import vurst.visual.client.modules.api.ModuleAnnotation;
import vurst.visual.client.modules.api.setting.impl.BooleanSetting;
import vurst.visual.client.modules.api.setting.impl.ModeSetting;
import vurst.visual.client.modules.api.setting.impl.NumberSetting;
import vurst.visual.client.modules.api.setting.impl.StringSetting;
import vurst.visual.client.modules.impl.utility.minetest.AnarchySwitcher;
import vurst.visual.client.modules.impl.utility.minetest.BlockMiningController;
import vurst.visual.client.modules.impl.utility.minetest.MineRegion;
import vurst.visual.client.modules.impl.utility.minetest.MineTestConfig;
import vurst.visual.client.modules.impl.utility.minetest.MineTestState;
import vurst.visual.client.modules.impl.utility.minetest.MiningPathController;
import vurst.visual.client.modules.impl.utility.minetest.OreScanner;
import vurst.visual.client.modules.impl.utility.minetest.OreHighlightRenderer;
import vurst.visual.client.modules.impl.utility.minetest.OreTarget;
import vurst.visual.utility.game.other.MessageUtil;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@ModuleAnnotation(name = "MineTest", category = Category.MOVEMENT, description = "Безопасная автоматическая проверка шахт по заданной области.")
public final class MineTest extends Module {
    public static final MineTest INSTANCE = new MineTest();
    private static final long ANARCHY_CONFIRM_TIMEOUT_MS = 15_000L;
    private static final long WARP_TIMEOUT_MS = 12_000L;
    private static final int MAX_COMMAND_ATTEMPTS = 3;
    private static final long CLEAR_CONFIRM_MS = 7_000L;
    private static final long MAX_REGION_VOLUME = 250_000_000L;
    private static final long MAX_REGION_CHUNKS = 4_096L;

    private final BooleanSetting searchDiamonds = new BooleanSetting("Search Diamonds", true);
    private final BooleanSetting searchGold = new BooleanSetting("Search Gold", true);
    private final BooleanSetting searchNetherGold = new BooleanSetting("Search Nether Gold", false, searchGold::isEnabled);
    private final ModeSetting targetPriority = new ModeSetting("Target Priority", "Diamonds First", "Nearest", "Gold First");
    private final BooleanSetting loopAnarchies = new BooleanSetting("Loop Anarchies", false);
    private final NumberSetting delayBetweenAnarchies = new NumberSetting("Delay Between Anarchies", 2.2f, 0.5f, 60.0f, 0.1f);
    private final StringSetting warpCommand = new StringSetting("Warp Command", "/warp mine", 64);
    private final StringSetting anarchyCommandTemplate = new StringSetting("Anarchy Command Template", "/an{id}", 64);
    private final NumberSetting chunkLoadWait = new NumberSetting("Chunk Load Wait", 2.5f, 0.5f, 20.0f, 0.5f);
    private final NumberSetting warpExitDistance = new NumberSetting("Warp Exit Distance", 5.0f, 4.0f, 8.0f, 1.0f);
    private final NumberSetting scanBlocksPerTick = new NumberSetting("Scan Blocks Per Tick", 3000.0f, 100.0f, 20_000.0f, 100.0f);
    private final NumberSetting maxPathFailures = new NumberSetting("Max Path Failures", 3.0f, 1.0f, 10.0f, 1.0f);
    private final NumberSetting minimumPickaxeDurability = new NumberSetting("Minimum Pickaxe Durability", 40.0f, 1.0f, 1000.0f, 1.0f);
    private final BooleanSetting avoidLava = new BooleanSetting("Avoid Lava", true);
    private final BooleanSetting highlightOres = new BooleanSetting("Highlight Ores", true);
    private final BooleanSetting debugLogging = new BooleanSetting("Debug Logging", false);

    private final MinecraftClient client = MinecraftClient.getInstance();
    private final MineRegion region = new MineRegion();
    private final AnarchySwitcher anarchySwitcher = new AnarchySwitcher(client);
    private final OreScanner scanner = new OreScanner();
    private final MiningPathController pathController = new MiningPathController(client);
    private final BlockMiningController miningController = new BlockMiningController(client);
    private final Map<Long, Integer> targetFailures = new HashMap<>();
    private final Set<Long> inaccessibleTargets = new HashSet<>();
    private final Set<String> foundOreKeys = new HashSet<>();

    private MineTestState state = MineTestState.IDLE;
    private MineTestState resumeState = MineTestState.IDLE;
    private PathPurpose pathPurpose = PathPurpose.ORE;
    private boolean running;
    private boolean scannerInitialized;
    private boolean regionEntryReached;
    private boolean warpExitReached;
    private boolean teleportObserved;
    private int anarchyIndex;
    private int targetAnarchy = -1;
    private int commandAttempts;
    private int stableTicks;
    private int explorationFailures;
    private int warpExitAttempts;
    private long stateSince;
    private long sessionStartedAt;
    private long lastDebugAt;
    private long clearRequestedAt;
    private Vec3d warpStart;
    private Vec3d warpStableSample;
    private BlockPos warpExitOrigin;
    private Direction warpExitDirection = Direction.NORTH;
    private long warpStableSince;
    private ClientWorld knownWorld;
    private BlockPos explorationWaypoint;
    private OreTarget currentTarget;
    private boolean dropPathAttempted;
    private String reason = "не запущено";

    private int foundDiamonds;
    private int brokenDiamonds;
    private int foundGold;
    private int brokenGold;
    private int checkedAnarchies;
    private int inaccessibleCount;

    private MineTest() {}

    @Override
    public void onEnable() {
        super.onEnable();
        begin();
    }

    @Override
    public void onDisable() {
        boolean wasRunning = running;
        cleanupControllers();
        running = false;
        if (wasRunning && state != MineTestState.FINISHED && state != MineTestState.ERROR) {
            state = MineTestState.IDLE;
            reason = "модуль выключен";
        }
        super.onDisable();
    }

    @Override
    public JsonObject save() {
        JsonObject object = super.save();
        MineTestConfig.saveRegion(object, region);
        return object;
    }

    @Override
    public void load(JsonObject object) {
        MineTestConfig.loadRegion(object, region);
        super.load(object);
    }

    @EventTarget
    public void onUpdate(EventUpdate event) {
        if (!running) return;
        if (!gameReady()) {
            abort("соединение с сервером потеряно");
            return;
        }
        if (!client.player.isAlive()) {
            abort("игрок умер");
            return;
        }
        if (knownWorld != client.world && state != MineTestState.WAIT_FOR_ANARCHY && state != MineTestState.WAIT_FOR_WARP) {
            abort("измерение или игровой мир неожиданно изменился");
            return;
        }
        if (client.currentScreen != null) {
            pathController.releaseMovement();
            miningController.stop();
            if (state != MineTestState.PAUSED) {
                resumeState = state == MineTestState.MINE_TARGET ? MineTestState.PREPARE_MINING
                    : state == MineTestState.FOLLOW_PATH ? MineTestState.BUILD_PATH : state;
                transition(MineTestState.PAUSED, "открыто игровое меню");
            }
            return;
        }
        if (state == MineTestState.PAUSED) {
            transition(resumeState, "меню закрыто");
        }
        if (requiresInventorySpace(state) && !hasFreeInventorySlot()) {
            abort("инвентарь заполнен; предметы автоматически не выбрасывались");
            return;
        }

        switch (state) {
            case VALIDATE_POSITIONS -> validatePositions();
            case CHECK_INVENTORY -> checkInventory();
            case SELECT_ANARCHY -> selectAnarchy();
            case SWITCH_ANARCHY -> switchAnarchy();
            case WAIT_FOR_ANARCHY -> waitForAnarchy();
            case SEND_WARP_MINE -> sendWarpMine();
            case WAIT_FOR_WARP -> waitForWarp();
            case WAIT_FOR_CHUNKS -> waitForChunks();
            case SCAN_AREA -> scanArea();
            case SELECT_TARGET -> selectTarget();
            case BUILD_PATH -> buildPath();
            case FOLLOW_PATH -> followPath();
            case PREPARE_MINING -> prepareMining();
            case MINE_TARGET -> mineTarget();
            case COLLECT_DROP -> collectDrop();
            case RESCAN -> transition(MineTestState.SCAN_AREA, "повторное сканирование");
            case NEXT_ANARCHY -> nextAnarchy();
            case IDLE, PAUSED, ERROR, FINISHED -> { }
        }
        debugPeriodic();
    }

    @EventTarget
    public void onRender3D(EventRender3D event) {
        if (!highlightOres.isEnabled() || client.world == null || !scannerInitialized) return;
        for (OreTarget target : scanner.candidates()) {
            BlockPos pos = target.position();
            if (!region.contains(pos) || !client.world.isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4)) continue;
            if (!OreScanner.isConfiguredOre(client.world.getBlockState(pos),
                searchDiamonds.isEnabled(), searchGold.isEnabled(), searchNetherGold.isEnabled())) continue;
            int color = target.type() == OreTarget.Type.DIAMOND ? 0xFF38E8F0 : 0xFFFFC52E;
            OreHighlightRenderer.drawBox(new Box(pos).expand(0.002), color);
        }
    }

    public void commandPost1() {
        MineRegion.Point point = currentPoint();
        if (point == null) {
            MessageUtil.displayError("MineTest: нужно находиться в игровом мире");
            return;
        }
        region.setPost1(point);
        saveCurrentConfig();
        MessageUtil.displayInfo("MineTest: первая точка сохранена: " + point.coordinates());
    }

    public void commandPost2() {
        MineRegion.Point point = currentPoint();
        if (point == null) {
            MessageUtil.displayError("MineTest: нужно находиться в игровом мире");
            return;
        }
        region.setPost2(point);
        saveCurrentConfig();
        MessageUtil.displayInfo("MineTest: вторая точка сохранена: " + point.coordinates());
        if (region.isComplete() && !region.isSameDimension()) {
            MessageUtil.displayError("MineTest: точки находятся в разных измерениях; запуск невозможен");
        }
    }

    public void commandStart() {
        if (running) {
            MessageUtil.displayWarning("MineTest: процесс уже запущен");
            return;
        }
        if (!isEnabled()) toggle();
        else begin();
    }

    public void commandStop() {
        cleanupControllers();
        running = false;
        state = MineTestState.IDLE;
        reason = "остановлено командой пользователя";
        if (isEnabled()) toggle();
        MessageUtil.displayInfo("MineTest: остановлен, управление возвращено игроку");
    }

    public void commandClear() {
        long now = System.currentTimeMillis();
        if (now - clearRequestedAt > CLEAR_CONFIRM_MS) {
            clearRequestedAt = now;
            MessageUtil.displayWarning("MineTest: повторите .mine clear в течение 7 секунд для подтверждения");
            return;
        }
        clearRequestedAt = 0L;
        if (running) commandStop();
        region.clear();
        saveCurrentConfig();
        MessageUtil.displayInfo("MineTest: обе сохранённые точки удалены");
    }

    public void commandStatus() {
        MessageUtil.displayInfo("MineTest: модуль=" + (isEnabled() ? "включён" : "выключен")
            + ", процесс=" + (running ? "работает" : "остановлен") + ", стадия=" + state);
        MessageUtil.displayInfo("MineTest: область=" + region.boundsText());
        MessageUtil.displayInfo("MineTest: анархия=" + anarchySwitcher.currentAnarchy() + ", цель=" + targetText());
        MessageUtil.displayInfo("MineTest: добыто алмазной руды=" + brokenDiamonds + ", золотой руды=" + brokenGold
            + ", проверено анархий=" + checkedAnarchies);
        MessageUtil.displayInfo("MineTest: причина/ожидание=" + reason);
    }

    public MineRegion region() { return region; }
    public MineTestState state() { return state; }
    public boolean isRunning() { return running; }

    private void begin() {
        cleanupControllers();
        resetSessionStats();
        running = true;
        knownWorld = client.world;
        sessionStartedAt = System.currentTimeMillis();
        transition(MineTestState.VALIDATE_POSITIONS, "запуск");
    }

    private void validatePositions() {
        if (!gameReady()) {
            abort("для запуска нужно находиться на сервере");
            return;
        }
        if (!region.isComplete()) {
            abort("сначала сохраните обе точки: .mine post1 и .mine post2");
            return;
        }
        if (!region.isSameDimension()) {
            abort("post1 и post2 находятся в разных измерениях");
            return;
        }
        String currentDimension = currentDimension();
        if (!region.dimension().equals(currentDimension)) {
            abort("игрок находится в измерении " + currentDimension + ", а область сохранена в " + region.dimension());
            return;
        }
        if (region.volume() > MAX_REGION_VOLUME) {
            abort("область слишком велика для безопасного сканирования: " + region.volume() + " блоков");
            return;
        }
        if (regionChunkCount() > MAX_REGION_CHUNKS) {
            abort("область пересекает слишком много чанков для безопасного маршрута: " + regionChunkCount());
            return;
        }
        if (!serverMatches()) {
            abort("текущий сервер не совпадает с сервером сохранённых точек");
            return;
        }
        if (!anarchySwitcher.isSupportedServer()) {
            abort("сервер не распознан как поддерживаемый FunTime/CopyTime");
            return;
        }
        if (!searchDiamonds.isEnabled() && !searchGold.isEnabled() && !MineHelper2.INSTANCE.hasSelectedOres()) {
            abort("включите Search Diamonds/Search Gold или выберите руду в MineHelper2");
            return;
        }
        transition(MineTestState.CHECK_INVENTORY, "координаты и сервер проверены");
    }

    private void checkInventory() {
        BlockState reference = searchDiamonds.isEnabled() ? Blocks.DIAMOND_ORE.getDefaultState() : Blocks.GOLD_ORE.getDefaultState();
        BlockMiningController.ToolSelection pickaxe = miningController.findBestPickaxe(reference, minDurability());
        if (!pickaxe.available()) {
            abort(pickaxe.reason());
            return;
        }
        if (!hasFreeInventorySlot()) {
            abort("инвентарь заполнен");
            return;
        }
        transition(MineTestState.SELECT_ANARCHY, "кирка проверена, остаток прочности " + pickaxe.remainingDurability());
    }

    private void selectAnarchy() {
        if (anarchyIndex < 0 || anarchyIndex >= MineTestConfig.ANARCHIES.size()) {
            finish();
            return;
        }
        targetAnarchy = MineTestConfig.ANARCHIES.get(anarchyIndex);
        commandAttempts = 0;
        scannerInitialized = false;
        regionEntryReached = false;
        warpExitReached = false;
        warpExitAttempts = 0;
        currentTarget = null;
        targetFailures.clear();
        inaccessibleTargets.clear();
        explorationFailures = 0;
        transition(MineTestState.SWITCH_ANARCHY, "выбрана анархия " + targetAnarchy);
    }

    private void switchAnarchy() {
        if (anarchySwitcher.currentAnarchy() == targetAnarchy) {
            transition(MineTestState.SEND_WARP_MINE, "уже на нужной анархии");
            return;
        }
        if (commandAttempts >= MAX_COMMAND_ATTEMPTS) {
            skipAnarchy("не удалось перейти на анархию после " + commandAttempts + " попыток");
            return;
        }
        if (!anarchySwitcher.request(targetAnarchy, anarchyCommandTemplate.getValue())) {
            abort("неверный Anarchy Command Template: команда должна начинаться с / и содержать {id}");
            return;
        }
        commandAttempts++;
        knownWorld = client.world;
        transition(MineTestState.WAIT_FOR_ANARCHY, "ожидание подтверждения анархии " + targetAnarchy
            + " (попытка " + commandAttempts + ")");
    }

    private void waitForAnarchy() {
        if (knownWorld != client.world) knownWorld = client.world;
        if (anarchySwitcher.isConfirmed()) {
            knownWorld = client.world;
            commandAttempts = 0;
            transition(MineTestState.SEND_WARP_MINE, "переход на анархию подтверждён scoreboard/API");
            return;
        }
        if (elapsed() >= ANARCHY_CONFIRM_TIMEOUT_MS) {
            transition(MineTestState.SWITCH_ANARCHY, "таймаут подтверждения анархии");
        }
    }

    private void sendWarpMine() {
        if (commandAttempts >= MAX_COMMAND_ATTEMPTS) {
            skipAnarchy("/warp mine не подтвердился после " + commandAttempts + " попыток");
            return;
        }
        String command = normalizedServerCommand(warpCommand.getValue());
        if (command == null) {
            abort("Warp Command должна быть непустой и начинаться со слеша");
            return;
        }
        warpStart = client.player.getPos();
        warpStableSample = warpStart;
        warpStableSince = System.currentTimeMillis();
        knownWorld = client.world;
        teleportObserved = false;
        stableTicks = 0;
        client.getNetworkHandler().sendChatCommand(command.substring(1));
        commandAttempts++;
        transition(MineTestState.WAIT_FOR_WARP, "отправлена " + command + " (попытка " + commandAttempts + ")");
    }

    private void waitForWarp() {
        if (knownWorld != client.world) {
            knownWorld = client.world;
            teleportObserved = true;
        }
        if (warpStart != null && client.player.getPos().squaredDistanceTo(warpStart) > 16.0) teleportObserved = true;
        Vec3d currentPosition = client.player.getPos();
        if (warpStableSample == null || currentPosition.squaredDistanceTo(warpStableSample) > 0.01) {
            warpStableSample = currentPosition;
            warpStableSince = System.currentTimeMillis();
        }
        boolean coordinatesStable = System.currentTimeMillis() - warpStableSince >= 1_500L;
        boolean alreadyAtWarpAndStable = elapsed() >= 2_500L && coordinatesStable && playerChunkLoaded();
        if ((teleportObserved && coordinatesStable && playerChunkLoaded()) || alreadyAtWarpAndStable) {
            commandAttempts = 0;
            warpExitOrigin = client.player.getBlockPos().toImmutable();
            warpExitDirection = client.player.getHorizontalFacing();
            warpExitReached = false;
            warpExitAttempts = 0;
            ensureMineHelperEnabled();
            transition(MineTestState.WAIT_FOR_CHUNKS, teleportObserved
                ? "телепортация подтверждена, координаты стабилизировались"
                : "координаты стабильны; предполагается, что игрок уже был на /warp mine");
            return;
        }
        if (elapsed() >= WARP_TIMEOUT_MS) transition(MineTestState.SEND_WARP_MINE, "таймаут телепортации на шахту");
    }

    private void waitForChunks() {
        if (!playerChunkLoaded()) {
            stableTicks = 0;
            if (elapsed() > 15_000L) skipAnarchy("чанки около игрока не загрузились");
            return;
        }
        if (client.player.getVelocity().lengthSquared() < 0.0025) stableTicks++;
        else stableTicks = 0;
        long waitMs = (long) (chunkLoadWait.getCurrent() * 1000.0f);
        if (elapsed() < waitMs || stableTicks < 10) return;
        if (!warpExitReached) {
            int configuredDistance = Math.max(4, (int) warpExitDistance.getCurrent());
            int distance = Math.max(4, configuredDistance - warpExitAttempts);
            BlockPos origin = warpExitOrigin == null ? client.player.getBlockPos() : warpExitOrigin;
            explorationWaypoint = origin.offset(warpExitDirection, distance);
            pathPurpose = PathPurpose.WARP_EXIT;
            transition(MineTestState.BUILD_PATH, "выход с /warp mine: проход вперёд на " + distance
                + " блоков к " + coordinates(explorationWaypoint));
            return;
        }
        if (!scannerInitialized && !regionEntryReached) {
            if (region.contains(client.player.getBlockPos())) {
                regionEntryReached = true;
            } else {
                explorationWaypoint = nearestRegionEntry(client.player.getBlockPos());
                pathPurpose = PathPurpose.REGION_ENTRY;
                transition(MineTestState.BUILD_PATH, "выход с варпа и вход в область шахты к "
                    + coordinates(explorationWaypoint));
                return;
            }
        }
        if (!scannerInitialized) {
            scanner.reset(region);
            scannerInitialized = true;
        }
        transition(MineTestState.SCAN_AREA, "чанки загружены и позиция стабильна");
    }

    private void scanArea() {
        int checked = scanner.scanTick(client.world, region, Math.max(1, (int) scanBlocksPerTick.getCurrent()),
            searchDiamonds.isEnabled(), searchGold.isEnabled(), searchNetherGold.isEnabled());
        updateFoundStats();
        if (hasSelectableCandidate()) {
            transition(MineTestState.SELECT_TARGET, MineHelper2.INSTANCE.isEnabled()
                ? "MineHelper2 передал подсвеченные цели"
                : "найдены кандидаты руды");
            return;
        }
        if (checked > 0 || scanner.hasPendingLoadedWork(client.world)) return;
        if (MineHelper2.INSTANCE.isEnabled() && MineHelper2.INSTANCE.hasSelectedOres()
            && !MineHelper2.INSTANCE.isScanComplete()) return;
        explorationWaypoint = scanner.nextChunkWaypoint(client.world, region, client.player.getBlockY()).orElse(null);
        if (explorationWaypoint != null) {
            pathPurpose = PathPurpose.EXPLORE;
            transition(MineTestState.BUILD_PATH, "подгрузка участка у " + coordinates(explorationWaypoint));
            return;
        }
        if (scanner.isComplete()) transition(MineTestState.NEXT_ANARCHY, "вся область проверена, доступной руды не осталось");
        else transition(MineTestState.NEXT_ANARCHY, "оставшиеся участки не удалось безопасно загрузить");
    }

    private void selectTarget() {
        List<OreTarget> targets = candidateSnapshot();
        targets.removeIf(target -> inaccessibleTargets.contains(target.position().asLong()) || !isTargetStillValid(target));
        targets.sort(targetComparator());
        if (targets.isEmpty()) {
            transition(MineTestState.SCAN_AREA, "доступных кандидатов нет");
            return;
        }
        currentTarget = targets.getFirst();
        pathPurpose = PathPurpose.ORE;
        transition(MineTestState.BUILD_PATH, "выбрана " + currentTarget.registryId() + " @ " + coordinates(currentTarget.position()));
    }

    private void buildPath() {
        BlockPos start = client.player.getBlockPos();
        MiningPathController.PathResult result;
        if (pathPurpose == PathPurpose.ORE && currentTarget != null) {
            result = pathController.buildPathToOre(client.world, start, currentTarget.position(), region);
        } else if (pathPurpose == PathPurpose.WARP_EXIT) {
            result = pathController.buildPath(client.world, start, explorationWaypoint, region);
        } else if (pathPurpose == PathPurpose.REGION_ENTRY) {
            result = pathController.buildPathIntoRegion(client.world, start, explorationWaypoint, region);
        } else if (pathPurpose == PathPurpose.DROP) {
            result = pathController.buildPath(client.world, start, explorationWaypoint, region);
        } else {
            result = pathController.buildPathToward(client.world, start, explorationWaypoint, region);
        }
        if (result.success()) {
            transition(MineTestState.FOLLOW_PATH, "маршрут построен, длина " + result.length());
            return;
        }
        if (pathPurpose == PathPurpose.ORE) failCurrentTarget(result.reason());
        else if (pathPurpose == PathPurpose.WARP_EXIT) retryOrFinishWarpExit(result.reason());
        else if (pathPurpose == PathPurpose.REGION_ENTRY) {
            explorationFailures++;
            if (explorationFailures >= maxFailures()) skipAnarchy("не удалось выйти с варпа в область шахты: " + result.reason());
            else transition(MineTestState.WAIT_FOR_CHUNKS, "повтор маршрута от варпа: " + result.reason());
        }
        else if (pathPurpose == PathPurpose.DROP) {
            dropPathAttempted = true;
            transition(MineTestState.COLLECT_DROP, "к предмету нет безопасного пути: " + result.reason());
        } else {
            explorationFailures++;
            if (explorationFailures >= maxFailures()) {
                scanner.markChunkUnavailable(explorationWaypoint);
                explorationFailures = 0;
                transition(MineTestState.SCAN_AREA, "участок временно пропущен: " + result.reason());
            } else {
                transition(MineTestState.WAIT_FOR_CHUNKS, "повтор подгрузки территории: " + result.reason());
            }
        }
    }

    private void followPath() {
        MiningPathController.FollowResult result = pathController.tickFollow(this);
        switch (result) {
            case ARRIVED -> {
                BlockPos reachedGoal = pathController.goal();
                pathController.stop();
                if (pathPurpose == PathPurpose.ORE) transition(MineTestState.PREPARE_MINING, "достигнута позиция добычи");
                else if (pathPurpose == PathPurpose.WARP_EXIT) {
                    warpExitReached = true;
                    stableTicks = 0;
                    transition(MineTestState.WAIT_FOR_CHUNKS, "выход с /warp mine завершён");
                }
                else if (pathPurpose == PathPurpose.REGION_ENTRY) {
                    regionEntryReached = region.contains(client.player.getBlockPos())
                        || reachedGoal != null && region.contains(reachedGoal);
                    stableTicks = 0;
                    transition(MineTestState.WAIT_FOR_CHUNKS, "игрок вошёл в область шахты");
                }
                else if (pathPurpose == PathPurpose.DROP) {
                    dropPathAttempted = true;
                    transition(MineTestState.COLLECT_DROP, "достигнута безопасная позиция подбора");
                } else {
                    stableTicks = 0;
                    transition(MineTestState.WAIT_FOR_CHUNKS, "достигнута точка подгрузки территории");
                }
            }
            case BLOCKED, FAILED -> {
                pathController.stop();
                if (pathPurpose == PathPurpose.ORE) {
                    int failures = targetFailures.merge(currentTarget.position().asLong(), 1, Integer::sum);
                    if (failures >= maxFailures()) failCurrentTarget("маршрут заблокировался " + failures + " раз");
                    else transition(MineTestState.BUILD_PATH, "мир изменился, перестроение пути " + failures + "/" + maxFailures());
                } else if (pathPurpose == PathPurpose.WARP_EXIT) {
                    retryOrFinishWarpExit("маршрут вперёд заблокирован");
                } else if (pathPurpose == PathPurpose.EXPLORE) {
                    explorationFailures++;
                    if (explorationFailures >= maxFailures()) {
                        scanner.markChunkUnavailable(explorationWaypoint);
                        explorationFailures = 0;
                        transition(MineTestState.SCAN_AREA, "заблокированный участок пропущен");
                    } else transition(MineTestState.BUILD_PATH, "маршрут подгрузки заблокирован");
                } else if (pathPurpose == PathPurpose.DROP) {
                    dropPathAttempted = true;
                    transition(MineTestState.COLLECT_DROP, "путь к выпавшему предмету изменился");
                } else {
                    explorationFailures++;
                    transition(explorationFailures >= maxFailures() ? MineTestState.NEXT_ANARCHY : MineTestState.BUILD_PATH,
                        "маршрут от варпа заблокирован");
                }
            }
            case MOVING -> { }
        }
    }

    private void prepareMining() {
        if (currentTarget == null || !isTargetStillValid(currentTarget)) {
            currentTarget = null;
            transition(MineTestState.RESCAN, "цель исчезла до начала добычи");
            return;
        }
        BlockMiningController.PrepareResult result = miningController.prepare(currentTarget, region, minDurability(), avoidLava.isEnabled());
        if (!result.ready()) {
            failCurrentTarget(result.reason());
            return;
        }
        transition(MineTestState.MINE_TARGET, "кирка выбрана, остаток прочности " + result.tool().remainingDurability());
    }

    private void mineTarget() {
        if (currentTarget == null) {
            transition(MineTestState.RESCAN, "цель очищена");
            return;
        }
        BlockMiningController.MineResult result = miningController.tick(currentTarget, region, minDurability());
        if (result.status() == BlockMiningController.Status.MINING) return;
        if (result.status() == BlockMiningController.Status.FAILED) {
            failCurrentTarget(result.reason());
            return;
        }
        scanner.remove(currentTarget.position());
        MineHelper2.INSTANCE.removeHighlight(currentTarget.position());
        if (currentTarget.type() == OreTarget.Type.DIAMOND) brokenDiamonds++;
        else if (currentTarget.type() == OreTarget.Type.GOLD) brokenGold++;
        dropPathAttempted = false;
        transition(MineTestState.COLLECT_DROP, "сервер подтвердил разрушение блока");
    }

    private void collectDrop() {
        pathController.releaseMovement();
        if (!dropPathAttempted && elapsed() >= 350L && currentTarget != null) {
            Box searchBox = Box.of(Vec3d.ofCenter(currentTarget.position()), 10.0, 8.0, 10.0);
            ItemEntity nearest = client.world.getEntitiesByClass(ItemEntity.class, searchBox,
                    item -> item.isAlive() && !item.getStack().isEmpty())
                .stream().min(Comparator.comparingDouble(item -> item.squaredDistanceTo(client.player))).orElse(null);
            dropPathAttempted = true;
            if (nearest != null && nearest.squaredDistanceTo(client.player) > 2.25
                && region.contains(nearest.getBlockPos())) {
                explorationWaypoint = nearest.getBlockPos();
                pathPurpose = PathPurpose.DROP;
                transition(MineTestState.BUILD_PATH, "безопасный подход к выпавшему предмету");
                return;
            }
        }
        if (elapsed() < 1_500L) return;
        currentTarget = null;
        transition(MineTestState.RESCAN, "дано время на безопасный подбор выпавшего предмета");
    }

    private void nextAnarchy() {
        pathController.stop();
        miningController.stop();
        if (elapsed() < (long) (delayBetweenAnarchies.getCurrent() * 1000.0f)) return;
        checkedAnarchies++;
        anarchyIndex++;
        if (anarchyIndex >= MineTestConfig.ANARCHIES.size()) {
            if (!loopAnarchies.isEnabled()) {
                finish();
                return;
            }
            anarchyIndex = 0;
        }
        transition(MineTestState.SELECT_ANARCHY, "переход к следующей анархии");
    }

    private void skipAnarchy(String why) {
        commandAttempts = 0;
        anarchySwitcher.reset();
        transition(MineTestState.NEXT_ANARCHY, why);
    }

    private void failCurrentTarget(String why) {
        miningController.stop();
        pathController.stop();
        if (currentTarget != null && inaccessibleTargets.add(currentTarget.position().asLong())) inaccessibleCount++;
        transition(MineTestState.SELECT_TARGET, "цель пропущена: " + why);
    }

    private void retryOrFinishWarpExit(String why) {
        warpExitAttempts++;
        stableTicks = 0;
        if (warpExitAttempts >= 2) {
            warpExitReached = true;
            transition(MineTestState.WAIT_FOR_CHUNKS,
                "не удалось пройти 5/4 блока с варпа; продолжаем с текущей позиции: " + why);
        } else {
            transition(MineTestState.WAIT_FOR_CHUNKS, "повтор выхода с варпа на 4 блока: " + why);
        }
    }

    private boolean isTargetStillValid(OreTarget target) {
        if (target == null || !region.contains(target.position())) return false;
        if (!client.world.isChunkLoaded(target.position().getX() >> 4, target.position().getZ() >> 4)) return false;
        BlockState state = client.world.getBlockState(target.position());
        String registryId = net.minecraft.registry.Registries.BLOCK.getId(state.getBlock()).toString();
        if (!registryId.equals(target.registryId())) return false;
        if (MineHelper2.INSTANCE.isEnabled()) return MineHelper2.INSTANCE.isSelectedOre(state);
        return OreScanner.isConfiguredOre(state, searchDiamonds.isEnabled(), searchGold.isEnabled(), searchNetherGold.isEnabled());
    }

    private boolean hasSelectableCandidate() {
        for (OreTarget target : candidateSnapshot()) {
            if (!inaccessibleTargets.contains(target.position().asLong()) && isTargetStillValid(target)) return true;
        }
        return false;
    }

    private List<OreTarget> candidateSnapshot() {
        if (MineHelper2.INSTANCE.isEnabled()) {
            return new ArrayList<>(MineHelper2.INSTANCE.highlightedTargets());
        }
        return new ArrayList<>(scanner.candidates());
    }

    private Comparator<OreTarget> targetComparator() {
        Comparator<OreTarget> distance = Comparator.comparingDouble(target -> target.squaredDistanceTo(
            client.player.getX(), client.player.getY(), client.player.getZ()));
        if (targetPriority.is("Nearest")) return distance;
        OreTarget.Type first = targetPriority.is("Gold First") ? OreTarget.Type.GOLD : OreTarget.Type.DIAMOND;
        return Comparator.comparingInt((OreTarget target) -> target.type() == first ? 0 : 1).thenComparing(distance);
    }

    private void updateFoundStats() {
        for (OreTarget target : scanner.candidates()) {
            String key = targetAnarchy + ":" + target.type() + ":" + target.position().asLong();
            if (!foundOreKeys.add(key)) continue;
            if (target.type() == OreTarget.Type.DIAMOND) foundDiamonds++;
            else if (target.type() == OreTarget.Type.GOLD) foundGold++;
        }
    }

    private void ensureMineHelperEnabled() {
        if (!MineHelper2.INSTANCE.isEnabled()) MineHelper2.INSTANCE.toggle();
    }

    private void finish() {
        cleanupControllers();
        running = false;
        state = MineTestState.FINISHED;
        reason = "последовательность анархий завершена";
        MessageUtil.displayInfo(summaryText());
        if (isEnabled()) setToggled(false);
    }

    private void abort(String why) {
        cleanupControllers();
        running = false;
        state = MineTestState.ERROR;
        reason = why;
        MessageUtil.displayError("MineTest: остановлен: " + why);
        if (isEnabled()) setToggled(false);
    }

    private void cleanupControllers() {
        pathController.stop();
        miningController.stop();
        anarchySwitcher.reset();
        currentTarget = null;
        explorationWaypoint = null;
        warpStart = null;
        warpStableSample = null;
        warpExitOrigin = null;
        warpStableSince = 0L;
        stableTicks = 0;
        commandAttempts = 0;
        scannerInitialized = false;
        regionEntryReached = false;
        warpExitReached = false;
        warpExitAttempts = 0;
    }

    private void transition(MineTestState next, String why) {
        state = next;
        reason = why;
        stateSince = System.currentTimeMillis();
        if (debugLogging.isEnabled()) {
            MessageUtil.displayInfo("MineTest debug: " + next + " | анархия=" + targetAnarchy + " | " + why);
        }
    }

    private void debugPeriodic() {
        if (!debugLogging.isEnabled() || System.currentTimeMillis() - lastDebugAt < 5_000L) return;
        lastDebugAt = System.currentTimeMillis();
        String pickaxe = "нет";
        if (client.player != null && client.world != null) {
            BlockState reference = currentTarget == null ? Blocks.DIAMOND_ORE.getDefaultState() : client.world.getBlockState(currentTarget.position());
            BlockMiningController.ToolSelection tool = miningController.findBestPickaxe(reference, minDurability());
            if (tool.available()) pickaxe = "слот " + tool.inventorySlot() + ", остаток " + tool.remainingDurability();
        }
        MessageUtil.displayInfo("MineTest debug: state=" + state + ", area=" + region.boundsText()
            + ", loadedChunks=" + scanner.loadedChunks() + ", checkedBlocks=" + scanner.checkedBlocks()
            + ", diamonds=" + scanner.diamondCandidates() + ", gold=" + scanner.goldCandidates()
            + ", target=" + targetText() + ", path=" + pathController.pathLength()
            + ", pickaxe=" + pickaxe + ", reason=" + reason);
    }

    private void resetSessionStats() {
        anarchyIndex = 0;
        targetAnarchy = -1;
        foundDiamonds = 0;
        brokenDiamonds = 0;
        foundGold = 0;
        brokenGold = 0;
        checkedAnarchies = 0;
        inaccessibleCount = 0;
        foundOreKeys.clear();
        targetFailures.clear();
        inaccessibleTargets.clear();
        lastDebugAt = 0L;
    }

    private MineRegion.Point currentPoint() {
        if (client.player == null || client.world == null) return null;
        BlockPos pos = BlockPos.ofFloored(client.player.getPos());
        return new MineRegion.Point(pos.getX(), pos.getY(), pos.getZ(), currentDimension(), currentServerId());
    }

    private boolean gameReady() {
        return client.player != null && client.world != null && client.getNetworkHandler() != null;
    }

    private boolean playerChunkLoaded() {
        BlockPos pos = client.player.getBlockPos();
        return client.world.isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4);
    }

    private boolean hasFreeInventorySlot() {
        if (client.player == null) return false;
        int size = Math.min(36, client.player.getInventory().size());
        for (int slot = 0; slot < size; slot++) if (client.player.getInventory().getStack(slot).isEmpty()) return true;
        return false;
    }

    private boolean requiresInventorySpace(MineTestState current) {
        return current == MineTestState.SCAN_AREA || current == MineTestState.SELECT_TARGET
            || current == MineTestState.BUILD_PATH || current == MineTestState.FOLLOW_PATH
            || current == MineTestState.PREPARE_MINING || current == MineTestState.MINE_TARGET
            || current == MineTestState.COLLECT_DROP || current == MineTestState.RESCAN;
    }

    private boolean serverMatches() {
        String saved = region.serverId();
        String current = currentServerId();
        return saved == null || saved.isBlank() || current == null || saved.equalsIgnoreCase(current);
    }

    private long regionChunkCount() {
        long x = (long) Math.floorDiv(region.maxX(), 16) - Math.floorDiv(region.minX(), 16) + 1L;
        long z = (long) Math.floorDiv(region.maxZ(), 16) - Math.floorDiv(region.minZ(), 16) + 1L;
        return x > Long.MAX_VALUE / z ? Long.MAX_VALUE : x * z;
    }

    private BlockPos nearestRegionEntry(BlockPos from) {
        return new BlockPos(
            Math.max(region.minX(), Math.min(region.maxX(), from.getX())),
            Math.max(region.minY(), Math.min(region.maxY(), from.getY())),
            Math.max(region.minZ(), Math.min(region.maxZ(), from.getZ()))
        );
    }

    private String currentDimension() {
        return client.world == null ? "unknown" : client.world.getRegistryKey().getValue().toString();
    }

    private String currentServerId() {
        if (client.getNetworkHandler() == null || client.getNetworkHandler().getServerInfo() == null) return null;
        return client.getNetworkHandler().getServerInfo().address.toLowerCase(Locale.ROOT);
    }

    private String normalizedServerCommand(String command) {
        if (command == null) return null;
        String trimmed = command.trim();
        return trimmed.startsWith("/") && trimmed.length() > 1 ? trimmed : null;
    }

    private void saveCurrentConfig() {
        if (VurstVisual.getInstance().getConfigManager() != null) {
            VurstVisual.getInstance().getConfigManager().saveConfig("current_config");
        }
    }

    private int minDurability() { return Math.max(1, (int) minimumPickaxeDurability.getCurrent()); }
    private int maxFailures() { return Math.max(1, (int) maxPathFailures.getCurrent()); }
    private long elapsed() { return System.currentTimeMillis() - stateSince; }

    private String targetText() {
        return currentTarget == null ? "нет" : currentTarget.registryId() + " @ " + coordinates(currentTarget.position());
    }

    private String summaryText() {
        long seconds = Math.max(0L, (System.currentTimeMillis() - sessionStartedAt) / 1000L);
        return "MineTest: завершено за " + seconds + " с; найдено алмазной=" + foundDiamonds
            + ", сломано алмазной=" + brokenDiamonds + ", найдено золотой=" + foundGold
            + ", сломано золотой=" + brokenGold + ", проверено анархий=" + checkedAnarchies
            + ", недоступных целей=" + inaccessibleCount;
    }

    private static String coordinates(BlockPos pos) {
        return pos.getX() + ", " + pos.getY() + ", " + pos.getZ();
    }

    private enum PathPurpose {
        ORE,
        WARP_EXIT,
        EXPLORE,
        REGION_ENTRY,
        DROP
    }
}
