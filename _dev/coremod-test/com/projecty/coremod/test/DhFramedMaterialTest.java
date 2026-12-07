package com.projecty.coremod.test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipFile;
import javax.script.Invocable;
import org.openjdk.nashorn.api.scripting.NashornScriptEngineFactory;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;

/** Runs the real DH transformer and compiled material bridge without Minecraft. */
public final class DhFramedMaterialTest {
    private static final String OWNER = "com/example/examplemod/compat/distanthorizons/FramedLodMaterial";
    private static final String PROBE = "com/projecty/coremod/test/DhFramedMaterialProbe";

    public record Id(String namespace) { public String getNamespace() { return namespace; } }
    public record Block(String namespace) { }
    public static final class State {
        final String name;
        final boolean entity;
        final Block block;
        State(String name, boolean entity) {
            this.name = name; this.entity = entity; this.block = new Block(name.split(":")[0]);
        }
        public boolean hasBlockEntity() { return entity; }
        public Block getBlock() { return block; }
        public boolean isAir() { return name.equals("minecraft:air"); }
    }
    public interface Registry { Id getKey(Object value); }
    public static final class Registries {
        public static final Registry BLOCKS = value -> new Id(((Block) value).namespace());
    }
    public record Pos(int x, int y, int z) { }
    public record ChunkPos(int minX, int minZ) {
        public int getMinBlockX() { return minX; }
        public int getMinBlockZ() { return minZ; }
    }
    public static final class Tag {
        final Map<String, Object> values = new HashMap<>();
        public Tag getCompound(String key) { return values.get(key) instanceof Tag tag ? tag : new Tag(); }
        public String getString(String key) { return values.get(key) instanceof String text ? text : ""; }
    }
    public static class Chunk {
        final ChunkPos pos;
        final Map<Pos, Tag> pending = new HashMap<>();
        int nbtReads;
        Chunk(int x, int z) { pos = new ChunkPos(x, z); }
        public ChunkPos getPos() { return pos; }
        public Tag getBlockEntityNbt(Pos pos) { nbtReads++; return pending.get(pos); }
        public Entity getBlockEntity(Pos pos) { throw new AssertionError("Worker instantiated a block entity"); }
    }
    public static final class LoadedChunk extends Chunk {
        final Map<Pos, Entity> entities = new HashMap<>();
        LoadedChunk(int x, int z) { super(x, z); }
        public Map<Pos, Entity> getBlockEntities() { return entities; }
    }
    public static final class ImposterChunk extends Chunk {
        final LoadedChunk wrapped;
        ImposterChunk(LoadedChunk wrapped) { super(wrapped.pos.minX, wrapped.pos.minZ); this.wrapped = wrapped; }
        public LoadedChunk getWrapped() { return wrapped; }
    }
    public static class Entity { }
    public static final class Frame extends Entity {
        Container camo;
        Frame(State state) { camo = new Container(state); }
        public Container getCamo() { return camo; }
    }
    public static final class Container {
        final State state;
        Container(State state) { this.state = state; }
        public boolean isEmpty() { return state == null; }
        public State getState() { return state; }
        public static Container load(Tag tag) {
            if (tag.values.containsKey("malformed")) throw new IllegalArgumentException("Bad saved camo");
            return new Container((State) tag.values.get("state"));
        }
    }
    public interface Log { void warn(String message, Throwable error); }
    public static final class Logs { public static Log getLogger() { return (message, error) -> { }; } }

