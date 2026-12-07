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
import org.objectweb.asm.tree.analysis.*;

/** Verify attachment ordering and Forge cancellation without loading Minecraft or a renderer. */
public final class WristwatchArmTest {
    private static final String PLAYER = "net/minecraft/client/renderer/entity/player/PlayerRenderer";
    private static final String POSE = "com/mojang/blaze3d/vertex/PoseStack";
    private static final String BUFFERS = "net/minecraft/client/renderer/MultiBufferSource";
    private static final String CLIENT = "net/minecraft/client/player/AbstractClientPlayer";
    private static final String PART = "net/minecraft/client/model/geom/ModelPart";
    private static final String BRIDGE = "com/example/examplemod/client/watch/WristwatchRenderer";
    private static final String LEFT_DESC = "(L" + POSE + ";L" + BUFFERS + ";IL" + CLIENT + ";)V";
    private static final String ARM_DESC = LEFT_DESC.substring(0, LEFT_DESC.length() - 2)
            + "L" + PART + ";L" + PART + ";)V";
    private static final String HOOK_DESC = "(L" + PLAYER + ";" + LEFT_DESC.substring(1);

    public static void main(String[] args) throws Exception {
        verifyBodyHook(args);
        var node = new ClassNode();
        try (var jar = new ZipFile(args[0])) {
            new ClassReader(jar.getInputStream(jar.getEntry(PLAYER + ".class"))).accept(node, 0);
        }
        var engine = new NashornScriptEngineFactory().getScriptEngine();
        engine.eval(Files.readString(Path.of(args[1])));
        var script = (Invocable) engine;
        MethodNode left = node.methods.stream().filter(m -> m.name.equals("m_117813_") && m.desc.equals(LEFT_DESC))
                .findFirst().orElseThrow();
        script.invokeFunction("attachWatchAfterArm", left);
        int armCalls = 0, hooks = 0;
        for (var insn : left.instructions) {
            if (insn instanceof MethodInsnNode call && call.owner.equals(BRIDGE)) {
                require(call.name.equals("renderSkinArm") && call.desc.equals(HOOK_DESC), "Exact client hook signature");
                hooks++;
            }
            if (!(insn instanceof MethodInsnNode call) || !call.owner.equals(PLAYER) || !call.desc.equals(ARM_DESC)) continue;
            armCalls++;
            AbstractInsnNode next = insn.getNext();
            for (int local = 0; local < 5; local++) {
                require(next instanceof VarInsnNode load && load.var == local
                        && load.getOpcode() == (local == 3 ? Opcodes.ILOAD : Opcodes.ALOAD),
                        "Watch must receive the rendered arm's original matrix/owner immediately after skin rendering");
                next = next.getNext();
            }
            require(next instanceof MethodInsnNode hook && hook.owner.equals(BRIDGE), "Attach after final skin pose");
        }
        require(armCalls == 1 && hooks == 1, "Exactly one watch per rendered left arm");
        new Analyzer<>(new BasicVerifier()).analyze(node.name, left);
        int size = left.instructions.size();
        script.invokeFunction("attachWatchAfterArm", left);
        require(size == left.instructions.size(), "Hook must be idempotent");

        ClassNode fixture = fixture();
        MethodNode entry = fixture.methods.stream().filter(m -> m.name.equals("m_117813_")).findFirst().orElseThrow();
        script.invokeFunction("attachWatchAfterArm", entry);
        new Analyzer<>(new BasicVerifier()).analyze(fixture.name, entry);
        String fixtureName = "com/projecty/coremod/test/WatchArmFixture";
        var remapper = new SimpleRemapper(Map.of(PLAYER, fixtureName, BRIDGE, fixtureName,
                POSE, "java/lang/Object", BUFFERS, "java/lang/Object", CLIENT, "java/lang/Object", PART, "java/lang/Object"));
        var writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        fixture.accept(new ClassRemapper(writer, remapper));
        Class<?> type = new Loader().define(writer.toByteArray());
        Object renderer = type.getConstructor().newInstance();
        var render = type.getMethod("m_117813_", Object.class, Object.class, int.class, Object.class);
        render.invoke(renderer, null, null, -1, null);
        require(type.getField("armCalls").getInt(null) == 0 && type.getField("watchCalls").getInt(null) == 0,
                "Forge-cancelled/replaced arm must not render a skin watch");
        for (int i = 0; i < 50; i++) render.invoke(renderer, null, null, i, null);
        require(type.getField("armCalls").getInt(null) == 50 && type.getField("watchCalls").getInt(null) == 50,
                "Each skin render must get exactly one attachment");
        render.invoke(renderer, null, null, -1, null);
        require(type.getField("watchCalls").getInt(null) == 50, "Cancellation must not draw a duplicate armor watch");
        System.out.println("Wristwatch arm hook: Minecraft bytecode, post-pose ordering, verifier, idempotence and cancelled-arm isolation passed; no game started.");
    }

