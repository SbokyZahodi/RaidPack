package com.raidpack.network;

import com.raidpack.client.SimulationSquadStatus;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.client.resources.language.I18n;
import java.util.List;
import java.util.UUID;

/** Offline packet checks, including Unicode diagnostics and distinction between loading and spawning. */
public final class SimulationSquadsPacketTest {
    public static void main(String[] args) {
        var failed = new SyncSimulationSquadsPacket.Squad(UUID.randomUUID(), "squad_delta", "VIRTUAL", 0,
                "project_y:roam", 1, -5243.5, 75.81251, 2414.5, 4, 4, "NO_VALID_SLOTS", 300,
                "участник 4/4: нет опоры в пределах 3 блоков по горизонтали и ±6 по высоте");
        var loading = new SyncSimulationSquadsPacket.Squad(UUID.randomUUID(), "patrol_farm", "ACTIVE", 1,
                "project_y:roam", 0, -5448.5, 73.5, 2335.5, 4, 4, "CHUNKS_NOT_READY", 302,
                "участник 2/4: ожидание загрузки сущности");
        for (var squads : List.of(List.<SyncSimulationSquadsPacket.Squad>of(), List.of(failed, loading))) {
            var packet = new SyncSimulationSquadsPacket("minecraft:overworld", squads);
            FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
            try {
                SyncSimulationSquadsPacket.encode(packet, buffer);
                check(packet.equals(SyncSimulationSquadsPacket.decode(buffer)) && !buffer.isReadable(),
                        "wire preserves fractional height, members and diagnostics");
            } finally { buffer.release(); }
        }
        String label = SimulationSquadStatus.describe(failed.presence(), failed.denial(), failed.denialDetail());
        check(label.contains("участник 4/4") && label.contains("опоры"), "map identifies the failed member and reason");
        String active = SimulationSquadStatus.describe(loading.presence(), loading.denial(), "");
        check(active.equals(I18n.get("g1.squad.waiting_entities")) && !active.toLowerCase().contains("refusal") && !active.contains("otkaz"),
                "active group loading is not presented as a spawn refusal");
        check(SimulationSquadStatus.describe("VIRTUAL", "CHUNKS_NOT_READY", "").equals(I18n.get("g1.squad.waiting_chunks")),
                "virtual group is waiting for terrain");
        check(SimulationSquadStatus.describe("FINISHED", "NO_VALID_SLOTS", "old denial").isEmpty(),
                "finished group does not show historical spawning failures");
        check(SimulationSquadStatus.describe("ACTIVE", "NONE", "old denial").isEmpty(), "successful group has no denial label");
        System.out.println("SimulationSquadsPacketTest: packet and diagnostic checks passed");
    }
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
