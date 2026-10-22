package com.example.examplemod.client.menu;

import org.lwjgl.system.MemoryUtil;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.ArrayDeque;

/** Bounded, paced raw-frame decoding. No Minecraft, window, renderer or audio is started here. */
final class MenuVideoDecoder implements AutoCloseable {
    record Input(Path video, MenuVideoSource source, String executable) { }
    interface Loader { Input load() throws IOException; }
    final int revision;
    volatile Input input;
    volatile Throwable failure;
    private final Object lock = new Object();
    private final ArrayDeque<ByteBuffer> free = new ArrayDeque<>();
    private final Thread worker;
    private Process process;
    private ByteBuffer pending;
    private boolean closed;
    private long startedAt;

    MenuVideoDecoder(Loader loader, int revision) {
        this.revision = revision;
        worker = new Thread(() -> decode(loader), "project-y-menu-video");
        worker.setDaemon(true);
        worker.start();
    }

    ByteBuffer take() { synchronized (lock) { var result = pending; pending = null; return result; } }
    void startClock(long now) { synchronized (lock) { if (startedAt == 0) { startedAt = now; lock.notifyAll(); } } }
    boolean awaitStopped(long timeoutMillis) throws InterruptedException { worker.join(timeoutMillis); return !worker.isAlive(); }

    void release(ByteBuffer frame) {
        synchronized (lock) {
            if (closed) MemoryUtil.memFree(frame);
            else free.addLast(frame);
        }
    }

    private boolean awaitFrame(long timestamp) throws InterruptedException {
        synchronized (lock) {
            while (!closed && timestamp > 0 && startedAt == 0) lock.wait();
            while (!closed && timestamp > 0) {
                long remaining = timestamp - (System.nanoTime() - startedAt);
                if (remaining <= 0) break;
                lock.wait(remaining / 1_000_000L, (int) (remaining % 1_000_000L));
            }
            return !closed;
        }
    }

    private void decode(Loader loader) {
        ByteBuffer frame = null;
        try {
            input = loader.load();
            var source = input.source;
            synchronized (lock) {
                if (closed) return;
                for (int i = 0; i < 3; i++) free.add(MemoryUtil.memAlloc(Math.multiplyExact(source.width * source.height, 4)));
                process = new ProcessBuilder(MenuVideoSource.command(input.executable, input.video, true))
                        .redirectError(ProcessBuilder.Redirect.DISCARD).start();
            }
            try (var channel = MenuVideoSource.output(process)) {
                long loopStart = 0;
                int index = 0;
                while (true) {
                    synchronized (lock) {
                        if (closed) return;
                        // At most one frame is being rendered, one pending, and one being decoded.
                        frame = free.removeFirst();
                    }
                    if (!MenuVideoSource.readFrame(channel, frame)) throw new IOException("Unexpected end of original MP4 decode stream");
                    if (!awaitFrame(loopStart + source.frameTimes[index])) return;
                    synchronized (lock) {
                        if (closed) return;
                        if (pending != null) free.addLast(pending);
                        pending = frame;
                        frame = null;
                    }
                    if (++index == source.frameTimes.length) { index = 0; loopStart += source.durationNanos; }
                }
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        } catch (IOException | RuntimeException | LinkageError exception) {
            synchronized (lock) { if (!closed) failure = exception; }
        } finally {
            if (frame != null) release(frame);
            close();
        }
    }

    @Override public void close() {
        Process running;
        synchronized (lock) {
            closed = true;
            if (pending != null) { MemoryUtil.memFree(pending); pending = null; }
            while (!free.isEmpty()) MemoryUtil.memFree(free.removeFirst());
            running = process;
            lock.notifyAll();
        }
        if (running != null) running.destroy();
        if (Thread.currentThread() != worker) worker.interrupt();
    }
}
