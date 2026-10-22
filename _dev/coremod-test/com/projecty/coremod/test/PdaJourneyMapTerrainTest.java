package com.projecty.coremod.test;

import java.awt.geom.Rectangle2D;
import java.awt.geom.Point2D;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.jar.JarFile;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Type;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

/** Executes the production adapter with renderer fixtures, without a game, UI, GLFW or GL context. */
public final class PdaJourneyMapTerrainTest {
    private static Object nativeProjection;
    private static java.lang.reflect.Method projectNative;
    private static int[] pane = {140, 128, 778, 302};
    public enum Ui { Fullscreen }
    public static final class Dimension { }
    public record View(double centerX, double centerZ, double scale, int width, int height) { }
    public interface Terrain {
        View render(Graphics graphics, Dimension dimension, View view, int left, int top);
        void close();
    }
    public static final class MapType {
        static boolean allowed = true;
        public final Dimension dimension;
        MapType(Dimension dimension) { this.dimension = dimension; }
        public static MapType day(Dimension dimension) { return new MapType(dimension); }
        public boolean isAllowed() { return allowed; }
    }
    public static class State {
        public File getWorldDir() { throw new AssertionError("Missing isolated world context"); }
        public MapType getMapType() { throw new AssertionError("Missing isolated map type"); }
        public Dimension getDimension() { throw new AssertionError("Missing isolated dimension"); }
    }
    public static class Renderer {
        static Renderer last;
        static boolean failRender;
        State state;
        Rectangle2D.Double bounds;
        double x, z;
        int zoom, updates, renders, clears, refreshes;
        public Renderer(Ui context) { require(context == Ui.Fullscreen, "Native map context"); last = this; }
        public void setContext(State value) { state = value; }
        public void setViewPortBounds(Rectangle2D.Double value) { bounds = value; }
        public boolean setZoom(double value) { zoom = (int) value; return true; }
        public boolean center(File directory, MapType type, double x, double z, int zoom) {
            require(directory.equals(state.getWorldDir()), "The current JourneyMap world must be used");
            require(type.dimension == state.getDimension(), "Map context must retain its dimension");
            this.x = Math.floor(x * zoom / 512) * 512 / zoom;
            this.z = Math.floor(z * zoom / 512) * 512 / zoom;
            return true;
        }
        public void updateTiles(MapType type, int zoom, boolean refresh) {
            if (refresh) {
                require(updates == 0, "The native file index must bootstrap once, not refresh on every frame");
                refreshes++;
            }
            require(state.getMapType().dimension == type.dimension, "Tiles must match the owned map state");
            updates++;
        }
        public void render(Graphics graphics, Buffers.Source buffers, double dx, double dy, float alpha, boolean grid) {
            require(updates > renders, "Native tiles must update before drawing");
            require(refreshes == 1, "An uninitialized native file index would leave the terrain blank");
            require(graphics.pose.depth == 1, "The native map must draw inside its pane transform");
            for (double[] delta : new double[][]{{0, 0}, {-300, -120}, {300, 120}}) {
                Point2D.Double point = nativePixel(this, x + delta[0] * 512 / zoom, z + delta[1] * 512 / zoom);
                near(graphics.pose.x + point.x, pane[0] + pane[2] * .5 + delta[0], "Native terrain/marker X alignment");
                near(graphics.pose.y + point.y, pane[1] + pane[3] * .5 + delta[1], "Native terrain/marker Y alignment");
            }
            near(graphics.pose.z, 1, "Terrain must be above the opaque Modern UI background");
            require(alpha == 1 && !grid, "Terrain opacity and grid must not override the PDA styling");
            renders++;
            if (failRender) throw new IllegalStateException("Simulated map draw failure");
        }
        public double getCenterBlockX() { return x; }
        public double getCenterBlockZ() { return z; }
        public int getZoom() { return zoom; }
        public int getCalculatedGridSize(int zoom) { throw new AssertionError("Pane tile budget missing"); }
        public void clear() { clears++; }
    }
    public static final class Window {
        int width, height, screenWidth, screenHeight;
        public int getGuiScaledWidth() { return width; }
        public int getGuiScaledHeight() { return height; }
        public int getScreenWidth() { return screenWidth; }
        public int getScreenHeight() { return screenHeight; }
    }
    public static final class Game {
        static final Game INSTANCE = new Game();
        final Window window = new Window();
        public static Game getInstance() { return INSTANCE; }
        public Window getWindow() { return window; }
    }
    public static final class WorldFiles {
        public static File getJMWorldDir(Game game) { return new File("fixture-journeymap-world"); }
    }
    public static final class Builder { public Builder(int capacity) { } }
    public interface Buffers {
        public static final Source SOURCE = new Source();
        public static Source immediate(Builder builder) { return SOURCE; }
        public static final class Source {
            int flushes;
            public void endBatch() {
                require(Graphics.current.pose.depth == 1, "Native geometry must flush before the pane transform/FBO is restored");
                flushes++;
            }
        }
    }
    public static final class Graphics {
        static Graphics current;
        final Pose pose = new Pose();
        public Graphics() { current = this; }
        public Pose pose() { return pose; }
    }
    public static final class Pose {
        int depth;
        double x, y, z;
        public void pushPose() { require(depth++ == 0, "Balanced pane transform"); }
        public void translate(double x, double y, double z) { this.x = x; this.y = y; this.z = z; }
        public void popPose() { require(--depth == 0, "Pane transform must be restored"); }
    }

