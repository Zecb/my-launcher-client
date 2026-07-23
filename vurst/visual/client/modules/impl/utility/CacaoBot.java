package vurst.visual.client.modules.impl.utility;

import com.darkmagician6.eventapi.EventTarget;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.ItemEntity;
import net.minecraft.item.Items;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import vurst.visual.VurstVisual;
import vurst.visual.base.events.impl.player.EventUpdate;
import vurst.visual.client.modules.api.Category;
import vurst.visual.client.modules.api.Module;
import vurst.visual.client.modules.api.ModuleAnnotation;
import vurst.visual.client.modules.api.setting.Setting;
import vurst.visual.client.modules.impl.utility.cacao.CacaoBotState;
import vurst.visual.client.modules.impl.utility.cacao.CacaoProfileStore;
import vurst.visual.client.modules.impl.utility.cacao.CacaoRegion;
import vurst.visual.client.modules.impl.utility.cacao.CacaoScanSnapshot;
import vurst.visual.client.modules.impl.utility.cacao.CacaoSettings;
import vurst.visual.client.modules.impl.utility.cacao.CacaoStatistics;
import vurst.visual.client.modules.impl.utility.cacao.CocoaFarmHandler;
import vurst.visual.client.modules.impl.utility.cacao.CocoaPlant;
import vurst.visual.client.modules.impl.utility.cacao.DropCollector;
import vurst.visual.client.modules.impl.utility.cacao.HarvestController;
import vurst.visual.client.modules.impl.utility.cacao.IncrementalFarmScanner;
import vurst.visual.client.modules.impl.utility.cacao.InteractionUtil;
import vurst.visual.client.modules.impl.utility.cacao.InventoryPolicy;
import vurst.visual.client.modules.impl.utility.cacao.ReplantController;
import vurst.visual.client.modules.impl.utility.cacao.RoutePlanner;
import vurst.visual.client.modules.impl.utility.cacao.SafePathController;
import vurst.visual.client.modules.impl.utility.cacao.SafetyMonitor;
import vurst.visual.client.modules.impl.utility.cacao.StorageController;
import vurst.visual.client.modules.impl.utility.cacao.StorageScanner;
import vurst.visual.client.modules.impl.utility.cacao.StorageSelectionPolicy;
import vurst.visual.client.modules.impl.utility.cacao.StorageTarget;
import vurst.visual.client.modules.impl.utility.cacao.ToolController;
import vurst.visual.utility.game.other.MessageUtil;

@ModuleAnnotation(name = "CacaoBot", category = Category.MOVEMENT,
    description = "Автоматический законный сбор, подбор, посадка и хранение какао")
public final class CacaoBot extends Module {
    public static final CacaoBot INSTANCE = new CacaoBot();
    private static final long MAX_REGION_VOLUME = 1_000_000L;
    private static final long MAX_REGION_CHUNKS = 64L;

    private final MinecraftClient client = MinecraftClient.getInstance();
    private final CacaoSettings settings = new CacaoSettings();
    private final CacaoProfileStore profiles = new CacaoProfileStore();
    private final CacaoStatistics statistics = new CacaoStatistics();
    private final CocoaFarmHandler farmHandler = new CocoaFarmHandler(client);
    private final IncrementalFarmScanner scanner = new IncrementalFarmScanner(farmHandler);
    private final RoutePlanner routePlanner = new RoutePlanner();
    private final SafePathController path = new SafePathController(client);
    private final ToolController tools = new ToolController(client);
    private final HarvestController harvester = new HarvestController(client, farmHandler);
    private final DropCollector drops = new DropCollector(client);
    private final ReplantController replanter = new ReplantController(client);
    private final StorageController storageController = new StorageController(client);
    private final SafetyMonitor safety = new SafetyMonitor(client);
    private final Set<Long> rejectedStorages = new HashSet<>();
    private final List<BlockPos> plantingErrors = new ArrayList<>();

    private CacaoBotState state = CacaoBotState.IDLE;
    private CacaoBotState resumeState = CacaoBotState.SCANNING;
    private CacaoScanSnapshot snapshot = CacaoScanSnapshot.empty();
    private List<CocoaPlant> route = List.of();
    private CocoaPlant target;
    private StorageTarget storage;
    private PathPurpose pathPurpose = PathPurpose.CROP;
    private BlockPos pathTarget;
    private BlockPos returnPosition;
    private BlockPos lastSafePosition;
    private boolean running;
    private boolean validatingScan;
    private boolean summaryScan;
    private boolean pauseAfterReturn;
    private long stateSince;
    private long nextScanAt;
    private long harvestedAt;
    private int beansBeforeHarvest;
    private int pathAttempts;
    private int consecutivePlantingFailures;
    private String reason = "не запущен";

