package com.projecty.coremod.test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.zip.ZipFile;
import javax.script.Invocable;
import org.openjdk.nashorn.api.scripting.NashornScriptEngineFactory;
import org.objectweb.asm.*;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;

/** Checks the optional ZCraft Forge hooks against installed bytecode without loading Minecraft. */
public final class ZcraftSofaSleepTest {
    private static final String BRIDGE = "com/example/examplemod/compat/zcraft/SofaSleep";
    private static final String CAMERA_SETUP_DESC =
            "(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/world/entity/Entity;ZZF)V";
    private static final Object SOFA = new Object();

    public static boolean isSofa(Object state) { return state == SOFA; }
    public static Object sleepDirection(Object state) { return state; }

    public static void main(String[] args) throws Exception {
        var engine = new NashornScriptEngineFactory().getScriptEngine();
        engine.eval(Files.readString(Path.of(args[1])));
        Invocable script = (Invocable) engine;
        ClassNode installed = new ClassNode();
        try (var jar = new ZipFile(args[0])) {
            new ClassReader(jar.getInputStream(jar.getEntry(
                    "com/zcraft/decorations/block/ModelBasedFacingBlock.class")).readAllBytes()).accept(installed, 0);
        }
        require(installed.methods.stream().noneMatch(m -> m.name.equals("isBed") || m.name.equals("setBedOccupied")),
                "Review upstream bed hooks before applying the integration");
        int originalMethods = installed.methods.size();
        script.invokeFunction("sofaBedHooks", installed);
        require(installed.methods.size() == originalMethods + 3, "All three Forge hooks must be installed");
        script.invokeFunction("sofaBedHooks", installed);
        require(installed.methods.size() == originalMethods + 3, "Hooks must be idempotent");

        // Use real SRG Minecraft bytecode: the model's facing must not check the wall behind the sofa.
        try (var minecraft = new ZipFile(args[3])) {
            for (String owner : new String[]{"net/minecraft/server/level/ServerPlayer", "net/minecraft/world/entity/LivingEntity"}) {
                ClassNode node = new ClassNode();
                new ClassReader(minecraft.getInputStream(minecraft.getEntry(owner + ".class")).readAllBytes()).accept(node, 0);
                script.invokeFunction("sofaSleepDirections", node);
                int calls = directionCalls(node);
                require(calls == 1, "Exactly the vanilla sleep/wake facing read must be patched: " + owner);
                for (var method : node.methods) {
                    if (java.util.stream.StreamSupport.stream(method.instructions.spliterator(), false)
                            .anyMatch(i -> i instanceof MethodInsnNode call && call.owner.equals(BRIDGE)))
                        new Analyzer<>(new BasicVerifier()).analyze(node.name, method);
                }
                script.invokeFunction("sofaSleepDirections", node);
                require(directionCalls(node) == calls, "Vanilla direction patch must be idempotent");
            }

            ClassNode camera = new ClassNode();
            var cameraEntry = minecraft.getEntry("net/minecraft/client/Camera.class");
            require(cameraEntry != null, "Minecraft camera bytecode must be available");
            new ClassReader(minecraft.getInputStream(cameraEntry).readAllBytes()).accept(camera, 0);
            require(cameraLiftCalls(camera) == 0, "Camera must start without the sofa clearance");
            script.invokeFunction("sofaCameraLift", camera);
            require(cameraLiftCalls(camera) == 1, "Camera setup must receive exactly one sofa clearance call");
            require(followedByCameraMove(camera), "Sofa clearance must be applied through Camera.move");
            MethodNode cameraSetup = camera.methods.stream()
                    .filter(m -> m.desc.equals(CAMERA_SETUP_DESC)).findFirst().orElseThrow();
            new Analyzer<>(new BasicVerifier()).analyze(camera.name, cameraSetup);
            script.invokeFunction("sofaCameraLift", camera);
            require(cameraLiftCalls(camera) == 1, "Camera clearance must be idempotent");
            require(followedByCameraMove(camera), "Camera clearance must stay adjacent to its move");
        }

        ClassNode bridge = new ClassNode();
        new ClassReader(Files.readAllBytes(Path.of(args[2]).resolve(BRIDGE + ".class"))).accept(bridge, 0);
        require(bridge.methods.stream().anyMatch(m -> m.name.equals("cameraLift")
                        && m.desc.equals("(Lnet/minecraft/world/entity/Entity;Z)D")
                        && (m.access & Opcodes.ACC_STATIC) != 0),
                "Compiled camera clearance callback must exist");
        ClassNode fixture = new ClassNode();
        fixture.version = Opcodes.V17;
        fixture.access = Opcodes.ACC_PUBLIC;
        fixture.name = "com/projecty/coremod/test/SofaBedProbe";
        fixture.superName = "java/lang/Object";
        fixture.methods.add(bridge.methods.stream().filter(m -> m.name.equals("sofaAxis")).findFirst().orElseThrow());
        for (MethodNode hook : installed.methods.subList(originalMethods, installed.methods.size())) {
            new Analyzer<>(new BasicVerifier()).analyze(installed.name, hook);
            for (var instruction : hook.instructions) {
                if (instruction instanceof MethodInsnNode call) {
                    require(call.owner.equals(BRIDGE) && bridge.methods.stream().anyMatch(
                                    m -> m.name.equals(call.name) && m.desc.equals(call.desc)
                                            && (m.access & Opcodes.ACC_STATIC) != 0),
                            "Injected callback must match compiled Project Y bytecode");
                }
            }
            fixture.methods.add(hook);
        }
        MethodNode ctor = new MethodNode(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        ctor.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
        ctor.instructions.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false));
        ctor.instructions.add(new InsnNode(Opcodes.RETURN));
        fixture.methods.add(ctor);
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        fixture.accept(new ClassRemapper(writer, new SimpleRemapper(Map.of(
                "net/minecraft/world/level/block/state/BlockState", "java/lang/Object",
                "net/minecraft/world/level/BlockGetter", "java/lang/Object",
                "net/minecraft/core/BlockPos", "java/lang/Object",
                "net/minecraft/world/entity/Entity", "java/lang/Object",
                "net/minecraft/world/level/Level", "java/lang/Object",
                "net/minecraft/world/entity/LivingEntity", "java/lang/Object",
                "net/minecraft/world/level/LevelReader", "java/lang/Object",
                "net/minecraft/core/Direction", "java/lang/Object",
                BRIDGE, "com/projecty/coremod/test/ZcraftSofaSleepTest"))));
        Class<?> probe = new ClassLoader() {
            Class<?> define(byte[] bytes) { return defineClass(null, bytes, 0, bytes.length); }
        }.define(writer.toByteArray());
        Object instance = probe.getConstructor().newInstance();
        var isBed = probe.getMethod("isBed", Object.class, Object.class, Object.class, Object.class);
        require((boolean) isBed.invoke(instance, SOFA, null, null, null), "Sofa must be recognized as a bed");
        require(!(boolean) isBed.invoke(instance, new Object(), null, null, null), "Other furniture must remain unchanged");
        var occupy = probe.getMethod("setBedOccupied", Object.class, Object.class, Object.class, Object.class, boolean.class);
        occupy.invoke(instance, SOFA, null, null, null, true);
        occupy.invoke(instance, SOFA, null, null, null, false);
        var direction = probe.getMethod("getBedDirection", Object.class, Object.class, Object.class);
        require(direction.invoke(instance, SOFA, null, null) == SOFA, "Bed rendering must use the sleep direction callback");
        var axis = probe.getMethod("sofaAxis", String.class);
        require((int) axis.invoke(null, "zcraft_decorations:sha_fa_1") == 1, "Actual base sofa must sleep across its facing");
        require((int) axis.invoke(null, "zcraft_decorations:sfz_changshafa") == 0, "Original sofa must retain its axis");
        for (String other : new String[]{"zcraft_decorations:sha_fa_2", "zcraft_decorations:sha_fan_1", "other:sha_fa_1", "minecraft:red_bed"})
            require((int) axis.invoke(null, other) == -1, "Chairs and other namespaces must not become sofas: " + other);
        System.out.println("ZCraft sofa hooks passed: both sofa IDs and model axes, real Minecraft sleep/wake bytecode, camera clearance, verifier, callback linkage, idempotence, bed dispatch and occupancy without block-state mutation; no game started.");
    }

    private static int directionCalls(ClassNode node) {
        int count = 0;
        for (var method : node.methods) for (var instruction : method.instructions)
            if (instruction instanceof MethodInsnNode call && call.owner.equals(BRIDGE) && call.name.equals("sleepDirection")) count++;
        return count;
    }

    private static int cameraLiftCalls(ClassNode node) {
        int count = 0;
        for (var method : node.methods) for (var instruction : method.instructions)
            if (instruction instanceof MethodInsnNode call && call.owner.equals(BRIDGE) && call.name.equals("cameraLift")) count++;
        return count;
    }

    private static boolean followedByCameraMove(ClassNode node) {
        for (var method : node.methods) for (var instruction : method.instructions) {
            if (!(instruction instanceof MethodInsnNode call) || !call.owner.equals(BRIDGE)
                    || !call.name.equals("cameraLift")) continue;
            AbstractInsnNode next = nextReal(instruction.getNext());
            if (next != null && next.getOpcode() == Opcodes.DCONST_0) next = nextReal(next.getNext());
            return next instanceof MethodInsnNode move && move.getOpcode() == Opcodes.INVOKEVIRTUAL
                    && move.owner.equals("net/minecraft/client/Camera")
                    && move.name.equals("m_90568_") && move.desc.equals("(DDD)V");
        }
        return false;
    }

    private static AbstractInsnNode nextReal(AbstractInsnNode insn) {
        while (insn != null && insn.getOpcode() == -1) insn = insn.getNext();
        return insn;
    }

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
