package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.compat.tacz.TaczFieldHudCompat;
import com.example.examplemod.infection.InfectionLevels;
import com.example.examplemod.inventory.ProjectYWeaponLoadout;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.systems.RenderSystem;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.opengl.GL11;

/**
 * The Project Y field HUD. Modern UI draws the open instrument rules,
 * contamination chips, oxygen row and continuous slot ribbon. Health and hunger
 * are not HUD meters any more: they are luminous strips on the wristwatch face
 * beside the raid clock. The vanilla bottom HUD (hotbar, hearts, food,
 * armor, air, experience bar and selected-item name) is suppressed; the
 * watch, the oxygen row and the active-slot bar replace it.
 *
 * The four-dash crosshair is drawn here in screen pixels ({@link FieldCrosshair});
 * the vanilla crosshair layer is suppressed so the reticle stays thin instead of
 * taking the GUI-scale-sized vanilla sprite.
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

    private static final int ACCENT = FieldHudArt.AMBER;
    private static final int TEXT = FieldHudArt.TEXT;
    private static final int MUTED = FieldHudArt.MUTED;
    private static final int DIM = FieldHudArt.DIM;
    private static final int PANEL = FieldHudArt.GLASS;
    private static final int BAR_BACKGROUND = FieldHudArt.TRACK;
    private static final int AIR = 0xFF5A8DB8;
    private static final int BIO = 0xFF65C178;
    private static final int THERMAL = FieldHudArt.AMBER;
    private static final int RADIATION = 0xFFD89F3F;
    private static final int PSI = 0xFFB388FF;
    private static final int INFECTION_CHIP_WIDTH = FieldHudLayout.VITALS_WIDTH;
    private static final int INFECTION_CHIP_HEIGHT = 23;
    private static final int INFECTION_CHIP_GAP = 5;
    private static final int INFECTION_BLOCK_GAP = 8;
    /** Values at or above this level pulse to signal critical contamination. */
    private static final int INFECTION_CRITICAL = InfectionLevels.CRITICAL_THRESHOLD;
    private static final int INFECTION_CRITICAL_COLOR = 0xFFFF5030;
    private static final ResourceLocation GUI_ICONS = new ResourceLocation("minecraft", "textures/gui/icons.png");
    private static final ResourceLocation SHELTER_GREEN_ICON =
            new ResourceLocation(ExampleMod.MODID, "textures/gui/blowout/shelter_green.png");
    private static final ResourceLocation SHELTER_RED_ICON =
            new ResourceLocation(ExampleMod.MODID, "textures/gui/blowout/shelter_red.png");
    private static final ResourceLocation[] INFECTION_ICONS = {
            ProtectionVisuals.BIO.icon, ProtectionVisuals.THERMAL.icon,
            ProtectionVisuals.RADIATION.icon, ProtectionVisuals.PSI.icon
    };
    private StalkerHud() {
    }

    @SubscribeEvent
    public static void registerOverlay(RegisterGuiOverlaysEvent event) {
        event.registerAbove(VanillaGuiOverlay.HOTBAR.id(), "project_y_stalker_hud", StalkerHud::render);
    }

    private static void render(ForgeGui forgeGui, GuiGraphics graphics, float partialTick, int width, int height) {
        Minecraft minecraft = Minecraft.getInstance();
        Player player = minecraft.player;
        if (player == null || minecraft.options.hideGui || minecraft.screen != null) {
            return;
        }

        Font font = minecraft.font;
        float hudScale = FieldHudLayout.scale(width, height);
        graphics.pose().pushPose();
        graphics.pose().scale(hudScale, hudScale, 1.0F);
        try {
            ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
            int scaledWidth = Math.round(width / hudScale);
            int scaledHeight = Math.round(height / hudScale);
            boolean showAir = player.getAirSupply() < player.getMaxAirSupply();
            RaidHudClient.Snapshot raid = RaidHudClient.snapshot();
            int vitalsTop = getVitalsTop(player, scaledHeight);
            // Static instrument art is replayed from a texture; live values draw over it.
            // Only the contamination chips carry static art now: the health and hunger
            // scales are luminous geometry on the wristwatch, not HUD meters.
            int mask = chipMask(raid);
            if (mask != 0) {
                int regionTop = chipBlockTop(Integer.bitCount(mask), vitalsTop) - 4;
                int regionWidth = FieldHudLayout.VITALS_WIDTH + 20;
                if (!FieldHudPanelCache.replay(graphics, panelKey(scaledWidth, scaledHeight, mask),
                        regionWidth, vitalsTop - regionTop, hudScale, FieldHudLayout.MARGIN - 8, regionTop,
                        ui -> drawStaticPanels(ui, mask, vitalsTop))) {
                    drawStaticPanels(modern, mask, vitalsTop);
                }
            }
            NpcFactionClient.draw(modern, scaledWidth, scaledHeight, partialTick);
            RaidBoundaryHud.draw(graphics, modern, font, raid, scaledWidth);
            ExtractionHud.draw(graphics, modern, font, raid, scaledWidth);
            int stackAnchorTop = drawInfectionChips(graphics, modern, font, raid, FieldHudLayout.MARGIN, vitalsTop);
            NotificationHud.draw(graphics, modern, font, scaledWidth, stackAnchorTop, partialTick);
            if (showAir) {
                drawAirReadout(graphics, font, player, vitalsTop);
            }
            drawWeaponPanel(graphics, modern, font, player, scaledWidth, scaledHeight);
        } finally {
            graphics.pose().popPose();
        }
    }

    /** Bit mask of active contamination channels; the static chip layer is keyed by it. */
    private static int chipMask(RaidHudClient.Snapshot raid) {
        int mask = 0;
        if (raid.bio() > 0) mask |= 1;
        if (raid.thermal() > 0) mask |= 2;
        if (raid.radiation() > 0) mask |= 4;
        if (raid.psi() > 0) mask |= 8;
        return mask;
    }

    private static int chipBlockTop(int activeCount, int vitalsTop) {
        if (activeCount == 0) {
            return vitalsTop;
        }
        int blockHeight = activeCount * INFECTION_CHIP_HEIGHT + (activeCount - 1) * INFECTION_CHIP_GAP;
        return vitalsTop - INFECTION_BLOCK_GAP - blockHeight;
    }

    private static long panelKey(int scaledWidth, int scaledHeight, int mask) {
        return (scaledWidth & 0xFFFL) | (scaledHeight & 0xFFFL) << 12 | (long) mask << 24;
    }

    /** Static chip art whose geometry never depends on live values; captured once per layout. */
    private static void drawStaticPanels(ExtendedGuiGraphics modern, int mask, int vitalsTop) {
        int left = FieldHudLayout.MARGIN;
        int right = left + FieldHudLayout.VITALS_WIDTH;
        int blockTop = chipBlockTop(Integer.bitCount(mask), vitalsTop);
        int chipIndex = 0;
        for (int index = 0; index < 4; index++) {
            if ((mask & 1 << index) == 0) {
                continue;
            }
            int chipTop = blockTop + chipIndex * (INFECTION_CHIP_HEIGHT + INFECTION_CHIP_GAP);
            chipIndex++;
            modern.setColor(0x550E1112);
            modern.fillRoundRect(left - 4, chipTop - 3, right + 4, chipTop + INFECTION_CHIP_HEIGHT, 1);
            int barLeft = left + 22;
            int barTop = chipTop + 14;
            for (int tick = 0; tick <= 20; tick++) {
                float tickX = barLeft + (right - barLeft) * tick / 20.0F;
                FieldHudArt.line(modern, tickX, barTop - 1, tickX,
                        barTop + (tick % 5 == 0 ? 4 : 2), 0.45F, FieldHudArt.RULE);
            }
            FieldHudArt.meterTrack(modern, barLeft, barTop, right - barLeft, 2);
        }
    }

    /**
     * Separate contamination chips above the old vitals baseline, aligned to its
     * width. Nothing is drawn when the organism is clean; every active
     * channel gets its own small glass plaque with an icon, a unit count
     * and a thin severity bar. Returns the top of the block (or the baseline
     * when clean) so task notifications can stack above it.
     */
    private static int drawInfectionChips(GuiGraphics graphics, ExtendedGuiGraphics modern, Font font,
                                          RaidHudClient.Snapshot raid, int left, int vitalsTop) {
        int[] values = {raid.bio(), raid.thermal(), raid.radiation(), raid.psi()};
        String[] labels = {"BIO", "THERM", "RAD", "PSI"};
        int[] colors = {BIO, THERMAL, RADIATION, PSI};

        int activeCount = 0;
        for (int value : values) {
            if (value > 0) {
                activeCount++;
            }
        }
        if (activeCount == 0) {
            return vitalsTop;
        }

        int right = left + INFECTION_CHIP_WIDTH;
        int blockTop = chipBlockTop(activeCount, vitalsTop);

        boolean criticalPulse = (System.currentTimeMillis() / 500L) % 2L == 0L;
        int chipIndex = 0;
        for (int index = 0; index < values.length; index++) {
            int value = values[index];
            if (value <= 0) {
                continue;
            }
            int chipTop = blockTop + chipIndex * (INFECTION_CHIP_HEIGHT + INFECTION_CHIP_GAP);
            drawInfectionChip(graphics, modern, font, labels[index], value, colors[index],
                    INFECTION_ICONS[index], value >= INFECTION_CRITICAL, criticalPulse,
                    left, chipTop, right);
            chipIndex++;
        }
        return blockTop;
    }

    /**
     * An open detector strip with monochrome icon, right-aligned units and
     * a calibrated severity rule. The glass wash only supports readability.
     * Critical levels blink like a Geiger alarm.
     */
    private static void drawInfectionChip(GuiGraphics graphics, ExtendedGuiGraphics modern, Font font,
                                          String label, int value, int color, ResourceLocation icon,
                                          boolean critical, boolean pulse, int left, int top, int right) {
        int alarmColor = critical && pulse ? 0xFFFF3B30 : color;

        int iconSize = 14;
        int iconLeft = left + 2;
        int iconTop = top + 2;


        ProtectionVisuals.drawIcon(graphics, icon, iconLeft, iconTop, iconSize,
                critical && pulse ? 0.45F : 1.0F);

        int textLeft = iconLeft + iconSize + 6;
        String valueText = value + " / " + InfectionLevels.MAX_VALUE;
        int valueX = right - font.width(valueText);
        boolean radFlash = "RAD".equals(label) && GeigerSoundClient.clickAge() < 350L;
        drawText(graphics, font, label, textLeft, top + 1, critical ? alarmColor : MUTED);
        drawText(graphics, font, valueText, valueX, top + 1,
                radFlash ? 0xFFFFC566 : (critical ? alarmColor : TEXT));

        int barLeft = textLeft;
        int barRight = right;
        int barTop = top + 14;
        // The track and the ruler are part of the cached static layer.
        FieldHudArt.meterFill(modern, barLeft, barTop, barRight - barLeft, 2,
                value / (float) InfectionLevels.MAX_VALUE, alarmColor);
        FieldHudArt.line(modern, left - 2, barTop - 1, left - 2, barTop + 4, 0.6F, alarmColor);
        FieldHudArt.line(modern, right + 5, barTop - 1, right + 5, barTop + 4, 0.6F, alarmColor);
        if ("RAD".equals(label)) {
            drawDetectorNeedle(modern, barLeft, barRight, barTop, value);
        }
    }

    /**
     * Mini-detector needle on the radiation chip: the dosimeter's readout
     * swings on every audible click and settles back, tying the visual to
     * the same click stream the belt device produces.
     */
    private static void drawDetectorNeedle(ExtendedGuiGraphics modern, int barLeft, int barRight,
                                           int barTop, int value) {
        long age = GeigerSoundClient.clickAge();
        if (age == Long.MAX_VALUE || value <= 0) {
            return;
        }
        float fill = barLeft + (barRight - barLeft) * Math.min(value, InfectionLevels.MAX_VALUE)
                / (float) InfectionLevels.MAX_VALUE;
        float decay = (float) Math.exp(-age / 260.0D);
        float needleX = fill + GeigerSoundClient.needleJitter() * decay;
        FieldHudArt.line(modern, needleX, barTop - 2, needleX, barTop + 5, 0.35F + 0.55F * decay, 0xFFFFC566);
    }

    /**
     * Oxygen is the only vitals row still drawn in the corner: health and hunger are
     * luminous strips on the wristwatch now. The vanilla bubbles are suppressed with
     * the rest of the bottom HUD, so this row must stay somewhere while the player is
     * losing air; it keeps the vitals baseline.
     */
    private static void drawAirReadout(GuiGraphics graphics, Font font, Player player, int top) {
        int left = FieldHudLayout.MARGIN;
        int right = left + FieldHudLayout.VITALS_WIDTH;
        float airRatio = player.getAirSupply() / (float) player.getMaxAirSupply();
        drawBar(graphics, font, Math.round(airRatio * 100.0f), airRatio, AIR, 16, 18, left + 2, top + 66, right);
    }

    private static int getVitalsTop(Player player, int screenHeight) {
        // The oxygen row is anchored to the same baseline the vitals panel used, so
        // contamination chips and notifications keep their established positions.
        boolean showAir = player.getAirSupply() < player.getMaxAirSupply();
        return FieldHudLayout.vitalsTop(screenHeight, showAir);
    }

    private static boolean showShelterIndicator() {
        return BlowoutClient.snapshot().active();
    }

    /**
     * Blowout shelter state in the top-right status column, above the effects.
     * The badge exists only for an active blowout: green is safe under a roof,
     * red means the player is exposed.
     */
    public static void drawShelterBadge(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                        int badgeRight, int badgeTop) {
        if (!showShelterIndicator()) {
            return;
        }

        BlowoutClient.Snapshot blowout = BlowoutClient.snapshot();
        boolean sheltered = blowout.sheltered();
        int badgeSize = 24;
        int iconSize = 20;
        int badgeLeft = badgeRight - badgeSize;
        int badgeBottom = badgeTop + badgeSize;
        int badgeColor = sheltered ? 0xD914241B : 0xD929191A;
        int accentColor = sheltered ? 0x9965C178 : 0x99E05A55;

        drawPanel(modern, badgeLeft, badgeTop, badgeRight, badgeBottom, badgeColor);
        modern.setColor(accentColor);
        modern.fillRoundRect(badgeLeft + 3, badgeTop + 3,
                badgeRight - 3, badgeTop + 6, 2.0F);

        ResourceLocation icon = sheltered ? SHELTER_GREEN_ICON : SHELTER_RED_ICON;
        int iconLeft = badgeLeft + (badgeSize - iconSize) / 2;
        int iconTop = badgeTop + (badgeSize - iconSize) / 2 + 2;
        graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
        graphics.blit(icon, iconLeft, iconTop, iconSize, iconSize,
                0.0F, 0.0F, 1254, 1254, 1254, 1254);
        graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
    }

    private static void drawNotificationText(GuiGraphics graphics, Font font, String text,
                                             float x, float y, int color, float scale) {
        graphics.pose().pushPose();
        graphics.pose().translate(x, y, 0);
        graphics.pose().scale(scale, scale, 1);
        graphics.drawString(font, text, 0, 0, color, false);
        graphics.pose().popPose();
    }

    /**
     * The active-slot bar: two weapon cells followed by the quick slots.
     * It replaces the hidden vanilla hotbar and follows the same draw keys.
     */
    private static void drawWeaponPanel(GuiGraphics graphics, ExtendedGuiGraphics modern, Font font,
                                        Player player, int screenWidth, int screenHeight) {
        int cell = FieldHudLayout.SLOT_WIDTH;
        int slotCount = ProjectYWeaponLoadout.SLOT_COUNT;
        int left = FieldHudLayout.hotbarLeft(screenWidth, slotCount);
        int bottom = screenHeight - FieldHudLayout.MARGIN;
        int top = bottom - FieldHudLayout.HOTBAR_HEIGHT;
        int right = left + slotCount * cell;

        drawPanel(modern, left, top, right, bottom);

        for (int slot = 0; slot < slotCount; slot++) {
            int cellLeft = left + slot * cell;
            boolean active = WeaponHudClient.isActive(slot);

            if (active) {
                modern.setColor(0x332C2418);
                modern.fillRoundRect(cellLeft + 1, top + 1, cellLeft + cell - 1, bottom - 1, 1.0F);
                FieldHudArt.line(modern, cellLeft + 4, bottom - 3, cellLeft + cell - 4,
                        bottom - 3, 1.2F, ACCENT);
            }
            drawNotificationText(graphics, font, String.valueOf(slot + 1), cellLeft + 5, top + 4,
                    active ? TEXT : DIM, 0.8F);

            ItemStack weapon = WeaponHudClient.displayedItem(slot, player);
            if (weapon.isEmpty()) {
                continue;
            }
            int iconX = cellLeft + (cell - 16) / 2;
            int iconY = top + 12;
            graphics.renderItem(weapon, iconX, iconY);
            graphics.renderItemDecorations(font, weapon, iconX, iconY);
        }
    }

    private static void drawBar(GuiGraphics graphics, Font font, int value, float ratio, int color,
                                int iconU, int iconV, int left, int top, int panelRight) {
        // Use the explicit texture-size overload: it keeps the source UVs stable
        // across Forge/Minecraft GUI scale settings and makes the icons visible.
        graphics.blit(GUI_ICONS, left, top - 1, 0, (float) iconU, (float) iconV, 9, 9, 256, 256);

        String valueText = value + "%";
        int valueX = panelRight - font.width(valueText) - 2;
        int barLeft = left + 20;
        int barRight = valueX - 7;
        graphics.fill(barLeft, top + 3, barRight, top + 8, BAR_BACKGROUND);
        int filledRight = barLeft + Math.round((barRight - barLeft) * clamp(ratio));
        if (filledRight > barLeft) {
            graphics.fill(barLeft, top + 3, filledRight, top + 8, color);
        }
        drawText(graphics, font, valueText, valueX, top, TEXT);
    }

    /** Modern UI rounded HUD panel without the decorative top strip. */
    private static void drawPanel(ExtendedGuiGraphics modern, int left, int top, int right, int bottom) {
        drawPanel(modern, left, top, right, bottom, PANEL);
    }

    private static void drawPanel(ExtendedGuiGraphics modern, int left, int top, int right, int bottom,
                                   int panelColor) {
        modern.setColor(panelColor);
        modern.fillRoundRect(left, top, right, bottom, 5.0F);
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
     * The Crosshair layer is suppressed and redrawn as four thin screen-pixel
     * dashes. F3 keeps the vanilla debug crosshair, and any other generator
     * (TaCZ guns, scopes, third person, open screens) leaves no reticle.
     */
    @Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
    public static final class VanillaHudSuppressor {
        private VanillaHudSuppressor() {
        }

        @SubscribeEvent
        public static void onRenderOverlayPre(RenderGuiOverlayEvent.Pre event) {
            if (VanillaGuiOverlay.CROSSHAIR.id().equals(event.getOverlay().id())) {
                Minecraft minecraft = Minecraft.getInstance();
                if (minecraft.options.renderDebug) {
                    return;
                }
                event.setCanceled(true);
                if (canDrawFieldCrosshair(minecraft)) {
                    drawFieldCrosshair(event.getGuiGraphics(), minecraft);
                }
                return;
            }
            for (ResourceLocation overlay : HIDDEN_VANILLA_OVERLAYS) {
                if (overlay.equals(event.getOverlay().id())) {
                    event.setCanceled(true);
                    return;
                }
            }
        }

        /** Mirrors the reticle contexts: normal first-person play without TaCZ guns or scopes. */
        private static boolean canDrawFieldCrosshair(Minecraft minecraft) {
            return minecraft.player != null && minecraft.screen == null && !minecraft.options.hideGui
                    && minecraft.options.getCameraType().isFirstPerson() && !minecraft.player.isSpectator()
                    && !minecraft.player.isScoping()
                    && !TaczFieldHudCompat.ownsCrosshair(minecraft.player);
        }

        /**
         * Four white dashes drawn in framebuffer pixels so the strokes stay thin
         * at every GUI scale. The white pixels use the vanilla crosshair's
         * inverted blend, so the reticle stays readable on any scene.
         */
        private static void drawFieldCrosshair(GuiGraphics graphics, Minecraft minecraft) {
            Window window = minecraft.getWindow();
            FieldCrosshair.Geometry crosshair = FieldCrosshair.geometry(window.getWidth());
            int thickness = crosshair.thickness();
            int top = -thickness / 2;
            int bottom = top + thickness;
            int inner = crosshair.gap() / 2;
            int outer = inner + crosshair.dash();
            float guiScale = (float) window.getGuiScale();
            int white = 0xFFFFFFFF;
            graphics.pose().pushPose();
            try {
                graphics.pose().translate(window.getWidth() / (2.0F * guiScale),
                        window.getHeight() / (2.0F * guiScale), 0.0F);
                graphics.pose().scale(1.0F / guiScale, 1.0F / guiScale, 1.0F);
                // Flush the pending GUI batch before switching the blend so only the
                // reticle quads use the inverted factors.
                graphics.flush();
                RenderSystem.enableBlend();
                RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
                RenderSystem.blendFuncSeparate(GL11.GL_ONE_MINUS_DST_COLOR,
                        GL11.GL_ONE_MINUS_SRC_COLOR, GL11.GL_ONE, GL11.GL_ZERO);
                graphics.fill(-outer, top, -inner, bottom, white);
                graphics.fill(inner, top, outer, bottom, white);
                graphics.fill(top, -outer, bottom, -inner, white);
                graphics.fill(top, inner, bottom, outer, white);
                graphics.flush();
            } finally {
                RenderSystem.defaultBlendFunc();
                RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
                graphics.pose().popPose();
            }
        }
    }
}
