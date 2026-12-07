package com.projecty.coremod.test;

import com.example.examplemod.client.NpcRenderContext;
import com.example.examplemod.compat.render.NpcAnimationSamples;
import dev.kosmx.playerAnim.api.TransformType;
import dev.kosmx.playerAnim.api.layered.IAnimation;
import dev.kosmx.playerAnim.core.data.AnimationFormat;
import dev.kosmx.playerAnim.core.data.KeyframeAnimation;
import dev.kosmx.playerAnim.core.util.Ease;
import dev.kosmx.playerAnim.core.util.Vec3f;
import java.net.URLClassLoader;
import java.nio.file.*;
import java.util.*;
import java.util.zip.ZipFile;
import javax.script.Invocable;
import org.openjdk.nashorn.api.scripting.NashornScriptEngineFactory;
import org.openjdk.nashorn.api.scripting.ClassFilter;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;

/** Real PlayerAnimator bytecode and keyframe interpolation, with no game or GL. */
public final class NpcAnimationSamplesTest {
    private static final String PLAYER = "dev.kosmx.playerAnim.api.layered.KeyframeAnimationPlayer";
    private static final String BODY = PLAYER + "$BodyPart";
    private static volatile long blackhole;

    private static final class Library extends URLClassLoader {
        private final byte[] body;
        Library(Path jar, byte[] body) throws Exception { super(new java.net.URL[] {jar.toUri().toURL()}, NpcAnimationSamplesTest.class.getClassLoader()); this.body = body; }
        @Override protected synchronized Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            if (!name.equals(PLAYER) && !name.startsWith(PLAYER + "$")) return super.loadClass(name, resolve);
            Class<?> type = findLoadedClass(name);
            if (type == null) type = name.equals(BODY) ? defineClass(name, body, 0, body.length) : findClass(name);
            if (resolve) resolveClass(type);
            return type;
        }
        IAnimation player(KeyframeAnimation data) throws Exception {
            return (IAnimation) loadClass(PLAYER).getConstructor(KeyframeAnimation.class).newInstance(data);
        }
    }

    public static void main(String[] args) throws Exception {
        Path jar = Path.of(args[0]);
        byte[] original;
        try (var zip = new ZipFile(jar.toFile())) { original = zip.getInputStream(zip.getEntry(BODY.replace('.', '/') + ".class")).readAllBytes(); }
        ClassFilter policy = forgePolicy(Path.of(args[2]));
        require(!policy.exposeToScripts("java.lang.Object") && !policy.exposeToScripts("org.objectweb.asm.tree.ClassNode"), "Forge restrictions were not loaded");
        var engine = new NashornScriptEngineFactory().getScriptEngine(new String[] {"--language=es6"},
                Thread.currentThread().getContextClassLoader(), policy);
        boolean denied = false;
        try { engine.eval("Java.type('java.lang.Object')"); }
        catch (Exception expected) { denied = true; }
        require(denied, "Regression probe must deny the class that caused the client crash");
        String script = Files.readString(Path.of(args[1]));
        failedTransforms(engine, script, original, jar);
        engine.eval(script);
        ClassNode patched = read(original);
        ((Invocable) engine).invokeFunction("cacheNpcSamples", patched);
        require(patched.fields.stream().filter(f -> f.name.startsWith("projecty$sample")).count() == 2, "two bounded samples");
        for (MethodNode m : patched.methods) if (m.instructions.size() > 0) new Analyzer<>(new BasicVerifier()).analyze(patched.name, m);
        byte[] once = write(patched);
        ((Invocable) engine).invokeFunction("cacheNpcSamples", patched);
        require(Arrays.equals(once, write(patched)), "idempotence");
        ClassNode unfamiliar = read(original);
        for (MethodNode m : unfamiliar.methods) for (AbstractInsnNode i : m.instructions)
            if (i instanceof MethodInsnNode call && call.name.equals("getValueAtCurrentTick")) call.name = "unknownAxis";
        byte[] before = write(unfamiliar);
        ((Invocable) engine).invokeFunction("cacheNpcSamples", unfamiliar);
        require(Arrays.equals(before, write(unfamiliar)), "unknown library keeps its methods");
        scopeChecks();
        try (Library old = new Library(jar, original); Library fast = new Library(jar, once)) {
            for (boolean loop : new boolean[] {false, true}) compare(old, fast, loop);
            if (args.length > 3 && args[3].equals("--benchmark")) benchmark(old, fast);
        }
        System.out.println("NPC animation samples: installed Forge class filter, blocked Object[] regression and failure atomicity, installed bytecode/JVM frames, idempotence/fallback, exact keyframes/loops/defaults/partial ticks, scopes and real cache hits passed; no game/GL.");
    }

    private static void failedTransforms(javax.script.ScriptEngine engine, String script, byte[] original, Path jar) throws Exception {
        String[] faults = {
                script.replace("1, [vec]", "1, Java.to([vec], 'java.lang.Object[]')"),
                script.replace("prepared.push({", "if (k === 1) Java.type('java.lang.Object'); prepared.push({")
        };
        for (String fault : faults) {
            require(!fault.equals(script), "Fault injection did not match the production transformer");
            engine.eval(fault);
            ClassNode input = read(original);
            byte[] before = write(input);
            boolean rejected = false;
            try { ((Invocable) engine).invokeFunction("cacheNpcSamples", input); }
            catch (Exception expected) { rejected = true; }
            require(rejected, "Forge class restriction must reject the injected Java.type/to call");
            require(Arrays.equals(before, write(input)), "Failed transform corrupted its original class");
            try (Library fallback = new Library(jar, write(input))) {
                IAnimation player = fallback.player(animation(true));
                player.setupAnim(.3f);
                player.get3DTransform("body", TransformType.POSITION, .3f, Vec3f.ZERO);
            }
        }
    }

    private static ClassFilter forgePolicy(Path jar) throws Exception {
        ClassNode engine;
        try (var zip = new ZipFile(jar.toFile())) {
            engine = read(zip.getInputStream(zip.getEntry("net/minecraftforge/coremod/CoreModEngine.class")).readAllBytes());
        }
        Set<String> packages = new HashSet<>(), classes = new HashSet<>();
        List<String> literals = new ArrayList<>();
        for (var method : engine.methods) if (method.name.equals("<clinit>")) for (var instruction : method.instructions) {
            if (instruction instanceof LdcInsnNode ldc && ldc.cst instanceof String text) literals.add(text);
            if (instruction instanceof FieldInsnNode field && field.getOpcode() == Opcodes.PUTSTATIC) {
                if (field.name.equals("ALLOWED_PACKAGES")) packages.addAll(literals);
                if (field.name.equals("ALLOWED_CLASSES")) classes.addAll(literals);
                literals.clear();
            }
        }
        require(!classes.isEmpty() && !packages.isEmpty(), "Installed Forge policy could not be read");
        // Exact CoreModEngine.checkClass semantics: class or immediate package match.
        return name -> classes.contains(name) || (name.lastIndexOf('.') >= 0 && packages.contains(name.substring(0, name.lastIndexOf('.'))));
    }

    private static void compare(Library old, Library fast, boolean loop) throws Exception {
        KeyframeAnimation data = animation(loop);
        IAnimation a = old.player(data), b = fast.player(data), other = fast.player(data);
        String[] parts = {"head", "body", "leftArm", "rightArm", "leftLeg", "rightLeg", "missing"};
        Vec3f[] defaults = {Vec3f.ZERO, new Vec3f(0, -0f, 0), new Vec3f(.3f, -.7f, 1.1f), new Vec3f(-2, 3, 4)};
        // Deliberately tick and change partial time within one scope: those inputs must invalidate hits.
        try (var scope = NpcRenderContext.enter()) {
            for (int tick = 0; tick < 80; tick++) {
                for (float delta : new float[] {0, .25f, .99f, .25f}) {
                    a.setupAnim(delta); b.setupAnim(delta); other.setupAnim(delta);
                    for (String part : parts) for (TransformType type : TransformType.values()) for (Vec3f input : defaults) {
                        Vec3f expected = a.get3DTransform(part, type, delta, input);
                        for (int repeat = 0; repeat < 3; repeat++) {
                            equal(expected, b.get3DTransform(part, type, delta, input));
                            equal(expected, other.get3DTransform(part, type, delta, input));
                        }
                    }
                }
                a.tick(); b.tick(); other.tick();
            }
        }
        IAnimation hit = fast.player(data);
        hit.setupAnim(.4f);
        try (var scope = NpcRenderContext.enter()) {
            Vec3f one = hit.get3DTransform("body", TransformType.POSITION, .4f, Vec3f.ZERO);
            Vec3f two = hit.get3DTransform("body", TransformType.POSITION, .4f, new Vec3f(0, 0, 0));
            require(one == two, "real BodyPart result was not reused");
        }
        Vec3f one = hit.get3DTransform("body", TransformType.POSITION, .4f, Vec3f.ZERO);
        Vec3f two = hit.get3DTransform("body", TransformType.POSITION, .4f, Vec3f.ZERO);
        require(one != two, "non-NPC queries were cached");
    }

    private static void scopeChecks() {
        require(NpcRenderContext.sampleEpoch() == 0, "initial lifetime");
        NpcAnimationSamples.Sample sample;
        Vec3f input = new Vec3f(1, 2, 3), output = new Vec3f(4, 5, 6);
        try (var first = NpcRenderContext.enter()) {
            long epoch = NpcRenderContext.sampleEpoch();
            sample = NpcAnimationSamples.remember(null, 7, .5f, true, input, output);
            require(NpcAnimationSamples.find(sample, 7, .5f, true, new Vec3f(1, 2, 3)) == output, "matching leaf");
            require(NpcAnimationSamples.find(sample, 8, .5f, true, input) == null, "tick invalidation");
            require(NpcAnimationSamples.find(sample, 7, .25f, true, input) == null, "delta invalidation");
            require(NpcAnimationSamples.find(sample, 7, .5f, false, input) == null, "loop invalidation");
            require(NpcAnimationSamples.find(sample, 7, .5f, true, new Vec3f(3, 2, 1)) == null, "base-vector invalidation");
            try (var nested = NpcRenderContext.enter()) {
                require(NpcRenderContext.sampleEpoch() != epoch && NpcAnimationSamples.find(sample, 7, .5f, true, input) == null, "nested actor isolation");
            }
            require(NpcRenderContext.sampleEpoch() == epoch, "outer lifetime restored");
            sample = NpcAnimationSamples.remember(sample, 7, .5f, true, Vec3f.ZERO, Vec3f.ZERO);
            require(NpcAnimationSamples.find(sample, 7, .5f, true, new Vec3f(0, -0f, 0)) == null, "signed zero must be exact");
        }
        require(NpcRenderContext.sampleEpoch() == 0 && NpcAnimationSamples.find(sample, 7, .5f, true, input) == null, "closed scope");
        try (var next = NpcRenderContext.enter()) { require(NpcAnimationSamples.find(sample, 7, .5f, true, input) == null, "new render cannot inherit a sample"); }
    }

    private static KeyframeAnimation animation(boolean loop) {
        var b = new KeyframeAnimation.AnimationBuilder(AnimationFormat.SERVER);
        b.beginTick = 2; b.endTick = 12; b.stopTick = 18; b.isLooped = loop; b.returnTick = 3;
        for (String name : new String[] {"head", "body", "leftArm", "rightArm", "leftLeg", "rightLeg"}) {
            var part = b.getOrCreatePart(name);
            part.setEnabled(true);
            for (var axis : new KeyframeAnimation.StateCollection.State[] {part.x, part.y, part.z, part.pitch, part.yaw, part.roll}) {
                axis.addKeyFrame(2, .3f, Ease.INSINE);
                axis.addKeyFrame(5, -.7f, Ease.INOUTCUBIC);
                axis.addKeyFrame(11, 1.2f, Ease.OUTQUAD);
            }
        }
        return b.build();
    }

    private static void benchmark(Library old, Library fast) throws Exception {
        IAnimation a = old.player(animation(true)), b = fast.player(animation(true));
        double[][] times = new double[2][9];
        for (int round = -5; round < 9; round++) for (int order = 0; order < 2; order++) {
            int mode = (round + order) & 1;
            IAnimation animation = mode == 0 ? a : b;
            long start = System.nanoTime();
            for (int frame = 0; frame < 300; frame++) try (var scope = NpcRenderContext.enter()) {
                animation.setupAnim(.37f);
                for (int repeat = 0; repeat < 6; repeat++) for (String part : new String[] {"head", "body", "leftArm", "rightArm", "leftLeg", "rightLeg"})
                    for (TransformType type : new TransformType[] {TransformType.POSITION, TransformType.ROTATION})
                        blackhole += Float.floatToRawIntBits(animation.get3DTransform(part, type, .37f, Vec3f.ZERO).getX());
                animation.tick();
            }
            if (round >= 0) times[mode][round] = (System.nanoTime() - start) / 1e6;
        }
        Arrays.sort(times[0]); Arrays.sort(times[1]);
        System.out.printf(Locale.ROOT, "NPC_ANIMATION_BENCHMARK original_ms=%.3f samples_ms=%.3f queries=21600 samples=9%n", times[0][4], times[1][4]);
    }

    private static void equal(Vec3f a, Vec3f b) {
        require(Float.floatToRawIntBits(a.getX()) == Float.floatToRawIntBits(b.getX())
                && Float.floatToRawIntBits(a.getY()) == Float.floatToRawIntBits(b.getY())
                && Float.floatToRawIntBits(a.getZ()) == Float.floatToRawIntBits(b.getZ()), "keyframe value changed");
    }
    private static ClassNode read(byte[] bytes) { var n = new ClassNode(); new ClassReader(bytes).accept(n, 0); return n; }
    private static byte[] write(ClassNode n) { var w = new ClassWriter(ClassWriter.COMPUTE_MAXS); n.accept(w); return w.toByteArray(); }
    private static void require(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
}
