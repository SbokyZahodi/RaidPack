package com.projecty.coremod.test;

import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;

/** Real scene lifecycle and close-bytecode contract; no client, GUI, GLFW or GL is started. */
public final class PdaStowLifecycleTest {
    public static class Screen { }
    public static final class DeathScreen extends Screen { }
    public static final class QuickScreen extends Screen { }
    public static final class PdaScreen extends Screen {
        int released, rendered, deviceRendered;
        public void releasePresentation() { released++; }
        public void renderStowing(Graphics graphics) { rendered++; }
        public boolean renderDeviceInGuiPass(Graphics graphics) { deviceRendered++; return true; }
    }
    public static final class Graphics { }
    public static final class World { }
    public static class Entity { }
    public static final class Abilities { public boolean flying; }
    public static final class Player extends Entity {
        public double xo, zo;
        boolean alive = true;
        final Abilities abilities = new Abilities();
        public World level() { return Game.INSTANCE.level; }
        public boolean isAlive() { return alive; }
        public boolean isSpectator() { return false; }
        public double getX() { return .1; }
        public double getZ() { return 0; }
        public boolean onGround() { return true; }
        public boolean isPassenger() { return false; }
        public boolean isInWater() { return false; }
        public boolean isCrouching() { return false; }
        public boolean onClimbable() { return false; }
        public Abilities getAbilities() { return abilities; }
    }
    public static final class LadderClimb {
        public static boolean isLocalClimbing() { return false; }
    }
    public static final class Camera { public boolean isFirstPerson() { return true; } }
    public static final class Options {
        public boolean hideGui;
        public Camera getCameraType() { return new Camera(); }
    }
    public static final class Game {
        static final Game INSTANCE = new Game();
        public Player player = new Player();
        public World level = new World();
        public Screen screen;
        public Options options = new Options();
        boolean paused;
        public static Game getInstance() { return INSTANCE; }
        public boolean isPaused() { return paused; }
        public Entity getCameraEntity() { return player; }
        public void setScreen(Screen screen) { this.screen = screen; }
    }
    public enum Phase { START, END }
    public static final class Tick { public Phase phase = Phase.END; }
    public static final class Render {
        public Graphics getGuiGraphics() { return new Graphics(); }
    }

