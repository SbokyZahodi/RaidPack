package com.example.examplemod.pda;

import com.example.examplemod.network.PdaOfferBoardPacket;
import com.example.examplemod.network.SyncPdaReputationPacket;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;

import java.util.Arrays;
import java.util.List;

/** Offline wire checks: clients must see the same board revision and price the server charges. */
public final class PdaOfferBoardPacketTest {
    public static void main(String[] args) {
        requestRoundTrip(new PdaOfferBoardPacket(false, 0L, 0));
        for (int count : new int[]{0, 1, 2, 3, Integer.MAX_VALUE}) {
            int price = OfferEconomy.refreshPriceFor(count);
            requestRoundTrip(new PdaOfferBoardPacket(true, 42L + count, price));
            snapshotRoundTrip(price, price - 1, false);
            snapshotRoundTrip(price, price, true);
            snapshotRoundTrip(price, Integer.MAX_VALUE, true);
        }
        System.out.println("PDA board packets: request and snapshot round trips passed (no game started).");
    }

    private static void requestRoundTrip(PdaOfferBoardPacket request) {
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            PdaOfferBoardPacket.encode(request, buffer);
            if (!request.equals(PdaOfferBoardPacket.decode(buffer)) || buffer.isReadable()) {
                throw new AssertionError("Board request changed in transit: " + request);
            }
        } finally {
            buffer.release();
        }
    }

    private static void snapshotRoundTrip(int price, int balance, boolean allowed) {
        var items = List.of(new SyncPdaReputationPacket.ItemView("bandage", 2));
        var active = List.of(new SyncPdaReputationPacket.TaskSnapshot(
                "active_offer", 1, 3, "target", -25, 64, 30, 4));
        var offers = List.of(new SyncPdaReputationPacket.OfferSnapshot(
                "available_offer", 0, "TERRITORY_CHECK", 1, 5_000, 20, items));
        var snapshot = new SyncPdaReputationPacket(new int[]{100, 200}, List.of(),
                active, offers, 1_900_000_000_000L, 123L, price, balance, allowed);
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            SyncPdaReputationPacket.encode(snapshot, buffer);
            var decoded = SyncPdaReputationPacket.decode(buffer);
            if (!Arrays.equals(snapshot.reputation(), decoded.reputation())
                    || !snapshot.completedTasks().equals(decoded.completedTasks())
                    || !active.equals(decoded.activeTasks()) || !offers.equals(decoded.offers())
                    || decoded.nextRotationAt() != snapshot.nextRotationAt()
                    || decoded.boardRevision() != snapshot.boardRevision()
                    || decoded.refreshPrice() != price || decoded.roubles() != balance
                    || decoded.refreshAllowed() != allowed || buffer.isReadable()) {
                throw new AssertionError("Board snapshot changed in transit: " + decoded);
            }
        } finally {
            buffer.release();
        }
    }
}
