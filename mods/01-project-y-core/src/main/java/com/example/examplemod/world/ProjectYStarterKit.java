package com.example.examplemod.world;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.inventory.ProjectYArmorStorage;
import com.example.examplemod.inventory.ProjectYWeaponLoadout;
import com.example.examplemod.medical.MedicalContent;
import com.example.examplemod.trade.ProjectYTradeCatalog;
import com.mojang.logging.LogUtils;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;

import java.nio.file.Files;
import java.nio.file.Path;

/** Grants the minimum field kit once to a newly created character. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ProjectYStarterKit {
    private static final String GRANTED_KEY = "project_y_starter_kit_granted";
    private static final Logger LOGGER = LogUtils.getLogger();

    private ProjectYStarterKit() {
    }

    /** True only when the save still holds the one-shot pending kit marker. */
    private static boolean pendingKit(ServerPlayer player) {
        Path file = player.serverLevel().getServer().getWorldPath(LevelResource.ROOT)
                .resolve(ProjectYCharacterSpawn.KIT_PENDING_FILE);
        if (!Files.isRegularFile(file)) {
            return false;
        }
        try {
            Files.delete(file);
        } catch (java.io.IOException exception) {
            LOGGER.warn("Could not clear starter kit pending marker {}", file, exception);
            return false;
        }
        return true;
    }

    @SubscribeEvent
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)
                || !ProjectYCharacterSpawn.isCharacterWorld(player.serverLevel())
                || !pendingKit(player)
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
