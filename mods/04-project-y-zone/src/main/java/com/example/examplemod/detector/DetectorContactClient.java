package com.example.examplemod.detector;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.content.ArtefactDetectorContent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.item.ItemProperties;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * World-scoped server state for detector lamps, including other players' held
 * models. {@code CONTACTS} is the artefact-proximity flag that tilts the first
 * person scene; {@code FLASHES} timestamps the last blink so the lamp model
 * switches over only for the brief window around each beep.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class DetectorContactClient {
    private static final Set<Integer> CONTACTS = new HashSet<>();
    private static final Map<Integer, Long> FLASHES = new HashMap<>();
    private static ClientLevel world;

    private DetectorContactClient() { }

    private static void bindWorld() {
        ClientLevel current = Minecraft.getInstance().level;
        if (world != current) {
            CONTACTS.clear();
            FLASHES.clear();
            world = current;
        }
    }

    public static void accept(DetectorContactPacket packet) {
        bindWorld();
        if (world == null) return;
        if (packet.contact()) CONTACTS.add(packet.entityId());
        else CONTACTS.remove(packet.entityId());
    }

    public static void acceptFlash(DetectorFlashPacket packet) {
        bindWorld();
        if (world == null) return;
        FLASHES.put(packet.entityId(), System.currentTimeMillis());
    }

    public static boolean hasContact(LivingEntity entity) {
        return entity != null && entity.level() == world && entity.isAlive() && CONTACTS.contains(entity.getId());
    }

    /** The lens model shows only inside the blink window of the latest beep. */
    public static boolean hasFlash(LivingEntity entity) {
        if (entity == null || entity.level() != world || !entity.isAlive()) return false;
        Long flash = FLASHES.get(entity.getId());
        return flash != null && ArtefactDetectorSignal.lampBlinking(flash, System.currentTimeMillis());
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.END) bindWorld();
    }

    @SubscribeEvent
    public static void onEntityLeave(EntityLeaveLevelEvent event) {
        if (event.getLevel() == world) {
            CONTACTS.remove(event.getEntity().getId());
            FLASHES.remove(event.getEntity().getId());
        }
    }

    @Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class ModelSetup {
        @SubscribeEvent
        public static void setup(FMLClientSetupEvent event) {
            event.enqueueWork(() -> ItemProperties.register(ArtefactDetectorContent.OTKLIK.get(),
                    new ResourceLocation(ExampleMod.MODID, "detector_contact"),
                    (stack, level, entity, seed) -> hasFlash(entity)
                            && entity.getMainHandItem() == stack ? 1.0F : 0.0F));
        }
    }
}
