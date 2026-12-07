package com.projecty.coremod.test;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.ClassNode;

/** Executes production inventory callbacks with network/UI fixtures, without starting Minecraft. */
public final class InventoryInputTest {
    private static final String CLIENT = "com/example/examplemod/client/InventoryClient";
    private static final String EVENTS = CLIENT + "$InventoryEvents";
    public static final class Player { }
    public static class Gui { }
    public static final class VanillaInventory extends Gui {
        public VanillaInventory(Player player) { }
    }
    public static final class VanillaKey {
        public int clicks;
        public boolean consumeClick() {
            if (clicks == 0) return false;
            clicks--;
            return true;
        }
    }
    public static final class Options {
        public final VanillaKey keyInventory = new VanillaKey();
        public final VanillaKey[] keyHotbarSlots = java.util.stream.IntStream.range(0, 9)
                .mapToObj(i -> new VanillaKey()).toArray(VanillaKey[]::new);
    }
    public static final class Game {
        public static final Game INSTANCE = new Game();
        public Player player = new Player();
        public Gui screen;
        public final Options options = new Options();
        public static Game getInstance() { return INSTANCE; }
        public void setScreen(Gui screen) { this.screen = screen; }
    }
    public static final class PdaBinding {
        public static int key = 258;
        public static boolean matchesOpenKey(int code, int scan) { return code == key; }
    }
    public record KeyEvent(int key, int scanCode, int action) {
        public int getKey() { return key; }
        public int getScanCode() { return scanCode; }
        public int getAction() { return action; }
    }
    public static final class Wheel {
        public final double delta;
        public boolean canceled;
        public Wheel(double delta) { this.delta = delta; }
        public double getScrollDelta() { return delta; }
        public void setCanceled(boolean canceled) { this.canceled = canceled; }
    }
    public static final class OpenPacket { public OpenPacket() { } }
    public record DrawPacket(int slot) { }
    public static final class Network {
        public static final List<Object> packets = new ArrayList<>();
        public static void sendToServer(Object packet) { packets.add(packet); }
    }
    public static final class Hud {
        public static int active = 0;
        public static final boolean[] items = new boolean[10];
        public static int getActiveSlot() { return active; }
        public static boolean hasItem(int slot, Player player) { return items[slot]; }
    }
    private static final class Loader extends ClassLoader {
        Class<?> define(byte[] bytes) { return defineClass(null, bytes, 0, bytes.length); }
    }

