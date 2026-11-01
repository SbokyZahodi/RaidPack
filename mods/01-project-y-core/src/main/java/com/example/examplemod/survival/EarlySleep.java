package com.example.examplemod.survival;

import com.example.examplemod.ExampleMod;
import net.minecraftforge.event.entity.player.SleepingTimeCheckEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Extends the normal sleep window to 17:00, while retaining vanilla's other checks. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class EarlySleep {
    private static final long EVENING_START = 11_000L;
    private static final long VANILLA_EVENING = 12_542L;
    private static final long DAY_LENGTH = 24_000L;

    private EarlySleep() {
    }

    @SubscribeEvent
    public static void onSleepingTimeCheck(SleepingTimeCheckEvent event) {
        long time = Math.floorMod(event.getEntity().level().getDayTime(), DAY_LENGTH);
        if (time >= EVENING_START && time < VANILLA_EVENING && event.getResult() == Event.Result.DEFAULT) {
            event.setResult(Event.Result.ALLOW);
        }
    }
}
