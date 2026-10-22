package com.example.examplemod.client.menu;

import com.google.gson.JsonObject;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.ReadableByteChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

/** Original MP4 and presentation timestamps; usable without Minecraft or OpenGL. */
final class MenuVideoSource {
    final int width, height;
    final double fps;
    final long durationNanos, bytes;
    final long[] frameTimes;
    final String sha256;

    MenuVideoSource(JsonObject index) throws IOException {
        width = index.get("width").getAsInt(); height = index.get("height").getAsInt();
        int numerator = index.get("fpsNumerator").getAsInt(), denominator = index.get("fpsDenominator").getAsInt();
        fps = numerator / (double) denominator;
        durationNanos = index.get("durationNanos").getAsLong(); bytes = index.get("bytes").getAsLong();
        sha256 = index.get("sha256").getAsString();
        var times = index.getAsJsonArray("frameTimesNanos");
        if (index.get("format").getAsInt() != 2 || width < 1 || width > 3840 || height < 1 || height > 2160
                || denominator < 1 || !Double.isFinite(fps) || fps < 1 || fps > 240
                || times.isEmpty() || times.size() > 14400 || durationNanos < 1 || durationNanos > 60_000_000_000L
                || bytes < 1 || bytes > 1024L * 1024 * 1024 || !sha256.matches("[a-f0-9]{64}"))
            throw new IOException("Invalid original menu video metadata");
        frameTimes = new long[times.size()];
        for (int i = 0; i < frameTimes.length; i++) {
            frameTimes[i] = times.get(i).getAsLong();
            if ((i == 0 && frameTimes[i] != 0) || (i > 0 && frameTimes[i] <= frameTimes[i - 1])
                    || frameTimes[i] < 0 || frameTimes[i] >= durationNanos)
                throw new IOException("Invalid source presentation timestamp " + i);
        }
    }

    boolean matches(Path file) throws IOException {
        if (!Files.isRegularFile(file) || Files.size(file) != bytes) return false;
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream input = Files.newInputStream(file)) {
                byte[] buffer = new byte[65536];
                for (int count; (count = input.read(buffer)) != -1;) digest.update(buffer, 0, count);
            }
            return HexFormat.of().formatHex(digest.digest()).equals(sha256);
        } catch (NoSuchAlgorithmException exception) { throw new AssertionError(exception); }
    }

    static List<String> command(String executable, Path video, boolean loop) {
        return List.of(executable, "-hide_banner", "-loglevel", "error", "-nostdin", "-threads", "2",
                "-stream_loop", loop ? "-1" : "0", "-i", video.toAbsolutePath().toString(),
                "-map", "0:v:0", "-an", "-sn", "-dn", "-fps_mode", "passthrough",
                "-pix_fmt", "rgba", "-f", "rawvideo", "pipe:1");
    }

    /** Read one complete raw frame even when the pipe returns fragments. */
    static boolean readFrame(ReadableByteChannel channel, ByteBuffer target) throws IOException {
        target.clear();
        while (target.hasRemaining()) {
            if (channel.read(target) == -1) {
                if (target.position() != 0) throw new IOException("Truncated raw video frame");
                return false;
            }
        }
        target.flip();
        return true;
    }

    static ReadableByteChannel output(Process process) { return Channels.newChannel(process.getInputStream()); }
}
