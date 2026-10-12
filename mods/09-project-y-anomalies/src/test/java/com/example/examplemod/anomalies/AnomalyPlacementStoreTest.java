package com.example.examplemod.anomalies;

import com.example.examplemod.network.AnomalyFieldSyncPacket;
import com.example.examplemod.network.ZoneEditorDataPacket;
import com.example.examplemod.region.ZoneAnnotationStore;
import com.example.examplemod.region.ZoneRegion;
import com.example.examplemod.region.ZoneRegionStore;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Offline persistence and packet checks; does not start a server or game client. */
public final class AnomalyPlacementStoreTest {
    public static void main(String[] args) {
        String overworld = "minecraft:overworld";
        String nether = "minecraft:the_nether";
        BlockPos ground = new BlockPos(-17000, 64, 33000);
        AnomalyPlacementStore placements = new AnomalyPlacementStore();
        List<AnomalyInstance> expected = new ArrayList<>();
        for (AnomalyType type : AnomalyType.values()) {
            expected.add(placements.place(overworld, ground, type));
        }
        expected.add(placements.place(nether, ground, AnomalyType.ELECTRA));
        check(placements.isDirty(), "new placements must be persisted");
        for (AnomalyInstance instance : expected) {
            ZoneRegion bounds = instance.region();
            check(bounds.sizeX() == 3 && bounds.sizeY() == 2 && bounds.sizeZ() == 3,
                    "every type must retain the fixed footprint");
            check(bounds.min().equals(ground.offset(-1, 0, -1))
                            && bounds.max().equals(ground.offset(1, 1, 1)),
                    "placement must stay centred on the clicked ground");
        }
        placements = AnomalyPlacementStore.load(placements.save(new CompoundTag()));
        check(List.copyOf(placements.all()).equals(expected),
                "restart must preserve ids, types, dimensions and geometry");
        check(placements.inDimension(overworld).size() == AnomalyType.values().length
                        && placements.inDimension(nether).size() == 1,
                "fields at the same coordinates in different dimensions must stay separate");

        ZoneRegionStore regions = new ZoneRegionStore();
        ZoneRegion safeZone = new ZoneRegion("test_safe", "safe", overworld, ground, ground);
        regions.put(safeZone);
        ZoneEditorDataPacket editor = ZoneEditorDataPacket.from(regions, new ZoneAnnotationStore());
        check(editor.regions().equals(List.of(safeZone)), "point placements must not populate F8");
        regions.removeExcept(Set.of());
        check(placements.all().size() == expected.size(), "zone imports must not remove point placements");

        AnomalyInstance removed = expected.remove(0);
        check(placements.remove(removed.region().id()), "existing point must be removable");
        check(placements.isDirty(), "removal must be persisted");
        check(!placements.remove(removed.region().id()), "a removed point must not remain in storage");
        placements = AnomalyPlacementStore.load(placements.save(new CompoundTag()));
        check(List.copyOf(placements.all()).equals(expected), "removed points must not return after restart");

        CompoundTag saved = placements.save(new CompoundTag());
        saved.getList("anomalies", Tag.TAG_COMPOUND).add(new CompoundTag());
        ZoneRegion unknown = new ZoneRegion("unknown", "unknown_type", overworld, ground, ground);
        saved.getList("anomalies", Tag.TAG_COMPOUND).add(unknown.save());
        check(List.copyOf(AnomalyPlacementStore.load(saved).all()).equals(expected),
                "malformed entries must not prevent recovery of valid placements");

        List<AnomalyFieldSyncPacket.FieldData> fields = new ArrayList<>();
        for (int index = 0; index < 300; index++) {
            fields.add(new AnomalyFieldSyncPacket.FieldData("electra", overworld,
                    index * 4, 64, 0, index * 4 + 2, 65, 2));
        }
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            AnomalyFieldSyncPacket.encode(new AnomalyFieldSyncPacket(fields), buffer);
            check(AnomalyFieldSyncPacket.decode(buffer).fields().equals(fields),
                    "a placement snapshot above 256 fields must reach clients intact");
            check(!buffer.isReadable(), "the entire snapshot must be consumed");
        } finally {
            buffer.release();
        }
        System.out.println("AnomalyPlacementStoreTest passed");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