    private CacaoBot() {
        ClientPlayConnectionEvents.DISCONNECT.register((handler, disconnectedClient) -> {
            if (!running) return;
            path.stop(); harvester.stop(); replanter.reset(); drops.reset();
            disconnectedClient.options.forwardKey.setPressed(false);
            disconnectedClient.options.backKey.setPressed(false);
            disconnectedClient.options.leftKey.setPressed(false);
            disconnectedClient.options.rightKey.setPressed(false);
            disconnectedClient.options.jumpKey.setPressed(false);
            disconnectedClient.options.sprintKey.setPressed(false);
            resumeState = CacaoBotState.SCANNING;
            if (settings.pauseOnDisconnect.isEnabled()) {
                state = CacaoBotState.PAUSED;
                reason = "соединение потеряно; автоматического переподключения нет";
            } else {
                state = CacaoBotState.ERROR;
                reason = "соединение потеряно";
                running = false;
            }
        });
    }

    @Override
    public List<Setting> getSettings() { return settings.all(); }

    @Override
    public String getDisplayName() { return "КакаоБот"; }

    @Override
    public void onEnable() {
        super.onEnable();
        if (!running) { state = CacaoBotState.IDLE; reason = "модуль готов; используйте .cacao-bot start"; }
    }

    @Override
    public void onDisable() {
        cleanup(); running = false; summaryScan = false; validatingScan = false;
        state = CacaoBotState.IDLE; reason = "модуль выключен";
        super.onDisable();
    }

    @Override
    public JsonObject save() {
        JsonObject out = super.save();
        out.add("CacaoProfiles", profiles.toJson());
        out.add("CacaoAllTimeStatistics", statistics.saveAllTime());
        return out;
    }

    @Override
    public void load(JsonObject object) {
        if (object != null) {
            settings.migrateLegacy(object);
            profiles.fromJson(object.getAsJsonObject("CacaoProfiles"));
            statistics.loadAllTime(object.getAsJsonObject("CacaoAllTimeStatistics"));
        }
        super.load(object);
    }

    @EventTarget
    public void onUpdate(EventUpdate event) {
        if (summaryScan && !running) { tickSummaryScan(); return; }
        if (!running) return;
        SafetyMonitor.Decision decision = safety.check(settings, state);
        if (decision.action() == SafetyMonitor.Decision.Action.STOP) { fail(decision.reason()); return; }
        if (decision.action() == SafetyMonitor.Decision.Action.PAUSE) {
            if (state != CacaoBotState.PAUSED) pauseAutomatically(decision.reason());
            return;
        }
        if (state == CacaoBotState.PAUSED) return;
        CacaoProfileStore.Profile profile = activeProfile();
        if (profile == null || !profile.region().isComplete()) { fail("профиль рабочей области недоступен"); return; }
        if (outsideAllowedRadius(profile.region())) { pauseAutomatically("игрок оказался слишком далеко от рабочей области"); return; }
        if (client.player.isOnGround() && client.player.getVelocity().lengthSquared() < 0.2) {
            lastSafePosition = client.player.getBlockPos().toImmutable();
        }
        try {
            switch (state) {
                case VALIDATING -> validate(profile);
                case SCANNING -> scan(profile);
                case SELECTING_TARGET -> selectTarget(profile);
                case PATHFINDING -> buildPath(profile);
                case MOVING_TO_CROP, MOVING_TO_CHEST, RETURNING -> followPath();
                case EQUIPPING_AXE -> equipAxe(profile);
                case BREAKING -> breakCrop(profile);
                case COLLECTING_DROPS -> collectDrops(profile);
                case EQUIPPING_COCOA -> equipCocoa();
                case REPLANTING -> replant(profile);
                case SEARCHING_CHEST -> searchChest(profile);
                case OPENING_CHEST -> openChest();
                case DEPOSITING -> deposit(profile);
                case WAITING_FOR_GROWTH -> waitForGrowth();
                case RECOVERING -> recover(profile);
                case IDLE, PAUSED, ERROR -> { }
            }
        } catch (RuntimeException exception) {
            statistics.error();
            fail("внутренняя ошибка: " + exception.getClass().getSimpleName() + ": " + exception.getMessage());
        }
    }

    public void commandPos1() { setPosition(true); }
    public void commandPos2() { setPosition(false); }

    private void setPosition(boolean first) {
        CacaoProfileStore.Profile profile = ensureProfile();
        if (profile == null || client.player == null) { MessageUtil.displayError("CacaoBot: нужно находиться в мире"); return; }
        BlockPos pos = client.player.getBlockPos().toImmutable();
        CacaoRegion.Point point = new CacaoRegion.Point(pos.getX(), pos.getY(), pos.getZ(), profile.key());
        if (first) profile.region().setPos1(point); else profile.region().setPos2(point);
        saveCurrentConfig();
        MessageUtil.displayInfo("CacaoBot: " + (first ? "pos1" : "pos2") + " = " + point.coordinates());
        if (profile.region().isComplete()) {
            MessageUtil.displayInfo("CacaoBot: область " + profile.region().dimensionsText() + ", чанков="
                + profile.region().chunkCount() + ", блоков=" + profile.region().volume());
            beginSummaryScan(profile);
        }
    }

