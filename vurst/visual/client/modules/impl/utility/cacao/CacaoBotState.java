package vurst.visual.client.modules.impl.utility.cacao;

import java.util.EnumSet;

/** Explicit states keep every click and movement bounded to one client tick. */
public enum CacaoBotState {
    IDLE,
    VALIDATING,
    SCANNING,
    SELECTING_TARGET,
    PATHFINDING,
    MOVING_TO_CROP,
    EQUIPPING_AXE,
    BREAKING,
    COLLECTING_DROPS,
    EQUIPPING_COCOA,
    REPLANTING,
    SEARCHING_CHEST,
    MOVING_TO_CHEST,
    OPENING_CHEST,
    DEPOSITING,
    RETURNING,
    WAITING_FOR_GROWTH,
    PAUSED,
    RECOVERING,
    ERROR;

    public boolean canTransitionTo(CacaoBotState next) {
        if (next == null || next == this) return true;
        if (next == IDLE || next == PAUSED || next == ERROR || next == RECOVERING) return true;
        return switch (this) {
            case IDLE -> next == VALIDATING;
            case VALIDATING -> next == SCANNING || next == SEARCHING_CHEST;
            case SCANNING -> EnumSet.of(SELECTING_TARGET, SEARCHING_CHEST, WAITING_FOR_GROWTH).contains(next);
            case SELECTING_TARGET -> next == PATHFINDING || next == SCANNING || next == SEARCHING_CHEST;
            case PATHFINDING -> EnumSet.of(MOVING_TO_CROP, MOVING_TO_CHEST, RETURNING).contains(next);
            case MOVING_TO_CROP -> EnumSet.of(EQUIPPING_AXE, EQUIPPING_COCOA, COLLECTING_DROPS, PATHFINDING).contains(next);
            case EQUIPPING_AXE -> next == BREAKING || next == SELECTING_TARGET;
            case BREAKING -> EnumSet.of(COLLECTING_DROPS, EQUIPPING_COCOA, SCANNING, SELECTING_TARGET).contains(next);
            case COLLECTING_DROPS -> EnumSet.of(PATHFINDING, EQUIPPING_COCOA).contains(next);
            case EQUIPPING_COCOA -> next == REPLANTING;
            case REPLANTING -> EnumSet.of(SCANNING, SELECTING_TARGET, SEARCHING_CHEST).contains(next);
            case SEARCHING_CHEST -> next == PATHFINDING || next == WAITING_FOR_GROWTH;
            case MOVING_TO_CHEST -> next == OPENING_CHEST || next == PATHFINDING;
            case OPENING_CHEST -> next == DEPOSITING || next == SEARCHING_CHEST;
            case DEPOSITING -> EnumSet.of(PATHFINDING, RETURNING, SCANNING, WAITING_FOR_GROWTH, SEARCHING_CHEST).contains(next);
            case RETURNING -> EnumSet.of(SCANNING, WAITING_FOR_GROWTH).contains(next);
            case WAITING_FOR_GROWTH -> next == SCANNING || next == SEARCHING_CHEST;
            case PAUSED -> next != BREAKING && next != DEPOSITING;
            case RECOVERING -> EnumSet.of(PATHFINDING, SCANNING, SEARCHING_CHEST, WAITING_FOR_GROWTH).contains(next);
            case ERROR -> false;
        };
    }
}
