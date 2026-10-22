package com.example.examplemod.compat.firstperson;

import com.tacz.guns.api.item.IGun;
import dev.tr7zw.firstperson.FirstPersonModelCore;
import dev.tr7zw.firstperson.LogicHandler;
import net.minecraft.world.item.Item;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.List;

/**
 * TaCZ compatibility bridge for First-person Model.
 *
 * <p>Keep FPM's body renderer active while TaCZ owns the first-person gun and
 * arms. Guns belong in FPM's auto-vanilla-hands list: it allows the hand render
 * event used by TaCZ, hides the body's duplicate arms and held items, and
 * disables dynamic hands for guns even when looking down. The auto-disable
 * list and activation veto would instead hide the entire body.</p>
 *
 * <p>{@link TaczBodyAnimationBridge} separately masks TaCZ's PlayerAnimator
 * layers during the FPM body pass so weapon poses do not move the torso or
 * legs into the camera. TaCZ still renders and animates its own gun hands.</p>
 *
 * <p>FPM clears its item lists when reloading its config, so the gun entries
 * are restored on every client tick without changing the user's settings.</p>
 *
 * <p>Loaded reflectively from {@link FirstPersonModelSetup} only when both
 * {@code firstperson} and {@code tacz} are present, so this class must never
 * be referenced from common code.</p>
 */
public final class FirstPersonModelBridge {
    private static boolean installed;
    private static List<Item> gunItems;

    private FirstPersonModelBridge() {
    }

    /** Registers the per-tick hand compatibility refresh, without disabling the body. */
    public static void install() {
        if (installed) {
            return;
        }
        installed = true;
        MinecraftForge.EVENT_BUS.register(FirstPersonModelBridge.class);
        refreshGunHands();
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        refreshGunHands();
    }

    private static void refreshGunHands() {
        FirstPersonModelCore core = FirstPersonModelCore.instance;
        if (core == null) {
            return;
        }
        LogicHandler logic = core.getLogicHandler();
        if (logic == null) {
            return;
        }
        for (Item item : gunItems()) {
            logic.addAutoVanillaHandsItem(item);
        }
    }

    private static List<Item> gunItems() {
        List<Item> cached = gunItems;
        if (cached == null) {
            cached = new ArrayList<>();
            for (Item item : ForgeRegistries.ITEMS) {
                if (item instanceof IGun) {
                    cached.add(item);
                }
            }
            gunItems = cached;
        }
        return cached;
    }
}