    public void commandChest() {
        CacaoProfileStore.Profile profile = ensureProfile();
        if (profile == null || client.world == null || !(client.crosshairTarget instanceof BlockHitResult hit)) {
            MessageUtil.displayError("CacaoBot: наведитесь на сундук, бочку или разрешённый шалкер"); return;
        }
        if (profile.region().isComplete() && !profile.region().contains(hit.getBlockPos())) {
            MessageUtil.displayError("CacaoBot: выбранное хранилище находится вне рабочей области"); return;
        }
        StorageTarget inspected = StorageScanner.inspect(client, hit.getBlockPos(), settings, true);
        if (inspected == null) { MessageUtil.displayError("CacaoBot: блок не является доступным разрешённым хранилищем"); return; }
        profile.setManualChest(hit.getBlockPos()); saveCurrentConfig();
        MessageUtil.displayInfo("CacaoBot: приоритетное хранилище = " + coordinates(hit.getBlockPos()));
    }

    public void commandStart() {
        if (running) { MessageUtil.displayWarning("CacaoBot: уже работает, состояние " + state); return; }
        if (!isEnabled()) toggle();
        CacaoProfileStore.Profile profile = activeProfile();
        if (profile == null || !profile.region().isComplete()) { fail("сначала задайте .cacao-bot pos1 и pos2"); return; }
        cleanup(); statistics.startSession(); plantingErrors.clear(); rejectedStorages.clear();
        running = true; validatingScan = false; summaryScan = false; lastSafePosition = client.player == null ? null : client.player.getBlockPos();
        transition(CacaoBotState.VALIDATING, "запуск и проверка условий");
    }

    public void commandStop() {
        cleanup(); running = false; summaryScan = false; state = CacaoBotState.IDLE; reason = "остановлен пользователем";
        if (isEnabled()) toggle();
        MessageUtil.displayInfo("CacaoBot: остановлен; движение, клавиши и экран контейнера освобождены");
    }

    public void commandPause() {
        if (!running) { MessageUtil.displayWarning("CacaoBot: процесс не запущен"); return; }
        pauseAutomatically("пауза пользователя");
    }

    public void commandResume() {
        if (!running || state != CacaoBotState.PAUSED) { MessageUtil.displayWarning("CacaoBot: нет приостановленного процесса"); return; }
        if (client.player == null || client.world == null || !client.player.isAlive()) {
            MessageUtil.displayError("CacaoBot: возобновление невозможно — игрок или мир недоступны"); return;
        }
        CacaoBotState next = resumeState == CacaoBotState.BREAKING || resumeState == CacaoBotState.DEPOSITING
            ? CacaoBotState.SCANNING : resumeState;
        transition(next, "возобновлено пользователем");
    }

    public void commandClear() {
        CacaoRegion.ProfileKey key = currentKey();
        if (key == null) { MessageUtil.displayError("CacaoBot: мир недоступен"); return; }
        if (running) commandStop();
        profiles.clear(key); saveCurrentConfig();
        MessageUtil.displayInfo("CacaoBot: область и выбранный сундук текущего мира удалены");
    }

    public void commandSettings() {
        MessageUtil.displayInfo("CacaoBot: режим топора=" + settings.toolMode.get() + ", минимальная прочность=" + settings.minimumDurability()
            + ", посадка=" + settings.replantMode.get() + ", маршрут=" + settings.routeMode.get());
        MessageUtil.displayInfo("CacaoBot: резерв=" + settings.reserve() + ", порог выгрузки=" + (int) settings.depositThreshold.getCurrent()
            + ", минимум свободных слотов=" + settings.freeSlotsThreshold() + ", радиус подбора=" + settings.pickupRadius.getCurrent());
        MessageUtil.displayInfo("CacaoBot: интервалы сканирования/роста=" + settings.rescanInterval.getCurrent() + "/"
            + settings.growthCheckInterval.getCurrent() + " с, максимальная длина пути=" + settings.maxPathDistance.getCurrent());
    }

    public void commandStatus() {
        CacaoProfileStore.Profile profile = activeProfile();
        int beans = client.player == null ? 0 : InventoryPolicy.count(client.player.getInventory(), Items.COCOA_BEANS);
        long seconds = statistics.runtimeMs() / 1000L;
        MessageUtil.displayInfo("CacaoBot: состояние=" + stateText(state) + ", работает=" + running + ", время=" + seconds + " с, причина=" + reason);
        MessageUtil.displayInfo("CacaoBot: цикл: " + statistics.cycle.compact());
        MessageUtil.displayInfo("CacaoBot: сессия: " + statistics.session.compact());
        MessageUtil.displayInfo("CacaoBot: всё время: " + statistics.allTime.compact());
        MessageUtil.displayInfo("CacaoBot: бобов в инвентаре=" + beans + ", цель="
            + (target == null ? "нет" : coordinates(target.position())) + ", сундук="
            + (storage == null ? profile == null || profile.manualChest() == null ? "нет" : coordinates(profile.manualChest()) : coordinates(storage.position())));
        MessageUtil.displayInfo("CacaoBot: ошибок=" + statistics.session.errors + ", невосстановленных посадок=" + plantingErrors.size()
            + ", до сканирования=" + Math.max(0L, nextScanAt - System.currentTimeMillis()) / 1000L + " с");
        diagnoseLookedAtCocoa(profile);
    }

