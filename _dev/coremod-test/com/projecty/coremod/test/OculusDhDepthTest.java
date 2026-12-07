package com.projecty.coremod.test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.zip.ZipFile;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;
import org.openjdk.nashorn.api.scripting.NashornScriptEngineFactory;

/** Checks depth ownership in the installed Oculus bytecode without loading the renderer. */
public final class OculusDhDepthTest {
    private static final String FRAMEBUFFER = "net/irisshaders/iris/gl/framebuffer/GlFramebuffer";
    private static final String TARGETS = "net/irisshaders/iris/targets/RenderTargets";
    private static final String USES_DH_DEPTH = "projecty$usesDhDepth";
    private static final String MAIN_DEPTH_CHECK = "projecty$hasMainDepthAttachment";

    public static void main(String[] args) throws Exception {
        var engine = new NashornScriptEngineFactory().getScriptEngine();
        engine.eval(Files.readString(Path.of(args[1])));
        try (var zip = new ZipFile(args[0])) {
            for (var entry : new String[][]{
                    {"project_y_oculus_dh_framebuffer", FRAMEBUFFER},
                    {"project_y_oculus_dh_render_targets", TARGETS}
            }) {
                var node = new ClassNode();
                try (var input = zip.getInputStream(zip.getEntry(entry[1] + ".class"))) {
                    new ClassReader(input).accept(node, 0);
                }
                engine.put("targetClass", node);
                String hook = "initializeCoreMod()." + entry[0];
                require(entry[1].replace('/', '.').equals(engine.eval(hook + ".target.name")),
                        "The transformer must target the installed Oculus class");
                String transform = hook + ".transformer(targetClass)";
                engine.eval(transform);
                if (node.name.equals(FRAMEBUFFER)) {
                    verifyFramebuffer(node);
                } else {
                    verifyRenderTargets(node);
                }
                byte[] first = bytes(node);
                engine.eval(transform);
                require(Arrays.equals(first, bytes(node)), "The patch must be idempotent for " + node.name);
            }
        }
        System.out.println("Oculus DH depth: both DH factory paths protected, vanilla refresh retained, bytecode verified.");
    }

    private static void verifyFramebuffer(ClassNode node) throws Exception {
        var guard = method(node, MAIN_DEPTH_CHECK);
        new Analyzer<>(new BasicVerifier()).analyze(node.name, guard);

        // Run the two accessors on an isolated copy with the real Oculus depth fields.
        var fixture = new ClassNode();
        fixture.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, FRAMEBUFFER, null, "java/lang/Object", null);
        fixture.fields.addAll(node.fields.stream()
                .filter(f -> f.name.equals("hasDepthAttachment") || f.name.equals(USES_DH_DEPTH)).toList());
        fixture.methods.add(method(node, "hasDepthAttachment"));
        fixture.methods.add(guard);
        var constructor = fixture.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        constructor.visitVarInsn(Opcodes.ALOAD, 0);
        constructor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        constructor.visitInsn(Opcodes.RETURN);
        constructor.visitMaxs(1, 1);
        constructor.visitEnd();
        byte[] fixtureBytes = bytes(fixture);
        var type = new ClassLoader() {
            Class<?> loadFixture() { return defineClass(null, fixtureBytes, 0, fixtureBytes.length); }
        }.loadFixture();
        var instance = type.getConstructor().newInstance();
        var hasDepth = type.getDeclaredField("hasDepthAttachment");
        hasDepth.setAccessible(true);
        var dhDepth = type.getField(USES_DH_DEPTH);
        var shouldRefresh = type.getMethod(MAIN_DEPTH_CHECK);
        require(!(boolean) shouldRefresh.invoke(instance), "A color-only framebuffer must stay untouched");
        hasDepth.setBoolean(instance, true);
        require((boolean) shouldRefresh.invoke(instance), "A vanilla framebuffer must still receive new depth");
        dhDepth.setBoolean(instance, true);
        require(!(boolean) shouldRefresh.invoke(instance), "A DH framebuffer must keep its own depth");
    }

    private static void verifyRenderTargets(ClassNode node) throws Exception {
        var factory = method(node, "createDHFramebuffer");
        int markedReturns = 0;
        for (var insn : factory.instructions.toArray()) {
            if (insn.getOpcode() != Opcodes.ARETURN) continue;
            require(insn.getPrevious() instanceof FieldInsnNode store && store.getOpcode() == Opcodes.PUTFIELD
                            && store.owner.equals(FRAMEBUFFER) && store.name.equals(USES_DH_DEPTH)
                            && store.desc.equals("Z") && store.getPrevious().getOpcode() == Opcodes.ICONST_1,
                    "Every DH framebuffer, including the empty factory path, must use DH depth");
            markedReturns++;
        }
        require(markedReturns == 2, "Expected two DH framebuffer factory paths");
        new Analyzer<>(new BasicVerifier()).analyze(node.name, factory);

        var resize = method(node, "resizeIfNeeded");
        var guard = Arrays.stream(resize.instructions.toArray())
                .filter(i -> i instanceof MethodInsnNode call && call.owner.equals(FRAMEBUFFER)
                        && call.name.equals(MAIN_DEPTH_CHECK) && call.desc.equals("()Z"))
                .findFirst().orElseThrow();
        require(guard.getNext() instanceof JumpInsnNode skip && skip.getOpcode() == Opcodes.IFEQ
                        && Arrays.stream(resize.instructions.toArray()).anyMatch(i ->
                        i instanceof MethodInsnNode call && call.owner.equals(FRAMEBUFFER)
                                && call.name.equals("addDepthAttachment")
                                && resize.instructions.indexOf(guard) < resize.instructions.indexOf(call)
                                && resize.instructions.indexOf(call) < resize.instructions.indexOf(skip.label)),
                "The ownership check must guard the main-depth write");
        new Analyzer<>(new BasicVerifier()).analyze(node.name, resize);
    }

    private static MethodNode method(ClassNode node, String name) {
        return node.methods.stream().filter(m -> m.name.equals(name)).findFirst().orElseThrow();
    }

    private static byte[] bytes(ClassNode node) {
        var writer = new ClassWriter(0);
        node.accept(writer);
        return writer.toByteArray();
    }

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
