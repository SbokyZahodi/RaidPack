package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.pda.ProjectYPdaCatalog;
import com.example.examplemod.extraction.StartRaidPacket;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.lwjgl.glfw.GLFW;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * Rugged field PDA on the shared Project Y interface language.
 *
 * <p>The generated frame texture contributes only the metal edge material;
 * the center of that source image is deliberately never sampled. Modern UI
 * draws the live glass, panels, tabs and interaction states, which keeps all
 * text crisp and lets the existing PDA data remain fully dynamic.</p>
 */
public final class ProjectYPdaScreen extends Screen {
    private static final int DESIGN_WIDTH = 960;
    private static final int DESIGN_HEIGHT = 540;

    private static final ResourceLocation FRAME_TEXTURE = new ResourceLocation(
            ExampleMod.MODID, "textures/gui/pda_frame_generated.png");
    private static final int FRAME_TEXTURE_WIDTH = 1672;
    private static final int FRAME_TEXTURE_HEIGHT = 941;

    private static final int SHELL_LEFT = 18;
    private static final int SHELL_TOP = 16;
    private static final int SHELL_RIGHT = 942;
    private static final int SHELL_BOTTOM = 524;

    private static final int MARGIN = 34;
    private static final int HEADER_LEFT = 48;
    private static final int HEADER_TOP = 34;
    private static final int HEADER_BOTTOM = 64;
    private static final int TAB_TOP = 72;
    private static final int TAB_HEIGHT = 30;
    private static final int TAB_GAP = 8;
    private static final int CONTENT_TOP = 114;
    private static final int CONTENT_BOTTOM = 480;
    private static final int FOOTER_Y = 496;

    private static final int CONTACT_SPLIT_X = 430;
    private static final int RAID_SPLIT_X = 572;

    // Tasks tab: full-width cards with four sections (portrait / info / reward / actions).
    private static final int TASK_CARD_HEIGHT = 88;
    private static final int TASK_CARD_EXPANDED_EXTRA = 128;
    private static final int TASK_SEC1_RIGHT = MARGIN + 138;
    private static final int TASK_SEC2_RIGHT = MARGIN + 452;
    private static final int TASK_SEC3_RIGHT = MARGIN + 628;
    private static final int TASK_BTN_HEIGHT = 30;
    private static final int TASK_BTN_GAP = 8;

    private static final int ROW_GAP = 4;

    // History tab layout: log viewport above the clear button.
    private static final int HISTORY_ROW_HEIGHT = 44;
    private static final int HISTORY_LIST_TOP = CONTENT_TOP + 52;
    private static final int HISTORY_LIST_BOTTOM = 424;
    private static final int HISTORY_LIST_RIGHT = SHELL_RIGHT - MARGIN - 8;
    private static final int HISTORY_SCROLLBAR_X = SHELL_RIGHT - MARGIN - 3;

    // Dark field-terminal palette with amber selection and restrained telemetry colors.
    private static final int COLOR_TEXT = GlassTheme.TEXT;
    private static final int COLOR_MUTED = GlassTheme.MUTED;
    private static final int COLOR_DIM = GlassTheme.DIM;
    private static final int COLOR_ACCENT = GlassTheme.ACCENT;
    private static final int COLOR_ACCENT_SOFT = GlassTheme.ACCENT_SOFT;
    private static final int COLOR_LINE = GlassTheme.LINE;
    private static final int COLOR_ROW_HOVER = 0xA52A3838;
    private static final int COLOR_ROW_ACTIVE = 0xD13A4942;
    private static final int COLOR_SURFACE = 0xB80B1317;
    private static final int COLOR_SURFACE_ALT = 0xC5111B1F;
    private static final int COLOR_SURFACE_BORDER = 0x7A435054;
    private static final int COLOR_TAB = 0xD21A2528;
    private static final int COLOR_TAB_ACTIVE = 0xE06A5932;
    private static final int COLOR_GREEN = 0xFF9FD6A8;
    private static final int COLOR_TEAL = 0xFF9FD6C8;

    private float layoutScale = 1.0F;
    private float originX;
    private float originY;
    private Tab activeTab = Tab.RAID;
    private int selectedContact;
    private int selectedTask;
    private int selectedRaid;
    private int historyScroll;
    private int taskScroll;
    private int expandedTask = -1;
    private final long openTimeMillis = System.currentTimeMillis();
    private boolean playedOpenSound;

    public ProjectYPdaScreen() {
        super(Component.translatable("screen.examplemod.pda"));
    }

