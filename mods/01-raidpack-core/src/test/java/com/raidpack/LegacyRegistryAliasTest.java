package com.raidpack;

import com.raidpack.content.structures.GranitGoldSafeBlock;
import com.raidpack.content.structures.GranitVaultDoorBlock;
import net.minecraft.SharedConstants;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.ForgeRegistry;
import net.minecraftforge.registries.GameData;
import net.minecraftforge.registries.RegistryManager;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.Map;

/**
 * Verifies that pre-rename {@code examplemod:*} chunk palette entries and
 * item ids still decode to the current {@code raidpack:*} entries even when a
 * world's {@code level.dat} registry snapshot never listed those legacy ids.
 */
public final class LegacyRegistryAliasTest {
    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        var bootstrapped = Bootstrap.class.getDeclaredField("isBootstrapped");
        bootstrapped.setAccessible(true);
        bootstrapped.setBoolean(null, true);
        BuiltInRegistries.bootStrap();

        var blocks = (ForgeRegistry<Block>) ForgeRegistries.BLOCKS;
        var items = (ForgeRegistry<Item>) ForgeRegistries.ITEMS;
        GameData.unfreezeData();
        blocks.unfreeze();
        items.unfreeze();

        Block door = instantiate(GranitVaultDoorBlock.class);
        Block safe = instantiate(GranitGoldSafeBlock.class);
        ResourceLocation doorId = new ResourceLocation(ExampleMod.MODID, "granit_vault_door");
        ResourceLocation safeId = new ResourceLocation(ExampleMod.MODID, "granit_gold_safe");
        ForgeRegistries.BLOCKS.register(doorId, door);
        ForgeRegistries.BLOCKS.register(safeId, safe);
        ExampleMod.addLegacyAliases(ForgeRegistries.Keys.BLOCKS, blocks);

        Item vaultKey = new Item(new Item.Properties());
        Item krovKamnya = new Item(new Item.Properties());
        ForgeRegistries.ITEMS.register(new ResourceLocation(ExampleMod.MODID, "granit_vault_key"), vaultKey);
        ForgeRegistries.ITEMS.register(new ResourceLocation(ExampleMod.MODID, "artefact_krov_kamnya"), krovKamnya);
        ExampleMod.addLegacyAliases(ForgeRegistries.Keys.ITEMS, items);

        blocks.freeze();
        items.freeze();
        BuiltInRegistries.BLOCK.freeze();
        BuiltInRegistries.ITEM.freeze();

        // Simulate GameData.injectSnapshot syncing ACTIVE from a STAGING registry
        // built out of a template level.dat that has zero aliases for the new blocks.
        RegistryManager staging = new RegistryManager("TEST_STAGING");
        ForgeRegistry<Block> stagedBlocks = staging.getRegistry(ForgeRegistries.Keys.BLOCKS.location(), RegistryManager.ACTIVE);
        Method sync = ForgeRegistry.class.getDeclaredMethod("sync", ResourceLocation.class, ForgeRegistry.class);
        sync.setAccessible(true);
        sync.invoke(stagedBlocks, ForgeRegistries.Keys.BLOCKS.location(), blocks);
        var aliasesField = ForgeRegistry.class.getDeclaredField("aliases");
        aliasesField.setAccessible(true);
        ((Map<?, ?>) aliasesField.get(stagedBlocks)).clear();
        // Now sync ACTIVE from STAGING (with empty aliases), matching world load.
        sync.invoke(blocks, ForgeRegistries.Keys.BLOCKS.location(), stagedBlocks);
        blocks.freeze();

        BlockState decodedDoor = decodePalette("examplemod:granit_vault_door", Map.of("panel", "4", "sealed", "true"));
        if (decodedDoor.getBlock() != door
                || decodedDoor.getValue(GranitVaultDoorBlock.PANEL) != 4
                || !decodedDoor.getValue(GranitVaultDoorBlock.SEALED)) {
            throw new AssertionError("Vault door failed to decode from legacy palette: " + decodedDoor);
        }

        BlockState decodedSafe = decodePalette("examplemod:granit_gold_safe", Map.of("facing", "east"));
        if (decodedSafe.getBlock() != safe
                || decodedSafe.getValue(GranitGoldSafeBlock.FACING) != Direction.EAST) {
            throw new AssertionError("Gold safe failed to decode from legacy palette: " + decodedSafe);
        }

        ForgeRegistry.Snapshot savedSnapshot = blocks.makeSnapshot();
        if (!doorId.equals(savedSnapshot.aliases.get(new ResourceLocation(ExampleMod.LEGACY_MODID, "granit_vault_door")))
                || !safeId.equals(savedSnapshot.aliases.get(new ResourceLocation(ExampleMod.LEGACY_MODID, "granit_gold_safe")))) {
            throw new AssertionError("Saved registry snapshot lost legacy vault aliases: " + savedSnapshot.aliases);
        }

        if (ForgeRegistries.ITEMS.getValue(new ResourceLocation(ExampleMod.LEGACY_MODID, "granit_vault_key")) != vaultKey) {
            throw new AssertionError("Legacy vault key alias did not resolve");
        }
        if (ForgeRegistries.ITEMS.getValue(new ResourceLocation(ExampleMod.LEGACY_MODID, "artefact_sc2019_25160")) != krovKamnya) {
            throw new AssertionError("Legacy renamed artefact alias did not resolve");
        }

        System.out.println("LegacyRegistryAliasTest passed.");
    }

    private static <T extends Block> T instantiate(Class<T> type) throws Exception {
        Constructor<T> ctor = type.getDeclaredConstructor();
        ctor.setAccessible(true);
        return ctor.newInstance();
    }

    private static BlockState decodePalette(String name, Map<String, String> properties) {
        CompoundTag tag = new CompoundTag();
        tag.putString("Name", name);
        CompoundTag props = new CompoundTag();
        properties.forEach(props::putString);
        tag.put("Properties", props);
        return BlockState.CODEC.parse(NbtOps.INSTANCE, tag)
                .result()
                .orElseThrow(() -> new AssertionError("Failed to decode BlockState for " + name));
    }
}
