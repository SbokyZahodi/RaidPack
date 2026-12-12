package com.projecty.coremod.test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipFile;
import javax.script.Invocable;
import org.openjdk.nashorn.api.scripting.NashornScriptEngineFactory;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;

/** Checks the ZCraft light emission coremod hook and light table without starting Minecraft. */
public final class ZcraftLightEmissionTest {
    private static final String BRIDGE = "com/raidpack/compat/zcraft/ZcraftLight";
    private static final String LIGHT_DESC =
            "(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)I";
    private static final Object LIT_STATE = new Object();

    public static int lightEmission(Object state, Object level, Object pos) {
        return state == LIT_STATE ? 15 : 0;
    }

    public static void main(String[] args) throws Exception {
        var engine = new NashornScriptEngineFactory().getScriptEngine();
        engine.eval(Files.readString(Path.of(args[1])));
        Invocable script = (Invocable) engine;

        ClassNode installed = new ClassNode();
        Set<String> registeredBlocks = new HashSet<>();
        try (var jar = new ZipFile(args[0])) {
            new ClassReader(jar.getInputStream(jar.getEntry(
                    "com/zcraft/decorations/block/ModelBasedFacingBlock.class")).readAllBytes()).accept(installed, 0);
            try (var stream = jar.getInputStream(jar.getEntry("block_list.txt"))) {
                for (String line : new String(stream.readAllBytes()).split("\\R")) {
                    String trimmed = line.replace("\uFEFF", "").trim();
                    if (!trimmed.isEmpty()) {
                        registeredBlocks.add(trimmed);
                    }
                }
            }
        }

        require(installed.methods.stream().noneMatch(m -> m.name.equals("getLightEmission") && m.desc.equals(LIGHT_DESC)),
                "Upstream ZCraft block must not already define getLightEmission");
        int originalMethods = installed.methods.size();
        script.invokeFunction("zcraftLightHooks", installed);
        require(installed.methods.size() == originalMethods + 1, "getLightEmission hook must be installed");
        script.invokeFunction("zcraftLightHooks", installed);
        require(installed.methods.size() == originalMethods + 1, "getLightEmission hook must be idempotent");

        ClassNode bridge = new ClassNode();
        new ClassReader(Files.readAllBytes(Path.of(args[2]).resolve(BRIDGE + ".class"))).accept(bridge, 0);

        ClassNode fixture = new ClassNode();
        fixture.version = Opcodes.V17;
        fixture.access = Opcodes.ACC_PUBLIC;
        fixture.name = "com/projecty/coremod/test/ZcraftLightProbe";
        fixture.superName = "java/lang/Object";
        fixture.methods.add(bridge.methods.stream()
                .filter(m -> m.name.equals("lightLevelForBlockId")).findFirst().orElseThrow());

        MethodNode hook = installed.methods.get(originalMethods);
        new Analyzer<>(new BasicVerifier()).analyze(installed.name, hook);
        for (var insn : hook.instructions) {
            if (insn instanceof MethodInsnNode call) {
                require(call.owner.equals(BRIDGE) && bridge.methods.stream().anyMatch(
                                m -> m.name.equals(call.name) && m.desc.equals(call.desc)
                                        && (m.access & Opcodes.ACC_STATIC) != 0),
                        "Injected light callback must match compiled Project Y bytecode");
            }
        }
        fixture.methods.add(hook);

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
                BRIDGE, "com/projecty/coremod/test/ZcraftLightEmissionTest"))));

        Class<?> probe = new ClassLoader() {
            Class<?> define(byte[] bytes) { return defineClass(null, bytes, 0, bytes.length); }
        }.define(writer.toByteArray());
        Object instance = probe.getConstructor().newInstance();
        var getLightEmission = probe.getMethod("getLightEmission", Object.class, Object.class, Object.class);
        require((int) getLightEmission.invoke(instance, LIT_STATE, null, null) == 15, "Lit block must emit light");
        require((int) getLightEmission.invoke(instance, new Object(), null, null) == 0, "Unlit block must emit 0");

        var lightLevel = probe.getMethod("lightLevelForBlockId", String.class);
        String[] soldLights = {
                "sfz_taidengai", "sfz_taidenggao",
                "deng_1", "tan_zhao_deng_1", "deng_3"
        };
        for (String shortId : soldLights) {
            require(registeredBlocks.contains(shortId), "Sold light must be registered in ZCraft: " + shortId);
            int level = (int) lightLevel.invoke(null, "zcraft_decorations:" + shortId);
            require(level >= 10 && level <= 15, "Sold light must emit light (10..15): " + shortId + " -> " + level);
        }
        for (String unlit : new String[]{
                "zcraft_decorations:sfz_zhaomingsheshi",
                "zcraft_decorations:sfz_buliangdejingdeng",
                "zcraft_decorations:sfz_buliangdeyingguangbang",
                "zcraft_decorations:brokenlight",
                "zcraft_decorations:sfz_dengzi",
                "minecraft:stone"
        }) {
            require((int) lightLevel.invoke(null, unlit) == 0, "Non-light block must emit 0: " + unlit);
        }
        System.out.println("ZCraft light emission coremod test passed: hook, verifier, idempotence and light levels verified (no game started).");
    }

    private static void require(boolean value, String message) {
        if (!value) {
            throw new AssertionError(message);
        }
    }
}
