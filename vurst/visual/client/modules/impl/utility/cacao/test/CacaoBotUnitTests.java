package vurst.visual.client.modules.impl.utility.cacao.test;

import java.util.List;
import net.minecraft.util.math.BlockPos;
import vurst.visual.client.modules.impl.utility.cacao.CacaoBotState;
import vurst.visual.client.modules.impl.utility.cacao.CocoaAgePolicy;
import vurst.visual.client.modules.impl.utility.cacao.InventoryPolicy;
import vurst.visual.client.modules.impl.utility.cacao.StorageSelectionPolicy;
import vurst.visual.client.modules.impl.utility.cacao.StorageTarget;

/** Dependency-free unit checks; run with Gradle task testCacaoBot. */
public final class CacaoBotUnitTests {
    public static void main(String[] args) {
        plantFiltering(); inventoryReserve(); chestSelection(); stateTransitions();
        System.out.println("CacaoBot unit tests: 4/4 passed");
    }
    private static void plantFiltering() {
        check(CocoaAgePolicy.isMature(2, 2), "maximum-age cocoa must be mature");
        check(!CocoaAgePolicy.isMature(1, 2), "young cocoa must be skipped");
    }
    private static void inventoryReserve() {
        check(InventoryPolicy.depositableCount(150, 64) == 86, "only excess above reserve is depositable");
        check(InventoryPolicy.depositableCount(32, 64) == 0, "reserve must never be deposited");
    }
    private static void chestSelection() {
        StorageTarget near = new StorageTarget(new BlockPos(1, 64, 1), StorageTarget.Type.CHEST, 2, 2, true, false);
        StorageTarget large = new StorageTarget(new BlockPos(8, 64, 8), StorageTarget.Type.DOUBLE_CHEST, 40, 128, true, false);
        StorageTarget manual = new StorageTarget(new BlockPos(20, 64, 20), StorageTarget.Type.BARREL, 1, 800, true, true);
        check(StorageSelectionPolicy.select(List.of(near, large, manual)) == manual, "manual storage must win");
        check(StorageSelectionPolicy.select(List.of(large, near)) == near, "nearest accessible storage must win");
    }
    private static void stateTransitions() {
        check(CacaoBotState.IDLE.canTransitionTo(CacaoBotState.VALIDATING), "start transition must be legal");
        check(CacaoBotState.BREAKING.canTransitionTo(CacaoBotState.REPLANTING) == false, "harvest cannot skip drop/equip stages");
        check(CacaoBotState.REPLANTING.canTransitionTo(CacaoBotState.SELECTING_TARGET), "next-target transition must be legal");
        check(CacaoBotState.MOVING_TO_CROP.canTransitionTo(CacaoBotState.EQUIPPING_COCOA), "fill mode must be able to equip cocoa");
    }
    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