    public static void main(String[] args) throws Exception {
        verifyTransformer(Path.of(args[0]), Path.of(args[1]));
        try (var jar = new ZipFile(args[3])) {
            ClassNode camo = new ClassNode();
            new ClassReader(jar.getInputStream(jar.getEntry("xfacthd/framedblocks/api/camo/CamoContainer.class")))
                    .accept(camo, ClassReader.SKIP_CODE);
            require(camo.methods.stream().anyMatch(m -> m.name.equals("load") && m.desc.equals(
                    "(Lnet/minecraft/nbt/CompoundTag;)Lxfacthd/framedblocks/api/camo/CamoContainer;")),
                    "Installed FramedBlocks must support saved camo decoding");
        }
        String registration = Files.readString(Path.of(args[4]));
        require(registration.contains("\"project_y_dh_framed_material\": \"coremods/dh_framed_material.js\""),
                "Transformer must be included in the shipped coremod registry");
        Map<String, byte[]> definitions = materialClasses(Path.of(args[2]));
        var method = loader(definitions, false).loadClass(PROBE.replace('/', '.'))
                .getMethod("resolve", State.class, Chunk.class, int.class, int.class, int.class);
        var withoutOptional = loader(definitions, true).loadClass(PROBE.replace('/', '.'))
                .getMethod("resolve", State.class, Chunk.class, int.class, int.class, int.class);
        State frame = new State("framedblocks:framed_collapsible_block", true);
        State grass = new State("minecraft:grass_block[snowy=false]", false);
        State snowy = new State("minecraft:grass_block[snowy=true]", false);
        State stone = new State("minecraft:stone", false);
        State chest = new State("minecraft:chest", true);
        State air = new State("minecraft:air", false);
        Chunk saved = new Chunk(-5168, 2624);
        saved.pending.put(new Pos(-5168, 71, 2636), packed(grass));
        saved.pending.put(new Pos(-5167, 71, 2636), packed(stone));
        saved.pending.put(new Pos(-5166, 71, 2636), packed(snowy));
        require(method.invoke(null, frame, saved, 0, 71, 12) == grass, "Packed grass camo at negative chunk X lost");
        require(method.invoke(null, frame, saved, 1, 71, 12) == stone, "Same frame state reused another position's camo");
        require(method.invoke(null, frame, saved, 2, 71, 12) == snowy, "Camo properties were discarded");
        require(method.invoke(null, frame, saved, 3, 71, 12) == frame, "Missing NBT must retain original material");
        saved.pending.put(new Pos(-5165, 71, 2636), packed(air));
        require(method.invoke(null, frame, saved, 3, 71, 12) == frame, "Air camo must not erase the frame");
        Tag unsupported = packed(grass);
        unsupported.getCompound("camo").values.put("type", "custom:entity_camo");
        saved.pending.put(new Pos(-5164, 71, 2636), unsupported);
        require(method.invoke(null, frame, saved, 4, 71, 12) == frame, "Worker decoded an arbitrary custom factory");
        Tag broken = packed(grass); broken.getCompound("camo").values.put("malformed", true);
        saved.pending.put(new Pos(-5163, 71, 2636), broken);
        require(method.invoke(null, frame, saved, 5, 71, 12) == frame, "Bad camo must not abort DH generation");
        int reads = saved.nbtReads;
        require(withoutOptional.invoke(null, stone, saved, 0, 71, 12) == stone, "Vanilla path needs optional classes");
        require(withoutOptional.invoke(null, chest, saved, 0, 71, 12) == chest, "Other block entity modified");
        require(saved.nbtReads == reads, "Common terrain path queried packed entities");
        LoadedChunk live = new LoadedChunk(-5168, 2624);
        Pos pos = new Pos(-5168, 71, 2636);
        Frame entity = new Frame(grass);
        live.entities.put(pos, entity);
        live.pending.put(pos, packed(stone));
        require(method.invoke(null, frame, live, 0, 71, 12) == grass, "Live camo must precede stale packed data");
        entity.camo = new Container(stone);
        require(method.invoke(null, frame, live, 0, 71, 12) == stone, "Changed live camo retained stale color");
        require(method.invoke(null, frame, new ImposterChunk(live), 0, 71, 12) == stone, "DH imposter lost its camo");
        entity.camo = new Container(null);
        require(method.invoke(null, frame, live, 0, 71, 12) == frame, "Empty frame loaded stale saved camo");
        require(live.nbtReads == 0 && live.entities.get(pos) == entity, "Live chunk data was modified");
        System.out.println("DH FramedBlocks passed: both installed DH input methods, ASM verification/idempotence, optional isolation, per-position/live/packed camo, negative coordinates, state properties and safe fallback; no game started.");
    }

