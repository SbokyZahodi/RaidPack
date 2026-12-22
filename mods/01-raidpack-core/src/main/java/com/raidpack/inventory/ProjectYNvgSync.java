package com.raidpack.inventory;

import com.raidpack.ExampleMod;
import com.raidpack.network.ModNetworking;
import com.raidpack.network.SyncNvgPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Authoritative server state synchronization and night-vision illumination for
 * the detached NVG slot.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class ProjectYNvgSync {
    private static final String NVG_EFFECT_APPLIED_KEY = "project_y_nvg_effect_applied";
    private static final String TOGGLE_TICK_KEY = "project_y_nvg_toggle_tick";
    private static final int NIGHT_VISION_DURATION_TICKS = 400;
    private static final int NIGHT_VISION_REFRESH_THRESHOLD = 260;

    private record Snapshot(ItemStack nvg, boolean enabled) {
        boolean matches(Snapshot other) {
            return other != null && enabled == other.enabled && ItemStack.matches(nvg, other.nvg);
        }
    }

    private static final Map<UUID, Snapshot> LAST_KNOWN = new HashMap<>();

    private ProjectYNvgSync() {
    }

    public static void syncPlayer(ServerPlayer player) {
        ProjectYNvgStorage storage = ProjectYNvgStorage.loadFor(player);
        ItemStack stack = storage.getNvg().copy();
        boolean active = storage.isActive();
        updateNightVisionEffect(player, active && ProjectYNvgStorage.isNvg(stack));
        ModNetworking.sendToPlayer(player, new SyncNvgPacket(stack.copy(), active));
        LAST_KNOWN.put(player.getUUID(), new Snapshot(stack, active));
    }

    public static void toggle(ServerPlayer player) {
        if (!player.isAlive() || player.isSpectator()) {
            return;
        }
        long tick = player.serverLevel().getGameTime();
        var data = player.getPersistentData();
        if (data.contains(TOGGLE_TICK_KEY)) {
            long last = data.getLong(TOGGLE_TICK_KEY);
            if (tick >= last && tick - last < 2) {
                return;
            }
        }
        data.putLong(TOGGLE_TICK_KEY, tick);

        ProjectYNvgStorage storage = ProjectYNvgStorage.loadFor(player);
        if (storage.getNvg().isEmpty()) {
            if (storage.isEnabled()) {
                storage.setEnabled(false);
                syncPlayer(player);
            }
            return;
        }

        boolean next = !storage.isEnabled();
        boolean headlamp = ProjectYNvgStorage.isHeadlamp(storage.getNvg());
        storage.setEnabled(next);
        syncPlayer(player);
        var sound = headlamp
                ? (next ? ExampleMod.UI_HEADLAMP_ON.get() : ExampleMod.UI_HEADLAMP_OFF.get())
                : (next ? ExampleMod.UI_NVG_ON.get() : ExampleMod.UI_NVG_OFF.get());
        player.serverLevel().playSound(null, player.getX(), player.getEyeY(), player.getZ(),
                sound, SoundSource.PLAYERS, headlamp ? 0.50F : 0.55F, 1.0F);
    }

    @SubscribeEvent
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            LAST_KNOWN.remove(player.getUUID());
            syncPlayer(player);
        }
    }

    @SubscribeEvent
    public static void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            LAST_KNOWN.remove(player.getUUID());
            syncPlayer(player);
        }
    }

    @SubscribeEvent
    public static void onPlayerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            syncPlayer(player);
        }
    }

    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        LAST_KNOWN.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        var server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            return;
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            ProjectYNvgStorage storage = ProjectYNvgStorage.loadFor(player);
            ItemStack current = storage.getNvg().copy();
            boolean active = storage.isActive();
            Snapshot snapshot = new Snapshot(current, active);
            Snapshot last = LAST_KNOWN.get(player.getUUID());
            if (!snapshot.matches(last)) {
                ModNetworking.sendToPlayer(player, new SyncNvgPacket(current.copy(), active));
                LAST_KNOWN.put(player.getUUID(), snapshot);
            }
            if (player.isAlive()) {
                updateNightVisionEffect(player, active && ProjectYNvgStorage.isNvg(current) && !player.isSpectator());
            }
        }
    }

    private static void updateNightVisionEffect(ServerPlayer player, boolean active) {
        var data = player.getPersistentData();
        if (active) {
            MobEffectInstance existing = player.getEffect(MobEffects.NIGHT_VISION);
            // Keep duration well above 200 ticks so vanilla never enters its low-time flicker;
            // hide particles and watch/GUI icon because NVG state is an equipment toggle.
            if (existing == null || existing.getDuration() <= NIGHT_VISION_REFRESH_THRESHOLD
                    || existing.isVisible() || existing.showIcon()) {
                player.addEffect(new MobEffectInstance(
                        MobEffects.NIGHT_VISION, NIGHT_VISION_DURATION_TICKS, 0, false, false, false));
            }
            data.putBoolean(NVG_EFFECT_APPLIED_KEY, true);
        } else if (data.getBoolean(NVG_EFFECT_APPLIED_KEY)) {
            player.removeEffect(MobEffects.NIGHT_VISION);
            data.remove(NVG_EFFECT_APPLIED_KEY);
        }
    }
}
