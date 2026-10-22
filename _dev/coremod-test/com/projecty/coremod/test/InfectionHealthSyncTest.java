package com.projecty.coremod.test;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.zip.ZipFile;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;

/** Executes real vanilla hurtTo plus the production sync adapter using a health-only fixture. */
public final class InfectionHealthSyncTest {
    private static final String FIXTURE = "com/projecty/coremod/test/InfectionHealthProbe";

    public static class Health {
        private float health = 20.0F;
        public float getHealth() { return health; }
        public void setHealth(float value) { health = value; }
    }

    public static void main(String[] args) throws Exception {
        ClassNode vanilla = new ClassNode();
        ClassNode server = new ClassNode();
        try (var jar = new ZipFile(args[0])) {
            new ClassReader(jar.getInputStream(jar.getEntry("net/minecraft/client/player/LocalPlayer.class")))
                    .accept(vanilla, 0);
            new ClassReader(jar.getInputStream(jar.getEntry("net/minecraft/server/level/ServerPlayer.class")))
                    .accept(server, 0);
        }
        // SRG names differ from dev names. Identify the health initializer structurally.
        var candidates = vanilla.methods.stream().filter(m -> m.desc.equals("(F)V")
                && java.util.stream.StreamSupport.stream(m.instructions.spliterator(), false)
                .anyMatch(i -> i instanceof FieldInsnNode f && f.desc.equals("Z"))).toList();
        require(candidates.size() == 1, "Review upstream LocalPlayer health handling");
        MethodNode hurt = candidates.get(0);
        hurt.name = "hurtTo";
        hurt.access = Opcodes.ACC_PUBLIC;
        ClassNode fixture = new ClassNode();
        fixture.version = Opcodes.V17;
        fixture.access = Opcodes.ACC_PUBLIC;
        fixture.name = FIXTURE;
        fixture.superName = Type.getInternalName(Health.class);
        String initialized = null;
        String hurtTime = null;
        Set<String> fields = new HashSet<>();
        for (var instruction : hurt.instructions) {
            if (instruction instanceof FieldInsnNode field) {
                field.owner = FIXTURE;
                if (fields.add(field.name)) fixture.fields.add(new FieldNode(
                        Opcodes.ACC_PUBLIC, field.name, field.desc, null, null));
                if (field.desc.equals("Z")) initialized = field.name;
                if (field.desc.equals("I") && field.getOpcode() == Opcodes.PUTFIELD) hurtTime = field.name;
            } else if (instruction instanceof MethodInsnNode call) {
                require(call.desc.equals("()F") || call.desc.equals("(F)V"), "Unexpected vanilla health call");
                call.owner = FIXTURE;
                call.name = call.desc.equals("()F") ? "getHealth" : "setHealth";
            }
        }
        require(initialized != null && hurtTime != null, "Vanilla hit fields must be found");
        fixture.methods.add(hurt);
        MethodNode constructor = new MethodNode(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        constructor.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
        constructor.instructions.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, fixture.superName, "<init>", "()V", false));
        constructor.instructions.add(new InsnNode(Opcodes.RETURN));
        fixture.methods.add(constructor);

        ClassNode adapter = new ClassNode();
        new ClassReader(Files.readAllBytes(Path.of(args[1]).resolve(
                "com/example/examplemod/client/InfectionHealthClient.class"))).accept(adapter, 0);
        MethodNode apply = adapter.methods.stream().filter(m -> m.name.equals("apply")).findFirst().orElseThrow();
        apply.desc = "(L" + FIXTURE + ";FF)V";
        for (var instruction : apply.instructions) {
            if (instruction instanceof MethodInsnNode call) {
                require(call.name.equals("hurtTo") || call.name.equals("setHealth"),
                        "Adapter must only resolve prior health and apply the silent snapshot");
                call.owner = FIXTURE;
            }
            require(!(instruction instanceof FieldInsnNode), "Adapter must not clear combat hurt fields");
        }
        fixture.methods.add(apply);
        new Analyzer<>(new BasicVerifier()).analyze(FIXTURE, hurt);
        new Analyzer<>(new BasicVerifier()).analyze(FIXTURE, apply);
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        fixture.accept(writer);
        Class<?> probe = new ClassLoader(InfectionHealthSyncTest.class.getClassLoader()) {
            Class<?> define() { return defineClass(FIXTURE.replace('/', '.'), writer.toByteArray(), 0, writer.toByteArray().length); }
        }.define();
        Method vanillaSync = probe.getMethod("hurtTo", float.class);
        Method silentSync = probe.getMethod("apply", probe, float.class, float.class);
        var hitField = probe.getField(hurtTime);
        var initField = probe.getField(initialized);
        Health player = (Health) probe.getConstructor().newInstance();
        initField.setBoolean(player, true);
        vanillaSync.invoke(player, 19.95F);
        require(hitField.getInt(player) == 10, "Reproduce vanilla camera hit on fractional HP loss");

        player.setHealth(20.0F);
        hitField.setInt(player, 0);
        for (int tick = 0; tick < 200; tick++) {
            float before = player.getHealth();
            float after = before - 0.025F;
            silentSync.invoke(null, player, before, after);
            vanillaSync.invoke(player, after); // vanilla health sync follows the custom packet
            require(player.getHealth() == after && hitField.getInt(player) == 0,
                    "Infection-only health packets must never restart the camera hit");
        }
        player.setHealth(20.0F);
        silentSync.invoke(null, player, 15.0F, 14.95F); // bullet before the infection tick
        require(hitField.getInt(player) == 10 && player.getHealth() == 14.95F,
                "Real damage before infection must retain feedback");
        hitField.setInt(player, 6);
        silentSync.invoke(null, player, 14.95F, 14.90F);
        vanillaSync.invoke(player, 14.90F);
        require(hitField.getInt(player) == 6, "Infection must neither reset nor extend an existing combat hit");
        hitField.setInt(player, 0);
        vanillaSync.invoke(player, 10.0F); // bullet after infection, before next vanilla sync
        require(hitField.getInt(player) == 10, "Real damage after infection must retain feedback");
        hitField.setInt(player, 0);
        silentSync.invoke(null, player, 12.0F, 11.95F); // medical treatment plus infection
        vanillaSync.invoke(player, 11.95F);
        require(hitField.getInt(player) == 0 && player.getHealth() == 11.95F,
                "Concurrent gradual treatment must not synthesize hits");

        // Verify the producer is ordered before ServerPlayer's automatic health packet.
        require(server.methods.stream().anyMatch(m -> {
            boolean playerTick = false;
            for (var instruction : m.instructions) {
                if (instruction instanceof MethodInsnNode call && call.owner.equals("net/minecraft/world/entity/player/Player")
                        && call.desc.equals("()V") && call.getOpcode() == Opcodes.INVOKESPECIAL) playerTick = true;
                if (instruction instanceof TypeInsnNode type && type.desc.endsWith("/ClientboundSetHealthPacket")) return playerTick;
            }
            return false;
        }), "Player tick must precede automatic vanilla health sync");
        System.out.println("Infection health sync: reproduced vanilla hurtTo regression; 200 silent ticks, concurrent combat/treatment and packet ordering passed without starting Minecraft.");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
