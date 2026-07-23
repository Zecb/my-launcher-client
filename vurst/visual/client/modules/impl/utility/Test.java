package vurst.visual.client.modules.impl.utility;

import com.darkmagician6.eventapi.EventTarget;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.CraftingScreenHandler;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import vurst.visual.base.events.impl.player.EventUpdate;
import vurst.visual.client.modules.api.Category;
import vurst.visual.client.modules.api.Module;
import vurst.visual.client.modules.api.ModuleAnnotation;
import vurst.visual.client.modules.api.setting.impl.BooleanSetting;
import vurst.visual.client.modules.api.setting.impl.NumberSetting;
import vurst.visual.client.modules.impl.utility.test.TestContainerController;
import vurst.visual.client.modules.impl.utility.test.TestCommandConfig;
import vurst.visual.client.modules.impl.utility.test.TestCraftingController;
import vurst.visual.client.modules.impl.utility.test.TestItemMatcher;
import vurst.visual.client.modules.impl.utility.test.TestNumericSetting;
import vurst.visual.client.modules.impl.utility.test.TestPriceParser;
import vurst.visual.client.modules.impl.utility.test.TestState;
import vurst.visual.client.modules.impl.utility.test.TestTask;
import vurst.visual.utility.math.StopWatch;

import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.function.Predicate;

@ModuleAnnotation(name="Test", category=Category.MOVEMENT, description="Расширяемый автомат крафта и аукциона.")
public final class Test extends Module {
    public static final Test INSTANCE = new Test();
    private static final int INITIAL_BATCH_SIZE = 5;
    private static final int MAX_FAILURES = 5;
    private static final long COMMAND_DELAY_MS = 2_200L;
    private static final long AUCTION_SCAN_DELAY_MS = 750L;
    private static final long WOOD_REFRESH_MS = 2_000L;
    private static final long SELL_SLOT_RETRY_MS = 500L;
    private static final long AUCTION_OPEN_DELAY_MS = 1_000L;
    private static final long AUCTION_RETURN_DELAY_MS = 500L;
    private static final double INTERACTION_REACH = 4.5;

    private final NumberSetting maximumWoodPrice = new NumberSetting("Maximum Wood Price", 60_000.0f, 0.0f, 10_000_000.0f, 1_000.0f);
    private final TestNumericSetting swordPrice = new TestNumericSetting("Цена мечей", 39_000L);
    private final BooleanSetting debugLogs = new BooleanSetting("Debug Logs", false);
    private final MinecraftClient client = MinecraftClient.getInstance();
    private final StopWatch stateTimer = new StopWatch();
    private final TestContainerController clicker = new TestContainerController(client);
    private final TestCraftingController crafting = new TestCraftingController(client, clicker);
    private final TestCommandConfig commands = new TestCommandConfig();
    private final Deque<TestTask> futureTasks = new ArrayDeque<>();

    private TestState state = TestState.IDLE;
    private boolean hasEmeralds;
    private boolean hasWood;
    private int targetSwordCount = INITIAL_BATCH_SIZE;
    private int saleBatchSize = INITIAL_BATCH_SIZE;
    private int failureCount;
    private int stateStep;
    private long lastCommandAt;
    private long lastScanAt;
    private long lastRefreshAt;
    private long woodSearchStartedAt;
    private long lastSellAttemptAt;
    private long nextAuctionOpenActionAt;
    private long nextAuctionReturnAt;
    private BlockPos craftingTable;
    private ClientWorld lastWorld;
    private InventorySnapshot inventory = InventorySnapshot.EMPTY;
    private LotSelection selectedWoodLot;
    private int inventoryBeforePurchase;
    private boolean purchaseInFlight;
    private int actionSyncId = -1;
    private int actionRevision = -1;
    private int swordsMovedToSell;
    private int swordsBeforeSell;
    private int sellMoveAttempts;

    private Test() {}

    @Override
    public void onEnable() {
        super.onEnable();
        commands.load();
        resetRuntime();
        transition(TestState.CHECK_INVENTORY, "enabled");
    }

    @Override
    public void onDisable() {
        resetRuntime();
        super.onDisable();
    }

