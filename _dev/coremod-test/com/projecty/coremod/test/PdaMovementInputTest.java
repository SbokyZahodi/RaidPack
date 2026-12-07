package com.projecty.coremod.test;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;

/** Executes the production movement adapter with physical-key fixtures, never Minecraft/GLFW. */
public final class PdaMovementInputTest {
    public enum KeyType { KEYSYM, SCANCODE, MOUSE }
    public record Key(KeyType type, int value) {
        public KeyType getType() { return type; }
        public int getValue() { return value; }
    }
    public static final class NativeKeys {
        static final Set<Integer> held = new HashSet<>();
        static int reads;
        public static boolean isKeyDown(long window, int code) {
            require(window == 123, "Wrong window");
            reads++;
            return held.contains(code);
        }
    }
    public interface Context { }
    public enum ConflictContext implements Context { IN_GAME }
    public static final class Modifier {
        boolean active = true;
        public boolean isActive(Context context) { return active; }
    }
    public static final class Binding {
        Key key;
        final Modifier modifier = new Modifier();
        Binding(int code) { key = new Key(KeyType.KEYSYM, code); }
        public Key getKey() { return key; }
        public Modifier getKeyModifier() { return modifier; }
        public boolean isUnbound() { return key.value < 0; }
        public boolean matches(int code, int scan) {
            return key.value >= 0 && (key.type == KeyType.KEYSYM && key.value == code
                    || key.type == KeyType.SCANCODE && key.value == scan);
        }
        public void setDown(boolean down) { throw new AssertionError("PDA changed global key state"); }
        public boolean consumeClick() { throw new AssertionError("PDA drained a gameplay action"); }
    }
    public static final class Options {
        public Binding keyUp = new Binding(87), keyDown = new Binding(83);
        public Binding keyLeft = new Binding(65), keyRight = new Binding(68);
        public Binding keyJump = new Binding(32), keyShift = new Binding(340);
    }
    public static final class Input {
        public boolean up, down, left, right, jumping, shiftKeyDown;
        public float forwardImpulse, leftImpulse;
    }
    public static class LivingEntity { }
    public static class Player extends LivingEntity { }
    public static final class LocalPlayer extends Player {
        boolean alive = true, spectator, slow;
        float sneakBonus;
        public boolean isAlive() { return alive; }
        public boolean isSpectator() { return spectator; }
        public boolean isMovingSlowly() { return slow; }
    }
    public static class Screen { }
    public static final class PdaScreen extends Screen { }
    public static final class RadialScreen extends Screen { }
    public static final class Overlay { }
    public static final class Window { public long getWindow() { return 123; } }
    public static final class Game {
        static final Game INSTANCE = new Game();
        public Screen screen = new PdaScreen();
        public LocalPlayer player = new LocalPlayer();
        public Options options = new Options();
        boolean focused = true, paused;
        Overlay overlay;
        public static Game getInstance() { return INSTANCE; }
        public boolean isWindowActive() { return focused; }
        public boolean isPaused() { return paused; }
        public Overlay getOverlay() { return overlay; }
        public Window getWindow() { return new Window(); }
    }
    public record MovementEvent(Player entity, Input input) {
        public Player getEntity() { return entity; }
        public Input getInput() { return input; }
    }
    public record KeyEvent(int key, int scanCode) {
        public int getKey() { return key; }
        public int getScanCode() { return scanCode; }
    }
    public static final class Maths {
        public static float clamp(float value, float min, float max) {
            return Math.max(min, Math.min(max, value));
        }
    }
    public static final class Enchantments {
        public static float getSneakingSpeedBonus(LivingEntity entity) {
            return ((LocalPlayer) entity).sneakBonus;
        }
    }
    private static final class Loader extends ClassLoader {
        Class<?> define(byte[] bytes) { return defineClass(null, bytes, 0, bytes.length); }
    }

