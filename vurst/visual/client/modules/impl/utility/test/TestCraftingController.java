package vurst.visual.client.modules.impl.utility.test;

import net.minecraft.client.MinecraftClient;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.CraftingScreenHandler;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.SlotActionType;
import java.util.List;
import java.util.function.Predicate;

public final class TestCraftingController {
    public enum Result { IDLE, RUNNING, COMPLETE, FAILED }
    public record Ingredient(Predicate<ItemStack> matcher, int gridSlot, String name, int amount) {
        public Ingredient(Predicate<ItemStack> matcher, int gridSlot, String name) {
            this(matcher, gridSlot, name, 1);
        }

        public Ingredient {
            if (amount < 1) throw new IllegalArgumentException("ingredient amount must be positive");
        }
    }

    private final MinecraftClient client;
    private final TestContainerController clicker;
    private List<Ingredient> ingredients = List.of();
    private Predicate<ItemStack> outputMatcher;
    private int handlerSyncId = -1;
    private int ingredientIndex;
    private int sourceSlot = -1;
    private int baselineOutputCount;
    private int expectedOutputIncrease = 1;
    private Phase phase = Phase.IDLE;

    public TestCraftingController(MinecraftClient client, TestContainerController clicker) {
        this.client = client;
        this.clicker = clicker;
    }

    public boolean begin(CraftingScreenHandler handler, List<Ingredient> recipe, Predicate<ItemStack> output) {
        return begin(handler, recipe, output, 1);
    }

    public boolean begin(CraftingScreenHandler handler, List<Ingredient> recipe, Predicate<ItemStack> output, int expectedOutputIncrease) {
        if (phase != Phase.IDLE || handler == null || recipe.isEmpty() || output == null || client.player == null) return false;
        if (expectedOutputIncrease < 1) return false;
        for (int slot = 1; slot <= 9; slot++) if (handler.getSlot(slot).hasStack()) return false;
        ingredients = List.copyOf(recipe);
        outputMatcher = output;
        handlerSyncId = handler.syncId;
        ingredientIndex = 0;
        sourceSlot = -1;
        baselineOutputCount = countInventory(output);
        this.expectedOutputIncrease = expectedOutputIncrease;
        phase = Phase.PICK_SOURCE;
        return true;
    }

    public Result tick() {
        if (phase == Phase.IDLE) return Result.IDLE;
        if (!(currentHandler() instanceof CraftingScreenHandler handler) || handler.syncId != handlerSyncId || client.player == null) return fail();
        if (clicker.isBusy()) return Result.RUNNING;

        if (phase == Phase.PICK_SOURCE) {
            if (ingredientIndex >= ingredients.size()) { phase = Phase.WAIT_OUTPUT; return Result.RUNNING; }
            Ingredient ingredient = ingredients.get(ingredientIndex);
            if (handler.getSlot(ingredient.gridSlot()).hasStack()) return fail();
            sourceSlot = TestContainerController.findPlayerSlot(handler, client.player.getInventory(),
                    stack -> ingredient.matcher().test(stack) && stack.getCount() >= ingredient.amount());
            if (sourceSlot < 0) return fail();
            if (clicker.click(handler, sourceSlot, 0, SlotActionType.PICKUP, ingredient.matcher(), "pick " + ingredient.amount() + " " + ingredient.name())) phase = Phase.PLACE_AMOUNT;
            return Result.RUNNING;
        }
        if (phase == Phase.PLACE_AMOUNT) {
            Ingredient ingredient = ingredients.get(ingredientIndex);
            ItemStack placed = handler.getSlot(ingredient.gridSlot()).getStack();
            if (ingredient.matcher().test(placed) && placed.getCount() >= ingredient.amount()) {
                phase = Phase.RETURN_CURSOR;
                return Result.RUNNING;
            }
            if (!ingredient.matcher().test(handler.getCursorStack())) return fail();
            if (clicker.click(handler, ingredient.gridSlot(), 1, SlotActionType.PICKUP,
                    stack -> (stack.isEmpty() || ingredient.matcher().test(stack)) && stack.getCount() < ingredient.amount(),
                    "place " + ingredient.name() + " " + (placed.getCount() + 1) + "/" + ingredient.amount())) {
                return Result.RUNNING;
            }
            return Result.RUNNING;
        }
        if (phase == Phase.RETURN_CURSOR) {
            if (handler.getCursorStack().isEmpty()) { nextIngredient(); return Result.RUNNING; }
            if (sourceSlot < 0 || sourceSlot >= handler.slots.size()) return fail();
            if (clicker.click(handler, sourceSlot, 0, SlotActionType.PICKUP, stack -> stack.isEmpty() || ingredients.get(ingredientIndex).matcher().test(stack), "return remainder")) nextIngredient();
            return Result.RUNNING;
        }
        if (phase == Phase.WAIT_OUTPUT) {
            ItemStack output = handler.getSlot(0).getStack();
            if (outputMatcher.test(output) && clicker.click(handler, 0, 0, SlotActionType.QUICK_MOVE, outputMatcher, "take crafting result")) phase = Phase.WAIT_TAKE;
            return Result.RUNNING;
        }
        if (phase == Phase.WAIT_TAKE && countInventory(outputMatcher) - baselineOutputCount >= expectedOutputIncrease) {
            reset();
            return Result.COMPLETE;
        }
        return Result.RUNNING;
    }

    public boolean isRunning() { return phase != Phase.IDLE; }
    public void reset() { ingredients = List.of(); outputMatcher = null; handlerSyncId = -1; ingredientIndex = 0; sourceSlot = -1; expectedOutputIncrease = 1; phase = Phase.IDLE; }
    private void nextIngredient() { ingredientIndex++; sourceSlot = -1; phase = Phase.PICK_SOURCE; }
    private Result fail() { reset(); return Result.FAILED; }
    private ScreenHandler currentHandler() { return client.player == null ? null : client.player.currentScreenHandler; }
    private int countInventory(Predicate<ItemStack> predicate) {
        if (client.player == null) return 0;
        int total = 0;
        for (ItemStack stack : client.player.getInventory().main) if (predicate.test(stack)) total += stack.getCount();
        return total;
    }
    private enum Phase { IDLE, PICK_SOURCE, PLACE_AMOUNT, RETURN_CURSOR, WAIT_OUTPUT, WAIT_TAKE }
}
