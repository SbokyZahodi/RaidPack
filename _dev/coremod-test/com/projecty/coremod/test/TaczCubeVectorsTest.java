package com.projecty.coremod.test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.zip.ZipFile;
import javax.script.Invocable;
import org.openjdk.nashorn.api.scripting.NashornScriptEngineFactory;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.objectweb.asm.*;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;

/** Executes the shipped JS on installed TaCZ bytes, without loading Minecraft.
 * Original and patched compilers run against small pose/vertex fixtures. */
public final class TaczCubeVectorsTest {
    private static final String BEDROCK = "com/tacz/guns/client/model/bedrock/";
    private static final String PREFIX = Type.getInternalName(TaczCubeVectorsTest.class) + "$";
    public static final class Pose {
        final Matrix4f position;
        final Matrix3f normal;
        Pose(Matrix4f position, Matrix3f normal) { this.position = position; this.normal = normal; }
        public Matrix4f m_252922_() { return position; }
        public Matrix3f m_252943_() { return normal; }
    }
    public static final class Vertex {
        public final Vector3f pos;
        public final float u, v;
        Vertex(Vector3f pos, float u, float v) { this.pos = pos; this.u = u; this.v = v; }
    }
    public static final class Polygon {
        public final Vector3f normal;
        public final Vertex[] vertices;
        Polygon(Vector3f normal, Vertex[] vertices) { this.normal = normal; this.vertices = vertices; }
    }
    public interface Consumer {
        void m_5954_(float x, float y, float z, float r, float g, float b, float a,
                     float u, float v, int overlay, int light, float nx, float ny, float nz);
    }
    public static final class Capture implements Consumer {
        final List<Integer> bits = new ArrayList<>();
        @Override public void m_5954_(float x, float y, float z, float r, float g, float b, float a,
                                    float u, float v, int overlay, int light, float nx, float ny, float nz) {
            for (float value : new float[] { x, y, z, r, g, b, a, u, v, nx, ny, nz }) bits.add(Float.floatToRawIntBits(value));
            bits.add(overlay); bits.add(light);
        }
    }
    private static final class Loader extends ClassLoader {
        Class<?> define(byte[] bytes) { return defineClass(null, bytes, 0, bytes.length); }
    }

    public static void main(String[] args) throws Exception {
        var engine = new NashornScriptEngineFactory().getScriptEngine();
        engine.eval(Files.readString(Path.of(args[1])));
        require(engine.eval("Object.keys(initializeCoreMod()).length").equals(2), "both classes registered");
        try (var jar = new ZipFile(args[0])) {
            for (String suffix : List.of("BedrockCubeBox", "BedrockCubePerFace")) {
                byte[] bytes = jar.getInputStream(jar.getEntry(BEDROCK + suffix + ".class")).readAllBytes();
                ClassNode original = read(bytes), patched = read(bytes);
                ((Invocable) engine).invokeFunction("optimizeCube", patched);
                require(vectorNews(compile(original)) == 2 && vectorNews(compile(patched)) == 0, "vector allocations removed from compiler");
                // Analyze actual patched methods, including real TaCZ constructors.
                for (MethodNode method : patched.methods) {
                    if (method.instructions.size() > 0) new Analyzer<>(new BasicVerifier()).analyze(patched.name, method);
                }
                int fields = patched.fields.size();
                ((Invocable) engine).invokeFunction("optimizeCube", patched);
                require(patched.fields.size() == fields, "idempotent transform");
                ClassNode unsupported = read(bytes);
                compile(unsupported).instructions.remove(findVectorNew(compile(unsupported)));
                int instructionCount = compile(unsupported).instructions.size(), fieldCount = unsupported.fields.size();
                ((Invocable) engine).invokeFunction("optimizeCube", unsupported);
                require(unsupported.fields.size() == fieldCount && compile(unsupported).instructions.size() == instructionCount, "unsupported shape unchanged");
                compare(original, patched, suffix);
                System.out.println("[tacz-cube-test] " + suffix + ": bytecode verified; vertices bit-identical across 200 poses; no per-vertex/per-face vectors.");
            }
        }
    }