    private void validate(CacaoProfileStore.Profile profile) {
        if (client.player == null || client.world == null || client.getNetworkHandler() == null) { fail("нужно находиться в игровом мире"); return; }
        CacaoRegion region = profile.region();
        if (!region.matches(profile.key())) { fail("pos1 и pos2 принадлежат другому серверу, миру или измерению"); return; }
        if (region.volume() <= 0 || region.volume() > MAX_REGION_VOLUME) { fail("объём области превышает " + MAX_REGION_VOLUME + " блоков"); return; }
        if (region.chunkCount() > MAX_REGION_CHUNKS) { fail("область пересекает больше " + MAX_REGION_CHUNKS + " чанков"); return; }
        if (outsideAllowedRadius(region)) { fail("игрок находится слишком далеко от рабочей области"); return; }
        if (!allChunksLoaded(region)) { fail("не все чанки рабочей области загружены"); return; }
        ToolController.ToolSelection axe = tools.selectAxe(Blocks.COCOA.getDefaultState(), settings.toolMode.get(), settings.minimumDurability());
        if (!axe.available()) { fail(axe.reason()); return; }
        if (InventoryPolicy.freeMainSlots(client.player.getInventory()) <= 0) { fail("в инвентаре нет свободных слотов"); return; }
        int beans = InventoryPolicy.count(client.player.getInventory(), Items.COCOA_BEANS);
        if (beans < 3) { fail("для повторной посадки нужно минимум 3 какао-боба"); return; }
        scanner.reset(); validatingScan = true; statistics.newCycle();
        transition(CacaoBotState.SCANNING, "порционная проверка фермы и хранилищ");
    }

    private void scan(CacaoProfileStore.Profile profile) {
        scanner.scanTick(client.world, profile.region(), settings, client.player.getPos(),
            Math.max(32, (int) settings.scanBlocksPerTick.getCurrent()));
        snapshot = scanner.snapshot();
        if (!snapshot.complete()) return;
        if (validatingScan) { finishValidation(profile); return; }
        prepareAfterScan(profile);
    }

    private void finishValidation(CacaoProfileStore.Profile profile) {
        validatingScan = false;
        List<StorageTarget> candidates = storageCandidates(profile);
        StorageTarget selected = StorageSelectionPolicy.select(candidates);
        if (selected == null) { fail("в области нет доступного хранилища со свободным местом"); return; }
        BlockPos reachTarget = !snapshot.allPlants().isEmpty() ? snapshot.allPlants().getFirst().position()
            : !snapshot.jungleLogs().isEmpty() ? snapshot.jungleLogs().getFirst() : null;
        if (reachTarget != null) {
            SafePathController.PathResult cropPath = path.buildPathToInteract(client.world, client.player.getBlockPos(), reachTarget,
                (int) settings.maxPathDistance.getCurrent(), (int) settings.maxFallHeight.getCurrent());
            path.stop();
            if (!cropPath.success()) { fail("нет законного маршрута к ферме: " + cropPath.reason()); return; }
        }
        SafePathController.PathResult chestPath = path.buildPathToInteract(client.world, client.player.getBlockPos(), selected.position(),
            (int) settings.maxPathDistance.getCurrent(), (int) settings.maxFallHeight.getCurrent());
        path.stop();
        if (!chestPath.success()) { fail("нет законного маршрута к хранилищу: " + chestPath.reason()); return; }
        MessageUtil.displayInfo("CacaoBot: проверка завершена — какао=" + snapshot.allPlants().size()
            + ", зрелых=" + snapshot.maturePlants().size() + ", брёвен=" + snapshot.jungleLogs().size()
            + ", хранилищ=" + candidates.size());
        prepareAfterScan(profile);
    }

    private void prepareAfterScan(CacaoProfileStore.Profile profile) {
        route = routePlanner.order(snapshot.maturePlants().stream()
            .filter(CocoaPlant::approachable).toList(), client.player.getBlockPos(), settings.routeMode.get());
        if (route.isEmpty() && settings.replantMode.is(CacaoSettings.REPLANT_FILL)) route = emptySides(profile.region());
        if (!route.isEmpty()) { transition(CacaoBotState.SELECTING_TARGET, "подготовлено целей: " + route.size()); return; }
        if (shouldDeposit()) { transition(CacaoBotState.SEARCHING_CHEST, "цикл завершён, выгрузка излишков"); return; }
        nextScanAt = System.currentTimeMillis() + settings.growthCheckIntervalMs();
        transition(CacaoBotState.WAITING_FOR_GROWTH, "зрелых растений нет");
    }