    public static void main(String[] args) throws Exception {
        Map<String, String> mapping = new HashMap<>();
        mapping.put(CLIENT, "com/projecty/coremod/test/InventoryInputClientProbe");
        mapping.put(EVENTS, "com/projecty/coremod/test/InventoryInputEventsProbe");
        mapping.put("net/minecraft/client/Minecraft", Type.getInternalName(Game.class));
        mapping.put("net/minecraft/client/Options", Type.getInternalName(Options.class));
        mapping.put("net/minecraft/client/KeyMapping", Type.getInternalName(VanillaKey.class));
        mapping.put("net/minecraft/client/player/LocalPlayer", Type.getInternalName(Player.class));
        mapping.put("net/minecraft/world/entity/player/Player", Type.getInternalName(Player.class));
        mapping.put("net/minecraft/client/gui/screens/Screen", Type.getInternalName(Gui.class));
        mapping.put("net/minecraft/client/gui/screens/inventory/InventoryScreen", Type.getInternalName(VanillaInventory.class));
        mapping.put("net/minecraftforge/client/event/InputEvent$Key", Type.getInternalName(KeyEvent.class));
        mapping.put("net/minecraftforge/client/event/InputEvent$MouseScrollingEvent", Type.getInternalName(Wheel.class));
        mapping.put("com/example/examplemod/client/PdaClient", Type.getInternalName(PdaBinding.class));
        mapping.put("com/example/examplemod/client/WeaponHudClient", Type.getInternalName(Hud.class));
        mapping.put("com/example/examplemod/network/ModNetworking", Type.getInternalName(Network.class));
        mapping.put("com/example/examplemod/network/DrawWeaponPacket", Type.getInternalName(DrawPacket.class));
        mapping.put("com/example/examplemod/network/OpenInventoryPacket", Type.getInternalName(OpenPacket.class));
        Loader loader = new Loader();
        Path classes = Path.of(args[0]);
        loader.define(probe(classes, CLIENT, Set.of("weaponSlotForKey", "isHotbarNumberKey"), mapping));
        Class<?> callbacks = loader.define(probe(classes, EVENTS, Set.of("onKeyInput", "onMouseScrolling"), mapping));
        Method key = callbacks.getMethod("onKeyInput", KeyEvent.class);
        Method wheel = callbacks.getMethod("onMouseScrolling", Wheel.class);
        Game game = Game.INSTANCE;

        // Reproduce a late options reload: vanilla E is bound again and its
        // click queue is populated BEFORE Forge posts the raw key event.
        game.options.keyInventory.clicks = 2;
        key.invoke(null, new KeyEvent(69, 18, 1));
        require(Network.packets.size() == 1 && Network.packets.get(0) instanceof OpenPacket,
                "E must send exactly one custom inventory request");
        require(game.screen == null && !game.options.keyInventory.consumeClick(),
                "The pending server response must not race against a vanilla inventory click");
        game.options.keyInventory.clicks = 1;
        key.invoke(null, new KeyEvent(69, 18, 2));
        require(Network.packets.size() == 1 && !game.options.keyInventory.consumeClick(),
                "Holding E while the response is pending must suppress vanilla repeats without another request");
        Network.packets.clear();
        for (int slot = 0; slot < 9; slot++) {
            for (VanillaKey vanilla : game.options.keyHotbarSlots) vanilla.clicks = 1;
            key.invoke(null, new KeyEvent(49 + slot, 2 + slot, 1));
            if (slot < 3) {
                require(Network.packets.size() == slot + 1 && Network.packets.get(slot).equals(new DrawPacket(slot)),
                        "Wrong loadout slot for " + (slot + 1));
            } else {
                require(Network.packets.size() == 3,
                        "Keys 4-9 must not draw quick slots directly (" + (slot + 1) + ")");
            }
            for (VanillaKey vanilla : game.options.keyHotbarSlots) {
                require(!vanilla.consumeClick(), "Vanilla hotbar must not change behind Project Y's loadout");
            }
        }
        require(Network.packets.size() == 3, "Only keys 1-3 emit draw requests");
        game.options.keyHotbarSlots[0].clicks = 1;
        key.invoke(null, new KeyEvent(49, 2, 2));
        require(Network.packets.size() == 3 && !game.options.keyHotbarSlots[0].consumeClick(),
                "Holding a number must suppress vanilla repeats without another draw request");
        Network.packets.clear();
        key.invoke(null, new KeyEvent(258, 15, 1));
        key.invoke(null, new KeyEvent(69, 18, 2));
        key.invoke(null, new KeyEvent(49, 2, 0));
        require(Network.packets.isEmpty(), "Tab, repeat and release must not send inventory/loadout requests");
        PdaBinding.key = 69;
        game.options.keyInventory.clicks = 1;
        key.invoke(null, new KeyEvent(69, 18, 1));
        require(Network.packets.isEmpty() && !game.options.keyInventory.consumeClick(),
                "PDA assigned E must reserve the press and drain the underlying vanilla action during lowering");
        PdaBinding.key = 50;
        game.options.keyHotbarSlots[1].clicks = 1;
        key.invoke(null, new KeyEvent(50, 3, 1));
        require(Network.packets.isEmpty() && !game.options.keyHotbarSlots[1].consumeClick(),
                "PDA assigned a number must not also select a loadout or vanilla slot");
        PdaBinding.key = 258;

        Hud.items[0] = Hud.items[2] = Hud.items[8] = true;
        Wheel next = new Wheel(-1), previous = new Wheel(1);
        wheel.invoke(null, next);
        wheel.invoke(null, previous);
        require(next.canceled && previous.canceled && Network.packets.equals(List.of(new DrawPacket(2), new DrawPacket(2))),
                "Wheel must cycle through primary/secondary/hand slots only, skipping quick slots, and cancel vanilla scrolling");
        Network.packets.clear();
        java.util.Arrays.fill(Hud.items, false);
        wheel.invoke(null, new Wheel(-1));
        require(Network.packets.isEmpty(), "Empty loadout must not emit a draw request");
        key.invoke(null, new KeyEvent(73, 23, 1));
        require(game.screen instanceof VanillaInventory, "Explicit maintenance shortcut I must retain its behavior");
        Wheel blocked = new Wheel(-1);
        key.invoke(null, new KeyEvent(69, 18, 1));
        wheel.invoke(null, blocked);
        require(Network.packets.isEmpty() && !blocked.canceled, "Other screens must retain keyboard and scrolling");
        game.screen = null;
        game.player = null;
        key.invoke(null, new KeyEvent(69, 18, 1));
        wheel.invoke(null, blocked);
        require(Network.packets.isEmpty(), "No player must mean no inventory requests");
        System.out.println("Inventory input: production callbacks, custom E with restored vanilla binding, all nine slots, wheel/wrap/empty slots, PDA overlap, repeat/release and GUI guards passed; no Minecraft/GLFW started.");
    }

    private static byte[] probe(Path classes, String name, Set<String> methods, Map<String, String> mapping) throws Exception {
        ClassNode node = new ClassNode();
        new ClassReader(Files.readAllBytes(classes.resolve(name + ".class"))).accept(node, 0);
        node.methods.removeIf(method -> !methods.contains(method.name));
        node.fields.clear();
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
