package com.projecty.earlyagent.test;

import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import javax.imageio.ImageIO;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.IntInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;

import com.projecty.earlyagent.EarlyDisplayTransformer;

/**
 * Offline verification of the early-window patch against the real Forge
 * library bytes (no game launch needed).
 *
 * <p>Checks the complete transplanted renderer, exact Forge member signatures,
 * module visibility, and fallback on unsupported/already transformed classes.</p>
 */
public final class EarlyAgentSelfTest {
    private static final String RENDER_ELEMENT =
            "net/minecraftforge/fml/earlydisplay/RenderElement";
    private static final String EARLYDISPLAY = "net/minecraftforge/fml/earlydisplay/";

    private EarlyAgentSelfTest() {
    }

    public static void main(String[] args) throws Exception {
        try (InputStream backdrop = EarlyDisplayTransformer.class.getResourceAsStream(
                "/assets/projecty/early_loading_background.png")) {
            assertTrue(backdrop != null, "runtime backdrop included in agent resources");
            var image = ImageIO.read(backdrop);
            assertTrue(image != null && image.getWidth() >= 1280 && image.getHeight() >= 720,
                    "runtime PNG is readable at sufficient resolution");
        }
        for (Path jar : locateEarlyDisplayJars()) {
            verifyLibrary(jar);
        }
    }

