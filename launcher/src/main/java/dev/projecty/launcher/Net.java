package dev.projecty.launcher;

import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongConsumer;

public final class Net {
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20))
            .followRedirects(HttpClient.Redirect.NEVER).build();
    private final boolean loopback;
    private final ConcurrentMap<String, Object> downloads = new ConcurrentHashMap<>();
    public Net() { this(false); }
    Net(boolean loopback) { this.loopback = loopback; }
    public URI uri(String value) throws IOException {
        URI uri;
        try { uri = URI.create(value); } catch (RuntimeException e) { throw new IOException("Некорректный URL", e); }
        if (uri.getUserInfo() != null || uri.getFragment() != null || uri.getHost() == null
                || !("https".equals(uri.getScheme()) || (loopback && "http".equals(uri.getScheme())
                && "127.0.0.1".equals(uri.getHost())))) throw new IOException("Требуется HTTPS URL");
        return uri;
    }
    private HttpResponse<InputStream> open(String url, long offset) throws IOException, InterruptedException {
        URI current = uri(url);
        for (int i = 0; i < 6; i++) {
            HttpRequest.Builder request = HttpRequest.newBuilder(current).timeout(Duration.ofMinutes(5))
                    .header("User-Agent", "ProjectYLauncher/0.1.0").header("Accept-Encoding", "identity");
            if (offset > 0) request.header("Range", "bytes=" + offset + "-");
            var response = client.send(request.GET().build(), HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() >= 300 && response.statusCode() < 400) {
                response.body().close();
                current = uri(current.resolve(response.headers().firstValue("Location").orElseThrow(() -> new IOException("Нет Location"))).toString());
            } else return response;
        }
        throw new IOException("Слишком много перенаправлений");
    }
    public byte[] bytes(String url, int max) throws IOException, InterruptedException {
        var response = open(url, 0);
        try (InputStream in = response.body(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            if (response.statusCode() != 200) throw new IOException("Сервер: HTTP " + response.statusCode());
            transfer(in, out, 0, max, n -> { });
            return out.toByteArray();
        }
    }
    public Path download(Release.Artifact file, Path cache, LongConsumer progress) throws IOException, InterruptedException {
        synchronized (downloads.computeIfAbsent(file.sha256(), key -> new Object())) {
            return downloadLocked(file, cache, progress);
        }
    }
    private Path downloadLocked(Release.Artifact file, Path cache, LongConsumer progress) throws IOException, InterruptedException {
        Release.validateArtifact(file);
        Files.createDirectories(cache);
        Path ready = FilesEx.safe(cache, file.sha256()), part = FilesEx.safe(cache, file.sha256() + ".partial");
        if (valid(ready, file)) return ready;
        IOException failure = null;
        for (int attempt = 0; attempt < 4; attempt++) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            String url = file.urls().get(attempt % file.urls().size());
            long offset = Files.isRegularFile(part) ? Files.size(part) : 0;
            if (offset > file.size()) { Files.delete(part); offset = 0; }
            if (offset == file.size() && valid(part, file)) { Json.move(part, ready); return ready; }
            if (offset == file.size()) { Files.deleteIfExists(part); offset = 0; }
            try {
                var response = open(url, offset);
                try (InputStream in = response.body()) {
                    int status = response.statusCode();
                    if (status == 416) { Files.deleteIfExists(part); throw new IOException("Range отклонён"); }
                    boolean append = status == 206 && offset > 0;
                    if (status != 200 && !append) throw new IOException("Загрузка: HTTP " + status);
                    if (append && !response.headers().firstValue("Content-Range").orElse("")
                            .equals("bytes " + offset + "-" + (file.size() - 1) + "/" + file.size())) {
                        Files.deleteIfExists(part); throw new IOException("Некорректный Content-Range");
                    }
                    if (!append) offset = 0;
                    try (OutputStream out = Files.newOutputStream(part, StandardOpenOption.CREATE, StandardOpenOption.WRITE,
                            append ? StandardOpenOption.APPEND : StandardOpenOption.TRUNCATE_EXISTING)) {
                        transfer(in, out, offset, file.size(), progress);
                    }
                }
                if (!valid(part, file)) { Files.deleteIfExists(part); throw new IOException("Размер или SHA-256 не совпадает: " + file.path()); }
                Json.move(part, ready); return ready;
            } catch (IOException e) { failure = e; }
            Thread.sleep(300L * (1L << attempt));
        }
        throw new IOException("Не удалось загрузить " + file.path(), failure);
    }
    public void upstream(String url, Path target, String sha1, long size) throws IOException, InterruptedException {
        IOException failure = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            try { upstreamOnce(url, target, sha1, size); return; }
            catch (IOException e) { failure = e; }
            Thread.sleep(400L << attempt);
        }
        throw new IOException("Официальный файл недоступен: " + target.getFileName(), failure);
    }
    private void upstreamOnce(String url, Path target, String sha1, long size) throws IOException, InterruptedException {
        if (sha1 == null || !sha1.matches("[a-f0-9]{40}") || size < 0 || size > 512L * 1024 * 1024) throw new IOException("Некорректный индекс Mojang");
        if (Files.isRegularFile(target) && Files.size(target) == size && FilesEx.hash(target, "SHA-1").equals(sha1)) return;
        Files.createDirectories(target.toAbsolutePath().getParent());
        Path temp = target.resolveSibling(target.getFileName() + ".partial");
        try {
            var response = open(url, 0);
            try (InputStream in = response.body(); OutputStream out = Files.newOutputStream(temp)) {
                if (response.statusCode() != 200) throw new IOException("Mojang/Maven: HTTP " + response.statusCode());
                transfer(in, out, 0, size, n -> { });
            }
            if (Files.size(temp) != size || !FilesEx.hash(temp, "SHA-1").equals(sha1)) throw new IOException("Не совпадает SHA-1 официального файла");
            Json.move(temp, target);
        } finally { Files.deleteIfExists(temp); }
    }
    static byte[] readLimited(InputStream in, int max) throws IOException, InterruptedException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(); transfer(in, out, 0, max, n -> { }); return out.toByteArray();
    }
    private static void transfer(InputStream in, OutputStream out, long initial, long max, LongConsumer progress) throws IOException, InterruptedException {
        AtomicLong last = new AtomicLong(System.nanoTime());
        Thread owner = Thread.currentThread();
        ScheduledExecutorService guard = Executors.newSingleThreadScheduledExecutor(r -> { Thread t = new Thread(r, "network-timeout"); t.setDaemon(true); return t; });
        guard.scheduleAtFixedRate(() -> {
            if (owner.isInterrupted() || System.nanoTime() - last.get() > TimeUnit.SECONDS.toNanos(35)) try { in.close(); } catch (IOException ignored) { }
        }, 1, 1, TimeUnit.SECONDS);
        try {
            byte[] buffer = new byte[131072]; long total = initial; int n;
            while ((n = in.read(buffer)) != -1) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                last.set(System.nanoTime()); total = Math.addExact(total, n);
                if (total > max) throw new IOException("Загрузка превышает заявленный размер");
                out.write(buffer, 0, n); progress.accept(n);
            }
        } finally { guard.shutdownNow(); }
    }
    public static boolean valid(Path path, Release.Artifact file) throws IOException {
        return Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) && Files.size(path) == file.size() && FilesEx.hash(path).equals(file.sha256());
    }
}
