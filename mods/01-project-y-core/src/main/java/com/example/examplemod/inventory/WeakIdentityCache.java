package com.example.examplemod.inventory;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** Entity.equals compares network ids, which are shared across logical sides. */
final class WeakIdentityCache<K, V> {
    private record Entry<K, V>(WeakReference<K> owner, V value) {}
    private final List<Entry<K, V>> entries = new ArrayList<>();

    synchronized V getOrCreate(K owner, Function<K, V> factory) {
        for (var iterator = entries.iterator(); iterator.hasNext();) {
            Entry<K, V> entry = iterator.next();
            K existing = entry.owner().get();
            if (existing == null) iterator.remove();
            else if (existing == owner) return entry.value();
        }
        V value = factory.apply(owner);
        entries.add(new Entry<>(new WeakReference<>(owner), value));
        return value;
    }

    synchronized void remove(K owner) {
        entries.removeIf(entry -> entry.owner().get() == null || entry.owner().get() == owner);
    }
}