    public static void main(String[] args) throws Exception {
        Path classes = Path.of(args[0]);
        loadNativeProjection(Path.of(args[1]));
        String owner = "com/example/examplemod/compat/journeymap/PdaJourneyMapTerrain";
        String probe = "com/projecty/coremod/test/PdaJourneyMapTerrainProbe";
        Map<String, String> mapping = new HashMap<>();
        mapping.put(owner, probe);
        mapping.put(owner + "$TerrainRenderer", probe + "$TerrainRenderer");
        mapping.put(owner + "$TerrainState", probe + "$TerrainState");
        bind(mapping, "journeymap/api/v2/common/Context$UI", Ui.class);
        bind(mapping, "journeymap/client/io/FileHandler", WorldFiles.class);
        bind(mapping, "journeymap/client/model/map/MapState", State.class);
        bind(mapping, "journeymap/client/model/map/MapType", MapType.class);
        bind(mapping, "journeymap/client/render/map/MapRenderer", Renderer.class);
        bind(mapping, "net/minecraft/client/Minecraft", Game.class);
        bind(mapping, "com/mojang/blaze3d/platform/Window", Window.class);
        bind(mapping, "net/minecraft/resources/ResourceKey", Dimension.class);
        bind(mapping, "net/minecraft/client/gui/GuiGraphics", Graphics.class);
        bind(mapping, "com/mojang/blaze3d/vertex/PoseStack", Pose.class);
        bind(mapping, "com/mojang/blaze3d/vertex/BufferBuilder", Builder.class);
        bind(mapping, "net/minecraft/client/renderer/MultiBufferSource", Buffers.class);
        bind(mapping, "net/minecraft/client/renderer/MultiBufferSource$BufferSource", Buffers.Source.class);
        bind(mapping, "com/example/examplemod/client/PdaTaskMap$Terrain", Terrain.class);
        bind(mapping, "com/example/examplemod/client/PdaTaskMap$View", View.class);
        Map<String, byte[]> definitions = new HashMap<>();
        for (String suffix : new String[]{"", "$TerrainRenderer", "$TerrainState"}) {
            ClassWriter writer = new ClassWriter(0);
            new ClassReader(Files.readAllBytes(classes.resolve(owner + suffix + ".class")))
                    .accept(new ClassRemapper(writer, new SimpleRemapper(mapping)), 0);
            definitions.put((probe + suffix).replace('/', '.'), writer.toByteArray());
        }
        ClassLoader loader = new ClassLoader(PdaJourneyMapTerrainTest.class.getClassLoader()) {
            @Override protected Class<?> findClass(String name) throws ClassNotFoundException {
                byte[] bytes = definitions.get(name);
                if (bytes == null) return super.findClass(name);
                return defineClass(name, bytes, 0, bytes.length);
            }
        };
        var constructor = loader.loadClass(probe.replace('/', '.')).getDeclaredConstructor();
        constructor.setAccessible(true);
        Terrain terrain = (Terrain) constructor.newInstance();
        Dimension dimension = new Dimension();
        // Cover both the original inset rectangle and the whole physical PDA display.
        for (int[] rectangle : new int[][]{{140, 128, 778, 302}, {32, 36, 896, 478}}) {
            pane = rectangle;
            for (int[] size : new int[][]{{1920, 1080, 640, 360}, {2560, 1440, 853, 480},
                    {1919, 1079, 480, 270}, {1280, 720, 1280, 720}}) {
                Game.INSTANCE.window.screenWidth = size[0];
                Game.INSTANCE.window.screenHeight = size[1];
                Game.INSTANCE.window.width = size[2];
                Game.INSTANCE.window.height = size[3];
                for (double scale : new double[]{.25, .75, 1.47, 4}) {
                    Graphics graphics = new Graphics();
                    View view = terrain.render(graphics, dimension,
                            new View(-5222.37, 2661.5, scale, pane[2], pane[3]), pane[0], pane[1]);
                    near(Renderer.last.bounds.width, pane[2], "Native viewport must fill the requested display width");
                    near(Renderer.last.bounds.height, pane[3], "Native viewport must fill the requested display height");
                    near(view.centerX(), Renderer.last.x, "Markers must use the native snapped X");
                    near(view.centerZ(), Renderer.last.z, "Markers must use the native snapped Z");
                    near(view.scale(), Math.round(scale * 512) / 512.0, "Markers must use the native quantized zoom");
                    require(graphics.pose.depth == 0, "Successful drawing restores its transform");
                    int tiles = Renderer.last.getCalculatedGridSize(Renderer.last.zoom);
                    require(tiles % 2 == 1 && tiles <= 9, "Pane tile budget stays odd and bounded at every GUI scale");
                }
            }
        }
        pane = new int[]{140, 128, 778, 302};
        int beforeFlush = Buffers.SOURCE.flushes;
        Renderer.failRender = true;
        Graphics graphics = new Graphics();
        try {
            terrain.render(graphics, dimension, new View(0, 0, .75, 778, 302), 140, 128);
            throw new AssertionError("Expected simulated draw failure");
        } catch (IllegalStateException expected) {
            require(Buffers.SOURCE.flushes == beforeFlush + 1 && graphics.pose.depth == 0,
                    "Draw failure must flush owned buffers and restore the transform");
        }
        terrain.close();
        terrain.close();
        require(Renderer.last.clears == 1, "Closing releases native tiles exactly once");
        require(Renderer.last.refreshes == 1, "Native terrain must bootstrap before its first frame");
        require(terrain.render(graphics, dimension, new View(0, 0, .75, 778, 302), 140, 128) == null,
                "A closed map must never recreate native resources");
        System.out.println("PDA JourneyMap: inset and full-display bounds at four window/GUI scale combinations, installed native projection, terrain/marker alignment, zoom, tile budget, buffer and close cleanup passed; no game, UI or GL started.");
    }

