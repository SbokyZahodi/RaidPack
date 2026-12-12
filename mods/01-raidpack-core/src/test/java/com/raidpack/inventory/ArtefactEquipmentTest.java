package com.raidpack.inventory;

import com.raidpack.content.ArtefactCatalog;
import com.raidpack.content.artefact.ArtefactContainerItem;
import com.raidpack.content.artefact.ArtefactItem;
import com.raidpack.content.artefact.ArtefactProperties;
import com.raidpack.content.artefact.ArtefactProperties.Stat;
import com.raidpack.content.artefact.ArtefactProperties.UniqueEffect;
import com.raidpack.network.MoveArtefactEquipmentPacket;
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
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Registry, stack NBT, duplicate rules, Atom stabilization, brightness pricing and clone fixtures. */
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
        var atom = new ArtefactItem(new Item.Properties().stacksTo(1), ArtefactCatalog.entry("sc2019_11354"));
        var spiral = new ArtefactItem(new Item.Properties().stacksTo(1), ArtefactCatalog.entry("sc2019_11350"));
        var novice = new ArtefactContainerItem(1);
        var veteran = new ArtefactContainerItem(3);
        ForgeRegistries.ITEMS.register(new ResourceLocation("projecty_test", "crystal"), crystal);
        ForgeRegistries.ITEMS.register(new ResourceLocation("projecty_test", "atom"), atom);
        ForgeRegistries.ITEMS.register(new ResourceLocation("projecty_test", "spiral"), spiral);
        ForgeRegistries.ITEMS.register(new ResourceLocation("projecty_test", "novice"), novice);
        ForgeRegistries.ITEMS.register(new ResourceLocation("projecty_test", "veteran"), veteran);
        registry.freeze();
        BuiltInRegistries.ITEM.freeze();
        net.minecraftforge.registries.GameData.vanillaSnapshot();

        require(ArtefactItem.brightness(new ItemStack(crystal)) == 2, "legacy brightness is deterministic");
        RandomSource random = RandomSource.create(25);
        ItemStack brightCrystal;
        do { brightCrystal = ArtefactItem.createFind(crystal, random); } while (ArtefactItem.brightness(brightCrystal) != 4);
        require(!novice.accepts(brightCrystal) && veteran.accepts(brightCrystal), "container tier restriction");

        // Duplicate prevention and same-chamber replacement rules.
        ItemStack empty = new ItemStack(veteran);
        var contents = ArtefactContainerItem.contents(empty);
        require(contents.size() == 3 && contents.stream().allMatch(ItemStack::isEmpty), "three empty chambers");
        contents.set(0, brightCrystal.copy());
        ItemStack oneCrystal = ArtefactContainerItem.withContents(empty, contents);
        require(ArtefactContainerItem.hasDuplicate(oneCrystal, new ItemStack(crystal), 1),
                "sibling chamber rejects duplicate artefact kind");
        require(!ArtefactContainerItem.hasDuplicate(oneCrystal, new ItemStack(crystal), 0),
                "same chamber allows upgrading brightness of the same artefact kind");
        require(!veteran.acceptsInto(oneCrystal, new ItemStack(crystal), 1)
                        && veteran.acceptsInto(oneCrystal, new ItemStack(crystal), 0),
                "acceptsInto enforces uniqueness across sibling chambers");

        // Legacy container with duplicate kinds only counts the brightest single copy.
        contents.set(1, new ItemStack(crystal)); // brightness 2 duplicate
        ItemStack legacyDup = ArtefactContainerItem.withContents(empty, contents);
        require(ArtefactContainerItem.effects(legacyDup).quarters(Stat.BULLET_PROTECTION)
                        == ArtefactItem.effects(brightCrystal).quarters(Stat.BULLET_PROTECTION),
                "legacy duplicate kinds do not stack");

        // Distinct three-artefact build with Atom stabilizing sibling penalties by 35%.
        var buildContents = ArtefactContainerItem.contents(empty);
        buildContents.set(0, brightCrystal.copy()); // sprint -12 * 6 = -72 -> stabilized to -47
        buildContents.set(1, new ItemStack(atom));  // ATOM_STABILIZER
        buildContents.set(2, new ItemStack(spiral)); // sprint +16 * 4 = +64, metabolism -14 * 4 = -56 -> -36
        ItemStack loaded = ArtefactContainerItem.withContents(empty, buildContents);
        ItemStack restored = ItemStack.of(loaded.save(new CompoundTag()));
        require(ItemStack.matches(loaded, restored) && empty.getTag() == null, "save preserves the filled item");
        footprint(restored);
        var buildEffects = ArtefactContainerItem.effects(restored);
        require(buildEffects.has(UniqueEffect.KRISTAL_SHELL)
                        && buildEffects.has(UniqueEffect.ATOM_STABILIZER)
                        && buildEffects.has(UniqueEffect.SPIRAL_MOMENTUM),
                "all distinct epic effects survive into the combined build");
        require(buildEffects.quarters(Stat.SPRINT) == Math.round(-72 * 0.65F) + 64,
                "Atom reduces sibling sprint penalty by 35% before summing");
        require(buildEffects.quarters(Stat.BULLET_PROTECTION) == 22 * 6,
                "bright crystal bullet protection preserved");
        clones(restored);

        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        var remove = new MoveArtefactEquipmentPacket(-1, 2);
        MoveArtefactEquipmentPacket.encode(remove, buffer);
        require(remove.equals(MoveArtefactEquipmentPacket.decode(buffer)) && !buffer.isReadable(), "packet round-trip");
        buffer.release();
        System.out.println("Artefact profiles, 12 stats, 11 epics, duplicates, Atom stabilizer, brightness pricing and persistence passed.");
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

        // Brightness sell-price scale: 70% / 85% / 100% / 135% / 180%.
        require(ArtefactProperties.scalePrice(10_000, 0) == 7_000
                        && ArtefactProperties.scalePrice(10_000, 1) == 8_500
                        && ArtefactProperties.scalePrice(10_000, 2) == 10_000
                        && ArtefactProperties.scalePrice(10_000, 3) == 13_500
                        && ArtefactProperties.scalePrice(10_000, 4) == 18_000,
                "brightness scales fence price cleanly");

        Set<Stat> coveredStats = EnumSet.noneOf(Stat.class);
        Set<UniqueEffect> coveredEpics = EnumSet.noneOf(UniqueEffect.class);
        for (var entry : ArtefactCatalog.entries()) {
            var profile = entry.profile();
            var stats = profile.values();
            require(stats.size() >= 2 && stats.size() <= 4, "two to four stats per profile: " + entry.id());
            require(stats.keySet().iterator().next() == profile.core(), "the core stat is listed first");
            require(profile.core().beneficial(stats.get(profile.core())), "core stat must be beneficial: " + entry.id());
            if (stats.getOrDefault(Stat.COMBAT_STABILITY, 0) > 0) {
                require(stats.getOrDefault(Stat.BULLET_PROTECTION, 0) > 0,
                        "combat stability requires positive bullet protection: " + entry.id());
            }
            if (entry.tier() == ArtefactCatalog.Tier.EPIC) {
                require(profile.uniqueEffect() != null, "every epic has a unique signature effect: " + entry.id());
                require(coveredEpics.add(profile.uniqueEffect()), "each epic has a distinct signature effect");
            } else {
                require(profile.uniqueEffect() == null, "only epics carry signature effects: " + entry.id());
            }
            for (var entryStat : stats.entrySet()) {
                require(entryStat.getValue() != 0, "no zero values in a profile");
                if (entryStat.getKey().beneficial(entryStat.getValue())) {
                    coveredStats.add(entryStat.getKey());
                }
                require(profile.at(0).quarters(entryStat.getKey())
                                == clamped(entryStat.getKey(), 2 * entryStat.getValue()),
                        "50% at brightness zero, within the stat cap");
                require(profile.at(4).quarters(entryStat.getKey())
                                == clamped(entryStat.getKey(), 6 * entryStat.getValue()),
                        "150% at brightness four, within the stat cap");
            }
            for (var stat : Stat.values()) {
                var brightest = profile.at(4);
                require(brightest.plus(brightest).plus(brightest).multiplier(stat) > 0, "all triples stay playable");
            }
        }
        require(coveredStats.size() == Stat.values().length, "all 12 stats appear as benefits in the catalog");
        require(coveredEpics.size() == UniqueEffect.values().length, "all 11 unique epic effects are assigned");

        require(clamped(Stat.BULLET_PROTECTION, 1000) == 240 && clamped(Stat.BULLET_PROTECTION, -1000) == -160
                && clamped(Stat.REGEN, -50) == 0, "protection and regen clamps");
        require(clamped(Stat.INFECTION_CLEARANCE, 1000) == 200 && clamped(Stat.INFECTION_CLEARANCE, -1000) == -100,
                "clearance clamps at double speed up and a quarter slower down");
        require(clamped(Stat.DETOXIFICATION, 1000) == 240 && clamped(Stat.DETOXIFICATION, -1000) == -120,
                "detoxification clamps");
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
        Fixture portal = create(memory, new CompoundTag());
        ArtefactEquipment.clonePlayer(new PlayerEvent.Clone(portal, old, false));
        require(ItemStack.matches(ArtefactEquipment.of(portal).getItem(0), loaded),
                "non-death clone keeps exact artefact brightness");
        Fixture respawn = create(memory, new CompoundTag());
        ArtefactEquipment.clonePlayer(new PlayerEvent.Clone(respawn, old, true));
        ItemStack afterDeath = ArtefactEquipment.of(respawn).getItem(0);
        var beforeChambers = ArtefactContainerItem.contents(loaded);
        var afterChambers = ArtefactContainerItem.contents(afterDeath);
        for (int i = 0; i < beforeChambers.size(); i++) {
            if (beforeChambers.get(i).isEmpty()) continue;
            require(!afterChambers.get(i).isEmpty(), "death never destroys fitted artefacts");
            require(ArtefactItem.brightness(afterChambers.get(i)) == Math.max(0, ArtefactItem.brightness(beforeChambers.get(i)) - 1),
                    "death degrades fitted artefact brightness by 1 down to 0");
        }
        // Floor check: dying repeatedly never drops below 0 or removes the artefact.
        Fixture floorSource = respawn;
        for (int d = 0; d < 5; d++) {
            Fixture nextRespawn = create(memory, new CompoundTag());
            ArtefactEquipment.clonePlayer(new PlayerEvent.Clone(nextRespawn, floorSource, true));
            floorSource = nextRespawn;
        }
        var floored = ArtefactContainerItem.contents(ArtefactEquipment.of(floorSource).getItem(0));
        for (int i = 0; i < beforeChambers.size(); i++) {
            if (beforeChambers.get(i).isEmpty()) continue;
            require(!floored.get(i).isEmpty() && ArtefactItem.brightness(floored.get(i)) == 0,
                    "repeated death floors brightness at 0 without destroying artefacts");
        }
        ArtefactEquipment.of(respawn).setItem(0, ItemStack.EMPTY);
        require(ArtefactEquipment.effects(respawn).quarters(Stat.BULLET_PROTECTION) == 0, "unequip clears effects");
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
