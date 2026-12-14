package com.raidpack.client;

import com.raidpack.ExampleMod;
import com.raidpack.inventory.ProjectYWeaponLoadout;
import com.raidpack.network.ModNetworking;
import com.raidpack.network.DrawWeaponPacket;
import com.raidpack.network.OpenInventoryPacket;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.settings.KeyModifier;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraftforge.fml.loading.FMLPaths;
import org.lwjgl.glfw.GLFW;

import java.nio.file.Files;
import java.nio.file.Path;

/** Client registration and input entry point for the inventory screen. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class InventoryClient {
    private InventoryClient() {
    }

    /** Project Y's fixed inventory shortcut. */
    public static boolean matchesOpenKey(int keyCode, int scanCode) {
        return keyCode == GLFW.GLFW_KEY_E;
    }

    /**
     * Emergency escape hatch: while {@code config/projecty_vanilla_ui.flag}
     * exists, the Project Y title, world-selection, pause and loading screens
     * as well as the re-skinned stock screens are left untouched. Needed for
     * maintenance actions that only exist in the vanilla UI (for example
     * "Edit World -> Optimize"). Checked on every screen opening and frame, so
     * the flag can be added or removed without a restart.
     */
    static boolean vanillaUiRequested() {
        Path flag = FMLPaths.CONFIGDIR.get().resolve("projecty_vanilla_ui.flag");
        return Files.exists(flag);
    }

    /** Maps the active hotkeys 1-3 onto primary weapon, secondary weapon and hand slots. */
    public static int weaponSlotForKey(int keyCode) {
        if (keyCode < GLFW.GLFW_KEY_1 || keyCode > GLFW.GLFW_KEY_3) {
            return -1;
        }
        return keyCode - GLFW.GLFW_KEY_1;
    }

    /** True for any vanilla hotbar number key 1-9 so none can leak into vanilla selection. */
    public static boolean isHotbarNumberKey(int keyCode) {
        return keyCode >= GLFW.GLFW_KEY_1 && keyCode <= GLFW.GLFW_KEY_9;
    }

    @SubscribeEvent
    public static void registerScreens(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            MenuScreens.register(ExampleMod.INVENTORY_MENU.get(), ProjectYInventoryScreen::new);
            MenuScreens.register(ExampleMod.FENCE_MENU.get(), ProjectYFenceScreen::new);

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
    public static final class InventoryEvents {
        /** A consumable moved into the hand just before the screen closed. */
        private static ItemStack pendingUseStack = ItemStack.EMPTY;
        private static int pendingUseTicks;

        private InventoryEvents() {
        }

        /**
         * Starts the ordinary use pipeline once the server-side move reaches
         * the hand. Called after {@code onClose()}, when no screen is left to
         * cancel the wait. If the server rejects the move, the wait quietly
         * expires without telling the player anything.
         */
        public static void beginPendingUse(ItemStack expected) {
            pendingUseStack = expected.copy();
            pendingUseStack.setCount(1);
            pendingUseTicks = 60;
        }

        @SubscribeEvent
        public static void onKeyInput(InputEvent.Key event) {
            int action = event.getAction();
            if (action != GLFW.GLFW_PRESS && action != GLFW.GLFW_REPEAT) {
                return;
            }

            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.player == null || minecraft.screen != null) {
                return;
            }

            // KeyboardHandler queues vanilla clicks before posting this event.
            // Options can be reloaded after client setup, restoring those
            // bindings. Drain the redundant clicks before the server replies
            // so E cannot race into a vanilla inventory and numbers cannot
            // select an ordinary hotbar cell. Also covers PDA bound to E/1-9
            // while the held item is still being lowered without a GUI.
            if (event.getKey() == GLFW.GLFW_KEY_E) {
                while (minecraft.options.keyInventory.consumeClick()) { }
            } else if (isHotbarNumberKey(event.getKey())) {
                for (var key : minecraft.options.keyHotbarSlots) {
                    while (key.consumeClick()) { }
                }
            }
            // Autorepeat may enqueue more vanilla clicks while a server
            // response is pending, but must not repeat the Project Y action.
            if (action != GLFW.GLFW_PRESS) {
                return;
            }

            // PdaClient handles this press at HIGHEST using the current
            // binding. Do not also trigger an E/I/loadout action while its
            // item-lowering phase still leaves the world screen-free.
            if (PdaClient.matchesOpenKey(event.getKey(), event.getScanCode())) {
                return;
            }

            if (event.getKey() == GLFW.GLFW_KEY_E) {
                // While the backpack animation is parked
                // (BackpackFirstPersonAnimator.ENABLED) the packet opens the
                // inventory the old direct way.
                if (BackpackFirstPersonAnimator.ENABLED) {
                    BackpackFirstPersonAnimator.startOpening();
                } else {
                    ModNetworking.sendToServer(new OpenInventoryPacket());
                }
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
        }

        @SubscribeEvent
        public static void onMouseScrolling(InputEvent.MouseScrollingEvent event) {
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.player == null || minecraft.screen != null) {
                return;
            }

            // The vanilla wheel changes Inventory.selected even though the
            // Project Y hotbar is hidden. Consume it and cycle through the
            // three active hotkey slots (primary, secondary, hand).
            event.setCanceled(true);
            int active = WeaponHudClient.getActiveSlot();
            int direction = event.getScrollDelta() < 0.0D ? 1 : -1;
            int target = -1;
            int cycleCount = ProjectYWeaponLoadout.HOTKEY_SLOT_COUNT;
            for (int step = 1; step <= cycleCount; step++) {
                int candidate = active < 0 || active >= cycleCount
                        ? (direction > 0 ? step - 1 : cycleCount - step)
                        : Math.floorMod(active + direction * step, cycleCount);
                if (WeaponHudClient.hasItem(candidate, minecraft.player)) {
                    target = candidate;
                    break;
                }
            }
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
            // The server pins the hand cell to the first hotbar cell; mirror
            // that here so the rendered hand always shows the drawn stack.
            if (inventory.selected != 0) {
                inventory.selected = 0;
            }
            tickPendingUse(minecraft);
        }

        private static void tickPendingUse(Minecraft minecraft) {
            if (pendingUseTicks <= 0) return;
            // Any screen opening means the player changed their mind; the
            // next hand action must stay quiet.
            if (minecraft.screen != null) {
                pendingUseTicks = 0;
                pendingUseStack = ItemStack.EMPTY;
                return;
            }
            pendingUseTicks--;
            if (pendingUseTicks <= 0) {
                pendingUseTicks = 0;
                pendingUseStack = ItemStack.EMPTY;
                return;
            }
            if (pendingUseStack.isEmpty() || minecraft.gameMode == null
                    || minecraft.player.isUsingItem()
                    || minecraft.player.getCooldowns().isOnCooldown(pendingUseStack.getItem())
                    || !ItemStack.isSameItemSameTags(pendingUseStack,
                            minecraft.player.getMainHandItem())) {
                return;
            }
            minecraft.gameMode.useItem(minecraft.player, InteractionHand.MAIN_HAND);
            pendingUseTicks = 0;
            pendingUseStack = ItemStack.EMPTY;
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

    /** Replace the vanilla title, world-selection and pause surfaces. */
    @SubscribeEvent
    public static void onScreenOpening(ScreenEvent.Opening event) {
        if (vanillaUiRequested()) {
            return;
        }
        if (event.getScreen() instanceof TitleScreen
                    && !(event.getScreen() instanceof ProjectYTitleScreen)) {
                event.setNewScreen(new ProjectYTitleScreen(event.getScreen()));
            } else if (event.getScreen() instanceof SelectWorldScreen
                    && !(event.getScreen() instanceof ProjectYWorldSelectionScreen)) {
                event.setNewScreen(new ProjectYWorldSelectionScreen(event.getScreen()));
            } else if (event.getScreen() instanceof CreateWorldScreen) {
                Screen parent = event.getCurrentScreen() instanceof ProjectYWorldSelectionScreen selection
                        ? selection : new ProjectYTitleScreen(null);
                event.setNewScreen(new ProjectYCharacterCreationScreen(parent));
            } else if (event.getCurrentScreen() instanceof ProjectYWorldSelectionScreen selection
                    && event.getNewScreen() instanceof ConfirmScreen confirmation
                    && ProjectYWorldDeleteDialog.isWorldConfirmation(confirmation)) {
                String name = selection.selectedWorldName();
                if (name != null) {
                    event.setNewScreen(new ProjectYWorldDeleteDialog(selection, confirmation, name));
                }
            } else if (event.getScreen() instanceof PauseScreen
                    && !(event.getScreen() instanceof ProjectYPauseScreen)) {
                event.setNewScreen(new ProjectYPauseScreen());
            }
        }
    }
}
