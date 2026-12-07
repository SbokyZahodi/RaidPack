package com.example.examplemod.pda;

import com.example.examplemod.network.PdaOfferBoardPacket;
import com.example.examplemod.network.RefusePdaTaskPacket;
import com.example.examplemod.network.SyncPdaRatingPacket;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;

import java.util.List;

/** Offline wire checks: clients must see the same board revision and price the server charges. */
public final class PdaOfferBoardPacketTest {
    public static void main(String[] args) {
        requestRoundTrip(new PdaOfferBoardPacket(false, 0L, 0));
        requestRoundTrip(new PdaOfferBoardPacket(true, 42L, 40_000, "one_contract"));
        refusalRoundTrip(new RefusePdaTaskPacket("", 0));
        refusalRoundTrip(new RefusePdaTaskPacket("of0c1abcde", 3_250));
        refusalRoundTrip(new RefusePdaTaskPacket("ra_0123456789abcdef0123456789abcdef",
                Integer.MAX_VALUE));
        rolledTargetsRoundTrip();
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

    private static void refusalRoundTrip(RefusePdaTaskPacket request) {
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            RefusePdaTaskPacket.encode(request, buffer);
            if (!request.equals(RefusePdaTaskPacket.decode(buffer)) || buffer.isReadable()) {
                throw new AssertionError("Refusal request changed in transit: " + request);
            }
        } finally {
            buffer.release();
        }
    }

    private static void rolledTargetsRoundTrip() {
        var gear = List.of(new SyncPdaRatingPacket.ItemView("rifle_sks", 1));
        var active = new SyncPdaRatingPacket.TaskSnapshot("rolled_active", 3, 7, "progress",
                0, 0, 0, 0, List.of(), "CONTRACT_NPC", 2, 2, 22_000, 40, "", 0, gear, "military");
        var offer = new SyncPdaRatingPacket.OfferSnapshot("rolled_offer", 3, "CONTRACT_ITEMS", 2,
                42_000, 45, "", gear, 60_000, "examplemod:sealed_research_container", 1);
        var packet = new SyncPdaRatingPacket(100, List.of(0, 0, 0, 0), List.of(), List.of(active),
                List.of(offer), 123L, 42L, 20_000, 80_000, true);
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            SyncPdaRatingPacket.encode(packet, buffer);
            if (!packet.equals(SyncPdaRatingPacket.decode(buffer)) || buffer.isReadable())
                throw new AssertionError("Rolled target, quantity or promised gear changed in transit");
        } finally { buffer.release(); }
    }

    private static void snapshotRoundTrip(int price, int balance, boolean allowed) {
        var items = List.of(new SyncPdaRatingPacket.ItemView("medkit", 2));
        var active = List.of(new SyncPdaRatingPacket.TaskSnapshot(
                "active_offer", 1, 3, "target", -25, 64, 30, 4, List.of(),
                "TERRITORY_CHECK", 0, QuestLocation.AGROPROM.level(), 500, 40,
                "URGENT", 1, items));
        var offers = List.of(new SyncPdaRatingPacket.OfferSnapshot(
                "available_offer", 1, "CONTRACT_DOSIMETERS", 1, 30_000, 40, "", items, 40_000));
        for (int rating : new int[]{0, 999, 1_000, 1_999, 2_000, 3_999, 4_000, 5_999, 6_000, 10_000}) {
            var reputations = List.of(0, 1_234, 10_000, rating);
            var snapshot = new SyncPdaRatingPacket(rating, reputations, List.of(),
                    active, offers, 1_900_000_000_000L, 123L, price, balance, allowed);
            FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
            try {
                SyncPdaRatingPacket.encode(snapshot, buffer);
                var decoded = SyncPdaRatingPacket.decode(buffer);
                if (snapshot.rating() != decoded.rating()
                        || !reputations.equals(decoded.factionReputations())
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
        // Reputation values outside the limits must be clamped, never trusted as-is.
        var clamped = new SyncPdaRatingPacket(0, List.of(-5, 12_345, Integer.MAX_VALUE, 0),
                List.of(), List.of(), List.of(), 0L, 0L, 10_000, 0, false);
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            SyncPdaRatingPacket.encode(clamped, buffer);
            var decoded = SyncPdaRatingPacket.decode(buffer);
            if (!decoded.factionReputations().equals(List.of(0, 10_000, 10_000, 0))
                    || buffer.isReadable()) {
                throw new AssertionError("Faction reputation wire clamp failed: "
                        + decoded.factionReputations());
            }
        } finally {
            buffer.release();
        }
    }
}
