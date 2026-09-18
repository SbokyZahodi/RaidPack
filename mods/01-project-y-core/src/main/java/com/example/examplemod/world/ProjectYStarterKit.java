package com.example.examplemod.world;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.inventory.ProjectYArmorStorage;
import com.example.examplemod.inventory.ProjectYWeaponLoadout;
import com.example.examplemod.medical.MedicalContent;
import com.example.examplemod.trade.ProjectYTradeCatalog;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Grants the minimum field kit once to a newly created character. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ProjectYStarterKit {
    private static final String GRANTED_KEY = "project_y_starter_kit_granted";

    private ProjectYStarterKit() {
    }

    @SubscribeEvent
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)
                || !ProjectYCharacterSpawn.isCharacterWorld(player.serverLevel())
                || player.getPersistentData().getBoolean(GRANTED_KEY)) {
            return;
        }

        ProjectYWeaponLoadout loadout = ProjectYWeaponLoadout.loadFor(player);
        ItemStack pistol = stackFromOffer("pistol_glock");
        if (!pistol.isEmpty() && loadout.getItem(ProjectYWeaponLoadout.PRIMARY_SLOT).isEmpty()) {
            loadout.setItem(ProjectYWeaponLoadout.PRIMARY_SLOT, pistol);
        }

        ItemStack jacket = stackFromOffer("armor_kyrtka");
        ProjectYArmorStorage armor = ProjectYArmorStorage.loadFor(player);
        if (!jacket.isEmpty() && armor.isEmpty()) {
            armor.setItem(ProjectYArmorStorage.SLOT, jacket);
        }

        give(player, stackFromOffer("ammo_9mm"));
        give(player, new ItemStack(MedicalContent.BANDAGE.get(), 2));
        give(player, new ItemStack(MedicalContent.MEDKIT.get()));

        // Login-sync subscribers may run before this grant; push the finished
        // detached equipment state explicitly so the HUD is not one relog
        // behind the server.
        com.example.examplemod.inventory.ProjectYArmorSync.syncPlayer(player);
        com.example.examplemod.inventory.WeaponLoadoutSync.syncPlayer(player);

        player.getPersistentData().putBoolean(GRANTED_KEY, true);
        player.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                "[Project Y] Стартовый комплект выдан: Glock 17, 9x19, куртка и медицина."));
    }

    private static ItemStack stackFromOffer(String offerId) {
        ProjectYTradeCatalog.Offer offer = ProjectYTradeCatalog.byId(offerId);
        return offer == null ? ItemStack.EMPTY : offer.createStack();
    }

    private static void give(ServerPlayer player, ItemStack stack) {
        if (stack.isEmpty()) {
            return;
        }
        ItemStack copy = stack.copy();
        if (!player.getInventory().add(copy)) {
            player.drop(copy, false);
        }
    }
}
