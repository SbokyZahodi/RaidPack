package com.example.examplemod.content.artefact;

import com.example.examplemod.ExampleMod;
import net.minecraft.world.item.Item;
import net.minecraftforge.registries.RegistryObject;

public final class ArtefactContainerContent {
    public static final String MAKESHIFT_ID = "makeshift_artefact_container";
    public static final String STALKER_ID = "stalker_artefact_container";
    public static final String MASTERWORK_ID = "masterwork_artefact_container";

    public static final RegistryObject<Item> MAKESHIFT = register(MAKESHIFT_ID, 1);
    public static final RegistryObject<Item> STALKER = register(STALKER_ID, 2);
    public static final RegistryObject<Item> MASTERWORK = register(MASTERWORK_ID, 3);

    private ArtefactContainerContent() {}

    /** Called before the shared registry is attached to the event bus. */
    public static void register() {}

    private static RegistryObject<Item> register(String id, int tier) {
        return ExampleMod.ITEMS.register(id, () -> new ArtefactContainerItem(tier));
    }
}
