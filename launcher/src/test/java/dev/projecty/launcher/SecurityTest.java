package dev.projecty.launcher;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.zip.*;
import static org.junit.jupiter.api.Assertions.*;

class SecurityTest {
    @TempDir Path root;
    @Test void rejectsWindowsTraversalAndDevicePaths() {
        for (String name : List.of("../escape", "/absolute", "C:/evil", "a\\b", "a/../../b", "a//b", "a/./b", "a/file:stream", "NUL.txt", "a/COM1", "a/end.", "a/end ", "a/*"))
            assertThrows(IOException.class, () -> FilesEx.safe(root, name), name);
    }
    @Test void savesAndPersonalStateNeverBecomeManagedContent() {
        for (String path : List.of("saves/person/level.dat", "options.txt", "screenshots/a.png", "journeymap/a", "projecty/projecty-world/playerdata/a.dat", "projecty/projecty-world/session.lock", "projecty/projecty-world/data/project_y_hideout.dat")) assertFalse(Release.managed(path), path);
    }
    @Test void signatureTamperingIsRejected() throws Exception {
        KeyPair key = KeyPairGenerator.getInstance("Ed25519").generateKeyPair(); String publicKey = Base64.getEncoder().encodeToString(key.getPublic().getEncoded());
        Feed.Envelope signed = Fixtures.signed(Map.of("release", "alpha-1"), key);
        assertTrue(new String(Feed.verify(Json.GSON.toJson(signed).getBytes(), publicKey)).contains("alpha-1"));
        Feed.Envelope changed = new Feed.Envelope(Base64.getEncoder().encodeToString("changed".getBytes()), signed.signature());
        assertThrows(IOException.class, () -> Feed.verify(Json.GSON.toJson(changed).getBytes(), publicKey));
    }
    @Test void archiveTraversalAndBombAreRejected() throws Exception {
        Path archive = root.resolve("bad.zip");
        zip(archive, "../outside.txt", new byte[]{1});
        assertThrows(IOException.class, () -> FilesEx.unzip(archive, root.resolve("out"), 1024, 5));
        assertFalse(Files.exists(root.resolve("outside.txt")));
        zip(archive, "large.bin", new byte[2048]); assertThrows(IOException.class, () -> FilesEx.unzip(archive, root.resolve("out"), 1024, 5));
    }
    @Test void archiveCaseCollisionsAreRejected() throws Exception {
        Path archive = root.resolve("case.zip");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(archive))) {
            for (String name : List.of("Bin/File.txt", "Bin/file.txt")) { out.putNextEntry(new ZipEntry(name)); out.write(1); out.closeEntry(); }
        }
        assertThrows(IOException.class, () -> FilesEx.unzip(archive, root.resolve("out"), 1024, 5));
    }
    @Test void nbtAuditRejectsPlayerAndPreservesWorldgen() throws Exception {
        Path file = root.resolve("level.dat"); Files.write(file, Fixtures.level(false)); Nbt.verifyCleanTemplate(file);
        Files.write(file, Fixtures.level(true)); assertThrows(IOException.class, () -> Nbt.verifyCleanTemplate(file));
        byte[] original = Files.readAllBytes(file); Path clean = root.resolve("clean.dat"); Nbt.cleanCopy(file, clean); Nbt.verifyCleanTemplate(clean);
        assertArrayEquals(original, Files.readAllBytes(file));
    }
    private static void zip(Path path, String name, byte[] bytes) throws IOException {
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(path))) { out.putNextEntry(new ZipEntry(name)); out.write(bytes); out.closeEntry(); }
    }
}
