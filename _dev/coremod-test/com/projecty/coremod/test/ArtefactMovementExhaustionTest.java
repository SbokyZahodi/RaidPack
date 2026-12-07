package com.projecty.coremod.test;

import org.openjdk.nashorn.api.scripting.NashornScriptEngineFactory;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;

import javax.script.Invocable;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;

/** Prove that only the movement and jump cost sites in the actual game bytecode are redirected. */
public final class ArtefactMovementExhaustionTest {
    private static final String PLAYER = "net/minecraft/world/entity/player/Player";
    private static final String EQUIPMENT = "com/example/examplemod/inventory/ArtefactEquipment";
    private static final String DESCRIPTOR = "(L" + PLAYER + ";F)V";

    public static void main(String[] args) throws Exception {
        ClassNode player;
        try (ZipFile jar = new ZipFile(args[0])) {
            player = read(jar.getInputStream(jar.getEntry(PLAYER + ".class")).readAllBytes());
        }
        MethodNode movement = find(player, "checkMovementStatistics", "(DDD)V");
        MethodNode jump = find(player, "jumpFromGround", "()V");
        int movementCalls = calls(movement, PLAYER, "causeFoodExhaustion", "(F)V");
        int jumpCalls = calls(jump, PLAYER, "causeFoodExhaustion", "(F)V");
        require(movementCalls > 0 && jumpCalls > 0, "expected vanilla exhaustion sites");
        int originalCalls = player.methods.stream().mapToInt(method ->
                calls(method, PLAYER, "causeFoodExhaustion", "(F)V")).sum();
        var engine = new NashornScriptEngineFactory().getScriptEngine();
        engine.eval(Files.readString(Path.of(args[1])));
        for (int pass = 0; pass < 2; pass++) {
            ((Invocable) engine).invokeFunction("bridgeArtefactMovementExhaustion", player,
                    "checkMovementStatistics", "jumpFromGround", "causeFoodExhaustion");
            require(calls(movement, EQUIPMENT, "addMovementExhaustion", DESCRIPTOR) == movementCalls, "redirect travel");
            require(calls(jump, EQUIPMENT, "addMovementExhaustion", DESCRIPTOR) == jumpCalls, "redirect jumps");
            require(player.methods.stream().mapToInt(method ->
                    calls(method, PLAYER, "causeFoodExhaustion", "(F)V")).sum()
                    == originalCalls - movementCalls - jumpCalls, "preserve other exhaustion costs");
        }
        new Analyzer<>(new BasicVerifier()).analyze(PLAYER, movement);
        new Analyzer<>(new BasicVerifier()).analyze(PLAYER, jump);
        var bridge = read(Files.readAllBytes(Path.of(args[2]).resolve(EQUIPMENT + ".class")));
        require((find(bridge, "addMovementExhaustion", DESCRIPTOR).access & Opcodes.ACC_STATIC) != 0,
                "the redirected call links against the production bridge");
        System.out.println("Artefact movement exhaustion: " + (movementCalls + jumpCalls)
                + " travel and jump sites verified against Minecraft bytecode without launching the game.");
    }

    private static ClassNode read(byte[] bytes) {
        var node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static MethodNode find(ClassNode node, String name, String descriptor) {
        return node.methods.stream().filter(method -> method.name.equals(name) && method.desc.equals(descriptor))
                .findFirst().orElseThrow();
    }

    private static int calls(MethodNode method, String owner, String name, String desc) {
        int count = 0;
        for (var instruction : method.instructions) {
            if (instruction instanceof MethodInsnNode call && call.owner.equals(owner)
                    && call.name.equals(name) && call.desc.equals(desc)) count++;
        }
        return count;
    }

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
