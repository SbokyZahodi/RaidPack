package com.example.examplemod.client;

import com.example.examplemod.pda.ProjectYPdaCatalog;
import com.example.examplemod.extraction.StartRaidPacket;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * Graphite-glass PDA. Modern UI draws panels, cards and vector symbols;
 * all gameplay data continues to come from the existing server snapshots.
 */
public final class ProjectYPdaScreen extends Screen {
    private static final int DESIGN_WIDTH = 960;
    private static final int DESIGN_HEIGHT = 540;

    private static final int SHELL_LEFT = 32;
    private static final int SHELL_TOP = 36;
    private static final int SHELL_RIGHT = 928;
    private static final int SHELL_BOTTOM = 514;

    private static final int MARGIN = 40;
    private static final int RAIL_W = 106;
    private static final int CONTENT_LEFT = 176;
    private static final int CONTENT_RIGHT = 918;
    private static final int RAIL_TOP = 90;
    private static final int RAIL_ITEM_HEIGHT = 44;
    private static final int RAIL_ITEM_GAP = 8;
    private static final int HEADER_LEFT = 48;
    private static final int HEADER_TOP = 50;
    private static final int HEADER_BOTTOM = 74;
    private static final int CONTENT_TOP = 96;
    private static final int CONTENT_BOTTOM = 454;
    private static final int FOOTER_Y = 486;
    private static final int LIST_HEADER_HEIGHT = 66;
    private static final int ACTION_TOP = 412;
    private static final int ACTION_BOTTOM = 454;
    private static final int CLEAR_LEFT = CONTENT_RIGHT - 224;

    private static final int CONTACT_SPLIT_X = 450;
    private static final int CONTACT_LIST_TOP = CONTENT_TOP + 44;
    private static final int CONTACT_ROW_HEIGHT = 56;
    private static final int CONTACT_OFFERS_TOP = CONTENT_TOP + 204;
    private static final int CONTACT_OFFERS_BOTTOM = CONTENT_BOTTOM - 12;
    private static final int OFFER_ROW_HEIGHT = 48;
    private static final int RAID_SPLIT_X = 676;
    private static final int RAID_ROW_HEIGHT = 52;

    // Tasks tab: full-width cards with four sections (portrait / info / reward / actions).
    private static final int TASK_CARD_HEIGHT = 96;
    private static final int TASK_SEC1_RIGHT = CONTENT_LEFT + 108;
    private static final int TASK_SEC2_RIGHT = CONTENT_LEFT + 386;
    private static final int TASK_SEC3_RIGHT = CONTENT_LEFT + 570;
    private static final int TASK_BTN_HEIGHT = 24;
    private static final int REFRESH_LEFT = CONTENT_RIGHT - 236;
    private static final int REFRESH_TOP = CONTENT_TOP + 2;
    private static final int REFRESH_BOTTOM = CONTENT_TOP + 36;

    private static final int ROW_GAP = 6;

    // History tab layout: log viewport above the clear button.
    private static final int HISTORY_ROW_HEIGHT = 68;
    private static final int HISTORY_LIST_TOP = CONTENT_TOP + 44;
    private static final int HISTORY_LIST_BOTTOM = ACTION_TOP - 12;
    private static final int HISTORY_LIST_RIGHT = CONTENT_RIGHT - 8;
    private static final int HISTORY_SCROLLBAR_X = CONTENT_RIGHT - 3;

    // Current UI guideline tokens; leave the notification/HUD palette independent.
    private static final int COLOR_TEXT = GlassTheme.TEXT;
    private static final int COLOR_MUTED = GlassTheme.MUTED;
    private static final int COLOR_DIM = GlassTheme.DIM;
    private static final int COLOR_ACCENT = GlassTheme.ACCENT;
    private static final int COLOR_ACCENT_SOFT = GlassTheme.ACCENT_SOFT;
    private static final int COLOR_LINE = 0x70414B4D;
    private static final int COLOR_ROW_HOVER = 0xE82C3536;
    private static final int COLOR_ROW_ACTIVE = 0xDE352B19;
    private static final int COLOR_SURFACE = 0xD9101518;
    private static final int COLOR_SURFACE_ALT = 0xDA212A2C;
    private static final int COLOR_SURFACE_BORDER = 0x99626A6C;
    private static final int COLOR_TAB = 0xC4182023;

    private float layoutScale = 1.0F;
    private float originX;
    private float originY;
    private Tab activeTab = Tab.RAID;
    private int selectedContact;
    private int selectedTask;
    private int selectedRaid;
    private int historyScroll;
    private int taskScroll;
    private int contactOffersScroll;
    private int expandedTask = -1;
    private int expandedTaskExtraHeight;
    private boolean playedOpenSound;
    private int boardSyncTicks;

    public ProjectYPdaScreen() {
        super(Component.translatable("screen.examplemod.pda"));
    }

    @Override
    protected void init() {
        updateLayout();
        PdaClient.requestBoardSync();
        if (!playedOpenSound) {
            playedOpenSound = true;
            ProjectYUiSounds.pdaOpen();
        }
    }

