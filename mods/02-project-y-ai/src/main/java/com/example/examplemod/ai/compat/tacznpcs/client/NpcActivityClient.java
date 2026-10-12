package com.example.examplemod.ai.compat.tacznpcs.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.ai.ambient.NpcActivity;
import com.example.examplemod.ai.ambient.NpcActivityPacket;
import com.example.examplemod.ai.ambient.NpcPose;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Mob;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class NpcActivityClient {
    private record State(NpcActivity previous, NpcActivity current, long received) {}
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
        STATES.put(packet.entity(), new State(previous == null ? NpcActivity.RELAXED : previous.current,
                activity, level.getGameTime()));
    }

    public static NpcActivity activity(Mob npc) {
        State state = STATES.get(npc.getUUID());
        return state == null ? NpcActivity.READY : state.current;
    }

    public static NpcPose.Frame pose(Mob npc, float time, float stride, float movement) {
        State state = STATES.get(npc.getUUID());
        NpcActivity current = state == null ? NpcActivity.READY : state.current;
        long personality = npc.getUUID().getLeastSignificantBits();
        NpcPose.Frame target = NpcPose.sample(current, personality, time, stride, movement);
        if (state == null) return target;
        float partial = time - npc.tickCount;
        float progress = (npc.level().getGameTime() + partial - state.received) / 10F;
        if (progress >= 1) return target;
        return NpcPose.blend(NpcPose.sample(state.previous, personality, time, stride, movement), target, progress);
    }

    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.END && Minecraft.getInstance().level != world) {
            STATES.clear(); world = Minecraft.getInstance().level;
        }
    }
}