    private void selectTarget(CacaoProfileStore.Profile profile) {
        while (!route.isEmpty()) {
            CocoaPlant candidate = route.getFirst();
            route = new ArrayList<>(route.subList(1, route.size()));
            BlockState state = client.world.getBlockState(candidate.position());
            boolean fill = candidate.age() < 0;
            if ((!fill && farmHandler.isHarvestable(state)) || (fill && state.isAir()
                && client.world.getBlockState(candidate.jungleLog()).isIn(BlockTags.JUNGLE_LOGS))) {
                target = candidate; pathTarget = candidate.position(); pathPurpose = PathPurpose.CROP; pathAttempts = 0;
                transition(CacaoBotState.PATHFINDING, "цель " + coordinates(candidate.position())); return;
            }
        }
        if (shouldDeposit()) transition(CacaoBotState.SEARCHING_CHEST, "маршрут ряда завершён");
        else {
            nextScanAt = System.currentTimeMillis() + settings.rescanIntervalMs();
            transition(CacaoBotState.WAITING_FOR_GROWTH, "ожидание контрольного сканирования после цикла");
        }
    }

    private void buildPath(CacaoProfileStore.Profile profile) {
        if (pathTarget == null) { pauseAutomatically("цель маршрута отсутствует"); return; }
        SafePathController.PathResult result = pathPurpose == PathPurpose.RETURN || pathPurpose == PathPurpose.DROP
            ? path.buildPath(client.world, client.player.getBlockPos(), pathTarget,
                (int) settings.maxPathDistance.getCurrent(), (int) settings.maxFallHeight.getCurrent())
            : path.buildPathToInteract(client.world, client.player.getBlockPos(), pathTarget,
                (int) settings.maxPathDistance.getCurrent(), (int) settings.maxFallHeight.getCurrent());
        if (!result.success()) {
            reason = result.reason(); pathAttempts++;
            transition(CacaoBotState.RECOVERING, "маршрут не построен: " + result.reason()); return;
        }
        CacaoBotState moving = switch (pathPurpose) {
            case CHEST -> CacaoBotState.MOVING_TO_CHEST;
            case RETURN -> CacaoBotState.RETURNING;
            default -> CacaoBotState.MOVING_TO_CROP;
        };
        transition(moving, "маршрут построен, узлов=" + result.length());
    }

    private void followPath() {
        SafePathController.FollowResult result = path.tick(settings.stuckTimeoutMs());
        if (result == SafePathController.FollowResult.MOVING) return;
        if (result == SafePathController.FollowResult.BLOCKED || result == SafePathController.FollowResult.FAILED) {
            path.stop(); pathAttempts++; transition(CacaoBotState.RECOVERING, "маршрут заблокирован"); return;
        }
        path.stop(); pathAttempts = 0;
        switch (pathPurpose) {
            case CROP -> transition(target != null && target.age() < 0 ? CacaoBotState.EQUIPPING_COCOA : CacaoBotState.EQUIPPING_AXE,
                "позиция взаимодействия достигнута");
            case DROP -> transition(CacaoBotState.COLLECTING_DROPS, "позиция подбора достигнута");
            case CHEST -> transition(CacaoBotState.OPENING_CHEST, "хранилище достигнуто");
            case RETURN -> {
                if (pauseAfterReturn) { pauseAfterReturn = false; pauseAutomatically("после ошибок маршрута возвращён в безопасную точку"); }
                else { scanner.reset(); transition(CacaoBotState.SCANNING, "возврат на ферму завершён"); }
            }
        }
    }

    private void equipAxe(CacaoProfileStore.Profile profile) {
        if (target == null || !farmHandler.isHarvestable(client.world.getBlockState(target.position()))) {
            transition(CacaoBotState.SELECTING_TARGET, "растение уже собрано"); return;
        }
        ToolController.ToolSelection selection = tools.selectAxe(client.world.getBlockState(target.position()),
            settings.toolMode.get(), settings.minimumDurability());
        if (!selection.available()) { pauseAutomatically(selection.reason() + "; замените инструмент"); return; }
        beansBeforeHarvest = InventoryPolicy.count(client.player.getInventory(), Items.COCOA_BEANS);
        transition(CacaoBotState.BREAKING, "топор выбран, остаток прочности=" + selection.remainingDurability());
    }

    private void breakCrop(CacaoProfileStore.Profile profile) {
        HarvestController.Result result = harvester.tick(target, profile.region());
        if (result.status() == HarvestController.Status.AIMING || result.status() == HarvestController.Status.BREAKING) return;
        harvester.stop();
        if (result.status() == HarvestController.Status.FAILED) { recordTargetError(result.reason()); return; }
        statistics.harvested(); harvestedAt = System.currentTimeMillis(); drops.begin();
        target = target.withPlantingState(CocoaPlant.PlantingState.HARVESTED);
        transition(CacaoBotState.COLLECTING_DROPS, "урожай собран, ожидание предметов");
    }

