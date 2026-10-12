package com.example.examplemod.compat.journeymap;

import com.example.examplemod.client.FieldHudNavigation;
import com.example.examplemod.client.ProjectYPauseScreen;
import com.mojang.logging.LogUtils;
import journeymap.api.v2.client.IClientAPI;
import journeymap.api.v2.client.util.UIState;
import journeymap.api.v2.common.Context;
import journeymap.client.ui.UIManager;
import journeymap.client.event.handlers.ScreenEventHandler;
import journeymap.client.ui.minimap.DisplayVars;
import journeymap.client.ui.minimap.MiniMap;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;

import java.util.List;

/** Optional JourneyMap 6.0.4 bridge; initialized solely by its client plugin. */
final class JourneyMapFieldHud {
    private static final Logger LOGGER = LogUtils.getLogger();

    private JourneyMapFieldHud() {
    }

    static void initialize(IClientAPI api) {
        excludePauseMenu();
        FieldHudNavigation.install(() -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level == null || !api.minimapEnabled()) {
                return null;
            }
            UIState state = api.getUIState(Context.UI.Minimap);
            if (state == null || !state.active
                    || !mc.level.dimension().equals(state.dimension)) {
                return null;
            }
            MiniMap minimap = UIManager.INSTANCE.getMiniMap();
            DisplayVars display = minimap == null ? null : minimap.getDisplayVars();
            if (display == null) {
                return null;
            }
            // UIState.displayBounds is the map renderer's viewport, centered on the
            // screen before JourneyMap translates it. DisplayVars contains the actual
            // on-screen texture position, including the chosen minimap preset/anchor.
            return new FieldHudNavigation.MapBounds(display.textureX, display.textureY,
                    display.minimapWidth, display.minimapHeight);
        });
    }

    /**
     * JourneyMap 6.0.4 draws its map before mod screens even when their HUD is
     * hidden. Its runtime screen exclusion list has no public registration API.
     * Add only our pause class; do not toggle or persist the user's map settings.
     * The same list also prevents invisible map dragging over the pause menu.
     */
    private static void excludePauseMenu() {
        try {
            var field = ScreenEventHandler.class.getDeclaredField("BLACK_LISTED_SCREENS");
            if (!field.trySetAccessible() || !(field.get(null) instanceof List<?> exclusions)) {
                LOGGER.warn("JourneyMap pause-menu exclusion list is unavailable");
                return;
            }
            String screenName = ProjectYPauseScreen.class.getName();
            if (!exclusions.contains(screenName)) {
                // The installed JourneyMap list holds fully qualified screen names.
                @SuppressWarnings("unchecked")
                List<String> screenNames = (List<String>) exclusions;
                screenNames.add(screenName);
            }
        } catch (ReflectiveOperationException | RuntimeException error) {
            LOGGER.warn("Could not exclude Project Y pause menu from JourneyMap rendering", error);
        }
    }
}
