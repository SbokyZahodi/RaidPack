package com.raidpack.client.watch;

import com.raidpack.ExampleMod;
import com.raidpack.client.RaidTransitionClient;
import com.raidpack.content.watch.WatchInspectMotion;
import com.raidpack.content.watch.WatchInspectPacket;
import com.raidpack.network.ModNetworking;
import com.raidpack.compat.firstperson.FirstPersonItemUseBridge;
import com.raidpack.compat.tacz.WatchGunCompat;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.logging.LogUtils;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.Item;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import org.lwjgl.glfw.GLFW;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class WatchClient {
    private static final KeyMapping LOOK = new KeyMapping("key.raidpack.inspect_watch", KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_O, "key.categories.raidpack");
    private static final WatchInspectMotion MOTION = new WatchInspectMotion();
    private static final Map<UUID, Remote> REMOTE = new HashMap<>();
    private static LocalPlayer owner;
    private static ClientLevel world;
    private static boolean blockedUntilRelease, sentLooking;
    private static int slot = -1, heartbeat;
    private static Item main, off;
    private static HumanoidArm mainArm;

    private WatchClient() { }

    // FPM intercepts equipment getters. This policy must only read scene state and the real inventory.
    public static boolean ownsHands(LocalPlayer player) {
        return owner == player && world == player.level() && player.isAlive() && !player.isSpectator()
                && !player.isInvisible() && !com.raidpack.client.AnomalyReactionClient.isActive(player)
                && MOTION.isActive();
    }

    public static WatchInspectMotion.Frame frame(AbstractClientPlayer player, float partial) {
        if (player == owner) return MOTION.sample(partial);
        Remote remote = REMOTE.get(player.getUUID());
        return remote == null ? new WatchInspectMotion.Frame(0, 0, 0) : remote.motion.sample(partial);
    }

    public static void acceptSync(UUID player, boolean looking) {
        if (owner != null && owner.getUUID().equals(player)) {
            // Local prediction owns its tick clock; delayed stop/start echoes must not cancel a new press.
            return;
        }
        REMOTE.computeIfAbsent(player, id -> new Remote()).looking = looking;
    }

    /** Combat inputs release the watch, and a still-held inspect key cannot restart it. */
    public static void interrupt() { blockedUntilRelease = true; }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (owner != player || world != mc.level || player == null || !player.isAlive()
                || player.isSpectator() || player.isInvisible()) {
            if (sentLooking && mc.getConnection() != null) ModNetworking.sendToServer(new WatchInspectPacket(false));
            clear();
            owner = player;
            world = mc.level;
        }
        if (player == null || mc.level == null || !player.isAlive() || player.isSpectator()
                || player.isInvisible() || mc.isPaused()) return;

        boolean down = LOOK.isDown();
        while (LOOK.consumeClick()) { /* hold binding; do not accumulate repeat clicks */ }
        if (!down) blockedUntilRelease = false;
        var inventory = player.getInventory();
        Item currentMain = inventory.getSelected().getItem();
        Item currentOff = inventory.offhand.get(0).getItem();
        boolean changed = slot >= 0 && (slot != inventory.selected || main != currentMain || off != currentOff
                || mainArm != player.getMainArm());
        if (changed || mc.screen != null || player.isUsingItem() || player.isSleeping()
                || player.isSwimming() || player.isFallFlying() || mc.options.keyAttack.isDown()
                || mc.options.keyUse.isDown() || WatchGunCompat.busy(player)
                || com.raidpack.movement.ladder.LadderClimbClient.isLocalClimbing()
                || (player.onClimbable() && !player.onGround())
                || com.raidpack.client.AnomalyReactionClient.isActive(player)
                || RaidTransitionClient.blackAlpha() > 0)
            blockedUntilRelease = down;
        slot = inventory.selected;
        main = currentMain;
        off = currentOff;
        mainArm = player.getMainArm();
        boolean looking = down && !blockedUntilRelease;
        MOTION.tick(looking);
        if (looking != sentLooking || looking && ++heartbeat >= 20) {
            ModNetworking.sendToServer(new WatchInspectPacket(looking));
            sentLooking = looking;
            heartbeat = 0;
        }

        REMOTE.entrySet().removeIf(entry -> mc.level.getPlayerByUUID(entry.getKey()) == null);
        for (var entry : REMOTE.entrySet()) {
            var remotePlayer = mc.level.getPlayerByUUID(entry.getKey());
            Remote remote = entry.getValue();
            if (remotePlayer == null || !remotePlayer.isAlive()) remote.motion.reset();
            else remote.motion.tick(remote.looking);
        }
    }

    private static void clear() {
        MOTION.reset();
        REMOTE.clear();
        owner = null;
        world = null;
        blockedUntilRelease = sentLooking = false;
        slot = -1;
        main = off = null;
        mainArm = null;
        heartbeat = 0;
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) { clear(); }

    private static final class Remote {
        final WatchInspectMotion motion = new WatchInspectMotion();
        boolean looking;
    }

    @Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class Setup {
        @SubscribeEvent
        public static void keys(RegisterKeyMappingsEvent event) { event.register(LOOK); }

        @SubscribeEvent
        public static void setup(FMLClientSetupEvent event) {
            event.enqueueWork(() -> {
                // The raised wrist is drawn here, so FPM must stop drawing the player body's arms.
                FirstPersonItemUseBridge.registerScene(entity -> entity instanceof LocalPlayer local && ownsHands(local));
                if (!ModList.get().isLoaded("playeranimator")) return;
                try {
                    Class.forName("com.raidpack.compat.playeranimator.WatchPlayerAnimator")
                            .getMethod("register").invoke(null);
                } catch (ReflectiveOperationException exception) {
                    LogUtils.getLogger().warn("RaidPack: unable to register watch body pose", exception);
                }
            });
        }
    }
}
