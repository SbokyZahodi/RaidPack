package dev.projecty.launcher;

import java.io.IOException;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;

/** The app is replaced by its verified per-user installer, independently of game content. */
public final class AppUpdate {
    public record Descriptor(int schema, String version, long sequence, String expires, long size, String sha256, String url) { }
    public record Prepared(String version, Path installer, long size, String sha256) {
        public Path verifiedInstaller() throws IOException {
            if (!Files.isRegularFile(installer) || Files.size(installer) != size || !FilesEx.hash(installer).equals(sha256)) throw new IOException("Установщик лаунчера повреждён. Скачайте обновление заново");
            return installer;
        }
    }
    private record Seen(long sequence, String sha256) { }
    private AppUpdate() { }
    public static Prepared prepare(Bootstrap config, Net net, Path root) throws Exception {
        if (config.launcherChannel().isBlank()) throw new IOException("Канал обновления лаунчера ещё не подключён издателем");
        byte[] payload = Feed.verify(net.bytes(config.launcherChannel(), 1024 * 1024), config.publicKey());
        Descriptor release = Json.GSON.fromJson(new String(payload, java.nio.charset.StandardCharsets.UTF_8), Descriptor.class);
        if (release.schema != 1 || release.sequence < 1 || !release.version.matches("[0-9]+\\.[0-9]+\\.[0-9]+")
                || !Instant.parse(release.expires).isAfter(Instant.now()) || Instant.parse(release.expires).isAfter(Instant.now().plusSeconds(32L * 86400)))
            throw new IOException("Некорректный выпуск лаунчера");
        Path watermark = FilesEx.safe(root, "launcher-state/app-channel.json");
        if (Files.exists(watermark)) {
            Seen seen = Json.read(watermark, Seen.class);
            if (release.sequence < seen.sequence || (release.sequence == seen.sequence && !Objects.equals(release.sha256, seen.sha256))) throw new IOException("Отклонён старый выпуск лаунчера");
        }
        if (compare(release.version, "0.2.0") <= 0) return null;
        Release.Artifact artifact = new Release.Artifact("launcher.exe", release.size, release.sha256, List.of(release.url), "managed");
        Path verified = net.download(artifact, root.resolve("cache/sha256"), n -> { });
        Path exe = FilesEx.safe(root, "cache/launcher-" + release.sha256 + ".exe");
        if (!Net.valid(exe, artifact)) Files.copy(verified, exe, StandardCopyOption.REPLACE_EXISTING);
        Json.write(watermark, new Seen(release.sequence, release.sha256));
        return new Prepared(release.version, exe, release.size, release.sha256);
    }
    static int compare(String left, String right) {
        String[] a = left.split("\\."), b = right.split("\\.");
        for (int i = 0; i < 3; i++) { int value = new java.math.BigInteger(a[i]).compareTo(new java.math.BigInteger(b[i])); if (value != 0) return value; } return 0;
    }
}