    public static void main(String[] args) throws Exception {
        Path classes = Path.of(args[0]);
        String owner = "com/raidpack/client/PdaDeviceScene";
        ClassNode rawScene = read(classes, owner);
        requireEventPriority(rawScene, "renderDevicePre",
                "(Lnet/minecraftforge/client/event/RenderGuiEvent$Pre;)V", "HIGHEST");
        ClassNode rawShader = read(classes, "com/raidpack/client/hudshader/HudShaderSystem");
        requireEventPriority(rawShader, "render",
                "(Lnet/minecraftforge/client/event/RenderGuiEvent$Pre;)V", "HIGH");
        verifyScreenPredicates(classes);

        ClassNode node = read(classes, owner);
        node.methods.removeIf(m -> !Set.of("<clinit>", "resetOwner", "screenOpened", "ownsHands", "useDevice",
                "isClimbingLadder", "beginStow", "retains", "releaseStowing", "consumeRenderedInGuiPass",
                "onRenderTick", "renderDevicePre", "screenDetached", "tick").contains(m.name));
        node.methods.stream().filter(m -> !m.name.equals("<clinit>"))
                .forEach(m -> m.access = Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC);
        node.fields.forEach(f -> f.access = Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC);
        node.visibleAnnotations = node.invisibleAnnotations = null;
        node.innerClasses.clear();
        Map<String, String> mapping = new HashMap<>();
        mapping.put(owner, "com/projecty/coremod/test/PdaStowSceneProbe");
        bind(mapping, "com/raidpack/client/ProjectYPdaScreen", PdaScreen.class);
        bind(mapping, "com/raidpack/movement/ladder/LadderClimbClient", LadderClimb.class);
        bind(mapping, "net/minecraft/client/Minecraft", Game.class);
        bind(mapping, "net/minecraft/client/player/LocalPlayer", Player.class);
        bind(mapping, "net/minecraft/world/entity/Entity", Entity.class);
        bind(mapping, "net/minecraft/world/entity/player/Abilities", Abilities.class);
        bind(mapping, "net/minecraft/client/multiplayer/ClientLevel", World.class);
        bind(mapping, "net/minecraft/world/level/Level", World.class);
        bind(mapping, "net/minecraft/client/gui/screens/Screen", Screen.class);
        bind(mapping, "net/minecraft/client/gui/GuiGraphics", Graphics.class);
        bind(mapping, "net/minecraft/client/Options", Options.class);
        bind(mapping, "net/minecraft/client/CameraType", Camera.class);
        bind(mapping, "net/minecraftforge/event/TickEvent", Tick.class);
        bind(mapping, "net/minecraftforge/event/TickEvent$ClientTickEvent", Tick.class);
        bind(mapping, "net/minecraftforge/event/TickEvent$RenderTickEvent", Tick.class);
        bind(mapping, "net/minecraftforge/event/TickEvent$Phase", Phase.class);
        bind(mapping, "net/minecraftforge/client/event/RenderGuiEvent", Render.class);
        bind(mapping, "net/minecraftforge/client/event/RenderGuiEvent$Pre", Render.class);
        ClassWriter writer = new ClassWriter(0);
        node.accept(new ClassRemapper(writer, new SimpleRemapper(mapping)));
        byte[] bytes = writer.toByteArray();
        try (var loader = new URLClassLoader(new URL[]{classes.toUri().toURL()}, PdaStowLifecycleTest.class.getClassLoader()) {
            Class<?> defineProbe() { return defineClass(null, bytes, 0, bytes.length); }
        }) {
            Class<?> scene = loader.defineProbe();
            Method opened = scene.getMethod("screenOpened");
            Method begin = scene.getMethod("beginStow", PdaScreen.class);
            Method retained = scene.getMethod("retains", PdaScreen.class);
            Method tick = scene.getMethod("tick", Tick.class);
            Method render = scene.getMethod("renderDevicePre", Render.class);
            Method consumeRendered = scene.getMethod("consumeRenderedInGuiPass", PdaScreen.class);
            Method renderTick = scene.getMethod("onRenderTick", Tick.class);
            Object motion = scene.getField("MOTION").get(null);
            Method motionTick = motion.getClass().getMethod("tick");
            Method reset = motion.getClass().getMethod("reset");
            scene.getField("lastPartial").setFloat(null, .37F);
            Game game = Game.INSTANCE;

            // Active first-person PDA renders in RenderGuiEvent.Pre before HUD shaders and deduplicates Screen.render.
            reset.invoke(motion);
            game.player = new Player(); game.level = new World(); game.paused = false; game.options.hideGui = false;
            PdaScreen activeScreen = new PdaScreen();
            game.screen = activeScreen;
            opened.invoke(null);
            render.invoke(null, new Render());
            require(activeScreen.deviceRendered == 1 && activeScreen.rendered == 0,
                    "Open 3D PDA must render in RenderGuiEvent.Pre before HUD shaders and overlays");
            require((boolean) consumeRendered.invoke(null, activeScreen),
                    "Screen.render must see that the 3D PDA was already drawn in RenderGuiEvent.Pre");
            require(!(boolean) consumeRendered.invoke(null, activeScreen),
                    "Deduplication flag must be consumed once per frame");
            render.invoke(null, new Render());
            Tick startTick = new Tick();
            startTick.phase = Phase.START;
            renderTick.invoke(null, startTick);
            require(!(boolean) consumeRendered.invoke(null, activeScreen),
                    "New frame start must clear any unconsumed GUI-pass render flag");
            game.options.hideGui = true;
            render.invoke(null, new Render());
            require(activeScreen.deviceRendered == 2 && !(boolean) consumeRendered.invoke(null, activeScreen),
                    "Hidden GUI (F1) must skip RenderGuiEvent.Pre so Screen.render handles the device");
            game.options.hideGui = false;

            for (int interruption = 0; interruption < 4; interruption++) {
                reset.invoke(motion);
                game.player = new Player(); game.level = new World(); game.paused = false; game.options.hideGui = false;
                PdaScreen screen = new PdaScreen();
                game.screen = screen;
                opened.invoke(null);
                for (int i = 0; i < 14; i++) motionTick.invoke(motion);
                begin.invoke(null, screen);
                game.setScreen(null); // Actual screen close contract is checked below.
                require((boolean) retained.invoke(null, screen), "Close must retain presentation before Screen.removed");
                render.invoke(null, new Render());
                require(screen.rendered == 1 && screen.released == 0,
                        "Stow must render after the GUI releases the camera, keeping its resources alive");
                if (interruption == 1) { game.screen = new Screen(); game.paused = true; }
                if (interruption == 2) { game.player = new Player(); game.level = new World(); }
                if (interruption == 3) game.player.alive = false;
                for (int i = 0; i < (interruption == 0 ? 14 : 1); i++) tick.invoke(null, new Tick());
                require(screen.released == 1 && !(boolean) retained.invoke(null, screen),
                        "Completion, paused foreign GUI, owner/world change and death release exactly once: " + interruption);
                render.invoke(null, new Render());
                require(screen.rendered == 1, "A released tail must never render again");
                if (interruption == 1) require(game.screen != null, "Cleanup must preserve the replacement GUI");
                tick.invoke(null, new Tick());
                require(screen.released == 1, "Cleanup must be idempotent");
            }
        }
        ClassNode screen = read(classes, "com/raidpack/client/ProjectYPdaScreen");
        var close = screen.methods.stream().filter(m -> m.name.equals("onClose")).findFirst().orElseThrow();
        int retainAt = -1, closeAt = -1;
        for (int i = 0; i < close.instructions.size(); i++) {
            if (close.instructions.get(i) instanceof MethodInsnNode call) {
                if (call.owner.equals(owner) && call.name.equals("beginStow")) retainAt = i;
                if (call.owner.equals("net/minecraft/client/Minecraft") && call.name.equals("setScreen")
                        && call.getPrevious().getOpcode() == Opcodes.ACONST_NULL) closeAt = i;
            }
        }
        require(retainAt >= 0 && closeAt > retainAt, "Real onClose must retain the tail then immediately close the GUI");
        var screenRender = screen.methods.stream().filter(m -> m.name.equals("render")).findFirst().orElseThrow();
        boolean checksDedup = false;
        for (int i = 0; i < screenRender.instructions.size(); i++) {
            if (screenRender.instructions.get(i) instanceof MethodInsnNode call
                    && call.owner.equals(owner) && call.name.equals("consumeRenderedInGuiPass")) {
                checksDedup = true;
                break;
            }
        }
        require(checksDedup, "ProjectYPdaScreen.render must skip duplicate drawing after RenderGuiEvent.Pre");
        System.out.println("PDA stow & render order: pre-HUD 3D PDA ordering, HUD shader/ring screen gates, deduplication, immediate GUI-close contract and stow cleanup passed; no game, GUI or native mouse started.");
    }

