package vurst.visual.client.modules.impl.utility.cacao;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.util.math.BlockPos;

public final class RoutePlanner {
    private List<CocoaPlant> cached = List.of();

    public List<CocoaPlant> order(List<CocoaPlant> candidates, BlockPos origin, String mode) {
        List<CocoaPlant> ordered = new ArrayList<>(candidates);
        Comparator<CocoaPlant> nearest = Comparator.comparingDouble(p -> p.position().getSquaredDistance(origin));
        switch (mode) {
            case CacaoSettings.ROUTE_NEAREST -> ordered.sort(nearest);
            case CacaoSettings.ROUTE_ROWS -> ordered.sort(Comparator.comparingInt((CocoaPlant p) -> p.position().getZ())
                .thenComparingInt(p -> p.position().getX()).thenComparingInt(p -> p.position().getY()));
            case CacaoSettings.ROUTE_CACHED -> {
                if (!cached.isEmpty()) {
                    List<Long> keys = cached.stream().map(p -> p.position().asLong()).toList();
                    ordered.sort(Comparator.<CocoaPlant>comparingInt(p -> {
                        int index = keys.indexOf(p.position().asLong());
                        return index < 0 ? Integer.MAX_VALUE : index;
                    }).thenComparing(nearest));
                } else ordered.sort(nearest);
            }
            default -> ordered.sort(serpentine());
        }
        cached = List.copyOf(ordered);
        return ordered;
    }

    private static Comparator<CocoaPlant> serpentine() {
        // Alternate X direction per Z row to avoid crossing the whole farm after every row.
        return Comparator.comparingInt((CocoaPlant p) -> p.position().getZ())
            .thenComparingInt(p -> (Math.floorMod(p.position().getZ(), 2) == 0 ? 1 : -1) * p.position().getX())
            .thenComparingInt(p -> p.position().getY());
    }
}