    private void collectDrops(CacaoProfileStore.Profile profile) {
        int nowBeans = InventoryPolicy.count(client.player.getInventory(), Items.COCOA_BEANS);
        ItemEntity item = drops.nearest(profile.region(), settings.pickupRadius.getCurrent());
        if (item == null) {
            if (nowBeans > beansBeforeHarvest && System.currentTimeMillis() - harvestedAt > 500L || drops.timedOut(settings.pickupTimeoutMs())) {
                statistics.collected(Math.max(0, nowBeans - beansBeforeHarvest)); drops.reset();
                transition(CacaoBotState.EQUIPPING_COCOA, "подбор завершён");
            }
            return;
        }
        if (client.player.squaredDistanceTo(item) <= 0.9) { path.releaseMovement(); return; }
        pathTarget = BlockPos.ofFloored(item.getPos()); pathPurpose = PathPurpose.DROP;
        transition(CacaoBotState.PATHFINDING, "маршрут к выпавшим какао-бобам");
    }

    private void equipCocoa() {
        if (InventoryPolicy.count(client.player.getInventory(), Items.COCOA_BEANS) <= 0 || !tools.selectCocoaBeans()) {
            pauseAutomatically("закончились какао-бобы для восстановления посадки"); return;
        }
        replanter.reset(); transition(CacaoBotState.REPLANTING, "какао-бобы выбраны");
    }

    private void replant(CacaoProfileStore.Profile profile) {
        ReplantController.Result result = replanter.tick(target, profile.region(), 3);
        if (result.status() == ReplantController.Status.WAITING) return;
        replanter.reset();
        if (result.status() == ReplantController.Status.FAILED) {
            plantingErrors.add(target.position()); statistics.error(); consecutivePlantingFailures++;
            if (consecutivePlantingFailures >= 2 || !client.world.getBlockState(target.jungleLog()).isIn(BlockTags.JUNGLE_LOGS)) {
                pauseAutomatically("ферма повреждена или посадка несколько раз отклонена: " + result.reason());
            } else transition(CacaoBotState.SELECTING_TARGET, "посадка записана в ошибки: " + result.reason());
            return;
        }
        consecutivePlantingFailures = 0; statistics.replanted();
        if (shouldDepositEarly()) transition(CacaoBotState.SEARCHING_CHEST, "достигнут порог выгрузки");
        else transition(CacaoBotState.SELECTING_TARGET, "посадка восстановлена");
    }

    private void searchChest(CacaoProfileStore.Profile profile) {
        storage = StorageSelectionPolicy.select(storageCandidates(profile).stream()
            .filter(value -> !rejectedStorages.contains(value.position().asLong())).toList());
        if (storage == null) { pauseAutomatically("все найденные хранилища заполнены или недоступны"); return; }
        returnPosition = client.player.getBlockPos().toImmutable(); pathTarget = storage.position(); pathPurpose = PathPurpose.CHEST; pathAttempts = 0;
        transition(CacaoBotState.PATHFINDING, "выбрано хранилище " + coordinates(storage.position()));
    }

    private void openChest() {
        StorageController.OpenResult result = storageController.tickOpen(storage);
        if (result.status() == StorageController.OpenResult.Status.WAITING) return;
        if (result.status() == StorageController.OpenResult.Status.FAILED) {
            rejectedStorages.add(storage.position().asLong()); storageController.reset();
            transition(CacaoBotState.SEARCHING_CHEST, result.reason()); return;
        }
        transition(CacaoBotState.DEPOSITING, "хранилище открыто");
    }

    private void deposit(CacaoProfileStore.Profile profile) {
        boolean allowed = settings.depositAllowList.getItemsById().contains("cocoa_beans");
        StorageController.DepositResult result = storageController.tickDeposit(settings.reserve(), allowed);
        if (result.status() == StorageController.DepositResult.Status.WORKING) return;
        if (result.status() == StorageController.DepositResult.Status.FULL) {
            rejectedStorages.add(storage.position().asLong()); storageController.close();
            transition(CacaoBotState.SEARCHING_CHEST, "хранилище заполнено, поиск следующего"); return;
        }
        if (result.status() == StorageController.DepositResult.Status.FAILED) {
            storageController.close(); pauseAutomatically(result.reason()); return;
        }
        statistics.deposited(result.deposited()); storageController.close();
        if (returnPosition != null) {
            pathTarget = returnPosition; pathPurpose = PathPurpose.RETURN; pathAttempts = 0;
            transition(CacaoBotState.PATHFINDING, "выгрузка завершена, возврат к ферме");
        } else { scanner.reset(); transition(CacaoBotState.SCANNING, "выгрузка завершена"); }
    }

    private void waitForGrowth() {
        path.releaseMovement();
        if (System.currentTimeMillis() >= nextScanAt) {
            scanner.reset(); statistics.newCycle(); rejectedStorages.clear();
            transition(CacaoBotState.SCANNING, "периодическая проверка роста");
        }
    }

