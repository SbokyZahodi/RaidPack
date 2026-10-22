package com.example.examplemod.client;

import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;

import java.util.ArrayList;
import java.util.List;

/** Modern UI death overlay: live cause, one flat action, no score or title-menu exit. */
public final class ProjectYDeathScreen extends DeathScreen {
    private static final int DESIGN_WIDTH = 960;
    private static final int DESIGN_HEIGHT = 540;
    private static final int CENTER_X = DESIGN_WIDTH / 2;
    private static final int DETAILS_TOP = 238;
    private static final int DETAILS_LINE_HEIGHT = 22;
    private static final int BUTTON_LEFT = 324;
    private static final int BUTTON_RIGHT = 636;
    private static final int BUTTON_HEIGHT = 44;
    private static final int RED = 0xFFAF4038;
    private static final int RED_BRIGHT = 0xFFCF6255;
    private static final float DETAILS_SCALE = 17 / 9.0F;

    private final Component cause;
    private final boolean hardcore;
    private List<String> detailLines = List.of();
    private Button vanillaRespawn;
    private RespawnButton respawnButton;
    private float layoutScale;
    private float originX;
    private float originY;
    private boolean respawnRequested;

    public ProjectYDeathScreen(Component cause, boolean hardcore) {
        super(cause, hardcore);
        this.cause = cause;
        this.hardcore = hardcore;
    }

    @Override
    protected void init() {
        // Keep Minecraft's actual respawn/spectate callback and its 20-tick delay.
        // Neither vanilla button is left in the screen's interactive children.
        super.init();
        Component vanillaAction = Component.translatable(hardcore ? "deathScreen.spectate" : "deathScreen.respawn");
        vanillaRespawn = children().stream().filter(Button.class::isInstance)
                .map(Button.class::cast).filter(button -> button.getMessage().equals(vanillaAction))
                .findFirst().orElseThrow();
        clearWidgets();

        layoutScale = Math.min(width / (float) DESIGN_WIDTH, height / (float) DESIGN_HEIGHT);
        originX = (width - DESIGN_WIDTH * layoutScale) / 2;
        originY = (height - DESIGN_HEIGHT * layoutScale) / 2;
        detailLines = descriptionLines();
        int buttonTop = Math.max(322, DETAILS_TOP + detailLines.size() * DETAILS_LINE_HEIGHT + 40);
        int left = Math.round(originX + BUTTON_LEFT * layoutScale);
        int right = Math.round(originX + BUTTON_RIGHT * layoutScale);
        int top = Math.round(originY + buttonTop * layoutScale);
        int bottom = Math.round(originY + (buttonTop + BUTTON_HEIGHT) * layoutScale);
        respawnButton = addRenderableWidget(new RespawnButton(left, top, right - left, bottom - top));
        respawnButton.active = false;
    }

    @Override
    public void tick() {
        super.tick();
        respawnButton.active = vanillaRespawn.active && !respawnRequested;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // The world remains live; no screenshot or baked text is used as a background.
        graphics.fill(0, 0, width, height, 0xA9080506);
        graphics.fillGradient(0, 0, width, height / 2, 0x681E0203, 0x001E0203);
        graphics.fillGradient(0, height / 2, width, height, 0x001E0203, 0x882F0507);
        graphics.flush();

        pushDesign(graphics);
        try {
            ExtendedGuiGraphics ui = new ExtendedGuiGraphics(graphics);
            drawWarning(ui);
            centeredText(graphics, label("title").withStyle(style -> style.withBold(true)),
                    CENTER_X, 177, GlassTheme.TEXT, 48 / 9.0F, 0.82F);
            for (int index = 0; index < detailLines.size(); index++) {
                centeredText(graphics, Component.literal(detailLines.get(index)), CENTER_X,
                        DETAILS_TOP + index * DETAILS_LINE_HEIGHT, GlassTheme.MUTED, DETAILS_SCALE, 1);
            }
            graphics.flush();
        } finally {
            graphics.pose().popPose();
        }
        respawnButton.render(graphics, mouseX, mouseY, partialTick);
    }

    private void drawWarning(ExtendedGuiGraphics ui) {
        FieldHudArt.line(ui, 480, 101, 446, 160, 3.6F, RED);
        FieldHudArt.line(ui, 446, 160, 514, 160, 3.6F, RED);
        FieldHudArt.line(ui, 514, 160, 480, 101, 3.6F, RED);
        ui.setColor(RED);
        ui.fillCircle(480, 133, 10);
        ui.fillRoundRect(473, 136, 487, 150, 3);
        ui.setColor(0xFF1D090A);
        ui.fillCircle(475.5F, 133.5F, 3);
        ui.fillCircle(484.5F, 133.5F, 3);
        ui.fillRoundRect(479, 138, 481, 142, 0.6F);
        ui.fillRoundRect(476, 146, 477, 151, 0);
        ui.fillRoundRect(479.5F, 146, 480.5F, 151, 0);
        ui.fillRoundRect(483, 146, 484, 151, 0);
    }

