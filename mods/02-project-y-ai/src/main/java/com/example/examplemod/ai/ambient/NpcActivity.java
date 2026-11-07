package com.example.examplemod.ai.ambient;

/** Wire IDs are explicit: reordering this enum must not change the protocol. */
public enum NpcActivity {
    READY(0), RELAXED(1), LOW_READY(2), LOOK_AROUND(3), STRETCH(4), CHECK_GEAR(5),
    TALK(6), SIT(7), WARM_HANDS(8), LIGHT_FIRE(9), SEARCH(10), SHAMBLE(11);

    public final int id;
    NpcActivity(int id) { this.id = id; }
    public boolean seated() { return this == SIT || this == WARM_HANDS || this == LIGHT_FIRE; }
    public boolean stowed() { return this != READY && this != LOW_READY; }
    public static NpcActivity fromId(int id) {
        for (NpcActivity activity : values()) if (activity.id == id) return activity;
        return READY;
    }
}
