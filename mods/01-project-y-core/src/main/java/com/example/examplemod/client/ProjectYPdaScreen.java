package com.example.examplemod.client;

import com.example.examplemod.pda.FactionReputationData;
import com.example.examplemod.pda.ProjectYPdaCatalog;
import com.example.examplemod.pda.RatingProgression;
import com.example.examplemod.extraction.StartRaidPacket;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;
import org.joml.Vector3f;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Graphite-glass PDA. Modern UI draws panels, cards and vector symbols;
 * all gameplay data continues to come from the existing server snapshots.
 */
public final class ProjectYPdaScreen extends Screen {
    private static final int DESIGN_WIDTH = 960;
    private static final int DESIGN_HEIGHT = 540;

    private static final int SHELL_LEFT = PdaScreenLayout.DISPLAY_LEFT;
    private static final int SHELL_TOP = PdaScreenLayout.DISPLAY_TOP;
    private static final int SHELL_RIGHT = PdaScreenLayout.DISPLAY_RIGHT;
    private static final int SHELL_BOTTOM = PdaScreenLayout.DISPLAY_BOTTOM;

    private static final int MARGIN = 40;
    private static final int RAIL_W = 76;
    private static final int CONTENT_LEFT = 140;
    private static final int CONTENT_RIGHT = 918;
    private static final int RAIL_TOP = 48;
    private static final int RAIL_ITEM_HEIGHT = 62;
    private static final int RAIL_ITEM_GAP = 4;
    private static final int RAIL_BOTTOM = 502;
    private static final int HEADER_LEFT = CONTENT_LEFT;
    private static final int HEADER_TOP = 50;
    private static final int HEADER_BOTTOM = 74;
    private static final int RANK_BADGE_LEFT = CONTENT_LEFT;
    private static final int RANK_BADGE_TOP = 41;
    private static final int RANK_BADGE_SIZE = 28;
    private static final int RANK_TEXT_LEFT = CONTENT_LEFT + 42;
    private static final int RATING_LEFT = CONTENT_LEFT + 128;
    private static final int CONTENT_TOP = 96;
    private static final int CONTENT_BOTTOM = 454;
    private static final int FOOTER_Y = 486;
    private static final int ACTION_TOP = 412;
    private static final int ACTION_BOTTOM = 454;
    private static final int CLEAR_LEFT = CONTENT_RIGHT - 224;
    private static final int MAP_CONTROLS_TOP = PdaMapView.TOP + 12;
    private static final int MAP_CONTROLS_BOTTOM = MAP_CONTROLS_TOP + 24;
    private static final int MAP_CONTROLS_RIGHT = PdaMapView.RIGHT - 12;
    private static final int MAP_LOCATE_LEFT = MAP_CONTROLS_RIGHT - 194;
    private static final int MAP_LOCATE_RIGHT = MAP_CONTROLS_RIGHT - 66;
    private static final int MAP_MINUS_LEFT = MAP_CONTROLS_RIGHT - 58;
    private static final int MAP_MINUS_RIGHT = MAP_CONTROLS_RIGHT - 32;
    private static final int MAP_PLUS_LEFT = MAP_CONTROLS_RIGHT - 26;

    // Contacts: four channel cards left, channel reputation and offers right.
    private static final int CONTACT_SPLIT_X = 450;
    private static final int CONTACT_LIST_TOP = CONTENT_TOP + 44;
    private static final int CONTACT_ROW_HEIGHT = 68;
    private static final int CONTACT_REP_LABEL_Y = CONTENT_TOP + 56;
    private static final int CONTACT_REP_BAR_TOP = CONTENT_TOP + 74;
    private static final int CONTACT_OFFERS_SURFACE_TOP = CONTENT_TOP + 90;
    private static final int CONTACT_OFFERS_HEADER_Y = CONTACT_OFFERS_SURFACE_TOP + 16;
    private static final int CONTACT_OFFERS_TOP = CONTENT_TOP + 130;
    private static final int CONTACT_OFFERS_BOTTOM = CONTENT_BOTTOM - 12;
    private static final int OFFER_ROW_HEIGHT = 48;
    private static final int RAID_SPLIT_X = 676;
    private static final int RAID_ROW_HEIGHT = 52;

    // The journal keeps five compact rows beside a persistent task inspector.
    private static final int TASK_LIST_RIGHT = 504;
    private static final int TASK_DETAIL_LEFT = 530;
    private static final int TASK_LIST_TOP = 144;
    private static final int TASK_LIST_BOTTOM = 408;
    private static final int TASK_CARD_HEIGHT = 48;
    private static final int TASK_FILTER_TOP = 118;
    private static final int TASK_FILTER_BOTTOM = 136;
    private static final int TASK_BODY_TOP = 174;
    private static final int TASK_BODY_BOTTOM = 352;
    private static final int TASK_REWARD_TOP = 364;
    private static final int TASK_REWARD_BOTTOM = 414;
    private static final int TASK_ACTION_TOP = 428;
    private static final int REFRESH_LEFT = CONTENT_LEFT;
    private static final int REFRESH_TOP = 422;
    private static final int REFRESH_BOTTOM = 454;

    private static final int ROW_GAP = 6;

    // History tab layout: log viewport above the clear button.
    private static final int HISTORY_ROW_HEIGHT = 68;
    private static final int HISTORY_LIST_TOP = CONTENT_TOP + 44;
    private static final int HISTORY_LIST_BOTTOM = ACTION_TOP - 12;
    private static final int HISTORY_LIST_RIGHT = CONTENT_RIGHT - 8;
    private static final int HISTORY_SCROLLBAR_X = CONTENT_RIGHT - 3;

    // Notes tab layout: section list left, channel dossier with its own scroll right.
    private static final int NOTES_SPLIT_X = 330;
    private static final int NOTES_SECTION_TOP = CONTENT_TOP + 40;
    private static final int NOTES_SECTION_HEIGHT = 56;
    private static final int NOTES_CHIP_TOP = CONTENT_TOP + 40;
    private static final int NOTES_CHIP_HEIGHT = 30;
    private static final int NOTES_CHIP_GAP = 6;
    private static final int NOTES_CHIP_LEFT = NOTES_SPLIT_X + 28;
    private static final int NOTES_CHIP_RIGHT = CONTENT_RIGHT - 12;
    private static final int NOTES_NAME_Y = NOTES_CHIP_TOP + NOTES_CHIP_HEIGHT + 14;
    private static final int NOTES_ROLE_Y = NOTES_NAME_Y + 17;
    private static final int NOTES_BODY_TOP = NOTES_ROLE_Y + 20;
    private static final int NOTES_BODY_BOTTOM = CONTENT_BOTTOM - 10;
    private static final int NOTES_BODY_LEFT = NOTES_SPLIT_X + 18;
    private static final int NOTES_BODY_RIGHT = CONTENT_RIGHT - 16;
    private static final int NOTES_SCROLLBAR_X = CONTENT_RIGHT - 6;
    private static final int NOTES_LINE_HEIGHT = 12;
    private static final int NOTES_LABEL_LINE_HEIGHT = 12;
    private static final int NOTES_BLOCK_GAP = 14;

    // Current UI guideline tokens; leave the notification/HUD palette independent.
    private static final int COLOR_TEXT = GlassTheme.TEXT;
    private static final int COLOR_MUTED = GlassTheme.MUTED;
    private static final int COLOR_DIM = GlassTheme.DIM;
    private static final int COLOR_ACCENT = GlassTheme.ACCENT;
    private static final int COLOR_ACCENT_SOFT = GlassTheme.ACCENT_SOFT;
    private static final int COLOR_DANGER = GlassTheme.DANGER;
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
    /** The map owns the whole display and is independent of the main PDA sections. */
    private boolean mapMode;
    private int selectedContact;
    private int selectedTask;
    private int selectedRaid;
    private int historyScroll;
    private int taskScroll;
    private int taskDetailScroll;
    private int taskDetailMaxScroll;
    private String selectedTaskId = "";
    private TaskFilter taskFilter = TaskFilter.ALL;
    private PdaTaskMap taskMap;
    private PdaMapView mapView;
    private int contactOffersScroll;
    private int notesSection;
    private int notesFaction;
    private int notesScroll;
    private boolean playedOpenSound;
    private int boardSyncTicks;
    /** True while the stow animation carries the interface off-screen. */
    private boolean closing;
    private PdaDeviceRenderer deviceRenderer;
    private boolean renderingDevice;
    private final PdaCursor cursor = new PdaCursor();
    private final PdaCursorCapture cursorCapture = new PdaCursorCapture();

    public ProjectYPdaScreen() {
        super(Component.translatable("screen.examplemod.pda"));
        mapMode = PdaDeviceScene.opensMap();
    }

    @Override
    protected void init() {
        updateLayout();
        cursor.suspend();
        syncCursorCapture();
        PdaDeviceScene.screenOpened();
        if (taskMap == null) taskMap = new PdaTaskMap();
        if (mapView == null) mapView = new PdaMapView();
        if (mapMode) mapView.tick();
        PdaClient.requestBoardSync();
        if (!playedOpenSound) {
            playedOpenSound = true;
            ProjectYUiSounds.pdaOpen();
        }
    }