    /** Run JourneyMap's installed projection math, with its actual screen-pixel window calls. */
    private static void loadNativeProjection(Path journeyMapJar) throws Exception {
        String owner = "journeymap/client/render/map/MapRenderer";
        String probe = "com/projecty/coremod/test/PdaNativeProjectionProbe";
        ClassNode node = new ClassNode();
        try (JarFile jar = new JarFile(journeyMapJar.toFile());
             var input = jar.getInputStream(jar.getJarEntry(owner + ".class"))) {
            new ClassReader(input).accept(node, 0);
        }
        node.methods.removeIf(method -> !method.name.equals("getBlockPixelInGridExact")
                || !method.desc.equals("(DD)Ljava/awt/geom/Point2D$Double;"));
        require(node.methods.size() == 1, "Installed JourneyMap must expose its exact native projection");
        node.interfaces.clear();
        node.superName = "java/lang/Object";
        node.innerClasses.clear();
        node.fields.clear();
        node.fields.add(new FieldNode(Opcodes.ACC_PUBLIC, "mc", "Lnet/minecraft/client/Minecraft;", null, null));
        node.fields.add(new FieldNode(Opcodes.ACC_PUBLIC, "centerBlockX", "D", null, null));
        node.fields.add(new FieldNode(Opcodes.ACC_PUBLIC, "centerBlockZ", "D", null, null));
        node.fields.add(new FieldNode(Opcodes.ACC_PUBLIC, "zoom", "I", null, null));
        MethodNode constructor = new MethodNode(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        constructor.visitCode();
        constructor.visitVarInsn(Opcodes.ALOAD, 0);
        constructor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        constructor.visitInsn(Opcodes.RETURN);
        constructor.visitMaxs(1, 1);
        constructor.visitEnd();
        node.methods.add(constructor);
        Map<String, String> mapping = new HashMap<>();
        mapping.put(owner, probe);
        bind(mapping, "net/minecraft/client/Minecraft", Game.class);
        bind(mapping, "com/mojang/blaze3d/platform/Window", Window.class);
        mapping.put("net/minecraft/client/Minecraft.m_91268_()Lcom/mojang/blaze3d/platform/Window;", "getWindow");
        mapping.put("com/mojang/blaze3d/platform/Window.m_85443_()I", "getScreenWidth");
        mapping.put("com/mojang/blaze3d/platform/Window.m_85444_()I", "getScreenHeight");
        mapping.put("com/mojang/blaze3d/platform/Window.m_85445_()I", "getGuiScaledWidth");
        mapping.put("com/mojang/blaze3d/platform/Window.m_85446_()I", "getGuiScaledHeight");
        ClassWriter writer = new ClassWriter(0);
        node.accept(new ClassRemapper(writer, new SimpleRemapper(mapping)));
        byte[] bytes = writer.toByteArray();
        Class<?> type = new ClassLoader(PdaJourneyMapTerrainTest.class.getClassLoader()) {
            Class<?> defineProjection() { return defineClass(null, bytes, 0, bytes.length); }
        }.defineProjection();
        nativeProjection = type.getConstructor().newInstance();
        type.getField("mc").set(nativeProjection, Game.INSTANCE);
        projectNative = type.getMethod("getBlockPixelInGridExact", double.class, double.class);
    }

    private static Point2D.Double nativePixel(Renderer renderer, double x, double z) {
        try {
            Class<?> type = nativeProjection.getClass();
            type.getField("centerBlockX").setDouble(nativeProjection, renderer.x);
            type.getField("centerBlockZ").setDouble(nativeProjection, renderer.z);
            type.getField("zoom").setInt(nativeProjection, renderer.zoom);
            return (Point2D.Double) projectNative.invoke(nativeProjection, x, z);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError("Could not execute JourneyMap's native projection math", failure);
        }
    }

    private static void bind(Map<String, String> mapping, String source, Class<?> target) {
        mapping.put(source, Type.getInternalName(target));
    }
    private static void near(double actual, double expected, String message) {
        require(Math.abs(actual - expected) < 1e-6, message + ": " + actual + " != " + expected);
    }
    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
