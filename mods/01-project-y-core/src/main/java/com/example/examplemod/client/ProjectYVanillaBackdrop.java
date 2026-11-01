package com.example.examplemod.client;

import net.minecraft.client.gui.GuiGraphics;

/**
 * The backdrop vanilla screens receive from {@link ProjectYVanillaUiEvents}.
 *
 * <p>Outside a world the front end shows the same still the title screen and the
 * early loading agent use, dimmed just enough for stock white labels to stay
 * readable. In a world the level is already blurred by Modern UI, so the screen
 * only needs the dark glass wash the pause menu paints over the same blur.</p>
 */
final class ProjectYVanillaBackdrop {
    /** Extra dimming on top of the still's own vignette for stock label contrast. */
    private static final int STILL_SCRIM = 0x2A070C0E;

    /** In-world wash, close to the value the Project Y pause screen uses. */
    private static final int WORLD_WASH = 0x5C070B09;

    private ProjectYVanillaBackdrop() {
    }

    static void paint(GuiGraphics graphics, int width, int height, boolean still) {
        if (width <= 0 || height <= 0) {
            return;
        }
        if (still) {
            ProjectYMenuArt.background(graphics, width, height);
            graphics.fill(0, 0, width, height, STILL_SCRIM);
        } else {
            graphics.fill(0, 0, width, height, WORLD_WASH);
            graphics.fillGradient(0, 0, width, Math.max(1, height / 3), 0x40000000, 0x00000000);
            graphics.fillGradient(0, height - Math.max(1, height / 4), width, height,
                    0x00000000, 0x50000000);
        }
        // Fill and text batches draw on first use; push this layer out before the
        // screen queues its widgets so the panels below it stay under the labels.
        graphics.flush();
    }
}
