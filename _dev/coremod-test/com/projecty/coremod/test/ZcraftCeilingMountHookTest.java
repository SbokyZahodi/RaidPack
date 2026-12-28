package com.projecty.coremod.test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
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

/** Checks the ZCraft ceiling-mount coremod hook without starting Minecraft. */
public final class ZcraftCeilingMountHookTest {
    private static final String BRIDGE = "com/raidpack/compat/zcraft/ZcraftCeilingMount";
    private static final String SHAPE = "Lnet/minecraft/world/phys/shapes/VoxelShape;";
    private static final String STATE = "Lnet/minecraft/world/level/block/state/BlockState;";
    private static final String GETTER = "Lnet/minecraft/world/level/BlockGetter;";
    private static final String POS = "Lnet/minecraft/core/BlockPos;";
    private static final String CTX = "Lnet/minecraft/world/phys/shapes/CollisionContext;";
    private static final String ADJUST_DESC = "(" + SHAPE + STATE + GETTER + POS + ")" + SHAPE;
    private static final List<String> TARGET_METHODS = List.of("m_5940_", "m_5939_", "m_5909_", "m_6079_", "m_7947_");

    private static final Object BASE_SHAPE = new Object();
    private static final Object EMPTY_SHAPE = new Object();
    private static final Object LIFTED_SHAPE = new Object();
    private static final Object CEILING_STATE = new Object();

    public static Object adjustShape(Object shape, Object state, Object level, Object pos) {
        if (shape == EMPTY_SHAPE) {
            return EMPTY_SHAPE;
        }
        return state == CEILING_STATE ? LIFTED_SHAPE : shape;
    }

    public static Object m_83040_() {
        return EMPTY_SHAPE;
    }

    public static void main(String[] args) throws Exception {
        var engine = new NashornScriptEngineFactory().getScriptEngine();
        engine.eval(Files.readString(Path.of(args[1])));
        Invocable script = (Invocable) engine;

        ClassNode installed = new ClassNode();
        try (var jar = new ZipFile(args[0])) {
            new ClassReader(jar.getInputStream(jar.getEntry(
                    "com/zcraft/decorations/block/ModelBasedFacingBlock.class")).readAllBytes()).accept(installed, 0);
        }

        script.invokeFunction("zcraftCeilingMountHooks", installed);
        int firstPassCalls = countAdjustCalls(installed);
        require(firstPassCalls == 6, "Expected 6 adjustShape calls across 5 shape methods (m_5939_ has 2 returns), got " + firstPassCalls);

        script.invokeFunction("zcraftCeilingMountHooks", installed);
        require(countAdjustCalls(installed) == firstPassCalls, "zcraftCeilingMountHooks must be idempotent");

        ClassNode bridge = new ClassNode();
        new ClassReader(Files.readAllBytes(Path.of(args[2]).resolve(BRIDGE + ".class"))).accept(bridge, 0);
        require(bridge.methods.stream().anyMatch(m -> m.name.equals("adjustShape")
                && m.desc.equals(ADJUST_DESC)
                && (m.access & Opcodes.ACC_STATIC) != 0),
                "Compiled ZcraftCeilingMount.adjustShape signature must match coremod descriptor");

        ClassNode fixture = new ClassNode();
        fixture.version = Opcodes.V17;
        fixture.access = Opcodes.ACC_PUBLIC;
        fixture.name = "com/zcraft/decorations/block/ModelBasedFacingBlock";
        fixture.superName = "java/lang/Object";
        fixture.fields.add(new org.objectweb.asm.tree.FieldNode(Opcodes.ACC_PUBLIC, "noCollision", "Z", null, null));

        MethodNode ctor = new MethodNode(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        ctor.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
        ctor.instructions.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false));
        ctor.instructions.add(new InsnNode(Opcodes.RETURN));
        fixture.methods.add(ctor);

        MethodNode stubShape = new MethodNode(Opcodes.ACC_PRIVATE, "getShapeForState", "(" + STATE + ")" + SHAPE, null, null);
        stubShape.instructions.add(new MethodInsnNode(Opcodes.INVOKESTATIC,
                "com/projecty/coremod/test/ZcraftCeilingMountHookTest", "baseShape", "()Ljava/lang/Object;", false));
        stubShape.instructions.add(new InsnNode(Opcodes.ARETURN));
        fixture.methods.add(stubShape);

