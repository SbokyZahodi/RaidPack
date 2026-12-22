package com.raidpack.client;

import com.raidpack.ExampleMod;
import com.raidpack.network.NpcFactionPacket;
import com.raidpack.simulation.api.Faction;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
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
    private static final float HOLD_GRACE_SEC = 0.14F;
    private static final UiAnim.FrameClock CLOCK = new UiAnim.FrameClock();
    private NpcFactionClient() {}
    public static void accept(NpcFactionPacket packet) {
        Faction faction = Faction.parse(packet.faction());
        if (faction == Faction.NONE) FACTIONS.remove(packet.entity()); else FACTIONS.put(packet.entity(), faction);
    }
    @SubscribeEvent public static void login(ClientPlayerNetworkEvent.LoggingIn event) { reset(); }
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) { reset(); }
    /** Cached aim ray: a 96m clip + entity scan costs more than a HUD card; one per tick is plenty. */
    private static long raycastTick = Long.MIN_VALUE;
    private static Faction raycastFaction = Faction.NONE;
    private static Faction displayedFaction = Faction.NONE;
    private static float displayedAlpha;
    private static float lostElapsedSec;

    private static void reset() {
        FACTIONS.clear();
        CLOCK.reset();
        raycastTick = Long.MIN_VALUE;
        raycastFaction = Faction.NONE;
        displayedFaction = Faction.NONE;
        displayedAlpha = 0.0F;
        lostElapsedSec = 0.0F;
    }

    public static void draw(GuiGraphics graphics, ExtendedGuiGraphics modern,
                            int width, int height, float partialTick) {
        if (FACTIONS.isEmpty() && displayedAlpha <= 0.01F) return;
        Minecraft mc = Minecraft.getInstance();
        var camera = mc.getCameraEntity();
        if (camera == null || mc.level == null || mc.player == null || mc.player.isSpectator()) return;
        float dt = mc.isPaused() ? 0.0F : CLOCK.step();
        long tick = mc.level.getGameTime();
        if (tick != raycastTick) {
            raycastTick = tick;
            raycastFaction = Faction.NONE;
            if (!FACTIONS.isEmpty()) {
                Vec3 start = camera.getEyePosition(partialTick), direction = camera.getViewVector(partialTick);
                Vec3 end = start.add(direction.scale(96));
                var block = mc.level.clip(new ClipContext(start, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, camera));
                double distance = start.distanceToSqr(block.getLocation());
                var hit = ProjectileUtil.getEntityHitResult(camera, start, end,
                        camera.getBoundingBox().expandTowards(direction.scale(96)).inflate(1),
                        entity -> entity instanceof LivingEntity living && living.isAlive() && entity.isPickable(), distance);
                if (hit != null) {
                    Faction faction = FACTIONS.get(hit.getEntity().getUUID());
                    if (faction != null) raycastFaction = faction;
                }
            }
        }
        // Infected stay anonymous under the crosshair: no faction emblem for them.
        boolean visibleHit = raycastFaction != null && raycastFaction != Faction.NONE
                && raycastFaction != Faction.ZOMBIFIED;
        if (visibleHit) {
            displayedFaction = raycastFaction;
            lostElapsedSec = 0.0F;
            displayedAlpha = UiAnim.approach(displayedAlpha, 1.0F, dt, 24.0F);
        } else if (displayedAlpha > 0.01F) {
            lostElapsedSec += dt;
            if (lostElapsedSec >= HOLD_GRACE_SEC) {
                displayedAlpha = UiAnim.approach(displayedAlpha, 0.0F, dt, 20.0F);
                if (displayedAlpha <= 0.01F) {
                    displayedAlpha = 0.0F;
                    displayedFaction = Faction.NONE;
                }
            }
        }
        if (displayedFaction == null || displayedFaction == Faction.NONE || displayedAlpha <= 0.01F) return;
        float ease = UiAnim.easeOutCubic(displayedAlpha);
        float offsetY = (1.0F - ease) * 2.0F;
        FactionHudGlyphs.draw(graphics, modern, displayedFaction, width / 2F - 10, height / 2F + 20 + offsetY, ease);
    }
}
