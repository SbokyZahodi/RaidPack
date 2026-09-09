package com.example.examplemod.ai.corpse;

import com.example.examplemod.ExampleMod;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.RegistryObject;

/**
 * Ragdoll corpse entity types, registered through Core's shared register.
 * Corpses are presentation-only: no summon, no save, no AI.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class CorpseContent {
    public static final RegistryObject<EntityType<MutantCorpseEntity>> MUTANT_CORPSE =
            ExampleMod.ENTITY_TYPES.register("mutant_corpse", () -> EntityType.Builder
                    .<MutantCorpseEntity>of(MutantCorpseEntity::new, MobCategory.MISC)
                    .sized(1.0F, 1.0F)
                    .clientTrackingRange(10)
                    .updateInterval(20)
                    .noSummon()
                    .noSave()
                    .build("mutant_corpse"));

    public static final RegistryObject<EntityType<NpcCorpseEntity>> NPC_CORPSE =
            ExampleMod.ENTITY_TYPES.register("npc_corpse", () -> EntityType.Builder
                    .<NpcCorpseEntity>of(NpcCorpseEntity::new, MobCategory.MISC)
                    .sized(0.8F, 1.95F)
                    .clientTrackingRange(10)
                    .updateInterval(20)
                    .noSummon()
                    .noSave()
                    .build("npc_corpse"));

    private CorpseContent() {
    }

    /**
     * Loads this class so the corpse types enter the shared
     * {@code ENTITY_TYPES} register before it is attached to the mod bus.
     * Must be called from the mod constructor.
     */
    public static void register() {
    }

    @SubscribeEvent
    public static void attributes(EntityAttributeCreationEvent event) {
        event.put(MUTANT_CORPSE.get(), Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 1.0D).build());
        event.put(NPC_CORPSE.get(), Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 1.0D).build());
    }
}
