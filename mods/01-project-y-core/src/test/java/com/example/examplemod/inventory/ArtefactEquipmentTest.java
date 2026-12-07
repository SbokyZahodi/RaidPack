package com.example.examplemod.inventory;

import com.example.examplemod.content.ArtefactCatalog;
import com.example.examplemod.content.artefact.ArtefactContainerItem;
import com.example.examplemod.content.artefact.ArtefactItem;
import com.example.examplemod.content.artefact.ArtefactProperties;
import com.example.examplemod.content.artefact.ArtefactProperties.Stat;
import com.example.examplemod.network.MoveArtefactEquipmentPacket;
import io.netty.buffer.Unpooled;
import net.minecraft.SharedConstants;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.registries.ForgeRegistries;
import sun.misc.Unsafe;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** Registry, stack NBT and player-clone fixtures without starting Minecraft. */
public final class ArtefactEquipmentTest {
    public static void main(String[] args) throws Exception {
        profiles();
        SharedConstants.tryDetectVersion();
        var boot = Bootstrap.class.getDeclaredField("isBootstrapped");
        boot.setAccessible(true);
        boot.setBoolean(null, true);
        BuiltInRegistries.bootStrap();
        var registry = (net.minecraftforge.registries.ForgeRegistry<Item>) ForgeRegistries.ITEMS;
        registry.unfreeze();
        net.minecraftforge.registries.GameData.unfreezeData();
        var crystal = new ArtefactItem(new Item.Properties().stacksTo(1), ArtefactCatalog.entry("kristal"));
        var novice = new ArtefactContainerItem(1);
        var veteran = new ArtefactContainerItem(3);
        ForgeRegistries.ITEMS.register(new ResourceLocation("projecty_test", "crystal"), crystal);
        ForgeRegistries.ITEMS.register(new ResourceLocation("projecty_test", "novice"), novice);
        ForgeRegistries.ITEMS.register(new ResourceLocation("projecty_test", "veteran"), veteran);
        registry.freeze();
        BuiltInRegistries.ITEM.freeze();
        net.minecraftforge.registries.GameData.vanillaSnapshot();

        require(ArtefactItem.brightness(new ItemStack(crystal)) == 2, "legacy brightness is deterministic");
        RandomSource random = RandomSource.create(25);
        ItemStack bright;
        do { bright = ArtefactItem.createFind(crystal, random); } while (ArtefactItem.brightness(bright) != 4);
        require(!novice.accepts(bright) && veteran.accepts(bright), "container tier restriction");
        ItemStack empty = new ItemStack(veteran);
        var contents = ArtefactContainerItem.contents(empty);
        require(contents.size() == 3 && contents.stream().allMatch(ItemStack::isEmpty), "three empty chambers");
        for (int slot = 0; slot < contents.size(); slot++) contents.set(slot, bright.copy());
        ItemStack loaded = ArtefactContainerItem.withContents(empty, contents);
        ItemStack restored = ItemStack.of(loaded.save(new CompoundTag()));
        require(ItemStack.matches(loaded, restored) && empty.getTag() == null, "save preserves the filled item");
        footprint(restored);
        require(ArtefactContainerItem.contents(restored).stream().allMatch(stack -> ArtefactItem.brightness(stack) == 4),
                "brightness survives all three nested round-trips");
        require(ArtefactContainerItem.effects(restored).quarters(Stat.BULLET_DAMAGE) == -240, "three bright crystals hit the 60% bullet cap");
        require(ArtefactContainerItem.effects(restored).quarters(Stat.SPRINT) == -200, "the sprint penalty stops at 50%");
        clones(restored);

        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        var remove = new MoveArtefactEquipmentPacket(-1, 2);
        MoveArtefactEquipmentPacket.encode(remove, buffer);
        require(remove.equals(MoveArtefactEquipmentPacket.decode(buffer)) && !buffer.isReadable(), "packet round-trip");
        buffer.release();
        System.out.println("Artefact profiles, brightness, limits, footprint, stack/NBT, persistence and packet passed.");
    }

