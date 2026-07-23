package vurst.visual.client.modules.impl.utility.cacao;

import java.util.List;
import net.minecraft.util.math.BlockPos;

public record CacaoScanSnapshot(List<CocoaPlant> maturePlants, List<CocoaPlant> allPlants,
                                List<StorageTarget> storages, List<BlockPos> jungleLogs,
                                boolean complete) {
    public static CacaoScanSnapshot empty() { return new CacaoScanSnapshot(List.of(), List.of(), List.of(), List.of(), false); }
}