    private List<String> descriptionLines() {
        if (cause == null) {
            return List.of();
        }
        String text = NotificationPresentation.plainText(cause).replaceAll("\\s+", " ").trim();
        List<String> sections = List.of(text);
        // Where the message supplies an attacker, start its name on the next line.
        // Retain the translated wording and any weapon/item after the attacker.
        if (cause.getContents() instanceof TranslatableContents translated
                && translated.getArgs().length >= 2
                && translated.getArgs()[1] instanceof Component attacker) {
            String name = NotificationPresentation.plainText(attacker).replaceAll("\\s+", " ").trim();
            int start = name.isEmpty() ? -1 : text.lastIndexOf(name);
            if (start > 0) {
                sections = List.of(text.substring(0, start).stripTrailing(), text.substring(start));
            }
        }
        List<String> lines = new ArrayList<>();
        for (int index = 0; index < sections.size(); index++) {
            String section = sections.get(index);
            int remaining = 3 - lines.size() - (sections.size() - index - 1);
            if (remaining > 0) {
                lines.addAll(NotificationPresentation.lines(font, Component.literal(section),
                        Math.round(600 / DETAILS_SCALE), remaining));
            }
        }
        return List.copyOf(lines);
    }

    /** Bypass vanilla's invisible clickable cause-of-death text at its old coordinates. */
    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (respawnButton.mouseClicked(mouseX, mouseY, button)) {
            setFocused(respawnButton);
            setDragging(true);
            return true;
        }
        return false;
    }

    @Override
    public void onClose() {
        // Death cannot be dismissed without the server accepting a respawn.
    }

    @Override
    public Component getNarrationMessage() {
        return cause == null ? label("title") : label("title").append(". ").append(cause);
    }

    private void pushDesign(GuiGraphics graphics) {
        graphics.pose().pushPose();
        graphics.pose().translate(originX, originY, 0);
        graphics.pose().scale(layoutScale, layoutScale, 1);
    }

    private void centeredText(GuiGraphics graphics, Component text, float centerX, float top,
                              int color, float size, float compression) {
        float xScale = size * compression;
        graphics.pose().pushPose();
        try {
            graphics.pose().translate(centerX - font.width(text) * xScale / 2, top, 0);
            graphics.pose().scale(xScale, size, 1);
            graphics.drawString(font, text, 0, 0, color, false);
        } finally {
            graphics.pose().popPose();
        }
    }

    private static net.minecraft.network.chat.MutableComponent label(String key) {
        return Component.translatable("death.examplemod." + key);
    }

    private final class RespawnButton extends AbstractButton {
        private RespawnButton(int x, int y, int width, int height) {
            super(x, y, width, height, label(hardcore ? "spectate" : "respawn"));
        }

        @Override
        public void onPress() {
            if (active && !respawnRequested) {
                respawnRequested = true;
                active = false;
                vanillaRespawn.onPress();
            }
        }

        @Override
        protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            pushDesign(graphics);
            try {
                float left = (getX() - originX) / layoutScale;
                float top = (getY() - originY) / layoutScale;
                float right = left + getWidth() / layoutScale;
                float bottom = top + getHeight() / layoutScale;
                boolean highlighted = active && isHoveredOrFocused();
                ExtendedGuiGraphics ui = new ExtendedGuiGraphics(graphics);
                ui.setColor(!active ? 0xA0121113 : highlighted ? 0xE82C2729 : 0xD518171B);
                ui.fillRoundRect(left, top, right, bottom, 0);
                ui.setColor(!active ? 0x80624A49 : highlighted ? RED_BRIGHT : RED);
                ui.setStrokeWidth(0.8F);
                ui.strokeRoundRect(left + 0.4F, top + 0.4F, right - 0.4F, bottom - 0.4F, 0);
                ui.setStrokeWidth(1);
                float textScale = Math.min(20 / 9.0F, (right - left - 24) / Math.max(1, font.width(getMessage())));
                centeredText(graphics, getMessage(), (left + right) / 2,
                        (top + bottom - font.lineHeight * textScale) / 2,
                        active ? GlassTheme.TEXT : GlassTheme.DIM, textScale, 1);
                graphics.flush();
            } finally {
                graphics.pose().popPose();
            }
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }
    }
}
