package vurst.visual.client.modules.impl.utility.cacao;

import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

public record CocoaPlant(
    BlockPos position,
    Direction attachedSide,
    int age,
    BlockPos jungleLog,
    boolean approachable,
    boolean reachable,
    PlantingState plantingState
) {
    public CocoaPlant withPlantingState(PlantingState state) {
        return new CocoaPlant(position, attachedSide, age, jungleLog, approachable, reachable, state);
    }

    public enum PlantingState { PRESENT, HARVESTED, REPLANTED, FAILED }
}