    @EventTarget
    public void onUpdate(EventUpdate event) {
        clicker.tick();
        if (!isGameReady()) {
            if (state != TestState.IDLE) transition(TestState.IDLE, "no active world/player");
            return;
        }
        if (lastWorld != client.world) {
            lastWorld = client.world;
            crafting.reset();
            clicker.reset();
            transition(TestState.WAITING, "world changed");
            return;
        }
        if (!client.player.isAlive()) {
            transition(TestState.WAITING, "player is dead");
            return;
        }
        if (clicker.consumeFailure()) {
            if (state == TestState.MOVE_SWORDS_TO_SELL_GUI) {
                handleSellMoveFailure("server did not confirm sword move");
                return;
            }
            fail("server did not confirm click: " + clicker.pendingDescription());
            return;
        }
        if (clicker.isBusy()) return;
        if (stateTimer.getElapsedTime() > stateTimeout(state)) {
            fail("state timeout: " + state);
            return;
        }

        switch (state) {
            case CHECK_INVENTORY -> checkInventory();
            case FIND_CRAFTING_TABLE -> findCraftingTable();
            case OPEN_CRAFTING_TABLE -> openCraftingTable();
            case CRAFT_PLANKS -> craftPlanks();
            case CRAFT_STICKS -> craftSticks();
            case CRAFT_SWORDS -> craftSwords();
            case OPEN_SELL_GUI -> openSellGui();
            case MOVE_SWORDS_TO_SELL_GUI -> moveSwordsToSellGui();
            case CONFIRM_SELL -> confirmSell();
            case WAIT_AFTER_SELL -> waitAfterSell();
            case OPEN_AUCTION -> openAuction();
            case OPEN_MY_LISTINGS -> openMyListings();
            case RETURN_UNSOLD_SWORDS -> returnUnsoldSwords();
            case CHECK_SWORD_COUNT -> checkSwordCount();
            case BUY_WOOD -> buyWood();
            case BUY_EMERALDS -> buyEmeralds();
            case WAITING -> waitAndRetry();
            case IDLE -> runNextStage();
        }
    }

    private void checkInventory() {
        inventory = scanInventory();
        hasEmeralds = inventory.emeralds > 0;
        hasWood = inventory.wood > 0;
        log("inventory: wood=" + inventory.wood + ", emeralds=" + inventory.emeralds + ", swords=" + inventory.swords);
        targetSwordCount = INITIAL_BATCH_SIZE;
        if (inventory.swords >= INITIAL_BATCH_SIZE + 1) { queueExistingSwords(inventory.swords, "six or more existing swords; crafting blocked"); return; }
        if (inventory.swords == INITIAL_BATCH_SIZE) { queueExistingSwords(inventory.swords, "normal batch of five ready"); return; }
        int freeSlots = countFreeInventorySlots();
        int missingForFullBatch = INITIAL_BATCH_SIZE - inventory.swords;
        if (inventory.swords > 0 && freeSlots < missingForFullBatch) {
            targetSwordCount = inventory.swords + freeSlots;
            if (freeSlots == 0) {
                queueExistingSwords(inventory.swords, "inventory full; partial sword batch ready");
                return;
            }
            log("inventory has room for only " + freeSlots + " more swords; partial target=" + targetSwordCount);
        }
        int missingSwords = targetSwordCount - inventory.swords;
        if (!hasWood && inventory.planks < 2 && inventory.sticks < missingSwords) { transition(TestState.BUY_WOOD, "wood required"); return; }
        if (inventory.emeralds < missingSwords * 2) { transition(TestState.BUY_EMERALDS, "emeralds required"); return; }
        transition(TestState.FIND_CRAFTING_TABLE, "resources available");
    }

    private void findCraftingTable() {
        craftingTable = findReachableCraftingTable();
        if (craftingTable == null) { transition(TestState.WAITING, "no reachable crafting table"); return; }
        transition(TestState.OPEN_CRAFTING_TABLE, "crafting table at " + craftingTable.toShortString());
    }

    private void openCraftingTable() {
        if (currentHandler() instanceof CraftingScreenHandler) { transition(nextCraftState(), "crafting screen opened"); return; }
        if (stateStep != 0 || craftingTable == null) return;
        if (!isStillReachable(craftingTable)) { transition(TestState.FIND_CRAFTING_TABLE, "crafting table no longer reachable"); return; }
        lookAt(craftingTable);
        Vec3d center = Vec3d.ofCenter(craftingTable);
        BlockHitResult hit = new BlockHitResult(center, Direction.UP, craftingTable, false);
        client.interactionManager.interactBlock(client.player, Hand.MAIN_HAND, hit);
        stateStep = 1;
        log("opened crafting_table via normal block interaction");
    }

    private TestState nextCraftState() {
        InventorySnapshot now = scanInventory();
        int missing = Math.max(0, targetSwordCount - now.swords);
        if (now.sticks >= missing) return TestState.CRAFT_SWORDS;
        if (now.planks >= 2) return TestState.CRAFT_STICKS;
        return TestState.CRAFT_PLANKS;
    }

