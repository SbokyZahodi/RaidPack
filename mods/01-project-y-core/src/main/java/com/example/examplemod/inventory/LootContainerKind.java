package com.example.examplemod.inventory;

/**
 * Visual personality of an opened loot container.
 *
 * <p>The kind travels with the menu data so the client and the server agree on
 * how long a search takes. The client uses it to pick the scan motion and the
 * reveal pacing; the server only needs the duration. Ordinary containers fall
 * back to {@link #CRATE} when older menu data carries no kind.</p>
 */
public enum LootContainerKind {
    CRATE(0, 23, SearchStyle.STAGGER, 0xFFFFAF32),
    BACKPACK(1, 25, SearchStyle.STAGGER, 0xFFFFAF32),
    BODY(2, 33, SearchStyle.TWO_PASS, 0xFFFFAF32),
    SAFE(3, 36, SearchStyle.COLUMNS, 0xFFA9C3C8),
    MUTANT(4, 44, SearchStyle.TWO_PASS, 0xFFC96B5D);

    /** Short beat used for an empty container: it still opens, but says so quickly. */
    public static final int EMPTY_TICKS = 10;

    public enum SearchStyle {
        STAGGER,
        TWO_PASS,
        COLUMNS
    }

    private final int wireId;
    private final int ticks;
    private final SearchStyle style;
    private final int accent;

    LootContainerKind(int wireId, int ticks, SearchStyle style, int accent) {
        this.wireId = wireId;
        this.ticks = ticks;
        this.style = style;
        this.accent = accent;
    }

    public int wireId() {
        return wireId;
    }

    public int ticks() {
        return ticks;
    }

    public SearchStyle style() {
        return style;
    }

    /** ARGB accent used by the scan and the progress line. */
    public int accent() {
        return accent;
    }

    /** Empty containers only need a short confirmation beat. */
    public int searchTicks(int stackCount) {
        return stackCount <= 0 ? EMPTY_TICKS : ticks;
    }

    public static LootContainerKind fromWire(int wireId) {
        for (LootContainerKind kind : values()) {
            if (kind.wireId == wireId) {
                return kind;
            }
        }
        return CRATE;
    }

    /** Legacy menu data only carried the skinning flag and the NPC identity. */
    public static LootContainerKind derive(boolean skinning, LootNpcIdentity identity) {
        if (skinning) return MUTANT;
        if (identity != null) return BODY;
        return CRATE;
    }
}
