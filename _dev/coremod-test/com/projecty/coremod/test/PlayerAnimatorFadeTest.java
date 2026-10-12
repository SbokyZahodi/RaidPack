package com.projecty.coremod.test;

import dev.kosmx.playerAnim.api.TransformType;
import dev.kosmx.playerAnim.api.layered.IAnimation;
import dev.kosmx.playerAnim.api.layered.modifier.AbstractModifier;
import dev.kosmx.playerAnim.core.util.Vec3f;
import java.nio.file.*;
import java.util.*;
import java.util.zip.ZipFile;
import javax.script.Invocable;
import org.openjdk.nashorn.api.scripting.NashornScriptEngineFactory;
import org.objectweb.asm.*;
import org.objectweb.asm.commons.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;

/** Executes the coremod on the installed library, without Minecraft or OpenGL. */
public final class PlayerAnimatorFadeTest {
    private record Fixed(Vec3f value, boolean isActive) implements IAnimation {
        public Vec3f get3DTransform(String part, TransformType type, float delta, Vec3f original) { return value; }
        public void setupAnim(float delta) { }
    }
    private static final class Loader extends ClassLoader {
        Class<?> define(byte[] bytes) { return defineClass(null, bytes, 0, bytes.length); }
    }

    public static void main(String[] args) throws Exception {
        var engine = new NashornScriptEngineFactory().getScriptEngine();
        engine.eval(Files.readString(Path.of(args[1])));
        byte[] bytes;
        try (var jar = new ZipFile(args[0])) {
            bytes = jar.getInputStream(jar.getEntry("dev/kosmx/playerAnim/api/layered/modifier/AbstractFadeModifier.class")).readAllBytes();
        }
        ClassNode original = read(bytes), patched = read(bytes);
        ((Invocable)engine).invokeFunction("optimizeFade", patched);
        require(vectorOps(original) == 3 && vectorOps(patched) == 0, "scale/scale/add must be fused");
        for (MethodNode m : patched.methods) if (m.instructions.size() > 0)
            new Analyzer<>(new BasicVerifier()).analyze(patched.name, m);
        int instructions = transform(patched).instructions.size();
        ((Invocable)engine).invokeFunction("optimizeFade", patched);
        require(transform(patched).instructions.size() == instructions, "transform must be idempotent");
        ClassNode unfamiliar = read(bytes);
        for (var i : transform(unfamiliar).instructions) if (i instanceof MethodInsnNode m && m.name.equals("add")) m.name = "differentAdd";
        int before = transform(unfamiliar).instructions.size();
        ((Invocable)engine).invokeFunction("optimizeFade", unfamiliar);
        require(before == transform(unfamiliar).instructions.size(), "unknown bytecode must remain unchanged");

        var oldClass = concrete(original, "OriginalFade");
        var newClass = concrete(patched, "OptimizedFade");
        Random random = new Random(3497);
        for (int sample = 0; sample < 1000; sample++) {
            Vec3f target = vector(random), start = vector(random), base = vector(random);
            for (int mode = 0; mode < 3; mode++) {
                AbstractModifier oldFade = (AbstractModifier)oldClass.getConstructor(int.class).newInstance(8);
                AbstractModifier newFade = (AbstractModifier)newClass.getConstructor(int.class).newInstance(8);
                oldFade.setAnim(new Fixed(target, true)); newFade.setAnim(new Fixed(target, true));
                IAnimation beginning = mode == 0 ? null : new Fixed(start, mode == 1);
                oldClass.getMethod("setBeginAnimation", IAnimation.class).invoke(oldFade, beginning);
                newClass.getMethod("setBeginAnimation", IAnimation.class).invoke(newFade, beginning);
                for (int tick = 0; tick <= 10; tick++) {
                    for (float partial : new float[] {0, .25F, .99F}) for (TransformType type : TransformType.values()) {
                        Vec3f a = oldFade.get3DTransform("body", type, partial, base);
                        Vec3f b = newFade.get3DTransform("body", type, partial, base);
                        require(bits(a.getX()) == bits(b.getX()) && bits(a.getY()) == bits(b.getY()) && bits(a.getZ()) == bits(b.getZ()), "float blend changed");
                    }
                    oldFade.tick(); newFade.tick();
                }
            }
        }
        System.out.println("PlayerAnimator fade passed: real-library bytecode, verifier/idempotence/fallback and exact vector comparisons across active/inactive/null fades; no game.");
    }
    private static Vec3f vector(Random r) { return new Vec3f((r.nextFloat()-.5F)*100, (r.nextFloat()-.5F)*100, (r.nextFloat()-.5F)*100); }
    private static int bits(float f) { return Float.floatToRawIntBits(f); }
    private static ClassNode read(byte[] bytes) { var n = new ClassNode(); new ClassReader(bytes).accept(n, 0); return n; }
    private static MethodNode transform(ClassNode n) { return n.methods.stream().filter(m -> m.name.equals("get3DTransform")).findFirst().orElseThrow(); }
    private static int vectorOps(ClassNode n) {
        int count = 0;
        for (var i : transform(n).instructions) if (i instanceof MethodInsnNode m && m.owner.endsWith("/Vec3f") && (m.name.equals("scale") || m.name.equals("add"))) count++;
        return count;
    }
    private static Class<?> concrete(ClassNode source, String name) {
        ClassNode copy = new ClassNode(); source.accept(copy);
        // Static factories create anonymous subclasses of the original class;
        // the fixture exercises the actual instance methods, without those factories.
        copy.methods.removeIf(m -> (m.access & Opcodes.ACC_STATIC) != 0);
        copy.access &= ~Opcodes.ACC_ABSTRACT;
        for (MethodNode m : copy.methods) {
            if (m.name.equals("<init>")) m.access = Opcodes.ACC_PUBLIC;
            if (m.name.equals("getAlpha")) {
                m.access = Opcodes.ACC_PROTECTED;
                m.instructions.add(new VarInsnNode(Opcodes.FLOAD, 3)); m.instructions.add(new InsnNode(Opcodes.FRETURN));
            }
        }
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        copy.accept(new ClassRemapper(writer, new SimpleRemapper(source.name,
                "com/projecty/coremod/test/" + name)));
        return new Loader().define(writer.toByteArray());
    }
    private static void require(boolean b, String message) { if (!b) throw new AssertionError(message); }
}
