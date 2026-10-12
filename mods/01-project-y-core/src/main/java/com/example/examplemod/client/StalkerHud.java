package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.infection.InfectionLevels;
import com.example.examplemod.inventory.ProjectYWeaponLoadout;
import com.example.examplemod.compat.tacz.TaczFieldHudCompat;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import icyllis.modernui.mc.text.TextLayout;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import com.example.examplemod.network.SyncPdaReputationPacket;
import com.example.examplemod.pda.TerritoryCheckRules;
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

/**
 * The Project Y field HUD. Modern UI draws the open instrument rules,
 * vector vitals and continuous slot ribbon. The vanilla bottom HUD (hotbar, hearts, food,
 * armor, air, experience bar and selected-item name) is suppressed; the
 * vitals panel and the active-slot bar replace it.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class StalkerHud {
    private static final long TERRITORY_HOLD_TICKS = TerritoryCheckRules.HOLD_TICKS;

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
    private static final int HEALTH = FieldHudArt.TEXT;
    private static final int HUNGER = FieldHudArt.AMBER;
    private static final int ARMOR = FieldHudArt.ARMOR;
    private static final int AIR = 0xFF5A8DB8;
    private static final int RAID_ACTIVE = 0xFFFFB347;
    private static final int RAID_SAFE = 0xFF65C178;
    private static final int RAID_CHANNEL = 0xFF69D6A1;
    private static final int BIO = 0xFF65C178;
    private static final int THERMAL = FieldHudArt.AMBER;
    private static final int RADIATION = 0xFFD89F3F;
    private static final int PSI = 0xFFB388FF;
    private static final int INFECTION_CHIP_WIDTH = FieldHudLayout.VITALS_WIDTH;
    private static final int INFECTION_CHIP_HEIGHT = 23;
    private static final int INFECTION_CHIP_GAP = 5;
    private static final int INFECTION_BLOCK_GAP = 8;
    /** Values at or above this level pulse to signal critical contamination. */
    private static final int INFECTION_CRITICAL = InfectionLevels.MAX_VALUE * 3 / 4;
    private static final int INFECTION_CRITICAL_COLOR = 0xFFFF5030;
    private static final ResourceLocation GUI_ICONS = new ResourceLocation("minecraft", "textures/gui/icons.png");
    private static final ResourceLocation SHELTER_GREEN_ICON =
            new ResourceLocation(ExampleMod.MODID, "textures/gui/blowout/shelter_green.png");
    private static final ResourceLocation SHELTER_RED_ICON =
            new ResourceLocation(ExampleMod.MODID, "textures/gui/blowout/shelter_red.png");
    private static final ResourceLocation[] INFECTION_ICONS = {
            new ResourceLocation(ExampleMod.MODID, "textures/gui/infection/bio.png"),
            new ResourceLocation(ExampleMod.MODID, "textures/gui/infection/thermal.png"),
            new ResourceLocation(ExampleMod.MODID, "textures/gui/infection/radiation.png"),
            new ResourceLocation(ExampleMod.MODID, "textures/gui/infection/psi.png")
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
            NpcFactionClient.draw(modern, scaledWidth, scaledHeight, partialTick);
            drawRaidTimerText(graphics, font, scaledWidth);
            int vitalsTop = getVitalsTop(player, scaledHeight);
            int stackAnchorTop = drawInfectionChips(graphics, modern, font,
                    RaidHudClient.snapshot(), FieldHudLayout.MARGIN, vitalsTop);
            NotificationHud.draw(graphics, modern, font, scaledWidth, stackAnchorTop, partialTick);
            drawVitalsPanel(graphics, modern, font, player, scaledHeight);
            drawWeaponPanel(graphics, modern, font, player, scaledWidth, scaledHeight);
            drawQuestCheckPanel(graphics, modern, font, player, scaledWidth, scaledHeight);
        } finally {
            graphics.pose().popPose();
        }
    }

    /**
     * Raid timer without any plaque: bare text in the top-left corner.
     * Nothing is drawn outside of an active raid to keep the safe zone clean.
     */
    private static int drawRaidTimerText(GuiGraphics graphics, Font font, int screenWidth) {
        RaidHudClient.Snapshot raid = RaidHudClient.snapshot();
        int x = 8;
        int y = 8;
        if (!raid.active()) {
            return 16;
        }
        boolean extracting = !raid.channelExit().isBlank();
        int color = extracting ? RAID_CHANNEL : TEXT;
        String time = formatRaidTime(raid.remainingSeconds());
        drawText(graphics, font, time, x, y, color);
        int bottom = y + 11;
        if (extracting) {
            String exit = raid.channelExit().toUpperCase(java.util.Locale.ROOT)
                    + " " + formatRaidTime(raid.channelRemainingSeconds());
            drawText(graphics, font, exit, x, bottom, RAID_CHANNEL);
            bottom += 11;
            int barRight = x + Math.max(font.width(time), font.width(exit));
            if (barRight > x && barRight <= screenWidth - 8) {
                graphics.fill(x, bottom, barRight, bottom + 2, BAR_BACKGROUND);
                float ratio = raid.channelRemainingSeconds() / 8.0F;
                int filledRight = x + Math.round((barRight - x) * clamp(ratio));
                if (filledRight > x) {
                    graphics.fill(x, bottom, filledRight, bottom + 2, RAID_CHANNEL);
                }
                bottom += 5;
            }
        }
        return bottom;
    }

    /**
     * Separate contamination chips above the vitals panel, aligned to its
     * width. Nothing is drawn when the organism is clean; every active
     * channel gets its own small glass plaque with an icon, a unit count
     * and a thin severity bar. Returns the top of the block (or vitalsTop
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
        int blockHeight = activeCount * INFECTION_CHIP_HEIGHT + (activeCount - 1) * INFECTION_CHIP_GAP;
        int blockBottom = vitalsTop - INFECTION_BLOCK_GAP;
        int blockTop = blockBottom - blockHeight;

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
        modern.setColor(0x550E1112);
        modern.fillRoundRect(left - 4, top - 3, right + 4, top + INFECTION_CHIP_HEIGHT, 1);

        int iconSize = 14;
        int iconLeft = left + 2;
        int iconTop = top + 2;
        int alarmAlpha = critical && pulse ? 0xFFFF3B30 : color;

        // The source textures are 32x32; reading the full canvas into a small
        // quad keeps the icons uncropped at any GUI scale.
        graphics.setColor(
                ((alarmAlpha >> 16) & 0xFF) / 255.0F,
                ((alarmAlpha >> 8) & 0xFF) / 255.0F,
                (alarmAlpha & 0xFF) / 255.0F,
                1.0F);
        graphics.blit(icon, iconLeft, iconTop, iconSize, iconSize,
                0.0F, 0.0F, 32, 32, 32, 32);
        graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);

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
        FieldHudArt.meter(modern, barLeft, barTop, barRight - barLeft, 2,
                value / (float) InfectionLevels.MAX_VALUE, alarmColor);
        for (int tick = 0; tick <= 20; tick++) {
            float tickX = barLeft + (barRight - barLeft) * tick / 20.0F;
            FieldHudArt.line(modern, tickX, barTop - 1, tickX,
                    barTop + (tick % 5 == 0 ? 4 : 2), 0.45F, FieldHudArt.RULE);
        }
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

    /** Health is the primary readout; food (the sprint resource) and armor share the lower row. */
    private static void drawVitalsPanel(GuiGraphics graphics, ExtendedGuiGraphics modern, Font font,
                                       Player player, int screenHeight) {
        int left = FieldHudLayout.MARGIN;
        int right = left + FieldHudLayout.VITALS_WIDTH;
        boolean showAir = player.getAirSupply() < player.getMaxAirSupply();
        int top = getVitalsTop(player, screenHeight);

        int health = percent(player.getHealth(), player.getMaxHealth());
        int hunger = player.getFoodData().getFoodLevel() * 5;
        int armor = Math.min(100, Math.round(player.getArmorValue() * 5.0f));
        int healthColor = health <= 25 ? 0xFFE1806E : HEALTH;
        // Open readout: no rectangular backing behind the vitals. Center the cross
        // on the numeral ink, rather than on the entire number-plus-meter row.
        FieldHudArt.medicalCross(modern, left + 2, top + 5, healthColor);
        String healthText = String.valueOf(health);
        float healthScale = 2.5F;
        float healthX = left + 27;
        float healthY = top + 2;
        drawNotificationText(graphics, font, healthText, healthX, healthY, healthColor, healthScale);
        // Modern UI places glyphs relative to its configurable baseline. Two font
        // sizes share that baseline only when the smaller text's origin is shifted.
        float percentX = healthX + font.width(healthText) * healthScale + 3;
        float percentY = healthY + TextLayout.sBaselineOffset * (healthScale - 1);
        drawNotificationText(graphics, font, "%", percentX, percentY, healthColor, 1);
        FieldHudArt.meter(modern, left + 2, top + 32, right - left - 2, 2.5F,
                player.getMaxHealth() > 0 ? player.getHealth() / player.getMaxHealth() : 0, healthColor);
        FieldHudArt.line(modern, left - 4, top + 32, left - 4, top + 35, 0.6F, ACCENT);
        FieldHudArt.line(modern, right + 6, top + 32, right + 6, top + 35, 0.6F, ACCENT);
        if (player.getAbsorptionAmount() > 0) {
            String absorption = "+" + Math.round(player.getAbsorptionAmount() * 5) + "%";
            drawTextRight(graphics, font, absorption, right, top + 19, ACCENT);
        }
        int lowerTop = top + 45;
        FieldHudArt.runner(modern, left + 1, lowerTop, TEXT);
        drawText(graphics, font, hunger + "%", left + 20, lowerTop, TEXT);
        FieldHudArt.meter(modern, left + 20, lowerTop + 12, 60, 2.5F, hunger / 100.0F, HUNGER);
        FieldHudArt.vest(modern, left + 99, lowerTop + 1, TEXT);
        drawText(graphics, font, armor + "%", left + 117, lowerTop, TEXT);
        FieldHudArt.meter(modern, left + 117, lowerTop + 12, 49, 2.5F, armor / 100.0F, ARMOR);
        if (showAir) {
            float airRatio = player.getAirSupply() / (float) player.getMaxAirSupply();
            drawBar(graphics, font, Math.round(airRatio * 100.0f), airRatio, AIR, 16, 18,
                    left + 2, top + 66, right);
        }
    }

    private static int getVitalsTop(Player player, int screenHeight) {
        // A fourth row appears only while the player is losing air, since the
        // vanilla bubbles are suppressed with the rest of the bottom HUD.
        boolean showAir = player.getAirSupply() < player.getMaxAirSupply();
        return FieldHudLayout.vitalsTop(screenHeight, showAir);
    }

    private static boolean showShelterIndicator() {
        return BlowoutClient.snapshot().active();
    }

    /**
     * Blowout shelter state, placed below JourneyMap so the bottom-left vitals
     * panel stays clean. The badge exists only for an active blowout: green is
     * safe under a roof, red means the player is exposed.
     */
    public static void drawShelterMapIndicator(GuiGraphics graphics, ExtendedGuiGraphics modern,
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

    /**
     * Territory-check feedback: while the player stands inside the quest
     * point, a compact progress panel above the slot bar shows the remaining
     * hold time. It replaces the per-second chat notifications the prototype
     * used before, in the same style as the medical-apply panel.
     */
    private static void drawQuestCheckPanel(GuiGraphics graphics, ExtendedGuiGraphics modern, Font font,
                                            Player player, int screenWidth, int screenHeight) {
        SyncPdaReputationPacket.TaskSnapshot check = null;
        SyncPdaReputationPacket.PointView point = null;
        for (SyncPdaReputationPacket.TaskSnapshot task : PdaClient.activeTasks()) {
            if (!"TERRITORY_CHECK".equals(task.type()) || task.required() <= 0
                    || task.points().isEmpty()) {
                continue;
            }
            // Pick the nearest check point: the panel shows the point the
            // player is standing in, not an arbitrary stored one.
            int radius = Math.max(1, task.targetRadius());
            for (SyncPdaReputationPacket.PointView candidate : task.points()) {
                long dx = (long) player.blockPosition().getX() - candidate.x();
                long dz = (long) player.blockPosition().getZ() - candidate.z();
                long dy = (long) player.blockPosition().getY() - candidate.y();
                boolean inside = dx * dx + dz * dz <= (long) radius * radius
                        && Math.abs(dy) <= Math.max(3, radius);
                if (inside && (point == null || corners(player, candidate)
                        < corners(player, point))) {
                    point = candidate;
                    check = task;
                }
            }
        }
        if (check == null || point == null) {
            return;
        }

        int progress = Math.round(Math.min(Math.max(0, check.pointTicks()),
                TERRITORY_HOLD_TICKS));
        int panelWidth = 280;
        int panelHeight = 40;
        int left = screenWidth / 2 - panelWidth / 2;
        // Mirrors the medical-apply panel anchor: just above the slot bar.
        int bottom = screenHeight - FieldHudLayout.PROGRESS_BOTTOM;
        int top = bottom - panelHeight;
        int right = left + panelWidth;

        drawPanel(modern, left, top, right, bottom);
        drawText(graphics, font, "ПРОВЕРКА ТОЧКИ", left + 10, top + 7, ACCENT);
        String seconds = (progress / 20) + "/" + Math.max(1, (int) (TERRITORY_HOLD_TICKS / 20)) + " сек.";
        drawTextRight(graphics, font, seconds, right - 10, top + 7, MUTED);

        int barLeft = left + 10;
        int barRight = right - 10;
        int barTop = top + 24;
        graphics.fill(barLeft, barTop, barRight, barTop + 6, BAR_BACKGROUND);
        int filledRight = barLeft + Math.round((barRight - barLeft) * clamp(progress / (float) TERRITORY_HOLD_TICKS));
        if (filledRight > barLeft) {
            graphics.fill(barLeft, barTop, filledRight, barTop + 6, BIO);
        }
    }

    /** Squared distance to a check point, for nearest-point tie breaking. */
    private static long corners(Player player, SyncPdaReputationPacket.PointView point) {
        long dx = (long) player.blockPosition().getX() - point.x();
        long dz = (long) player.blockPosition().getZ() - point.z();
        return dx * dx + dz * dz;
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

    private static void drawText(GuiGraphics graphics, Font font, Component text,
                                 int x, int y, int color) {
        graphics.drawString(font, text, x, y, color, true);
    }

    private static void drawTextRight(GuiGraphics graphics, Font font, String text,
                                      int right, int y, int color) {
        drawText(graphics, font, text, right - font.width(text), y, color);
    }

    private static void drawTextRight(GuiGraphics graphics, Font font, Component text,
                                      int right, int y, int color) {
        drawText(graphics, font, text, right - font.width(text), y, color);
    }

    private static String formatRaidTime(int totalSeconds) {
        int minutes = Math.max(0, totalSeconds) / 60;
        int seconds = Math.max(0, totalSeconds) % 60;
        return String.format(java.util.Locale.ROOT, "%02d:%02d", minutes, seconds);
    }

    private static int percent(float value, float max) {
        if (max <= 0.0f) {
            return 0;
        }
        return Math.round(100.0f * clamp(value / max));
    }

    private static float clamp(float value) {
        return Math.max(0.0f, Math.min(1.0f, value));
    }

    /**
     * Cancels the vanilla bottom HUD; Project Y draws its own field panels
     * instead. Registered on the Forge bus because overlay rendering fires
     * there.
     */
    @Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
    public static final class VanillaHudSuppressor {
        private VanillaHudSuppressor() {
        }

        @SubscribeEvent
        public static void onRenderOverlayPre(RenderGuiOverlayEvent.Pre event) {
            if (VanillaGuiOverlay.CROSSHAIR.id().equals(event.getOverlay().id())) {
                Minecraft mc = Minecraft.getInstance();
                if (mc.player != null && mc.screen == null && !mc.options.hideGui
                        && mc.options.getCameraType().isFirstPerson() && !mc.player.isSpectator()
                        && !mc.options.renderDebug && !mc.player.isScoping()
                        && !TaczFieldHudCompat.ownsCrosshair(mc.player)) {
                    event.setCanceled(true);
                    drawFieldCrosshair(event.getGuiGraphics(), mc);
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
    }

    private static void drawFieldCrosshair(GuiGraphics graphics, Minecraft mc) {
        int width = mc.getWindow().getGuiScaledWidth();
        int height = mc.getWindow().getGuiScaledHeight();
        float scale = FieldHudLayout.scale(width, height);
        graphics.pose().pushPose();
        try {
            graphics.pose().translate(width / 2.0F, height / 2.0F, 0);
            graphics.pose().scale(scale, scale, 1);
            ExtendedGuiGraphics ui = new ExtendedGuiGraphics(graphics);
            FieldHudArt.line(ui, -7, 0, -3, 0, 0.7F, TEXT);
            FieldHudArt.line(ui, 3, 0, 7, 0, 0.7F, TEXT);
            FieldHudArt.line(ui, 0, -7, 0, -3, 0.7F, TEXT);
            FieldHudArt.line(ui, 0, 3, 0, 7, 0.7F, TEXT);
        } finally {
            graphics.pose().popPose();
        }
    }
}
