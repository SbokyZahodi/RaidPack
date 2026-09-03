package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.inventory.ProjectYWeaponLoadout;
import com.example.examplemod.network.ModNetworking;
import com.example.examplemod.network.DrawWeaponPacket;
import com.example.examplemod.network.OpenInventoryPacket;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.settings.KeyModifier;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import org.lwjgl.glfw.GLFW;

/** Client registration and input entry point for the inventory screen. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class InventoryClient {
    private InventoryClient() {
    }

    /** Project Y's fixed inventory shortcut. */
    public static boolean matchesOpenKey(int keyCode, int scanCode) {
        return keyCode == GLFW.GLFW_KEY_E;
    }

    public static int weaponSlotForKey(int keyCode) {
        return switch (keyCode) {
            case GLFW.GLFW_KEY_1 -> 0;
            case GLFW.GLFW_KEY_2 -> 1;
            default -> -1;
        };
    }

    @SubscribeEvent
    public static void registerScreens(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            MenuScreens.register(ExampleMod.INVENTORY_MENU.get(), ProjectYInventoryScreen::new);

            // Both shortcuts are handled below. Unbind the vanilla action so
            // its old E binding cannot open a second screen in the same tick.
            // setKey() only changes the field; setKeyModifierAndCode() also
            // refreshes Forge's key lookup, which is what vanilla input uses.
            Minecraft.getInstance().options.keyInventory.setKeyModifierAndCode(
                    KeyModifier.NONE, InputConstants.UNKNOWN);

            // Number keys belong exclusively to Project Y's loadout. Unbind
            // every vanilla hotbar action so 1-9 cannot draw a weapon from
            // the player's ordinary inventory behind the custom UI's back.
            for (var hotbarKey : Minecraft.getInstance().options.keyHotbarSlots) {
                hotbarKey.setKeyModifierAndCode(KeyModifier.NONE, InputConstants.UNKNOWN);
            }
        });
    }

    @Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
    public static final class ForgeEvents {
        private ForgeEvents() {
        }

        @SubscribeEvent
        public static void onKeyInput(InputEvent.Key event) {
            if (event.getAction() != GLFW.GLFW_PRESS) {
                return;
            }

            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.player == null || minecraft.screen != null) {
                return;
            }

            // Route the prototype PDA through the same raw key event path as
            // the existing E/I shortcuts. The key mapping remains registered
            // in PdaClient so it is visible in the controls screen.
            if (event.getKey() == GLFW.GLFW_KEY_P) {
                PdaClient.open();
                return;
            }

            if (event.getKey() == GLFW.GLFW_KEY_E) {
                ModNetworking.sendToServer(new OpenInventoryPacket());
                return;
            }

            if (event.getKey() == GLFW.GLFW_KEY_I) {
                minecraft.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(
                        minecraft.player));
                return;
            }

            int loadoutSlot = weaponSlotForKey(event.getKey());
            if (loadoutSlot >= 0) {
                ModNetworking.sendToServer(new DrawWeaponPacket(loadoutSlot));
                return;
            }

            // 3-9 are intentionally inert. They must not fall through to a
            // vanilla hotbar action if another mod rebinds the key mappings.
            if (event.getKey() >= GLFW.GLFW_KEY_3 && event.getKey() <= GLFW.GLFW_KEY_9) {
                return;
            }
        }

        @SubscribeEvent
        public static void onMouseScrolling(InputEvent.MouseScrollingEvent event) {
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.player == null || minecraft.screen != null) {
                return;
            }

            // The vanilla wheel changes Inventory.selected even though the
            // Project Y hotbar is hidden. Consume it and route the gesture to
            // the two explicit loadout slots instead.
            event.setCanceled(true);
            int active = WeaponHudClient.getActiveSlot();
            int direction = event.getScrollDelta() < 0.0D ? 1 : -1;
            int firstChoice = active < 0 ? (direction > 0 ? 0 : 1) : Math.floorMod(active + direction, 2);
            int secondChoice = 1 - firstChoice;
            int target = WeaponHudClient.hasWeapon(firstChoice, minecraft.player)
                    ? firstChoice
                    : WeaponHudClient.hasWeapon(secondChoice, minecraft.player) ? secondChoice : -1;
            if (target >= 0 && target != active) {
                ModNetworking.sendToServer(new DrawWeaponPacket(target));
            }
        }

        /**
         * Last-resort client guard for standard inventory screens or another
         * mod changing Inventory.selected without going through a keybind.
         */
        @SubscribeEvent
        public static void onClientTick(TickEvent.ClientTickEvent event) {
            if (event.phase != TickEvent.Phase.END) {
                return;
            }

            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.player == null) {
                return;
            }

            var inventory = minecraft.player.getInventory();
            int selected = inventory.selected;
            if (!ProjectYWeaponLoadout.isTaCZWeapon(inventory.getItem(selected))
                    || WeaponHudClient.isActiveWeaponAt(selected, minecraft.player)) {
                return;
            }

            int safeSlot = findSafeHotbarSlot(inventory);
            if (safeSlot >= 0) {
                inventory.selected = safeSlot;
            }
        }

        /** Never let a briefly selected ordinary TaCZ gun fire/use. */
        @SubscribeEvent
        public static void onInteraction(InputEvent.InteractionKeyMappingTriggered event) {
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.player == null || minecraft.screen != null) {
                return;
            }

            var inventory = minecraft.player.getInventory();
            int selected = inventory.selected;
            if (ProjectYWeaponLoadout.isTaCZWeapon(inventory.getItem(selected))
                    && !WeaponHudClient.isActiveWeaponAt(selected, minecraft.player)) {
                event.setCanceled(true);
            }
        }

        private static int findSafeHotbarSlot(net.minecraft.world.entity.player.Inventory inventory) {
            for (int slot = 0; slot < net.minecraft.world.entity.player.Inventory.getSelectionSize(); slot++) {
                if (!ProjectYWeaponLoadout.isTaCZWeapon(inventory.getItem(slot))) {
                    return slot;
                }
            }
            return -1;
        }

        /** Replace the vanilla title, world-selection and pause surfaces. */
        @SubscribeEvent
        public static void onScreenOpening(ScreenEvent.Opening event) {
            if (event.getScreen() instanceof TitleScreen
                    && !(event.getScreen() instanceof ProjectYTitleScreen)) {
                event.setNewScreen(new ProjectYTitleScreen(event.getScreen()));
            } else if (event.getScreen() instanceof SelectWorldScreen
                    && !(event.getScreen() instanceof ProjectYWorldSelectionScreen)) {
                event.setNewScreen(new ProjectYWorldSelectionScreen(event.getScreen()));
            } else if (event.getScreen() instanceof PauseScreen
                    && !(event.getScreen() instanceof ProjectYPauseScreen)) {
                event.setNewScreen(new ProjectYPauseScreen());
            }
        }
    }
}
