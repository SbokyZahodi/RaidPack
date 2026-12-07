package com.example.examplemod.compat.tacz;

import java.util.LinkedHashMap;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Admission refuses an over-budget active scene instead of cycling its meshes
 * through allocation and eviction every frame. No native buffers are retained. */
final class TaczMeshCache<K, V> {
    private static final class Entry<V> {
        final V value;
        final long bytes;
        long used;
        Entry(V value, long bytes, long used) { this.value = value; this.bytes = bytes; this.used = used; }
    }
    private final LinkedHashMap<K, Entry<V>> entries = new LinkedHashMap<>(32, .75f, true);
    private final long budget;
    private final int maxEntries;
    private final Consumer<V> onEvict;
    private long usedBytes;
    TaczMeshCache(long budget, int maxEntries) { this(budget, maxEntries, null); }
    TaczMeshCache(long budget, int maxEntries, Consumer<V> onEvict) {
        this.budget = budget; this.maxEntries = maxEntries; this.onEvict = onEvict;
    }
    boolean needsTouch() { return entries.size() >= (maxEntries * 3) / 4 || usedBytes >= (budget * 3) / 4; }
    V get(K key, long now) {
        Entry<V> e = entries.get(key);
        if (e == null) return null;
        e.used = now;
        return e.value;
    }
    boolean canAdmit(long now) {
        if (entries.size() < maxEntries) return true;
        var i = entries.entrySet().iterator();
        return !i.hasNext() || now - i.next().getValue().used >= 1_000_000_000L;
    }

    V admit(K key, long bytes, long now, Supplier<V> factory) {
        if (bytes > budget || bytes < 0) return null;
        while (usedBytes + bytes > budget || entries.size() >= maxEntries) {
            var i = entries.entrySet().iterator();
            if (!i.hasNext()) return null;
            Entry<V> e = i.next().getValue();
            if (now - e.used < 1_000_000_000L) return null;
            usedBytes -= e.bytes; i.remove();
            if (onEvict != null) onEvict.accept(e.value);
        }
        V value = factory.get();
        entries.put(key, new Entry<>(value, bytes, now)); usedBytes += bytes;
        return value;
    }
    void remove(K key) {
        Entry<V> e = entries.remove(key);
        if (e != null) {
            usedBytes -= e.bytes;
            if (onEvict != null) onEvict.accept(e.value);
        }
    }
    void clear() {
        if (onEvict != null) for (Entry<V> e : entries.values()) onEvict.accept(e.value);
        entries.clear(); usedBytes = 0;
    }
    long bytes() { return usedBytes; }
}
