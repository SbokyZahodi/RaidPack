package com.projecty.coremod.test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;
import org.openjdk.nashorn.api.scripting.NashornScriptEngineFactory;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;

/** Runs the unique-weapon and missing-fire-mode hooks on installed TaCZ bytecode without loading game classes. */
public final class TaczUniqueFireModeTest {
    public static void main(String[] args) throws Exception {
        var engine = new NashornScriptEngineFactory().getScriptEngine();
        engine.eval(Files.readString(Path.of(args[1])));
        try (var zip = new ZipFile(args[0])) {
            ClassNode gunNode = readClass(zip, "com/tacz/guns/item/ModernKineticGunItem.class");
            engine.put("gunClass", gunNode);
            engine.eval("initializeCoreMod().project_y_tacz_unique_fire_mode.transformer(gunClass)");
            int fireModesCalls = countBridgeCalls(gunNode, "com/raidpack/compat/tacz/UniqueWeapons",
                    "fireModes", "(Ljava/util/List;Lnet/minecraft/world/item/ItemStack;)Ljava/util/List;");
            require(fireModesCalls == 1, "exactly one fireModes override in ModernKineticGunItem.fireSelect");
            int gunSize = gunNode.methods.stream().mapToInt(m -> m.instructions.size()).sum();
            engine.eval("initializeCoreMod().project_y_tacz_unique_fire_mode.transformer(gunClass)");
            require(gunSize == gunNode.methods.stream().mapToInt(m -> m.instructions.size()).sum(), "fireSelect transform is idempotent");

            ClassNode accessorNode = readClass(zip, "com/tacz/guns/api/item/nbt/GunItemDataAccessor.class");
            engine.put("accessorClass", accessorNode);
            engine.eval("initializeCoreMod().project_y_tacz_fallback_fire_mode.transformer(accessorClass)");
            int fallbackCalls = countBridgeCalls(accessorNode, "com/raidpack/compat/tacz/GeneratedGunMode",
                    "resolveMissing", "(Lcom/tacz/guns/api/item/gun/FireMode;Lnet/minecraft/world/item/ItemStack;)Lcom/tacz/guns/api/item/gun/FireMode;");
            require(fallbackCalls == 2, "both getFireMode returns guarded by resolveMissing, got " + fallbackCalls);
            int accessorSize = accessorNode.methods.stream().mapToInt(m -> m.instructions.size()).sum();
            engine.eval("initializeCoreMod().project_y_tacz_fallback_fire_mode.transformer(accessorClass)");
            require(accessorSize == accessorNode.methods.stream().mapToInt(m -> m.instructions.size()).sum(), "getFireMode transform is idempotent");
        }
        if (args.length >= 3) {
            Path classesDir = Path.of(args[2]);
            verifyStaticBridge(classesDir, "com/raidpack/compat/tacz/UniqueWeapons",
                    "fireModes", "(Ljava/util/List;Lnet/minecraft/world/item/ItemStack;)Ljava/util/List;");
            verifyStaticBridge(classesDir, "com/raidpack/compat/tacz/GeneratedGunMode",
                    "resolveMissing", "(Lcom/tacz/guns/api/item/gun/FireMode;Lnet/minecraft/world/item/ItemStack;)Lcom/tacz/guns/api/item/gun/FireMode;");
        }
        System.out.println("TaczUniqueFireModeTest OK: installed TaCZ fireSelect and getFireMode fallback hooks verified and idempotent.");
    }

    private static ClassNode readClass(ZipFile zip, String entryName) throws Exception {
        ClassNode node = new ClassNode();
        new ClassReader(zip.getInputStream(zip.getEntry(entryName))).accept(node, 0);
        return node;
    }

    private static int countBridgeCalls(ClassNode node, String owner, String name, String desc) throws Exception {
        int calls = 0;
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call && call.owner.equals(owner)) {
                    require(call.name.equals(name), "bridge method name: " + name);
                    require(call.desc.equals(desc), "bridge descriptor: " + desc);
                    calls++;
                }
            }
            if (method.instructions.size() > 0) new Analyzer<>(new BasicVerifier()).analyze(node.name, method);
        }
        return calls;
    }

    private static void verifyStaticBridge(Path classesDir, String owner, String name, String desc) throws Exception {
        ClassNode bridge = new ClassNode();
        new ClassReader(Files.readAllBytes(classesDir.resolve(owner + ".class"))).accept(bridge, 0);
        boolean found = bridge.methods.stream().anyMatch(m -> m.name.equals(name)
                && m.desc.equals(desc) && (m.access & Opcodes.ACC_STATIC) != 0);
        require(found, "Missing static bridge method: " + owner + "." + name + desc);
    }

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
