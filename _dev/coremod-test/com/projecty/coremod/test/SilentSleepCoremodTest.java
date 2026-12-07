package com.projecty.coremod.test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipFile;
import javax.script.Invocable;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.LineNumberNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;
import org.openjdk.nashorn.api.scripting.NashornScriptEngineFactory;

/** Advancement and recipe toasts and the sleep respawn-point message are muted.
 * Uses real SRG Minecraft bytecode; the game is never started. */
public final class SilentSleepCoremodTest implements Opcodes {
    private static final String RESPAWN_DESC =
            "(Lnet/minecraft/resources/ResourceKey;Lnet/minecraft/core/BlockPos;FZZ)V";
    private static final String UPDATE_DESC =
            "(Lnet/minecraft/network/protocol/game/ClientboundUpdateAdvancementsPacket;)V";
    private static final String ADD_TOAST_DESC =
            "(Lnet/minecraft/client/gui/components/toasts/Toast;)V";
    private static final String TOAST_COMPONENT =
            "net/minecraft/client/gui/components/toasts/ToastComponent";
    private static final String ADVANCEMENT_TOAST =
            "net/minecraft/client/gui/components/toasts/AdvancementToast";
    private static final String GET_TOASTS_DESC =
            "()Lnet/minecraft/client/gui/components/toasts/ToastComponent;";

    public static void main(String[] args) throws Exception {
        var engine = new NashornScriptEngineFactory().getScriptEngine();
        engine.eval(Files.readString(Path.of(args[1])));
        Invocable script = (Invocable) engine;
        try (var minecraft = new ZipFile(args[0])) {
            ClassNode spawn = classFrom(minecraft, "net/minecraft/server/level/ServerPlayer");
            MethodNode startSleep = methodWithRespawnCall(spawn);
            MethodInsnNode respawn = respawnCalls(spawn, startSleep).get(0);
            require(respawnCalls(spawn).size() == 1, "Vanilla must hold exactly one respawn point call");
            AbstractInsnNode send = previousReal(respawn.getPrevious());
            require(send.getOpcode() == ICONST_1, "Vanilla sleep must request the respawn chat message");
            require(previousReal(send.getPrevious()).getOpcode() == ICONST_0,
                    "Vanilla sleep must keep the respawn point non-forced");
            String respawnName = respawn.name;
            script.invokeFunction("silenceSleepSpawnMessage", spawn);
            respawn = respawnCalls(spawn, startSleep).get(0);
            require(respawn.name.equals(respawnName), "The patched call must stay the real setRespawnPosition");
            require(respawnCalls(spawn).size() == 1, "Exactly one respawn point call must remain");
            require(previousReal(respawn.getPrevious()).getOpcode() == ICONST_0
                    && previousReal(previousReal(respawn.getPrevious()).getPrevious()).getOpcode() == ICONST_0,
                    "Sleeping must set the respawn point without a chat message");
            new Analyzer<>(new BasicVerifier()).analyze(spawn.name, startSleep);
            script.invokeFunction("silenceSleepSpawnMessage", spawn);
            require(respawnCalls(spawn).size() == 1, "Spawn message patch must be idempotent");
            require(previousReal(respawnCalls(spawn, startSleep).get(0).getPrevious()).getOpcode() == ICONST_0,
                    "Second pass must keep the message silent");

            ClassNode advancements = classFrom(minecraft,
                    "net/minecraft/client/multiplayer/ClientAdvancements");
            List<MethodNode> update = advancements.methods.stream()
                    .filter(m -> m.desc.equals(UPDATE_DESC)).toList();
            require(update.size() == 1, "ClientAdvancements must have exactly one update method");
            MethodNode updateMethod = update.get(0);
            require(toastCalls(updateMethod) == 1, "Vanilla must queue exactly one advancement toast");
            require(newToastCount(updateMethod) == 1 && getToastsCalls(updateMethod) == 1,
                    "The toast must be built on the shared toast tray");
            int telemetry = methodCalls(updateMethod, "net/minecraft/client/telemetry/WorldSessionTelemetryManager");
            int listener = methodCalls(updateMethod, "net/minecraft/client/multiplayer/ClientAdvancements$Listener");
            int before = updateMethod.instructions.size();
            script.invokeFunction("silenceAdvancementToasts", advancements);
            require(updateMethod.instructions.size() == before - 8,
                    "Exactly the eight toast instructions must be removed");
            require(toastCalls(updateMethod) == 0 && newToastCount(updateMethod) == 0
                    && getToastsCalls(updateMethod) == 0, "No advancement toast may remain");
            require(methodCalls(updateMethod, "net/minecraft/client/telemetry/WorldSessionTelemetryManager") == telemetry
                    && methodCalls(updateMethod, "net/minecraft/client/multiplayer/ClientAdvancements$Listener") == listener,
                    "Progress tracking and telemetry must survive the removal");
            new Analyzer<>(new BasicVerifier()).analyze(advancements.name, updateMethod);
            script.invokeFunction("silenceAdvancementToasts", advancements);
            require(updateMethod.instructions.size() == before - 8, "Toast removal must be idempotent");

            ClassNode recipes = classFrom(minecraft, "net/minecraft/client/gui/components/toasts/RecipeToast");
            MethodNode addOrUpdate = recipes.methods.stream()
                    .filter(m -> (m.access & ACC_STATIC) != 0 && toastCalls(m) == 1)
                    .findFirst().orElseThrow();
            script.invokeFunction("silenceRecipeToasts", recipes);
            require(addOrUpdate.instructions.size() == 1 && addOrUpdate.instructions.getFirst().getOpcode() == RETURN,
                    "Recipe toasts must be neither queued nor refreshed");
            new Analyzer<>(new BasicVerifier()).analyze(recipes.name, addOrUpdate);
        }
        System.out.println("Silent sleep passed: no advancement or recipe toasts, sleep respawn message muted, "
                + "progress tracking intact, verifier and idempotence over real SRG bytecode; no game started.");
    }