    private void craftPlanks() {
        if (!(currentHandler() instanceof CraftingScreenHandler handler)) { fail("crafting screen closed"); return; }
        TestCraftingController.Result result = crafting.tick();
        if (result == TestCraftingController.Result.FAILED) { fail("could not place one wood item"); return; }
        if (result == TestCraftingController.Result.COMPLETE) { transition(TestState.CRAFT_STICKS, "planks confirmed"); return; }
        if (!crafting.isRunning() && !crafting.begin(handler,
                List.of(new TestCraftingController.Ingredient(TestItemMatcher::isSupportedWood, 1, "wood")), TestItemMatcher::isPlank)) {
            fail("crafting grid is occupied or wood is unavailable");
        }
    }

    private void craftSticks() {
        if (!(currentHandler() instanceof CraftingScreenHandler handler)) { fail("crafting screen closed"); return; }
        TestCraftingController.Result result = crafting.tick();
        if (result == TestCraftingController.Result.FAILED) { fail("stick recipe failed"); return; }
        if (result == TestCraftingController.Result.COMPLETE) { transition(TestState.CRAFT_SWORDS, "sticks confirmed"); return; }
        if (crafting.isRunning()) return;
        InventorySnapshot now = scanInventory();
        int missingSwords = Math.max(0, targetSwordCount - now.swords);
        int missingSticks = Math.max(0, missingSwords - now.sticks);
        if (missingSticks == 0) { transition(TestState.CRAFT_SWORDS, "enough sticks already available"); return; }
        int requiredRecipes = Math.max(1, (missingSticks + 3) / 4);
        int availableRecipes = now.planks / 2;
        int recipeCount = Math.min(requiredRecipes, availableRecipes);
        if (recipeCount <= 0) { transition(TestState.CHECK_INVENTORY, "not enough planks for missing sticks"); return; }
        if (!crafting.isRunning() && !crafting.begin(handler, List.of(
                new TestCraftingController.Ingredient(TestItemMatcher::isPlank, 1, "plank", recipeCount),
                new TestCraftingController.Ingredient(TestItemMatcher::isPlank, 4, "plank", recipeCount)),
                TestItemMatcher::isStick, recipeCount * 4)) {
            fail("crafting grid is occupied or planks are unavailable");
        }
    }

    private void craftSwords() {
        if (!(currentHandler() instanceof CraftingScreenHandler handler)) { fail("crafting screen closed"); return; }
        int swords = scanInventory().swords;
        if (swords >= INITIAL_BATCH_SIZE + 1 && !crafting.isRunning()) {
            crafting.reset();
            queueExistingSwords(swords, "six or more swords crafted; crafting blocked");
            return;
        }
        if (swords == targetSwordCount && !crafting.isRunning()) {
            crafting.reset();
            queueExistingSwords(swords, "normal sword target reached: " + swords);
            return;
        }
        TestCraftingController.Result result = crafting.tick();
        if (result == TestCraftingController.Result.FAILED) { fail("custom emerald sword recipe was not confirmed"); return; }
        if (result == TestCraftingController.Result.COMPLETE) {
            int craftedSwords = scanInventory().swords;
            log("emerald sword confirmed, total=" + craftedSwords);
            if (craftedSwords >= INITIAL_BATCH_SIZE + 1) queueExistingSwords(craftedSwords, "excess crafted swords queued before any new crafting");
            else if (craftedSwords == targetSwordCount) queueExistingSwords(craftedSwords, "crafted target batch confirmed");
            else stateTimer.reset();
            return;
        }
        int craftCount = targetSwordCount - swords;
        if (!crafting.isRunning() && !crafting.begin(handler, List.of(
                new TestCraftingController.Ingredient(TestItemMatcher::isEmerald, 1, "emerald", craftCount),
                new TestCraftingController.Ingredient(TestItemMatcher::isEmerald, 4, "emerald", craftCount),
                new TestCraftingController.Ingredient(TestItemMatcher::isStick, 7, "stick", craftCount)),
                TestItemMatcher::isEmeraldSword, craftCount)) {
            transition(TestState.CHECK_INVENTORY, "ingredients need recheck");
        }
    }

    private void openSellGui() {
        if (isSellMenu()) { transition(TestState.MOVE_SWORDS_TO_SELL_GUI, "sell GUI opened"); return; }
        if (stateStep == 0) {
            closeHandledScreen();
            String sellCommand = commands.sell(swordPrice.getLong());
            if (sendCommand(sellCommand)) { stateStep = 1; log("command " + sellCommand); }
        }
    }

