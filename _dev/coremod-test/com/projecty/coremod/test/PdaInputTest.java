package com.projecty.coremod.test;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;

/** Executes production input callbacks against live binding fixtures, without Minecraft/GLFW startup. */
public final class PdaInputTest {
    private static final String CLIENT = "com/example/examplemod/client/PdaClient";
    private static final String EVENTS = CLIENT + "$PdaInputEvents";
    private static final String CLIENT_PROBE = "com/projecty/coremod/test/PdaInputClientProbe";
    private static final String EVENTS_PROBE = "com/projecty/coremod/test/PdaInputEventsProbe";
    private static final int PRESS = 1, RELEASE = 0, REPEAT = 2, TAB = 258, P = 80, M = 77;

    public enum KeyType {
        KEYSYM, SCANCODE, MOUSE;
        public Key getOrCreate(int value) { return new Key(this, value); }
    }
    public record Key(KeyType type, int value) { }
    public static final class Inputs {
        public static Key getKey(int code, int scan) {
            return (code == -1 ? KeyType.SCANCODE : KeyType.KEYSYM).getOrCreate(code == -1 ? scan : code);
        }
    }
    public static final class Binding {
        public Key key = KeyType.KEYSYM.getOrCreate(TAB);
        public boolean active = true, modifierMatches = true;
        public boolean isActiveAndMatches(Key pressed) {
            return key.value != -1 && active && modifierMatches && key.equals(pressed);
        }
        public boolean matches(int code, int scan) { return key.equals(Inputs.getKey(code, scan)); }
        // Regression: input must arrive even when Forge's click queue is empty.
        public boolean consumeClick() { throw new AssertionError("PDA input depends on the queued-click path"); }
    }
    public record KeyEvent(int key, int scanCode, int action) {
        public int getKey() { return key; }
        public int getScanCode() { return scanCode; }
        public int getAction() { return action; }
    }
    public record MouseEvent(int button, int action) {
        public int getButton() { return button; }
        public int getAction() { return action; }
    }
    public static final class Player { }
    public static final class Gui { }
    public static final class Game {
        public static final Game INSTANCE = new Game();
        public Player player = new Player();
        public Gui screen;
        public static Game getInstance() { return INSTANCE; }
    }
    public static final class Scene {
        public static int requests;
        public static int mapRequests;
        public static void requestOpen() { requests++; }
        public static void requestOpenMap() { mapRequests++; }
    }
    private static final class Loader extends ClassLoader {
        Class<?> define(byte[] bytes) { return defineClass(null, bytes, 0, bytes.length); }
    }

