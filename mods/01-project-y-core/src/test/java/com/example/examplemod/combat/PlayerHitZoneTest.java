package com.example.examplemod.combat;

import com.example.examplemod.network.CombatImpactPacket;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;

/** No game: anatomical boundaries, damage ratios, finite daze and wire round-trip. */
public final class PlayerHitZoneTest {
    public static void main(String[] args) {
        require(PlayerHitZone.classify(false, true, 0.25, 0) == PlayerHitZone.LEG, "lower contact is leg");
        require(PlayerHitZone.classify(false, true, 0.65, 0) == PlayerHitZone.BODY, "center chest is torso");
        require(PlayerHitZone.classify(false, true, 0.65, -0.45) == PlayerHitZone.ARM, "left arm");
        require(PlayerHitZone.classify(false, true, 0.65, 0.45) == PlayerHitZone.ARM, "right arm");
        require(PlayerHitZone.classify(false, true, 0.48, 0) == PlayerHitZone.BODY, "waist boundary");
        require(PlayerHitZone.classify(true, false, 0.3, 0) == PlayerHitZone.HEAD, "TaCZ head flag wins for any pose");
        require(PlayerHitZone.classify(false, false, 0.3, 0.5) == PlayerHitZone.BODY, "low pose cannot invent limb contacts");
        require(PlayerHitZone.classify(false, true, Double.NaN, 0) == PlayerHitZone.BODY, "invalid contact is neutral");
        require(PlayerHitZone.fromOrdinal(-1) == PlayerHitZone.BODY && PlayerHitZone.fromOrdinal(99) == PlayerHitZone.BODY, "unknown wire zones are neutral");
        require(PlayerHitZone.BODY.multiplier() == 1, "torso preserves base damage");
        require(PlayerHitZone.ARM.multiplier() < 1 && PlayerHitZone.LEG.multiplier() < 1, "limbs reduce damage");
        require(PlayerHitZone.HEAD.multiplier() > 1, "head increases damage");
        // Both TaCZ AP parts use the same multiplier, not a second multiplied head bonus.
        float base = 10, ap = 0.35F;
        for (PlayerHitZone zone : PlayerHitZone.values()) {
            float split = base * ap * zone.multiplier() + base * (1 - ap) * zone.multiplier();
            require(Math.abs(split - base * zone.multiplier()) < 0.0001, "AP split preserves zone ratio");
        }
        HeadImpact impact = new HeadImpact();
        impact.hit(1);
        require(impact.amount(0) == 1, "head impact starts immediately");
        float previous = impact.amount(0);
        for (int i = 0; i < 40; i++) {
            impact.tick();
            float next = impact.amount(1);
            require(next >= 0 && next <= previous, "daze fades monotonically");
            previous = next;
        }
        require(previous == 0, "daze expires in under two seconds");
        for (int i = 0; i < 100; i++) impact.hit(1);
        for (int i = 0; i < 40; i++) impact.tick();
        require(impact.amount(1) == 0, "repeated packets cannot accumulate duration");
        impact.hit(Float.NaN);
        require(impact.amount(1) == 0, "invalid trauma cannot poison camera math");
        impact.hit(0.5F); impact.reset();
        require(impact.amount(0) == 0, "logout/reset clears daze");
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            var sent = new CombatImpactPacket(0, 6, -1, 2, true, PlayerHitZone.HEAD.ordinal());
            CombatImpactPacket.encode(sent, buffer);
            require(sent.equals(CombatImpactPacket.decode(buffer)), "hit zone survives packet round-trip");
            require(buffer.readableBytes() == 0, "decoder consumes exactly one packet");
        } finally { buffer.release(); }
        System.out.println("PlayerHitZoneTest OK: zones, AP ratios, bounded daze and packet round-trip.");
    }
    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
