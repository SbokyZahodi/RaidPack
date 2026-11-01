package com.projecty.coremod.test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;
import org.openjdk.nashorn.api.scripting.NashornScriptEngineFactory;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;

/** Runs the contact hook on installed TaCZ bytecode without loading game classes. */
public final class TaczPlayerHitZonesTest {
    public static void main(String[] args) throws Exception {
        var engine = new NashornScriptEngineFactory().getScriptEngine();
        engine.eval(Files.readString(Path.of(args[1])));
        ClassNode node = new ClassNode();
        try (var zip = new ZipFile(args[0])) {
            new ClassReader(zip.getInputStream(zip.getEntry("com/tacz/guns/entity/EntityKineticBullet.class"))).accept(node, 0);
        }
        engine.put("bulletClass", node);
        engine.eval("initializeCoreMod().project_y_tacz_player_hit_zones.transformer(bulletClass)");
        int calls = 0;
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call && call.owner.equals("com/example/examplemod/compat/tacz/TaczPlayerHitZones")) {
                    require(method.name.equals("onHitEntity"), "hook is limited to direct contact");
                    require(call.name.equals("capture"), "contact bridge");
                    require(call.desc.equals("(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/EntityHitResult;)V"), "bridge descriptor");
                    require(method.instructions.indexOf(call) == 2, "capture precedes damage/events/early returns");
                    calls++;
                }
            }
            if (method.instructions.size() > 0) new Analyzer<>(new BasicVerifier()).analyze(node.name, method);
        }
        require(calls == 1, "exactly one capture per contact");
        int size = node.methods.stream().mapToInt(m -> m.instructions.size()).sum();
        engine.eval("initializeCoreMod().project_y_tacz_player_hit_zones.transformer(bulletClass)");
        require(size == node.methods.stream().mapToInt(m -> m.instructions.size()).sum(), "transform is idempotent");
        System.out.println("TaczPlayerHitZonesTest OK: installed TaCZ contact hook verified, idempotent and before damage.");
    }
    private static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
