package com.projecty.coremod.test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.zip.ZipFile;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;
import org.openjdk.nashorn.api.scripting.NashornScriptEngineFactory;

/** Exercises the TaCZ HUD version stripping coremod on installed TaCZ bytecode. */
public final class TaczHudVersionTest {
    private static final String TARGET = "com/tacz/guns/client/gui/overlay/GunHudOverlay";
    private static final String RENDER_DESC =
            "(Lnet/minecraftforge/client/gui/overlay/ForgeGui;Lnet/minecraft/client/gui/GuiGraphics;FII)V";

    public static void main(String[] args) throws Exception {
        var versionEngine = new NashornScriptEngineFactory().getScriptEngine();
        versionEngine.eval(Files.readString(Path.of(args[1])));
        var refitEngine = new NashornScriptEngineFactory().getScriptEngine();
        refitEngine.eval(Files.readString(Path.of(args[2])));

        byte[] raw;
        try (var zip = new ZipFile(args[0])) {
            var entry = zip.getEntry(TARGET + ".class");
            require(entry != null, "missing " + TARGET);
            raw = zip.getInputStream(entry).readAllBytes();
        }

        ClassNode original = read(raw);
        MethodNode origRender = findRender(original);
        require(calls(origRender, "net/minecraft/SharedConstants", "m_183709_") == 1,
                "expected SharedConstants version lookup before transform");
        require(calls(origRender, "net/minecraftforge/forgespi/language/IModFileInfo", "versionString") == 1,
                "expected TaCZ version lookup before transform");
        require(calls(origRender, "net/minecraft/client/gui/GuiGraphics", "m_280488_") == 1,
                "expected version drawString before transform");
        int origPush = calls(origRender, "com/mojang/blaze3d/vertex/PoseStack", "m_85836_");
        int origPop = calls(origRender, "com/mojang/blaze3d/vertex/PoseStack", "m_85849_");
        require(origPush == 3 && origPop == 3, "expected balanced 3 push/pop pairs before transform");

        // Standalone transform + idempotency
        ClassNode patched = read(raw);
        versionEngine.put("targetClass", patched);
        String applyVersion = "initializeCoreMod().project_y_tacz_hide_hud_version.transformer(targetClass)";
        versionEngine.eval(applyVersion);
        assertStripped(patched);
        byte[] firstBytes = verifyAndWrite(patched);

        versionEngine.eval(applyVersion);
        byte[] secondBytes = verifyAndWrite(patched);
        require(Arrays.equals(firstBytes, secondBytes), "Transform must be idempotent");

        // Compatibility with project_y_ammo_counter in both orders
        for (boolean versionFirst : new boolean[]{true, false}) {
            ClassNode combined = read(raw);
            versionEngine.put("targetClass", combined);
            refitEngine.put("targetClass", combined);
            String applyRefit = "initializeCoreMod().project_y_ammo_counter.transformer(targetClass)";
            if (versionFirst) {
                versionEngine.eval(applyVersion);
                refitEngine.eval(applyRefit);
            } else {
                refitEngine.eval(applyRefit);
                versionEngine.eval(applyVersion);
            }
            assertStripped(combined);
            require(calls(combined, "com/raidpack/compat/tacz/TaczAmmoInventory", "slotCount") == 1
                            && calls(combined, "com/raidpack/compat/tacz/TaczAmmoInventory", "backpackStack") == 1,
                    "ammo backpack counter transform must remain intact");
            verifyAndWrite(combined);
        }

        System.out.println("TaCZ HUD version strip: bytecode verified, idempotent, compatible with ammo counter.");
    }

    private static void assertStripped(ClassNode node) {
        MethodNode render = findRender(node);
        require(calls(render, "net/minecraft/SharedConstants", "m_183709_") == 0,
                "Minecraft version lookup must be removed");
        require(calls(render, "net/minecraftforge/fml/ModList", "getModFileById") == 0,
                "TaCZ mod lookup must be removed");
        require(calls(render, "net/minecraftforge/forgespi/language/IModFileInfo", "versionString") == 0,
                "TaCZ version string lookup must be removed");
        require(calls(render, "java/lang/String", "format") == 0,
                "Version string formatting must be removed");
        require(calls(render, "net/minecraft/client/gui/GuiGraphics", "m_280488_") == 0,
                "Version drawString call must be removed");
        require(calls(render, "net/minecraft/client/gui/GuiGraphics", "drawString") == 2,
                "Current and reserve ammo strings must remain");
        require(calls(render, "net/minecraft/client/gui/GuiGraphics", "m_280163_") == 2,
                "Weapon silhouette and fire mode icons must remain");
        require(calls(render, "net/minecraft/client/gui/GuiGraphics", "m_280509_") == 1,
                "HUD divider line must remain");
        require(calls(render, "com/mojang/blaze3d/vertex/PoseStack", "m_85836_") == 2
                        && calls(render, "com/mojang/blaze3d/vertex/PoseStack", "m_85849_") == 2,
                "Remaining push/pop pairs must stay balanced");
    }

    private static MethodNode findRender(ClassNode node) {
        for (MethodNode method : node.methods) {
            if (method.name.equals("render") && method.desc.equals(RENDER_DESC)) {
                return method;
            }
        }
        throw new AssertionError("GunHudOverlay.render not found");
    }

    private static ClassNode read(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static byte[] verifyAndWrite(ClassNode node) throws Exception {
        for (MethodNode method : node.methods) {
            if (method.instructions.size() > 0) {
                new Analyzer<>(new BasicVerifier()).analyze(node.name, method);
            }
        }
        ClassWriter writer = new ClassWriter(0);
        node.accept(writer);
        return writer.toByteArray();
    }

    private static int calls(ClassNode node, String owner, String name) {
        int count = 0;
        for (MethodNode method : node.methods) {
            count += calls(method, owner, name);
        }
        return count;
    }

    private static int calls(MethodNode method, String owner, String name) {
        int count = 0;
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call && call.owner.equals(owner) && call.name.equals(name)) {
                count++;
            }
        }
        return count;
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