    private static void requireEventPriority(ClassNode node, String methodName, String desc, String expectedPriority) {
        var method = node.methods.stream()
                .filter(m -> m.name.equals(methodName) && m.desc.equals(desc))
                .findFirst().orElseThrow(() -> new AssertionError("Missing event handler " + node.name + "." + methodName + desc));
        require(method.visibleAnnotations != null, "Missing @SubscribeEvent on " + node.name + "." + methodName);
        for (var ann : method.visibleAnnotations) {
            if (!"Lnet/minecraftforge/eventbus/api/SubscribeEvent;".equals(ann.desc)) continue;
            if (ann.values != null) {
                for (int i = 0; i + 1 < ann.values.size(); i += 2) {
                    if ("priority".equals(ann.values.get(i)) && ann.values.get(i + 1) instanceof String[] pair
                            && pair.length == 2 && expectedPriority.equals(pair[1])) {
                        return;
                    }
                }
            }
        }
        throw new AssertionError(node.name + "." + methodName + " must have @SubscribeEvent(priority = EventPriority." + expectedPriority + ")");
    }

    private static void verifyScreenPredicates(Path classes) throws Exception {
        Map<String, String> common = new HashMap<>();
        bind(common, "net/minecraft/client/gui/screens/Screen", Screen.class);
        bind(common, "com/raidpack/client/ProjectYPdaScreen", PdaScreen.class);
        bind(common, "com/raidpack/client/DeathSequenceScreen", DeathScreen.class);
        bind(common, "com/raidpack/client/QuickRadialScreen", QuickScreen.class);

        ClassNode shaderNode = read(classes, "com/raidpack/client/hudshader/HudShaderSystem");
        shaderNode.methods.removeIf(m -> !m.name.equals("allowsWorldEffectScreen"));
        shaderNode.fields.clear();
        shaderNode.visibleAnnotations = shaderNode.invisibleAnnotations = null;
        shaderNode.innerClasses.clear();
        Map<String, String> shaderMap = new HashMap<>(common);
        shaderMap.put("com/raidpack/client/hudshader/HudShaderSystem", "com/projecty/coremod/test/HudShaderGateProbe");
        ClassWriter sw = new ClassWriter(0);
        shaderNode.accept(new ClassRemapper(sw, new SimpleRemapper(shaderMap)));

        ClassNode hudNode = read(classes, "com/raidpack/client/StalkerHud");
        hudNode.methods.removeIf(m -> !m.name.equals("isHudAllowedForScreen"));
        hudNode.methods.forEach(m -> m.access = Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC);
        hudNode.fields.clear();
        hudNode.visibleAnnotations = hudNode.invisibleAnnotations = null;
        hudNode.innerClasses.clear();
        Map<String, String> hudMap = new HashMap<>(common);
        hudMap.put("com/raidpack/client/StalkerHud", "com/projecty/coremod/test/StalkerHudGateProbe");
        ClassWriter hw = new ClassWriter(0);
        hudNode.accept(new ClassRemapper(hw, new SimpleRemapper(hudMap)));

        byte[] shaderBytes = sw.toByteArray();
        byte[] hudBytes = hw.toByteArray();
        try (var loader = new URLClassLoader(new URL[]{classes.toUri().toURL()}, PdaStowLifecycleTest.class.getClassLoader()) {
            Class<?> define(byte[] data) { return defineClass(null, data, 0, data.length); }
        }) {
            Method allowsShader = loader.define(shaderBytes).getMethod("allowsWorldEffectScreen", Screen.class, boolean.class);
            require((boolean) allowsShader.invoke(null, null, false), "World shaders must run with no open screen");
            require((boolean) allowsShader.invoke(null, new DeathScreen(), false), "World shaders must run during death sequence");
            require((boolean) allowsShader.invoke(null, new PdaScreen(), true), "World shaders must run over first-person 3D PDA");
            require(!(boolean) allowsShader.invoke(null, new PdaScreen(), false), "World shaders stay off for flat third-person PDA");
            require(!(boolean) allowsShader.invoke(null, new Screen(), true), "World shaders stay off for unrelated screens");

            Method allowsHud = loader.define(hudBytes).getMethod("isHudAllowedForScreen", Screen.class);
            require((boolean) allowsHud.invoke(null, new Object[]{null}), "Field HUD must render with no screen");
            require((boolean) allowsHud.invoke(null, new QuickScreen()), "Field HUD must render with quick radial");
            require((boolean) allowsHud.invoke(null, new PdaScreen()), "Field HUD contamination rings must stay visible with PDA");
            require(!(boolean) allowsHud.invoke(null, new Screen()), "Field HUD stays hidden on unrelated screens");
        }
    }

    private static ClassNode read(Path classes, String owner) throws Exception {
        ClassNode node = new ClassNode();
        new ClassReader(Files.readAllBytes(classes.resolve(owner + ".class"))).accept(node, 0);
        return node;
    }
    private static void bind(Map<String, String> mapping, String name, Class<?> fixture) {
        mapping.put(name, Type.getInternalName(fixture));
    }
    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
