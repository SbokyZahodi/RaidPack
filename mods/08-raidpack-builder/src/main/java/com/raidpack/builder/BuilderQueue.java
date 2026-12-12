package com.raidpack.builder;

import net.minecraft.network.chat.Component;

import java.util.*;


/** Server-thread ledger; the worker may only read the volatile cancellation state. */
final class BuilderQueue<T> {
    private static String tr(String key, Object... args) {
        return Component.translatable(key, args).getString();
    }
    enum State { QUEUED, PLANNING, READY, APPLIED, CANCELLED, FAILED, UNDONE }
    static final class Entry<T> {
        final int id;
        final UUID owner;
        final T value;
        final long createdAt = System.currentTimeMillis();
        volatile State state = State.QUEUED;
        String detail = "";
        long finishedAt;
        Entry(int id, UUID owner, T value) { this.id = id; this.owner = owner; this.value = value; }
        boolean unfinished() { return state == State.QUEUED || state == State.PLANNING || state == State.READY; }
    }
    private final Map<Integer, Entry<T>> entries = new LinkedHashMap<>();
    private Entry<T> active;
    private int nextId = 1;

    Entry<T> offer(UUID owner, T value) {
        if (owned(owner).stream().filter(Entry::unfinished).count() >= 8)
            throw new IllegalArgumentException(tr("g3.builder.queue_full"));
        List<Entry<T>> history = owned(owner);
        if (history.size() >= 32) {
            Entry<T> oldest = history.stream().filter(e -> !e.unfinished() && e.state != State.APPLIED).findFirst().orElse(null);
            if (oldest == null) throw new IllegalArgumentException(tr("g3.builder.history_full"));
            entries.remove(oldest.id);
        }
        Entry<T> entry = new Entry<>(nextId++, owner, value);
        entries.put(entry.id, entry);
        return entry;
    }
    Entry<T> startNext() {
        if (active != null) return null;
        active = entries.values().stream().filter(e -> e.state == State.QUEUED).findFirst().orElse(null);
        if (active != null) active.state = State.PLANNING;
        return active;
    }
    boolean complete(Entry<T> entry, State state, String detail) {
        if (active != entry) return false; // A previous session's callback cannot affect a new session.
        active = null;
        if (entry.state != State.CANCELLED) change(entry, state, detail);
        return true;
    }
    void change(Entry<T> entry, State state, String detail) {
        entry.state = state;
        entry.detail = detail;
        if (!entry.unfinished()) entry.finishedAt = System.currentTimeMillis();
    }
    Entry<T> get(UUID owner, int id) {
        Entry<T> entry = entries.get(id);
        if (entry == null || !entry.owner.equals(owner)) throw new IllegalArgumentException(tr("g3.builder.job_not_found"));
        return entry;
    }
    List<Entry<T>> owned(UUID owner) { return entries.values().stream().filter(e -> e.owner.equals(owner)).toList(); }
    void clear() { if (active != null) active.state = State.CANCELLED; active = null; entries.clear(); }
}