    @Override
    public void tick() {
        if (++boardSyncTicks >= 20) {
            boardSyncTicks = 0;
            PdaClient.requestBoardSync();
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        updateLayout();
        double designMouseX = toDesignX(mouseX);
        double designMouseY = toDesignY(mouseY);

        // Translucent panels share the same design-to-window transform as hit testing.
        GlassTheme.drawBackdrop(graphics, width, height);
        graphics.pose().pushPose();
        graphics.pose().translate(originX, originY, 0.0F);
        graphics.pose().scale(layoutScale, layoutScale, 1.0F);
        try {
            ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
            drawPdaBody(graphics, modern);
            drawHeader(graphics, modern, designMouseX, designMouseY);
            drawNavRail(graphics, modern, designMouseX, designMouseY);
            drawContentSurfaces(modern);
            switch (activeTab) {
                case CONTACTS -> drawContacts(graphics, modern, designMouseX, designMouseY);
                case TASKS -> drawTasks(graphics, modern, designMouseX, designMouseY);
                case RAID -> drawRaid(graphics, modern, designMouseX, designMouseY);
                case HISTORY -> drawHistory(graphics, modern, designMouseX, designMouseY);
            }
            drawFooter(graphics, modern);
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
                    && inside(x, y, CLEAR_LEFT, ACTION_TOP, CONTENT_RIGHT, ACTION_BOTTOM)) {
                TaskNotificationClient.clearHistory();
                historyScroll = 0;
                ProjectYUiSounds.click();
            } else {
                List<TaskNotificationClient.HistoryEntry> history = TaskNotificationClient.history();
                for (int row = 0; row < history.size(); row++) {
                    int top = HISTORY_LIST_TOP + row * (HISTORY_ROW_HEIGHT + ROW_GAP) - historyScroll;
                    int bottom = top + HISTORY_ROW_HEIGHT;
                    var summary = history.get(row).notification().raidSummary();
                    if (summary != null && bottom > HISTORY_LIST_TOP && top < HISTORY_LIST_BOTTOM
                            && inside(x, y, CONTENT_LEFT, Math.max(top, HISTORY_LIST_TOP),
                            HISTORY_LIST_RIGHT, Math.min(bottom, HISTORY_LIST_BOTTOM))) {
                        ProjectYUiSounds.click();
                        minecraft.setScreen(new RaidSummaryScreen(summary, this));
                        break;
                    }
                }
            }
            return true;
        }

        if (activeTab == Tab.CONTACTS) {
            int contact = contactAt(x, y);
            if (contact >= 0 && contact != selectedContact) {
                selectedContact = contact;
                contactOffersScroll = 0;
                ProjectYUiSounds.click();
            }
        } else if (activeTab == Tab.TASKS) {
            if (inside(x, y, REFRESH_LEFT, REFRESH_TOP, CONTENT_RIGHT, REFRESH_BOTTOM)) {
                if (PdaClient.canRefreshOffers()) {
                    PdaClient.requestRefreshOffers();
                    taskScroll = 0;
                    selectedTask = 0;
                    expandedTask = -1;
                    ProjectYUiSounds.click();
                }
                return true;
            }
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
                int btnRight = CONTENT_RIGHT - 12;
                if (inside(x, y, btnLeft, top + 8, btnRight, top + 8 + TASK_BTN_HEIGHT)) {
                    expandedTask = expandedTask == task ? -1 : task;
                    updateExpandedTaskHeight(rows);
                    taskScroll = clampTaskScroll(taskScroll, rows.size());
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
            } else if (inside(x, y, RAID_SPLIT_X + 16, ACTION_TOP, CONTENT_RIGHT, ACTION_BOTTOM)) {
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
                contactOffersScroll = 0;
                return true;
            }
            if (activeTab == Tab.TASKS) {
                int size = Math.max(1, taskRows().size());
                selectedTask = Math.floorMod(selectedTask + direction, size);
                List<TaskRow> rows = taskRows();
                int top = taskCardTop(clampTask(selectedTask, rows.size()), rows.size());
                int bottom = top + TASK_CARD_HEIGHT;
                if (top < CONTENT_TOP + LIST_HEADER_HEIGHT) {
                    taskScroll -= CONTENT_TOP + LIST_HEADER_HEIGHT - top;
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
        if (activeTab == Tab.CONTACTS && delta != 0.0D
                && inside(toDesignX(mouseX), toDesignY(mouseY), CONTACT_SPLIT_X + 16,
                CONTACT_OFFERS_TOP, CONTENT_RIGHT, CONTACT_OFFERS_BOTTOM)) {
            contactOffersScroll = clampContactOffersScroll(contactOffersScroll
                    - (int) Math.signum(delta) * 28);
            return true;
        }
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

    /** Separate glass header, navigation and keyboard surfaces, without a device bezel. */
    private void drawPdaBody(GuiGraphics graphics, ExtendedGuiGraphics modern) {
        drawSurface(modern, SHELL_LEFT, SHELL_TOP, SHELL_RIGHT, HEADER_BOTTOM, false);
        drawSurface(modern, SHELL_LEFT, RAIL_TOP - 8, MARGIN + RAIL_W + 8,
                CONTENT_BOTTOM + 12, false);
        drawSurface(modern, SHELL_LEFT, FOOTER_Y - 12, SHELL_RIGHT, SHELL_BOTTOM, false);
    }

    private void drawContentSurfaces(ExtendedGuiGraphics modern) {
        int left = CONTENT_LEFT - 14;
        int right = CONTENT_RIGHT + 10;
        int top = RAIL_TOP - 8;
        int bottom = CONTENT_BOTTOM + 12;
        switch (activeTab) {
            case CONTACTS -> {
                drawSurface(modern, left, top, CONTACT_SPLIT_X - 4, bottom, false);
                drawSurface(modern, CONTACT_SPLIT_X + 4, top, right, bottom, false);
            }
            case RAID -> {
                drawSurface(modern, left, top, RAID_SPLIT_X - 4, bottom, false);
                drawSurface(modern, RAID_SPLIT_X + 4, top, right, bottom, false);
            }
            case TASKS, HISTORY -> drawSurface(modern, left, top, right, bottom, false);
        }
    }

    private void drawSurface(ExtendedGuiGraphics modern, int left, int top,
                             int right, int bottom, boolean alternate) {
        modern.setColor(alternate ? COLOR_SURFACE_ALT : COLOR_SURFACE);
        modern.fillRoundRect(left, top, right, bottom, 5);
        modern.setColor(COLOR_SURFACE_BORDER);
        modern.setStrokeWidth(0.8F);
        modern.strokeRoundRect(left, top, right, bottom, 5);
        modern.setStrokeWidth(1);
    }
    private void drawHeader(GuiGraphics graphics, ExtendedGuiGraphics modern,
                            double mouseX, double mouseY) {
        drawText(graphics, Component.translatable("pda.examplemod.title"), HEADER_LEFT, HEADER_TOP, COLOR_TEXT, 13);

        drawTextRight(graphics, Component.literal(currentClock() + "  ·  " + currentCoordinates()),
                CONTENT_RIGHT, HEADER_TOP + 4, COLOR_MUTED, 7);

    }

    /** Closed amber outlines identify selection; cards and gaps separate sections. */
    private void drawNavRail(GuiGraphics graphics, ExtendedGuiGraphics modern,
                             double mouseX, double mouseY) {
        Tab[] tabs = Tab.values();
        for (int index = 0; index < tabs.length; index++) {
            int top = railTop(index);
            int bottom = top + RAIL_ITEM_HEIGHT;
            boolean selected = activeTab == tabs[index];
            boolean hovered = inside(mouseX, mouseY, MARGIN, top, MARGIN + RAIL_W, bottom);
            drawFlatRow(modern, graphics, MARGIN, top, MARGIN + RAIL_W, bottom,
                    selected, hovered);
            PdaGlyphs.Icon icon = switch (tabs[index]) {
                case RAID -> PdaGlyphs.Icon.MAP;
                case TASKS -> PdaGlyphs.Icon.JOURNAL;
                case CONTACTS -> PdaGlyphs.Icon.CONTACT;
                case HISTORY -> PdaGlyphs.Icon.HISTORY;
            };
            PdaGlyphs.draw(modern, icon, MARGIN + 10, top + 13, 18,
                    selected ? COLOR_ACCENT : COLOR_MUTED);
            String label = Component.translatable(tabs[index].labelKey)
                    .getString().toUpperCase(Locale.ROOT);
            drawTextTruncated(graphics, label, MARGIN + 36, MARGIN + RAIL_W - 10, top + 18,
                    selected ? COLOR_ACCENT : COLOR_MUTED, 8);
            // Amber dot marks unread journal entries on the History tab.
            if (tabs[index] == Tab.HISTORY && TaskNotificationClient.unreadCount() > 0) {
                modern.setColor(COLOR_ACCENT);
                modern.fillCircle(MARGIN + RAIL_W - 9, top + RAIL_ITEM_HEIGHT / 2.0F, 1.5F);
            }
        }
    }

    private void drawFooter(GuiGraphics graphics, ExtendedGuiGraphics modern) {
        int x = drawKeyHint(graphics, modern, "1–4", "sections", HEADER_LEFT);
        x = drawKeyHint(graphics, modern, "← →", "navigate", x);
        switch (activeTab) {
            case CONTACTS -> {
                x = drawKeyHint(graphics, modern, "↑ ↓", "contact", x);
                int offers = PdaClient.offersFor(ProjectYPdaPrototypeData.CONTACTS
                        .get(clampContact(selectedContact)).traderIndex()).size();
                if (contactOffersMaxScroll(offers) > 0) {
                    x = drawKeyHint(graphics, modern, "wheel", "scroll", x);
                }
            }
            case TASKS -> {
                List<TaskRow> rows = taskRows();
                if (!rows.isEmpty()) {
                    x = drawKeyHint(graphics, modern, "↑ ↓", "select", x);
                    if (!rows.get(clampTask(selectedTask, rows.size())).active()) {
                        x = drawKeyHint(graphics, modern, "Enter", "accept", x);
                    }
                    x = drawKeyHint(graphics, modern, "wheel", "scroll", x);
                }
            }
            case RAID -> {
                if (ProjectYPdaPrototypeData.RAID_MAPS.size() > 1) {
                    x = drawKeyHint(graphics, modern, "↑ ↓", "select", x);
                }
                x = drawKeyHint(graphics, modern, "Enter", "deploy", x);
            }
            case HISTORY -> {
                if (historyMaxScroll() > 0) {
                    x = drawKeyHint(graphics, modern, "↑ ↓", "scroll", x);
                }
            }
        }
        drawKeyHint(graphics, modern, "Esc / P", "close", x);
    }

    private int drawKeyHint(GuiGraphics graphics, ExtendedGuiGraphics modern,
                           String key, String action, int x) {
        String label = Component.translatable("pda.examplemod.control." + action).getString();
        if ("wheel".equals(key)) {
            key = Component.translatable("pda.examplemod.control.wheel").getString();
        }
        int keyWidth = textWidth(key, 8) + 12;
        modern.setColor(COLOR_TAB);
        modern.fillRoundRect(x, FOOTER_Y - 4, x + keyWidth, FOOTER_Y + 16, 3);
        modern.setColor(COLOR_ACCENT_SOFT);
        modern.setStrokeWidth(0.8F);
        modern.strokeRoundRect(x, FOOTER_Y - 4, x + keyWidth, FOOTER_Y + 16, 3);
        modern.setStrokeWidth(1);
        drawText(graphics, key, x + 6, FOOTER_Y + 2, COLOR_ACCENT, 8);
        drawText(graphics, label, x + keyWidth + 10, FOOTER_Y + 3, COLOR_MUTED, 8);
        return x + keyWidth + 10 + textWidth(label, 8) + 24;
    }

    // ---- contacts ----

    private void drawContacts(GuiGraphics graphics, ExtendedGuiGraphics modern,
                              double mouseX, double mouseY) {
        drawText(graphics, Component.translatable("pda.examplemod.contacts.title"),
                CONTENT_LEFT, CONTENT_TOP + 4, COLOR_TEXT, 12);
        drawText(graphics, Component.translatable("pda.examplemod.contacts.count",
                        ProjectYPdaPrototypeData.CONTACTS.size()),
                CONTENT_LEFT, CONTENT_TOP + 24, COLOR_MUTED, 8);

        for (int index = 0; index < ProjectYPdaPrototypeData.CONTACTS.size(); index++) {
            ProjectYPdaPrototypeData.Contact contact = ProjectYPdaPrototypeData.CONTACTS.get(index);
            int top = CONTACT_LIST_TOP + index * (CONTACT_ROW_HEIGHT + ROW_GAP);
            boolean selected = selectedContact == index;
            boolean hovered = inside(mouseX, mouseY, CONTENT_LEFT, top,
                    CONTACT_SPLIT_X - 12, top + CONTACT_ROW_HEIGHT);
            drawFlatRow(modern, graphics, CONTENT_LEFT, top,
                    CONTACT_SPLIT_X - 12, top + CONTACT_ROW_HEIGHT,
                    selected, hovered);
            drawContactGlyph(modern, contact.traderIndex(), CONTENT_LEFT + 14, top + 18,
                    selected ? COLOR_ACCENT : COLOR_MUTED);
            drawText(graphics, contact.name(), CONTENT_LEFT + 48, top + 12, COLOR_TEXT, 11);
            drawText(graphics, contact.role(), CONTENT_LEFT + 48, top + 32, COLOR_MUTED, 8);
        }

        ProjectYPdaPrototypeData.Contact contact =
                ProjectYPdaPrototypeData.CONTACTS.get(clampContact(selectedContact));
        int reputation = PdaClient.reputationFor(contact.traderIndex());
        int left = CONTACT_SPLIT_X + 16;
        int right = CONTENT_RIGHT;

        drawText(graphics, contact.name(), left + 12, CONTENT_TOP + 10, COLOR_TEXT, 16);
        drawText(graphics, contact.role(), left + 12, CONTENT_TOP + 38, COLOR_MUTED, 8);

        drawSurface(modern, left, CONTENT_TOP + 72, right, CONTENT_TOP + 156, true);
        drawText(graphics, Component.translatable("pda.examplemod.contact.reputation"),
                left + 12, CONTENT_TOP + 86, COLOR_TEXT, 9);
        drawTextRight(graphics, Component.translatable("pda.examplemod.contact.reputation.value", reputation),
                right - 12, CONTENT_TOP + 86, COLOR_ACCENT, 10);
        drawMeter(graphics, left + 12, CONTENT_TOP + 110, right - 12, CONTENT_TOP + 120,
                reputationProgress(reputation), COLOR_ACCENT);
        drawText(graphics, Component.translatable("pda.examplemod.contact.reputation.min"),
                left + 12, CONTENT_TOP + 132, COLOR_MUTED, 8);
        drawTextRight(graphics, Component.translatable("pda.examplemod.contact.reputation.max"),
                right - 12, CONTENT_TOP + 132, COLOR_MUTED, 8);

        List<com.example.examplemod.network.SyncPdaReputationPacket.OfferSnapshot> contactOffers =
                PdaClient.offersFor(contact.traderIndex());
        drawSurface(modern, left, CONTENT_TOP + 168, right, CONTENT_BOTTOM, true);
        drawText(graphics, Component.translatable("pda.examplemod.contacts.offers", contactOffers.size()),
                left + 12, CONTENT_TOP + 184, COLOR_TEXT, 9);
        drawTextRight(graphics, rotationCountdown(),
                right - 12, CONTENT_TOP + 184, COLOR_MUTED, 7);
        if (contactOffers.isEmpty()) {
            PdaGlyphs.draw(modern, PdaGlyphs.Icon.JOURNAL, (left + right) / 2.0F - 16,
                    CONTACT_OFFERS_TOP + 30, 32, COLOR_DIM);
            drawCenteredWrappedText(graphics,
                    Component.translatable("pda.examplemod.contacts.no_offers"),
                    left + 20, right - 20, CONTACT_OFFERS_TOP + 82, COLOR_MUTED, 8, 12);
        } else {
            contactOffersScroll = clampContactOffersScroll(contactOffersScroll);
            enableDesignScissor(graphics, left + 10, CONTACT_OFFERS_TOP,
                    right - 10, CONTACT_OFFERS_BOTTOM);
            try {
                for (int index = 0; index < contactOffers.size(); index++) {
                    var offer = contactOffers.get(index);
                    int offerY = CONTACT_OFFERS_TOP + index * (OFFER_ROW_HEIGHT + ROW_GAP)
                            - contactOffersScroll;
                    if (offerY + OFFER_ROW_HEIGHT <= CONTACT_OFFERS_TOP
                            || offerY >= CONTACT_OFFERS_BOTTOM) {
                        continue;
                    }
                    drawFlatRow(modern, graphics, left + 12, offerY, right - 16,
                            offerY + OFFER_ROW_HEIGHT, false, false);
                    ProjectYPdaCatalog.Type offerType = ProjectYPdaCatalog.typeOf(offer.type());
                    Component title = Component.translatable(offerType == null
                            ? "pda.examplemod.task.unknown.title" : ProjectYPdaCatalog.titleKey(offerType));
                    drawTextTruncated(graphics, title.getString(), left + 24,
                            right - 108, offerY + 9, COLOR_TEXT, 8);
                    drawTextRight(graphics, Component.translatable("pda.examplemod.task.tier_label",
                            offer.tier()), right - 28, offerY + 9, COLOR_MUTED, 7);
                    var reward = Component.translatable("pda.examplemod.task.reward_scaled",
                            offer.repReward(), formatMoney(PdaClient.predictedMoney(offer)));
                    if (!offer.items().isEmpty()) {
                        reward.append(" · ").append(Component.translatable("pda.examplemod.task.reward_items",
                                offer.items().size()));
                    }
                    drawTextTruncated(graphics, reward.getString(),
                            left + 24, right - 28, offerY + 27, COLOR_ACCENT, 7);
                }
            } finally {
                graphics.disableScissor();
            }
            drawScrollbar(modern, right - 6, CONTACT_OFFERS_TOP, CONTACT_OFFERS_BOTTOM,
                    contactOffersScroll, contactOffersMaxScroll(contactOffers.size()));
        }
    }

    private int contactOffersMaxScroll(int size) {
        return Math.max(0, size * (OFFER_ROW_HEIGHT + ROW_GAP) - ROW_GAP
                - (CONTACT_OFFERS_BOTTOM - CONTACT_OFFERS_TOP));
    }

    private int clampContactOffersScroll(int value) {
        int size = PdaClient.offersFor(ProjectYPdaPrototypeData.CONTACTS
                .get(clampContact(selectedContact)).traderIndex()).size();
        return Math.max(0, Math.min(value, contactOffersMaxScroll(size)));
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
        selectedTask = clampTask(selectedTask, rows.size());
        updateExpandedTaskHeight(rows);
        taskScroll = clampTaskScroll(taskScroll, rows.size());
        drawText(graphics, Component.translatable("pda.examplemod.tasks.title"),
                CONTENT_LEFT, CONTENT_TOP + 4, COLOR_TEXT, 12);
        drawText(graphics, Component.translatable("pda.examplemod.tasks.count", rows.size()),
                CONTENT_LEFT, CONTENT_TOP + 40, COLOR_MUTED, 8);
        drawText(graphics, Component.translatable("pda.examplemod.tasks.balance",
                        formatMoney(PdaClient.roubles())),
                CONTENT_LEFT + 110, CONTENT_TOP + 40, COLOR_ACCENT, 8);
        drawTextRight(graphics, rotationCountdown(),
                REFRESH_LEFT - 14, CONTENT_TOP + 40, COLOR_MUTED, 7);
        Component refreshHint = Component.translatable(!PdaClient.refreshAllowed()
                ? "pda.examplemod.tasks.refresh.base_only"
                : PdaClient.roubles() < PdaClient.refreshPrice()
                ? "pda.examplemod.tasks.refresh.insufficient"
                : "pda.examplemod.tasks.refresh.reset_hint");
        drawActionButton(modern, graphics, REFRESH_LEFT, REFRESH_TOP,
                CONTENT_RIGHT, REFRESH_BOTTOM,
                inside(mouseX, mouseY, REFRESH_LEFT, REFRESH_TOP,
                        CONTENT_RIGHT, REFRESH_BOTTOM),
                PdaClient.canRefreshOffers(), true,
                Component.translatable("pda.examplemod.tasks.refresh",
                        formatMoney(PdaClient.refreshPrice())),
                null, COLOR_ACCENT, ActionGlyph.PAY);
        drawCenteredWrappedText(graphics, refreshHint, REFRESH_LEFT + 4, CONTENT_RIGHT - 4,
                REFRESH_BOTTOM + 7, COLOR_MUTED, 7, 10);

        if (rows.isEmpty()) {
            drawSurface(modern, CONTENT_LEFT - 2, CONTENT_TOP + LIST_HEADER_HEIGHT,
                    CONTENT_RIGHT + 2, CONTENT_BOTTOM, false);
            int center = (CONTENT_LEFT + CONTENT_RIGHT) / 2;
            int emptyTop = CONTENT_TOP + LIST_HEADER_HEIGHT + 86;
            PdaGlyphs.draw(modern, PdaGlyphs.Icon.JOURNAL, center - 26, emptyTop, 52, COLOR_DIM);
            drawTextCentered(graphics, Component.translatable("pda.examplemod.tasks.empty.title"),
                    CONTENT_LEFT + 16, CONTENT_RIGHT - 16, emptyTop + 70, COLOR_TEXT, 12);
            drawTextCentered(graphics, Component.translatable("pda.examplemod.tasks.empty.hint"),
                    CONTENT_LEFT + 16, CONTENT_RIGHT - 16, emptyTop + 96, COLOR_MUTED, 9);
            return;
        }

        int btnLeft = TASK_SEC3_RIGHT + 20;
        int btnRight = CONTENT_RIGHT - 12;
        int listTop = CONTENT_TOP + LIST_HEADER_HEIGHT;

        // Clip the whole walk of cards to the list viewport using a scissor box
        // in real window units, so partial cards are cut instead of overlapping
        // the header or the footer while scrolling.
        enableDesignScissor(graphics, CONTENT_LEFT, listTop, CONTENT_RIGHT, CONTENT_BOTTOM);
        try {
            for (int index = 0; index < rows.size(); index++) {
                int top = taskCardTop(index, rows.size());
                int height = taskCardHeight(index);
                int bottom = top + height;
                if (top >= CONTENT_BOTTOM || bottom <= listTop) {
                    continue;
                }
                drawTaskCard(graphics, modern, rows.get(index), index, top, bottom,
                        height, mouseX, mouseY, btnLeft, btnRight);
            }
        } finally {
            graphics.disableScissor();
        }
        drawScrollbar(modern, CONTENT_RIGHT - 3, listTop, CONTENT_BOTTOM,
                taskScroll, clampTaskScroll(Integer.MAX_VALUE, rows.size()));
    }

    private void drawTaskCard(GuiGraphics graphics, ExtendedGuiGraphics modern, TaskRow task,
                              int index, int top, int bottom, int height,
                              double mouseX, double mouseY, int btnLeft, int btnRight) {
        boolean selected = selectedTask == index;
        boolean hovered = inside(mouseX, mouseY, CONTENT_LEFT, Math.max(top, CONTENT_TOP + LIST_HEADER_HEIGHT),
                CONTENT_RIGHT, Math.min(bottom, CONTENT_BOTTOM));
        drawFlatRow(modern, graphics, CONTENT_LEFT, top, CONTENT_RIGHT, bottom, selected, hovered);


        // Contact, objective, rewards and actions keep their own column bounds.
        boolean active = task.active();
        drawContactGlyph(modern, task.traderIndex(), CONTENT_LEFT + 16, top + 10, selected ? COLOR_ACCENT : COLOR_DIM);
        drawTextTruncated(graphics, traderName(task.traderIndex()).getString(),
                CONTENT_LEFT + 14, TASK_SEC1_RIGHT - 8, top + 38,
                selected ? COLOR_TEXT : COLOR_MUTED, 9);
        int rep = PdaClient.reputationFor(task.traderIndex());
        drawText(graphics, Component.translatable("pda.examplemod.contact.reputation.value", rep),
                CONTENT_LEFT + 14, top + 54, COLOR_DIM, 6);
        drawMeter(graphics, CONTENT_LEFT + 14, top + 72, TASK_SEC1_RIGHT - 14, top + 76,
                Math.max(0.0F, reputationProgress(rep)), COLOR_ACCENT);

        // ---- section 2: task info ----
        int columnX = TASK_SEC1_RIGHT + 12;
        drawFittedText(graphics, task.title(), columnX, top + 8,
                selected ? COLOR_TEXT : COLOR_MUTED, 10);
        drawTextTruncated(graphics, taskType(task).getString(), columnX,
                TASK_SEC2_RIGHT - 10, top + 28, COLOR_DIM, 7);
        if (!active) {
            drawText(graphics, Component.translatable("pda.examplemod.task.level_label", task.tier()),
                    columnX, top + 46, COLOR_ACCENT, 7);
        } else {
            drawText(graphics, taskStatus(task), columnX, top + 46, COLOR_ACCENT, 7);
        }
        if (active && task.snap() != null) {
            int progress = PdaClient.taskProgress(task.id());
            int required = Math.max(1, PdaClient.taskRequired(task.id()));
            drawMeter(graphics, columnX, top + 72, TASK_SEC2_RIGHT - 10, top + 74,
                    taskProgress(task), COLOR_ACCENT);
            drawText(graphics, Component.literal(progress + " / " + required),
                    TASK_SEC2_RIGHT - 64, top + 46, COLOR_ACCENT, 7);
        }

        // ---- section 3: reward ----
        int rewardX = TASK_SEC2_RIGHT + 12;
        drawText(graphics, Component.translatable("pda.examplemod.task.money",
                        formatMoney(predictedMoney(task))),
                rewardX, top + 8, COLOR_ACCENT, 8);
        drawText(graphics, Component.translatable("pda.examplemod.task.reputation_reward", task.repReward()), rewardX, top + 26,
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
                null, COLOR_ACCENT, ActionGlyph.INFO);

        int actionBottom = top + TASK_CARD_HEIGHT - 8;
        boolean acceptHovered = inside(mouseX, mouseY, btnLeft, actionBottom - TASK_BTN_HEIGHT,
                btnRight, actionBottom);
        drawActionButton(modern, graphics, btnLeft, actionBottom - TASK_BTN_HEIGHT, btnRight,
                actionBottom, acceptHovered, !active, !active,
                active ? Component.translatable("pda.examplemod.task.active_action")
                        : Component.translatable("pda.examplemod.task.accept"),
                null, COLOR_ACCENT, ActionGlyph.CONFIRM);

        // ---- expanded region: field briefing, then the live objective ----
        if (taskExpanded(index)) {
            int y0 = top + TASK_CARD_HEIGHT + 8;
            drawText(graphics, Component.translatable("pda.examplemod.task.briefing_label"),
                    CONTENT_LEFT + 14, y0, COLOR_MUTED, 7);
            int textRight = CONTENT_RIGHT - 14;
            int y = drawWrappedText(graphics, task.description(), CONTENT_LEFT + 14,
                    y0 + 14, textRight, COLOR_MUTED, 8, 12);
            if (active && task.snap() != null) {
                y += 8;
                y = drawWrappedText(graphics, Component.translatable("pda.examplemod.task.target",
                                PdaClient.taskTarget(task.id())), CONTENT_LEFT + 14, y,
                        textRight, COLOR_MUTED, 8, 12);
                drawText(graphics, progressText(task), CONTENT_LEFT + 14, y + 4, COLOR_ACCENT, 8);
                drawMeter(graphics, CONTENT_LEFT + 14, y + 20, textRight, y + 24,
                        taskProgress(task), COLOR_ACCENT);
            }
        }
    }

    // ---- raid ----

    private void drawRaid(GuiGraphics graphics, ExtendedGuiGraphics modern,
                          double mouseX, double mouseY) {
        drawText(graphics, Component.translatable("pda.examplemod.raid.title"),
                CONTENT_LEFT, CONTENT_TOP + 4, COLOR_TEXT, 12);

        selectedRaid = Math.max(0, Math.min(selectedRaid, ProjectYPdaPrototypeData.RAID_MAPS.size() - 1));
        ProjectYPdaPrototypeData.RaidMap map = ProjectYPdaPrototypeData.RAID_MAPS.get(selectedRaid);
        for (int index = 0; index < ProjectYPdaPrototypeData.RAID_MAPS.size(); index++) {
            ProjectYPdaPrototypeData.RaidMap candidate = ProjectYPdaPrototypeData.RAID_MAPS.get(index);
            int top = raidRowTop(index);
            boolean selected = selectedRaid == index;
            boolean hovered = inside(mouseX, mouseY, CONTENT_LEFT, top, RAID_SPLIT_X - 16,
                    top + RAID_ROW_HEIGHT);
            drawFlatRow(modern, graphics, CONTENT_LEFT, top, RAID_SPLIT_X - 16,
                    top + RAID_ROW_HEIGHT, selected, hovered);
            PdaGlyphs.draw(modern, PdaGlyphs.Icon.MAP, CONTENT_LEFT + 14, top + 15, 22,
                    selected ? COLOR_ACCENT : COLOR_DIM);
            drawText(graphics, candidate.name(), CONTENT_LEFT + 60, top + 12, COLOR_TEXT, 11);
            drawText(graphics, candidate.subtitle(), CONTENT_LEFT + 60, top + 32, COLOR_MUTED, 8);
        }

        int previewTop = raidRowTop(ProjectYPdaPrototypeData.RAID_MAPS.size()) + 4;
        int previewRight = RAID_SPLIT_X - 16;
        int previewBottom = CONTENT_BOTTOM;
        drawRaidPreview(graphics, map, CONTENT_LEFT, previewTop, previewRight, previewBottom);

        int left = RAID_SPLIT_X + 16;
        int right = CONTENT_RIGHT;
        drawText(graphics, Component.translatable("pda.examplemod.raid.territory_label"),
                left, CONTENT_TOP + 4, COLOR_TEXT, 9);
        drawWrappedText(graphics, map.territory(), left, CONTENT_TOP + 34,
                right, COLOR_MUTED, 8, 12);
        boolean deployHovered = inside(mouseX, mouseY, left, ACTION_TOP, right, ACTION_BOTTOM);
        drawActionButton(modern, graphics, left, ACTION_TOP, right, ACTION_BOTTOM,
                deployHovered, true, true, Component.translatable("pda.examplemod.raid.deploy"),
                null, COLOR_ACCENT, ActionGlyph.PLAY);
    }

    /** Crop the photograph to fill the viewport without stretching its proportions. */
    private void drawRaidPreview(GuiGraphics graphics, ProjectYPdaPrototypeData.RaidMap map,
                                 int left, int top, int right, int bottom) {
        int imageWidth = Math.max(right - left, Math.round((bottom - top) * 16.0F / 9.0F));
        int imageHeight = Math.round(imageWidth * 9.0F / 16.0F);
        int imageLeft = left + (right - left - imageWidth) / 2;
        int imageTop = top + (bottom - top - imageHeight) / 2;
        enableDesignScissor(graphics, left, top, right, bottom);
        graphics.blit(map.preview(), imageLeft, imageTop, imageWidth, imageHeight,
                0, 0, 16, 9, 16, 9);
        graphics.fill(left, top, right, bottom, 0x14101518);
        graphics.disableScissor();
        strokeRect(graphics, left, top, right, bottom, COLOR_SURFACE_BORDER);
    }

    private int raidRowTop(int index) {
        return CONTENT_TOP + 36 + index * (RAID_ROW_HEIGHT + ROW_GAP);
    }

    private int raidAt(double mouseX, double mouseY) {
        for (int index = 0; index < ProjectYPdaPrototypeData.RAID_MAPS.size(); index++) {
            int top = raidRowTop(index);
            if (inside(mouseX, mouseY, CONTENT_LEFT, top, RAID_SPLIT_X - 16, top + RAID_ROW_HEIGHT)) {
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
                CONTENT_LEFT, CONTENT_TOP + 4, COLOR_TEXT, 12);
        drawText(graphics, Component.translatable("pda.examplemod.history.count", history.size()),
                CONTENT_LEFT, CONTENT_TOP + 26, COLOR_MUTED, 8);
        drawTextRight(graphics, Component.translatable("pda.examplemod.history.hint"),
                CONTENT_RIGHT, CONTENT_TOP + 26, COLOR_MUTED, 8);

        if (history.isEmpty()) {
            PdaGlyphs.draw(modern, PdaGlyphs.Icon.HISTORY, (CONTENT_LEFT + CONTENT_RIGHT) / 2.0F - 24,
                    CONTENT_TOP + 138, 48, COLOR_DIM);
            drawTextCentered(graphics, Component.translatable("pda.examplemod.history.empty"),
                    CONTENT_LEFT, CONTENT_RIGHT, CONTENT_TOP + 210, COLOR_MUTED, 12);
            return;
        }

        int stride = HISTORY_ROW_HEIGHT + ROW_GAP;
        historyScroll = clampHistoryScroll(historyScroll);
        int unread = TaskNotificationClient.unreadCount();
        enableDesignScissor(graphics, CONTENT_LEFT, HISTORY_LIST_TOP,
                HISTORY_LIST_RIGHT, HISTORY_LIST_BOTTOM);
        try {
            for (int row = 0; row < history.size(); row++) {
                int top = HISTORY_LIST_TOP + row * stride - historyScroll;
                int bottom = top + HISTORY_ROW_HEIGHT;
                if (bottom <= HISTORY_LIST_TOP || top >= HISTORY_LIST_BOTTOM) {
                    continue;
                }

                TaskNotificationClient.HistoryEntry entry = history.get(row);
                TaskNotificationClient.Notification notification = entry.notification();
                boolean isTask = notification.kind() == TaskNotificationClient.Kind.TASK;
                int kindColor = isTask || notification.kind() == TaskNotificationClient.Kind.CASH
                        || notification.kind() == TaskNotificationClient.Kind.ITEM
                        || notification.kind() == TaskNotificationClient.Kind.SALE
                        ? COLOR_ACCENT : COLOR_MUTED;
                boolean unreadEntry = row < unread;
                boolean hovered = notification.raidSummary() != null
                        && inside(mouseX, mouseY, CONTENT_LEFT, Math.max(top, HISTORY_LIST_TOP),
                        HISTORY_LIST_RIGHT, Math.min(bottom, HISTORY_LIST_BOTTOM));
                drawFlatRow(modern, graphics, CONTENT_LEFT, top, HISTORY_LIST_RIGHT, bottom,
                        false, hovered);
                NotificationPresentation.drawIcon(modern, notification.kind(),
                        CONTENT_LEFT + 16, top + 22, 22, kindColor);

                // Unread marker + wall-clock time of the entry.
                if (unreadEntry) {
                    modern.setColor(COLOR_ACCENT);
                    modern.fillCircle(CONTENT_LEFT + 8, top + 12, 2);
                }
                drawText(graphics, formatClock(entry.createdAtMillis()),
                        CONTENT_LEFT + 50, top + 18, COLOR_TEXT, 9);
                drawTextTruncated(graphics, notification.completedLabel().getString(),
                        CONTENT_LEFT + 50, CONTENT_LEFT + 184, top + 38, COLOR_MUTED, 7);

                // Same hierarchy as the HUD: event text first, reward on its own line.
                int textLeft = CONTENT_LEFT + 200;
                int textRight = HISTORY_LIST_RIGHT - 12;
                List<String> titleLines = wrappedLines(notification.title(), textRight - textLeft, 10, 2);
                for (int line = 0; line < titleLines.size(); line++) {
                    drawText(graphics, titleLines.get(line), textLeft, top + 14 + line * 14,
                            notification.kind() == TaskNotificationClient.Kind.CASH ? COLOR_ACCENT : COLOR_TEXT, 10);
                }
                if (notification.hasReward()) {
                    drawTextTruncated(graphics, NotificationPresentation.plainText(notification.rewardLabel()), textLeft,
                            textRight, top + 44, COLOR_ACCENT, 7);
                }
                if (notification.raidSummary() != null) {
                    drawTextRight(graphics, Component.translatable("raid.examplemod.summary.reopen"),
                            textRight, top + 55, hovered ? COLOR_ACCENT : COLOR_MUTED, 6);
                }
            }
        } finally {
            graphics.disableScissor();
        }
        drawScrollbar(modern, HISTORY_SCROLLBAR_X, HISTORY_LIST_TOP, HISTORY_LIST_BOTTOM,
                historyScroll, historyMaxScroll());

        boolean clearHovered = inside(mouseX, mouseY, CLEAR_LEFT, ACTION_TOP,
                CONTENT_RIGHT, ACTION_BOTTOM);
        drawActionButton(modern, graphics, CLEAR_LEFT, ACTION_TOP,
                CONTENT_RIGHT, ACTION_BOTTOM,
                clearHovered, true, false,
                Component.translatable("pda.examplemod.history.clear"),
                null,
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
        INFO,
        PAY
    }

    private void drawActionButton(ExtendedGuiGraphics modern, GuiGraphics graphics,
                                  int left, int top, int right, int bottom,
                                  boolean hovered, boolean enabled, boolean primary,
                                  Component label, Component hint, int accent, ActionGlyph glyph) {
        int border = !enabled ? COLOR_LINE : primary || hovered ? accent : COLOR_LINE;
        modern.setColor(!enabled ? COLOR_TAB : hovered ? COLOR_ROW_HOVER
                : primary ? COLOR_ROW_ACTIVE : COLOR_TAB);
        modern.fillRoundRect(left, top, right, bottom, 4);
        modern.setColor(border);
        modern.setStrokeWidth(0.8F);
        modern.strokeRoundRect(left, top, right, bottom, 4);
        modern.setStrokeWidth(1);
        PdaGlyphs.Icon icon = switch (glyph) {
            case PLAY -> PdaGlyphs.Icon.ARROW;
            case CONFIRM -> PdaGlyphs.Icon.CHECK;
            case TRASH -> PdaGlyphs.Icon.TRASH;
            case INFO -> PdaGlyphs.Icon.INFO;
            case PAY -> PdaGlyphs.Icon.COIN;
        };
        PdaGlyphs.draw(modern, icon, left + 10, top + (bottom - top - 13) / 2.0F,
                13, enabled ? primary ? accent : COLOR_MUTED : COLOR_DIM);
        int textY = top + (bottom - top - (hint == null ? 8 : 20)) / 2;
        drawTextCentered(graphics, label, left + 30, right - 6, textY,
                !enabled ? COLOR_DIM : primary ? accent : COLOR_TEXT, primary ? 9 : 8);
        if (hint != null) {
            drawTextCentered(graphics, hint, left + 30, right - 6, textY + 12, COLOR_DIM, 6);
        }
    }

    private void drawContactGlyph(ExtendedGuiGraphics modern, int traderIndex,
                                  int left, int top, int color) {
        PdaGlyphs.Icon icon = PdaGlyphs.Icon.CONTACT;
        if (traderIndex >= 0 && traderIndex < ProjectYPdaPrototypeData.CONTACTS.size()) {
            icon = switch (ProjectYPdaPrototypeData.CONTACTS.get(traderIndex).icon()) {
                case COIN -> PdaGlyphs.Icon.COIN;
                case CRATE -> PdaGlyphs.Icon.CRATE;
                case BARS -> PdaGlyphs.Icon.TOOL;
                case COMPASS -> PdaGlyphs.Icon.COMPASS;
                case BIRD -> PdaGlyphs.Icon.SCOUT;
            };
        }
        PdaGlyphs.draw(modern, icon, left, top, 16, color);
    }

    /** Cards share a closed outline and amber selected/hovered state. */
    private void drawFlatRow(ExtendedGuiGraphics modern, GuiGraphics graphics,
                             int left, int top, int right, int bottom,
                             boolean selected, boolean hovered) {
        modern.setColor(selected ? COLOR_ROW_ACTIVE : hovered ? COLOR_ROW_HOVER : COLOR_TAB);
        modern.fillRoundRect(left, top, right, bottom, 4);
        modern.setColor(selected || hovered ? COLOR_ACCENT : COLOR_LINE);
        modern.setStrokeWidth(0.8F);
        modern.strokeRoundRect(left, top, right, bottom, 4);
        modern.setStrokeWidth(1);
    }

    private void drawMeter(GuiGraphics graphics, int left, int top, int right, int bottom,
                           float progress, int color) {
        ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
        float radius = Math.min(3, (bottom - top) / 2.0F);
        modern.setColor(0xFF2C3536);
        modern.fillRoundRect(left, top, right, bottom, radius);
        int filledRight = left + Math.round((right - left)
                * Math.max(0.0F, Math.min(1.0F, progress)));
        if (filledRight > left) {
            modern.setColor(color);
            modern.fillRoundRect(left, top, filledRight, bottom, Math.min(radius, (filledRight - left) / 2.0F));
        }
    }

    private void drawScrollbar(ExtendedGuiGraphics modern, int x, int top, int bottom,
                               int scroll, int maxScroll) {
        if (maxScroll <= 0) {
            return;
        }
        int viewport = bottom - top;
        int thumb = Math.max(20, Math.round(viewport * viewport / (float) (viewport + maxScroll)));
        int thumbTop = top + Math.round((viewport - thumb) * scroll / (float) maxScroll);
        modern.setColor(COLOR_TAB);
        modern.fillRoundRect(x - 1, top, x + 1, bottom, 1);
        modern.setColor(COLOR_ACCENT);
        modern.fillRoundRect(x - 1, thumbTop, x + 1, thumbTop + thumb, 1);
    }

    private void enableDesignScissor(GuiGraphics graphics, int left, int top, int right, int bottom) {
        graphics.enableScissor(Math.max(0, Math.round(originX + left * layoutScale)),
                Math.max(0, Math.round(originY + top * layoutScale)),
                Math.min(width, Math.round(originX + right * layoutScale)),
                Math.min(height, Math.round(originY + bottom * layoutScale)));
    }

    private void strokeRect(GuiGraphics graphics, int left, int top, int right,
                            int bottom, int color) {
        graphics.fill(left, top, right, top + 1, color);
        graphics.fill(left, bottom - 1, right, bottom, color);
        graphics.fill(left, top, left + 1, bottom, color);
        graphics.fill(right - 1, top, right, bottom, color);
    }

    private int railTop(int index) {
        return RAIL_TOP + index * (RAIL_ITEM_HEIGHT + RAIL_ITEM_GAP);
    }

    private Tab tabAt(double x, double y) {
        for (int index = 0; index < Tab.values().length; index++) {
            if (inside(x, y, MARGIN, railTop(index), MARGIN + RAIL_W, railTop(index) + RAIL_ITEM_HEIGHT)) {
                return Tab.values()[index];
            }
        }
        return null;
    }

    /** Draws space-wrapped text and returns the y below the last rendered line. */
    private int drawWrappedText(GuiGraphics graphics, Component text, int x, int y,
                                int right, int color, int size, int lineHeight) {
        int lineY = y;
        for (String line : wrappedLines(text, right - x, size, Integer.MAX_VALUE)) {
            drawText(graphics, line, x, lineY, color, size);
            lineY += lineHeight;
        }
        return lineY;
    }

    private List<String> wrappedLines(Component text, int availableWidth, int size, int maxLines) {
        return NotificationPresentation.lines(font, text,
                Math.max(1, (int) Math.floor(availableWidth * 9.0F / size)), maxLines);
    }

    private void drawCenteredWrappedText(GuiGraphics graphics, Component text, int left, int right,
                                         int y, int color, int size, int lineHeight) {
        for (String line : wrappedLines(text, right - left, size, 2)) {
            drawTextCentered(graphics, Component.literal(line), left, right, y, color, size);
            y += lineHeight;
        }
    }

    private void drawFittedText(GuiGraphics graphics, Component text, int x, int y, int color, int size) {
        int right = activeTab == Tab.TASKS ? TASK_SEC2_RIGHT - 10 : CONTENT_RIGHT - 12;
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

    private float reputationProgress(int reputation) {
        return (reputation - ProjectYPdaCatalog.MIN_REPUTATION)
                / (float) (ProjectYPdaCatalog.MAX_REPUTATION - ProjectYPdaCatalog.MIN_REPUTATION);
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
        return TASK_CARD_HEIGHT + (taskExpanded(index) ? expandedTaskExtraHeight : 0);
    }

    /** Measure the expanded description once for the current snapshot, not per list row. */
    private void updateExpandedTaskHeight(List<TaskRow> rows) {
        expandedTaskExtraHeight = 0;
        if (expandedTask < 0 || expandedTask >= rows.size()) {
            expandedTask = -1;
            return;
        }
        TaskRow task = rows.get(expandedTask);
        int textWidth = CONTENT_RIGHT - CONTENT_LEFT - 28;
        int extra = 8 + 14 + wrappedLines(task.description(), textWidth, 8, Integer.MAX_VALUE).size() * 12;
        if (task.active() && task.snap() != null) {
            Component target = Component.translatable("pda.examplemod.task.target", PdaClient.taskTarget(task.id()));
            extra += 8 + wrappedLines(target, textWidth, 8, Integer.MAX_VALUE).size() * 12 + 24;
        }
        expandedTaskExtraHeight = extra + 12;
    }

    private boolean taskExpanded(int index) {
        return expandedTask == index;
    }

    private int taskCardTop(int index, int size) {
        int top = CONTENT_TOP + LIST_HEADER_HEIGHT;
        for (int i = 0; i < index; i++) {
            top += taskCardHeight(i) + ROW_GAP;
        }
        return top - taskScroll;
    }

    private int taskCardAt(double mouseX, double mouseY, int size) {
        for (int index = 0; index < size; index++) {
            int top = taskCardTop(index, size);
            if (inside(mouseX, mouseY, CONTENT_LEFT, top, CONTENT_RIGHT,
                    top + taskCardHeight(index))
                    && mouseY >= CONTENT_TOP + LIST_HEADER_HEIGHT && mouseY < CONTENT_BOTTOM) {
                return index;
            }
        }
        return -1;
    }

    private int clampTaskScroll(int value, int size) {
        int viewport = CONTENT_BOTTOM - (CONTENT_TOP + LIST_HEADER_HEIGHT);
        int content = -ROW_GAP;
        for (int index = 0; index < size; index++) {
            content += taskCardHeight(index) + ROW_GAP;
        }
        return Math.max(0, Math.min(value, Math.max(0, content - viewport)));
    }

    private int contactAt(double mouseX, double mouseY) {
        for (int index = 0; index < ProjectYPdaPrototypeData.CONTACTS.size(); index++) {
            int top = CONTACT_LIST_TOP + index * (CONTACT_ROW_HEIGHT + ROW_GAP);
            if (inside(mouseX, mouseY, CONTENT_LEFT, top, CONTACT_SPLIT_X - 12,
                    top + CONTACT_ROW_HEIGHT)) {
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
