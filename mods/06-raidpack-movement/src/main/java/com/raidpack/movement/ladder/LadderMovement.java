package com.raidpack.movement.ladder;

import com.raidpack.ExampleMod;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Shared server + client physics for accelerated tactical rail-slide descent on ladders.
 *
 * <p>Climbing upward keeps crisp responsive speed, holding Shift brakes immediately to a
 * rock-solid 4-point hold, and descending without Shift accelerates smoothly into a controlled
 * rail-slide (~4.6 m/s instead of vanilla's sluggish 3.0 m/s) with fall distance continuously
 * reset so landing at the bottom never inflicts false fall damage.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class LadderMovement {
    /** Accelerated downward rail-slide speed (blocks/tick = ~4.6 m/s; vanilla is -0.15 = 3.0 m/s). */
    public static final double SLIDE_SPEED_PER_TICK = -0.23D;
    private static final double DESCENT_ENGAGE_THRESHOLD = -0.05D;
    private static final double SLIDE_ACCEL_ALPHA = 0.42D;

    private LadderMovement() {
    }

    @SubscribeEvent
    public static void onLadderPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Player player = event.player;
        if (player == null || !player.isAlive() || player.isSpectator()
                || player.getAbilities().flying || player.isPassenger()
                || player.isInWater() || !player.onClimbable()) {
            return;
        }
        // Never accumulate fall damage while sliding down a ladder
        player.resetFallDistance();
        if (player.onGround() || player.isSuppressingSlidingDownLadder()) {
            return;
        }
        Vec3 vel = player.getDeltaMovement();
        if (vel.y < DESCENT_ENGAGE_THRESHOLD) {
            double nextY = vel.y + (SLIDE_SPEED_PER_TICK - vel.y) * SLIDE_ACCEL_ALPHA;
            if (nextY < vel.y) {
                player.setDeltaMovement(vel.x, Math.max(SLIDE_SPEED_PER_TICK, nextY), vel.z);
            }
        }
    }
}
