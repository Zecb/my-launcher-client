package vurst.visual.client.modules.impl.utility.autoapple;

import java.util.EnumSet;

public enum AutoAppleFarmState {
    IDLE, PRECHECK, MOVE_TO_ANCHOR, CHECK_PLANTING_SPOT, CLEAR_PLANTING_SPOT,
    SELECT_SAPLING, PLANT_SAPLING, WAIT_FOR_PLANT_CONFIRMATION, SELECT_BONE_MEAL,
    APPLY_BONE_MEAL, WAIT_FOR_GROWTH, SCAN_TREE, BUILD_BREAK_QUEUE, BREAK_LEAVES,
    BREAK_LOGS, COLLECT_DROPS, CLEAN_INVENTORY, WAIT_BEFORE_NEXT_CYCLE, PAUSED,
    RECOVERY, ERROR;

    public boolean canTransitionTo(AutoAppleFarmState next) {
        if (next == this) return true;
        if (EnumSet.of(PAUSED, RECOVERY, ERROR, IDLE).contains(next)) return true;
        return switch (this) {
            case IDLE, PAUSED, RECOVERY -> next == PRECHECK;
            case PRECHECK -> next == MOVE_TO_ANCHOR || next == CHECK_PLANTING_SPOT;
            case MOVE_TO_ANCHOR -> next == CHECK_PLANTING_SPOT || next == PRECHECK;
            case CHECK_PLANTING_SPOT -> next == CLEAR_PLANTING_SPOT || next == SELECT_SAPLING
                || next == SELECT_BONE_MEAL || next == SCAN_TREE;
            case CLEAR_PLANTING_SPOT -> next == CHECK_PLANTING_SPOT;
            case SELECT_SAPLING -> next == PLANT_SAPLING;
            case PLANT_SAPLING -> next == WAIT_FOR_PLANT_CONFIRMATION;
            case WAIT_FOR_PLANT_CONFIRMATION -> next == PLANT_SAPLING || next == SELECT_BONE_MEAL;
            case SELECT_BONE_MEAL -> next == APPLY_BONE_MEAL;
            case APPLY_BONE_MEAL -> next == WAIT_FOR_GROWTH;
            case WAIT_FOR_GROWTH -> next == APPLY_BONE_MEAL || next == SCAN_TREE;
            case SCAN_TREE -> next == BUILD_BREAK_QUEUE;
            case BUILD_BREAK_QUEUE -> next == BREAK_LEAVES || next == BREAK_LOGS || next == COLLECT_DROPS;
            case BREAK_LEAVES -> next == BREAK_LOGS || next == COLLECT_DROPS || next == CLEAN_INVENTORY;
            case BREAK_LOGS -> next == COLLECT_DROPS || next == CLEAN_INVENTORY;
            case COLLECT_DROPS -> next == MOVE_TO_ANCHOR || next == CLEAN_INVENTORY;
            case CLEAN_INVENTORY -> next == WAIT_BEFORE_NEXT_CYCLE;
            case WAIT_BEFORE_NEXT_CYCLE -> next == PRECHECK;
            case ERROR -> false;
        };
    }
}