    private static void verifyLibrary(Path jar) throws Exception {
        System.out.println("[early-agent-test] library: " + jar);
        Map<String, byte[]> classes = readAllClasses(jar);
        Path loader = Path.of(jar.toString().replace("fmlearlydisplay", "fmlloader"));
        assertTrue(Files.isRegularFile(loader), "matching fmlloader exists: " + loader);
        classes.putAll(readAllClasses(loader));
        Path lwjglRoot = Paths.get(System.getenv("APPDATA"), "PrismLauncher", "libraries", "org", "lwjgl");
        Path lwjglCore = lwjglRoot.resolve("lwjgl/3.3.1/lwjgl-3.3.1.jar");
        Path lwjglGl = lwjglRoot.resolve("lwjgl-opengl/3.3.1/lwjgl-opengl-3.3.1.jar");
        classes.putAll(readAllClasses(lwjglCore));
        classes.putAll(readAllClasses(lwjglGl));
        byte[] original = classes.get(RENDER_ELEMENT + ".class");
        assertTrue(original != null, "RenderElement.class present in " + jar);

        byte[] patched = EarlyDisplayTransformer.transformRenderElement(original);
        assertTrue(patched != null, "transform applies to this Forge version");

        // Verify types/stacks without initializing Forge or making OpenGL calls.
        ClassNode patchedNode = readNode(patched);
        classes.put(RENDER_ELEMENT + ".class", patched);
        MethodNode logMessages = findMethod(patchedNode, "startupLogMessages",
                EarlyDisplayTransformer.STARTUP_LOG_MESSAGES_DESC);
        assertTrue(logMessages != null, "method startupLogMessages exists");
        assertEmptied(logMessages);
        assertAnalyzes(patchedNode, logMessages);

        MethodNode anvil = findMethod(patchedNode, "lambda$anvil$6",
                EarlyDisplayTransformer.LAMBDA_ANVIL_DESC);
        assertTrue(anvil != null, "method lambda$anvil$6 exists");
        assertEmptied(anvil);
        assertAnalyzes(patchedNode, anvil);

        Set<MethodNode> touched = new HashSet<>(Set.of(logMessages, anvil));
        for (MethodNode method : patchedNode.methods) {
            if (method.name.startsWith("projectY") || method.name.equals("startupProgressBars")) {
                touched.add(method);
                assertAnalyzes(patchedNode, method);
            }
        }
        MethodNode screen = findMethod(patchedNode, "projectYRender",
                EarlyDisplayTransformer.STARTUP_PROGRESS_DESC);
        assertTrue(screen != null, "full screen renderer transplanted");
        assertNoLoadingText(screen);
        assertTrue(patchedNode.methods.stream().anyMatch(m -> m.name.equals("projectYFeatheredArc")),
                "soft-edged amber geometry is included");
        MethodNode quad = patchedNode.methods.stream().filter(m -> m.name.equals("projectYQuad"))
                .findFirst().orElseThrow();
        boolean nativeQuad = false;
        for (AbstractInsnNode instruction : quad.instructions) {
            if (instruction instanceof MethodInsnNode call) {
                assertTrue(!call.name.equals("pos"), "quad corners are not manually reordered");
                if (call.owner.equals(EARLYDISPLAY + "QuadHelper") && call.name.equals("loadQuad")) {
                    nativeQuad = true;
                }
            }
        }
        assertTrue(nativeQuad, "Forge's indexed quad order prevents diagonal holes");
        assertTrue(touched.size() >= 9, "renderer helpers included in verification");
        for (String name : List.of("memoryInfo", "lambda$squir$5", "lambda$forgeVersionOverlay$4",
                "lambda$mojang$2")) {
            MethodNode overlay = patchedNode.methods.stream().filter(m -> m.name.equals(name))
                    .findFirst().orElseThrow();
            assertEmptied(overlay);
            assertAnalyzes(patchedNode, overlay);
            touched.add(overlay);
        }

        assertNoHelperReference(patchedNode);
        auditPatchedLinkage(classes, patchedNode, touched);
        // Resolve/verify all methods in a fresh JVM classloader, without initializing
        // RenderElement, constructing UI objects or invoking a renderer.
        try (URLClassLoader verifier = new URLClassLoader(
                new URL[] {jar.toUri().toURL(), loader.toUri().toURL(),
                        lwjglCore.toUri().toURL(), lwjglGl.toUri().toURL()}, null) {
            @Override
            protected Class<?> findClass(String name) throws ClassNotFoundException {
                if (name.equals(RENDER_ELEMENT.replace('/', '.'))) {
                    return defineClass(name, patched, 0, patched.length);
                }
                return super.findClass(name);
            }
        }) {
            Class<?> verified = Class.forName(RENDER_ELEMENT.replace('/', '.'), false, verifier);
            assertTrue(verified.getDeclaredMethods().length == patchedNode.methods.size() - 2,
                    "JVM verifies the complete class without initialization");
            // Pure integer packing only: no renderer or OpenGL call is invoked.
            var colour = verified.getDeclaredMethod("projectYColour", int.class, int.class);
            colour.setAccessible(true);
            assertTrue((int) colour.invoke(null, 0xE7B675, 255) == 0xFF75B6E7,
                    "amber follows Forge's ABGR packing, not blue ARGB");
            assertTrue((int) colour.invoke(null, 0x080D0E, 64) == 0x400E0D08,
                    "background and fade alpha keep correct channels");
            var clamp = verified.getDeclaredMethod("projectYClamp01", double.class);
            clamp.setAccessible(true);
            assertTrue((double) clamp.invoke(null, -1.0) == 0.0
                    && (double) clamp.invoke(null, 0.5) == 0.5
                    && (double) clamp.invoke(null, 2.0) == 1.0,
                    "feather ramp saturates outside the soft edge");
            var quality = verified.getDeclaredMethod("projectYFramebufferScale", int.class, int.class);
            quality.setAccessible(true);
            for (int[] size : new int[][] {{854, 480, 3}, {1920, 1080, 3},
                    {2560, 1440, 3}, {3840, 2160, 4}, {7680, 4320, 4}}) {
                assertTrue((int) quality.invoke(null, size[0], size[1]) == size[2],
                        "framebuffer resolution is bounded and covers " + size[0] + "x" + size[1]);
            }
        }
        byte[] windowPatched = EarlyDisplayTransformer.transformDisplayWindow(classes.get(
                EarlyDisplayTransformer.DISPLAY_WINDOW + ".class"));
        assertTrue(windowPatched != null, "DisplayWindow cleanup patch applies");
        ClassNode window = readNode(windowPatched);
        MethodNode cleanup = findMethod(window, "projectYClose", "()V");
        assertTrue(cleanup != null, "texture lifecycle helper included");
        assertAnalyzes(window, cleanup);
        assertAnalyzes(window, findMethod(window, "projectYFramebufferScale", "(II)I"));
        MethodNode init = findMethod(window, "initRender", "(Ljava/lang/String;Ljava/lang/String;)V");
        assertAnalyzes(window, init);
        assertTrue(init.instructions.getFirst().getOpcode() == Opcodes.ALOAD,
                "framebuffer quality is configured before renderer initialization");
        assertNoHelperReference(window);
        assertTrue(EarlyDisplayTransformer.transformDisplayWindow(windowPatched) == null,
                "cleanup injection is idempotent");
        MethodNode close = findMethod(window, "close", "()V");
        assertTrue(close.instructions.getFirst() instanceof MethodInsnNode call
                && call.owner.equals(window.name) && call.name.equals("projectYClose"),
                "textures are released before Forge destroys the rendering context");
        assertTrue(EarlyDisplayTransformer.transformRenderElement(patched) == null,
                "already patched classes remain untouched");
        ClassNode incompatible = readNode(original);
        incompatible.methods.removeIf(m -> m.name.equals("memoryInfo"));
        ClassWriter writer = new ClassWriter(0);
        incompatible.accept(writer);
        assertTrue(EarlyDisplayTransformer.transformRenderElement(writer.toByteArray()) == null,
                "missing overlay leaves entire class untouched");
        assertTrue(EarlyDisplayTransformer.transformRenderElement(classes.get(EARLYDISPLAY + "SimpleFont.class")) == null,
                "unrelated class remains untouched");

        byte[] framebufferOriginal = classes.get(EarlyDisplayTransformer.EARLY_FRAMEBUFFER + ".class");
        byte[] framebufferPatched = EarlyDisplayTransformer.transformFramebuffer(framebufferOriginal);
        assertTrue(framebufferPatched != null, "early framebuffer quality patch applies");
        ClassNode framebuffer = readNode(framebufferPatched);
        for (MethodNode method : framebuffer.methods) {
            if (method.name.equals("<init>") || method.name.equals("draw")) {
                assertAnalyzes(framebuffer, method);
                assertSmoothFilters(method);
            }
        }
        MethodNode draw = findMethod(framebuffer, "draw", "(II)V");
        assertScaleCalls(draw, 2);
        assertTrue(EarlyDisplayTransformer.transformFramebuffer(framebufferPatched) == null,
                "framebuffer quality injection is idempotent");

        Path universal = Path.of(jar.toString().replace("fmlearlydisplay", "forge")
                .replace(".jar", "-universal.jar"));
        assertTrue(Files.isRegularFile(universal), "matching Forge universal exists: " + universal);
        byte[] overlayOriginal;
        try (ZipFile zip = new ZipFile(universal.toFile());
                InputStream input = zip.getInputStream(zip.getEntry(
                        EarlyDisplayTransformer.LOADING_OVERLAY + ".class"))) {
            overlayOriginal = input.readAllBytes();
        }
        byte[] overlayPatched = EarlyDisplayTransformer.transformLoadingOverlay(overlayOriginal);
        assertTrue(overlayPatched != null, "resource-loading handoff quality patch applies");
        ClassNode overlay = readNode(overlayPatched);
        MethodNode render = overlay.methods.stream()
                .filter(m -> m.desc.equals("(Lnet/minecraft/client/gui/GuiGraphics;IIF)V"))
                .findFirst().orElseThrow();
        assertAnalyzes(overlay, render);
        assertSmoothFilters(render);
        assertScaleCalls(render, 0);
        assertTrue(EarlyDisplayTransformer.transformLoadingOverlay(overlayPatched) == null,
                "handoff quality injection is idempotent");

        System.out.println("[early-agent-test] OK: renderer and both presentation stages verify, linkage sound, fallback intact");
    }

