package dev.projecty.launcher;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

/** Explicit opt-in integration check: downloads and runs Forge build processors, NEVER launches Minecraft. */
public final class ProvisionSmoke {
    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]).toAbsolutePath().normalize(); Files.createDirectories(root);
        Release fixture = Fixtures.release(root.resolve("synthetic-payload"), 1);
        Release.Artifact forge = new Release.Artifact("forge-installer.jar", 6078070,
                "1912760b4cb6b803d8a826de603c9076b1da71ec2765e9a1f8c1ca78f65278e3",
                List.of("https://maven.minecraftforge.net/net/minecraftforge/forge/1.20.1-47.4.10/forge-1.20.1-47.4.10-installer.jar"), "managed");
        Release release = new Release(fixture.schema(), fixture.id(), fixture.sequence(), fixture.channel(), fixture.title(), fixture.notes(), fixture.minecraft(), fixture.forge(), fixture.saveSchema(), fixture.map(), fixture.java(), forge, fixture.files());
        AtomicLong last = new AtomicLong();
        Minecraft.Plan plan = new Minecraft(root, new Net(), p -> {
            long now = System.currentTimeMillis(); if (now - last.get() > 10000) { last.set(now); System.out.println(p.phase() + " " + p.done() + "/" + p.total()); }
        }, Path.of(System.getProperty("java.home"), "bin", "java.exe")).prepare(release, "unused-in-build-check");
        for (Minecraft.CheckedFile file : plan.files()) if (!file.valid(root)) throw new AssertionError(file.path());
        List<String> launch = Launch.arguments(root, new Installer.State(release, plan, "unused"),
                new Auth.Account("BuildCheck", "a".repeat(32), "NOT-A-REAL-TOKEN", "", Long.MAX_VALUE), 4096, "test-client");
        if (launch.stream().anyMatch(s -> s.contains("${"))) throw new AssertionError("Unresolved placeholder");
        Json.write(root.resolve("verified-plan.json"), plan);
        System.out.println("Verified " + plan.files().size() + " files and Forge launch arguments. No game process was started.");
    }
}