    private static void compare(ClassNode original, ClassNode patched, String suffix) throws Exception {
        Class<?> before = fixture(original, "Original" + suffix), after = fixture(patched, "Patched" + suffix);
        Random random = new Random(38179);
        Polygon[] polygons = new Polygon[6];
        for (int face = 0; face < polygons.length; face++) {
            Vertex[] vertices = new Vertex[4];
            for (int v = 0; v < vertices.length; v++) vertices[v] = new Vertex(new Vector3f(random.nextFloat() * 32 - 16, random.nextFloat() * 32 - 16, random.nextFloat() * 32 - 16), random.nextFloat(), random.nextFloat());
            polygons[face] = new Polygon(new Vector3f(random.nextFloat(), random.nextFloat(), random.nextFloat()).normalize(), vertices);
        }
        Object oldCube = before.getConstructor(Polygon[].class).newInstance((Object) polygons);
        Object newCube = after.getConstructor(Polygon[].class).newInstance((Object) polygons);
        var signature = new Class<?>[] { Pose.class, Consumer.class, int.class, int.class, float.class, float.class, float.class, float.class };
        var oldCompile = before.getMethod("compile", signature);
        var newCompile = after.getMethod("compile", signature);
        for (int poseIndex = 0; poseIndex < 200; poseIndex++) {
            Matrix4f transform = new Matrix4f().translate(random.nextFloat() * 30, random.nextFloat() * 30, random.nextFloat() * 30)
                    .rotateXYZ(random.nextFloat() * 6, random.nextFloat() * 6, random.nextFloat() * 6)
                    .scale(poseIndex % 2 == 0 ? -1.2f : 0.5f, 1.7f, 2.3f);
            Pose pose = new Pose(transform, transform.normal(new Matrix3f()));
            Capture oldCapture = new Capture(), newCapture = new Capture();
            Object[] parameters = { pose, oldCapture, 0x123456, 0xABCD, .27f, .81f, .53f, .91f };
            oldCompile.invoke(oldCube, parameters);
            parameters[1] = newCapture;
            newCompile.invoke(newCube, parameters);
            require(oldCapture.bits.equals(newCapture.bits) && oldCapture.bits.size() == 24 * 14, "exact position/normal/UV/color/light/overlay preserved");
        }
    }

    private static Class<?> fixture(ClassNode source, String name) {
        ClassNode minimal = new ClassNode();
        minimal.version = Opcodes.V17; minimal.access = Opcodes.ACC_PUBLIC;
        minimal.name = source.name; minimal.superName = "java/lang/Object";
        for (FieldNode field : source.fields) if (field.name.equals("polygons") || field.name.startsWith("projecty$")) minimal.fields.add(field);
        minimal.methods.add(compile(source));
        MethodNode ctor = new MethodNode(Opcodes.ACC_PUBLIC, "<init>", "([L" + BEDROCK + "BedrockPolygon;)V", null, null);
        ctor.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
        ctor.instructions.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false));
        ctor.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0)); ctor.instructions.add(new VarInsnNode(Opcodes.ALOAD, 1));
        ctor.instructions.add(new FieldInsnNode(Opcodes.PUTFIELD, source.name, "polygons", "[L" + BEDROCK + "BedrockPolygon;"));
        // Use actual initialization instructions inserted by the JS coremod.
        for (MethodNode method : source.methods) if (method.name.equals("<init>")) {
            for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                if (insn instanceof FieldInsnNode field && field.name.startsWith("projecty$") && field.getOpcode() == Opcodes.PUTFIELD) {
                    AbstractInsnNode first = insn;
                    for (int j = 0; j < 4; j++) first = first.getPrevious();
                    for (AbstractInsnNode copy = first; copy != insn.getNext(); copy = copy.getNext()) ctor.instructions.add(copy.clone(new HashMap<>()));
                }
            }
            break;
        }
        ctor.instructions.add(new InsnNode(Opcodes.RETURN)); minimal.methods.add(ctor);
        Map<String, String> names = Map.of(source.name, PREFIX + name,
                BEDROCK + "BedrockPolygon", PREFIX + "Polygon", BEDROCK + "BedrockVertex", PREFIX + "Vertex",
                "com/mojang/blaze3d/vertex/PoseStack$Pose", PREFIX + "Pose", "com/mojang/blaze3d/vertex/VertexConsumer", PREFIX + "Consumer");
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        minimal.accept(new ClassRemapper(writer, new SimpleRemapper(names)));
        return new Loader().define(writer.toByteArray());
    }
    private static ClassNode read(byte[] bytes) { ClassNode node = new ClassNode(); new ClassReader(bytes).accept(node, 0); return node; }
    private static MethodNode compile(ClassNode node) { return node.methods.stream().filter(method -> method.name.equals("compile")).findFirst().orElseThrow(); }
    private static AbstractInsnNode findVectorNew(MethodNode method) {
        for (AbstractInsnNode insn : method.instructions) if (insn instanceof TypeInsnNode type && type.getOpcode() == Opcodes.NEW && type.desc.startsWith("org/joml/Vector")) return insn;
        throw new AssertionError("vector allocation missing");
    }
    private static int vectorNews(MethodNode method) {
        int count = 0;
        for (AbstractInsnNode insn : method.instructions) if (insn instanceof TypeInsnNode type && type.getOpcode() == Opcodes.NEW && type.desc.startsWith("org/joml/Vector")) count++;
        return count;
    }
    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
