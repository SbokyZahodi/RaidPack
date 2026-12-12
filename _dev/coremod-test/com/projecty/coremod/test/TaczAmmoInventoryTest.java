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
    private static final String HELPER = "com/raidpack/compat/tacz/TaczAmmoInventory";
    private static final String REFIT = "com/raidpack/compat/tacz/TaczBackpackRefit";
    private static final String TOOLTIP = "com/raidpack/compat/tacz/TaczRefitTooltip";
    private static final String VANILLA = "com/raidpack/inventory/VanillaBackpackAccess";
    private static final List<String> TARGETS = List.of(
            "com/tacz/guns/api/item/gun/AbstractGunItem",
            "com/tacz/guns/item/ModernKineticGunScriptAPI",
            "com/tacz/guns/entity/shooter/LivingEntityShoot",
            "com/tacz/guns/client/animation/statemachine/GunAnimationStateContext",
            "com/tacz/guns/inventory/GunSmithTableMenu");

    public static void main(String[] args) throws Exception {
        var engine = new NashornScriptEngineFactory().getScriptEngine();
        engine.eval(Files.readString(Path.of(args[1])));
        require(engine.eval("Object.keys(initializeCoreMod()).length").equals(TARGETS.size()),
                "all TaCZ extraction classes registered");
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
                verify(patched);
                int instructions = instructionCount(patched);
                ((Invocable) engine).invokeFunction("bridgeBackpackAmmo", patched);
                require(instructionCount(patched) == instructions,
                        "idempotent transform in " + target);
                System.out.println("[tacz-ammo-test] " + target + ": "
                        + before + " ammo lookup(s) bridged; bytecode verified.");
            }
        }
        verifyRefit(args);
        verifyVanillaAccess(args);
    }

    private static void verifyRefit(String[] args) throws Exception {
        var engine = new NashornScriptEngineFactory().getScriptEngine();
        engine.eval(Files.readString(Path.of(args[3])));
        var transform = (Invocable) engine;
        require(Files.isRegularFile(Path.of(args[2], REFIT + ".class")), "refit bridge compiled");
        require(Files.isRegularFile(Path.of(args[2], TOOLTIP + ".class")), "tooltip renderer compiled");
        try (var jar = new ZipFile(args[0])) {
            ClassNode screen = read(jar, "com/tacz/guns/client/gui/GunRefitScreen");
            transform.invokeFunction("refitInventoryView", screen);
            require(calls(screen, TOOLTIP, "render") == 1, "refit tooltip uses the glass card");
            require(calls(screen, "net/minecraft/client/gui/GuiGraphics", "m_280153_") == 0,
                    "vanilla item tooltip is gone from the refit screen");
            require(calls(screen, HELPER, "slotCount") == 1 && calls(screen, HELPER, "backpackStack") == 2,
                    "refit screen scans and selects the same slots");
            require(calls(screen, "net/minecraft/world/entity/player/Inventory", "m_36062_") == 0,
                    "removal defers space checks to the server");
            transform.invokeFunction("refitInventoryView", screen);
            require(calls(screen, TOOLTIP, "render") == 1, "idempotent refit tooltip hook");
            verify(screen);
            ClassNode widget = read(jar, "com/tacz/guns/client/gui/components/refit/InventoryAttachmentSlot");
            transform.invokeFunction("refitInventoryView", widget);
            require(calls(widget, HELPER, "slotCount") == 1 && calls(widget, HELPER, "backpackStack") == 2,
                    "refit widgets render full backpack indices");
            verify(widget);
            ClassNode hud = read(jar, "com/tacz/guns/client/gui/overlay/GunHudOverlay");
            transform.invokeFunction("refitInventoryView", hud);
            require(calls(hud, HELPER, "slotCount") == 1 && calls(hud, HELPER, "backpackStack") == 1,
                    "TaCZ counter reads the backpack");
            verify(hud);
            ClassNode smith = read(jar, "com/tacz/guns/client/gui/GunSmithTableScreen");
            transform.invokeFunction("smithInventoryView", smith);
            require(calls(smith, HELPER, "backpackItems") == 1, "TaCZ smith reads the backpack");
            verify(smith);
            for (boolean install : new boolean[]{true, false}) {
                var name = install ? "ClientMessageRefitGun" : "ClientMessageUnloadAttachment";
                ClassNode packet = read(jar, "com/tacz/guns/network/message/" + name);
                transform.invokeFunction("replaceRefitWork", packet, install);
                require(calls(packet, REFIT, install ? "install" : "remove") == 1
                                && calls(packet, "net/minecraftforge/network/NetworkEvent$Context", "enqueueWork") == 1,
                        "server refit uses the backpack and runs on the game thread");
                verify(packet);
            }
        }
    }

    private static void verifyVanillaAccess(String[] args) throws Exception {
        var engine = new NashornScriptEngineFactory().getScriptEngine();
        engine.eval(Files.readString(Path.of(args[4])));
        require(Files.isRegularFile(Path.of(args[2], VANILLA + ".class")), "vanilla bridge compiled");
        try (var jar = new ZipFile(args[5])) {
            ClassNode inventory = read(jar, "net/minecraft/world/entity/player/Inventory");
            ((Invocable) engine).invokeFunction("bridgeVanillaBackpack", inventory, "m_36040_", "m_150076_");
            require(calls(inventory, VANILLA, "add") == 1 && calls(inventory, VANILLA, "returnItem") == 1
                            && calls(inventory, VANILLA, "clearOrCount") == 1,
                    "ordinary grants, item returns and clear reach the backpack");
            verify(inventory);
        }
    }

    private static ClassNode read(ZipFile jar, String name) throws Exception {
        var entry = jar.getEntry(name + ".class");
        require(entry != null, "missing " + name);
        return read(jar.getInputStream(entry).readAllBytes());
    }

    private static int calls(ClassNode node, String owner, String name) {
        int count = 0;
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call && call.owner.equals(owner) && call.name.equals(name)) {
                    count++;
                }
            }
        }
        return count;
    }

    private static void verify(ClassNode node) throws Exception {
        for (MethodNode method : node.methods) {
            if (method.instructions.size() > 0) {
                new Analyzer<>(new BasicVerifier()).analyze(node.name, method);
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