        int patchedCount = 0;
        for (MethodNode method : installed.methods) {
            if (!TARGET_METHODS.contains(method.name)) {
                continue;
            }
            new Analyzer<>(new BasicVerifier()).analyze(installed.name, method);
            fixture.methods.add(method);
            patchedCount++;
        }
        require(patchedCount == TARGET_METHODS.size(), "All 5 ModelBasedFacingBlock shape methods must be present and verified");

        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        fixture.accept(new ClassRemapper(writer, new SimpleRemapper(Map.of(
                "com/zcraft/decorations/block/ModelBasedFacingBlock", "com/projecty/coremod/test/ZcraftCeilingProbe",
                "net/minecraft/world/phys/shapes/VoxelShape", "java/lang/Object",
                "net/minecraft/world/phys/shapes/Shapes", "com/projecty/coremod/test/ZcraftCeilingMountHookTest",
                "net/minecraft/world/level/block/state/BlockState", "java/lang/Object",
                "net/minecraft/world/level/BlockGetter", "java/lang/Object",
                "net/minecraft/core/BlockPos", "java/lang/Object",
                "net/minecraft/world/phys/shapes/CollisionContext", "java/lang/Object",
                BRIDGE, "com/projecty/coremod/test/ZcraftCeilingMountHookTest"))));

        Class<?> probe = new ClassLoader() {
            Class<?> define(byte[] bytes) { return defineClass(null, bytes, 0, bytes.length); }
        }.define(writer.toByteArray());
        Object instance = probe.getConstructor().newInstance();

        var m5940 = probe.getMethod("m_5940_", Object.class, Object.class, Object.class, Object.class);
        var m5939 = probe.getMethod("m_5939_", Object.class, Object.class, Object.class, Object.class);
        var m5909 = probe.getMethod("m_5909_", Object.class, Object.class, Object.class, Object.class);
        var m6079 = probe.getMethod("m_6079_", Object.class, Object.class, Object.class);
        var m7947 = probe.getMethod("m_7947_", Object.class, Object.class, Object.class);

        Object regularState = new Object();
        require(m5940.invoke(instance, CEILING_STATE, null, null, null) == LIFTED_SHAPE, "m_5940_ must adjust ceiling fixture shape");
        require(m5940.invoke(instance, regularState, null, null, null) == BASE_SHAPE, "m_5940_ must preserve non-ceiling shape");
        require(m5939.invoke(instance, CEILING_STATE, null, null, null) == LIFTED_SHAPE, "m_5939_ must adjust collision shape");
        require(m5909.invoke(instance, CEILING_STATE, null, null, null) == LIFTED_SHAPE, "m_5909_ must adjust visual shape");
        require(m6079.invoke(instance, CEILING_STATE, null, null) == LIFTED_SHAPE, "m_6079_ must adjust occlusion shape");
        require(m7947.invoke(instance, CEILING_STATE, null, null) == LIFTED_SHAPE, "m_7947_ must adjust support shape");

        probe.getField("noCollision").setBoolean(instance, true);
        require(m5939.invoke(instance, CEILING_STATE, null, null, null) == EMPTY_SHAPE, "noCollision must keep empty shape");

        System.out.println("ZCraft ceiling mount coremod test passed: 5 shape hooks, verifier, idempotence and runtime probes verified (no game started).");
    }

    public static Object baseShape() {
        return BASE_SHAPE;
    }

    private static int countAdjustCalls(ClassNode node) {
        int calls = 0;
        for (MethodNode method : node.methods) {
            if (!TARGET_METHODS.contains(method.name)) {
                continue;
            }
            for (var insn = method.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                if (insn instanceof MethodInsnNode call
                        && call.owner.equals(BRIDGE)
                        && call.name.equals("adjustShape")
                        && call.desc.equals(ADJUST_DESC)) {
                    calls++;
                }
            }
        }
        return calls;
    }

    private static void require(boolean ok, String message) {
        if (!ok) {
            throw new AssertionError(message);
        }
    }
}
