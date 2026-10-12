package com.example.examplemod.compat.tacz;

import java.lang.reflect.Field;

/** Exception-safe suspension of Oculus's getter override and replacement of the vanilla source. */
final class GunBufferScope implements AutoCloseable {
    private final Object owner, originalSource;
    private final Field source, depth;
    private final int originalDepth;

    GunBufferScope(Object owner, Field source, Field depth, Object replacement) throws IllegalAccessException {
        this.owner = owner; this.source = source; this.depth = depth;
        originalSource = source.get(owner);
        originalDepth = depth.getInt(owner);
        depth.setInt(owner, 0);
        try { source.set(owner, replacement); }
        catch (IllegalAccessException | RuntimeException exception) {
            depth.setInt(owner, originalDepth);
            throw exception;
        }
    }

    @Override public void close() throws IllegalAccessException {
        try { source.set(owner, originalSource); }
        finally { depth.setInt(owner, originalDepth); }
    }
}
