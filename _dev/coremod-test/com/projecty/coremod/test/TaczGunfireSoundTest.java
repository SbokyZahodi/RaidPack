package com.projecty.coremod.test;

import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;

/** Audits the real TaCZ sample loader and Project Y bridge without starting Minecraft or audio. */
public final class TaczGunfireSoundTest {
    private static final String LOADER = "com/tacz/guns/client/sound/GunSoundInstance";

    public static void main(String[] args) throws Exception {
        try (var jar = new ZipFile(args[0])) {
            ClassNode loader = read(jar.getInputStream(jar.getEntry(LOADER + ".class")).readAllBytes());
            require((loader.access & Opcodes.ACC_FINAL) == 0, "TaCZ sound loader must support positional subclasses");
            require(loader.methods.stream().anyMatch(m -> m.name.equals("<init>")
                    && m.desc.equals("(Lnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundSource;FF"
                            + "Lnet/minecraft/world/entity/Entity;ILnet/minecraft/resources/ResourceLocation;Z)V")
                    && (m.access & Opcodes.ACC_PUBLIC) != 0), "public TaCZ sound constructor");
            boolean customDirectory = false, redirectedSample = false;
            for (var method : loader.methods) for (var instruction : method.instructions) {
                if (instruction instanceof LdcInsnNode ldc && "tacz_sounds".equals(ldc.cst)) customDirectory = true;
                if (instruction instanceof MethodInsnNode call && call.owner.equals(LOADER + "$TaczSound")
                        && call.name.equals("<init>")) redirectedSample = true;
            }
            require(customDirectory && redirectedSample, "TaCZ must redirect samples to tacz_sounds");

            int samples = 0;
            String root = "assets/tacz/custom/tacz_default_gun/assets/tacz/";
            var entries = jar.entries();
            while (entries.hasMoreElements()) {
                var entry = entries.nextElement();
                if (!entry.getName().startsWith(root + "display/guns/") || !entry.getName().endsWith(".json")) continue;
                var display = JsonParser.parseString(new String(jar.getInputStream(entry).readAllBytes(),
                        java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
                if (!display.has("sounds")) continue;
                var sounds = display.getAsJsonObject("sounds");
                String key = sounds.has("shoot_3p") ? "shoot_3p" : "shoot";
                if (!sounds.has(key)) continue;
                String id = sounds.get(key).getAsString();
                if (!id.startsWith("tacz:")) continue;
                require(jar.getEntry(root + "tacz_sounds/" + id.substring(5) + ".ogg") != null,
                        "custom shot sample must exist: " + id);
                samples++;
            }
            require(samples > 0, "installed gun displays must supply actual shot samples");

            Path classes = Path.of(args[1]);
            ClassNode bridge = read(Files.readAllBytes(classes.resolve(
                    "com/example/examplemod/compat/tacz/OfflineGunfireClient$PositionalGunSound.class")));
            require(bridge.superName.equals(LOADER), "distant reports must inherit TaCZ sample redirection");
            ClassNode client = read(Files.readAllBytes(classes.resolve(
                    "com/example/examplemod/compat/tacz/OfflineGunfireClient.class")));
            for (var method : client.methods) for (var instruction : method.instructions)
                if (instruction instanceof MethodInsnNode call)
                    require(!call.owner.equals("net/minecraft/client/resources/sounds/SimpleSoundInstance"),
                            "raw TaCZ samples cannot be played as vanilla sound events");
            System.out.println("TaCZ gunfire sound checks passed: positional loader and " + samples + " custom shot samples (no Minecraft or audio started).");
        }
    }

    private static ClassNode read(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static void require(boolean valid, String message) {
        if (!valid) throw new AssertionError(message);
    }
}
