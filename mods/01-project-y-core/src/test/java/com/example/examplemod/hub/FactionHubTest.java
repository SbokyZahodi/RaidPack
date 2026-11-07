package com.example.examplemod.hub;

import com.example.examplemod.network.*;
import io.netty.buffer.Unpooled;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import java.util.HashSet;
import java.util.Set;

/** Authored geometry contracts, return persistence, faction access and packet round trips. */
public final class FactionHubTest {
    public static void main(String[] args) {
        require(FactionHubs.ALL.size() == 2, "two active faction bases");
        require(FactionHubs.forFaction(2) == null, "mercenaries have no active hub after the X-18 rollback");
        require(FactionHubs.forFaction(3) == null, "merchants have no hub");
        require(FactionHubs.forFaction(-1) == null && FactionHubs.forFaction(42) == null, "invalid factions rejected");
        Set<Integer> factions = new HashSet<>();
        Set<String> ids = new HashSet<>();
        for (var hub : FactionHubs.ALL) {
            require(factions.add(hub.faction()), "unique faction");
            require(hub.faction() >= 0 && hub.faction() < 2, "known faction");
            require(hub.stations().size() >= 6, "inhabited base");
            inside(hub, hub.arrival());
            Set<String> roles = new HashSet<>();
            for (var station : hub.stations()) {
                require(ids.add(station.id()), "unique station id");
                require(station.id().length() <= 28, "station fits entity spawn packet");
                require(!station.suit().isBlank() && !station.name().isBlank(), "authored NPC appearance");
                require(com.example.examplemod.content.LegacyArmorBalance.definition(station.suit()) != null,
                        "NPC suit exists in the installed project catalog");
                inside(hub, station.position());
                roles.add(station.role());
            }
            require(roles.containsAll(Set.of("commander", "medic", "technician", "guard")), "base services and security");
        }
        CompoundTag data = new CompoundTag();
        require(!HubVisitData.active(data), "no visit on new character");
        HubVisitData.begin(data, "scientists", "minecraft:overworld", -2.5, 70, 8.5, 90, 12);
        var saved = data.copy(); // saved player survives a disconnect / process restart
        HubVisitData.begin(saved, "mercnet", "minecraft:overworld", 999, 80, 999, 0, 0);
        var anchor = saved.getCompound(HubVisitData.KEY);
        require(anchor.getDouble("X") == -2.5 && anchor.getDouble("Y") == 70 && anchor.getDouble("Z") == 8.5,
                "switching hubs preserves original return position");
        require(anchor.getFloat("Yaw") == 90 && anchor.getFloat("Pitch") == 12, "return orientation preserved");
        require(anchor.getString("Hub").equals("mercnet"), "current hub updated");
        HubVisitData.clear(saved);
        require(!HubVisitData.active(saved), "return clears visit");
        require(HubVisitData.active(data), "save snapshots do not alias");
        for (int mask = 0; mask < 64; mask++) {
            boolean raid = (mask & 1) != 0, deploy = (mask & 2) != 0, returning = (mask & 4) != 0;
            boolean visit = (mask & 8) != 0, hub = (mask & 16) != 0, base = (mask & 32) != 0;
            String error = HubTravelRules.error(raid, deploy, returning, visit, hub, base);
            if (raid || deploy || returning) require(error.equals("hub.examplemod.raid"), "no raid escape through any hub/origin state");
            else require(error.isEmpty() == (visit || hub || base), "base access and persistent return are the only travel origins");
        }
        for (int faction : new int[] {-2, -1, 0, 1, 2, 3, Integer.MAX_VALUE}) {
            var b = new FriendlyByteBuf(Unpooled.buffer());
            try { HubTravelPacket.encode(new HubTravelPacket(faction), b);
                require(HubTravelPacket.decode(b).faction() == faction && b.readableBytes() == 0, "travel wire contract");
            } finally { b.release(); }
        }
        var b = new FriendlyByteBuf(Unpooled.buffer());
        try {
            var packet = new HubStatePacket("scientists", "hub.examplemod.raid", "", false);
            HubStatePacket.encode(packet, b);
            require(packet.equals(HubStatePacket.decode(b)) && b.readableBytes() == 0, "state wire contract");
        } finally { b.release(); }
        b = new FriendlyByteBuf(Unpooled.buffer());
        try {
            var packet = new HubNpcStatePacket(87, 1, "sci_medic", 12000, "hub.examplemod.no_money", false);
            HubNpcStatePacket.encode(packet, b);
            require(packet.equals(HubNpcStatePacket.decode(b)) && b.readableBytes() == 0, "service response never loses opening/update flag");
        } finally { b.release(); }
        b = new FriendlyByteBuf(Unpooled.buffer());
        try {
            var packet = new HubNpcActionPacket(87, 2);
            HubNpcActionPacket.encode(packet, b);
            require(packet.equals(HubNpcActionPacket.decode(b)) && b.readableBytes() == 0, "service action wire contract");
        } finally { b.release(); }
        System.out.println("Faction hubs: catalog, stations, original return anchor and packet contracts passed (no game started).");
    }
    private static void inside(FactionHubs.Hub hub, FactionHubs.Position p) {
        require(Double.isFinite(p.x()) && Double.isFinite(p.y()) && Double.isFinite(p.z()) && Float.isFinite(p.yaw()), "finite position");
        require(hub.bounds().contains(p.x(), p.y(), p.z()), "station/arrival inside authored safe volume");
    }
    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
