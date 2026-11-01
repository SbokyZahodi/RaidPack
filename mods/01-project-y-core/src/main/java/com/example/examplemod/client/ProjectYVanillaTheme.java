package com.example.examplemod.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.OptionsScreen;
import net.minecraft.client.gui.screens.OptionsSubScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.ShareToLanScreen;
import net.minecraft.client.gui.screens.packs.PackSelectionScreen;

import java.util.Set;

/**
 * Decides which vanilla screens wear the Project Y chrome.
 *
 * <p>The mod owns a handful of screens outright (title, world selection, pause,
 * death, inventory, ...). Everything else is stock Minecraft: the multiplayer
 * browser, the world list's neighbours, the Forge mod list and the screens
 * shown while a world loads. Those keep their vanilla widgets, wording and
 * layout - only their background and widget art change.</p>
 *
 * <p>The settings family is the exception: the main options screen, its sub
 * screens and the pack selector stay completely vanilla, because players expect
 * the ordinary settings menu there. In a world only the small dialogs the pause
 * menu can open are re-skinned, so container screens, chat and the pause menu
 * keep their own treatment.</p>
 */
final class ProjectYVanillaTheme {
    private static final String SCREENS = "net.minecraft.client.gui.screens.";

    /** Sub packages that belong to the front end and are not shown in a world. */
    private static final String[] SATELLITE_PACKAGES = {
            SCREENS + "controls.",
            SCREENS + "packs.",
            SCREENS + "multiplayer.",
            SCREENS + "worldselection.",
            "net.minecraftforge.client.gui."
    };

    /**
     * Screens with their own Project Y replacement or with a background that
     * must stay untouched: the title, pause and chat screens, the death screen,
     * loading screens, including chunk storage progress (they paint their own backdrop).
     */
    private static final Set<String> UNTOUCHED = Set.of(
            SCREENS + "TitleScreen",
            SCREENS + "PauseScreen",
            SCREENS + "ChatScreen",
            SCREENS + "DeathScreen",
            SCREENS + "ReceivingLevelScreen",
            SCREENS + "GenericDirtMessageScreen",
            SCREENS + "ProgressScreen",
            SCREENS + "LevelLoadingScreen");

    private ProjectYVanillaTheme() {
    }

    /** True when the screen should draw the Project Y backdrop over its vanilla one. */
    static boolean isThemed(Screen screen) {
        if (screen == null) {
            return false;
        }
        Class<?> type = screen.getClass();
        String name = type.getName();
        if (UNTOUCHED.contains(name) || isOptionsFamily(type)) {
            return false;
        }
        if (Minecraft.getInstance().level != null) {
            return isInWorldMenu(type);
        }
        return isDirectScreenChild(name) || isSatellite(name);
    }

    /** The still life belongs to the front end; in a world the blurred level stays. */
    static boolean wantsStill(Screen screen) {
        return screen != null && Minecraft.getInstance().level == null;
    }

    /** Settings and the pack selector keep the stock menu players are used to. */
    private static boolean isOptionsFamily(Class<?> type) {
        return OptionsScreen.class.isAssignableFrom(type)
                || OptionsSubScreen.class.isAssignableFrom(type)
                || type == PackSelectionScreen.class;
    }

    /** Small dialogs the pause menu can open; settings themselves stay stock. */
    private static boolean isInWorldMenu(Class<?> type) {
        return type == ShareToLanScreen.class;
    }

    /**
     * Screens living directly in {@code net.minecraft.client.gui.screens}:
     * create world, connect, disconnect, confirmation and alike. Settings are
     * filtered out beforehand. Deeper packages (inventory, recipe book, ...)
     * are not front-end screens.
     */
    private static boolean isDirectScreenChild(String name) {
        return name.startsWith(SCREENS) && name.indexOf('.', SCREENS.length()) < 0;
    }

    private static boolean isSatellite(String name) {
        for (String prefix : SATELLITE_PACKAGES) {
            if (name.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }
}
