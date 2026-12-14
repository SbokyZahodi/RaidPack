package com.projecty.coremod.test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.zip.ZipFile;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;
import org.openjdk.nashorn.api.scripting.NashornScriptEngineFactory;

/** Checks Oculus wind uniform injection against installed Oculus 1.8.0 bytecode without launching the game. */
public final class OculusWindUniformsTest {
    private static final String COMMON_UNIFORMS = "net/irisshaders/iris/uniforms/CommonUniforms";
    private static final String HOOK_OWNER = "com/raidpack/compat/oculus/OculusWindUniforms";

    public static void main(String[] args) throws Exception {
        var engine = new NashornScriptEngineFactory().getScriptEngine();
        engine.eval(Files.readString(Path.of(args[1])));
        try (var zip = new ZipFile(args[0])) {
            var node = new ClassNode();
            try (var input = zip.getInputStream(zip.getEntry(COMMON_UNIFORMS + ".class"))) {
                new ClassReader(input).accept(node, 0);
            }
            engine.put("targetClass", node);
            String hook = "initializeCoreMod().project_y_oculus_wind_uniforms";
            require(COMMON_UNIFORMS.replace('/', '.').equals(engine.eval(hook + ".target.name")),
                    "Transformer must target Oculus CommonUniforms");
            String transform = hook + ".transformer(targetClass)";
            engine.eval(transform);
            verify(node);
            byte[] first = bytes(node);
            engine.eval(transform);
            require(Arrays.equals(first, bytes(node)), "Wind uniform coremod must be idempotent");
        }
        System.out.println("Oculus wind uniforms: CommonUniforms hook injected, bytecode verified and idempotent.");
    }

    private static void verify(ClassNode node) throws Exception {
        MethodNode target = node.methods.stream()
                .filter(m -> m.name.equals("generalCommonUniforms"))
                .findFirst().orElseThrow();
        int hookedReturns = 0;
        for (var insn : target.instructions.toArray()) {
            if (insn.getOpcode() != Opcodes.RETURN) continue;
            require(insn.getPrevious() instanceof MethodInsnNode call
                            && call.getOpcode() == Opcodes.INVOKESTATIC
                            && call.owner.equals(HOOK_OWNER)
                            && call.name.equals("register")
                            && call.desc.equals("(Ljava/lang/Object;)V")
                            && call.getPrevious() instanceof VarInsnNode load
                            && load.getOpcode() == Opcodes.ALOAD
                            && load.var == 0,
                    "Every return of generalCommonUniforms must register Project Y wind uniforms");
            hookedReturns++;
        }
        require(hookedReturns > 0, "Expected at least one return in generalCommonUniforms");
        new Analyzer<>(new BasicVerifier()).analyze(node.name, target);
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