    @Override
    public void tick() {
        syncCursorCapture();
        if (mapMode && !closing) mapView.tick();
        if (++boardSyncTicks >= 20) {
            boardSyncTicks = 0;
            PdaClient.requestBoardSync();
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float frameDelta) {
        updateLayout();
        syncCursorCapture();
        if (closing && PdaDeviceScene.screenDetached()) {
            // The interface has left the viewport with the device.
            if (minecraft.screen == this) minecraft.setScreen(null);
            return;
        }
        if (PdaDeviceScene.useDevice()) {
            if (deviceRenderer == null) deviceRenderer = new PdaDeviceRenderer();
            deviceRenderer.prepare(width, height, PdaDeviceScene.sample(),
                    minecraft.player.getMainArm() == net.minecraft.world.entity.HumanoidArm.RIGHT);
            Vector3f mouse = designMouse();
            renderingDevice = true;
            try {
                deviceRenderer.draw(graphics, capture -> drawInterface(capture, mouse.x, mouse.y), minecraft.player);
            } finally { renderingDevice = false; }
        } else {
            Vector3f mouse = designMouse();
            drawInterface(graphics, mouse.x, mouse.y);
        }
    }

    private void drawInterface(GuiGraphics graphics, double designMouseX, double designMouseY) {
        graphics.pose().pushPose();
        try {
            // Translucent panels share the same design-to-window transform as hit testing.
            drawDisplayBackdrop(graphics);
            graphics.pose().pushPose();
            graphics.pose().translate(originX, originY, 0.0F);
            graphics.pose().scale(layoutScale, layoutScale, 1.0F);
            try {
                ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
                if (mapMode) {
                    drawMap(graphics, modern, designMouseX, designMouseY);
                } else {
                    drawPdaBody(modern);
                    drawHeader(graphics, modern);
                    drawNavRail(graphics, modern, designMouseX, designMouseY);
                    drawContentSurfaces(modern);
                    switch (activeTab) {
                        case CONTACTS -> drawContacts(graphics, modern, designMouseX, designMouseY);
                        case TASKS -> drawTasks(graphics, modern, designMouseX, designMouseY);
                        case RAID -> drawRaid(graphics, modern, designMouseX, designMouseY);
                        case HISTORY -> drawHistory(graphics, modern, designMouseX, designMouseY);
                        case NOTES -> drawNotes(graphics, modern, designMouseX, designMouseY);
                    }
                    drawFooter(graphics, modern);
                }
                drawCursor(graphics, modern, designMouseX, designMouseY);
            } finally {
                graphics.pose().popPose();
            }
        } finally {
            graphics.pose().popPose();
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (!cursorCapture.active() || !minecraft.isWindowActive()) return true;
        if (PdaClient.matchesMapMouse(button)) {
            toggleMap();
            return true;
        }
        if (PdaClient.matchesOpenMouse(button)) {
            onClose();
            return true;
        }
        if (closing || !PdaDeviceScene.ready() || button != GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            return true;
        }

        cursor.pressed(true);
        Vector3f mouse = designMouse();
        double x = mouse.x;
        double y = mouse.y;
        if (mapMode) {
            if (inside(x, y, MAP_LOCATE_LEFT, MAP_CONTROLS_TOP, MAP_LOCATE_RIGHT, MAP_CONTROLS_BOTTOM)) {
                mapView.followPlayer();
                ProjectYUiSounds.click();
            } else if (inside(x, y, MAP_MINUS_LEFT, MAP_CONTROLS_TOP, MAP_MINUS_RIGHT, MAP_CONTROLS_BOTTOM)) {
                mapView.zoom(-1, (PdaMapView.LEFT + PdaMapView.RIGHT) * .5, (PdaMapView.TOP + PdaMapView.BOTTOM) * .5);
            } else if (inside(x, y, MAP_PLUS_LEFT, MAP_CONTROLS_TOP, MAP_CONTROLS_RIGHT, MAP_CONTROLS_BOTTOM)) {
                mapView.zoom(1, (PdaMapView.LEFT + PdaMapView.RIGHT) * .5, (PdaMapView.TOP + PdaMapView.BOTTOM) * .5);
            } else if (inside(x, y, PdaMapView.LEFT, PdaMapView.TOP, PdaMapView.RIGHT, PdaMapView.BOTTOM)) {
                mapView.startDrag((float) x, (float) y);
            }
            return true;
        }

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
        } else if (activeTab == Tab.NOTES) {
            int section = notesSectionAt(x, y);
            if (section >= 0) {
                if (section != notesSection) {
                    notesSection = section;
                    notesFaction = 0;
                    notesScroll = 0;
                    ProjectYUiSounds.click();
                }
                return true;
            }
            int faction = notesFactionAt(x, y);
            if (faction >= 0 && faction != notesFaction) {
                notesFaction = faction;
                notesScroll = 0;
                ProjectYUiSounds.click();
            }
        } else if (activeTab == Tab.TASKS) {
            if (inside(x, y, REFRESH_LEFT, REFRESH_TOP, TASK_LIST_RIGHT, REFRESH_BOTTOM)) {
                if (PdaClient.canRefreshOffers()) {
                    PdaClient.requestRefreshOffers();
                    ProjectYUiSounds.click();
                }
                return true;
            }
            for (TaskFilter filter : TaskFilter.values()) {
                int left = taskFilterLeft(filter);
                if (inside(x, y, left, TASK_FILTER_TOP,
                        left + taskFilterWidth(filter), TASK_FILTER_BOTTOM)) {
                    if (taskFilter != filter) {
                        taskFilter = filter;
                        taskScroll = 0;
                        List<TaskRow> filtered = taskRows();
                        syncTaskSelection(filtered);
                        revealSelectedTask(filtered.size());
                        ProjectYUiSounds.click();
                    }
                    return true;
                }
            }
            List<TaskRow> rows = taskRows();
            syncTaskSelection(rows);
            int task = taskCardAt(x, y, rows.size());
            if (task >= 0) {
                if (selectTask(task, rows)) {
                    ProjectYUiSounds.click();
                }
            } else if (inside(x, y, TASK_DETAIL_LEFT + 14, TASK_ACTION_TOP,
                    CONTENT_RIGHT, CONTENT_BOTTOM)) {
                activateSelectedTask();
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
        if (closing) {
            return true;
        }
        if (PdaClient.matchesMapKey(keyCode, scanCode)) {
            if (!PdaClient.mapShortcutDown()) toggleMap();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE || PdaClient.matchesOpenKey(keyCode, scanCode)) {
            onClose();
            return true;
        }
        // A rebound movement key must not also select a PDA tab or action.
        if (PdaMovementInput.matchesMovementKey(minecraft.options, keyCode, scanCode)) return true;
        if (!PdaDeviceScene.ready()) return true;
        if (mapMode) return true;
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
                List<TaskRow> rows = taskRows();
                syncTaskSelection(rows);
                selectTask(Math.floorMod(selectedTask + direction, Math.max(1, rows.size())), rows);
                revealSelectedTask(rows.size());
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
            if (activeTab == Tab.NOTES) {
                notesFaction = Math.floorMod(notesFaction + direction,
                        Math.max(1, notesFactionCount()));
                notesScroll = 0;
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (!cursorCapture.active() || !minecraft.isWindowActive() || closing || !PdaDeviceScene.ready()) {
            return true;
        }
        Vector3f mouse = designMouse();
        if (mapMode) {
            if (inside(mouse.x, mouse.y, PdaMapView.LEFT, PdaMapView.TOP, PdaMapView.RIGHT, PdaMapView.BOTTOM)) {
                mapView.zoom(delta, mouse.x, mouse.y);
            }
            return true;
        }
        if (activeTab == Tab.CONTACTS && delta != 0.0D
                && inside(mouse.x, mouse.y, CONTACT_SPLIT_X + 16,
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
        if (activeTab == Tab.NOTES && delta != 0.0D
                && inside(mouse.x, mouse.y, NOTES_BODY_LEFT, NOTES_BODY_TOP,
                NOTES_BODY_RIGHT, NOTES_BODY_BOTTOM)) {
            notesScroll = clampNotesScroll(notesScroll - (int) Math.signum(delta) * 28);
            return true;
        }
        if (activeTab == Tab.TASKS && delta != 0.0D) {
            double x = mouse.x;
            double y = mouse.y;
            int step = (int) Math.signum(delta) * 28;
            if (inside(x, y, CONTENT_LEFT, TASK_LIST_TOP, TASK_LIST_RIGHT, TASK_LIST_BOTTOM)) {
                taskScroll = clampTaskScroll(taskScroll - step, taskRows().size());
                return true;
            }
            if (inside(x, y, TASK_DETAIL_LEFT, TASK_BODY_TOP, CONTENT_RIGHT, TASK_BODY_BOTTOM)) {
                taskDetailScroll = Math.max(0, Math.min(taskDetailScroll - step, taskDetailMaxScroll));
                return true;
            }
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    /** Single entry point for tab switches; marks the journal read on History. */
    private void setActiveTab(Tab tab) {
        if (mapView != null) mapView.stopDrag();
        if (activeTab != tab) {
            ProjectYUiSounds.pdaTab();
        }
        activeTab = tab;
        if (tab == Tab.HISTORY) {
            TaskNotificationClient.markHistoryRead();
        }
    }

    private void showMap() {
        if (closing || mapMode) return;
        mapMode = true;
        mapView.stopDrag();
        mapView.tick();
        ProjectYUiSounds.pdaTab();
    }

    private void toggleMap() {
        if (closing) return;
        if (mapMode) onClose();
        else showMap();
    }

    @Override
    public void onClose() {
        if (closing) {
            return;
        }
        // Return the ordinary camera immediately. The scene retains only the
        // presentation until the live display has left the viewport.
        closing = true;
        cursor.pressed(false);
        ProjectYUiSounds.pdaClose();
        PdaDeviceScene.beginStow(this);
        minecraft.setScreen(null);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void removed() {
        cursorCapture.close();
        cursor.suspend();
        if (!PdaDeviceScene.retains(this)) releasePresentation();
        super.removed();
    }

    void renderStowing(GuiGraphics graphics) {
        width = minecraft.getWindow().getGuiScaledWidth();
        height = minecraft.getWindow().getGuiScaledHeight();
        render(graphics, 0, 0, 0);
    }

    void releasePresentation() {
        if (deviceRenderer != null) {
            deviceRenderer.close();
            deviceRenderer = null;
        }
        if (taskMap != null) {
            taskMap.close();
            taskMap = null;
        }
        if (mapView != null) {
            mapView.close();
            mapView = null;
        }
    }

    // ---- chrome ----

    /** Quiet glass chrome leaves the actual content as the visual focus. */
    private void drawPdaBody(ExtendedGuiGraphics modern) {
        modern.setColor(0xD90B1012);
        modern.fillRoundRect(SHELL_LEFT, SHELL_TOP, SHELL_RIGHT, SHELL_BOTTOM, 8);
        modern.setColor(COLOR_SURFACE_BORDER);
        modern.strokeRoundRect(SHELL_LEFT, SHELL_TOP, SHELL_RIGHT, SHELL_BOTTOM, 8);
        drawSurface(modern, CONTENT_LEFT - 14, SHELL_TOP, SHELL_RIGHT, HEADER_BOTTOM, false);
        drawSurface(modern, MARGIN - 4, RAIL_TOP - 6, MARGIN + RAIL_W + 4,
                RAIL_BOTTOM + 4, false);
        drawSurface(modern, CONTENT_LEFT - 14, FOOTER_Y - 12, SHELL_RIGHT, SHELL_BOTTOM, false);
    }

    private void drawContentSurfaces(ExtendedGuiGraphics modern) {
        int left = CONTENT_LEFT - 14;
        int right = CONTENT_RIGHT + 10;
        int top = HEADER_BOTTOM + 8;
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
            case TASKS -> {
                drawSurface(modern, left, top, TASK_LIST_RIGHT + 10, TASK_LIST_BOTTOM + 8, false);
                drawSurface(modern, left, REFRESH_TOP - 2, TASK_LIST_RIGHT + 10, bottom, false);
                drawSurface(modern, TASK_DETAIL_LEFT, top, right, bottom, false);
            }
            case HISTORY -> drawSurface(modern, left, top, right, bottom, false);
            case NOTES -> {
                drawSurface(modern, left, top, NOTES_SPLIT_X - 4, bottom, false);
                drawSurface(modern, NOTES_SPLIT_X + 4, top, right, bottom, false);
            }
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
    private void drawHeader(GuiGraphics graphics, ExtendedGuiGraphics modern) {
        modern.setColor(COLOR_ROW_ACTIVE);
        modern.fillRoundRect(RANK_BADGE_LEFT, RANK_BADGE_TOP,
                RANK_BADGE_LEFT + RANK_BADGE_SIZE, RANK_BADGE_TOP + RANK_BADGE_SIZE, 3);
        modern.setColor(COLOR_ACCENT_SOFT);
        modern.setStrokeWidth(0.8F);
        modern.strokeRoundRect(RANK_BADGE_LEFT, RANK_BADGE_TOP,
                RANK_BADGE_LEFT + RANK_BADGE_SIZE, RANK_BADGE_TOP + RANK_BADGE_SIZE, 3);
        modern.setStrokeWidth(1);
        PdaGlyphs.draw(modern, PdaGlyphs.Icon.RANK,
                RANK_BADGE_LEFT + 4, RANK_BADGE_TOP + 4, 20, COLOR_ACCENT);

        drawTextTruncated(graphics, Component.translatable("pda.examplemod.rank.label").getString(),
                RANK_TEXT_LEFT, RATING_LEFT - 20, HEADER_TOP - 6, COLOR_MUTED, 7);
        drawTextTruncated(graphics, Component.translatable(PdaClient.rank().titleKey()).getString(),
                RANK_TEXT_LEFT, RATING_LEFT - 20, HEADER_TOP + 5, COLOR_TEXT, 11);

        drawTextRight(graphics, Component.literal(currentClock()), CONTENT_RIGHT,
                HEADER_TOP + 3, COLOR_MUTED, 10);
        int balanceLeft = CONTENT_RIGHT - 144;
        PdaGlyphs.draw(modern, PdaGlyphs.Icon.COIN, balanceLeft - 24, HEADER_TOP - 2, 18, COLOR_ACCENT);
        drawText(graphics, Component.translatable("pda.examplemod.journal.balance"),
                balanceLeft, HEADER_TOP - 7, COLOR_MUTED, 7);
        drawTextTruncated(graphics, Component.translatable("pda.examplemod.task.money",
                        formatMoney(PdaClient.roubles())).getString(),
                balanceLeft, CONTENT_RIGHT - 52, HEADER_TOP + 4, COLOR_ACCENT, 10);

        int rating = PdaClient.rating();
        String ratingText = formatMoney(rating);
        drawText(graphics, ratingText, RATING_LEFT, HEADER_TOP - 4, COLOR_ACCENT, 9);
        drawText(graphics, " / " + formatMoney(RatingProgression.MAX_RATING),
                RATING_LEFT + textWidth(ratingText, 9), HEADER_TOP - 4, COLOR_MUTED, 9);
        drawRatingMeter(modern, RATING_LEFT, RATING_LEFT + 190, HEADER_TOP + 13, rating);
    }

    /** Real rating progress, with one scale division per thousand points. */
    private void drawRatingMeter(ExtendedGuiGraphics modern, int left, int right, int top, int rating) {
        drawRatingMeter(modern, left, right, top, rating, RatingProgression.MAX_RATING);
    }

    /**
     * Shared amber meter for the character rating and per-channel reputation:
     * fill from the left, one division per thousand points, marker at the end.
     */
    private void drawRatingMeter(ExtendedGuiGraphics modern, int left, int right, int top,
                                 int value, int max) {
        int limit = Math.max(1, max);
        int clamped = Math.max(0, Math.min(limit, value));
        float filledWidth = (right - left) * (clamped / (float) limit);
        for (int points = 0; points <= limit; points += 1_000) {
            float x = left + (right - left) * (points / (float) limit);
            modern.setColor(clamped > 0 && points <= clamped ? COLOR_ACCENT_SOFT : COLOR_DIM);
            modern.fillRoundRect(x - 0.4F, top - 3, x + 0.4F, top + 1, 0.4F);
        }
        modern.setColor(0xFF2C3536);
        modern.fillRoundRect(left, top, right, top + 3, 1.5F);
        if (clamped > 0) {
            modern.setColor(COLOR_ACCENT);
            modern.fillRoundRect(left, top, left + filledWidth, top + 3,
                    Math.min(1.5F, filledWidth / 2));
            float markerX = Math.max(left + 1.5F, Math.min(right - 1.5F, left + filledWidth));
            modern.fillCircle(markerX, top + 1.5F, 1.5F);
        }
    }

    /** Compact device tabs use the same bounds for rendering and hit testing. */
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
                case NOTES -> PdaGlyphs.Icon.NOTES;
            };
            int keyLeft = MARGIN + 7;
            modern.setColor(COLOR_TAB);
            modern.fillRoundRect(keyLeft, top + 9, keyLeft + 14, top + 24, 2);
            modern.setColor(selected ? COLOR_ACCENT_SOFT : COLOR_LINE);
            modern.strokeRoundRect(keyLeft, top + 9, keyLeft + 14, top + 24, 2);
            drawTextCentered(graphics, Component.literal(Integer.toString(index + 1)),
                    keyLeft, keyLeft + 14, top + 12, selected ? COLOR_ACCENT : COLOR_DIM, 7);
            PdaGlyphs.draw(modern, icon, MARGIN + 35, top + 10, 22,
                    selected ? COLOR_ACCENT : COLOR_MUTED);
            String label = Component.translatable(tabs[index].labelKey).getString();
            drawTextCentered(graphics, Component.literal(label), MARGIN + 5, MARGIN + RAIL_W - 5,
                    top + 43, selected ? COLOR_ACCENT : COLOR_MUTED, 8);
            // Amber dot marks unread journal entries on the History tab.
            if (tabs[index] == Tab.HISTORY && TaskNotificationClient.unreadCount() > 0) {
                modern.setColor(COLOR_ACCENT);
                modern.fillCircle(MARGIN + RAIL_W - 9, top + 15, 1.5F);
            }
        }
    }

    private void drawFooter(GuiGraphics graphics, ExtendedGuiGraphics modern) {
        int x = drawKeyHint(graphics, modern, "1–" + Tab.values().length, "sections", HEADER_LEFT);
        x = drawKeyHint(graphics, modern, "← →", "navigate", x);
        switch (activeTab) {
            case CONTACTS -> {
                x = drawKeyHint(graphics, modern, "↑ ↓", "contact", x);
                int offers = PdaClient.offersFor(ProjectYPdaPrototypeData.CONTACTS
                        .get(clampContact(selectedContact)).factionIndex()).size();
                if (contactOffersMaxScroll(offers) > 0) {
                    x = drawKeyHint(graphics, modern, "wheel", "scroll", x);
                }
            }
            case TASKS -> {
                List<TaskRow> rows = taskRows();
                if (!rows.isEmpty()) {
                    x = drawKeyHint(graphics, modern, "↑ ↓", "select", x);
                    syncTaskSelection(rows);
                    TaskRow selected = rows.get(selectedTask);
                    if (!selected.active() || canShowTaskMap(selected)) {
                        x = drawKeyHint(graphics, modern, "Enter", selected.active() ? "map" : "accept", x);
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
            case NOTES -> {
                if (notesFactionCount() > 1) {
                    x = drawKeyHint(graphics, modern, "↑ ↓", "channel", x);
                }
                if (notesMaxScroll() > 0) {
                    x = drawKeyHint(graphics, modern, "wheel", "scroll", x);
                }
            }
        }
        drawKeyHint(graphics, modern, PdaClient.closeKeyHint(false), "close", x);
    }

    private int drawKeyHint(GuiGraphics graphics, ExtendedGuiGraphics modern,
                           String key, String action, int x) {
        String label = Component.translatable("pda.examplemod.control." + action).getString();
        key = hintKey(key);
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

    private static String hintKey(String key) {
        return switch (key) {
            case "wheel" -> Component.translatable("pda.examplemod.control.wheel").getString();
            case "LMB" -> Component.translatable("pda.examplemod.control.lmb").getString();
            default -> key;
        };
    }

    private int keyHintWidth(String key, String action) {
        return textWidth(hintKey(key), 8) + 12 + 10
                + textWidth(Component.translatable("pda.examplemod.control." + action).getString(), 8) + 24;
    }

    private void drawMap(GuiGraphics graphics, ExtendedGuiGraphics modern, double mouseX, double mouseY) {
        enableDesignScissor(graphics, PdaMapView.LEFT, PdaMapView.TOP, PdaMapView.RIGHT, PdaMapView.BOTTOM);
        try {
            mapView.draw(graphics, modern, mouseX, mouseY);
            graphics.pose().pushPose();
            graphics.pose().translate(0, 0, 4);
            try {
                // Compact controls float above terrain; no main-PDA chrome takes display space.
                drawMapButton(graphics, modern, MAP_LOCATE_LEFT, MAP_LOCATE_RIGHT,
                        Component.translatable("pda.examplemod.map.locate"), mapView.following(), mouseX, mouseY);
                drawMapButton(graphics, modern, MAP_MINUS_LEFT, MAP_MINUS_RIGHT,
                        Component.literal("−"), false, mouseX, mouseY);
                drawMapButton(graphics, modern, MAP_PLUS_LEFT, MAP_CONTROLS_RIGHT,
                        Component.literal("+"), false, mouseX, mouseY);

                String status = mapView.status().getString();
                int statusLeft = PdaMapView.LEFT + 44;
                int statusRight = Math.min(MAP_LOCATE_LEFT - 12, statusLeft + textWidth(status, 8) + 20);
                modern.setColor(0xED101518);
                modern.fillRoundRect(statusLeft, MAP_CONTROLS_TOP, statusRight, MAP_CONTROLS_BOTTOM, 4);
                drawTextTruncated(graphics, status, statusLeft + 10, statusRight - 10,
                        MAP_CONTROLS_TOP + 8, COLOR_TEXT, 8);

                String closeKey = PdaClient.closeKeyHint(true);
                int hintsWidth = keyHintWidth("LMB", "pan") + keyHintWidth("wheel", "zoom")
                        + keyHintWidth(closeKey, "close") - 24;
                int hintsLeft = PdaMapView.RIGHT - 20 - hintsWidth;
                modern.setColor(0xED101518);
                modern.fillRoundRect(hintsLeft - 8, PdaMapView.BOTTOM - 36,
                        PdaMapView.RIGHT - 12, PdaMapView.BOTTOM - 8, 4);
                int x = drawKeyHint(graphics, modern, "LMB", "pan", hintsLeft);
                x = drawKeyHint(graphics, modern, "wheel", "zoom", x);
                drawKeyHint(graphics, modern, closeKey, "close", x);
                modern.setColor(COLOR_SURFACE_BORDER);
                modern.strokeRoundRect(PdaMapView.LEFT, PdaMapView.TOP, PdaMapView.RIGHT, PdaMapView.BOTTOM, 4);
            } finally { graphics.pose().popPose(); }
        } finally { graphics.disableScissor(); }
    }

    private void drawMapButton(GuiGraphics graphics, ExtendedGuiGraphics modern, int left, int right,
                               Component label, boolean selected, double mouseX, double mouseY) {
        boolean hovered = inside(mouseX, mouseY, left, MAP_CONTROLS_TOP, right, MAP_CONTROLS_BOTTOM);
        drawFlatRow(modern, graphics, left, MAP_CONTROLS_TOP, right, MAP_CONTROLS_BOTTOM, selected, hovered);
        drawTextCentered(graphics, label, left + 4, right - 4, MAP_CONTROLS_TOP + 8,
                selected || hovered ? COLOR_ACCENT : COLOR_TEXT, 9);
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
            drawFactionGlyph(modern, contact.factionIndex(), CONTENT_LEFT + 14, top + 26, 16,
                    selected ? COLOR_ACCENT : COLOR_MUTED);
            drawText(graphics, contact.name(), CONTENT_LEFT + 48, top + 18, COLOR_TEXT, 11);
            drawText(graphics, contact.role(), CONTENT_LEFT + 48, top + 40, COLOR_MUTED, 8);
        }

        ProjectYPdaPrototypeData.Contact contact =
                ProjectYPdaPrototypeData.CONTACTS.get(clampContact(selectedContact));
        int left = CONTACT_SPLIT_X + 16;
        int right = CONTENT_RIGHT;

        drawText(graphics, contact.name(), left + 12, CONTENT_TOP + 10, COLOR_TEXT, 16);
        drawText(graphics, contact.role(), left + 12, CONTENT_TOP + 38, COLOR_MUTED, 8);

        int factionIndex = contact.factionIndex();
        int reputation = PdaClient.factionReputation(factionIndex);
        drawText(graphics, Component.translatable("pda.examplemod.faction.reputation"),
                left + 12, CONTACT_REP_LABEL_Y, COLOR_MUTED, 8);
        drawTextRight(graphics, Component.translatable("pda.examplemod.faction.reputation_value",
                        formatMoney(reputation), formatMoney(FactionReputationData.MAX_REPUTATION)),
                right - 12, CONTACT_REP_LABEL_Y - 1, COLOR_ACCENT, 9);
        drawRatingMeter(modern, left + 12, right - 12, CONTACT_REP_BAR_TOP, reputation,
                FactionReputationData.MAX_REPUTATION);

        List<com.example.examplemod.network.SyncPdaRatingPacket.OfferSnapshot> contactOffers =
                PdaClient.offersFor(factionIndex);
        drawSurface(modern, left, CONTACT_OFFERS_SURFACE_TOP, right, CONTENT_BOTTOM, true);
        drawText(graphics, Component.translatable("pda.examplemod.contacts.offers", contactOffers.size()),
                left + 12, CONTACT_OFFERS_HEADER_Y, COLOR_TEXT, 9);
        drawTextRight(graphics, rotationCountdown(),
                right - 12, CONTACT_OFFERS_HEADER_Y, COLOR_MUTED, 7);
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
                            offer.ratingReward(), formatMoney(PdaClient.predictedMoney(offer)));
                    if (!offer.items().isEmpty()) {
                        reward.append(" · ").append(Component.translatable("pda.examplemod.task.reward_items",
                                offer.items().size()));
                    }
                    Component offerUrgency = urgencyBadge(offer.urgency());
                    drawTextTruncated(graphics, reward.getString(),
                            left + 24, offerUrgency == null ? right - 28 : right - 92,
                            offerY + 27, COLOR_ACCENT, 7);
                    if (offerUrgency != null) {
                        drawTextRight(graphics, offerUrgency, right - 28, offerY + 27,
                                "URGENT".equals(offer.urgency()) ? COLOR_DANGER : COLOR_MUTED, 7);
                    }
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
                .get(clampContact(selectedContact)).factionIndex()).size();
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
    private record TaskRow(String id, boolean active, String typeName, int factionIndex, int tier,
                           int baseMoney, int ratingReward,
                           List<com.example.examplemod.network.SyncPdaRatingPacket.ItemView> items,
                           String urgency,
                           com.example.examplemod.network.SyncPdaRatingPacket.TaskSnapshot snap) {
        static TaskRow ofActive(com.example.examplemod.network.SyncPdaRatingPacket.TaskSnapshot task) {
            return new TaskRow(task.taskId(), true, task.type(), task.factionIndex(), task.tier(),
                    task.baseMoney(), task.ratingReward(), task.items(), task.urgency(), task);
        }

        static TaskRow ofOffer(com.example.examplemod.network.SyncPdaRatingPacket.OfferSnapshot offer) {
            return new TaskRow(offer.offerId(), false, offer.type(), offer.factionIndex(), offer.tier(),
                    offer.baseMoney(), offer.ratingReward(), offer.items(), offer.urgency(), null);
        }

        boolean urgent() {
            return "URGENT".equals(urgency);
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

    private List<TaskRow> allTaskRows() {
        List<TaskRow> rows = new java.util.ArrayList<>();
        for (com.example.examplemod.network.SyncPdaRatingPacket.TaskSnapshot task
                : PdaClient.activeTasks()) {
            rows.add(TaskRow.ofActive(task));
        }
        List<com.example.examplemod.network.SyncPdaRatingPacket.OfferSnapshot> offers =
                new java.util.ArrayList<>(PdaClient.offers());
        // Offers of the same channel stay together; higher tiers come first inside it.
        offers.sort((first, second) -> first.factionIndex() != second.factionIndex()
                ? Integer.compare(first.factionIndex(), second.factionIndex())
                : Integer.compare(second.tier(), first.tier()));
        for (com.example.examplemod.network.SyncPdaRatingPacket.OfferSnapshot offer : offers) {
            rows.add(TaskRow.ofOffer(offer));
        }
        return rows;
    }

    private List<TaskRow> taskRows() {
        return allTaskRows().stream().filter(taskFilter::accepts).toList();
    }

    private void drawTasks(GuiGraphics graphics, ExtendedGuiGraphics modern,
                           double mouseX, double mouseY) {
        List<TaskRow> allRows = allTaskRows();
        List<TaskRow> rows = taskRows();
        syncTaskSelection(rows);
        taskScroll = clampTaskScroll(taskScroll, rows.size());
        drawText(graphics, Component.translatable("pda.examplemod.tasks.title"),
                CONTENT_LEFT, CONTENT_TOP + 4, COLOR_TEXT, 13);
        drawTextRight(graphics, Component.translatable("pda.examplemod.journal.count", allRows.size()),
                TASK_LIST_RIGHT, CONTENT_TOP + 8, COLOR_MUTED, 7);

        for (TaskFilter filter : TaskFilter.values()) {
            int left = taskFilterLeft(filter);
            int right = left + taskFilterWidth(filter);
            int count = (int) allRows.stream().filter(filter::accepts).count();
            drawFlatRow(modern, graphics, left, TASK_FILTER_TOP, right, TASK_FILTER_BOTTOM,
                    taskFilter == filter, inside(mouseX, mouseY, left, TASK_FILTER_TOP,
                            right, TASK_FILTER_BOTTOM));
            drawTextCentered(graphics, Component.translatable(filter.labelKey, count),
                    left + 6, right - 6, TASK_FILTER_TOP + 5,
                    taskFilter == filter ? COLOR_ACCENT : COLOR_MUTED, 7);
        }
        drawBoardRefresh(graphics, modern, mouseX, mouseY);

        if (rows.isEmpty()) {
            PdaGlyphs.draw(modern, PdaGlyphs.Icon.JOURNAL,
                    (CONTENT_LEFT + TASK_LIST_RIGHT) / 2f - 18, TASK_LIST_TOP + 72, 36, COLOR_DIM);
            drawCenteredWrappedText(graphics, Component.translatable(allRows.isEmpty()
                            ? "pda.examplemod.tasks.empty.title" : "pda.examplemod.journal.filter_empty"),
                    CONTENT_LEFT + 12, TASK_LIST_RIGHT - 12, TASK_LIST_TOP + 126, COLOR_MUTED, 9, 13);
            drawCenteredWrappedText(graphics, Component.translatable("pda.examplemod.journal.select"),
                    TASK_DETAIL_LEFT + 24, CONTENT_RIGHT - 24, CONTENT_TOP + 158, COLOR_MUTED, 10, 14);
            taskMap.clear();
            return;
        }

        enableDesignScissor(graphics, CONTENT_LEFT, TASK_LIST_TOP, TASK_LIST_RIGHT, TASK_LIST_BOTTOM);
        try {
            for (int index = 0; index < rows.size(); index++) {
                int top = taskCardTop(index);
                if (top + TASK_CARD_HEIGHT <= TASK_LIST_TOP || top >= TASK_LIST_BOTTOM) continue;
                drawTaskCard(graphics, modern, rows.get(index), index, top, mouseX, mouseY);
            }
        } finally {
            graphics.disableScissor();
        }
        drawScrollbar(modern, TASK_LIST_RIGHT + 5, TASK_LIST_TOP, TASK_LIST_BOTTOM,
                taskScroll, clampTaskScroll(Integer.MAX_VALUE, rows.size()));
        drawTaskDetails(graphics, modern, rows.get(selectedTask), mouseX, mouseY);
    }

    private void drawBoardRefresh(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                  double mouseX, double mouseY) {
        boolean enabled = PdaClient.canRefreshOffers();
        boolean hovered = enabled && inside(mouseX, mouseY, REFRESH_LEFT, REFRESH_TOP,
                TASK_LIST_RIGHT, REFRESH_BOTTOM);
        drawFlatRow(modern, graphics, REFRESH_LEFT, REFRESH_TOP, TASK_LIST_RIGHT,
                REFRESH_BOTTOM, false, hovered);
        PdaGlyphs.draw(modern, PdaGlyphs.Icon.REFRESH, REFRESH_LEFT + 8, REFRESH_TOP + 9, 15,
                enabled ? COLOR_ACCENT : COLOR_DIM);
        drawText(graphics, Component.translatable("pda.examplemod.journal.refresh"),
                REFRESH_LEFT + 32, REFRESH_TOP + 5, enabled ? COLOR_TEXT : COLOR_MUTED, 8);
        drawTextRight(graphics, rotationCountdown(), TASK_LIST_RIGHT - 8,
                REFRESH_TOP + 6, COLOR_MUTED, 6);
        String price = Component.translatable("pda.examplemod.task.money",
                formatMoney(PdaClient.refreshPrice())).getString();
        drawText(graphics, price, REFRESH_LEFT + 32, REFRESH_TOP + 19,
                enabled ? COLOR_ACCENT : COLOR_DIM, 8);
        Component reason = Component.translatable(!PdaClient.refreshAllowed()
                ? "pda.examplemod.tasks.refresh.base_only"
                : PdaClient.roubles() < PdaClient.refreshPrice()
                ? "pda.examplemod.tasks.refresh.insufficient"
                : "pda.examplemod.tasks.refresh.reset_hint");
        drawTextTruncated(graphics, reason.getString(),
                REFRESH_LEFT + 44 + textWidth(price, 8), TASK_LIST_RIGHT - 8,
                REFRESH_TOP + 20, COLOR_MUTED, 6);
    }

    private void drawTaskCard(GuiGraphics graphics, ExtendedGuiGraphics modern, TaskRow task,
                              int index, int top, double mouseX, double mouseY) {
        boolean selected = selectedTask == index;
        boolean hovered = inside(mouseX, mouseY, CONTENT_LEFT, Math.max(top, TASK_LIST_TOP),
                TASK_LIST_RIGHT, Math.min(top + TASK_CARD_HEIGHT, TASK_LIST_BOTTOM));
        drawFlatRow(modern, graphics, CONTENT_LEFT, top, TASK_LIST_RIGHT,
                top + TASK_CARD_HEIGHT, selected, hovered);
        PdaGlyphs.draw(modern, taskIcon(task), CONTENT_LEFT + 10, top + 15, 18,
                selected ? COLOR_ACCENT : COLOR_MUTED);
        int textLeft = CONTENT_LEFT + 40;
        String money = Component.translatable("pda.examplemod.task.money",
                formatMoney(predictedMoney(task))).getString();
        drawTextTruncated(graphics, journalLabel(task.title()).getString(), textLeft,
                TASK_LIST_RIGHT - 20 - textWidth(money, 8), top + 7, COLOR_TEXT, 9);
        drawTextRight(graphics, Component.literal(money), TASK_LIST_RIGHT - 9,
                top + 8, COLOR_ACCENT, 8);
        drawTextRight(graphics, Component.translatable("pda.examplemod.journal.rating", task.ratingReward()),
                TASK_LIST_RIGHT - 9, top + 23, COLOR_MUTED, 6);
        drawTextTruncated(graphics, factionName(task.factionIndex()).getString(), textLeft,
                CONTENT_LEFT + 122, top + 31, COLOR_MUTED, 7);
        int badgeRight = drawTaskBadge(graphics, modern, taskStatus(task),
                CONTENT_LEFT + 126, top + 27, task.active() ? COLOR_ACCENT : COLOR_MUTED);
        if (task.urgent() && badgeRight < TASK_LIST_RIGHT - 110) {
            drawTaskBadge(graphics, modern, journalLabel(urgencyBadge(task)),
                    badgeRight + 5, top + 27, COLOR_DANGER);
        }
        if (task.active() && task.snap().required() > 0) {
            drawTextRight(graphics, Component.literal(task.snap().progress() + " / " + task.snap().required()),
                    TASK_LIST_RIGHT - 9, top + 36, COLOR_MUTED, 6);
        } else if (!task.items().isEmpty()) {
            drawTextRight(graphics, Component.translatable("pda.examplemod.task.reward_items", task.items().size()),
                    TASK_LIST_RIGHT - 9, top + 36, COLOR_MUTED, 6);
        }
    }

    private void drawTaskDetails(GuiGraphics graphics, ExtendedGuiGraphics modern, TaskRow task,
                                 double mouseX, double mouseY) {
        int left = TASK_DETAIL_LEFT + 14;
        List<String> titleLines = wrappedLines(journalLabel(task.title()), CONTENT_RIGHT - left, 15, 2);
        for (int index = 0; index < titleLines.size(); index++) {
            drawText(graphics, titleLines.get(index), left, CONTENT_TOP + 4 + index * 18, COLOR_TEXT, 15);
        }
        drawFactionGlyph(modern, task.factionIndex(), left, CONTENT_TOP + 43, 16, COLOR_MUTED);
        drawTextTruncated(graphics, factionName(task.factionIndex()).getString(),
                left + 24, CONTENT_RIGHT - 150, CONTENT_TOP + 46, COLOR_TEXT, 9);
        drawTextRight(graphics, Component.translatable("pda.examplemod.journal.location",
                        journalLabel(ProjectYPdaPrototypeData.RAID_MAPS.get(0).name()), task.tier()),
                CONTENT_RIGHT, CONTENT_TOP + 47, COLOR_MUTED, 7);
        int statusRight = drawTaskBadge(graphics, modern, taskStatus(task),
                left, CONTENT_TOP + 61, task.active() ? COLOR_ACCENT : COLOR_MUTED);
        if (task.urgent()) {
            drawTaskBadge(graphics, modern, journalLabel(urgencyBadge(task)),
                    statusRight + 6, CONTENT_TOP + 61, COLOR_DANGER);
        }

        taskMap.select(task.snap());
        taskDetailMaxScroll = Math.max(0, taskBodyHeight(task) - (TASK_BODY_BOTTOM - TASK_BODY_TOP));
        taskDetailScroll = Math.max(0, Math.min(taskDetailScroll, taskDetailMaxScroll));
        enableDesignScissor(graphics, left, TASK_BODY_TOP, CONTENT_RIGHT, TASK_BODY_BOTTOM);
        try {
            int y = TASK_BODY_TOP - taskDetailScroll;
            y = drawWrappedText(graphics, task.description(), left, y, CONTENT_RIGHT - 8,
                    COLOR_MUTED, 8, 12) + 12;
            if (task.active()) {
                drawText(graphics, Component.translatable("pda.examplemod.journal.objective"),
                        left, y, COLOR_TEXT, 9);
                y += 18;
                int objectiveHeight = objectiveHeight(task);
                drawFlatRow(modern, graphics, left, y, CONTENT_RIGHT - 8,
                        y + objectiveHeight, false, false);
                modern.setColor(COLOR_LINE);
                modern.strokeRoundRect(left + 10, y + 10, left + 20, y + 20, 2);
                if (objectiveComplete(task)) {
                    PdaGlyphs.draw(modern, PdaGlyphs.Icon.CHECK, left + 11, y + 11, 8, COLOR_ACCENT);
                }
                drawWrappedText(graphics, taskObjective(task), left + 30, y + 10,
                        CONTENT_RIGHT - 66, COLOR_TEXT, 8, 12);
                if (task.snap().required() > 0) {
                    drawTextRight(graphics, Component.literal(task.snap().progress() + " / " + task.snap().required()),
                            CONTENT_RIGHT - 18, y + 10, COLOR_ACCENT, 8);
                }
                y += objectiveHeight + 12;
                if (!task.snap().points().isEmpty()) {
                    if (y + 84 > TASK_BODY_TOP && y < TASK_BODY_BOTTOM) {
                        enableDesignScissor(graphics, left, Math.max(y, TASK_BODY_TOP),
                                CONTENT_RIGHT - 8, Math.min(y + 84, TASK_BODY_BOTTOM));
                        try {
                            taskMap.draw(graphics, modern, left, y, CONTENT_RIGHT - 8, y + 84);
                        } finally {
                            graphics.disableScissor();
                        }
                    }
                    y += 96;
                }
            }
            Component urgency = urgencyDetail(task);
            if (urgency != null) {
                y = drawWrappedText(graphics, urgency, left, y, CONTENT_RIGHT - 8,
                        task.urgent() ? COLOR_DANGER : COLOR_MUTED, 8, 11) + 12;
            }
            if (!task.items().isEmpty()) {
                drawText(graphics, Component.translatable("pda.examplemod.journal.items"),
                        left, y, COLOR_TEXT, 8);
                drawWrappedText(graphics, itemSummary(task.items()), left, y + 16,
                        CONTENT_RIGHT - 8, COLOR_MUTED, 8, 12);
            }
        } finally {
            graphics.disableScissor();
        }
        drawScrollbar(modern, CONTENT_RIGHT + 3, TASK_BODY_TOP, TASK_BODY_BOTTOM,
                taskDetailScroll, taskDetailMaxScroll);

        drawSurface(modern, left, TASK_REWARD_TOP, CONTENT_RIGHT, TASK_REWARD_BOTTOM, false);
        drawText(graphics, Component.translatable("pda.examplemod.journal.reward"),
                left + 12, TASK_REWARD_TOP + 8, COLOR_MUTED, 8);
        PdaGlyphs.draw(modern, PdaGlyphs.Icon.COIN, left + 12, TASK_REWARD_TOP + 25, 16, COLOR_ACCENT);
        drawText(graphics, Component.translatable("pda.examplemod.task.money",
                        formatMoney(predictedMoney(task))), left + 38, TASK_REWARD_TOP + 25, COLOR_ACCENT, 16);
        drawTextRight(graphics, Component.translatable("pda.examplemod.journal.rating", task.ratingReward()),
                CONTENT_RIGHT - 12, TASK_REWARD_TOP + 31, COLOR_MUTED, 8);

        if (!task.active() || canShowTaskMap(task)) {
            boolean hovered = inside(mouseX, mouseY, left, TASK_ACTION_TOP, CONTENT_RIGHT, CONTENT_BOTTOM);
            drawActionButton(modern, graphics, left, TASK_ACTION_TOP, CONTENT_RIGHT, CONTENT_BOTTOM,
                    hovered, true, true, Component.translatable(task.active()
                            ? "pda.examplemod.journal.show_map" : "pda.examplemod.journal.accept"),
                    null, COLOR_ACCENT, task.active() ? ActionGlyph.MAP : ActionGlyph.CONFIRM);
        } else {
            drawCenteredWrappedText(graphics, Component.translatable(objectiveComplete(task)
                            ? "pda.examplemod.journal.awaiting_extraction"
                            : !PdaTaskMap.available() ? "pda.examplemod.journal.map_unavailable"
                            : "pda.examplemod.journal.no_map"),
                    left + 10, CONTENT_RIGHT - 10, TASK_ACTION_TOP + 8, COLOR_MUTED, 8, 11);
        }
    }

    private int taskBodyHeight(TaskRow task) {
        int textWidth = CONTENT_RIGHT - (TASK_DETAIL_LEFT + 14) - 8;
        int height = wrappedLines(task.description(), textWidth, 8, Integer.MAX_VALUE).size() * 12 + 12;
        if (task.active()) {
            height += 18 + objectiveHeight(task) + 12;
            if (!task.snap().points().isEmpty()) height += 96;
        }
        Component urgency = urgencyDetail(task);
        if (urgency != null) height += wrappedLines(urgency, textWidth, 8, Integer.MAX_VALUE).size() * 11 + 12;
        if (!task.items().isEmpty()) {
            height += 16 + wrappedLines(itemSummary(task.items()), textWidth, 8, Integer.MAX_VALUE).size() * 12;
        }
        return height;
    }

    private int objectiveHeight(TaskRow task) {
        int width = CONTENT_RIGHT - 66 - (TASK_DETAIL_LEFT + 44);
        return Math.max(34, wrappedLines(taskObjective(task), width, 8, Integer.MAX_VALUE).size() * 12 + 20);
    }

    private Component taskObjective(TaskRow task) {
        return task.snap().target().isBlank()
                ? Component.translatable("pda.examplemod.journal.objective_unknown")
                : Component.literal(task.snap().target());
    }

    private boolean objectiveComplete(TaskRow task) {
        return task.active() && task.snap().required() > 0 && task.snap().progress() >= task.snap().required();
    }

    private boolean canShowTaskMap(TaskRow task) {
        return task.active() && !task.snap().points().isEmpty() && PdaTaskMap.available();
    }

    private int drawTaskBadge(GuiGraphics graphics, ExtendedGuiGraphics modern,
                              Component label, int left, int top, int color) {
        int right = left + textWidth(label.getString(), 7) + 12;
        modern.setColor(color == COLOR_ACCENT ? COLOR_ROW_ACTIVE : color == COLOR_DANGER ? 0x703E2923 : COLOR_TAB);
        modern.fillRoundRect(left, top, right, top + 14, 3);
        modern.setColor(color == COLOR_ACCENT ? COLOR_ACCENT_SOFT : color == COLOR_DANGER ? 0x996E4037 : COLOR_LINE);
        modern.strokeRoundRect(left, top, right, top + 14, 3);
        drawText(graphics, label, left + 6, top + 4, color, 7);
        return right;
    }

    private PdaGlyphs.Icon taskIcon(TaskRow task) {
        ProjectYPdaCatalog.Type type = ProjectYPdaCatalog.typeOf(task.typeName());
        if (type == null) return PdaGlyphs.Icon.JOURNAL;
        return switch (type) {
            case TERRITORY_CHECK -> PdaGlyphs.Icon.SCOUT;
            case SQUAD_HUNT -> PdaGlyphs.Icon.TARGET;
            case STASH_RAID, POTERYASHKA -> PdaGlyphs.Icon.CRATE;
            case INFORMANT_EXTRACTION -> PdaGlyphs.Icon.RADIO;
            case MUTANT_HUNT, HUNTER_HUNT -> PdaGlyphs.Icon.CLAWS;
            case ARTIFACT_DELIVERY -> PdaGlyphs.Icon.CRYSTAL;
        };
    }

    private int taskFilterLeft(TaskFilter filter) {
        int left = CONTENT_LEFT;
        for (TaskFilter candidate : TaskFilter.values()) {
            if (candidate == filter) break;
            left += taskFilterWidth(candidate) + 8;
        }
        return left;
    }

    private int taskFilterWidth(TaskFilter filter) {
        int count = (int) allTaskRows().stream().filter(filter::accepts).count();
        return textWidth(Component.translatable(filter.labelKey, count).getString(), 7) + 20;
    }

    /** Sentence case for old all-caps catalog labels; names and prose stay intact. */
    private Component journalLabel(Component label) {
        String text = label.getString();
        if (text.isBlank() || !text.equals(text.toUpperCase(Locale.ROOT))) return label;
        String lower = text.toLowerCase(Locale.ROOT);
        return Component.literal(lower.substring(0, 1).toUpperCase(Locale.ROOT) + lower.substring(1));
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

    // ---- notes ----

    private void drawNotes(GuiGraphics graphics, ExtendedGuiGraphics modern,
                           double mouseX, double mouseY) {
        notesSection = clampNotesSection(notesSection);
        ProjectYPdaNotes.Section section = ProjectYPdaNotes.SECTIONS.get(notesSection);

        drawText(graphics, Component.translatable("pda.examplemod.notes.title"),
                CONTENT_LEFT, CONTENT_TOP + 4, COLOR_TEXT, 12);
        drawText(graphics, Component.translatable("pda.examplemod.notes.sections",
                        ProjectYPdaNotes.SECTIONS.size()),
                CONTENT_LEFT, CONTENT_TOP + 24, COLOR_MUTED, 8);

        for (int index = 0; index < ProjectYPdaNotes.SECTIONS.size(); index++) {
            ProjectYPdaNotes.Section entry = ProjectYPdaNotes.SECTIONS.get(index);
            int top = NOTES_SECTION_TOP + index * (NOTES_SECTION_HEIGHT + ROW_GAP);
            boolean selected = index == notesSection;
            boolean hovered = inside(mouseX, mouseY, CONTENT_LEFT, top,
                    NOTES_SPLIT_X - 14, top + NOTES_SECTION_HEIGHT);
            drawFlatRow(modern, graphics, CONTENT_LEFT, top,
                    NOTES_SPLIT_X - 14, top + NOTES_SECTION_HEIGHT, selected, hovered);
            PdaGlyphs.draw(modern, sectionIcon(entry.id()), CONTENT_LEFT + 12,
                    top + (NOTES_SECTION_HEIGHT - 16) / 2.0F, 16,
                    selected ? COLOR_ACCENT : COLOR_MUTED);
            drawText(graphics, Component.translatable(entry.titleKey()),
                    CONTENT_LEFT + 40, top + 13, COLOR_TEXT, 10);
            drawText(graphics, Component.translatable("pda.examplemod.notes.factions.count",
                            entry.factions().size()),
                    CONTENT_LEFT + 40, top + 31, COLOR_MUTED, 7);
        }

        List<ProjectYPdaNotes.FactionNote> factions = section.factions();
        int left = NOTES_SPLIT_X + 16;
        int right = CONTENT_RIGHT;
        drawText(graphics, Component.translatable(section.titleKey()), left + 12,
                CONTENT_TOP + 4, COLOR_TEXT, 14);
        drawTextRight(graphics, Component.translatable("pda.examplemod.notes.factions.count",
                        factions.size()), right - 12, CONTENT_TOP + 9, COLOR_MUTED, 8);

        notesFaction = clampNotesFaction(notesFaction, factions.size());
        for (int index = 0; index < factions.size(); index++) {
            int chipLeft = notesChipLeft(index, factions.size());
            int chipRight = chipLeft + notesChipWidth(factions.size());
            boolean selected = index == notesFaction;
            boolean hovered = inside(mouseX, mouseY, chipLeft, NOTES_CHIP_TOP, chipRight,
                    NOTES_CHIP_TOP + NOTES_CHIP_HEIGHT);
            drawFlatRow(modern, graphics, chipLeft, NOTES_CHIP_TOP, chipRight,
                    NOTES_CHIP_TOP + NOTES_CHIP_HEIGHT, selected, hovered);
            drawTextCentered(graphics,
                    Component.translatable(factions.get(index).nameKey()),
                    chipLeft + 6, chipRight - 6, NOTES_CHIP_TOP + 11,
                    selected || hovered ? COLOR_ACCENT : COLOR_TEXT, 9);
        }

        if (factions.isEmpty()) {
            drawTextCentered(graphics, Component.translatable("pda.examplemod.notes.empty"),
                    left, right, NOTES_BODY_TOP + 20, COLOR_MUTED, 8);
            return;
        }

        ProjectYPdaNotes.FactionNote note = factions.get(notesFaction);
        drawFactionGlyph(modern, notesFaction, left + 12, NOTES_NAME_Y - 2, 16, COLOR_ACCENT);
        drawText(graphics, Component.translatable(note.nameKey()), left + 36,
                NOTES_NAME_Y, COLOR_TEXT, 12);
        drawText(graphics, Component.translatable(note.roleKey()), left + 36,
                NOTES_ROLE_Y, COLOR_MUTED, 8);

        drawSurface(modern, left + 4, NOTES_BODY_TOP - 10, right - 4, CONTENT_BOTTOM - 6, false);
        List<NoteLine> lines = noteLines(section, note);
        int contentHeight = lines.isEmpty() ? 0
                : lines.get(lines.size() - 1).y() + NOTES_LINE_HEIGHT;
        int maxScroll = Math.max(0, contentHeight - (NOTES_BODY_BOTTOM - NOTES_BODY_TOP));
        notesScroll = Math.max(0, Math.min(notesScroll, maxScroll));
        enableDesignScissor(graphics, NOTES_BODY_LEFT - 6, NOTES_BODY_TOP,
                NOTES_BODY_RIGHT + 6, NOTES_BODY_BOTTOM);
        try {
            for (NoteLine line : lines) {
                int lineY = NOTES_BODY_TOP + line.y() - notesScroll;
                if (lineY + line.size() <= NOTES_BODY_TOP || lineY >= NOTES_BODY_BOTTOM) {
                    continue;
                }
                drawText(graphics, line.text(), NOTES_BODY_LEFT, lineY, line.color(), line.size());
            }
        } finally {
            graphics.disableScissor();
        }
        drawScrollbar(modern, NOTES_SCROLLBAR_X, NOTES_BODY_TOP, NOTES_BODY_BOTTOM,
                notesScroll, maxScroll);
    }

    /** Parses one dossier into absolute offsets so the rendered text and its scroll share one source. */
    private List<NoteLine> noteLines(ProjectYPdaNotes.Section section,
                                     ProjectYPdaNotes.FactionNote note) {
        List<NoteLine> lines = new ArrayList<>();
        int width = NOTES_BODY_RIGHT - NOTES_BODY_LEFT;
        int y = 0;
        for (String line : wrappedLines(Component.translatable(section.introKey()),
                width, 8, Integer.MAX_VALUE)) {
            lines.add(new NoteLine(y, line, COLOR_MUTED, 8));
            y += NOTES_LINE_HEIGHT;
        }
        y += NOTES_BLOCK_GAP;
        for (ProjectYPdaNotes.NoteBlock block : note.blocks()) {
            lines.add(new NoteLine(y, Component.translatable(block.labelKey()).getString(),
                    COLOR_ACCENT, 7));
            y += NOTES_LABEL_LINE_HEIGHT;
            for (String line : wrappedLines(Component.translatable(block.bodyKey()),
                    width, 8, Integer.MAX_VALUE)) {
                lines.add(new NoteLine(y, line, COLOR_TEXT, 8));
                y += NOTES_LINE_HEIGHT;
            }
            y += NOTES_BLOCK_GAP;
        }
        return lines;
    }

    private int notesFactionCount() {
        int section = clampNotesSection(notesSection);
        return ProjectYPdaNotes.SECTIONS.get(section).factions().size();
    }

    private int notesMaxScroll() {
        int section = clampNotesSection(notesSection);
        ProjectYPdaNotes.Section entry = ProjectYPdaNotes.SECTIONS.get(section);
        if (entry.factions().isEmpty()) {
            return 0;
        }
        ProjectYPdaNotes.FactionNote note =
                entry.factions().get(clampNotesFaction(notesFaction, entry.factions().size()));
        List<NoteLine> lines = noteLines(entry, note);
        int contentHeight = lines.isEmpty() ? 0
                : lines.get(lines.size() - 1).y() + NOTES_LINE_HEIGHT;
        return Math.max(0, contentHeight - (NOTES_BODY_BOTTOM - NOTES_BODY_TOP));
    }

    private int clampNotesScroll(int value) {
        return Math.max(0, Math.min(value, notesMaxScroll()));
    }

    private int clampNotesSection(int value) {
        return Math.max(0, Math.min(value, ProjectYPdaNotes.SECTIONS.size() - 1));
    }

    private int clampNotesFaction(int value, int count) {
        return count <= 0 ? 0 : Math.max(0, Math.min(value, count - 1));
    }

    private int notesSectionAt(double mouseX, double mouseY) {
        for (int index = 0; index < ProjectYPdaNotes.SECTIONS.size(); index++) {
            int top = NOTES_SECTION_TOP + index * (NOTES_SECTION_HEIGHT + ROW_GAP);
            if (inside(mouseX, mouseY, CONTENT_LEFT, top,
                    NOTES_SPLIT_X - 14, top + NOTES_SECTION_HEIGHT)) {
                return index;
            }
        }
        return -1;
    }

    private int notesFactionAt(double mouseX, double mouseY) {
        int count = notesFactionCount();
        if (mouseY < NOTES_CHIP_TOP || mouseY >= NOTES_CHIP_TOP + NOTES_CHIP_HEIGHT) {
            return -1;
        }
        int width = notesChipWidth(count);
        for (int index = 0; index < count; index++) {
            int chipLeft = notesChipLeft(index, count);
            if (mouseX >= chipLeft && mouseX < chipLeft + width) {
                return index;
            }
        }
        return -1;
    }

    private int notesChipLeft(int index, int count) {
        return NOTES_CHIP_LEFT + index * (notesChipWidth(count) + NOTES_CHIP_GAP);
    }

    private int notesChipWidth(int count) {
        if (count <= 0) {
            return NOTES_CHIP_RIGHT - NOTES_CHIP_LEFT;
        }
        int available = NOTES_CHIP_RIGHT - NOTES_CHIP_LEFT - NOTES_CHIP_GAP * (count - 1);
        return Math.max(40, available / count);
    }

    private PdaGlyphs.Icon sectionIcon(String sectionId) {
        return switch (sectionId) {
            case ProjectYPdaNotes.SECTION_FACTIONS -> PdaGlyphs.Icon.HOODED;
            default -> PdaGlyphs.Icon.NOTES;
        };
    }

    private record NoteLine(int y, String text, int color, int size) {
    }

    // ---- shared primitives ----

    private enum ActionGlyph {
        PLAY,
        CONFIRM,
        TRASH,
        INFO,
        PAY,
        MAP
    }

    private void drawActionButton(ExtendedGuiGraphics modern, GuiGraphics graphics,
                                  int left, int top, int right, int bottom,
                                  boolean hovered, boolean enabled, boolean primary,
                                  Component label, Component hint, int accent, ActionGlyph glyph) {
        int border = !enabled ? COLOR_LINE : primary || hovered ? accent : COLOR_LINE;
        modern.setColor(!enabled ? COLOR_TAB : primary ? hovered ? 0xFFFFC566 : accent
                : hovered ? COLOR_ROW_HOVER : COLOR_TAB);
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
            case MAP -> PdaGlyphs.Icon.TARGET;
        };
        PdaGlyphs.draw(modern, icon, left + 10, top + (bottom - top - 13) / 2.0F,
                13, enabled ? primary ? 0xFF181A18 : COLOR_MUTED : COLOR_DIM);
        int textY = top + (bottom - top - (hint == null ? 8 : 20)) / 2;
        drawTextCentered(graphics, label, left + 30, right - 6, textY,
                !enabled ? COLOR_DIM : primary ? 0xFF181A18 : COLOR_TEXT, primary ? 9 : 8);
        if (hint != null) {
            drawTextCentered(graphics, hint, left + 30, right - 6, textY + 12, COLOR_DIM, 6);
        }
    }

    /** Channel emblem resolved from the channel index; unknown issuers keep the contact glyph. */
    private void drawFactionGlyph(ExtendedGuiGraphics modern, int factionIndex,
                                  int left, int top, int size, int color) {
        PdaGlyphs.draw(modern, factionIcon(factionIndex), left, top, size, color);
    }

    private PdaGlyphs.Icon factionIcon(int factionIndex) {
        if (factionIndex >= 0 && factionIndex < ProjectYPdaPrototypeData.CONTACTS.size()) {
            return ProjectYPdaPrototypeData.CONTACTS.get(factionIndex).icon();
        }
        return PdaGlyphs.Icon.CONTACT;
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
        return Component.translatable(objectiveComplete(row) ? "pda.examplemod.journal.completed"
                : row.active() ? "pda.examplemod.journal.active" : "pda.examplemod.journal.available");
    }

    /** Compact deadline badge for a board offer or an accepted quest; null for unknown urgency. */
    private Component urgencyBadge(TaskRow row) {
        return urgencyBadge(row.urgency());
    }

    /** Compact deadline badge from a raw urgency name; null for unknown urgency. */
    private Component urgencyBadge(String urgency) {
        if (urgency == null || urgency.isBlank()) {
            return null;
        }
        return Component.translatable("pda.examplemod.task.urgency.badge."
                + urgency.toLowerCase(Locale.ROOT));
    }

    /** Expanded briefing line explaining the raid deadline carried by the quest or offer. */
    private Component urgencyDetail(TaskRow row) {
        String urgency = row.urgency();
        if (urgency == null || urgency.isBlank()) {
            return null;
        }
        if (row.urgent()) {
            return Component.translatable("pda.examplemod.task.urgency.urgent_detail");
        }
        if (row.snap() != null) {
            return Component.translatable("pda.examplemod.task.urgency.regular_detail",
                    Math.max(0, row.snap().raidsLeft()));
        }
        return Component.translatable("pda.examplemod.task.urgency.regular_offer_detail");
    }

    /** Display name of the issuing channel; an em dash when the snapshot has no faction. */
    private Component factionName(int factionIndex) {
        String factionId = ProjectYPdaCatalog.factionId(factionIndex);
        if (factionId.isEmpty()) {
            return Component.literal("—");
        }
        return Component.translatable(ProjectYPdaCatalog.factionNameKey(factionId));
    }

    private int predictedMoney(TaskRow row) {
        if (row.active() && row.snap() != null) {
            return PdaClient.predictedMoney(row.snap());
        }
        return com.example.examplemod.pda.OfferEconomy.moneyFor(
                row.baseMoney(), PdaClient.rating());
    }

    private static Component itemSummary(
            List<com.example.examplemod.network.SyncPdaRatingPacket.ItemView> items) {
        net.minecraft.network.chat.MutableComponent result = Component.empty();
        if (items != null) {
            for (com.example.examplemod.network.SyncPdaRatingPacket.ItemView item : items) {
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
        syncTaskSelection(rows);
        if (rows.isEmpty()) {
            return;
        }
        TaskRow row = rows.get(selectedTask);
        if (!row.active()) {
            PdaClient.requestStartTask(row.id());
            ProjectYUiSounds.confirm();
        } else if (canShowTaskMap(row)) {
            showMap();
            mapView.centerOn(row.snap().points().get(0));
            ProjectYUiSounds.click();
        }
    }

    private int clampContact(int index) {
        return Math.max(0, Math.min(ProjectYPdaPrototypeData.CONTACTS.size() - 1, index));
    }

    private int clampTask(int index, int size) {
        return Math.max(0, Math.min(Math.max(0, size - 1), index));
    }

    /** Keep the inspected quest selected when server snapshots insert or remove other rows. */
    private void syncTaskSelection(List<TaskRow> rows) {
        for (int index = 0; index < rows.size(); index++) {
            if (taskKey(rows.get(index)).equals(selectedTaskId)) {
                if (index != selectedTask) {
                    taskScroll = clampTaskScroll(taskScroll
                            + (index - selectedTask) * (TASK_CARD_HEIGHT + ROW_GAP), rows.size());
                }
                selectedTask = index;
                return;
            }
        }
        selectTask(clampTask(selectedTask, rows.size()), rows);
    }

    private String taskKey(TaskRow row) {
        return (row.active() ? "task:" : "offer:") + row.id();
    }

    private boolean selectTask(int index, List<TaskRow> rows) {
        selectedTask = clampTask(index, rows.size());
        String id = rows.isEmpty() ? "" : taskKey(rows.get(selectedTask));
        if (id.equals(selectedTaskId)) return false;
        selectedTaskId = id;
        taskDetailScroll = 0;
        taskDetailMaxScroll = 0;
        return true;
    }

    private void revealSelectedTask(int size) {
        int top = taskCardTop(selectedTask);
        if (top < TASK_LIST_TOP) {
            taskScroll -= TASK_LIST_TOP - top;
        } else if (top + TASK_CARD_HEIGHT > TASK_LIST_BOTTOM) {
            taskScroll += top + TASK_CARD_HEIGHT - TASK_LIST_BOTTOM;
        }
        taskScroll = clampTaskScroll(taskScroll, size);
    }

    private int taskCardTop(int index) {
        return TASK_LIST_TOP + index * (TASK_CARD_HEIGHT + ROW_GAP) - taskScroll;
    }

    private int taskCardAt(double mouseX, double mouseY, int size) {
        if (!inside(mouseX, mouseY, CONTENT_LEFT, TASK_LIST_TOP, TASK_LIST_RIGHT, TASK_LIST_BOTTOM)) return -1;
        int index = (int) ((mouseY - TASK_LIST_TOP + taskScroll) / (TASK_CARD_HEIGHT + ROW_GAP));
        return index >= 0 && index < size && mouseY < taskCardTop(index) + TASK_CARD_HEIGHT ? index : -1;
    }

    private int clampTaskScroll(int value, int size) {
        int viewport = TASK_LIST_BOTTOM - TASK_LIST_TOP;
        int content = size * (TASK_CARD_HEIGHT + ROW_GAP) - ROW_GAP;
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
        PdaScreenLayout layout = PdaScreenLayout.compute(width, height);
        layoutScale = layout.scale();
        originX = layout.originX();
        originY = layout.originY();
    }

    /**
     * In first person the 3D device scene draws the body and hands in the
     * margin around this rectangle, so the world stays visible there. The
     * rectangle itself is the device display and must stay opaque. Third
     * person keeps the familiar full-window wash because no held device is
     * rendered behind the interface.
     */
    private void drawDisplayBackdrop(GuiGraphics graphics) {
        if (!renderingDevice) {
            GlassTheme.drawBackdrop(graphics, width, height);
        }
        int left = Math.round(originX);
        int top = Math.round(originY);
        int right = Math.round(originX + PdaScreenLayout.DESIGN_WIDTH * layoutScale);
        int bottom = Math.round(originY + PdaScreenLayout.DESIGN_HEIGHT * layoutScale);
        graphics.fill(left, top, right, bottom, 0xFF070B0D);
    }

    private Vector3f designMouse() {
        return new Vector3f(cursor.x(), cursor.y(), 0);
    }

    @Override
    public void mouseMoved(double mouseX, double mouseY) {
        if (cursorCapture.active() && minecraft.isWindowActive()) {
            cursor.move(mouseX, mouseY, layoutScale);
            if (mapMode && mapView != null && !closing && PdaDeviceScene.ready()) {
                mapView.move(cursor.x(), cursor.y());
            }
        }
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            cursor.pressed(false);
            if (mapView != null) mapView.stopDrag();
        }
        return true;
    }

    private void syncCursorCapture() {
        if (minecraft.screen != this || !minecraft.isWindowActive() || minecraft.getOverlay() != null) {
            if (mapView != null) mapView.stopDrag();
            cursorCapture.close();
            cursor.suspend();
            return;
        }
        var window = minecraft.getWindow();
        if (cursorCapture.acquire(window.getWindow())) {
            double[] x = new double[1], y = new double[1];
            GLFW.glfwGetCursorPos(window.getWindow(), x, y);
            cursor.rebase(x[0] * width / window.getScreenWidth(), y[0] * height / window.getScreenHeight());
        }
    }

    /** Drawn in the UI capture: the glass projection and depth also apply to the pointer. */
    private void drawCursor(GuiGraphics graphics, ExtendedGuiGraphics modern, double x, double y) {
        if (!cursorCapture.active()) return;
        graphics.flush();
        graphics.pose().pushPose();
        try {
            // Keep the pointer above item/map layers within the display texture.
            graphics.pose().translate(x, y, 600);
            int color = closing || !PdaDeviceScene.ready() ? COLOR_DIM
                    : cursor.pressed() ? 0xFFFFC566 : COLOR_ACCENT;
            // A small, familiar arrow. Its tip is exactly the click position.
            modern.setColor(0xF0070B0D);
            drawCursorArrow(modern, 2.4F);
            modern.setColor(color);
            drawCursorArrow(modern, 1.2F);
        } finally {
            modern.setStrokeWidth(1);
            graphics.pose().popPose();
        }
    }

    private static void drawCursorArrow(ExtendedGuiGraphics modern, float width) {
        float half = width * .5F;
        modern.fillRoundRect(-half, -half, 5 + half, half, half);
        modern.fillRoundRect(-half, -half, half, 5 + half, half);
        modern.pose().pushPose();
        try {
            modern.pose().mulPose(com.mojang.math.Axis.ZP.rotationDegrees(45));
            modern.fillRoundRect(-half, -half, 8 + half, half, half);
        } finally {
            modern.pose().popPose();
        }
    }

    private static boolean inside(double x, double y, int left, int top,
                                  int right, int bottom) {
        return x >= left && x < right && y >= top && y < bottom;
    }

    private enum TaskFilter {
        ALL("pda.examplemod.journal.filter.all"),
        ACTIVE("pda.examplemod.journal.filter.active"),
        AVAILABLE("pda.examplemod.journal.filter.available");

        private final String labelKey;

        TaskFilter(String labelKey) {
            this.labelKey = labelKey;
        }

        boolean accepts(TaskRow row) {
            return this == ALL || row.active() == (this == ACTIVE);
        }
    }

    private enum Tab {
        RAID("pda.examplemod.nav.raid"),
        TASKS("pda.examplemod.nav.tasks"),
        CONTACTS("pda.examplemod.nav.contacts"),
        HISTORY("pda.examplemod.nav.history"),
        NOTES("pda.examplemod.nav.notes");

        private final String labelKey;

        Tab(String labelKey) {
            this.labelKey = labelKey;
        }
    }
}