    private void recover(CacaoProfileStore.Profile profile) {
        path.stop();
        if (pathAttempts < settings.retries()) { transition(CacaoBotState.PATHFINDING, "повтор маршрута " + pathAttempts + "/" + settings.retries()); return; }
        if (lastSafePosition != null && !lastSafePosition.equals(client.player.getBlockPos()) && pathPurpose != PathPurpose.RETURN) {
            pathTarget = lastSafePosition; pathPurpose = PathPurpose.RETURN; pathAttempts = 0; pauseAfterReturn = true;
            transition(CacaoBotState.PATHFINDING, "возврат в последнюю безопасную точку"); return;
        }
        pauseAutomatically("маршрут не найден после " + settings.retries() + " попыток");
    }

    private void beginSummaryScan(CacaoProfileStore.Profile profile) {
        if (profile.region().volume() > MAX_REGION_VOLUME) {
            MessageUtil.displayWarning("CacaoBot: область слишком велика; максимум " + MAX_REGION_VOLUME + " блоков"); return;
        }
        if (!isEnabled()) toggle();
        scanner.reset(); summaryScan = true;
        MessageUtil.displayInfo("CacaoBot: подсчёт содержимого запущен порциями без блокировки игрового потока");
    }

    private void tickSummaryScan() {
        CacaoProfileStore.Profile profile = activeProfile();
        if (profile == null || client.player == null || client.world == null) { summaryScan = false; return; }
        scanner.scanTick(client.world, profile.region(), settings, client.player.getPos(),
            Math.max(32, (int) settings.scanBlocksPerTick.getCurrent()));
        snapshot = scanner.snapshot();
        if (!snapshot.complete()) return;
        summaryScan = false;
        MessageUtil.displayInfo("CacaoBot: найдено хранилищ=" + snapshot.storages().size()
            + ", джунглевых брёвен=" + snapshot.jungleLogs().size() + ", какао=" + snapshot.allPlants().size()
            + ", из них зрелых=" + snapshot.maturePlants().size());
        if (snapshot.allPlants().isEmpty()) {
            MessageUtil.displayWarning("CacaoBot: в границах X=" + profile.region().minX() + ".." + profile.region().maxX()
                + ", Y=" + profile.region().minY() + ".." + profile.region().maxY() + ", Z=" + profile.region().minZ()
                + ".." + profile.region().maxZ() + " блоки какао не найдены. Проверьте, что диапазон Y охватывает высоту плодов.");
        }
    }

    private List<StorageTarget> storageCandidates(CacaoProfileStore.Profile profile) {
        List<StorageTarget> out = new ArrayList<>();
        if (profile.manualChest() != null) {
            StorageTarget manual = StorageScanner.inspect(client, profile.manualChest(), settings, true);
            if (manual != null) out.add(manual);
        }
        for (StorageTarget candidate : snapshot.storages()) {
            if (profile.manualChest() == null || !candidate.position().equals(profile.manualChest())) out.add(candidate);
        }
        return out;
    }

    private List<CocoaPlant> emptySides(CacaoRegion region) {
        List<CocoaPlant> out = new ArrayList<>();
        for (BlockPos log : snapshot.jungleLogs()) for (Direction outward : Direction.Type.HORIZONTAL) {
            BlockPos cocoa = log.offset(outward);
            if (!region.contains(cocoa) || !client.world.getBlockState(cocoa).isAir()) continue;
            out.add(new CocoaPlant(cocoa.toImmutable(), outward.getOpposite(), -1, log.toImmutable(), true, true,
                CocoaPlant.PlantingState.HARVESTED));
        }
        return routePlanner.order(out, client.player.getBlockPos(), settings.routeMode.get());
    }

    private boolean shouldDepositEarly() {
        int beans = InventoryPolicy.count(client.player.getInventory(), Items.COCOA_BEANS);
        return beans >= (int) settings.depositThreshold.getCurrent()
            || InventoryPolicy.freeMainSlots(client.player.getInventory()) <= settings.freeSlotsThreshold();
    }
    private boolean shouldDeposit() {
        return settings.depositAllowList.getItemsById().contains("cocoa_beans")
            && InventoryPolicy.depositableCount(InventoryPolicy.count(client.player.getInventory(), Items.COCOA_BEANS), settings.reserve()) > 0;
    }
    private boolean allChunksLoaded(CacaoRegion region) {
        for (int x = Math.floorDiv(region.minX(), 16); x <= Math.floorDiv(region.maxX(), 16); x++)
            for (int z = Math.floorDiv(region.minZ(), 16); z <= Math.floorDiv(region.maxZ(), 16); z++)
                if (!client.world.isChunkLoaded(x, z)) return false;
        return true;
    }
    private boolean outsideAllowedRadius(CacaoRegion region) {
        if (client.player == null || !region.isComplete()) return true;
        BlockPos nearest = region.clamp(client.player.getBlockPos());
        double max = settings.maxPathDistance.getCurrent();
        return client.player.getPos().squaredDistanceTo(Vec3d.ofCenter(nearest)) > max * max;
    }