    private void moveSwordsToSellGui() {
        ScreenHandler handler = handledContainer();
        if (handler == null || !isSellMenu()) { fail("sell GUI closed"); return; }
        int confirmedMoves = Math.max(0, swordsBeforeSell - scanInventory().swords);
        if (confirmedMoves > swordsMovedToSell) {
            swordsMovedToSell = confirmedMoves;
            sellMoveAttempts = 0;
            stateTimer.reset();
            log("sell GUI accepted swords=" + swordsMovedToSell + "/" + saleBatchSize);
        }
        if (swordsMovedToSell >= saleBatchSize) {
            transition(TestState.CONFIRM_SELL, "queued sword batch moved to sell GUI");
            return;
        }
        if (sellMoveAttempts >= MAX_FAILURES) {
            startAuctionSwordRecovery("five attempts to move a sword failed");
            return;
        }
        int slot = TestContainerController.findPlayerSlot(handler, client.player.getInventory(), TestItemMatcher::isEmeraldSword);
        if (slot >= 0) {
            if (clicker.click(handler, slot, 0, SlotActionType.QUICK_MOVE, TestItemMatcher::isEmeraldSword, "shift-click emerald sword")) {
                sellMoveAttempts++;
                lastSellAttemptAt = System.currentTimeMillis();
                log("shift-left-click sword slot=" + slot + ", attempt=" + sellMoveAttempts + "/" + MAX_FAILURES);
            }
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastSellAttemptAt >= SELL_SLOT_RETRY_MS) {
            lastSellAttemptAt = now;
            sellMoveAttempts++;
            log("no sword slot available for sell GUI, attempt=" + sellMoveAttempts + "/" + MAX_FAILURES);
        }
    }

    private void handleSellMoveFailure(String reason) {
        log(reason + ", attempt=" + sellMoveAttempts + "/" + MAX_FAILURES);
        stateTimer.reset();
        if (sellMoveAttempts >= MAX_FAILURES) startAuctionSwordRecovery(reason);
    }

    private void startAuctionSwordRecovery(String reason) {
        log("starting auction sword recovery: " + reason);
        clicker.reset();
        closeHandledScreen();
        transition(TestState.OPEN_AUCTION, "recover swords after sell GUI failure");
    }

    private void confirmSell() {
        ScreenHandler handler = handledContainer();
        if (handler == null) { fail("sell confirmation closed"); return; }
        if (stateStep == 0) {
            int slot = findContainerItem(handler, "minecraft:lime_dye", 0, containerSlots(handler) - 1);
            if (slot < 0) return;
            if (clicker.click(handler, slot, 0, SlotActionType.PICKUP, stack -> TestItemMatcher.isRegistry(stack, "minecraft:lime_dye"), "confirm sale")) {
                stateStep = 1;
                log("left-click lime_dye slot=" + slot);
            }
            return;
        }
        transition(TestState.WAIT_AFTER_SELL, "sale confirmation acknowledged");
    }

    private void waitAfterSell() {
        if (stateTimer.getElapsedTime() >= 5_000L) transition(TestState.OPEN_AUCTION, "five second sale delay complete");
    }

    private void openAuction() {
        if (isAuctionMenu() && findEnderChestInLastRow(currentHandler()) >= 0) { transition(TestState.OPEN_MY_LISTINGS, "auction opened"); return; }
        if (stateStep == 0 && sendCommand(commands.auction())) { stateStep = 1; log("command " + commands.auction()); }
    }

    private void openMyListings() {
        ScreenHandler handler = handledContainer();
        if (handler == null) { fail("auction GUI closed"); return; }
        if (stateStep == 0) {
            if (System.currentTimeMillis() < nextAuctionOpenActionAt) return;
            int slot = findEnderChestInLastRow(handler);
            if (slot < 0) return;
            actionSyncId = handler.syncId;
            actionRevision = handler.getRevision();
            if (clicker.click(handler, slot, 0, SlotActionType.PICKUP, stack -> TestItemMatcher.isRegistry(stack, "minecraft:ender_chest"), "open own listings")) {
                stateStep = 1;
                log("left-click ender_chest slot=" + slot);
            }
            return;
        }
        ScreenHandler current = handledContainer();
        if (current != null && (current.syncId != actionSyncId || isOwnListingsMenu())) {
            transition(TestState.RETURN_UNSOLD_SWORDS, "own listings opened");
        }
    }