    private static void assertScaleCalls(MethodNode method, int expected) {
        int scaleCalls = 0;
        for (AbstractInsnNode instruction : method.instructions) {
            if (instruction instanceof MethodInsnNode call
                    && call.owner.equals(RENDER_ELEMENT + "$DisplayContext") && call.name.equals("scale")) {
                scaleCalls++;
            }
        }
        assertTrue(scaleCalls == expected,
                method.name + " retains source texture dimensions without magnifying the screen layout");
    }

    private static void assertSmoothFilters(MethodNode method) {
        int linearFilters = 0;
        for (AbstractInsnNode instruction : method.instructions) {
            if (!(instruction instanceof MethodInsnNode call) || !call.owner.startsWith("org/lwjgl/opengl/")
                    || !(call.name.equals("glTexParameterIi") || call.name.equals("glTexParameteri")
                            || call.name.equals("glBlitFramebuffer"))) continue;
            AbstractInsnNode value = call.getPrevious();
            while (value != null && value.getOpcode() < 0) value = value.getPrevious();
            int number = value instanceof IntInsnNode integer ? integer.operand
                    : value instanceof LdcInsnNode constant && constant.cst instanceof Integer integer ? integer : -1;
            assertTrue(number != 9728, method.name + " never re-enables nearest-neighbor sampling");
            if (number == 9729) linearFilters++;
        }
        assertTrue(linearFilters == (method.name.equals("draw") ? 1 : 2),
                method.name + " uses linear sampling for every framebuffer presentation path");
    }

