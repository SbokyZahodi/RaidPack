package com.projecty.coremod.test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;
import javax.script.Invocable;
import org.openjdk.nashorn.api.scripting.NashornScriptEngineFactory;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;

/** Verify the hook against the actual Minecraft layer, including empty-hand entry and idempotence. */
public final class SkinningHandTest {
    public static void main(String[] args) throws Exception {
        var node = new ClassNode();
        try (var jar = new ZipFile(args[0])) {
            new ClassReader(jar.getInputStream(jar.getEntry("net/minecraft/client/renderer/entity/layers/ItemInHandLayer.class"))).accept(node, 0);
        }
        var engine = new NashornScriptEngineFactory().getScriptEngine();
        engine.eval(Files.readString(Path.of(args[1])));
        var script = (Invocable) engine;
        script.invokeFunction("skinningHeldPresentation", node);
        int hooks = 0;
        for (MethodNode method : node.methods) {
            for (var instruction : method.instructions) {
                if (!(instruction instanceof MethodInsnNode call) || !call.owner.endsWith("/SkinningRenderer")) continue;
                hooks++;
                require(call.name.equals("renderBody"), "Client-only presentation hook");
                require(method.instructions.indexOf(call) == 5, "Hook runs before vanilla's empty-hand early return");
                require(call.getNext() instanceof JumpInsnNode jump && jump.getOpcode() == Opcodes.IFEQ
                        && jump.getNext().getOpcode() == Opcodes.RETURN, "Inactive scenes preserve the vanilla layer");
                new Analyzer<>(new BasicVerifier()).analyze(node.name, method);
                int size = method.instructions.size();
                script.invokeFunction("skinningHeldPresentation", node);
                require(size == method.instructions.size(), "Hook is idempotent");
            }
        }
        require(hooks == 1, "Exactly one mapped layer entry must be patched");
        System.out.println("Skinning held-item hook: real Minecraft bytecode, stack verifier, empty hands, inactive pass-through and idempotence passed; no game started.");
    }
    private static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