    private void returnUnsoldSwords() {
        ScreenHandler handler = handledContainer();
        if (handler == null) { fail("own listings GUI closed"); return; }
        long now = System.currentTimeMillis();
        if (now < nextAuctionReturnAt) return;
        int slot = TestContainerController.findContainerSlot(handler, client.player.getInventory(), 0, 4, TestItemMatcher::isEmeraldSword);
        if (slot >= 0) {
            if (clicker.click(handler, slot, 0, SlotActionType.QUICK_MOVE, TestItemMatcher::isEmeraldSword, "return unsold sword")) {
                nextAuctionReturnAt = now + AUCTION_RETURN_DELAY_MS;
                stateTimer.reset();
                log("returned unsold sword slot=" + slot + "; next return in " + AUCTION_RETURN_DELAY_MS + " ms");
            }
            return;
        }
        transition(TestState.CHECK_SWORD_COUNT, "first five listing slots checked");
    }

    private void checkSwordCount() {
        int swords = scanInventory().swords;
        targetSwordCount = INITIAL_BATCH_SIZE;
        if (swords >= INITIAL_BATCH_SIZE + 1) queueExistingSwords(swords, "six or more recovered swords; crafting blocked");
        else if (swords == targetSwordCount) queueExistingSwords(swords, "recovered batch of five ready");
        else transition(TestState.CHECK_INVENTORY, "craft " + (targetSwordCount - swords) + " swords to restore a batch of five");
    }

    private void buyWood() {
        if (stateStep == 0) {
            inventoryBeforePurchase = scanInventory().wood;
            if (sendCommand(commands.woodSearch())) {
                stateStep = 1;
                woodSearchStartedAt = System.currentTimeMillis();
                lastRefreshAt = woodSearchStartedAt;
                log("command " + commands.woodSearch());
            }
            return;
        }
        if (stateStep == 1) {
            ScreenHandler handler = handledContainer();
            if (handler == null) return;
            long now = System.currentTimeMillis();
            if (now - woodSearchStartedAt < WOOD_REFRESH_MS) return;
            if (now - lastScanAt >= AUCTION_SCAN_DELAY_MS) {
                lastScanAt = now;
                Optional<LotSelection> lot = selectCheapestWoodLot(handler);
                if (lot.isPresent()) {
                    selectedWoodLot = lot.get();
                    Slot current = handler.getSlot(selectedWoodLot.slotId);
                    OptionalLong price = TestPriceParser.parse(current.getStack());
                    if (!selectedWoodLot.matches(handler, current.getStack(), price)) { log("lot changed before first click; rejected"); selectedWoodLot = null; return; }
                    if (clicker.click(handler, selectedWoodLot.slotId, 0, SlotActionType.PICKUP,
                            stack -> selectedWoodLot.matches(handler, stack, TestPriceParser.parse(stack)), "select wood lot")) {
                        stateStep = 2;
                        actionSyncId = handler.syncId;
                        log("selected wood lot slot=" + selectedWoodLot.slotId + " price=" + selectedWoodLot.price);
                    }
                    return;
                }
            }
            if (now - lastRefreshAt >= WOOD_REFRESH_MS) {
                int refresh = findContainerItem(handler, "minecraft:nether_star", 0, containerSlots(handler) - 1);
                if (refresh >= 0 && clicker.click(handler, refresh, 0, SlotActionType.PICKUP,
                        stack -> TestItemMatcher.isRegistry(stack, "minecraft:nether_star"), "refresh wood auction")) {
                    lastRefreshAt = now;
                    log("left-click nether_star slot=" + refresh + " to refresh wood auction");
                    return;
                }
                if (refresh < 0 && sendCommand(commands.woodSearch())) {
                    woodSearchStartedAt = now;
                    lastRefreshAt = now;
                    log("nether_star not found; repeated " + commands.woodSearch());
                }
            }
            return;
        }
        if (stateStep == 2) {
            ScreenHandler handler = handledContainer();
            if (handler == null || handler.syncId == actionSyncId) return;
            OptionalLong confirmedPrice = findConfirmedWoodPrice(handler);
            if (confirmedPrice.isEmpty() || confirmedPrice.getAsLong() != selectedWoodLot.price || confirmedPrice.getAsLong() > woodPriceLimit()) {
                log("purchase rejected: confirmation item/price changed or unrecognized");
                return;
            }
            int confirm = findContainerItem(handler, "minecraft:lime_stained_glass_pane", 0, containerSlots(handler) - 1);
            if (confirm < 0 || purchaseInFlight) return;
            if (clicker.click(handler, confirm, 0, SlotActionType.PICKUP,
                    stack -> TestItemMatcher.isRegistry(stack, "minecraft:lime_stained_glass_pane"), "confirm wood purchase")) {
                purchaseInFlight = true;
                stateStep = 3;
                log("left-click lime_stained_glass_pane; purchase locked");
            }
            return;
        }
        if (stateStep == 3 && scanInventory().wood > inventoryBeforePurchase) {
            purchaseInFlight = false;
            transition(TestState.CHECK_INVENTORY, "wood purchase confirmed in inventory");
        }
    }

