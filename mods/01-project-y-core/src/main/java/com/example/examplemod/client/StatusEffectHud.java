package com.example.examplemod.client;

import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraftforge.client.extensions.common.IClientMobEffectExtensions;

import java.util.Comparator;
import java.util.List;

/** Active effects only: small symbols and countdowns, without cards or labels. */
public final class StatusEffectHud {
    private static final Comparator<MobEffectInstance> ORDER = Comparator
            .comparingInt((MobEffectInstance instance) -> priority(instance.getEffect().getCategory()))
            .thenComparing(MobEffectInstance::getDescriptionId);

    private StatusEffectHud() {
    }

    public static void draw(GuiGraphics graphics, ExtendedGuiGraphics ui, Minecraft mc,
                            int width, int height, int preferredTop, float hudScale) {
        List<MobEffectInstance> effects = mc.player.getActiveEffects().stream()
                .filter(instance -> instance.showIcon()
                        && (instance.isInfiniteDuration() || instance.getDuration() > 0)
                        && IClientMobEffectExtensions.of(instance).isVisibleInGui(instance))
                .sorted(ORDER).toList();
        if (effects.isEmpty()) {
            return;
        }

        List<String> timers = effects.stream()
                .map(instance -> StatusEffectLayout.duration(instance.getDuration(), instance.isInfiniteDuration()))
                .toList();
        float timerWidth = Math.max(mc.font.width("00:00"),
                timers.stream().mapToInt(mc.font::width).max().orElse(0)) * StatusEffectLayout.TIMER_SCALE;
        int columnWidth = (int) Math.ceil(timerWidth) + StatusEffectLayout.ICON_SIZE
                + StatusEffectLayout.ICON_GAP + 12;
        StatusEffectLayout.Grid grid = StatusEffectLayout.grid(width, height, preferredTop, columnWidth, effects.size());
        for (int index = 0; index < effects.size(); index++) {
            MobEffectInstance instance = effects.get(index);
            int right = grid.right(index);
            int top = grid.top(index);
            float iconLeft = right - timerWidth - StatusEffectLayout.ICON_GAP - StatusEffectLayout.ICON_SIZE;
            // The line-symbol glyphs are static art per effect; replay them from
            // the panel cache and only draw the live countdown text per frame.
            int glyphColor = StatusEffectGlyphs.color(instance.getEffect());
            if (glyphColor != 0 && !FieldHudPanelCache.replay(graphics,
                    glyphKey(instance, glyphColor, Math.round(iconLeft), top), 16, 18, hudScale,
                    iconLeft, top, painter -> StatusEffectGlyphs.draw(painter, instance.getEffect(), iconLeft, top))) {
                if (!StatusEffectGlyphs.draw(ui, instance.getEffect(), iconLeft, top)) {
                    drawNativeIcon(graphics, mc, instance, iconLeft, top);
                }
            }

            String timer = timers.get(index);
            float textX = right - mc.font.width(timer) * StatusEffectLayout.TIMER_SCALE;
            graphics.pose().pushPose();
            try {
                graphics.pose().translate(textX, top + 3, 0);
                graphics.pose().scale(StatusEffectLayout.TIMER_SCALE, StatusEffectLayout.TIMER_SCALE, 1);
                graphics.drawString(mc.font, timer, 0, 0, FieldHudArt.TEXT, true);
            } finally {
                graphics.pose().popPose();
            }
        }
    }

    /** Cache key of one effect glyph: identity, colour variant and placement. */
    private static long glyphKey(MobEffectInstance instance, int color, int x, int y) {
        long key = instance.getEffect().getDescriptionId().hashCode();
        key = key * 31 + color;
        key = key * 31 + x;
        return key * 31 + y;
    }

    private static int priority(MobEffectCategory category) {
        return switch (category) {
            case HARMFUL -> 0;
            case NEUTRAL -> 1;
            case BENEFICIAL -> 2;
        };
    }

    /** Preserve third-party effect identity and Forge's custom icon hook. */
    private static void drawNativeIcon(GuiGraphics graphics, Minecraft mc, MobEffectInstance instance,
                                        float x, float y) {
        graphics.pose().pushPose();
        try {
            graphics.pose().translate(x, y, 0);
            float scale = StatusEffectLayout.ICON_SIZE / 18.0F;
            graphics.pose().scale(scale, scale, 1);
            graphics.setColor(1, 1, 1, 1);
            if (!IClientMobEffectExtensions.of(instance).renderGuiIcon(instance, mc.gui, graphics,
                    0, 0, 0, 1)) {
                graphics.blit(0, 0, 0, 18, 18, mc.getMobEffectTextures().get(instance.getEffect()));
            }
        } finally {
            graphics.setColor(1, 1, 1, 1);
            graphics.pose().popPose();
        }
    }
}
