package dev.projecty.launcher;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.io.*;
import java.nio.channels.*;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class InstallerTest {
    @TempDir Path temp;
    static final class PowerLoss extends Error { }
    @Test void recoveryAtEveryActivationBoundaryPreservesCharacters() throws Exception {
        for (int fail = 0; fail < 14; fail++) {
            Path root = temp.resolve("case" + fail), oldPayload = root.resolve("game"), staging = root.resolve("staging/new");
            Release old = Fixtures.release(oldPayload, 1), next = Fixtures.release(staging.resolve("game"), 2);
            Json.write(root.resolve("launcher-state/current.json"), Fixtures.state(old));
            Files.createDirectories(root.resolve("game/saves/Мой персонаж")); Files.writeString(root.resolve("game/saves/Мой персонаж/level.dat"), "progress");
            Files.writeString(root.resolve("game/config/user.toml"), "personal=true");
            int point = fail;
            Installer interrupted = new Installer(root, new Net(), p -> { }, step -> { if (step == point) throw new PowerLoss(); });
            boolean interruptedHere = false;
            try { interrupted.activate(staging, Fixtures.state(next), Fixtures.state(old), UUID.randomUUID().toString()); }
            catch (PowerLoss error) { interruptedHere = true; }
            Installer restarted = new Installer(root, new Net(), p -> { });
            restarted.recover(); restarted.recover();
            assertEquals("progress", Files.readString(root.resolve("game/saves/Мой персонаж/level.dat")));
            assertEquals("personal=true", Files.readString(root.resolve("game/config/user.toml")));
            // The commit marker is reached after 4 changes (mod, region, template manifest, current).
            boolean committed = !interruptedHere || fail >= 9;
            assertEquals(committed ? "alpha-2" : "alpha-1", restarted.current().release().id(), "checkpoint " + fail);
            assertEquals(committed ? "mod-2" : "mod-1", Files.readString(root.resolve("game/mods/projecty.jar")));
        }
    }
    @Test void firstInstallRecoversWithoutRemovingUnknownFiles() throws Exception {
        Path root = temp.resolve("fresh"), staging = root.resolve("staging/new"); Release next = Fixtures.release(staging.resolve("game"), 1);
        Files.createDirectories(root.resolve("game/mods")); Files.writeString(root.resolve("game/mods/personal.jar"), "mine");
        Installer interrupted = new Installer(root, new Net(), p -> { }, step -> { if (step == 5) throw new PowerLoss(); });
        assertThrows(PowerLoss.class, () -> interrupted.activate(staging, Fixtures.state(next), null, UUID.randomUUID().toString()));
        new Installer(root, new Net(), p -> { }).recover();
        assertFalse(Files.exists(root.resolve("game/mods/projecty.jar"))); assertEquals("mine", Files.readString(root.resolve("game/mods/personal.jar")));
        assertFalse(Files.exists(root.resolve("launcher-state/current.json")));
    }
    @Test void removesOnlyPreviouslyManagedFiles() throws Exception {
        Path root = temp.resolve("remove"), staging = root.resolve("staging/new"); Release old = Fixtures.release(root.resolve("game"), 1), next = Fixtures.release(staging.resolve("game"), 2);
        Path obsolete = root.resolve("game/mods/obsolete.jar"); Files.writeString(obsolete, "old");
        var oldFiles = new ArrayList<>(old.files()); oldFiles.add(Fixtures.artifact("mods/obsolete.jar", obsolete, "https://example.org/old", "managed"));
        old = new Release(old.schema(), old.id(), old.sequence(), old.channel(), old.title(), old.notes(), old.minecraft(), old.forge(), old.saveSchema(), old.map(), old.java(), old.forgeInstaller(), oldFiles);
        Files.writeString(root.resolve("game/mods/unknown.jar"), "mine");
        new Installer(root, new Net(), p -> { }).activate(staging, Fixtures.state(next), Fixtures.state(old), UUID.randomUUID().toString());
        assertFalse(Files.exists(obsolete)); assertEquals("mine", Files.readString(root.resolve("game/mods/unknown.jar")));
    }
    @Test void rejectsUpdatingWhileSaveIsOpen() throws Exception {
        Path root = temp.resolve("locked"), save = root.resolve("game/saves/person/session.lock"); Files.createDirectories(save.getParent()); Files.writeString(save, "lock");
        try (FileChannel file = FileChannel.open(save, StandardOpenOption.WRITE); FileLock ignored = file.lock()) {
            assertThrows(IOException.class, () -> InstallLock.acquire(root));
        }
        try (InstallLock ignored = InstallLock.acquire(root)) { assertThrows(IOException.class, () -> InstallLock.acquire(root)); }
    }
    @Test void validatesEveryMapFileAndManifestMembership() throws Exception {
        Path game = temp.resolve("game"); Release release = Fixtures.release(game, 1); release.validate(); Installer.verifyTemplate(game, release);
        Files.writeString(game.resolve("projecty/projecty-world/region/r.0.0.mca"), "corrupt");
        assertThrows(IOException.class, () -> Installer.verifyTemplate(game, release));
    }
}
