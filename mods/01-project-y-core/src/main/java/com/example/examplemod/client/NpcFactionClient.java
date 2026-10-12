package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.network.NpcFactionPacket;
import com.example.examplemod.simulation.api.Faction;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** An occluded aim ray, including gun/ADS range; never identifies an NPC through a wall. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class NpcFactionClient {
    private static final Map<UUID, Faction> FACTIONS = new HashMap<>();
    private NpcFactionClient() {}
    public static void accept(NpcFactionPacket packet) {
        Faction faction = Faction.parse(packet.faction());
        if (faction == Faction.NONE) FACTIONS.remove(packet.entity()); else FACTIONS.put(packet.entity(), faction);
    }
    @SubscribeEvent public static void login(ClientPlayerNetworkEvent.LoggingIn event) { FACTIONS.clear(); }
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) { FACTIONS.clear(); }
    public static void draw(ExtendedGuiGraphics modern, int width, int height, float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        var camera = mc.getCameraEntity();
        if (camera == null || mc.level == null || mc.player == null || mc.player.isSpectator()) return;
        Vec3 start = camera.getEyePosition(partialTick), direction = camera.getViewVector(partialTick);
        Vec3 end = start.add(direction.scale(96));
        var block = mc.level.clip(new ClipContext(start, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, camera));
        double distance = start.distanceToSqr(block.getLocation());
        var hit = ProjectileUtil.getEntityHitResult(camera, start, end,
                camera.getBoundingBox().expandTowards(direction.scale(96)).inflate(1),
                entity -> entity instanceof LivingEntity living && living.isAlive() && entity.isPickable(), distance);
        if (hit == null) return;
        Faction faction = FACTIONS.get(hit.getEntity().getUUID());
        if (faction == null) return;
        FactionHudGlyphs.draw(modern, faction, width / 2F - 10, height / 2F + 20);
    }
}
