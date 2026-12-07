package com.example.examplemod.client;

/** Render-thread scope: TaCZ renders NPCs through synthetic player models. */
public final class NpcRenderContext implements AutoCloseable {
    private static int depth;
    private static long sequence, epoch;
    private final long previousEpoch;
    private boolean closed;

    private NpcRenderContext() {
        previousEpoch = epoch;
        depth++;
        if (++sequence == 0) sequence++;
        epoch = sequence;
    }

    public static NpcRenderContext enter() { return new NpcRenderContext(); }
    public static boolean active() { return depth != 0; }
    /** A render-local lifetime, not an entity/tick cache. Zero disables sampling. */
    public static long sampleEpoch() { return epoch; }

    @Override public void close() {
        if (!closed) { closed = true; depth--; epoch = previousEpoch; }
    }
}