    private static void verifyTransformer(Path jarPath, Path script) throws Exception {
        var engine = new NashornScriptEngineFactory().getScriptEngine();
        engine.eval(Files.readString(script));
        ClassNode node = new ClassNode();
        try (var jar = new ZipFile(jarPath.toFile())) {
            new ClassReader(jar.getInputStream(jar.getEntry(
                    "com/seibel/distanthorizons/common/wrappers/chunk/ChunkWrapper_forge.class"))).accept(node, 0);
        }
        ((Invocable) engine).invokeFunction("framedLodMaterial", node);
        int hooks = 0;
        for (var method : node.methods) {
            int calls = 0;
            for (var instruction : method.instructions) {
                if (instruction instanceof MethodInsnNode call && call.owner.equals(OWNER)) calls++;
            }
            if (calls > 0) {
                require(method.name.equals("getBlockState") && calls == 1, "Unexpected DH hook placement");
                new Analyzer<>(new BasicVerifier()).analyze(node.name, method);
                hooks++;
            }
        }
        require(hooks == 2, "Both normal and previous-state-cached DH reads must resolve camo");
        int size = node.methods.stream().mapToInt(m -> m.instructions.size()).sum();
        ((Invocable) engine).invokeFunction("framedLodMaterial", node);
        require(size == node.methods.stream().mapToInt(m -> m.instructions.size()).sum(), "Transformer duplicated hooks");
    }

    private static Map<String, byte[]> materialClasses(Path classes) throws Exception {
        Map<String, String> names = new HashMap<>();
        names.put(OWNER, PROBE);
        names.put(OWNER + "$FramedAccess", PROBE + "$FramedAccess");
        bind(names, "net/minecraft/core/BlockPos", Pos.class);
        bind(names, "net/minecraft/nbt/CompoundTag", Tag.class);
        bind(names, "net/minecraft/resources/ResourceLocation", Id.class);
        bind(names, "net/minecraft/world/level/ChunkPos", ChunkPos.class);
        bind(names, "net/minecraft/world/level/block/Block", Block.class);
        bind(names, "net/minecraft/world/level/block/entity/BlockEntity", Entity.class);
        bind(names, "net/minecraft/world/level/block/state/BlockState", State.class);
        bind(names, "net/minecraft/world/level/chunk/ChunkAccess", Chunk.class);
        bind(names, "net/minecraft/world/level/chunk/LevelChunk", LoadedChunk.class);
        bind(names, "net/minecraft/world/level/chunk/ImposterProtoChunk", ImposterChunk.class);
        bind(names, "net/minecraftforge/registries/ForgeRegistries", Registries.class);
        bind(names, "net/minecraftforge/registries/IForgeRegistry", Registry.class);
        bind(names, "xfacthd/framedblocks/api/block/FramedBlockEntity", Frame.class);
        bind(names, "xfacthd/framedblocks/api/camo/CamoContainer", Container.class);
        bind(names, "com/mojang/logging/LogUtils", Logs.class);
        bind(names, "org/slf4j/Logger", Log.class);
        Map<String, byte[]> definitions = new HashMap<>();
        for (String suffix : new String[]{"", "$FramedAccess"}) {
            ClassNode node = new ClassNode();
            new ClassReader(Files.readAllBytes(classes.resolve(OWNER + suffix + ".class"))).accept(node, 0);
            for (var method : node.methods) for (var instruction : method.instructions) {
                if (instruction instanceof MethodInsnNode call) {
                    require(!call.name.equals("getBlockEntity") && !call.name.equals("getBlockEntityNbtForSaving"),
                            "DH worker must not instantiate or save block entities");
                }
            }
            ClassWriter writer = new ClassWriter(0);
            node.accept(new ClassRemapper(writer, new SimpleRemapper(names)));
            definitions.put((PROBE + suffix).replace('/', '.'), writer.toByteArray());
        }
        return definitions;
    }

    private static ClassLoader loader(Map<String, byte[]> definitions, boolean withoutOptional) {
        return new ClassLoader(DhFramedMaterialTest.class.getClassLoader()) {
            @Override protected Class<?> findClass(String name) throws ClassNotFoundException {
                byte[] bytes = definitions.get(name);
                if (bytes == null || withoutOptional && name.endsWith("$FramedAccess")) throw new ClassNotFoundException(name);
                return defineClass(name, bytes, 0, bytes.length);
            }
        };
    }
    private static Tag packed(State state) {
        Tag tag = new Tag(); Tag camo = new Tag();
        camo.values.put("type", "framedblocks:block"); camo.values.put("state", state);
        tag.values.put("camo", camo); tag.values.put("keepPacked", true);
        return tag;
    }
    private static void bind(Map<String, String> names, String original, Class<?> target) {
        names.put(original, Type.getInternalName(target));
    }
    private static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