    @Override
    protected void init() {
        updateLayout();
        if (!playedOpenSound) {
            playedOpenSound = true;
            ProjectYUiSounds.pdaOpen();
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        updateLayout();
        double designMouseX = toDesignX(mouseX);
        double designMouseY = toDesignY(mouseY);

        // World stays visible under the shared wash — the PDA is a device, not a menu wall.
        GlassTheme.drawBackdrop(graphics, width, height);
        graphics.pose().pushPose();
        graphics.pose().translate(originX, originY, 0.0F);
        graphics.pose().scale(layoutScale, layoutScale, 1.0F);
        try {
            ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
            drawPdaBody(graphics, modern);
            drawHeader(graphics, modern, designMouseX, designMouseY);
            drawTabs(graphics, modern, designMouseX, designMouseY);
            drawContentSurfaces(modern);
            switch (activeTab) {
                case CONTACTS -> drawContacts(graphics, modern, designMouseX, designMouseY);
                case TASKS -> drawTasks(graphics, modern, designMouseX, designMouseY);
                case RAID -> drawRaid(graphics, modern, designMouseX, designMouseY);
                case HISTORY -> drawHistory(graphics, modern, designMouseX, designMouseY);
            }
            drawFooter(graphics);
            drawGeneratedFrame(graphics, modern);
        } finally {
            graphics.pose().popPose();
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            return true;
        }

        double x = toDesignX(mouseX);
        double y = toDesignY(mouseY);
        Tab clickedTab = tabAt(x, y);
        if (clickedTab != null) {
            setActiveTab(clickedTab);
            return true;
        }

        if (activeTab == Tab.HISTORY) {
            if (!TaskNotificationClient.history().isEmpty()
                    && inside(x, y, MARGIN, 436, SHELL_RIGHT - MARGIN, 470)) {
                TaskNotificationClient.clearHistory();
                historyScroll = 0;
                ProjectYUiSounds.click();
            }
            return true;
        }

        if (activeTab == Tab.CONTACTS) {
            int contact = contactAt(x, y);
            if (contact >= 0 && contact != selectedContact) {
                selectedContact = contact;
                ProjectYUiSounds.click();
            }
        } else if (activeTab == Tab.TASKS) {
            List<TaskRow> rows = taskRows();
            int task = taskCardAt(x, y, rows.size());
            if (task >= 0) {
                if (task != selectedTask) {
                    selectedTask = task;
                    ProjectYUiSounds.click();
                }
                int top = taskCardTop(task, rows.size());
                int bottom = top + TASK_CARD_HEIGHT;
                int btnLeft = TASK_SEC3_RIGHT + 20;
                int btnRight = SHELL_RIGHT - MARGIN - 12;
                if (inside(x, y, btnLeft, top + 8, btnRight, top + 8 + TASK_BTN_HEIGHT)) {
                    expandedTask = expandedTask == task ? -1 : task;
                    ProjectYUiSounds.click();
                } else if (inside(x, y, btnLeft, bottom - 8 - TASK_BTN_HEIGHT,
                        btnRight, bottom - 8)) {
                    activateSelectedTask();
                }
            }
        } else if (activeTab == Tab.RAID) {
            int raid = raidAt(x, y);
            if (raid >= 0) {
                if (raid != selectedRaid) {
                    selectedRaid = raid;
                    ProjectYUiSounds.click();
                }
            } else if (inside(x, y, RAID_SPLIT_X + 12, 436, SHELL_RIGHT - MARGIN, 470)) {
                deployToRaid();
            }
        }
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE || keyCode == GLFW.GLFW_KEY_P) {
            onClose();
            return true;
        }
        if (keyCode >= GLFW.GLFW_KEY_1 && keyCode < GLFW.GLFW_KEY_1 + Tab.values().length) {
            setActiveTab(Tab.values()[keyCode - GLFW.GLFW_KEY_1]);
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ENTER && activeTab == Tab.TASKS) {
            activateSelectedTask();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ENTER && activeTab == Tab.RAID) {
            deployToRaid();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_LEFT || keyCode == GLFW.GLFW_KEY_RIGHT) {
            int direction = keyCode == GLFW.GLFW_KEY_RIGHT ? 1 : -1;
            setActiveTab(Tab.values()[Math.floorMod(activeTab.ordinal() + direction,
                    Tab.values().length)]);
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_UP || keyCode == GLFW.GLFW_KEY_DOWN) {
            int direction = keyCode == GLFW.GLFW_KEY_DOWN ? 1 : -1;
            if (activeTab == Tab.CONTACTS) {
                selectedContact = Math.floorMod(selectedContact + direction,
                        ProjectYPdaPrototypeData.CONTACTS.size());
                return true;
            }
            if (activeTab == Tab.TASKS) {
                int size = Math.max(1, taskRows().size());
                selectedTask = Math.floorMod(selectedTask + direction, size);
                List<TaskRow> rows = taskRows();
                int top = taskCardTop(clampTask(selectedTask, rows.size()), rows.size());
                int bottom = top + TASK_CARD_HEIGHT;
                if (top < CONTENT_TOP + 52) {
                    taskScroll -= CONTENT_TOP + 52 - top;
                } else if (bottom > CONTENT_BOTTOM) {
                    taskScroll += bottom - CONTENT_BOTTOM;
                }
                taskScroll = clampTaskScroll(taskScroll, rows.size());
                return true;
            }
            if (activeTab == Tab.RAID) {
                selectedRaid = Math.floorMod(selectedRaid + direction,
                        Math.max(1, ProjectYPdaPrototypeData.RAID_MAPS.size()));
                return true;
            }
            if (activeTab == Tab.HISTORY) {
                int stride = HISTORY_ROW_HEIGHT + ROW_GAP;
                historyScroll = clampHistoryScroll(historyScroll + direction * stride);
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (activeTab == Tab.HISTORY && delta != 0.0D) {
            int stride = HISTORY_ROW_HEIGHT + ROW_GAP;
            historyScroll = clampHistoryScroll(historyScroll - (int) Math.signum(delta) * stride);
            return true;
        }
        if (activeTab == Tab.TASKS && delta != 0.0D) {
            taskScroll = clampTaskScroll(taskScroll - (int) Math.signum(delta) * 28,
                    taskRows().size());
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    /** Single entry point for tab switches; marks the journal read on History. */
    private void setActiveTab(Tab tab) {
        if (activeTab != tab) {
            ProjectYUiSounds.pdaTab();
        }
        activeTab = tab;
        if (tab == Tab.HISTORY) {
            TaskNotificationClient.markHistoryRead();
        }
    }

    @Override
    public void onClose() {
        ProjectYUiSounds.pdaClose();
        super.onClose();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ---- chrome ----

    /** Device body below the live UI. The generated metal strips are added last. */
    private void drawPdaBody(GuiGraphics graphics, ExtendedGuiGraphics modern) {
        modern.setColor(0x73000000);
        modern.fillRoundRect(SHELL_LEFT - 5, SHELL_TOP + 4,
                SHELL_RIGHT + 5, SHELL_BOTTOM + 7, 13.0F);
        modern.setColor(0xFF11181B);
        modern.fillRoundRect(SHELL_LEFT, SHELL_TOP, SHELL_RIGHT, SHELL_BOTTOM, 10.0F);
        modern.setColor(0xFF344045);
        modern.fillRoundRect(SHELL_LEFT + 7, SHELL_TOP + 7,
                SHELL_RIGHT - 7, SHELL_BOTTOM - 7, 7.0F);
        modern.setColor(0xEB091115);
        modern.fillRoundRect(SHELL_LEFT + 9, SHELL_TOP + 9,
                SHELL_RIGHT - 9, SHELL_BOTTOM - 9, 6.0F);

        // A quiet inner-screen glow separates the display from the physical casing.
        graphics.fill(SHELL_LEFT + 13, SHELL_TOP + 14,
                SHELL_RIGHT - 13, SHELL_TOP + 15, 0x244BC0AD);
        graphics.fill(SHELL_LEFT + 13, SHELL_BOTTOM - 15,
                SHELL_RIGHT - 13, SHELL_BOTTOM - 14, 0x182A7168);
    }

    /** Background cards are selected by layout, not duplicated navigation. */
    private void drawContentSurfaces(ExtendedGuiGraphics modern) {
        int left = MARGIN - 8;
        int right = SHELL_RIGHT - MARGIN + 8;
        int top = CONTENT_TOP - 5;
        int bottom = CONTENT_BOTTOM + 1;
        switch (activeTab) {
            case CONTACTS -> {
                drawSurface(modern, left, top, CONTACT_SPLIT_X - 4, bottom, false);
                drawSurface(modern, CONTACT_SPLIT_X + 4, top, right, bottom, true);
            }
            case TASKS -> drawSurface(modern, left, top, right, bottom, false);
            case RAID -> {
                drawSurface(modern, left, top, RAID_SPLIT_X - 4, bottom, false);
                drawSurface(modern, RAID_SPLIT_X + 4, top, right, bottom, true);
            }
            case HISTORY -> drawSurface(modern, left, top, right, bottom, false);
        }
    }

    private void drawSurface(ExtendedGuiGraphics modern, int left, int top,
                             int right, int bottom, boolean alternate) {
        modern.setColor(COLOR_SURFACE_BORDER);
        modern.fillRoundRect(left, top, right, bottom, 5.0F);
        modern.setColor(alternate ? COLOR_SURFACE_ALT : COLOR_SURFACE);
        modern.fillRoundRect(left + 1, top + 1, right - 1, bottom - 1, 4.0F);
    }

    /**
     * Uses only opaque metal regions from the generated source image. Its fake
     * checkerboard center is never sampled, so the live UI remains unobstructed.
     */
    private void drawGeneratedFrame(GuiGraphics graphics, ExtendedGuiGraphics modern) {
        int edge = 11;
        int corner = 20;

        graphics.blit(FRAME_TEXTURE, SHELL_LEFT + corner, SHELL_TOP,
                SHELL_RIGHT - SHELL_LEFT - corner * 2, edge,
                116.0F, 14.0F, 1440, 42,
                FRAME_TEXTURE_WIDTH, FRAME_TEXTURE_HEIGHT);
        graphics.blit(FRAME_TEXTURE, SHELL_LEFT + corner, SHELL_BOTTOM - edge,
                SHELL_RIGHT - SHELL_LEFT - corner * 2, edge,
                116.0F, 885.0F, 1440, 40,
                FRAME_TEXTURE_WIDTH, FRAME_TEXTURE_HEIGHT);
        graphics.blit(FRAME_TEXTURE, SHELL_LEFT, SHELL_TOP + corner,
                edge, SHELL_BOTTOM - SHELL_TOP - corner * 2,
                15.0F, 112.0F, 42, 718,
                FRAME_TEXTURE_WIDTH, FRAME_TEXTURE_HEIGHT);
        graphics.blit(FRAME_TEXTURE, SHELL_RIGHT - edge, SHELL_TOP + corner,
                edge, SHELL_BOTTOM - SHELL_TOP - corner * 2,
                1615.0F, 112.0F, 42, 718,
                FRAME_TEXTURE_WIDTH, FRAME_TEXTURE_HEIGHT);

        drawFrameCorner(modern, graphics, SHELL_LEFT, SHELL_TOP, false, false);
        drawFrameCorner(modern, graphics, SHELL_RIGHT - corner, SHELL_TOP, true, false);
        drawFrameCorner(modern, graphics, SHELL_LEFT, SHELL_BOTTOM - corner, false, true);
        drawFrameCorner(modern, graphics, SHELL_RIGHT - corner,
                SHELL_BOTTOM - corner, true, true);
    }

    private void drawFrameCorner(ExtendedGuiGraphics modern, GuiGraphics graphics,
                                 int left, int top, boolean right, boolean bottom) {
        modern.setColor(0xFF20282B);
        modern.fillRoundRect(left, top, left + 20, top + 20, 7.0F);
        modern.setColor(0xFF4A5355);
        modern.fillRoundRect(left + 5, top + 5, left + 15, top + 15, 5.0F);
        modern.setColor(0xFF0A0E10);
        modern.fillRoundRect(left + 7, top + 7, left + 13, top + 13, 3.0F);
        graphics.fill(left + 9, top + 7, left + 11, top + 13, 0xFF62696A);
        graphics.fill(left + 7, top + 9, left + 13, top + 11, 0xFF62696A);
        int seam = 0x664F5A5C;
        graphics.fill(right ? left : left + 19, top + 4,
                right ? left + 1 : left + 20, top + 16, seam);
        graphics.fill(left + 4, bottom ? top : top + 19,
                left + 16, bottom ? top + 1 : top + 20, seam);
    }

    private void drawHeader(GuiGraphics graphics, ExtendedGuiGraphics modern,
                            double mouseX, double mouseY) {
        drawText(graphics, "ПДА", HEADER_LEFT + 2, HEADER_TOP, COLOR_TEXT, 16);
        drawText(graphics, Component.translatable("pda.examplemod.header.title"),
                HEADER_LEFT + 58, HEADER_TOP + 7, COLOR_DIM, 8);

        // Immersive status line: wake-up flicker, then live clock + coordinates.
        String status = booting()
                ? "● ПОДКЛЮЧЕНИЕ…"
                : currentClock() + "   " + currentCoordinates() + "   " + currentDimension();
        int statusColor = booting() && ((System.currentTimeMillis() / 400) % 2 == 0)
                ? COLOR_DIM : COLOR_MUTED;
        drawTextRight(graphics, Component.literal(status), SHELL_RIGHT - MARGIN,
                HEADER_TOP + 7, statusColor, 8);

        graphics.fill(MARGIN, HEADER_BOTTOM, SHELL_RIGHT - MARGIN, HEADER_BOTTOM + 1, COLOR_LINE);
    }

    private void drawTabs(GuiGraphics graphics, ExtendedGuiGraphics modern,
                          double mouseX, double mouseY) {
        Tab[] tabs = Tab.values();
        int total = SHELL_RIGHT - MARGIN - MARGIN;
        int tabWidth = (total - (tabs.length - 1) * TAB_GAP) / tabs.length;
        for (int index = 0; index < tabs.length; index++) {
            int left = MARGIN + index * (tabWidth + TAB_GAP);
            int right = left + tabWidth;
            boolean selected = activeTab == tabs[index];
            boolean hovered = inside(mouseX, mouseY, left, TAB_TOP, right, TAB_TOP + TAB_HEIGHT);
            modern.setColor(selected ? COLOR_ACCENT : hovered ? COLOR_ACCENT_SOFT : COLOR_SURFACE_BORDER);
            modern.fillRoundRect(left, TAB_TOP, right, TAB_TOP + TAB_HEIGHT, 5.0F);
            modern.setColor(selected ? COLOR_TAB_ACTIVE : hovered ? COLOR_ROW_HOVER : COLOR_TAB);
            modern.fillRoundRect(left + 1, TAB_TOP + 1, right - 1,
                    TAB_TOP + TAB_HEIGHT - 1, 4.0F);
            String label = Component.translatable(tabs[index].labelKey)
                    .getString().toUpperCase(Locale.ROOT);
            drawTextCentered(graphics, Component.literal(label), left, right,
                    TAB_TOP + 10, selected ? COLOR_TEXT : hovered ? COLOR_TEXT : COLOR_MUTED, 9);
            // Amber dot marks unread journal entries on the History tab.
            if (tabs[index] == Tab.HISTORY && TaskNotificationClient.unreadCount() > 0) {
                modern.setColor(COLOR_ACCENT);
                modern.fillRoundRect(right - 17, TAB_TOP + TAB_HEIGHT / 2.0F - 1.5F,
                        right - 13, TAB_TOP + TAB_HEIGHT / 2.0F + 2.5F, 2.0F);
            }
        }
        graphics.fill(MARGIN, CONTENT_TOP - 8, SHELL_RIGHT - MARGIN, CONTENT_TOP - 7, COLOR_LINE);
    }

    private void drawFooter(GuiGraphics graphics) {
        graphics.fill(MARGIN, CONTENT_BOTTOM + 8, SHELL_RIGHT - MARGIN, CONTENT_BOTTOM + 9, COLOR_LINE);
        drawText(graphics, Component.translatable("pda.examplemod.controls"),
                MARGIN, FOOTER_Y, COLOR_DIM, 8);
        drawTextRight(graphics, Component.literal("СВЯЗЬ: СТАБИЛЬНА"),
                SHELL_RIGHT - MARGIN - 18, FOOTER_Y, COLOR_GREEN, 7);
        int signalLeft = SHELL_RIGHT - MARGIN - 13;
        for (int index = 0; index < 4; index++) {
            int height = 2 + index * 2;
            graphics.fill(signalLeft + index * 3, FOOTER_Y + 7 - height,
                    signalLeft + index * 3 + 2, FOOTER_Y + 7, COLOR_GREEN);
        }
    }

    // ---- contacts ----

    private void drawContacts(GuiGraphics graphics, ExtendedGuiGraphics modern,
                              double mouseX, double mouseY) {
        drawText(graphics, Component.translatable("pda.examplemod.contacts.title"),
                MARGIN, CONTENT_TOP + 4, COLOR_TEXT, 14);
        drawText(graphics, Component.translatable("pda.examplemod.contacts.count",
                        ProjectYPdaPrototypeData.CONTACTS.size()),
                MARGIN, CONTENT_TOP + 26, COLOR_DIM, 8);
        graphics.fill(MARGIN, CONTENT_TOP + 42, CONTACT_SPLIT_X - 12, CONTENT_TOP + 43, COLOR_LINE);

        for (int index = 0; index < ProjectYPdaPrototypeData.CONTACTS.size(); index++) {
            ProjectYPdaPrototypeData.Contact contact = ProjectYPdaPrototypeData.CONTACTS.get(index);
            int top = CONTENT_TOP + 52 + index * (46 + ROW_GAP);
            boolean selected = selectedContact == index;
            boolean hovered = inside(mouseX, mouseY, MARGIN, top, CONTACT_SPLIT_X - 12, top + 46);
            drawFlatRow(modern, graphics, MARGIN, top, CONTACT_SPLIT_X - 12, top + 46,
                    selected, hovered);
            drawText(graphics, String.format(Locale.ROOT, "%02d", index + 1),
                    MARGIN + 10, top + 18, selected ? COLOR_ACCENT : COLOR_DIM, 7);
            drawPersonGlyph(modern, MARGIN + 34, top + 14,
                    selected ? COLOR_TEXT : COLOR_DIM);
            drawText(graphics, contact.name(), MARGIN + 56, top + 8,
                    selected ? COLOR_TEXT : COLOR_MUTED, 10);
            drawText(graphics, contact.role(), MARGIN + 56, top + 26, COLOR_DIM, 7);
        }

        ProjectYPdaPrototypeData.Contact contact =
                ProjectYPdaPrototypeData.CONTACTS.get(clampContact(selectedContact));
        int reputation = PdaClient.reputationFor(contact.traderIndex());
        int left = CONTACT_SPLIT_X + 16;
        int right = SHELL_RIGHT - MARGIN;

        drawText(graphics, contact.name(), left, CONTENT_TOP + 4, COLOR_TEXT, 16);
        drawText(graphics, contact.role(), left, CONTENT_TOP + 28, COLOR_ACCENT, 8);
        graphics.fill(left, CONTENT_TOP + 46, right, CONTENT_TOP + 47, COLOR_LINE);

        drawText(graphics, Component.translatable("pda.examplemod.contact.reputation"),
                left, CONTENT_TOP + 58, COLOR_DIM, 7);
        drawTextRight(graphics, Component.translatable("pda.examplemod.contact.reputation.value", reputation),
                right, CONTENT_TOP + 58, COLOR_TEXT, 9);
        drawMeter(graphics, left, CONTENT_TOP + 78, right, CONTENT_TOP + 81,
                reputationProgress(reputation), COLOR_ACCENT);
        drawText(graphics, Component.translatable("pda.examplemod.contact.reputation.min"),
                left, CONTENT_TOP + 88, COLOR_DIM, 7);
        drawTextRight(graphics, Component.translatable("pda.examplemod.contact.reputation.max"),
                right, CONTENT_TOP + 88, COLOR_DIM, 7);

        graphics.fill(left, CONTENT_TOP + 110, right, CONTENT_TOP + 111, COLOR_LINE);
        drawSignalGlyph(modern, left, CONTENT_TOP + 118, statusColor(contact.status()));
        drawText(graphics, contact.status(), left + 24, CONTENT_TOP + 120,
                statusColor(contact.status()), 9);
        drawText(graphics, Component.translatable("pda.examplemod.contact.channel"),
                left, CONTENT_TOP + 140, COLOR_DIM, 7);
        drawText(graphics, currentClock() + "  //  " + currentCoordinates(),
                left, CONTENT_TOP + 156, COLOR_DIM, 8);

        graphics.fill(left, CONTENT_TOP + 176, right, CONTENT_TOP + 177, COLOR_LINE);
        List<com.example.examplemod.network.SyncPdaReputationPacket.OfferSnapshot> contactOffers =
                PdaClient.offersFor(contact.traderIndex());
        drawText(graphics, Component.translatable("pda.examplemod.contacts.offers", contactOffers.size()),
                left, CONTENT_TOP + 186, COLOR_TEXT, 9);
        drawTextRight(graphics, rotationCountdown(),
                right, CONTENT_TOP + 188, COLOR_DIM, 7);
        int offerY = CONTENT_TOP + 206;
        if (contactOffers.isEmpty()) {
            drawText(graphics, Component.translatable("pda.examplemod.contacts.no_offers"),
                    left, offerY, COLOR_DIM, 8);
        } else {
            for (com.example.examplemod.network.SyncPdaReputationPacket.OfferSnapshot offer : contactOffers) {
                if (offerY + 30 > CONTENT_BOTTOM) {
                    break;
                }
                ProjectYPdaCatalog.Type offerType = ProjectYPdaCatalog.typeOf(offer.type());
                drawText(graphics, Component.translatable(offerType == null
                                ? "pda.examplemod.task.unknown.title"
                                : ProjectYPdaCatalog.titleKey(offerType))
                                .append(Component.literal("  //  "))
                                .append(Component.translatable("pda.examplemod.task.tier_label",
                                        offer.tier())),
                        left, offerY, COLOR_MUTED, 8);
                drawText(graphics, Component.literal("+" + offer.repReward() + " РЕП  //  ~"
                                + formatMoney(PdaClient.predictedMoney(offer)) + " ₽"
                                + (offer.items().isEmpty() ? ""
                                        : "  //  +" + offer.items().size() + " ПРЕДМ.")),
                        left, offerY + 14, COLOR_ACCENT, 7);
                offerY += 32;
            }
        }

        // Quiet hint instead of a boxed button: contacts are read-only.
        drawText(graphics, "↑ ↓  ВЫБОР   1–3  РАЗДЕЛЫ", left, CONTENT_BOTTOM - 16, COLOR_DIM, 7);
    }

    private Component rotationCountdown() {
        long next = PdaClient.nextRotationAt();
        if (next <= 0L) {
            return Component.translatable("pda.examplemod.contacts.refresh_soon");
        }
        long left = Math.max(0L, next - System.currentTimeMillis());
        return Component.translatable("pda.examplemod.contacts.refresh",
                String.format(Locale.ROOT, "%02d:%02d", left / 60_000L, (left / 1_000L) % 60L));
    }

    // ---- tasks ----

    /** One visible journal row: an accepted quest first, then a board offer. */
    private record TaskRow(String id, boolean active, String typeName, int traderIndex, int tier,
                           int baseMoney, int repReward,
                           List<com.example.examplemod.network.SyncPdaReputationPacket.ItemView> items,
                           com.example.examplemod.network.SyncPdaReputationPacket.TaskSnapshot snap) {
        static TaskRow ofActive(com.example.examplemod.network.SyncPdaReputationPacket.TaskSnapshot task) {
            return new TaskRow(task.taskId(), true, task.type(), task.traderIndex(), 0,
                    task.baseMoney(), task.repReward(), task.items(), task);
        }

        static TaskRow ofOffer(com.example.examplemod.network.SyncPdaReputationPacket.OfferSnapshot offer) {
            return new TaskRow(offer.offerId(), false, offer.type(), offer.traderIndex(), offer.tier(),
                    offer.baseMoney(), offer.repReward(), offer.items(), null);
        }

        Component title() {
            ProjectYPdaCatalog.Type type = ProjectYPdaCatalog.typeOf(typeName);
            return Component.translatable(type == null
                    ? "pda.examplemod.task.unknown.title" : ProjectYPdaCatalog.titleKey(type));
        }

        Component description() {
            ProjectYPdaCatalog.Type type = ProjectYPdaCatalog.typeOf(typeName);
            return Component.translatable(type == null
                    ? "pda.examplemod.task.unknown.description" : ProjectYPdaCatalog.descriptionKey(type));
        }
    }

    private List<TaskRow> taskRows() {
        List<TaskRow> rows = new java.util.ArrayList<>();
        for (com.example.examplemod.network.SyncPdaReputationPacket.TaskSnapshot task
                : PdaClient.activeTasks()) {
            rows.add(TaskRow.ofActive(task));
        }
        List<com.example.examplemod.network.SyncPdaReputationPacket.OfferSnapshot> offers =
                new java.util.ArrayList<>(PdaClient.offers());
        offers.sort((first, second) -> first.traderIndex() != second.traderIndex()
                ? Integer.compare(first.traderIndex(), second.traderIndex())
                : Integer.compare(second.tier(), first.tier()));
        for (com.example.examplemod.network.SyncPdaReputationPacket.OfferSnapshot offer : offers) {
            rows.add(TaskRow.ofOffer(offer));
        }
        return rows;
    }

    private void drawTasks(GuiGraphics graphics, ExtendedGuiGraphics modern,
                           double mouseX, double mouseY) {
        List<TaskRow> rows = taskRows();
        taskScroll = clampTaskScroll(taskScroll, rows.size());
        drawText(graphics, Component.translatable("pda.examplemod.tasks.title"),
                MARGIN, CONTENT_TOP + 4, COLOR_TEXT, 14);
        drawText(graphics, Component.translatable("pda.examplemod.tasks.count", rows.size()),
                MARGIN, CONTENT_TOP + 26, COLOR_DIM, 8);
        drawTextRight(graphics, rotationCountdown(),
                SHELL_RIGHT - MARGIN, CONTENT_TOP + 26, COLOR_DIM, 8);
        graphics.fill(MARGIN, CONTENT_TOP + 42, SHELL_RIGHT - MARGIN, CONTENT_TOP + 43, COLOR_LINE);

        if (rows.isEmpty()) {
            drawTextCentered(graphics, Component.translatable("pda.examplemod.tasks.empty"),
                    MARGIN, SHELL_RIGHT - MARGIN, CONTENT_TOP + 120, COLOR_DIM, 8);
            return;
        }

        int btnLeft = TASK_SEC3_RIGHT + 20;
        int btnRight = SHELL_RIGHT - MARGIN - 12;
        int listTop = CONTENT_TOP + 52;

        // Clip the whole walk of cards to the list viewport using a scissor box
        // in real window units, so partial cards are cut instead of overlapping
        // the header or the footer while scrolling.
        int scissorLeft = (int) Math.round(originX + MARGIN * layoutScale);
        int scissorTop = (int) Math.round(originY + listTop * layoutScale);
        int scissorRight = (int) Math.round(originX + (SHELL_RIGHT - MARGIN) * layoutScale);
        int scissorBottom = (int) Math.round(originY + CONTENT_BOTTOM * layoutScale);
        graphics.enableScissor(Math.max(0, scissorLeft), Math.max(0, scissorTop),
                Math.min(width, scissorRight), Math.min(height, scissorBottom));
        for (int index = 0; index < rows.size(); index++) {
            int top = taskCardTop(index, rows.size());
            int height = taskCardHeight(index);
            int bottom = top + height;
            if (top > CONTENT_BOTTOM || bottom < listTop) {
                continue;
            }
            drawTaskCard(graphics, modern, rows.get(index), index, top, bottom,
                    height, mouseX, mouseY, btnLeft, btnRight);
        }
        graphics.disableScissor();
    }

    private void drawTaskCard(GuiGraphics graphics, ExtendedGuiGraphics modern, TaskRow task,
                              int index, int top, int bottom, int height,
                              double mouseX, double mouseY, int btnLeft, int btnRight) {
        boolean selected = selectedTask == index;
        boolean hovered = inside(mouseX, mouseY, MARGIN, top, SHELL_RIGHT - MARGIN, bottom);
        drawFlatRow(modern, graphics, MARGIN, top, SHELL_RIGHT - MARGIN, bottom, selected, hovered);

        // Section separators.
        graphics.fill(TASK_SEC1_RIGHT, top + 6, TASK_SEC1_RIGHT + 1, bottom - 6, COLOR_LINE);
        graphics.fill(TASK_SEC2_RIGHT, top + 6, TASK_SEC2_RIGHT + 1, bottom - 6, COLOR_LINE);
        graphics.fill(TASK_SEC3_RIGHT, top + 6, TASK_SEC3_RIGHT + 1, bottom - 6, COLOR_LINE);

        // ---- section 1: client portrait, name and reputation ----
        boolean active = task.active();
        drawPersonGlyph(modern, MARGIN + 16, top + 10, selected ? COLOR_ACCENT : COLOR_DIM);
        drawTextTruncated(graphics, traderName(task.traderIndex()).getString(),
                MARGIN + 14, TASK_SEC1_RIGHT - 8, top + 38,
                selected ? COLOR_TEXT : COLOR_MUTED, 9);
        int rep = PdaClient.reputationFor(task.traderIndex());
        drawText(graphics, Component.translatable("pda.examplemod.contact.reputation.value", rep),
                MARGIN + 14, top + 54, COLOR_DIM, 6);
        drawMeter(graphics, MARGIN + 14, top + 66, MARGIN + 126, top + 68,
                Math.max(0.0F, reputationProgress(rep)), active ? COLOR_GREEN : COLOR_ACCENT);

        // ---- section 2: task info ----
        int columnX = MARGIN + 152;
        drawFittedText(graphics, task.title(), columnX, top + 8,
                selected ? COLOR_TEXT : COLOR_MUTED, 10);
        drawText(graphics, Component.translatable("pda.examplemod.task.type_short",
                taskType(task)), columnX, top + 28, COLOR_DIM, 8);
        if (!active) {
            drawText(graphics, Component.translatable("pda.examplemod.task.level_label", task.tier()),
                    columnX, top + 46, COLOR_DIM, 8);
        } else {
            drawText(graphics, "● " + taskStatus(task).getString(), columnX, top + 46,
                    taskStatusColor(task), 8);
        }
        if (active && task.snap() != null) {
            int progress = PdaClient.taskProgress(task.id());
            int required = Math.max(1, PdaClient.taskRequired(task.id()));
            drawMeter(graphics, columnX, top + 72, TASK_SEC2_RIGHT - 10, top + 74,
                    taskProgress(task), COLOR_GREEN);
            drawText(graphics, Component.literal(progress + " / " + required),
                    TASK_SEC2_RIGHT - 64, top + 46, COLOR_GREEN, 7);
        }

        // ---- section 3: reward ----
        int rewardX = TASK_SEC2_RIGHT + 12;
        drawText(graphics, Component.translatable("pda.examplemod.task.money",
                        formatMoney(predictedMoney(task))),
                rewardX, top + 8, COLOR_TEXT, 8);
        drawText(graphics, "+" + task.repReward() + " РЕП", rewardX, top + 26,
                COLOR_ACCENT, 8);
        if (!task.items().isEmpty()) {
            drawTextTruncated(graphics, itemSummary(task.items()).getString(),
                    rewardX, TASK_SEC3_RIGHT - 10, top + 44, COLOR_MUTED, 7);
        }

        // ---- section 4: action buttons ----
        boolean detailsHovered = inside(mouseX, mouseY, btnLeft, top + 8,
                btnRight, top + 8 + TASK_BTN_HEIGHT);
        drawActionButton(modern, graphics, btnLeft, top + 8, btnRight,
                top + 8 + TASK_BTN_HEIGHT, detailsHovered, true,
                taskExpanded(index), Component.translatable("pda.examplemod.task.details"),
                null, COLOR_TEAL, ActionGlyph.INFO);

        boolean acceptHovered = inside(mouseX, mouseY, btnLeft, bottom - 8 - TASK_BTN_HEIGHT,
                btnRight, bottom - 8);
        drawActionButton(modern, graphics, btnLeft, bottom - 8 - TASK_BTN_HEIGHT, btnRight,
                bottom - 8, acceptHovered, !active, !active,
                active ? Component.translatable("pda.examplemod.task.active_action")
                        : Component.translatable("pda.examplemod.task.accept"),
                null, COLOR_ACCENT, ActionGlyph.CONFIRM);

        // ---- expanded region: field briefing, then the live objective ----
        if (taskExpanded(index)) {
            int y0 = top + TASK_CARD_HEIGHT;
            graphics.fill(MARGIN, y0 - 6, SHELL_RIGHT - MARGIN, y0 - 5, COLOR_LINE);
            drawText(graphics, Component.translatable("pda.examplemod.task.briefing_label"),
                    MARGIN + 152, y0, COLOR_DIM, 7);
            int textRight = btnLeft - 16;
            int y = drawWrappedText(graphics, task.description(), MARGIN + 152,
                    y0 + 14, textRight, COLOR_MUTED, 8, 12);
            if (active && task.snap() != null) {
                y += 4;
                graphics.fill(MARGIN + 152, y, textRight, y + 1, COLOR_LINE);
                y += 8;
                drawText(graphics, Component.translatable("pda.examplemod.task.target",
                                PdaClient.taskTarget(task.id())),
                        MARGIN + 152, y, COLOR_MUTED, 8);
                drawText(graphics, progressText(task), MARGIN + 152, y + 14, COLOR_GREEN, 8);
                drawMeter(graphics, MARGIN + 152, y + 30, btnLeft - 16, y + 32,
                        taskProgress(task), COLOR_GREEN);
            }
        }
    }

    // ---- raid ----

    private void drawRaid(GuiGraphics graphics, ExtendedGuiGraphics modern,
                          double mouseX, double mouseY) {
        drawText(graphics, Component.translatable("pda.examplemod.raid.title"),
                MARGIN, CONTENT_TOP + 4, COLOR_TEXT, 14);
        drawText(graphics, Component.translatable("pda.examplemod.raid.hint"),
                MARGIN, CONTENT_TOP + 26, COLOR_DIM, 8);

        if (selectedRaid < 0 || selectedRaid >= ProjectYPdaPrototypeData.RAID_MAPS.size()) {
            selectedRaid = 0;
        }
        ProjectYPdaPrototypeData.RaidMap map = ProjectYPdaPrototypeData.RAID_MAPS.get(selectedRaid);

        drawText(graphics, Component.translatable("pda.examplemod.raid.map_label",
                        ProjectYPdaPrototypeData.RAID_MAPS.size()),
                MARGIN, CONTENT_TOP + 48, COLOR_DIM, 8);
        for (int index = 0; index < ProjectYPdaPrototypeData.RAID_MAPS.size(); index++) {
            ProjectYPdaPrototypeData.RaidMap candidate = ProjectYPdaPrototypeData.RAID_MAPS.get(index);
            int top = CONTENT_TOP + 68 + index * (36 + ROW_GAP);
            boolean selected = selectedRaid == index;
            boolean hovered = inside(mouseX, mouseY, MARGIN, top, RAID_SPLIT_X - 12, top + 36);
            drawFlatRow(modern, graphics, MARGIN, top, RAID_SPLIT_X - 12, top + 36,
                    selected, hovered);
            drawMapGlyph(modern, MARGIN + 14, top + 10,
                    selected ? COLOR_ACCENT : COLOR_DIM);
            drawText(graphics, candidate.name(), MARGIN + 40, top + 6,
                    selected ? COLOR_TEXT : COLOR_MUTED, 9);
            drawText(graphics, candidate.subtitle(), MARGIN + 40, top + 21, COLOR_DIM, 7);
        }

        int previewTop = CONTENT_TOP + 68 + ProjectYPdaPrototypeData.RAID_MAPS.size() * (36 + ROW_GAP) + 8;
        int previewLeft = MARGIN;
        int previewRight = RAID_SPLIT_X - 12;
        int previewBottom = previewTop + 128;
        graphics.fill(previewLeft, previewTop, previewRight, previewBottom, 0xFF0B1114);
        graphics.blit(map.preview(), previewLeft, previewTop, previewRight - previewLeft,
                previewBottom - previewTop, 0.0F, 0.0F, 16, 9, 16, 9);
        strokeRect(graphics, previewLeft, previewTop, previewRight, previewBottom, COLOR_LINE);

        drawText(graphics, map.name(), previewLeft, previewBottom + 8, COLOR_TEXT, 10);
        drawText(graphics, map.subtitle(), previewLeft, previewBottom + 24, COLOR_ACCENT, 7);
        drawText(graphics, Component.translatable("pda.examplemod.raid.territory_label"),
                previewLeft, previewBottom + 40, COLOR_DIM, 7);
        drawWrappedText(graphics, map.territory(), previewLeft, previewBottom + 54,
                previewRight, COLOR_MUTED, 8, 12);

        int left = RAID_SPLIT_X + 16;
        int right = SHELL_RIGHT - MARGIN;
        drawText(graphics, Component.translatable("pda.examplemod.raid.modifiers_label",
                        ProjectYPdaPrototypeData.RAID_MODIFIERS.size()),
                left, CONTENT_TOP + 48, COLOR_DIM, 8);
        graphics.fill(left, CONTENT_TOP + 64, right, CONTENT_TOP + 65, COLOR_LINE);
        for (int index = 0; index < ProjectYPdaPrototypeData.RAID_MODIFIERS.size(); index++) {
            ProjectYPdaPrototypeData.RaidModifier modifier =
                    ProjectYPdaPrototypeData.RAID_MODIFIERS.get(index);
            int top = CONTENT_TOP + 76 + index * 56;
            drawModifierGlyph(modern, left, top - 4, index);
            drawText(graphics, String.format(Locale.ROOT, "%02d  %s", index + 1,
                            modifier.title().getString().toUpperCase(Locale.ROOT)),
                    left + 30, top, COLOR_MUTED, 8);
            drawWrappedText(graphics, modifier.description(), left + 30, top + 16,
                    right - 70, COLOR_DIM, 8, 12);
            drawTextRight(graphics, Component.translatable("pda.examplemod.raid.mod.stub"),
                    right, top + 2, COLOR_DIM, 6);
            graphics.fill(left, top + 46, right, top + 47, COLOR_LINE);
        }

        boolean deployHovered = inside(mouseX, mouseY, left, 436, right, 470);
        drawActionButton(modern, graphics, left, 436, right, 470,
                deployHovered, true, true,
                Component.translatable("pda.examplemod.raid.deploy"),
                Component.translatable("pda.examplemod.raid.deploy_hint"),
                COLOR_ACCENT, ActionGlyph.PLAY);
    }

    private int raidAt(double mouseX, double mouseY) {
        for (int index = 0; index < ProjectYPdaPrototypeData.RAID_MAPS.size(); index++) {
            int top = CONTENT_TOP + 68 + index * (36 + ROW_GAP);
            if (inside(mouseX, mouseY, MARGIN, top, RAID_SPLIT_X - 12, top + 36)) {
                return index;
            }
        }
        return -1;
    }

    private void deployToRaid() {
        if (minecraft == null || minecraft.player == null) {
            return;
        }
        if (selectedRaid < 0 || selectedRaid >= ProjectYPdaPrototypeData.RAID_MAPS.size()) {
            selectedRaid = 0;
        }
        // Flourish before the blackout: same inspect animation as the H key
        // when a TaCZ gun is held; silent no-op otherwise.
        com.example.examplemod.compat.tacz.TaczInspectCompat.playInspectIfGunInHand();
        onClose();
        com.example.examplemod.network.ModNetworking.sendToServer(new StartRaidPacket());
    }

    // ---- history ----

    /**
     * Read-only log of every field notification received this session,
     * newest first. Scrolls with the wheel or ↑ ↓; the footer button wipes
     * the journal. Entries inherit the accent color of their category.
     */
    private void drawHistory(GuiGraphics graphics, ExtendedGuiGraphics modern,
                             double mouseX, double mouseY) {
        List<TaskNotificationClient.HistoryEntry> history = TaskNotificationClient.history();
        drawText(graphics, Component.translatable("pda.examplemod.history.title"),
                MARGIN, CONTENT_TOP + 4, COLOR_TEXT, 14);
        drawText(graphics, Component.translatable("pda.examplemod.history.count", history.size()),
                MARGIN, CONTENT_TOP + 26, COLOR_DIM, 8);
        drawTextRight(graphics, Component.translatable("pda.examplemod.history.hint"),
                SHELL_RIGHT - MARGIN, CONTENT_TOP + 26, COLOR_DIM, 8);
        graphics.fill(MARGIN, CONTENT_TOP + 42, SHELL_RIGHT - MARGIN, CONTENT_TOP + 43, COLOR_LINE);

        if (history.isEmpty()) {
            drawTextCentered(graphics, Component.translatable("pda.examplemod.history.empty"),
                    MARGIN, SHELL_RIGHT - MARGIN, CONTENT_TOP + 120, COLOR_DIM, 10);
            return;
        }

        int stride = HISTORY_ROW_HEIGHT + ROW_GAP;
        historyScroll = clampHistoryScroll(historyScroll);
        int unread = TaskNotificationClient.unreadCount();
        int viewport = HISTORY_LIST_BOTTOM - HISTORY_LIST_TOP;

        for (int row = 0; row < history.size(); row++) {
            int top = HISTORY_LIST_TOP + row * stride - historyScroll;
            int bottom = top + HISTORY_ROW_HEIGHT;
            // Rows partially outside the viewport are skipped to keep the log clipped.
            if (top < HISTORY_LIST_TOP || bottom > HISTORY_LIST_BOTTOM) {
                continue;
            }

            TaskNotificationClient.HistoryEntry entry = history.get(row);
            TaskNotificationClient.Notification notification = entry.notification();
            boolean isTask = notification.kind() == TaskNotificationClient.Kind.TASK;
            int kindColor = isTask ? COLOR_ACCENT : COLOR_TEAL;
            boolean unreadEntry = row < unread;
            boolean hovered = inside(mouseX, mouseY, MARGIN, top, HISTORY_LIST_RIGHT, bottom);
            drawFlatRow(modern, graphics, MARGIN, top, HISTORY_LIST_RIGHT, bottom,
                    false, hovered);
            drawHistoryGlyph(modern, MARGIN + 9, top + 19, kindColor);

            // Unread marker + wall-clock time of the entry.
            if (unreadEntry) {
                graphics.fill(MARGIN, top + 6, MARGIN + 2, bottom - 6, kindColor);
            }
            drawText(graphics, formatClock(entry.createdAtMillis()),
                    MARGIN + 28, top + 6,
                    unreadEntry ? kindColor : COLOR_DIM, 7);
            drawTextRight(graphics, notification.completedLabel(),
                    HISTORY_LIST_RIGHT - 10, top + 6, kindColor, 6);

            // Title line, with the reward kept right-aligned when present.
            int titleRight = HISTORY_LIST_RIGHT - 10;
            if (notification.hasReward()) {
                drawTextRight(graphics, notification.rewardLabel(), titleRight, top + 22,
                        COLOR_ACCENT, 7);
                titleRight -= textWidth(notification.rewardLabel().getString(), 7) + 12;
            }
            drawTextTruncated(graphics, notification.title().getString(), MARGIN + 28,
                    titleRight, top + 21, unreadEntry ? COLOR_TEXT : COLOR_MUTED, 9);
        }

        if (historyMaxScroll() > 0) {
            int thumbHeight = Math.max(24, Math.round(viewport
                    * viewport / (float) (history.size() * stride)));
            int thumbTop = HISTORY_LIST_TOP + Math.round(
                    (viewport - thumbHeight) * historyScroll / (float) historyMaxScroll());
            graphics.fill(HISTORY_SCROLLBAR_X, HISTORY_LIST_TOP,
                    HISTORY_SCROLLBAR_X + 1, HISTORY_LIST_BOTTOM, COLOR_LINE);
            graphics.fill(HISTORY_SCROLLBAR_X, thumbTop,
                    HISTORY_SCROLLBAR_X + 1, thumbTop + thumbHeight, 0xFF66716C);
        }

        boolean clearHovered = inside(mouseX, mouseY, MARGIN, 436, SHELL_RIGHT - MARGIN, 470);
        drawActionButton(modern, graphics, MARGIN, 436, SHELL_RIGHT - MARGIN, 470,
                clearHovered, true, false,
                Component.translatable("pda.examplemod.history.clear"),
                Component.translatable("pda.examplemod.history.clear_hint"),
                COLOR_MUTED, ActionGlyph.TRASH);
    }

    private int historyMaxScroll() {
        int stride = HISTORY_ROW_HEIGHT + ROW_GAP;
        int contentHeight = TaskNotificationClient.history().size() * stride;
        int viewport = HISTORY_LIST_BOTTOM - HISTORY_LIST_TOP;
        return Math.max(0, contentHeight - viewport);
    }

    private int clampHistoryScroll(int value) {
        return Math.max(0, Math.min(value, historyMaxScroll()));
    }

    private String formatClock(long millis) {
        return LocalTime.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT));
    }

    // ---- shared primitives ----

    private enum ActionGlyph {
        PLAY,
        CONFIRM,
        TRASH,
        INFO
    }

    private void drawActionButton(ExtendedGuiGraphics modern, GuiGraphics graphics,
                                  int left, int top, int right, int bottom,
                                  boolean hovered, boolean enabled, boolean primary,
                                  Component label, Component hint, int accent,
                                  ActionGlyph glyph) {
        int border = !enabled ? 0x59434B4C
                : primary || hovered ? accent : COLOR_SURFACE_BORDER;
        int body = !enabled ? 0xA6172022
                : primary ? (hovered ? 0xFF735D31 : 0xE85A4B2C)
                : hovered ? COLOR_ROW_HOVER : COLOR_TAB;
        modern.setColor(border);
        modern.fillRoundRect(left, top, right, bottom, 6.0F);
        modern.setColor(body);
        modern.fillRoundRect(left + 1, top + 1, right - 1, bottom - 1, 5.0F);

        int iconLeft = left + 17;
        int iconTop = top + (bottom - top - 14) / 2;
        drawActionGlyph(modern, graphics, iconLeft, iconTop, glyph,
                enabled ? COLOR_TEXT : COLOR_DIM);
        graphics.fill(left + 43, top + 7, left + 44, bottom - 7,
                enabled ? COLOR_LINE : 0x303A4243);

        int textLeft = left + 48;
        int textHeight = hint == null ? 9 : 26;
        int textY = top + (bottom - top - textHeight) / 2;
        if (hint == null) {
            drawTextCentered(graphics, label, textLeft, right, textY,
                    enabled ? COLOR_TEXT : COLOR_GREEN, 9);
        } else {
            drawTextCentered(graphics, label, textLeft, right, textY - 1,
                    enabled ? COLOR_TEXT : COLOR_DIM, 9);
            drawTextCentered(graphics, hint, textLeft, right, textY + 12, COLOR_DIM, 6);
        }
    }

    private void drawActionGlyph(ExtendedGuiGraphics modern, GuiGraphics graphics,
                                 int left, int top, ActionGlyph glyph, int color) {
        switch (glyph) {
            case PLAY -> {
                graphics.fill(left + 3, top + 2, left + 5, top + 12, color);
                graphics.fill(left + 5, top + 4, left + 8, top + 10, color);
                graphics.fill(left + 8, top + 6, left + 11, top + 8, color);
            }
            case CONFIRM -> {
                graphics.fill(left + 1, top + 7, left + 4, top + 9, color);
                graphics.fill(left + 3, top + 8, left + 6, top + 11, color);
                graphics.fill(left + 5, top + 6, left + 8, top + 10, color);
                graphics.fill(left + 7, top + 4, left + 11, top + 7, color);
            }
            case TRASH -> {
                modern.setColor(color);
                modern.fillRoundRect(left + 3, top + 4, left + 11, top + 13, 1.5F);
                graphics.fill(left + 2, top + 2, left + 12, top + 4, color);
                graphics.fill(left + 5, top, left + 9, top + 2, color);
                graphics.fill(left + 5, top + 6, left + 6, top + 11, 0xAA11181A);
                graphics.fill(left + 8, top + 6, left + 9, top + 11, 0xAA11181A);
            }
            case INFO -> {
                graphicsLineBox(modern, left + 1, top + 1, left + 13, top + 13, color);
                graphics.fill(left + 6, top + 3, left + 8, top + 5, color);
                graphics.fill(left + 6, top + 6, left + 8, top + 11, color);
            }
        }
    }

    private void drawPersonGlyph(ExtendedGuiGraphics modern, int left, int top, int color) {
        modern.setColor(color);
        modern.fillRoundRect(left + 4, top, left + 10, top + 6, 3.0F);
        modern.fillRoundRect(left + 1, top + 8, left + 13, top + 15, 4.0F);
        modern.setColor(COLOR_SURFACE);
        modern.fillRoundRect(left + 4, top + 10, left + 10, top + 15, 2.0F);
    }

    private void drawTargetGlyph(ExtendedGuiGraphics modern, int left, int top, int color) {
        graphicsLineBox(modern, left + 1, top + 1, left + 13, top + 13, color);
        modern.setColor(color);
        modern.fillRoundRect(left + 5, top + 5, left + 9, top + 9, 2.0F);
    }

    private void graphicsLineBox(ExtendedGuiGraphics modern, int left, int top,
                                 int right, int bottom, int color) {
        modern.setColor(color);
        modern.fillRoundRect(left, top, right, bottom, 3.0F);
        modern.setColor(COLOR_SURFACE);
        modern.fillRoundRect(left + 2, top + 2, right - 2, bottom - 2, 2.0F);
    }

    private void drawMapGlyph(ExtendedGuiGraphics modern, int left, int top, int color) {
        modern.setColor(0x8C263236);
        modern.fillRoundRect(left, top, left + 18, top + 16, 3.0F);
        modern.setColor(color);
        modern.fillRoundRect(left + 3, top + 3, left + 6, top + 13, 1.0F);
        modern.fillRoundRect(left + 8, top + 2, left + 11, top + 12, 1.0F);
        modern.fillRoundRect(left + 13, top + 4, left + 16, top + 14, 1.0F);
    }

    private void drawModifierGlyph(ExtendedGuiGraphics modern, int left, int top, int index) {
        modern.setColor(0xA1263336);
        modern.fillRoundRect(left, top, left + 22, top + 22, 4.0F);
        modern.setColor(index == 2 ? COLOR_ACCENT : COLOR_TEAL);
        if (index == 0) {
            modern.fillRoundRect(left + 4, top + 9, left + 18, top + 14, 3.0F);
            modern.fillRoundRect(left + 7, top + 6, left + 13, top + 13, 3.0F);
        } else if (index == 1) {
            modern.fillRoundRect(left + 9, top + 4, left + 13, top + 18, 2.0F);
            modern.fillRoundRect(left + 4, top + 9, left + 18, top + 13, 2.0F);
        } else {
            modern.fillRoundRect(left + 5, top + 5, left + 17, top + 17, 2.0F);
            modern.setColor(0xCC11191C);
            modern.fillRoundRect(left + 8, top + 8, left + 14, top + 14, 1.5F);
        }
    }

    private void drawSignalGlyph(ExtendedGuiGraphics modern, int left, int top, int color) {
        modern.setColor(color);
        modern.fillRoundRect(left + 7, top + 6, left + 11, top + 10, 2.0F);
        modern.fillRoundRect(left + 3, top + 4, left + 5, top + 12, 1.0F);
        modern.fillRoundRect(left + 13, top + 4, left + 15, top + 12, 1.0F);
        modern.fillRoundRect(left, top + 1, left + 2, top + 15, 1.0F);
        modern.fillRoundRect(left + 16, top + 1, left + 18, top + 15, 1.0F);
    }

    private void drawHistoryGlyph(ExtendedGuiGraphics modern, int left, int top, int color) {
        modern.setColor(color);
        modern.fillRoundRect(left, top - 6, left + 13, top + 7, 3.0F);
        modern.setColor(0xCC11191C);
        modern.fillRoundRect(left + 3, top - 3, left + 10, top - 2, 0.5F);
        modern.fillRoundRect(left + 3, top, left + 10, top + 1, 0.5F);
        modern.fillRoundRect(left + 3, top + 3, left + 8, top + 4, 0.5F);
    }

    /** Rounded terminal row with an amber selection rail and a quiet divider. */
    private void drawFlatRow(ExtendedGuiGraphics modern, GuiGraphics graphics,
                             int left, int top, int right, int bottom,
                             boolean selected, boolean hovered) {
        if (selected || hovered) {
            modern.setColor(selected ? COLOR_ROW_ACTIVE : COLOR_ROW_HOVER);
            modern.fillRoundRect(left, top, right, bottom, 3.0F);
        }
        graphics.fill(left, bottom - 1, right, bottom, COLOR_LINE);
    }

    private void drawMeter(GuiGraphics graphics, int left, int top, int right, int bottom,
                           float progress, int color) {
        graphics.fill(left, top, right, bottom, 0xFF1A2126);
        int filledRight = left + Math.round((right - left)
                * Math.max(0.0F, Math.min(1.0F, progress)));
        if (filledRight > left) {
            graphics.fill(left, top, filledRight, bottom, color);
        }
    }

    private void strokeRect(GuiGraphics graphics, int left, int top, int right,
                            int bottom, int color) {
        graphics.fill(left, top, right, top + 1, color);
        graphics.fill(left, bottom - 1, right, bottom, color);
        graphics.fill(left, top, left + 1, bottom, color);
        graphics.fill(right - 1, top, right, bottom, color);
    }

    private boolean booting() {
        return System.currentTimeMillis() - openTimeMillis < 700;
    }

    private int tabLeft(int index) {
        int total = SHELL_RIGHT - MARGIN - MARGIN;
        int tabWidth = (total - (Tab.values().length - 1) * TAB_GAP) / Tab.values().length;
        return MARGIN + index * (tabWidth + TAB_GAP);
    }

    private int tabRight(int index) {
        int total = SHELL_RIGHT - MARGIN - MARGIN;
        int tabWidth = (total - (Tab.values().length - 1) * TAB_GAP) / Tab.values().length;
        return tabLeft(index) + tabWidth;
    }

    private Tab tabAt(double x, double y) {
        for (int index = 0; index < Tab.values().length; index++) {
            if (inside(x, y, tabLeft(index), TAB_TOP, tabRight(index), TAB_TOP + TAB_HEIGHT)) {
                return Tab.values()[index];
            }
        }
        return null;
    }

    /** Draws space-wrapped text and returns the y below the last rendered line. */
    private int drawWrappedText(GuiGraphics graphics, Component text, int x, int y,
                                int right, int color, int size, int lineHeight) {
        String[] words = text.getString().split(" ");
        StringBuilder line = new StringBuilder();
        int lineY = y;
        for (String word : words) {
            String candidate = line.length() == 0 ? word : line + " " + word;
            if (line.length() > 0 && textWidth(candidate, size) > right - x) {
                drawText(graphics, Component.literal(line.toString()), x, lineY, color, size);
                line.setLength(0);
                line.append(word);
                lineY += lineHeight;
            } else {
                line.setLength(0);
                line.append(candidate);
            }
        }
        if (line.length() > 0) {
            drawText(graphics, Component.literal(line.toString()), x, lineY, color, size);
            lineY += lineHeight;
        }
        return lineY;
    }

    private void drawFittedText(GuiGraphics graphics, Component text, int x, int y, int color, int size) {
        int right = activeTab == Tab.TASKS ? TASK_SEC2_RIGHT - 10 : SHELL_RIGHT - MARGIN - 12;
        int available = Math.max(1, Math.round((right - x) * 9.0F / size));
        String value = text.getString();
        if (font.width(value) > available) {
            value = font.plainSubstrByWidth(value, Math.max(0, available - font.width("..."))) + "...";
        }
        drawText(graphics, value, x, y, color, size);
    }

    /** Draws plain text truncated with "..." so it never crosses the right bound. */
    private void drawTextTruncated(GuiGraphics graphics, String text, int x, int right,
                                   int y, int color, int size) {
        int available = Math.max(1, Math.round((right - x) * 9.0F / size));
        String value = text;
        if (font.width(value) > available) {
            value = font.plainSubstrByWidth(value, Math.max(0, available - font.width("..."))) + "...";
        }
        drawText(graphics, value, x, y, color, size);
    }

    private void drawText(GuiGraphics graphics, Component text, int x, int y,
                          int color, int size) {
        // Float coordinates keep scaled text from drifting by a device pixel,
        // which made labels look off-center against the blocks behind them.
        graphics.pose().pushPose();
        float scale = size / 9.0F;
        graphics.pose().scale(scale, scale, 1.0F);
        graphics.drawString(font, text.getString(), x / scale, y / scale, color, false);
        graphics.pose().popPose();
    }

    private void drawText(GuiGraphics graphics, String text, int x, int y,
                          int color, int size) {
        drawText(graphics, Component.literal(text), x, y, color, size);
    }

    private void drawTextCentered(GuiGraphics graphics, Component text, int left, int right,
                                   int y, int color, int size) {
        int scaledWidth = Math.round(font.width(text) * (size / 9.0F));
        // Never let centered labels spill past the block they belong to.
        int x = left + (right - left - scaledWidth) / 2;
        if (scaledWidth > right - left) {
            drawTextTruncated(graphics, text.getString(), left, right, y, color, size);
            return;
        }
        drawText(graphics, text, x, y, color, size);
    }

    private void drawTextRight(GuiGraphics graphics, Component text, int right, int y,
                               int color, int size) {
        int scaledWidth = Math.round(font.width(text) * (size / 9.0F));
        drawText(graphics, text, right - scaledWidth, y, color, size);
    }

    private int textWidth(String text, int size) {
        return Math.round(font.width(text) * (size / 9.0F));
    }

    private Component taskStatus(TaskRow row) {
        if (row.active()) {
            return Component.translatable("pda.examplemod.task.active");
        }
        return Component.translatable("pda.examplemod.task.offer_from", traderName(row.traderIndex()));
    }

    private Component taskType(TaskRow row) {
        if (row.typeName() == null || row.typeName().isBlank()) {
            return Component.translatable("pda.examplemod.task.type.unknown");
        }
        return Component.translatable("pda.examplemod.task.type."
                + row.typeName().toLowerCase(Locale.ROOT));
    }

    private Component progressText(TaskRow row) {
        // Territory checks report verified points; other types report units
        // or world tasks. No tick-to-second conversion anywhere any more.
        int progress = PdaClient.taskProgress(row.id());
        int required = PdaClient.taskRequired(row.id());
        return Component.translatable("pda.examplemod.task.progress", progress, required);
    }

    private float taskProgress(TaskRow row) {
        int required = PdaClient.taskRequired(row.id());
        if (required <= 0) {
            return 0.0F;
        }
        int progress = PdaClient.taskProgress(row.id());
        return progress / (float) required;
    }

    private int taskStatusColor(TaskRow row) {
        return row.active() ? COLOR_GREEN : COLOR_ACCENT;
    }

    private Component traderName(int traderIndex) {
        if (traderIndex < 0 || traderIndex >= ProjectYPdaPrototypeData.CONTACTS.size()) {
            return Component.literal("—");
        }
        return ProjectYPdaPrototypeData.CONTACTS.get(traderIndex).name();
    }

    private int predictedMoney(TaskRow row) {
        if (row.active() && row.snap() != null) {
            return PdaClient.predictedMoney(row.snap());
        }
        return com.example.examplemod.pda.OfferEconomy.moneyFor(
                row.baseMoney(), PdaClient.reputationFor(row.traderIndex()));
    }

    private static Component itemSummary(
            List<com.example.examplemod.network.SyncPdaReputationPacket.ItemView> items) {
        net.minecraft.network.chat.MutableComponent result = Component.empty();
        if (items != null) {
            for (com.example.examplemod.network.SyncPdaReputationPacket.ItemView item : items) {
                if (!result.getSiblings().isEmpty()) {
                    result.append(Component.literal(", "));
                }
                result.append(com.example.examplemod.pda.QuestRewardTable.displayName(
                        item.catalogId()));
                if (item.count() > 1) {
                    result.append(Component.literal(" ×" + item.count()));
                }
            }
        }
        return result;
    }

    private static String formatMoney(int amount) {
        String value = Integer.toString(Math.max(0, amount));
        StringBuilder result = new StringBuilder();
        int head = value.length() % 3;
        if (head == 0) {
            head = 3;
        }
        result.append(value, 0, head);
        for (int index = head; index < value.length(); index += 3) {
            result.append(' ').append(value, index, index + 3);
        }
        return result.toString();
    }

    private int statusColor(Component status) {
        String value = status.getString().toLowerCase(Locale.ROOT);
        if (value.contains("нет") || value.contains("no data")) {
            return COLOR_DIM;
        }
        if (value.contains("ожида") || value.contains("await")) {
            return COLOR_ACCENT;
        }
        return COLOR_GREEN;
    }

    private float reputationProgress(int reputation) {
        return (reputation - ProjectYPdaCatalog.MIN_REPUTATION)
                / (float) (ProjectYPdaCatalog.MAX_REPUTATION - ProjectYPdaCatalog.MIN_REPUTATION);
    }

    private String currentDimension() {
        if (minecraft.level == null) {
            return Component.translatable("pda.examplemod.overview.offline").getString();
        }
        return minecraft.level.dimension().location().getPath().toUpperCase(Locale.ROOT);
    }

    private String currentCoordinates() {
        if (minecraft.player == null) {
            return Component.translatable("pda.examplemod.overview.no_coordinates").getString();
        }
        return String.format(Locale.ROOT, "X %d  Y %d  Z %d",
                (int) Math.floor(minecraft.player.getX()),
                (int) Math.floor(minecraft.player.getY()),
                (int) Math.floor(minecraft.player.getZ()));
    }

    private String currentClock() {
        if (minecraft.level == null) {
            return "--:--";
        }
        long dayTime = minecraft.level.getDayTime() % 24000L;
        int hours = (int) ((dayTime / 1000L + 6L) % 24L);
        int minutes = (int) ((dayTime % 1000L) * 60L / 1000L);
        return String.format(Locale.ROOT, "%02d:%02d", hours, minutes);
    }

    private void activateSelectedTask() {
        List<TaskRow> rows = taskRows();
        if (selectedTask < 0 || selectedTask >= rows.size()) {
            return;
        }
        TaskRow row = rows.get(selectedTask);
        if (!row.active()) {
            PdaClient.requestStartTask(row.id());
            ProjectYUiSounds.confirm();
        }
    }

    private int clampContact(int index) {
        return Math.max(0, Math.min(ProjectYPdaPrototypeData.CONTACTS.size() - 1, index));
    }

    private int clampTask(int index, int size) {
        return Math.max(0, Math.min(Math.max(0, size - 1), index));
    }

    private int taskCardHeight(int index) {
        return TASK_CARD_HEIGHT + (taskExpanded(index) ? TASK_CARD_EXPANDED_EXTRA : 0);
    }

    private boolean taskExpanded(int index) {
        return expandedTask == index;
    }

    private int taskCardTop(int index, int size) {
        int top = CONTENT_TOP + 52;
        for (int i = 0; i < index; i++) {
            top += taskCardHeight(i) + ROW_GAP;
        }
        return top - taskScroll;
    }

    private int taskCardAt(double mouseX, double mouseY, int size) {
        for (int index = 0; index < size; index++) {
            int top = taskCardTop(index, size);
            if (inside(mouseX, mouseY, MARGIN, top, SHELL_RIGHT - MARGIN,
                    top + taskCardHeight(index))
                    && mouseY >= CONTENT_TOP + 52 && mouseY < CONTENT_BOTTOM) {
                return index;
            }
        }
        return -1;
    }

    private int clampTaskScroll(int value, int size) {
        int viewport = CONTENT_BOTTOM - (CONTENT_TOP + 52);
        int content = -ROW_GAP;
        for (int index = 0; index < size; index++) {
            content += taskCardHeight(index) + ROW_GAP;
        }
        return Math.max(0, Math.min(value, Math.max(0, content - viewport)));
    }

    private int contactAt(double mouseX, double mouseY) {
        for (int index = 0; index < ProjectYPdaPrototypeData.CONTACTS.size(); index++) {
            int top = CONTENT_TOP + 52 + index * (46 + ROW_GAP);
            if (inside(mouseX, mouseY, MARGIN, top, CONTACT_SPLIT_X - 12, top + 46)) {
                return index;
            }
        }
        return -1;
    }

    private void updateLayout() {
        layoutScale = Math.min(width / (float) DESIGN_WIDTH, height / (float) DESIGN_HEIGHT);
        originX = (width - DESIGN_WIDTH * layoutScale) * 0.5F;
        originY = (height - DESIGN_HEIGHT * layoutScale) * 0.5F;
    }

    private double toDesignX(double mouseX) {
        return (mouseX - originX) / layoutScale;
    }

    private double toDesignY(double mouseY) {
        return (mouseY - originY) / layoutScale;
    }

    private static boolean inside(double x, double y, int left, int top,
                                  int right, int bottom) {
        return x >= left && x < right && y >= top && y < bottom;
    }

    private enum Tab {
        RAID("pda.examplemod.nav.raid"),
        TASKS("pda.examplemod.nav.tasks"),
        CONTACTS("pda.examplemod.nav.contacts"),
        HISTORY("pda.examplemod.nav.history");

        private final String labelKey;

        Tab(String labelKey) {
            this.labelKey = labelKey;
        }
    }
}
