package vurst.visual.client.modules.impl.utility.minetest;

public enum MineTestState {
    IDLE,
    VALIDATE_POSITIONS,
    CHECK_INVENTORY,
    SELECT_ANARCHY,
    SWITCH_ANARCHY,
    WAIT_FOR_ANARCHY,
    SEND_WARP_MINE,
    WAIT_FOR_WARP,
    WAIT_FOR_CHUNKS,
    SCAN_AREA,
    SELECT_TARGET,
    BUILD_PATH,
    FOLLOW_PATH,
    PREPARE_MINING,
    MINE_TARGET,
    COLLECT_DROP,
    RESCAN,
    NEXT_ANARCHY,
    PAUSED,
    ERROR,
    FINISHED
}
