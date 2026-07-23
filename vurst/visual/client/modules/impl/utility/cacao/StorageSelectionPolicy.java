package vurst.visual.client.modules.impl.utility.cacao;

import java.util.Comparator;
import java.util.List;

public final class StorageSelectionPolicy {
    private StorageSelectionPolicy() {}

    public static StorageTarget select(List<StorageTarget> targets) {
        return targets.stream().filter(StorageTarget::accessible).filter(t -> t.freeSlots() > 0)
            .min(Comparator.comparing(StorageTarget::manuallySelected).reversed()
                .thenComparingDouble(StorageTarget::distanceSquared)
                .thenComparing(Comparator.comparingInt(StorageTarget::freeSlots).reversed()))
            .orElse(null);
    }
}