    private void buyEmeralds() {
        if (stateStep == 0) {
            inventoryBeforePurchase = scanInventory().emeralds;
            if (sendCommand(commands.shop())) { stateStep = 1; log("command " + commands.shop()); }
            return;
        }
        ScreenHandler handler = handledContainer();
        if (handler == null) return;
        if (stateStep == 1) {
            int gold = findContainerItem(handler, "minecraft:gold_ingot", 0, containerSlots(handler) - 1);
            if (gold >= 0 && clicker.click(handler, gold, 0, SlotActionType.PICKUP,
                    stack -> TestItemMatcher.isRegistry(stack, "minecraft:gold_ingot"), "open emerald shop section")) {
                stateStep = 2;
                actionSyncId = handler.syncId;
                actionRevision = handler.getRevision();
                log("left-click gold_ingot slot=" + gold);
            }
            return;
        }
        if (stateStep == 2) {
            int emerald = findContainerItem(handler, "minecraft:emerald", 0, containerSlots(handler) - 1);
            if (emerald >= 0 && handler.syncId != actionSyncId
                    && clicker.click(handler, emerald, 1, SlotActionType.QUICK_MOVE,
                    TestItemMatcher::isEmerald, "shift-right-click emerald")) {
                stateStep = 3;
                purchaseInFlight = true;
                log("shift-right-click emerald slot=" + emerald);
            }
            return;
        }
        if (stateStep == 3 && scanInventory().emeralds > inventoryBeforePurchase) {
            purchaseInFlight = false;
            transition(TestState.CHECK_INVENTORY, "emerald purchase confirmed in inventory");
        }
    }

    private void waitAndRetry() {
        if (stateTimer.getElapsedTime() >= 2_000L) transition(TestState.CHECK_INVENTORY, "retry delay complete");
    }

    /** Future stages can enqueue TestTask instances without enlarging the core state switch. */
    public void runNextStage() {
        TestTask next = futureTasks.peekFirst();
        if (next != null && next.run()) futureTasks.removeFirst();
    }

    private Optional<LotSelection> selectCheapestWoodLot(ScreenHandler handler) {
        int productEnd = Math.max(0, containerSlots(handler) - 10);
        long limit = woodPriceLimit();
        return handler.slots.stream().filter(slot -> slot.id <= productEnd && slot.hasStack() && TestItemMatcher.isSupportedWood(slot.getStack()))
                .map(slot -> {
                    OptionalLong price = TestPriceParser.parse(slot.getStack());
                    if (price.isEmpty()) { log("rejected wood slot=" + slot.id + ": unrecognized price"); return null; }
                    log("found wood price=" + price.getAsLong() + " slot=" + slot.id);
                    if (price.getAsLong() > limit) { log("rejected wood slot=" + slot.id + ": above limit " + limit); return null; }
                    return LotSelection.from(handler, slot, price.getAsLong());
                }).filter(java.util.Objects::nonNull).min(Comparator.comparingLong(lot -> lot.price));
    }

    private OptionalLong findConfirmedWoodPrice(ScreenHandler handler) {
        int count = containerSlots(handler);
        for (int i = 0; i < count; i++) {
            ItemStack stack = handler.getSlot(i).getStack();
            if (!TestItemMatcher.isSupportedWood(stack)) continue;
            OptionalLong price = TestPriceParser.parse(stack);
            if (price.isPresent()) return price;
        }
        return OptionalLong.empty();
    }

    private InventorySnapshot scanInventory() {
        if (client.player == null) return InventorySnapshot.EMPTY;
        int wood = 0, emeralds = 0, swords = 0, planks = 0, sticks = 0;
        for (ItemStack stack : client.player.getInventory().main) {
            if (TestItemMatcher.isSupportedWood(stack)) wood += stack.getCount();
            if (TestItemMatcher.isEmerald(stack)) emeralds += stack.getCount();
            if (TestItemMatcher.isEmeraldSword(stack)) swords += stack.getCount();
            if (TestItemMatcher.isPlank(stack)) planks += stack.getCount();
            if (TestItemMatcher.isStick(stack)) sticks += stack.getCount();
        }
        return new InventorySnapshot(wood, emeralds, swords, planks, sticks);
    }

