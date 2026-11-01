package dev.projecty.launcher;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.net.*;
import java.nio.file.*;
import java.security.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;

class FeedTest {
    @TempDir Path root;
    @Test void validatesChannelBindingReplayAndExpiry() throws Exception {
        KeyPair key = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        AtomicReference<byte[]> releaseBody = new AtomicReference<>(), channelBody = new AtomicReference<>();
        server.createContext("/release", e -> { byte[] b = releaseBody.get(); e.sendResponseHeaders(200, b.length); try (var out = e.getResponseBody()) { out.write(b); } });
        server.createContext("/channel", e -> { byte[] b = channelBody.get(); e.sendResponseHeaders(200, b.length); try (var out = e.getResponseBody()) { out.write(b); } }); server.start();
        try {
            Feed feed = new Feed(new Net(true), new Bootstrap(Map.of("alpha", base + "/channel"), Base64.getEncoder().encodeToString(key.getPublic().getEncoded()), ""));
            Release release = Fixtures.release(root.resolve("payload"), 2);
            releaseBody.set(Json.GSON.toJson(Fixtures.signed(release, key)).getBytes());
            Path descriptor = root.resolve("release.json"); Json.write(descriptor, release);
            Release.Channel channel = new Release.Channel(1, "alpha", 2, base + "/release", FilesEx.hash(descriptor), Instant.now().plusSeconds(86400).toString());
            channelBody.set(Json.GSON.toJson(Fixtures.signed(channel, key)).getBytes());
            assertEquals("alpha-2", feed.latest("alpha", root.resolve("state")).id());
            assertEquals("alpha-2", feed.latest("alpha", root.resolve("state")).id());
            channelBody.set(Json.GSON.toJson(Fixtures.signed(new Release.Channel(1, "alpha", 1, base + "/release", channel.releaseSha256(), channel.expires()), key)).getBytes());
            assertThrows(IOException.class, () -> feed.latest("alpha", root.resolve("state")));
            channelBody.set(Json.GSON.toJson(Fixtures.signed(new Release.Channel(1, "alpha", 3, base + "/release", channel.releaseSha256(), Instant.now().minusSeconds(1).toString()), key)).getBytes());
            assertThrows(IOException.class, () -> feed.latest("alpha", root.resolve("state")));
            channelBody.set(Json.GSON.toJson(Fixtures.signed(new Release.Channel(1, "alpha", 3, base + "/release", "0".repeat(64), channel.expires()), key)).getBytes());
            assertThrows(IOException.class, () -> feed.latest("alpha", root.resolve("state")));
        } finally { server.stop(0); }
    }
}
