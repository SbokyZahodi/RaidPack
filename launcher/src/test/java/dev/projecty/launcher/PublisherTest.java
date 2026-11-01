package dev.projecty.launcher;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class PublisherTest {
    @TempDir Path root;
    @Test void buildsImmutableContentAddressedReleaseAndSignedChannel() throws Exception {
        Path payload = root.resolve("payload"); Release draft = Fixtures.release(payload, 1);
        List<Publisher.Source> sources = new ArrayList<>();
        for (var file : draft.files()) sources.add(new Publisher.Source(file.path(), file.path(), file.sha256(), file.size(), file.policy(), "owned", "fixture license", "Fixture author", List.of()));
        Path lock = root.resolve("lock.json"), descriptor = root.resolve("draft.json"), out = root.resolve("release");
        Json.write(lock, new Publisher.Lock(1, "player", sources)); Json.write(descriptor, draft);
        Publisher.pack(payload, lock, descriptor, out, "https://cdn.example.org");
        Release release = Json.read(out.resolve("release.json"), Release.class); release.validate();
        for (var file : release.files()) { assertTrue(Files.exists(out.resolve("objects/" + file.sha256()))); assertEquals(List.of("https://cdn.example.org/objects/" + file.sha256()), file.urls()); }
        assertThrows(IOException.class, () -> Publisher.pack(payload, lock, descriptor, out, "https://cdn.example.org"));
        Path privateKey = root.resolve("private.key"), publicKey = root.resolve("public.txt"); Publisher.keygen(privateKey, publicKey);
        Path signed = out.resolve("release.signed.json"); Publisher.sign(out.resolve("release.json"), privateKey, signed);
        assertArrayEquals(Files.readAllBytes(out.resolve("release.json")), Feed.verify(Files.readAllBytes(signed), Files.readString(publicKey)));
        Publisher.channel(out.resolve("release.json"), "https://cdn.example.org/releases/alpha-1.signed.json", 7, out.resolve("channel.json"));
        Publisher.sign(out.resolve("channel.json"), privateKey, out.resolve("channel.signed.json"));
        assertThrows(IOException.class, () -> Publisher.sign(out.resolve("release.json"), privateKey, signed));
    }
    @Test void exportsSanitizedDerivativeWithoutEditingAcceptedTemplate() throws Exception {
        Path game = root.resolve("accepted"); Fixtures.release(game, 1); Path accepted = game.resolve("projecty/projecty-world");
        Path level = accepted.resolve("level.dat"), manifest = accepted.resolve("project_y_template.sha256"); Files.write(level, Fixtures.level(true));
        List<String> lines = new ArrayList<>(Files.readAllLines(manifest));
        for (int i = 0; i < lines.size(); i++) if (lines.get(i).endsWith("  level.dat")) lines.set(i, FilesEx.hash(level) + "  level.dat");
        Files.write(manifest, lines); String original = FilesEx.hash(level), originalManifest = FilesEx.hash(manifest);
        Publisher.template(accepted, root.resolve("export"));
        assertEquals(original, FilesEx.hash(level)); assertEquals(originalManifest, FilesEx.hash(manifest));
        Nbt.verifyCleanTemplate(root.resolve("export/projecty/projecty-world/level.dat"));
        assertThrows(IOException.class, () -> Publisher.template(accepted, accepted.resolve("child")));
    }
    @Test void wrongLockBytesOrUnreviewedRightsStopPublication() throws Exception {
        Path payload = root.resolve("payload"); Release draft = Fixtures.release(payload, 1); Path descriptor = root.resolve("draft.json"); Json.write(descriptor, draft);
        Path lock = root.resolve("lock.json"); var file = draft.files().get(0);
        Json.write(lock, new Publisher.Lock(1, "player", List.of(new Publisher.Source(file.path(), file.path(), file.sha256(), file.size(), "managed", "unreviewed", "", "", List.of()))));
        assertThrows(IOException.class, () -> Publisher.pack(payload, lock, descriptor, root.resolve("out"), "https://cdn.example.org")); assertFalse(Files.exists(root.resolve("out")));
    }
}