    public static void main(String[] args) throws Exception {
        Path classes = Path.of(args[0]);
        var mapping = new java.util.HashMap<String, String>(Map.of(
                CLIENT, CLIENT_PROBE, EVENTS, EVENTS_PROBE,
                "com/mojang/blaze3d/platform/InputConstants", Type.getInternalName(Inputs.class),
                "com/mojang/blaze3d/platform/InputConstants$Key", Type.getInternalName(Key.class),
                "com/mojang/blaze3d/platform/InputConstants$Type", Type.getInternalName(KeyType.class),
                "net/minecraft/client/KeyMapping", Type.getInternalName(Binding.class),
                "net/minecraft/client/Minecraft", Type.getInternalName(Game.class),
                "net/minecraft/client/player/LocalPlayer", Type.getInternalName(Player.class),
                "net/minecraft/client/gui/screens/Screen", Type.getInternalName(Gui.class),
                "com/example/examplemod/client/PdaDeviceScene", Type.getInternalName(Scene.class)));
        mapping.put("net/minecraftforge/client/event/InputEvent$Key", Type.getInternalName(KeyEvent.class));
        mapping.put("net/minecraftforge/client/event/InputEvent$MouseButton$Post", Type.getInternalName(MouseEvent.class));
        ClassNode client = read(classes, CLIENT);
        client.methods.removeIf(m -> !Set.of("matchesOpenKey", "matchesOpenMouse", "matchesMapKey",
                "matchesMapMouse", "open", "openMap").contains(m.name));
        client.methods.forEach(m -> m.access = Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC);
        client.fields.clear();
        client.fields.add(new FieldNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                "OPEN_PDA", "Lnet/minecraft/client/KeyMapping;", null, null));
        client.fields.add(new FieldNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                "OPEN_MAP", "Lnet/minecraft/client/KeyMapping;", null, null));
        client.fields.add(new FieldNode(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                "mapShortcutDown", "Z", null, null));
        ClassNode events = read(classes, EVENTS);
        require(events.methods.stream().noneMatch(m -> m.name.equals("onClientTick")),
                "A second tick path must not undo a press by starting the scene twice");
        events.methods.removeIf(m -> !Set.of("onKeyInput", "onMouseInput").contains(m.name));
        Loader loader = new Loader();
        Class<?> clientProbe = loader.define(remap(client, mapping));
        Class<?> eventProbe = loader.define(remap(events, mapping));
        Binding binding = new Binding();
        clientProbe.getField("OPEN_PDA").set(null, binding);
        Binding mapBinding = new Binding();
        mapBinding.key = KeyType.KEYSYM.getOrCreate(M);
        clientProbe.getField("OPEN_MAP").set(null, mapBinding);
        Method keyboard = eventProbe.getMethod("onKeyInput", KeyEvent.class);
        Method mouse = eventProbe.getMethod("onMouseInput", MouseEvent.class);

        keyboard.invoke(null, new KeyEvent(TAB, 15, PRESS));
        require(Scene.requests == 1, "Assigned Tab must reach the PDA without a queued click");
        for (int i = 0; i < 40; i++) keyboard.invoke(null, new KeyEvent(TAB, 15, REPEAT));
        keyboard.invoke(null, new KeyEvent(TAB, 15, RELEASE));
        keyboard.invoke(null, new KeyEvent(P, 25, PRESS));
        require(Scene.requests == 1, "Repeat/release and old P must not produce another request");
        keyboard.invoke(null, new KeyEvent(TAB, 15, PRESS));
        require(Scene.requests == 2, "A second real press must produce exactly one request");

        binding.key = KeyType.KEYSYM.getOrCreate(P);
        keyboard.invoke(null, new KeyEvent(TAB, 15, PRESS));
        keyboard.invoke(null, new KeyEvent(P, 25, PRESS));
        require(Scene.requests == 3, "Rebinding must immediately replace Tab with P");
        binding.key = KeyType.MOUSE.getOrCreate(3);
        keyboard.invoke(null, new KeyEvent(P, 25, PRESS));
        mouse.invoke(null, new MouseEvent(3, PRESS));
        mouse.invoke(null, new MouseEvent(3, RELEASE));
        mouse.invoke(null, new MouseEvent(4, PRESS));
        require(Scene.requests == 4, "Mouse binding must use its own input type and only PRESS");
        binding.key = KeyType.SCANCODE.getOrCreate(53);
        keyboard.invoke(null, new KeyEvent(-1, 53, PRESS));
        require(Scene.requests == 5, "Unknown key code must resolve the configured scan code");

        binding.key = KeyType.KEYSYM.getOrCreate(-1);
        keyboard.invoke(null, new KeyEvent(TAB, 15, PRESS));
        mouse.invoke(null, new MouseEvent(3, PRESS));
        require(Scene.requests == 5, "Unbound PDA must not keep an old shortcut");
        binding.key = KeyType.KEYSYM.getOrCreate(TAB);
        binding.modifierMatches = false;
        keyboard.invoke(null, new KeyEvent(TAB, 15, PRESS));
        binding.modifierMatches = true;
        binding.active = false;
        keyboard.invoke(null, new KeyEvent(TAB, 15, PRESS));
        require(Scene.requests == 5, "Binding must retain modifier/context checks");
        binding.active = true;
        Game.INSTANCE.screen = new Gui();
        keyboard.invoke(null, new KeyEvent(TAB, 15, PRESS));
        Game.INSTANCE.screen = null;
        Game.INSTANCE.player = null;
        keyboard.invoke(null, new KeyEvent(TAB, 15, PRESS));
        require(Scene.requests == 5, "Other screens and missing players must not open the PDA");
        Game.INSTANCE.player = new Player();
        keyboard.invoke(null, new KeyEvent(TAB, 15, PRESS));
        require(Scene.requests == 6, "Returning to the world must retain the selected Tab binding");
        keyboard.invoke(null, new KeyEvent(M, 50, PRESS));
        require(Scene.mapRequests == 1 && Scene.requests == 6, "M must request the map, preserving normal PDA opening");
        for (int i = 0; i < 40; i++) keyboard.invoke(null, new KeyEvent(M, 50, REPEAT));
        keyboard.invoke(null, new KeyEvent(M, 50, RELEASE));
        require(Scene.mapRequests == 1 && !clientProbe.getField("mapShortcutDown").getBoolean(null),
                "Map repeat/release must not reopen and release must clear the shortcut latch");
        mapBinding.key = KeyType.MOUSE.getOrCreate(4);
        keyboard.invoke(null, new KeyEvent(M, 50, PRESS));
        mouse.invoke(null, new MouseEvent(4, PRESS));
        mouse.invoke(null, new MouseEvent(4, RELEASE));
        require(Scene.mapRequests == 2, "A rebound map mouse button must open only on PRESS");
        mapBinding.key = KeyType.SCANCODE.getOrCreate(53);
        keyboard.invoke(null, new KeyEvent(-1, 53, PRESS));
        require(Scene.mapRequests == 3, "The map shortcut must accept scan-code rebinding");
        mapBinding.modifierMatches = false;
        keyboard.invoke(null, new KeyEvent(-1, 53, PRESS));
        require(Scene.mapRequests == 3, "Map binding must respect modifiers");
        mapBinding.modifierMatches = true;
        Game.INSTANCE.screen = new Gui();
        keyboard.invoke(null, new KeyEvent(-1, 53, PRESS));
        Game.INSTANCE.screen = null;
        Game.INSTANCE.player = null;
        keyboard.invoke(null, new KeyEvent(-1, 53, PRESS));
        require(Scene.mapRequests == 3, "The map shortcut must respect other screens and a missing player");
        System.out.println("PDA input: normal/map routing, rebinds, repeat/release, mouse, scan code, modifiers and GUI guards passed; no game/GLFW started.");
    }

    private static ClassNode read(Path classes, String name) throws Exception {
        ClassNode node = new ClassNode();
        new ClassReader(Files.readAllBytes(classes.resolve(name + ".class"))).accept(node, 0);
        return node;
    }
    private static byte[] remap(ClassNode node, Map<String, String> mapping) {
        node.visibleAnnotations = node.invisibleAnnotations = null;
        node.nestHostClass = null;
        node.nestMembers = null;
        node.innerClasses.clear();
        ClassWriter writer = new ClassWriter(0);
        node.accept(new ClassRemapper(writer, new SimpleRemapper(mapping)));
        return writer.toByteArray();
    }
    private static void require(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
