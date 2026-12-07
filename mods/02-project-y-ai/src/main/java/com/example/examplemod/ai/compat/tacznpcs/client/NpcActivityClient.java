package com.example.examplemod.ai.compat.tacznpcs.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.ai.ambient.NpcActivity;
import com.example.examplemod.ai.ambient.NpcActivityPacket;
import com.example.examplemod.ai.ambient.NpcPose;
import mod.cdv.tnpc.entity.AutoGunOperator;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Mob;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class NpcActivityClient {
    private record State(NpcActivity previous, NpcActivity current, long received, ShambleTravel travel) {}

    private static final class ShambleTravel {
        private double x, z;
        private boolean initialized;
        private float previousDistance, distance, previousWeight, weight;

        ShambleTravel(long personality) {
            previousDistance = distance = Math.floorMod(personality >>> 1, 64) * NpcPose.SHAMBLE_CYCLE_BLOCKS / 64;
        }

        void tick(Mob npc) {
            double nextX = npc.getX(), nextZ = npc.getZ();
            double moved = initialized ? Math.hypot(nextX - x, nextZ - z) : 0;
            x = nextX;
            z = nextZ;
            initialized = true;
            previousDistance = distance;
            previousWeight = weight;
            boolean walking = moved > .002 && moved < .3 && npc.onGround();
            if (walking) distance += (float) moved;
            if (distance >= NpcPose.SHAMBLE_CYCLE_BLOCKS) {
                distance -= NpcPose.SHAMBLE_CYCLE_BLOCKS;
                previousDistance -= NpcPose.SHAMBLE_CYCLE_BLOCKS;
            }
            weight = Mth.approach(weight, walking ? 1 : 0, walking ? .25F : .20F);
        }

        NpcPose.Frame sample(long personality, float time, float partial) {
            return NpcPose.shamble(personality, time, Mth.lerp(partial, previousDistance, distance),
                    Mth.lerp(partial, previousWeight, weight));
        }
    }

    private static final Map<UUID, State> STATES = new HashMap<>();
    private static ClientLevel world;
    private NpcActivityClient() {}

    public static void accept(NpcActivityPacket packet) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return;
        if (world != level) { STATES.clear(); world = level; }
        if (packet.activity() == NpcActivity.READY.id && packet.since() == 0) {
            STATES.remove(packet.entity()); return;
        }
        NpcActivity activity = NpcActivity.fromId(packet.activity());
        State previous = STATES.get(packet.entity());
        if (previous != null && previous.current == activity) return;
        if (STATES.size() >= 1024 && previous == null) return;
        NpcActivity from = previous == null ? NpcActivity.RELAXED : previous.current;
        ShambleTravel travel = null;
        if (activity == NpcActivity.SHAMBLE || from == NpcActivity.SHAMBLE) {
            travel = previous != null && previous.travel != null ? previous.travel
                    : new ShambleTravel(packet.entity().getLeastSignificantBits());
        }
        STATES.put(packet.entity(), new State(from, activity, level.getGameTime(), travel));
    }

    public static NpcActivity activity(Mob npc) {
        State state = STATES.get(npc.getUUID());
        return state == null ? NpcActivity.READY : state.current;
    }

    public static NpcPose.Frame pose(Mob npc, float time, float stride, float movement) {
        State state = STATES.get(npc.getUUID());
        NpcActivity current = state == null ? NpcActivity.READY : state.current;
        long personality = npc.getUUID().getLeastSignificantBits();
        float partial = Mth.clamp(time - npc.tickCount, 0, 1);
        NpcPose.Frame target = current == NpcActivity.SHAMBLE ? state.travel.sample(personality, time, partial)
                : NpcPose.sample(current, personality, time, stride, movement);
        if (state == null) return target;
        float progress = (npc.level().getGameTime() + partial - state.received) / 10F;
        if (progress >= 1) return target;
        NpcPose.Frame previous = state.previous == NpcActivity.SHAMBLE ? state.travel.sample(personality, time, partial)
                : NpcPose.sample(state.previous, personality, time, stride, movement);
        return NpcPose.blend(previous, target, progress);
    }

    @SubscribeEvent public static void move(LivingEvent.LivingTickEvent event) {
        if (!(event.getEntity() instanceof AutoGunOperator npc) || npc.level() != world) return;
        State state = STATES.get(npc.getUUID());
        if (state != null && state.travel != null && (state.current == NpcActivity.SHAMBLE
                || npc.level().getGameTime() - state.received < 10)) state.travel.tick(npc);
    }

    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.END && Minecraft.getInstance().level != world) {
            STATES.clear(); world = Minecraft.getInstance().level;
        }
    }
}