    private void recordTargetError(String message) {
        statistics.error(); reason = message; target = null;
        transition(CacaoBotState.SELECTING_TARGET, "цель пропущена: " + message);
    }
    private void pauseAutomatically(String message) {
        if (state != CacaoBotState.PAUSED) resumeState = state == CacaoBotState.BREAKING || state == CacaoBotState.DEPOSITING
            ? CacaoBotState.SCANNING : state;
        cleanupControllers(); transition(CacaoBotState.PAUSED, message);
        MessageUtil.displayWarning("CacaoBot: пауза — " + message);
    }
    private void fail(String message) {
        cleanup(); running = false; state = CacaoBotState.ERROR; reason = message; statistics.error();
        MessageUtil.displayError("CacaoBot: запуск/работа остановлены — " + message);
    }
    private void transition(CacaoBotState next, String why) {
        CacaoBotState previous = state;
        if (!state.canTransitionTo(next)) {
            state = CacaoBotState.ERROR; reason = "недопустимый переход " + previous + " -> " + next; running = false; cleanup(); return;
        }
        state = next; stateSince = System.currentTimeMillis(); reason = why;
    }
    private void cleanupControllers() {
        path.stop(); harvester.stop(); replanter.reset(); drops.reset();
        if (storageController.hasContainerOpen()) storageController.close(); else storageController.reset();
        client.options.attackKey.setPressed(false); client.options.useKey.setPressed(false);
    }
    private void cleanup() { cleanupControllers(); target = null; storage = null; route = List.of(); pathTarget = null; safety.reset(); }

    private CacaoProfileStore.Profile ensureProfile() {
        CacaoRegion.ProfileKey key = currentKey(); return key == null ? null : profiles.getOrCreate(key);
    }
    private CacaoProfileStore.Profile activeProfile() {
        CacaoRegion.ProfileKey key = currentKey(); return key == null ? null : profiles.get(key);
    }
    private CacaoRegion.ProfileKey currentKey() {
        if (client.world == null) return null;
        String dimension = client.world.getRegistryKey().getValue().toString();
        String address = client.getNetworkHandler() != null && client.getNetworkHandler().getServerInfo() != null
            ? client.getNetworkHandler().getServerInfo().address.toLowerCase(Locale.ROOT) : "singleplayer";
        String world = address;
        if (client.getServer() != null && client.getServer().getSaveProperties() != null) {
            world = client.getServer().getSaveProperties().getLevelName();
        }
        return new CacaoRegion.ProfileKey(address, world, dimension);
    }
    private void saveCurrentConfig() {
        if (VurstVisual.getInstance().getConfigManager() != null) VurstVisual.getInstance().getConfigManager().saveConfig("current_config");
    }
    private void diagnoseLookedAtCocoa(CacaoProfileStore.Profile profile) {
        if (client.world == null || !(client.crosshairTarget instanceof BlockHitResult hit)) return;
        BlockState looked = client.world.getBlockState(hit.getBlockPos());
        if (!looked.isOf(Blocks.COCOA)) return;
        Direction attachedSide = looked.get(net.minecraft.block.CocoaBlock.FACING);
        BlockPos support = hit.getBlockPos().offset(attachedSide);
        boolean supported = client.world.getBlockState(support).isIn(BlockTags.JUNGLE_LOGS);
        MessageUtil.displayInfo("CacaoBot: какао под прицелом: координаты=" + coordinates(hit.getBlockPos())
            + ", возраст=" + looked.get(net.minecraft.block.CocoaBlock.AGE) + "/" + net.minecraft.block.CocoaBlock.MAX_AGE
            + ", внутри области=" + (profile != null && profile.region().contains(hit.getBlockPos()))
            + ", опора джунглевого дерева=" + supported);
    }
    private static String stateText(CacaoBotState value) {
        return switch (value) {
            case IDLE -> "Ожидание";
            case VALIDATING -> "Проверка условий";
            case SCANNING -> "Сканирование";
            case SELECTING_TARGET -> "Выбор цели";
            case PATHFINDING -> "Построение пути";
            case MOVING_TO_CROP -> "Движение к растению";
            case EQUIPPING_AXE -> "Выбор топора";
            case BREAKING -> "Сбор растения";
            case COLLECTING_DROPS -> "Подбор урожая";
            case EQUIPPING_COCOA -> "Выбор какао-бобов";
            case REPLANTING -> "Повторная посадка";
            case SEARCHING_CHEST -> "Поиск хранилища";
            case MOVING_TO_CHEST -> "Движение к хранилищу";
            case OPENING_CHEST -> "Открытие хранилища";
            case DEPOSITING -> "Выгрузка урожая";
            case RETURNING -> "Возвращение к ферме";
            case WAITING_FOR_GROWTH -> "Ожидание роста";
            case PAUSED -> "Пауза";
            case RECOVERING -> "Восстановление маршрута";
            case ERROR -> "Ошибка";
        };
    }
    private static String coordinates(BlockPos pos) { return pos.getX() + ", " + pos.getY() + ", " + pos.getZ(); }
    public CacaoBotState state() { return state; }
    public boolean isRunning() { return running; }
    public CacaoSettings cacaoSettings() { return settings; }

    private enum PathPurpose { CROP, DROP, CHEST, RETURN }
}
