package com.example.examplemod.inventory;

import java.util.Arrays;
import java.util.function.IntPredicate;

/**
 * Client-side reveal schedule for one open loot container.
 *
 * <p>The schedule is a pure function of the container kind, the packed grid and
 * the entries that actually hold loot. Each profile gives a different reading
 * rhythm: crates and backpacks reveal in a staggered reading order, bodies are
 * checked in two passes (pockets, then the bag), and safes are read column by
 * column. Empty cells never receive a reveal tick.</p>
 *
 * <p>The server deadline and this schedule use the same duration, so the visual
 * never has to hide an item that the player has already been allowed to take.</p>
 */
public final class LootSearchOrder {
    private static final int[] NO_REVEALS = new int[0];
    private static final LootSearchOrder EMPTY =
            new LootSearchOrder(LootContainerKind.CRATE, 0, NO_REVEALS, 0);

    private final LootContainerKind kind;
    private final int duration;
    private final int[] revealTicks;
    private final int itemCount;

    private LootSearchOrder(LootContainerKind kind, int duration, int[] revealTicks, int itemCount) {
        this.kind = kind;
        this.duration = duration;
        this.revealTicks = revealTicks;
        this.itemCount = itemCount;
    }

    public static LootSearchOrder empty() {
        return EMPTY;
    }

    /**
     * Builds the reveal schedule for a packed container grid.
     *
     * @param kind        container personality; null falls back to a crate
     * @param layout      packed grid; hidden cells are skipped
     * @param windowTicks ticks the scan may use; empty containers get a short beat
     * @param holdsLoot   whether the backing slot of a cell holds an item
     */
    public static LootSearchOrder plan(LootContainerKind kind, LootGridLayout layout,
                                       int windowTicks, IntPredicate holdsLoot) {
        if (layout == null || layout.slots().isEmpty()) {
            return EMPTY;
        }
        LootContainerKind profile = kind == null ? LootContainerKind.CRATE : kind;
        int[] reveal = new int[layout.slots().size()];
        Arrays.fill(reveal, -1);
        int count = 0;
        for (int slot = 0; slot < reveal.length; slot++) {
            if (!holdsLoot.test(slot)) {
                continue;
            }
            LootGridLayout.Cell cell = layout.slots().get(slot);
            if (!cell.visible()) {
                continue;
            }
            reveal[slot] = revealTick(profile, layout, cell, windowTicks);
            count++;
        }
        int duration = count == 0 ? LootContainerKind.EMPTY_TICKS : Math.max(1, windowTicks);
        for (int slot = 0; slot < reveal.length; slot++) {
            if (reveal[slot] >= duration) {
                reveal[slot] = duration - 1;
            }
        }
        return new LootSearchOrder(profile, duration, reveal, count);
    }

    public LootContainerKind kind() {
        return kind;
    }

    /** Ticks the whole profile occupies. */
    public int durationTicks() {
        return duration;
    }

    /** Non-empty stacks on the schedule. */
    public int itemCount() {
        return itemCount;
    }

    /** First tick the given slot is visible, or -1 for an empty slot. */
    public int revealTick(int slot) {
        if (slot < 0 || slot >= revealTicks.length) {
            return -1;
        }
        return revealTicks[slot];
    }

    /** True once the given slot has been reached by the profile. */
    public boolean isRevealed(int slot, float tick) {
        return revealTick(slot) >= 0 && tick >= revealTicks[slot];
    }

    /** Number of non-empty stacks revealed by the given tick. */
    public int revealedCount(float tick) {
        int revealed = 0;
        for (int slot = 0; slot < revealTicks.length; slot++) {
            if (revealTicks[slot] >= 0 && tick >= revealTicks[slot]) {
                revealed++;
            }
        }
        return revealed;
    }

    private static int revealTick(LootContainerKind kind, LootGridLayout layout,
                                  LootGridLayout.Cell cell, int windowTicks) {
        int duration = Math.max(2, windowTicks);
        double column = (cell.x() + cell.width() / 2.0D) / Math.max(1, layout.columns());
        double row = (cell.y() + cell.height() / 2.0D) / Math.max(1, layout.rows());
        double exact;
        switch (kind.style()) {
            case TWO_PASS:
                boolean firstPass = cell.y() <= 1;
                double passStart = firstPass ? 0.02D : 0.52D;
                double passSpan = 0.44D;
                exact = duration * (passStart + column * passSpan
                        + (firstPass ? row : Math.max(0.0D, row - 0.4D)) * 0.06D);
                break;
            case COLUMNS:
                exact = 1.0D + column * (duration - 4.0D) + row * 1.1D;
                break;
            case STAGGER:
            default:
                exact = 1.0D + column * (duration - 4.0D) + row * 1.4D;
                break;
        }
        int tick = (int) Math.round(exact);
        return Math.max(1, Math.min(duration - 1, tick));
    }
}
