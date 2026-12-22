package com.projecty.coremod.test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;
import org.openjdk.nashorn.api.scripting.NashornScriptEngineFactory;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;

/** Runs the unique-weapon fire-mode hook on installed TaCZ bytecode without loading game classes. */
public final class TaczUniqueFireModeTest {
    public static void main(String[] args) throws Exception {
        var engine = new NashornScriptEngineFactory().getScriptEngine();
        engine.eval(Files.readString(Path.of(args[1])));
        ClassNode node = new ClassNode();
        try (var zip = new ZipFile(args[0])) {
            new ClassReader(zip.getInputStream(zip.getEntry("com/tacz/guns/item/ModernKineticGunItem.class"))).accept(node, 0);
        }
        engine.put("gunClass", node);
        engine.eval("initializeCoreMod().project_y_tacz_unique_fire_mode.transformer(gunClass)");
        int calls = 0;
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call && call.owner.equals("com/raidpack/compat/tacz/UniqueWeapons")) {
                    require(call.name.equals("fireModes"), "fireModes bridge");
                    require(call.desc.equals("(Ljava/util/List;Lnet/minecraft/world/item/ItemStack;)Ljava/util/List;"), "bridge descriptor");
                    calls++;
                }
            }
            if (method.instructions.size() > 0) new Analyzer<>(new BasicVerifier()).analyze(node.name, method);
        }
        require(calls == 1, "exactly one fireModes override in ModernKineticGunItem.fireSelect");
        int size = node.methods.stream().mapToInt(m -> m.instructions.size()).sum();
        engine.eval("initializeCoreMod().project_y_tacz_unique_fire_mode.transformer(gunClass)");
        require(size == node.methods.stream().mapToInt(m -> m.instructions.size()).sum(), "transform is idempotent");
        System.out.println("TaczUniqueFireModeTest OK: installed TaCZ fireSelect hook verified and idempotent.");
    }

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
