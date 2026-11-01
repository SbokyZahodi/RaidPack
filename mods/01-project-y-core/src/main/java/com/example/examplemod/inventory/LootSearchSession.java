package com.example.examplemod.inventory;

/** One open menu's search. Closing discards it without writing any history. */
public final class LootSearchSession {
    private final long startedAt;
    private final int duration;
    private final Runnable onComplete;
    private boolean completed;
    private boolean cancelled;

    public LootSearchSession(long startedAt, LootContainerKind kind, int stackCount,
                             Runnable onComplete) {
        this.startedAt = startedAt;
        this.duration = durationTicks(kind, stackCount);
        this.onComplete = onComplete;
    }

    /** Server-side deadline matching the client profile for this container. */
    public static int durationTicks(LootContainerKind kind, int stackCount) {
        return (kind == null ? LootContainerKind.CRATE : kind).searchTicks(stackCount);
    }

    /** Server time prevents a completion message from skipping the search. */
    public boolean complete(long now) {
        if (cancelled || completed || now - startedAt < duration) return false;
        completed = true;
        onComplete.run();
        return true;
    }

    public void cancel() {
        cancelled = true;
    }
}