    private static ClassNode classFrom(ZipFile jar, String name) throws Exception {
        var entry = jar.getEntry(name + ".class");
        if (entry == null) throw new AssertionError("Missing class in Minecraft jar: " + name);
        ClassNode node = new ClassNode();
        new org.objectweb.asm.ClassReader(jar.getInputStream(entry).readAllBytes()).accept(node, 0);
        return node;
    }

    private static MethodNode methodWithRespawnCall(ClassNode node) {
        List<MethodNode> matches = new ArrayList<>();
        for (var method : node.methods) if (!respawnCalls(node, method).isEmpty()) matches.add(method);
        require(matches.size() == 1, "ServerPlayer must call the respawn point from exactly one method");
        return matches.get(0);
    }

    private static List<MethodInsnNode> respawnCalls(ClassNode node) {
        List<MethodInsnNode> calls = new ArrayList<>();
        for (var method : node.methods) calls.addAll(respawnCalls(node, method));
        return calls;
    }

    private static List<MethodInsnNode> respawnCalls(ClassNode node, MethodNode method) {
        List<MethodInsnNode> calls = new ArrayList<>();
        for (var insn : method.instructions)
            if (insn instanceof MethodInsnNode call && call.getOpcode() == INVOKEVIRTUAL
                    && call.owner.equals(node.name) && call.desc.equals(RESPAWN_DESC)) calls.add(call);
        return calls;
    }

    private static int toastCalls(MethodNode method) {
        int count = 0;
        for (var insn : method.instructions)
            if (insn instanceof MethodInsnNode call && call.getOpcode() == INVOKEVIRTUAL
                    && call.owner.equals(TOAST_COMPONENT) && call.desc.equals(ADD_TOAST_DESC)) count++;
        return count;
    }

    private static int newToastCount(MethodNode method) {
        int count = 0;
        for (var insn : method.instructions)
            if (insn instanceof TypeInsnNode type && type.getOpcode() == NEW
                    && type.desc.equals(ADVANCEMENT_TOAST)) count++;
        return count;
    }

    private static int getToastsCalls(MethodNode method) {
        int count = 0;
        for (var insn : method.instructions)
            if (insn instanceof MethodInsnNode call && call.getOpcode() == INVOKEVIRTUAL
                    && call.owner.equals("net/minecraft/client/Minecraft")
                    && call.desc.equals(GET_TOASTS_DESC)) count++;
        return count;
    }

    private static int methodCalls(MethodNode method, String owner) {
        int count = 0;
        for (var insn : method.instructions)
            if (insn instanceof MethodInsnNode call && call.owner.equals(owner)) count++;
        return count;
    }

    private static AbstractInsnNode previousReal(AbstractInsnNode insn) {
        while (insn instanceof LineNumberNode) insn = insn.getPrevious();
        return insn;
    }

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