    private static void assertNoLoadingText(MethodNode method) {
        Set<String> strings = new HashSet<>();
        int textCalls = 0;
        for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null;
                insn = insn.getNext()) {
            if (insn instanceof LdcInsnNode ldc && ldc.cst instanceof String text) {
                strings.add(text);
            } else if (insn instanceof MethodInsnNode call
                    && call.name.equals("projectYText")) {
                textCalls++;
                assertTrue(call.owner.equals(RENDER_ELEMENT), "text helper is module-local");
            }
        }
        assertTrue(!strings.contains(EarlyDisplayTransformer.BRAND_TITLE)
                && !strings.contains(EarlyDisplayTransformer.BRAND_SUB),
                "decorative branding is absent from the loading screen");
        assertTrue(!strings.contains("LOADING") && !strings.contains("ЗАГРУЗКА") && textCalls == 0,
                "loading indicator shows no text at all");
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call && call.owner.endsWith("/ProgressMeter")) {
                assertTrue(!call.name.equals("label") && !call.name.equals("name"),
                        "technical Forge stage names are not exposed to the player");
            }
        }
    }

    private static void assertEmptied(MethodNode method) {
        List<AbstractInsnNode> code = new ArrayList<>();
        for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null;
                insn = insn.getNext()) {
            if (insn.getOpcode() >= 0) {
                code.add(insn);
            }
        }
        assertTrue(code.size() == 1 && code.get(0).getOpcode() == Opcodes.RETURN,
                method.name + " renders nothing");
    }

    private static void assertNoHelperReference(ClassNode node) {
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null;
                    insn = insn.getNext()) {
                String owner = null;
                if (insn instanceof MethodInsnNode call) {
                    owner = call.owner;
                } else if (insn instanceof FieldInsnNode field) {
                    owner = field.owner;
                } else if (insn instanceof TypeInsnNode type) {
                    owner = type.desc;
                }
                assertTrue(owner == null || !(owner.startsWith("com/projecty/")
                        || owner.equals(EARLYDISPLAY + "ProjectYBrand")),
                        "no reference to an external agent helper in " + method.name);
            }
        }
    }

    /**
     * Every early-display member touched by the patched methods must exist in
     * the real jar with an exactly matching descriptor. Anything else (JDK,
     * other Forge modules) keeps its vanilla linkage, which this Forge
     * version already guarantees.
     */
    private static void auditPatchedLinkage(Map<String, byte[]> realClasses, ClassNode patched,
            Set<MethodNode> patchedMethods) {
        Map<String, ClassNode> nodes = new HashMap<>();
        for (Map.Entry<String, byte[]> entry : realClasses.entrySet()) {
            nodes.put(entry.getKey(), readNode(entry.getValue()));
        }
        List<String> problems = new ArrayList<>();
        for (MethodNode method : patched.methods) {
            if (!patchedMethods.contains(method)) {
                continue;
            }
            for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null;
                    insn = insn.getNext()) {
                if (insn instanceof MethodInsnNode call) {
                    if (call.owner.startsWith("net/minecraftforge/") || call.owner.startsWith("org/lwjgl/")) {
                        if (!methodExists(nodes, call.owner + ".class", call.name, call.desc)) {
                            problems.add("missing method " + call.owner + "." + call.name
                                    + call.desc);
                        }
                    }
                } else if (insn instanceof FieldInsnNode field) {
                    if (field.owner.startsWith("net/minecraftforge/")) {
                        if (!fieldExists(nodes, field.owner + ".class", field.name, field.desc)) {
                            problems.add("missing field " + field.owner + "." + field.name
                                    + " " + field.desc);
                        }
                    }
                } else if (insn instanceof TypeInsnNode type) {
                    if (type.desc.startsWith("net/minecraftforge/")) {
                        String key = type.desc + ".class";
                        if (!nodes.containsKey(key)) {
                            problems.add("missing type " + type.desc);
                        }
                    }
                }
            }
        }
        assertTrue(problems.isEmpty(), "renderer linkage sound, problems: " + problems);
    }

    private static List<Path> locateEarlyDisplayJars() throws Exception {
        String appData = System.getenv("APPDATA");
        List<Path> candidates = new ArrayList<>();
        if (appData != null) {
            Path installed = Paths.get(appData, "PrismLauncher", "libraries",
                    "net", "minecraftforge", "fmlearlydisplay");
            if (Files.isDirectory(installed)) {
                try (var stream = Files.walk(installed, 3)) {
                    stream.filter(p -> p.getFileName().toString().matches("fmlearlydisplay-1\\.20\\.1-47\\.4\\..*\\.jar"))
                            .sorted().forEach(candidates::add);
                }
            }
        }
        String userHome = System.getProperty("user.home");
        Path gradleCache = Paths.get(userHome, ".gradle", "caches", "forge_gradle",
                "maven_downloader", "net", "minecraftforge", "fmlearlydisplay");
        if (candidates.isEmpty() && Files.isDirectory(gradleCache)) {
            try (var stream = Files.walk(gradleCache, 4)) {
                stream.filter(p -> p.getFileName().toString().endsWith(".jar")
                        && !p.getFileName().toString().contains("sources"))
                        .sorted()
                        .forEach(candidates::add);
            }
        }
        if (!candidates.isEmpty()) return candidates;
        throw new IllegalStateException(
                "fmlearlydisplay jar not found; checked " + candidates);
    }

    private static Map<String, byte[]> readAllClasses(Path jar) throws Exception {
        Map<String, byte[]> result = new HashMap<>();
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            var entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (entry.getName().endsWith(".class")) {
                    try (InputStream in = zip.getInputStream(entry)) {
                        result.put(entry.getName(), in.readAllBytes());
                    }
                }
            }
        }
        return result;
    }

    private static ClassNode readNode(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static void assertAnalyzes(ClassNode node, MethodNode target) {
        try {
            new Analyzer<>(new BasicVerifier()).analyze(node.name, target);
        } catch (Exception error) {
            throw new IllegalStateException(
                    "SELF-TEST FAILED: " + target.name + " does not analyze: " + error.getMessage());
        }
    }

    private static MethodNode findMethod(ClassNode node, String name, String desc) {
        for (MethodNode method : node.methods) {
            if (method.name.equals(name) && method.desc.equals(desc)) {
                return method;
            }
        }
        return null;
    }

    private static boolean methodExists(Map<String, ClassNode> nodes, String key, String name,
            String desc) {
        ClassNode node = nodes.get(key);
        if (node == null) {
            return false;
        }
        for (MethodNode method : node.methods) {
            if (method.name.equals(name) && method.desc.equals(desc)) {
                return true;
            }
        }
        return node.superName != null && methodExists(nodes, node.superName + ".class", name, desc);
    }

    private static boolean fieldExists(Map<String, ClassNode> nodes, String key, String name,
            String desc) {
        ClassNode node = nodes.get(key);
        if (node == null) {
            return false;
        }
        for (var field : node.fields) {
            if (field.name.equals(name) && field.desc.equals(desc)) {
                return true;
            }
        }
        return false;
    }

    private static void assertTrue(boolean condition, String message) {
        if (!condition) {
            throw new IllegalStateException("SELF-TEST FAILED: " + message);
        }
    }
}
