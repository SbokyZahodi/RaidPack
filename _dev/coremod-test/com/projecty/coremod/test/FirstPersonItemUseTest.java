package com.projecty.coremod.test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;
import javax.script.Invocable;
import org.openjdk.nashorn.api.scripting.NashornScriptEngineFactory;
import org.objectweb.asm.*;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;

/** Verifies the installed FPM hand-policy patch without loading Minecraft. */
public final class FirstPersonItemUseTest {
    private static final String DESC = "(Lnet/minecraft/world/entity/LivingEntity;)Z";
    private static final String BRIDGE = "com/example/examplemod/compat/firstperson/FirstPersonItemUseBridge";
    private static final String[] METHODS = {"showVanillaHands", "hideArmsAndItems", "dynamicHandsEnabled"};

    public static boolean ownsHands(Object entity) { return entity != null; }

    private static final class Loader extends ClassLoader {
        Class<?> define(byte[] bytes) { return defineClass(null, bytes, 0, bytes.length); }
    }

    public static void main(String[] args) throws Exception {
        var engine = new NashornScriptEngineFactory().getScriptEngine();
        engine.eval(Files.readString(Path.of(args[1])));
        ClassNode installed = new ClassNode();
        try (var jar = new ZipFile(args[0])) {
            new ClassReader(jar.getInputStream(jar.getEntry("dev/tr7zw/firstperson/LogicHandler.class"))
                    .readAllBytes()).accept(installed, 0);
            ClassNode playerMixin = new ClassNode();
            new ClassReader(jar.getInputStream(jar.getEntry("dev/tr7zw/firstperson/mixins/PlayerMixin.class"))
                    .readAllBytes()).accept(playerMixin, 0);
            require(playerMixin.methods.stream().flatMap(m -> java.util.stream.StreamSupport.stream(
                    m.instructions.spliterator(), false)).anyMatch(i -> i instanceof MethodInsnNode call
                    && call.owner.equals(installed.name) && call.name.equals("hideArmsAndItems")),
                    "Installed FPM equipment interception must be covered by the recursion regression");
        }
        auditPolicyCalls(Path.of(args[2]), BRIDGE, "ownsHands", new java.util.HashSet<>());
        ((Invocable) engine).invokeFunction("useSceneHands", installed);
        for (String name : METHODS) {
            MethodNode method = installed.methods.stream()
                    .filter(m -> m.name.equals(name) && m.desc.equals(DESC)).findFirst().orElseThrow();
            int returns = 0, hooks = 0;
            for (var instruction : method.instructions) {
                if (instruction.getOpcode() == Opcodes.IRETURN) returns++;
                if (instruction instanceof MethodInsnNode call && call.owner.equals(BRIDGE)) hooks++;
            }
            require(returns > 0 && hooks == returns, "Every return must apply the scene policy: " + name);
        }
        for (MethodNode method : installed.methods) {
            if (method.instructions.size() > 0) new Analyzer<>(new BasicVerifier()).analyze(installed.name, method);
        }
        int size = installed.methods.stream().mapToInt(m -> m.instructions.size()).sum();
        ((Invocable) engine).invokeFunction("useSceneHands", installed);
        require(size == installed.methods.stream().mapToInt(m -> m.instructions.size()).sum(), "Patch must be idempotent");

        // Execute the transformed policy for both original settings. Null simulates a
        // non-owning entity/idle scene, an object simulates the local use scene.
        for (boolean original : new boolean[]{false, true}) {
            ClassNode fixture = new ClassNode();
            fixture.version = Opcodes.V17;
            fixture.access = Opcodes.ACC_PUBLIC;
            fixture.name = "com/projecty/coremod/test/ScenePolicy" + original;
            fixture.superName = "java/lang/Object";
            for (String name : METHODS) {
                MethodNode method = new MethodNode(Opcodes.ACC_PUBLIC, name, DESC, null, null);
                method.instructions.add(new InsnNode(original ? Opcodes.ICONST_1 : Opcodes.ICONST_0));
                method.instructions.add(new InsnNode(Opcodes.IRETURN));
                method.maxStack = 1;
                method.maxLocals = 2;
                fixture.methods.add(method);
            }
            MethodNode ctor = new MethodNode(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
            ctor.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
            ctor.instructions.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false));
            ctor.instructions.add(new InsnNode(Opcodes.RETURN));
            fixture.methods.add(ctor);
            ((Invocable) engine).invokeFunction("useSceneHands", fixture);
            ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            fixture.accept(new ClassRemapper(writer, new SimpleRemapper(java.util.Map.of(
                    "net/minecraft/world/entity/LivingEntity", "java/lang/Object",
                    BRIDGE, "com/projecty/coremod/test/FirstPersonItemUseTest"))));
            Class<?> type = new Loader().define(writer.toByteArray());
            Object instance = type.getConstructor().newInstance();
            for (String name : METHODS) {
                var method = type.getMethod(name, Object.class);
                require((boolean) method.invoke(instance, new Object[]{null}) == original, "Idle/other entity settings changed");
                require((boolean) method.invoke(instance, new Object()) == !name.equals("dynamicHandsEnabled"),
                        "Use scene must show dedicated hands, hide body arms/items and disable dynamic hands");
            }
        }
        System.out.println("First-person item use passed: installed FPM bytecode verification, idempotence, active/idle hand policies and equipment-getter recursion regression; no game started.");
    }

    // Walk the compiled Project Y callbacks invoked by FPM, including both fade
    // queries. Equipment getters enter FPM PlayerMixin and recurse through
    // hideArmsAndItems -> lookingDown -> dynamicHandsEnabled -> ownsHands.
    private static void auditPolicyCalls(Path classes, String owner, String name, java.util.Set<String> visited)
            throws Exception {
        if (!owner.startsWith("com/example/examplemod/") || !visited.add(owner + "." + name)) return;
        ClassNode node = new ClassNode();
        new ClassReader(Files.readAllBytes(classes.resolve(owner + ".class"))).accept(node, 0);
        boolean found = false;
        for (MethodNode method : node.methods) {
            if (!method.name.equals(name)) continue;
            found = true;
            for (var instruction : method.instructions) {
                if (!(instruction instanceof MethodInsnNode call)) continue;
                require(!java.util.Set.of("getItemInHand", "getMainHandItem", "getOffhandItem", "getItemBySlot")
                        .contains(call.name), "FPM policy must not re-enter equipment interception: " + owner + "." + name);
                auditPolicyCalls(classes, call.owner, call.name, visited);
            }
        }
        require(found, "Missing policy callback: " + owner + "." + name);
    }

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