    private static void verifyBodyHook(String[] args) throws Exception {
        var renderer = new ClassNode();
        String name = "net/minecraft/client/renderer/entity/LivingEntityRenderer";
        try (var jar = new ZipFile(args[0])) {
            new ClassReader(jar.getInputStream(jar.getEntry(name + ".class"))).accept(renderer, 0);
        }
        var engine = new NashornScriptEngineFactory().getScriptEngine();
        engine.eval(Files.readString(Path.of(args[2])));
        var script = (Invocable) engine;
        script.invokeFunction("restoreWatchBodyArm", renderer, "m_7392_", "m_5933_");
        var render = renderer.methods.stream().filter(m -> m.name.equals("m_7392_")
                && m.desc.startsWith("(Lnet/minecraft/world/entity/LivingEntity;")).findFirst().orElseThrow();
        int setup = -1;
        int hook = -1;
        int draw = -1;
        for (var insn : render.instructions) {
            if (!(insn instanceof MethodInsnNode call)) continue;
            if (call.name.equals("m_6973_")) setup = render.instructions.indexOf(call);
            if (call.name.equals("applyWatchBodyPose")) {
                require(hook < 0, "Exactly one body pose hook");
                hook = render.instructions.indexOf(call);
                require(call.getNext() instanceof MethodInsnNode next && next.name.equals("m_5933_"),
                        "Restore the right arm after the FPM setup injection and before visibility checks");
            }
            if (call.name.equals("m_7695_")) draw = render.instructions.indexOf(call);
        }
        require(setup >= 0 && setup < hook && hook < draw, "Body pose hook must precede skin rendering");
        new Analyzer<>(new BasicVerifier()).analyze(renderer.name, render);
        int size = render.instructions.size();
        script.invokeFunction("restoreWatchBodyArm", renderer, "m_7392_", "m_5933_");
        require(size == render.instructions.size(), "Body pose hook must be idempotent");
    }

    private static ClassNode fixture() {
        ClassNode node = new ClassNode();
        node.version = Opcodes.V17;
        node.access = Opcodes.ACC_PUBLIC;
        node.name = PLAYER;
        node.superName = "java/lang/Object";
        node.fields.add(new FieldNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "armCalls", "I", null, null));
        node.fields.add(new FieldNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "watchCalls", "I", null, null));
        var constructor = new MethodNode(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        constructor.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
        constructor.instructions.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false));
        constructor.instructions.add(new InsnNode(Opcodes.RETURN));
        node.methods.add(constructor);
        node.methods.add(counter("m_117775_", ARM_DESC, false, "armCalls"));
        node.methods.add(counter("renderSkinArm", HOOK_DESC, true, "watchCalls"));
        var left = new MethodNode(Opcodes.ACC_PUBLIC, "m_117813_", LEFT_DESC, null, null);
        LabelNode cancelled = new LabelNode();
        left.instructions.add(new VarInsnNode(Opcodes.ILOAD, 3));
        left.instructions.add(new JumpInsnNode(Opcodes.IFLT, cancelled));
        for (int local = 0; local < 5; local++) left.instructions.add(new VarInsnNode(local == 3 ? Opcodes.ILOAD : Opcodes.ALOAD, local));
        left.instructions.add(new InsnNode(Opcodes.ACONST_NULL));
        left.instructions.add(new InsnNode(Opcodes.ACONST_NULL));
        left.instructions.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, PLAYER, "m_117775_", ARM_DESC, false));
        left.instructions.add(cancelled);
        left.instructions.add(new InsnNode(Opcodes.RETURN));
        left.maxStack = left.maxLocals = 7;
        node.methods.add(left);
        return node;
    }

    private static MethodNode counter(String name, String descriptor, boolean isStatic, String field) {
        var method = new MethodNode(Opcodes.ACC_PUBLIC | (isStatic ? Opcodes.ACC_STATIC : 0), name, descriptor, null, null);
        method.instructions.add(new FieldInsnNode(Opcodes.GETSTATIC, PLAYER, field, "I"));
        method.instructions.add(new InsnNode(Opcodes.ICONST_1));
        method.instructions.add(new InsnNode(Opcodes.IADD));
        method.instructions.add(new FieldInsnNode(Opcodes.PUTSTATIC, PLAYER, field, "I"));
        method.instructions.add(new InsnNode(Opcodes.RETURN));
        return method;
    }

    private static final class Loader extends ClassLoader {
        Class<?> define(byte[] bytes) { return defineClass(null, bytes, 0, bytes.length); }
    }
    private static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
