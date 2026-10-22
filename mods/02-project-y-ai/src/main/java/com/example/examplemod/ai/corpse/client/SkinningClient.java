package com.example.examplemod.ai.corpse.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.ai.corpse.SkinningCancelPacket;
import com.example.examplemod.ai.corpse.SkinningMotion;
import com.example.examplemod.ai.corpse.SkinningSyncPacket;
import com.example.examplemod.network.ModNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Shared fixed-tick clock for both cameras and observers; no render callback mutates it. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class SkinningClient {
    public static final class State {
        public final AbstractClientPlayer player;
        public final boolean right;
        private final long start;
        private final int slot;
        private final ItemStack held;
        private float age, previousAge, stoppedAt = -1;
        private int returning, previousReturning;
        private State(AbstractClientPlayer player, float age, long start) {
            this.player = player;
            this.start = start;
            right = player.getMainArm() == HumanoidArm.RIGHT;
            slot = player.getInventory().selected;
            held = player.getInventory().getSelected().copy();
            this.age = previousAge = age;
        }
        public float age(float partial) { return stoppedAt >= 0 ? stoppedAt : previousAge + (age-previousAge)*partial; }
        public float exit(float partial) {
            return stoppedAt < 0 ? 0 : SkinningMotion.smooth((previousReturning+(returning-previousReturning)*partial)/SkinningMotion.RETURN_TICKS);
        }
        public float weight(float partial) { return SkinningMotion.visibility(age(partial))*(1-exit(partial)); }
        private boolean matches() {
            return player.isAlive() && !player.isRemoved() && !player.isSpectator() && !player.isUsingItem()
                    && slot == player.getInventory().selected && right == (player.getMainArm() == HumanoidArm.RIGHT)
                    && ItemStack.isSameItemSameTags(held, player.getInventory().getSelected());
        }
        private void cancel() { if (stoppedAt < 0) { stoppedAt = age; returning = previousReturning = 0; } }
    }
    private static final Map<UUID, State> STATES = new HashMap<>();
    private static ClientLevel world;
    private SkinningClient() { }

    private static void world() {
        ClientLevel level = Minecraft.getInstance().level;
        if (level != world) { STATES.clear(); world = level; }
    }

    public static void accept(SkinningSyncPacket packet) {
        world();
        if (world == null) return;
        State state = STATES.get(packet.player());
        if (packet.cancel()) { if (state != null && state.start == packet.start()) state.cancel(); return; }
        // A new server-authorized cut may arrive during the last interpolated frame of the old one.
        // Only a duplicate/older start is ignored; stale cancel packets are matched above by start.
        if (state != null && packet.start() <= state.start) return;
        var player = world.getPlayerByUUID(packet.player());
        float age = Math.max(0, world.getGameTime()-packet.start());
        if (player instanceof AbstractClientPlayer client && age < SkinningMotion.DURATION)
            STATES.put(packet.player(), new State(client, age, packet.start()));
        if (player == Minecraft.getInstance().player) com.example.examplemod.client.watch.WatchClient.interrupt();
    }

    public static State state(AbstractClientPlayer player) {
        State state = STATES.get(player.getUUID());
        return world == player.level() && state != null && state.player == player && state.matches() ? state : null;
    }

    public static boolean ownsHands(AbstractClientPlayer player) { return state(player) != null; }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        world();
        Minecraft mc = Minecraft.getInstance();
        if (world == null || mc.isPaused()) return;
        var iterator = STATES.values().iterator();
        while (iterator.hasNext()) {
            State state = iterator.next();
            if (!state.matches()) {
                if (state.player == mc.player) ModNetworking.sendToServer(new SkinningCancelPacket(state.start));
                iterator.remove();
                continue;
            }
            if (state.stoppedAt < 0 && state.player == mc.player && mc.screen != null) {
                state.cancel();
                ModNetworking.sendToServer(new SkinningCancelPacket(state.start));
            }
            state.previousAge = state.age;
            state.previousReturning = state.returning;
            if (state.stoppedAt < 0) state.age++;
            else state.returning++;
            if (state.age > SkinningMotion.DURATION || state.returning > SkinningMotion.RETURN_TICKS) iterator.remove();
        }
    }
}
