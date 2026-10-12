package com.example.examplemod.builder;

import java.util.UUID;

/** Offline queue lifecycle: ownership, cancellation races, sessions, FIFO and retained history. */
public final class BuilderQueueTest {
    public static void main(String[] args) {
        var queue = new BuilderQueue<String>(); UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        var first = queue.offer(a, "first"); var second = queue.offer(a, "second"); var third = queue.offer(b, "third");
        check(queue.startNext() == first, "FIFO first");
        check(queue.startNext() == null, "Single active planner");
        rejects(() -> queue.get(b, first.id), "Foreign jobs must be inaccessible");
        queue.change(first, BuilderQueue.State.CANCELLED, "cancelled");
        check(queue.startNext() == null, "Cancellation must await worker completion");
        check(queue.complete(first, BuilderQueue.State.READY, "late result"), "Cancelled worker completes");
        check(first.state == BuilderQueue.State.CANCELLED, "Late result must not resurrect a job");
        check(queue.startNext() == second, "Advance to next job");
        queue.complete(second, BuilderQueue.State.READY, "ready");
        check(queue.startNext() == third, "Approval does not block planning");
        queue.change(second, BuilderQueue.State.APPLIED, "built");
        queue.change(second, BuilderQueue.State.UNDONE, "undo");
        check(second.finishedAt > 0, "Completed job has timestamp");
        queue.clear(); var newJob = queue.offer(a, "new session"); queue.startNext();
        check(!queue.complete(third, BuilderQueue.State.READY, "stale callback"), "Old session callback is ignored");
        check(queue.get(a, newJob.id).state == BuilderQueue.State.PLANNING, "New session remains active");
        queue.clear();
        for (int i = 0; i < 8; i++) queue.offer(a, "queued");
        rejects(() -> queue.offer(a, "ninth"), "Unfinished job limit");
        check(queue.owned(a).size() == 8, "Rejected job cannot evict pending plans");
        queue.clear();
        for (int i = 0; i < 40; i++) {
            var entry = queue.offer(a, "history"); queue.startNext(); queue.complete(entry, BuilderQueue.State.FAILED, "failure");
        }
        check(queue.owned(a).size() == 32, "History stays bounded");
        System.out.println("Builder queue: FIFO, ownership, cancellation, stale sessions, limits and history passed");
    }
    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
    private static void rejects(Runnable action, String message) {
        try { action.run(); } catch (IllegalArgumentException expected) { return; }
        throw new AssertionError(message);
    }
}
