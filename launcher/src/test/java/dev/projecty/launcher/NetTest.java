package dev.projecty.launcher;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;

class NetTest {
    @TempDir Path root;
    HttpServer server;
    String url;
    byte[] content = new byte[65536];
    @BeforeEach void setup() throws Exception {
        new Random(17).nextBytes(content); server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0); url = "http://127.0.0.1:" + server.getAddress().getPort() + "/file";
    }
    @AfterEach void stop() { server.stop(0); }
    private Release.Artifact artifact() throws Exception { Path file = root.resolve("source"); Files.write(file, content); return Fixtures.artifact("mods/test.jar", file, url, "managed"); }
    @Test void resumesPartialAndReusesVerifiedCache() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        server.createContext("/file", exchange -> {
            requests.incrementAndGet(); assertEquals("bytes=1024-", exchange.getRequestHeaders().getFirst("Range"));
            exchange.getResponseHeaders().set("Content-Range", "bytes 1024-65535/65536"); exchange.sendResponseHeaders(206, content.length - 1024);
            try (var out = exchange.getResponseBody()) { out.write(content, 1024, content.length - 1024); }
        }); server.start();
        var artifact = artifact(); Path cache = root.resolve("cache"); Files.createDirectories(cache); Files.write(cache.resolve(artifact.sha256() + ".partial"), Arrays.copyOf(content, 1024));
        Net net = new Net(true); Path file = net.download(artifact, cache, n -> { }); assertArrayEquals(content, Files.readAllBytes(file));
        net.download(artifact, cache, n -> { }); assertEquals(1, requests.get());
    }
    @Test void ignoredRangeRestartsInsteadOfAppending() throws Exception {
        server.createContext("/file", exchange -> { exchange.sendResponseHeaders(200, content.length); try (var out = exchange.getResponseBody()) { out.write(content); } }); server.start();
        var artifact = artifact(); Path cache = root.resolve("cache"); Files.createDirectories(cache); Files.write(cache.resolve(artifact.sha256() + ".partial"), Arrays.copyOf(content, 100));
        Path downloaded = new Net(true).download(artifact, cache, n -> { }); assertArrayEquals(content, Files.readAllBytes(downloaded));
    }
    @Test void invalidRangeIsDiscardedThenDownloadedFresh() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        server.createContext("/file", exchange -> {
            int request = requests.incrementAndGet();
            if (request == 1) { exchange.getResponseHeaders().set("Content-Range", "bytes 0-10/65536"); exchange.sendResponseHeaders(206, 11); try (var out = exchange.getResponseBody()) { out.write(content, 0, 11); } }
            else { assertNull(exchange.getRequestHeaders().getFirst("Range")); exchange.sendResponseHeaders(200, content.length); try (var out = exchange.getResponseBody()) { out.write(content); } }
        }); server.start(); var artifact = artifact(); Path cache = root.resolve("cache"); Files.createDirectories(cache); Files.write(cache.resolve(artifact.sha256() + ".partial"), Arrays.copyOf(content, 100));
        assertArrayEquals(content, Files.readAllBytes(new Net(true).download(artifact, cache, n -> { }))); assertEquals(2, requests.get());
    }
    @Test void corruptBytesNeverEnterVerifiedCache() throws Exception {
        server.createContext("/file", exchange -> { byte[] corrupt = content.clone(); corrupt[0]++; exchange.sendResponseHeaders(200, corrupt.length); try (var out = exchange.getResponseBody()) { out.write(corrupt); } }); server.start();
        var artifact = artifact(); Path cache = root.resolve("cache");
        assertThrows(IOException.class, () -> new Net(true).download(artifact, cache, n -> { })); assertFalse(Files.exists(cache.resolve(artifact.sha256())));
    }
    @Test void productionTransportRejectsInsecureUrls() {
        Net net = new Net(); for (String address : List.of(url, "file:///C:/secret", "https://user:pass@example.org/a", "https://example.org/a#fragment")) assertThrows(IOException.class, () -> net.uri(address));
    }
    @Test void officialFilesRetryTemporaryFailureAndVerifySha1() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        server.createContext("/file", exchange -> {
            if (requests.incrementAndGet() == 1) { exchange.sendResponseHeaders(503, -1); exchange.close(); }
            else { exchange.sendResponseHeaders(200, content.length); try (var out = exchange.getResponseBody()) { out.write(content); } }
        }); server.start(); Path source = root.resolve("original"); Files.write(source, content);
        Path target = root.resolve("download"); new Net(true).upstream(url, target, FilesEx.hash(source, "SHA-1"), content.length);
        assertArrayEquals(content, Files.readAllBytes(target)); assertEquals(2, requests.get());
    }
}
