package com.raidpack.client;

import com.raidpack.ExampleMod;
import com.raidpack.compat.tacz.TaczFieldHudCompat;
import com.raidpack.infection.InfectionLevels;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * The Project Y field HUD. Modern UI draws the open instrument rules,
 * contamination chips, oxygen row and continuous slot ribbon. Health, hunger
 * and drug toxicity are not HUD meters any more: they are luminous strips on
 * the wristwatch face beside the raid clock. The vanilla bottom HUD (hotbar,
 * hearts, food, armor, air, experience bar and selected-item name) is
 * suppressed; the watch, the oxygen row and the active-slot bar replace it.
 *
 * The vanilla crosshair is hidden without a gun. TaCZ owns armed visibility
 * and delegates the thin, barrel-following reticle to {@link TaczFieldHudCompat}.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class StalkerHud {
    /** Vanilla overlays that the Project Y HUD replaces. */
    private static final ResourceLocation[] HIDDEN_VANILLA_OVERLAYS = {
            VanillaGuiOverlay.HOTBAR.id(),
            VanillaGuiOverlay.EXPERIENCE_BAR.id(),
            VanillaGuiOverlay.PLAYER_HEALTH.id(),
            VanillaGuiOverlay.FOOD_LEVEL.id(),
            VanillaGuiOverlay.ARMOR_LEVEL.id(),
            VanillaGuiOverlay.AIR_LEVEL.id(),
            VanillaGuiOverlay.ITEM_NAME.id(),
            VanillaGuiOverlay.POTION_ICONS.id(),
    };

    private static final int TEXT = FieldHudArt.TEXT;
    private static final int MUTED = FieldHudArt.MUTED;
    private static final int BAR_BACKGROUND = FieldHudArt.TRACK;
    private static final int AIR = 0xFF5A8DB8;
    private static final int BIO = 0xFF65C178;
    private static final int THERMAL = 0xFFFF7A38;
    private static final int RADIATION = 0xFFF2C94C;
    private static final int PSI = 0xFFB388FF;
    private static final int[] INFECTION_COLORS = {BIO, THERMAL, RADIATION, PSI};
    private static final int INFECTION_CRITICAL = InfectionLevels.CRITICAL_THRESHOLD;
    private static final int[] CRITICAL_THRESHOLDS = {
            INFECTION_CRITICAL, INFECTION_CRITICAL, INFECTION_CRITICAL, INFECTION_CRITICAL
    };
    private static final ResourceLocation GUI_ICONS = new ResourceLocation("minecraft", "textures/gui/icons.png");
    private static final ResourceLocation[] INFECTION_ICONS = {
            ProtectionVisuals.BIO.icon, ProtectionVisuals.THERMAL.icon,
            ProtectionVisuals.RADIATION.icon, ProtectionVisuals.PSI.icon
    };
    private static final UiAnim.FrameClock AIR_CLOCK = new UiAnim.FrameClock();
    private static net.minecraft.client.multiplayer.ClientLevel lastAirLevel;
    private static float airAlpha;
    private static float displayedAirRatio = 1.0F;
    private StalkerHud() {
    }

    @SubscribeEvent
    public static void registerOverlay(RegisterGuiOverlaysEvent event) {
        event.registerAbove(VanillaGuiOverlay.HOTBAR.id(), "project_y_stalker_hud", StalkerHud::render);
    }

    static boolean isHudAllowedForScreen(Screen screen) {
        return screen == null
                || screen instanceof QuickRadialScreen
                || screen instanceof ProjectYPdaScreen;
    }

    private static void render(ForgeGui forgeGui, GuiGraphics graphics, float partialTick, int width, int height) {
        Minecraft minecraft = Minecraft.getInstance();
        Player player = minecraft.player;
        if (player == null || minecraft.options.hideGui || !isHudAllowedForScreen(minecraft.screen)) {
            return;
        }
        boolean pdaScreen = minecraft.screen instanceof ProjectYPdaScreen;
        boolean pdaOwnsHands = player instanceof LocalPlayer local && PdaDeviceScene.ownsHands(local);

        Font font = minecraft.font;
        float hudScale = FieldHudLayout.scale(width, height);
        graphics.pose().pushPose();
        graphics.pose().scale(hudScale, hudScale, 1.0F);
        try {
            ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
            int scaledWidth = Math.round(width / hudScale);
            int scaledHeight = Math.round(height / hudScale);
            boolean showAir = player.getAirSupply() < player.getMaxAirSupply();
            if (minecraft.level != lastAirLevel) {
                lastAirLevel = minecraft.level;
                AIR_CLOCK.reset();
                airAlpha = showAir ? 1.0F : 0.0F;
                displayedAirRatio = player.getAirSupply() / (float) Math.max(1, player.getMaxAirSupply());
            }
            float airDt = minecraft.isPaused() ? 0.0F : AIR_CLOCK.step();
            float rawAirRatio = clamp(player.getAirSupply() / (float) Math.max(1, player.getMaxAirSupply()));
            airAlpha = UiAnim.approach(airAlpha, showAir ? 1.0F : 0.0F, airDt, 16.0F);
            displayedAirRatio = UiAnim.approach(displayedAirRatio, rawAirRatio, airDt, 14.0F, 0.002F);
            float airEase = UiAnim.easeOutCubic(airAlpha);

            RaidHudClient.Snapshot raid = RaidHudClient.snapshot();
            int contaminationBottom = scaledHeight - FieldHudLayout.MARGIN - Math.round(18.0F * airEase);
            float pixelScale = hudScale * (float) minecraft.getWindow().getGuiScale();
            if (!pdaScreen && !pdaOwnsHands) {
                NpcFactionClient.draw(graphics, modern, scaledWidth, scaledHeight, partialTick);
            }
            ExtractionHud.draw(graphics, modern, font, raid, scaledWidth);
            int stackAnchorTop = ContaminationRings.drawRow(graphics, minecraft.level, raid,
                    FieldHudLayout.MARGIN, contaminationBottom, pixelScale, minecraft.isPaused(),
                    INFECTION_COLORS, INFECTION_ICONS, CRITICAL_THRESHOLDS);
            if (!pdaScreen) {
                NotificationHud.draw(graphics, modern, font, scaledWidth, stackAnchorTop, partialTick);
            }
            if (airEase > 0.04F) {
                int vitalsTop = FieldHudLayout.vitalsTop(scaledHeight, true);
                drawAirReadout(graphics, font, displayedAirRatio, vitalsTop, airEase);
            }
        } finally {
            graphics.pose().popPose();
        }
    }

    /**
     * Oxygen is the only vitals row still drawn in the corner: health and hunger are
     * luminous strips on the wristwatch now. The vanilla bubbles are suppressed with
     * the rest of the bottom HUD, so this row must stay somewhere while the player is
     * losing air; it keeps the vitals baseline.
     */
    private static void drawAirReadout(GuiGraphics graphics, Font font, float airRatio, int top, float alpha) {
        int left = FieldHudLayout.MARGIN;
        int right = left + FieldHudLayout.VITALS_WIDTH;
        drawBar(graphics, font, Math.round(airRatio * 100.0f), airRatio, AIR, 16, 18, left + 2, top + 66, right, alpha);
    }

    private static void drawBar(GuiGraphics graphics, Font font, int value, float ratio, int color,
                                int iconU, int iconV, int left, int top, int panelRight, float alpha) {
        // Use the explicit texture-size overload: it keeps the source UVs stable
        // across Forge/Minecraft GUI scale settings and makes the icons visible.
        graphics.setColor(1.0F, 1.0F, 1.0F, alpha);
        try {
            graphics.blit(GUI_ICONS, left, top - 1, 0, (float) iconU, (float) iconV, 9, 9, 256, 256);
        } finally {
            graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
        }

        String valueText = value + "%";
        int valueX = panelRight - font.width(valueText) - 2;
        int barLeft = left + 20;
        int barRight = valueX - 7;
        graphics.fill(barLeft, top + 3, barRight, top + 8, UiAnim.scaleAlpha(BAR_BACKGROUND, alpha));
        int filledRight = barLeft + Math.round((barRight - barLeft) * clamp(ratio));
        if (filledRight > barLeft) {
            graphics.fill(barLeft, top + 3, filledRight, top + 8, UiAnim.scaleAlpha(color, alpha));
        }
        drawText(graphics, font, valueText, valueX, top, UiAnim.scaleAlpha(TEXT, alpha));
    }

    private static void drawText(GuiGraphics graphics, Font font, String text, int x, int y, int color) {
        graphics.drawString(font, Component.literal(text), x, y, color, true);
    }

    private static float clamp(float value) {
        return Math.max(0.0f, Math.min(1.0f, value));
    }

    /**
     * Cancels the vanilla bottom HUD; Project Y draws its own field panels
     * instead. Registered on the Forge bus because overlay rendering fires
     * there.
     *
     * No reticle is drawn with empty hands or ordinary items. Armed rendering
     * is left to TaCZ so its reload, animation and ADS gates remain authoritative.
     */
    @Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
    public static final class VanillaHudSuppressor {
        private VanillaHudSuppressor() {
        }

        @SubscribeEvent
        public static void onRenderOverlayPre(RenderGuiOverlayEvent.Pre event) {
            if (VanillaGuiOverlay.CHAT_PANEL.id().equals(event.getOverlay().id())) {
                Minecraft minecraft = Minecraft.getInstance();
                if (!(minecraft.screen instanceof net.minecraft.client.gui.screens.ChatScreen)) {
                    event.setCanceled(true);
                    return;
                }
            }
            if (VanillaGuiOverlay.CROSSHAIR.id().equals(event.getOverlay().id())) {
                Minecraft minecraft = Minecraft.getInstance();
                boolean pdaActive = minecraft.screen instanceof ProjectYPdaScreen
                        || (minecraft.player != null && PdaDeviceScene.ownsHands(minecraft.player));
                if (!pdaActive && minecraft.player != null && TaczFieldHudCompat.ownsCrosshair(minecraft.player)) {
                    return;
                }
                event.setCanceled(true);
                return;
            }
            for (ResourceLocation overlay : HIDDEN_VANILLA_OVERLAYS) {
                if (overlay.equals(event.getOverlay().id())) {
                    event.setCanceled(true);
                    return;
                }
            }
        }
    }
}
