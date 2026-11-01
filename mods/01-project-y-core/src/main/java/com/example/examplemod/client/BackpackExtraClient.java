package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.inventory.ProjectYBackpackInventory;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Client-side receiver and lifecycle for the extra backpack mirror. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class BackpackExtraClient {
    private BackpackExtraClient() {
    }

    public static void accept(ItemStack[] stacks) {
        if (Minecraft.getInstance().player != null) {
            ProjectYBackpackInventory.applyClientExtra(Minecraft.getInstance().player, stacks);
        }
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        ProjectYBackpackInventory.clearClientExtra();
    }
}
