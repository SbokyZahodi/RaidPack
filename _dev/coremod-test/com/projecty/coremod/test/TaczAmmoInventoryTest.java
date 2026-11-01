package com.projecty.coremod.test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipFile;
import javax.script.Invocable;
import org.openjdk.nashorn.api.scripting.NashornScriptEngineFactory;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;

/** Executes the shipped backpack-ammo coremod against installed TaCZ bytes. */
public final class TaczAmmoInventoryTest {
    private static final String HELPER = "com/example/examplemod/compat/tacz/TaczAmmoInventory";
    private static final List<String> TARGETS = List.of(
            "com/tacz/guns/api/item/gun/AbstractGunItem",
            "com/tacz/guns/item/ModernKineticGunScriptAPI",
            "com/tacz/guns/entity/shooter/LivingEntityShoot",
            "com/tacz/guns/client/animation/statemachine/GunAnimationStateContext");

    public static void main(String[] args) throws Exception {
        var engine = new NashornScriptEngineFactory().getScriptEngine();
        engine.eval(Files.readString(Path.of(args[1])));
        require(engine.eval("Object.keys(initializeCoreMod()).length").equals(4),
                "four TaCZ classes registered");
        require(Files.isRegularFile(Path.of(args[2], HELPER + ".class")),
                "bridge class compiled");
        try (var jar = new ZipFile(args[0])) {
            for (String target : TARGETS) {
                var entry = jar.getEntry(target + ".class");
                require(entry != null, "missing " + target);
                byte[] bytes = jar.getInputStream(entry).readAllBytes();
                ClassNode original = read(bytes);
                ClassNode patched = read(bytes);
                int before = capabilityLookups(original);
                require(before > 0, "expected ammo lookup in " + target);
                ((Invocable) engine).invokeFunction("bridgeBackpackAmmo", patched);
                require(capabilityLookups(patched) == 0,
                        "all ammo lookups bridged in " + target);
                require(helperCalls(patched) == before,
                        "one bridge per lookup in " + target);
                for (MethodNode method : patched.methods) {
                    if (method.instructions.size() > 0) {
                        new Analyzer<>(new BasicVerifier()).analyze(patched.name, method);
                    }
                }
                int instructions = instructionCount(patched);
                ((Invocable) engine).invokeFunction("bridgeBackpackAmmo", patched);
                require(instructionCount(patched) == instructions,
                        "idempotent transform in " + target);
                System.out.println("[tacz-ammo-test] " + target + ": "
                        + before + " ammo lookup(s) bridged; bytecode verified.");
            }
        }
    }

    private static int capabilityLookups(ClassNode node) {
        int count = 0;
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (!(insn instanceof MethodInsnNode call)
                        || call.getOpcode() != Opcodes.INVOKEVIRTUAL
                        || !call.name.equals("getCapability")) {
                    continue;
                }
                AbstractInsnNode direction = previousReal(call);
                AbstractInsnNode capability = previousReal(direction);
                if (direction instanceof InsnNode
                        && direction.getOpcode() == Opcodes.ACONST_NULL
                        && capability instanceof FieldInsnNode field
                        && field.owner.equals("net/minecraftforge/common/capabilities/ForgeCapabilities")
                        && field.name.equals("ITEM_HANDLER")) {
                    count++;
                }
            }
        }
        return count;
    }

    private static AbstractInsnNode previousReal(AbstractInsnNode insn) {
        if (insn == null) {
            return null;
        }
        AbstractInsnNode previous = insn.getPrevious();
        while (previous != null && previous.getOpcode() < 0) {
            previous = previous.getPrevious();
        }
        return previous;
    }

    private static int helperCalls(ClassNode node) {
        int count = 0;
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call
                        && call.getOpcode() == Opcodes.INVOKESTATIC
                        && call.owner.equals(HELPER)
                        && call.name.equals("get")
                        && call.desc.equals("(Lnet/minecraft/world/entity/Entity;)"
                                + "Lnet/minecraftforge/common/util/LazyOptional;")) {
                    count++;
                }
            }
        }
        return count;
    }

    private static int instructionCount(ClassNode node) {
        int count = 0;
        for (MethodNode method : node.methods) {
            count += method.instructions.size();
        }
        return count;
    }

    private static ClassNode read(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
