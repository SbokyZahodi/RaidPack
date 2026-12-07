package com.projecty.coremod.test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;
import javax.script.Invocable;
import org.openjdk.nashorn.api.scripting.NashornScriptEngineFactory;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;

/** Verify the completed-world hook against Minecraft bytecode without starting the game. */
public final class BlowoutCompletedWorldTest {
    public static void main(String[] args) throws Exception {
        var node = new ClassNode();
        try (var jar = new ZipFile(args[0])) {
            new ClassReader(jar.getInputStream(jar.getEntry("net/minecraft/client/renderer/GameRenderer.class")))
                    .accept(node, 0);
        }
        var method = node.methods.stream().filter(m -> m.name.equals("m_109089_")
                && m.desc.equals("(FJLcom/mojang/blaze3d/vertex/PoseStack;)V")).findFirst().orElseThrow();
        var engine = new NashornScriptEngineFactory().getScriptEngine();
        engine.eval(Files.readString(Path.of(args[1])));
        var script = (Invocable) engine;
        script.invokeFunction("gradeCompletedWorld", method);
        int worldCalls = 0;
        int calls = 0;
        for (var insn : method.instructions) {
            if (insn instanceof MethodInsnNode call && call.name.equals("renderCompletedWorld")) calls++;
            if (!(insn instanceof MethodInsnNode world)
                    || !world.owner.equals("net/minecraft/client/renderer/LevelRenderer")
                    || !world.name.equals("m_109599_")) continue;
            worldCalls++;
            if (!(insn.getNext() instanceof VarInsnNode load)
                    || load.getOpcode() != Opcodes.FLOAD || load.var != 1
                    || !(load.getNext() instanceof VarInsnNode pose)
                    || pose.getOpcode() != Opcodes.ALOAD || pose.var != 4
                    || !(pose.getNext() instanceof VarInsnNode projection)
                    || projection.getOpcode() != Opcodes.ALOAD
                    || !(projection.getNext() instanceof MethodInsnNode call)
                    || !call.name.equals("renderCompletedWorld")
                    || !call.desc.equals("(FLcom/mojang/blaze3d/vertex/PoseStack;Lorg/joml/Matrix4f;)V")
                    || !(world.getPrevious() instanceof VarInsnNode worldProjection)
                    || worldProjection.var != projection.var) {
                throw new AssertionError("Grade must follow world rendering before hand depth clear");
            }
        }
        if (worldCalls != 1 || calls != worldCalls) throw new AssertionError("Incorrect hook count");
        new Analyzer<>(new BasicVerifier()).analyze(node.name, method);
        int size = method.instructions.size();
        script.invokeFunction("gradeCompletedWorld", method);
        if (size != method.instructions.size()) throw new AssertionError("Hook must be idempotent");
        System.out.println("Blowout completed-world hook verified against Minecraft bytecode");
    }
}
