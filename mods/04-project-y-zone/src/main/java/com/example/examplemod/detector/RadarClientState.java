package com.example.examplemod.detector;

import com.example.examplemod.ExampleMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Collections;
import java.util.List;

/** World-scoped client cache of Radar artefact targets. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class RadarClientState {
    private static List<RadarContactsPacket.Target> targets = List.of();
    private static ClientLevel world;

    private RadarClientState() { }

    private static void bindWorld() {
        ClientLevel current = Minecraft.getInstance().level;
        if (world != current) {
            targets = List.of();
            world = current;
        }
    }

    public static void accept(RadarContactsPacket packet) {
        bindWorld();
        if (world == null) return;
        targets = Collections.unmodifiableList(packet.targets());
    }

    public static List<RadarContactsPacket.Target> targets() {
        bindWorld();
        return targets;
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.END) bindWorld();
    }
}
