package com.projecty.coremod.test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipFile;
import javax.script.Invocable;
import org.openjdk.nashorn.api.scripting.NashornScriptEngineFactory;
import org.objectweb.asm.*;
import org.objectweb.asm.commons.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;

public final class TaczPartPacketsHookTest {
    private static final String ROOT = Type.getInternalName(TaczPartPacketsHookTest.class);
    private static final String PART = "com/tacz/guns/client/model/bedrock/BedrockPart";
    private static final String BRIDGE = "com/example/examplemod/compat/tacz/TaczPartMesh";
    public static final class Pose {}
    public interface Consumer {}
    public interface Cube { void compile(Pose pose, Consumer consumer, int light, int overlay, float r, float g, float b, float a); }
    public static final class Hook {
        static boolean accept;
        static int calls;
        public static boolean render(Object part, Pose pose, Consumer consumer, int light, int overlay, float r, float g, float b, float a) {
            calls++;
            require(light == 147 && overlay == 258 && r == .1f && g == .2f && b == .3f && a == .4f, "hook parameters/order");
            return accept;
        }
    }
    private static final class Loader extends ClassLoader { Class<?> define(byte[] b) { return defineClass(null, b, 0, b.length); } }

    public static void main(String[] args) throws Exception {
        var engine = new NashornScriptEngineFactory().getScriptEngine();
        engine.eval(Files.readString(Path.of(args[1])));
        byte[] bytes;
        try (var jar = new ZipFile(args[0])) { bytes = jar.getInputStream(jar.getEntry(PART + ".class")).readAllBytes(); }
        ClassNode n = read(bytes);
        ((Invocable) engine).invokeFunction("optimizePart", n);
        MethodNode compile = compile(n);
        require(hooks(compile) == 1, "single packet hook");
        for (MethodNode method : n.methods) if (method.instructions.size() > 0) new Analyzer<>(new BasicVerifier()).analyze(n.name, method);
        int size = compile.instructions.size();
        ((Invocable) engine).invokeFunction("optimizePart", n);
        require(hooks(compile) == 1 && compile.instructions.size() == size, "idempotence");
        ClassNode helper = read(Files.readAllBytes(Path.of(args[2]).resolve(BRIDGE + ".class")));
        MethodInsnNode call = null;
        for (AbstractInsnNode insn : compile.instructions) if (insn instanceof MethodInsnNode c && c.owner.equals(BRIDGE)) call = c;
        String descriptor = call.desc;
        require(helper.methods.stream().anyMatch(m -> m.name.equals("render") && m.desc.equals(descriptor) && (m.access & Opcodes.ACC_STATIC) != 0), "compiled production bridge linkage");
        fixture(n);
        ClassNode unsupported = read(bytes);
        for (AbstractInsnNode insn : compile(unsupported).instructions) if (insn instanceof MethodInsnNode c && c.name.equals("compile")) c.name = "unknownCompiler";
        int originalSize = compile(unsupported).instructions.size();
        ((Invocable) engine).invokeFunction("optimizePart", unsupported);
        require(hooks(compile(unsupported)) == 0 && compile(unsupported).instructions.size() == originalSize, "unknown compiler untouched");
        System.out.println("TaCZ part packets: installed bytecode, preserved frames, exact bridge linkage, accepted/fallback execution and idempotence passed; no game/GL.");
    }

    private static void fixture(ClassNode source) throws Exception {
        ClassNode n = new ClassNode(); n.version = Opcodes.V17; n.access = Opcodes.ACC_PUBLIC;
        n.name = source.name; n.superName = "java/lang/Object";
        n.fields.add(new FieldNode(Opcodes.ACC_PUBLIC, "cubes", "Lit/unimi/dsi/fastutil/objects/ObjectList;", null, null));
        MethodNode compile = compile(source); compile.access = Opcodes.ACC_PUBLIC;
        for (AbstractInsnNode insn : compile.instructions) if (insn instanceof MethodInsnNode c && c.owner.equals(BRIDGE))
            c.desc = c.desc.replace("L" + PART + ";", "Ljava/lang/Object;");
        n.methods.add(compile);
        MethodNode ctor = new MethodNode(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        ctor.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
        ctor.instructions.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false));
        ctor.instructions.add(new InsnNode(Opcodes.RETURN)); n.methods.add(ctor);
        var names = Map.of(PART, ROOT + "$Part", BRIDGE, ROOT + "$Hook",
                "com/tacz/guns/client/model/bedrock/BedrockCube", ROOT + "$Cube",
                "com/mojang/blaze3d/vertex/PoseStack$Pose", ROOT + "$Pose",
                "com/mojang/blaze3d/vertex/VertexConsumer", ROOT + "$Consumer",
                "it/unimi/dsi/fastutil/objects/ObjectList", "java/util/List",
                "it/unimi/dsi/fastutil/objects/ObjectListIterator", "java/util/Iterator");
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        n.accept(new ClassRemapper(writer, new SimpleRemapper(names)));
        Class<?> fixture = new Loader().define(writer.toByteArray());
        Object part = fixture.getConstructor().newInstance();
        int[] vertices = {0};
        Cube cube = (p, c, l, o, r, g, b, a) -> vertices[0]++;
        fixture.getField("cubes").set(part, List.of(cube, cube));
        var method = fixture.getMethod("compile", Pose.class, Consumer.class, int.class, int.class, float.class, float.class, float.class, float.class);
        for (boolean accept : new boolean[] {false, true, false, true}) {
            Hook.accept = accept; int old = vertices[0], calls = Hook.calls;
            method.invoke(part, new Pose(), new Consumer() {}, 147, 258, .1f, .2f, .3f, .4f);
            require(Hook.calls == calls + 1 && vertices[0] == old + (accept ? 0 : 2), "accepted draw skips exactly the original cube loop; fallback runs it once");
        }
    }
    private static ClassNode read(byte[] bytes) { ClassNode n = new ClassNode(); new ClassReader(bytes).accept(n, 0); return n; }
    private static MethodNode compile(ClassNode n) { return n.methods.stream().filter(m -> m.name.equals("compile")).findFirst().orElseThrow(); }
    private static int hooks(MethodNode n) { int i = 0; for (AbstractInsnNode x : n.instructions) if (x instanceof MethodInsnNode c && c.owner.equals(BRIDGE)) i++; return i; }
    private static void require(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
}
