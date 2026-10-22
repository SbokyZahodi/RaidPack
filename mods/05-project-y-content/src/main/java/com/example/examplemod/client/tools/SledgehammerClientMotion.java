package com.example.examplemod.client.tools;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.content.ConstructionTools;
import com.example.examplemod.content.SledgehammerAnimation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Map;
import java.util.WeakHashMap;

/** One timeline per player survives camera changes; remote swings use the vanilla synchronized signal. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class SledgehammerClientMotion {
    private static final Map<AbstractClientPlayer, SledgehammerAnimation> STATES = new WeakHashMap<>();
    private static ClientLevel world;
    private SledgehammerClientMotion() { }

    public static SledgehammerAnimation.Frame frame(AbstractClientPlayer player, float partial) {
        return STATES.computeIfAbsent(player, ignored -> new SledgehammerAnimation()).sample(partial);
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (world != mc.level) { STATES.clear(); world = mc.level; }
        if (world == null || mc.isPaused()) return;
        for (AbstractClientPlayer player : world.players()) {
            if (!player.isAlive()) { STATES.remove(player); continue; }
            boolean held = player.isAlive() && !player.isSpectator()
                    && player.getInventory().getSelected().is(ConstructionTools.SLEDGEHAMMER.get());
            if (!held && !STATES.containsKey(player)) continue;
            STATES.computeIfAbsent(player, ignored -> new SledgehammerAnimation()).tick(held,
                    player.isSprinting() || player.isSwimming() || player.isFallFlying(),
                    player.walkAnimation.speed(), Mth.wrapDegrees(player.getYRot() - player.yRotO),
                    player.getXRot() - player.xRotO, player.swinging, player.swingTime);
        }
    }
}
