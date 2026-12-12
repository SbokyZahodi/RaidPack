package com.raidpack.compat.journeymap;

import com.raidpack.client.DeathSequenceScreen;
import com.raidpack.client.ProjectYDeathScreen;
import com.raidpack.client.ProjectYPauseScreen;
import com.mojang.logging.LogUtils;
import journeymap.client.event.handlers.ScreenEventHandler;
import org.slf4j.Logger;

import java.util.List;

/** Optional JourneyMap 6.0.4 bridge; initialized solely by its client plugin. */
final class JourneyMapFieldHud {
    private static final Logger LOGGER = LogUtils.getLogger();

    private JourneyMapFieldHud() {
    }

    static void initialize() {
        excludeProjectYScreens();
    }

    /**
     * JourneyMap 6.0.4 draws its map before mod screens even when their HUD is
     * hidden. Its runtime screen exclusion list has no public registration API.
     * Exclude our pause and death screens without changing the user's map settings.
     */
    private static void excludeProjectYScreens() {
        try {
            var field = ScreenEventHandler.class.getDeclaredField("BLACK_LISTED_SCREENS");
            if (!field.trySetAccessible() || !(field.get(null) instanceof List<?> exclusions)) {
                LOGGER.warn("JourneyMap screen exclusion list is unavailable");
                return;
            }
            // The installed JourneyMap list accepts fully qualified screen names.
            @SuppressWarnings("unchecked")
            List<String> screenNames = (List<String>) exclusions;
            for (Class<?> screen : List.of(ProjectYPauseScreen.class, ProjectYDeathScreen.class, DeathSequenceScreen.class)) {
                String screenName = screen.getName();
                if (!screenNames.contains(screenName)) {
                    screenNames.add(screenName);
                }
            }
        } catch (ReflectiveOperationException | RuntimeException error) {
            LOGGER.warn("Could not exclude RaidPack screens from JourneyMap rendering", error);
        }
    }
}