    public static void main(String[] args) throws Exception {
        String owner = "com/example/examplemod/client/PdaMovementInput";
        Map<String, String> mapping = new HashMap<>();
        mapping.put(owner, "com/projecty/coremod/test/PdaMovementProbe");
        bind(mapping, "com/mojang/blaze3d/platform/InputConstants", NativeKeys.class);
        bind(mapping, "com/mojang/blaze3d/platform/InputConstants$Key", Key.class);
        bind(mapping, "com/mojang/blaze3d/platform/InputConstants$Type", KeyType.class);
        bind(mapping, "com/mojang/blaze3d/platform/Window", Window.class);
        bind(mapping, "net/minecraft/client/Minecraft", Game.class);
        bind(mapping, "net/minecraft/client/Options", Options.class);
        bind(mapping, "net/minecraft/client/KeyMapping", Binding.class);
        bind(mapping, "net/minecraft/client/player/Input", Input.class);
        bind(mapping, "net/minecraft/client/player/LocalPlayer", LocalPlayer.class);
        bind(mapping, "net/minecraft/world/entity/player/Player", Player.class);
        bind(mapping, "net/minecraft/world/entity/LivingEntity", LivingEntity.class);
        bind(mapping, "net/minecraft/client/gui/screens/Screen", Screen.class);
        bind(mapping, "net/minecraft/client/gui/screens/Overlay", Overlay.class);
        bind(mapping, "com/example/examplemod/client/ProjectYPdaScreen", PdaScreen.class);
        bind(mapping, "com/example/examplemod/client/QuickRadialScreen", RadialScreen.class);
        bind(mapping, "net/minecraft/util/Mth", Maths.class);
        bind(mapping, "net/minecraft/world/item/enchantment/EnchantmentHelper", Enchantments.class);
        bind(mapping, "net/minecraftforge/client/event/MovementInputUpdateEvent", MovementEvent.class);
        bind(mapping, "net/minecraftforge/client/event/InputEvent$Key", KeyEvent.class);
        bind(mapping, "net/minecraftforge/client/settings/KeyModifier", Modifier.class);
        bind(mapping, "net/minecraftforge/client/settings/IKeyConflictContext", Context.class);
        bind(mapping, "net/minecraftforge/client/settings/KeyConflictContext", ConflictContext.class);
        ClassWriter writer = new ClassWriter(0);
        new ClassReader(Files.readAllBytes(Path.of(args[0], owner + ".class")))
                .accept(new ClassRemapper(writer, new SimpleRemapper(mapping)), 0);
        Class<?> probe = new Loader().define(writer.toByteArray());
        Method update = probe.getMethod("updateMovement", MovementEvent.class);
        Method remember = probe.getMethod("rememberKey", KeyEvent.class);
        Method matches = probe.getDeclaredMethod("matchesMovementKey", Options.class, int.class, int.class);
        matches.setAccessible(true);
        Game game = Game.INSTANCE;
        Input input = new Input();
        MovementEvent event = new MovementEvent(game.player, input);

        NativeKeys.held.add(87); // Already held before opening: no Screen.keyPressed needed.
        update.invoke(null, event);
        require(input.up && input.forwardImpulse == 1, "Held W must move while reading");
        NativeKeys.held.add(68);
        update.invoke(null, event);
        require(input.right && input.leftImpulse == -1, "Diagonal motion uses ordinary input impulses");
        NativeKeys.held.add(83);
        NativeKeys.held.add(65);
        update.invoke(null, event);
        require(input.forwardImpulse == 0 && input.leftImpulse == 0, "Opposite keys cancel");
        NativeKeys.held.clear();
        NativeKeys.held.addAll(Set.of(83, 65, 32, 340));
        update.invoke(null, event);
        require(input.down && input.left && input.jumping && input.shiftKeyDown
                && input.forwardImpulse == -1 && input.leftImpulse == 1, "Back/left/jump/crouch");
        game.player.slow = true;
        update.invoke(null, event);
        require(close(input.forwardImpulse, -.3F), "Normal sneak slowdown");
        game.player.sneakBonus = .45F;
        update.invoke(null, event);
        require(close(input.forwardImpulse, -.75F), "Swift Sneak slowdown must be preserved");
        game.player.slow = false;
        NativeKeys.held.clear();
        update.invoke(null, event);
        require(stopped(input), "Releasing all keys must stop without a latched GUI key state");

        game.options.keyUp.key = new Key(KeyType.KEYSYM, 265);
        NativeKeys.held.add(87);
        update.invoke(null, event);
        require(stopped(input), "Rebinding must stop old W");
        NativeKeys.held.add(265);
        update.invoke(null, event);
        require(input.up && (boolean) matches.invoke(null, game.options, 265, 0), "Rebound arrow must move and own its GUI shortcut");
        game.options.keyUp.modifier.active = false;
        update.invoke(null, event);
        require(stopped(input) && !(boolean) matches.invoke(null, game.options, 265, 0), "Respect movement modifier");
        game.options.keyUp.modifier.active = true;
        game.options.keyUp.key = new Key(KeyType.KEYSYM, -1);
        update.invoke(null, event);
        require(stopped(input), "Unbound movement must stay off");
        game.options.keyUp.key = new Key(KeyType.SCANCODE, 17);
        remember.invoke(null, new KeyEvent(87, 17));
        update.invoke(null, event);
        require(input.up, "Scan-code binding must poll its current physical key");
        game.options.keyUp.key = new Key(KeyType.MOUSE, 0);
        NativeKeys.held.add(0);
        update.invoke(null, event);
        require(stopped(input), "UI mouse clicks must not cause movement");
        game.options.keyUp.key = new Key(KeyType.KEYSYM, 87);

        int reads = NativeKeys.reads;
        for (int guard = 0; guard < 5; guard++) {
            game.focused = guard != 0;
            game.overlay = guard == 1 ? new Overlay() : null;
            game.paused = guard == 2;
            game.player.alive = guard != 3;
            game.player.spectator = guard == 4;
            input.forwardImpulse = 1;
            update.invoke(null, event);
            require(stopped(input), "Focus/overlay/pause/death/spectator must stop PDA movement: " + guard);
        }
        require(NativeKeys.reads == reads, "Inactive PDA must not poll the keyboard");
        game.focused = true;
        game.overlay = null;
        game.paused = false;
        game.player.alive = true;
        game.player.spectator = false;
        NativeKeys.held.clear();
        update.invoke(null, event);
        require(stopped(input), "Focus return must not replay a released key");
        for (Screen screen : new Screen[]{null, new Screen()}) {
            game.screen = screen;
            input.forwardImpulse = .42F;
            update.invoke(null, event);
            require(input.forwardImpulse == .42F, "Other screens and ordinary gameplay input must be untouched");
        }
        game.screen = new RadialScreen();
        NativeKeys.held.add(87);
        update.invoke(null, event);
        require(input.up && input.forwardImpulse == 1, "Held W must move while radial wheel is open");
        NativeKeys.held.clear();
        game.screen = new PdaScreen();
        input.forwardImpulse = .42F;
        update.invoke(null, new MovementEvent(new Player(), input));
        require(input.forwardImpulse == .42F, "Remote players must be untouched");
        game.player = null;
        update.invoke(null, event);
        require(input.forwardImpulse == .42F, "Missing local player must be untouched");
        System.out.println("PDA movement: real adapter, held/rebound/scan keys, directions, jump/crouch, slowdown, focus and GUI guards; no global key writes or game/native startup.");
    }

    private static void bind(Map<String, String> mapping, String owner, Class<?> fixture) {
        mapping.put(owner, Type.getInternalName(fixture));
    }
    private static boolean stopped(Input input) {
        return !input.up && !input.down && !input.left && !input.right && !input.jumping
                && !input.shiftKeyDown && input.forwardImpulse == 0 && input.leftImpulse == 0;
    }
    private static boolean close(float left, float right) { return Math.abs(left - right) < 1e-6F; }
    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
