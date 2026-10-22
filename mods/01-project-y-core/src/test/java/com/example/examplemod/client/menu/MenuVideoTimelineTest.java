package com.example.examplemod.client.menu;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.ReadableByteChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;

/** Offline source integrity, original timing, fragmented pipes and optional full MP4 decoding. */
public final class MenuVideoTimelineTest {
    public static void main(String[] args) throws Exception {
        var index = JsonParser.parseString(Files.readString(Path.of(args[0]))).getAsJsonObject();
        var source = new MenuVideoSource(index);
        Path video = Path.of(args[1]);
        require(source.matches(video), "Original MP4 checksum or size differs from its source manifest");
        require(source.frameTimes[0] == 0 && source.frameTimes[source.frameTimes.length - 1] < source.durationNanos,
                "First/last presentation timestamps are invalid");
        var invalid = index.deepCopy();
        invalid.getAsJsonArray("frameTimesNanos").set(1, invalid.getAsJsonArray("frameTimesNanos").get(0));
        try { new MenuVideoSource(invalid); throw new AssertionError("Duplicate timestamps were accepted"); }
        catch (IOException expected) { }
        var buffer = ByteBuffer.allocate(64);
        try (var fragmented = new FragmentedChannel(128)) {
            require(MenuVideoSource.readFrame(fragmented, buffer) && buffer.remaining() == 64, "Fragmented first frame was lost");
            require(MenuVideoSource.readFrame(fragmented, buffer), "Fragmented second frame was lost");
            require(!MenuVideoSource.readFrame(fragmented, buffer), "Clean end of stream was not detected");
        }
        try (var truncated = new FragmentedChannel(63)) {
            try { MenuVideoSource.readFrame(truncated, buffer); throw new AssertionError("Truncated frame was accepted"); }
            catch (IOException expected) { }
        }
        if (args.length > 2) {
            decodeFullLoop(source, video, args[2]);
            checkDecoderLifecycle(source, video, args[2]);
        }
        System.out.println("Menu video: original MP4 SHA-256, " + source.frameTimes.length
                + " presentation timestamps and fragmented/truncated frame pipes passed; no game or UI started.");
    }

    private static void decodeFullLoop(MenuVideoSource source, Path video, String executable) throws Exception {
        var command = MenuVideoSource.command(executable, video, true);
        require(!command.contains("-r") && !command.contains("-vf"), "Video playback must not resample or scale the source");
        Process process = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        long began = System.nanoTime();
        try (var channel = MenuVideoSource.output(process)) {
            var pixels = ByteBuffer.allocateDirect(source.width * source.height * 4);
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] first = null;
            for (int i = 0; i <= source.frameTimes.length; i++) {
                require(MenuVideoSource.readFrame(channel, pixels), "MP4 decoder ended before the loop boundary");
                if (i == 0 || i == source.frameTimes.length) {
                    digest.update(pixels);
                    byte[] hash = digest.digest();
                    if (i == 0) first = hash;
                    else require(Arrays.equals(first, hash), "Loop restarted on a different decoded frame");
                }
            }
        } finally {
            process.destroy();
            require(process.waitFor(10, TimeUnit.SECONDS), "Decoder child process did not stop");
        }
        System.out.printf("Original MP4: all %d frames and matching loop restart decoded through the runtime pipe in %.2f seconds; no rendering.%n",
                source.frameTimes.length, (System.nanoTime() - began) / 1e9);
    }

    private static final class FragmentedChannel implements ReadableByteChannel {
        private int remaining;
        private boolean open = true;
        FragmentedChannel(int length) { remaining = length; }
        @Override public int read(ByteBuffer target) {
            if (remaining == 0) return -1;
            int count = Math.min(7, Math.min(remaining, target.remaining()));
            for (int i = 0; i < count; i++) target.put((byte) i);
            remaining -= count;
            return count;
        }
        @Override public boolean isOpen() { return open; }
        @Override public void close() { open = false; }
    }

    private static void checkDecoderLifecycle(MenuVideoSource source, Path video, String executable) throws Exception {
        var decoder = new MenuVideoDecoder(() -> new MenuVideoDecoder.Input(video, source, executable), 0);
        try {
            for (int i = 0; i < 4; i++) {
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
                ByteBuffer frame;
                while ((frame = decoder.take()) == null && decoder.failure == null && System.nanoTime() < deadline) Thread.sleep(2);
                require(decoder.failure == null, "Runtime decoder failed: " + decoder.failure);
                require(frame != null && frame.remaining() == source.width * source.height * 4, "Runtime decoder did not supply a full frame");
                decoder.startClock(System.nanoTime());
                decoder.release(frame);
            }
        } finally {
            decoder.close();
            require(decoder.awaitStopped(10_000), "Runtime decoder worker did not stop after close");
        }
        var cancelled = new MenuVideoDecoder(() -> new MenuVideoDecoder.Input(video, source, executable), 0);
        cancelled.close();
        require(cancelled.awaitStopped(10_000), "Cancelled decoder worker did not stop");
        System.out.println("Runtime decoder: native buffer reuse, paced frames, active close and startup cancellation passed; no game, audio or GL initialized.");
    }

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
