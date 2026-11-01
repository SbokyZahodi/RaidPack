package com.example.examplemod.client;

/** Render-thread scope: TaCZ renders NPCs through synthetic player models. */
public final class NpcRenderContext implements AutoCloseable {
    private static int depth;
    private boolean closed;

    private NpcRenderContext() { depth++; }

    public static NpcRenderContext enter() { return new NpcRenderContext(); }
    public static boolean active() { return depth != 0; }

    @Override public void close() {
        if (!closed) { closed = true; depth--; }
    }
}