    private int countFreeInventorySlots() {
        if (client.player == null) return 0;
        int freeSlots = 0;
        int size = Math.min(36, client.player.getInventory().size());
        for (int slot = 0; slot < size; slot++) {
            if (client.player.getInventory().getStack(slot).isEmpty()) freeSlots++;
        }
        return freeSlots;
    }

    private BlockPos findReachableCraftingTable() {
        BlockPos origin = client.player.getBlockPos();
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        int radius = (int)Math.ceil(INTERACTION_REACH);
        for (BlockPos pos : BlockPos.iterate(origin.add(-radius, -radius, -radius), origin.add(radius, radius, radius))) {
            if (!client.world.getBlockState(pos).isOf(Blocks.CRAFTING_TABLE) || !isStillReachable(pos)) continue;
            double distance = client.player.getEyePos().squaredDistanceTo(Vec3d.ofCenter(pos));
            if (distance < bestDistance) { bestDistance = distance; best = pos.toImmutable(); }
        }
        return best;
    }

    private boolean isStillReachable(BlockPos pos) {
        if (client.world == null || client.player == null || !client.world.getBlockState(pos).isOf(Blocks.CRAFTING_TABLE)) return false;
        Vec3d eye = client.player.getEyePos();
        Vec3d center = Vec3d.ofCenter(pos);
        if (eye.squaredDistanceTo(center) > INTERACTION_REACH * INTERACTION_REACH) return false;
        HitResult hit = client.world.raycast(new RaycastContext(eye, center, RaycastContext.ShapeType.OUTLINE,
                RaycastContext.FluidHandling.NONE, client.player));
        return hit instanceof BlockHitResult blockHit && blockHit.getBlockPos().equals(pos);
    }

    private void lookAt(BlockPos pos) {
        Vec3d delta = Vec3d.ofCenter(pos).subtract(client.player.getEyePos());
        double horizontal = Math.sqrt(delta.x * delta.x + delta.z * delta.z);
        client.player.setYaw((float)(Math.toDegrees(Math.atan2(delta.z, delta.x)) - 90.0));
        client.player.setPitch((float)-Math.toDegrees(Math.atan2(delta.y, horizontal)));
    }

    private boolean sendCommand(String command) {
        if (client.player == null || client.player.networkHandler == null || command == null || !command.startsWith("/")) return false;
        long now = System.currentTimeMillis();
        if (now - lastCommandAt < COMMAND_DELAY_MS) return false;
        client.player.networkHandler.sendChatCommand(command.substring(1));
        lastCommandAt = now;
        return true;
    }

    private ScreenHandler currentHandler() { return client.player == null ? null : client.player.currentScreenHandler; }
    private ScreenHandler handledContainer() {
        ScreenHandler handler = currentHandler();
        return handler == null || handler == client.player.playerScreenHandler ? null : handler;
    }
    private int containerSlots(ScreenHandler handler) { return TestContainerController.containerSlotCount(handler, client.player.getInventory()); }
    private int findContainerItem(ScreenHandler handler, String id, int start, int end) {
        return TestContainerController.findContainerSlot(handler, client.player.getInventory(), start, end, stack -> TestItemMatcher.isRegistry(stack, id));
    }
    private int findEnderChestInLastRow(ScreenHandler handler) {
        if (handler == null) return -1;
        int count = containerSlots(handler);
        return findContainerItem(handler, "minecraft:ender_chest", Math.max(0, count - 9), count - 1);
    }

    private boolean isSellMenu() { return isHandledTitle("sell", "прод", "выстав") || findContainerItemSafe("minecraft:lime_dye") >= 0; }
    private boolean isAuctionMenu() { return isHandledTitle("auction", "аукцион"); }
    private boolean isOwnListingsMenu() { return isHandledTitle("мои лоты", "мои товары", "listings", "storage", "хранилищ"); }
    private boolean isHandledTitle(String... words) {
        if (handledContainer() == null || client.currentScreen == null) return false;
        String title = client.currentScreen.getTitle().getString().toLowerCase(Locale.ROOT);
        for (String word : words) if (title.contains(word)) return true;
        return false;
    }
    private int findContainerItemSafe(String id) {
        ScreenHandler handler = handledContainer();
        return handler == null ? -1 : findContainerItem(handler, id, 0, containerSlots(handler) - 1);
    }

    private void closeHandledScreen() {
        if (handledContainer() != null) client.player.closeHandledScreen();
    }

    private boolean isGameReady() { return client.world != null && client.player != null && client.getNetworkHandler() != null && client.interactionManager != null; }
    private long woodPriceLimit() { return Math.max(0L, (long)maximumWoodPrice.getCurrent()); }

