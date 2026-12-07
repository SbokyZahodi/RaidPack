package com.projecty.coremod.test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.zip.ZipFile;
import javax.script.Invocable;
import org.openjdk.nashorn.api.scripting.NashornScriptEngineFactory;
import org.objectweb.asm.*;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;

/** Real installed packet hook, verifier/linkage plus executable callback dispatch without Minecraft. */
public final class ItemPickupAudioHookTest {
    private static final String BRIDGE = "com/example/examplemod/client/WorldItemPickupAudio";
    private static final String DESC = "(Lnet/minecraft/client/multiplayer/ClientLevel;DDDLnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundSource;FFZLnet/minecraft/network/protocol/game/ClientboundTakeItemEntityPacket;)V";
    public static final class Sound { }
    public static final class Source { }
    public static final class Stack { final String group; Stack(String group) { this.group = group; } }
    public static final class Item { final Stack stack; Item(String group) { stack = new Stack(group); } public Stack getItem() { return stack; } }
    public static final class Packet { public int getItemId() { return 17; } }
    public static final class Events { public static final Sound ITEM_PICKUP = new Sound(); }
    public static final Sound NAMED = new Sound();
    public static String named(Stack stack) { return stack.group; }
    public static Sound pickup(String group) { return NAMED; }
    public static final class Level {
        Object entity; int calls; Sound sound; Source source; float volume,pitch; double x,y,z; boolean delay;
        public Object getEntity(int id) { return entity; }
        public void playLocalSound(double x,double y,double z,Sound sound,Source source,float volume,float pitch,boolean delay) {
            calls++;this.x=x;this.y=y;this.z=z;this.sound=sound;this.source=source;this.volume=volume;this.pitch=pitch;this.delay=delay;
        }
    }
    public static void main(String[] args) throws Exception {
        var engine = new NashornScriptEngineFactory().getScriptEngine();
        engine.eval(Files.readString(Path.of(args[1])));
        var script = (Invocable) engine;
        ClassNode installed = new ClassNode();
        try (var jar = new ZipFile(args[0])) {
            new ClassReader(jar.getInputStream(jar.getEntry("net/minecraft/client/multiplayer/ClientPacketListener.class")).readAllBytes()).accept(installed, 0);
        }
        String packetDesc = "(Lnet/minecraft/network/protocol/game/ClientboundTakeItemEntityPacket;)V";
        MethodNode packet = installed.methods.stream().filter(m -> m.desc.equals(packetDesc)).findFirst().orElseThrow();
        int before = packet.instructions.size(), methods = installed.methods.size();
        script.invokeFunction("itemPickupAudio", installed);
        int count = 0;
        for (var method : installed.methods) for (var instruction : method.instructions) {
            if (instruction instanceof MethodInsnNode call && call.owner.equals(BRIDGE)) {
                require(method == packet && call.desc.equals(DESC), "only the real take-item handler, exact callback descriptor");
                count++;
            }
        }
        require(count == 2, "review both installed item/XP sound calls");
        require(packet.instructions.size() == before + 2 && installed.methods.size() == methods, "animation, inventory and entity removal code preserved");
        new Analyzer<>(new BasicVerifier()).analyze(installed.name, packet);
        script.invokeFunction("itemPickupAudio", installed);
        require(packet.instructions.size() == before + 2, "idempotent packet transform");
        ClassNode bridge = new ClassNode();
        new ClassReader(Files.readAllBytes(Path.of(args[2]).resolve(BRIDGE + ".class"))).accept(bridge, 0);
        require(bridge.methods.stream().anyMatch(m -> m.name.equals("play") && m.desc.equals(DESC) && (m.access & Opcodes.ACC_STATIC) != 0), "compiled callback linkage");
        // Execute the actual compiled callback against narrow replacements of the
        // world/sound interfaces. No Minecraft class, client, world or GL is loaded.
        String prefix = "com/projecty/coremod/test/ItemPickupAudioHookTest";
        Map<String,String> replacements = Map.ofEntries(
            Map.entry(BRIDGE,prefix+"$Probe"), Map.entry("net/minecraft/client/multiplayer/ClientLevel",prefix+"$Level"),
            Map.entry("net/minecraft/network/protocol/game/ClientboundTakeItemEntityPacket",prefix+"$Packet"),
            Map.entry("net/minecraft/sounds/SoundEvent",prefix+"$Sound"), Map.entry("net/minecraft/sounds/SoundSource",prefix+"$Source"),
            Map.entry("net/minecraft/sounds/SoundEvents",prefix+"$Events"), Map.entry("net/minecraft/world/entity/Entity","java/lang/Object"),
            Map.entry("net/minecraft/world/entity/item/ItemEntity",prefix+"$Item"), Map.entry("net/minecraft/world/item/ItemStack",prefix+"$Stack"),
            Map.entry("com/example/examplemod/inventory/ItemPickupCatalog",prefix), Map.entry("com/example/examplemod/inventory/LootFoleySounds",prefix));
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        bridge.accept(new ClassRemapper(writer,new SimpleRemapper(replacements)));
        Class<?> probe = new ClassLoader(ItemPickupAudioHookTest.class.getClassLoader()) {
            Class<?> define(byte[] bytes) { return defineClass(null,bytes,0,bytes.length); }
        }.define(writer.toByteArray());
        var play = probe.getMethod("play",Level.class,double.class,double.class,double.class,Sound.class,Source.class,float.class,float.class,boolean.class,Packet.class);
        Source category = new Source(); Packet take = new Packet(); Level level = new Level(); level.entity = new Item("medkit");
        play.invoke(null,level,1d,2d,3d,Events.ITEM_PICKUP,category,.2f,1.8f,true,take);
        require(level.calls == 1 && level.sound == NAMED && level.pitch == 1f && level.volume == .45f, "one named object sound at native pitch");
        require(level.x == 1d && level.y == 2d && level.z == 3d && level.source == category && level.delay, "spatial sound policy preserved");
        for (Object entity : new Object[]{new Item(null),new Object(),null}) {
            level = new Level(); level.entity = entity;
            play.invoke(null,level,4d,5d,6d,Events.ITEM_PICKUP,category,.2f,1.8f,false,take);
            require(level.calls == 1 && level.sound == Events.ITEM_PICKUP && level.volume == .2f && level.pitch == 1.8f, "unknown/unloaded items retain vanilla behaviour");
        }
        Sound xp = new Sound(); level = new Level(); level.entity = new Item("medkit");
        play.invoke(null,level,1d,2d,3d,xp,category,.1f,.8f,false,take);
        require(level.calls == 1 && level.sound == xp && level.pitch == .8f && level.volume == .1f, "XP sound cannot become an item cue");
        System.out.println("Item pickup hook: installed packet bytecode, verifier/idempotence, compiled callback, native pitch, one sound, spatial policy, XP and unknown-item fallback passed; no game started.");
    }
    private static void require(boolean value,String message) { if(!value) throw new AssertionError(message); }
}