    private static void footprint(ItemStack loaded) {
        var size = InventoryItemSize.resolve(loaded);
        require(size.equals(new InventoryItemSize(2, 2)), "a loaded container occupies four cells");
        var old = new ProjectYInventoryLayout.Placement(0, ProjectYInventoryLayout.ROWS - 1);
        var neighbor = new ProjectYInventoryLayout.Placement(0, 0);
        var sizes = Map.of(0, size, 1, new InventoryItemSize(1, 1));
        var positions = ProjectYInventoryLayout.normalizeLayout(List.of(0, 1), sizes, Map.of(0, old, 1, neighbor));
        require(neighbor.equals(positions.get(1)) && new ProjectYInventoryLayout.Placement(1, 0).equals(positions.get(0)),
                "reposition a container whose saved position is too low without moving its neighbor");
    }

    private static void profiles() {
        int[] odds = new int[5];
        for (int roll = 0; roll < 100; roll++) odds[ArtefactProperties.brightnessForRoll(roll)]++;
        require(Arrays.equals(odds, new int[]{35, 30, 22, 10, 3}), "find odds");
        for (var entry : ArtefactCatalog.entries()) {
            var profile = entry.profile();
            require(!profile.values().isEmpty() && profile.values().size() <= 3, "one to three stats per profile");
            for (var entryStat : profile.values().entrySet()) {
                require(entryStat.getValue() != 0, "no zero values in a profile");
                require(profile.at(0).quarters(entryStat.getKey()) == 2 * entryStat.getValue(),
                        "50% at brightness zero");
                require(profile.at(4).quarters(entryStat.getKey()) == 6 * entryStat.getValue(),
                        "150% at brightness four");
            }
            for (var stat : Stat.values()) {
                var brightest = profile.at(4);
                require(brightest.plus(brightest).plus(brightest).multiplier(stat) > 0, "all triples stay playable");
            }
        }
        require(clamped(Stat.BULLET_DAMAGE, -1000) == -240 && clamped(Stat.REGEN, -50) == 0
                && clamped(Stat.FALL_DAMAGE, 40) == 0, "effects clamp each stat");
        var gnilec = ArtefactCatalog.entry("gnilec").profile().at(2);
        var goldenGravi = ArtefactCatalog.entry("sc2019_11303").profile().at(2);
        require(gnilec.plus(goldenGravi).quarters(Stat.MOVEMENT_HUNGER) == 0, "opposing stats cancel");
    }

    private static int clamped(Stat stat, int quarters) {
        return new ArtefactProperties.Effects(Map.of(stat, quarters)).quarters(stat);
    }

    private static void clones(ItemStack loaded) throws Exception {
        var field = Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        Unsafe memory = (Unsafe) field.get(null);
        Fixture old = create(memory, new CompoundTag());
        ArtefactEquipment.of(old).setItem(0, loaded);
        Fixture relog = create(memory, old.data.copy());
        require(ItemStack.matches(ArtefactEquipment.of(relog).getItem(0), loaded), "save/relog keeps the whole build");
        Fixture respawn = create(memory, new CompoundTag());
        ArtefactEquipment.clonePlayer(new PlayerEvent.Clone(respawn, old, true));
        require(ItemStack.matches(ArtefactEquipment.of(respawn).getItem(0), loaded), "death retains equipped contents");
        ArtefactEquipment.of(respawn).setItem(0, ItemStack.EMPTY);
        require(ArtefactEquipment.effects(respawn).quarters(Stat.BULLET_DAMAGE) == 0, "unequip clears effects");
    }

    private static Fixture create(Unsafe memory, CompoundTag data) throws InstantiationException {
        Fixture player = (Fixture) memory.allocateInstance(Fixture.class);
        player.data = data;
        player.dimension = (ServerLevel) memory.allocateInstance(ServerLevel.class);
        return player;
    }

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    private static final class Fixture extends ServerPlayer {
        private CompoundTag data;
        private Level dimension;
        private Fixture() { super(null, null, null); }
        @Override public CompoundTag getPersistentData() { return data; }
        @Override public Level level() { return dimension; }
        @Override public boolean isAlive() { return true; }
        @Override public boolean isSpectator() { return false; }
    }
}