    private void queueExistingSwords(int swordCount, String reason) {
        saleBatchSize = Math.min(INITIAL_BATCH_SIZE, Math.max(1, swordCount));
        transition(TestState.OPEN_SELL_GUI, reason + ", current batch=" + saleBatchSize);
    }

    private void transition(TestState next, String reason) {
        if (state == next && state != TestState.WAITING) return;
        log("state " + state + " -> " + next + " (" + reason + ")");
        state = next;
        stateStep = 0;
        actionSyncId = -1;
        actionRevision = -1;
        selectedWoodLot = null;
        if (next != TestState.BUY_WOOD && next != TestState.BUY_EMERALDS) purchaseInFlight = false;
        if (next == TestState.MOVE_SWORDS_TO_SELL_GUI) {
            swordsMovedToSell = 0;
            swordsBeforeSell = scanInventory().swords;
            sellMoveAttempts = 0;
            lastSellAttemptAt = 0L;
        }
        if (next == TestState.OPEN_MY_LISTINGS) nextAuctionOpenActionAt = System.currentTimeMillis() + AUCTION_OPEN_DELAY_MS;
        if (next == TestState.RETURN_UNSOLD_SWORDS) nextAuctionReturnAt = System.currentTimeMillis() + AUCTION_RETURN_DELAY_MS;
        stateTimer.reset();
        if (reason.contains("confirmed") || reason.contains("opened") || reason.contains("target reached")) failureCount = 0;
        if (client.currentScreen != null) log("open menu: " + client.currentScreen.getTitle().getString());
    }

    private void fail(String reason) {
        crafting.reset();
        clicker.reset();
        purchaseInFlight = false;
        failureCount++;
        log("failure " + failureCount + "/" + MAX_FAILURES + ": " + reason);
        if (failureCount >= MAX_FAILURES) transition(TestState.IDLE, "stopped after repeated failures");
        else transition(TestState.WAITING, reason);
    }

    private long stateTimeout(TestState value) {
        return switch (value) {
            case BUY_WOOD, BUY_EMERALDS -> 30_000L;
            case MOVE_SWORDS_TO_SELL_GUI -> 30_000L;
            case WAIT_AFTER_SELL -> 8_000L;
            case WAITING, IDLE -> Long.MAX_VALUE;
            default -> 15_000L;
        };
    }

    private void resetRuntime() {
        state = TestState.IDLE;
        hasEmeralds = false;
        hasWood = false;
        targetSwordCount = INITIAL_BATCH_SIZE;
        saleBatchSize = INITIAL_BATCH_SIZE;
        failureCount = 0;
        stateStep = 0;
        lastCommandAt = 0L;
        lastScanAt = 0L;
        lastRefreshAt = 0L;
        woodSearchStartedAt = 0L;
        lastSellAttemptAt = 0L;
        nextAuctionOpenActionAt = 0L;
        nextAuctionReturnAt = 0L;
        craftingTable = null;
        lastWorld = client.world;
        inventory = InventorySnapshot.EMPTY;
        selectedWoodLot = null;
        purchaseInFlight = false;
        swordsMovedToSell = 0;
        swordsBeforeSell = 0;
        sellMoveAttempts = 0;
        crafting.reset();
        clicker.reset();
        stateTimer.reset();
    }

    private void log(String message) {
        if (debugLogs.isEnabled()) System.out.println("[Test] " + message);
    }

    public NumberSetting getMaximumWoodPrice() { return maximumWoodPrice; }
    public TestNumericSetting getSwordPrice() { return swordPrice; }
    public TestState getState() { return state; }
    public boolean hasEmeralds() { return hasEmeralds; }
    public boolean hasWood() { return hasWood; }

    private record InventorySnapshot(int wood, int emeralds, int swords, int planks, int sticks) {
        private static final InventorySnapshot EMPTY = new InventorySnapshot(0, 0, 0, 0, 0);
    }

    private record LotSelection(int syncId, int slotId, String registryId, int count, String components, long price) {
        static LotSelection from(ScreenHandler handler, Slot slot, long price) {
            ItemStack stack = slot.getStack();
            return new LotSelection(handler.syncId, slot.id, TestItemMatcher.registryId(stack), stack.getCount(), stack.getComponentChanges().toString(), price);
        }
        boolean matches(ScreenHandler handler, ItemStack stack, OptionalLong currentPrice) {
            return handler != null && handler.syncId == syncId && currentPrice.isPresent() && currentPrice.getAsLong() == price
                    && count == stack.getCount() && registryId.equals(TestItemMatcher.registryId(stack))
                    && components.equals(stack.getComponentChanges().toString());
        }
    }
}
