package com.example.examplemod.client;

import com.example.examplemod.pda.FactionReputationData;
import com.example.examplemod.pda.ContractCancellation;
import com.example.examplemod.pda.ContractRules;
import com.example.examplemod.pda.ProjectYPdaCatalog;
import com.example.examplemod.pda.QuestRewardTable;
import com.example.examplemod.pda.RaidArchiveStats;
import com.example.examplemod.pda.RaidAssignmentRules;
import com.example.examplemod.pda.RaidHistoryEntry;
import com.example.examplemod.pda.RaidSummary;
import com.example.examplemod.pda.RatingProgression;
import com.example.examplemod.extraction.StartRaidTierPacket;
import com.example.examplemod.world.RaidTier;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;
import org.joml.Vector3f;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Matte graphite PDA with the approved amber accent. Modern UI draws panels,
 * cards and vector symbols; gameplay data comes from the server snapshots.
 */
public final class ProjectYPdaScreen extends Screen {
    private static final int DESIGN_WIDTH = 960;
    private static final int DESIGN_HEIGHT = 540;

    private static final int SHELL_LEFT = PdaScreenLayout.DISPLAY_LEFT;
    private static final int SHELL_TOP = PdaScreenLayout.DISPLAY_TOP;
    private static final int SHELL_RIGHT = PdaScreenLayout.DISPLAY_RIGHT;
    private static final int SHELL_BOTTOM = PdaScreenLayout.DISPLAY_BOTTOM;

    private static final int CONTENT_LEFT = 52;
    private static final int CONTENT_RIGHT = 910;
    /**
     * Top edge of the single status row in the footer: rank badge, rating and balance sit on one
     * level, centred in the band between the y = 464 section edge and the shell bottom.
     */
    private static final int FOOTER_ROW_TOP = 478;
    private static final int RANK_BADGE_LEFT = CONTENT_LEFT;
    private static final int RANK_BADGE_TOP = FOOTER_ROW_TOP;
    private static final int RANK_BADGE_SIZE = 22;
    private static final int RANK_TEXT_LEFT = CONTENT_LEFT + 34;
    private static final int RATING_LEFT = CONTENT_LEFT + 146;
    private static final int CONTENT_TOP = 96;
    private static final int CONTENT_BOTTOM = 454;
    private static final int SECTION_TITLE_SIZE = 16;
    private static final int HINT_SIZE = 8;
    private static final int HINT_LABEL_GAP = 8;
    private static final int HINT_GROUP_GAP = 18;
    private static final int ACTION_TOP = 412;
    private static final int ACTION_BOTTOM = 454;
    private static final int MAP_CONTROLS_TOP = PdaMapView.TOP + 12;
    private static final int MAP_CONTROLS_BOTTOM = MAP_CONTROLS_TOP + 24;
    private static final int MAP_CONTROLS_RIGHT = PdaMapView.RIGHT - 12;
    private static final int MAP_LOCATE_LEFT = MAP_CONTROLS_RIGHT - 194;
    private static final int MAP_LOCATE_RIGHT = MAP_CONTROLS_RIGHT - 66;
    private static final int MAP_MINUS_LEFT = MAP_CONTROLS_RIGHT - 58;
    private static final int MAP_MINUS_RIGHT = MAP_CONTROLS_RIGHT - 32;
    private static final int MAP_PLUS_LEFT = MAP_CONTROLS_RIGHT - 26;

    // Contacts: four channel cards left, channel reputation and offers right.
    private static final int CONTACT_SPLIT_X = 356;
    private static final int CONTACT_LIST_TOP = CONTENT_TOP + 44;
    private static final int CONTACT_ROW_HEIGHT = 68;
    private static final int CONTACT_REP_LABEL_Y = CONTENT_TOP + 56;
    private static final int CONTACT_REP_BAR_TOP = CONTENT_TOP + 74;
    private static final int CONTACT_OFFERS_SURFACE_TOP = CONTENT_TOP + 90;
    private static final int CONTACT_OFFERS_HEADER_Y = CONTACT_OFFERS_SURFACE_TOP + 16;
    private static final int CONTACT_OFFERS_TOP = CONTENT_TOP + 130;
    private static final int CONTACT_OFFERS_BOTTOM = CONTENT_BOTTOM - 84;
    private static final int OFFER_ROW_HEIGHT = 48;
    /** Centered deployment cards; the launch control has its own compact hit area. */
    private static final int RAID_TIER_TOP = CONTENT_TOP + 48;
    private static final int RAID_TIER_WIDTH = 278;
    private static final int RAID_TIER_WIDE_WIDTH = 423;
    private static final int RAID_TIER_HEIGHT = 254;
    private static final int RAID_TIER_MAP_HEIGHT = 164;
    private static final int RAID_TIER_GAP = 12;
    private static final int RAID_DEPLOY_LEFT = CONTENT_RIGHT - 154;

    // Contract board filters sit above the card grid.
    private static final int TASK_FILTER_TOP = 97;
    private static final int TASK_FILTER_BOTTOM = 119;
    private static final int TASK_TIER_WIDTH = 50;
    private static final int TASK_FILTER_GAP = 8;
    /** Board rotation and local action status above the third card column. */
    private static final int REFRESH_TOP = 96;

    private static final int ROW_GAP = 6;

    // History: five lifetime metrics above full-width, self-contained raid cards.
    private static final int HISTORY_STATS_TOP = CONTENT_TOP + 34;
    private static final int HISTORY_STATS_BOTTOM = HISTORY_STATS_TOP + 52;
    private static final int HISTORY_BODY_TOP = HISTORY_STATS_BOTTOM + 12;
    private static final int HISTORY_BODY_BOTTOM = CONTENT_BOTTOM;
    private static final int HISTORY_ROW_HEIGHT = 58;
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

    /**
     * Tabs the navigation bar offers. Hidden tabs keep their layout, data and text
     * but are not drawn, hovered, clicked or reachable with the number keys.
     */
    private static final List<Tab> VISIBLE_TABS =
            Arrays.stream(Tab.values()).filter(Tab::visible).toList();

    // Approved amber PDA palette; inventory and HUD retain their own themes.
    private static final int COLOR_TEXT = 0xFFF0EEE6;
    private static final int COLOR_MUTED = 0xFFA9A99E;
    private static final int COLOR_DIM = 0xFF71776D;
    private static final int COLOR_ACCENT = 0xFFD6BD8C;
    private static final int COLOR_ACCENT_SOFT = 0xFF8E7B57;
    private static final int COLOR_DANGER = GlassTheme.DANGER;
    private static final int COLOR_LINE = 0xFF29322D;
    private static final int COLOR_CARD_BORDER = 0xFF29322D;
    private static final int COLOR_SECTION = 0xFF29322D;
    /** Hover barely lifts a row; selection clearly fills it and keeps the edge marker. */
    private static final int COLOR_ROW_HOVER = 0xFF171D18;
    private static final int COLOR_ROW_ACTIVE = 0xFF1D241C;
    private static final int COLOR_SURFACE = 0xFF0B100E;
    private static final int COLOR_SURFACE_ALT = 0xFF111815;
    private static final int COLOR_SURFACE_BORDER = 0xFF29322D;
    private static final int COLOR_TAB = 0xFF151E1A;

    private float layoutScale = 1.0F;
    private float originX;
    private float originY;
    private Tab activeTab = Tab.RAID;
    /** The map owns the whole display and is independent of the main PDA sections. */
    private boolean mapMode;
    private int selectedContact;
    private int selectedTask;
    private int selectedTier;
    /**
     * Visual board order shared by PDA openings: task ids, in the slots the
     * player last saw. An accepted offer keeps its card position instead of
     * jumping to the active section on top.
     */
    private static final List<String> TASK_ORDER = new ArrayList<>();
    private final PdaContractBoard.Scroll taskScroll = new PdaContractBoard.Scroll();
    private long taskScrollNanos;
    private boolean taskScrollbarDragging;
    private double taskScrollbarGrab;
    private String selectedTaskId = "";
    /** Accepted contract whose refusal waits for a second click, or empty. */
    private String refuseArmedId = "";
    private TaskFilter taskFilter = TaskFilter.ALL;
    private RaidTier taskTier = RaidTier.SOUTH;
    private PdaMapView mapView;
    private int contactOffersScroll;
    private int notesSection;
    private int notesFaction;
    private int notesScroll;
    private int notificationScroll;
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
        if (mapView == null) mapView = new PdaMapView();
        if (mapMode) mapView.tick();
        PdaClient.requestBoardSync();
        HubClient.refresh();
        RaidHistoryClient.requestSync();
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
            if (activeTab == Tab.HISTORY) RaidHistoryClient.requestSync();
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
                    drawNavigation(graphics, modern, designMouseX, designMouseY);
                    switch (activeTab) {
                        case CONTACTS -> drawContacts(graphics, modern, designMouseX, designMouseY);
                        case TASKS -> drawTasks(graphics, modern, designMouseX, designMouseY);
                        case RAID -> drawRaid(graphics, modern, designMouseX, designMouseY);
                        case HISTORY -> drawHistory(graphics, modern, designMouseX, designMouseY);
                        case NOTIFICATIONS -> drawNotifications(graphics, modern);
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
            if (assignmentPanelClick(x, y)) {
                return true;
            } else if (inside(x, y, MAP_LOCATE_LEFT, MAP_CONTROLS_TOP, MAP_LOCATE_RIGHT, MAP_CONTROLS_BOTTOM)) {
                mapView.followPlayer();
                ProjectYUiSounds.click();
            } else if (inside(x, y, MAP_MINUS_LEFT, MAP_CONTROLS_TOP, MAP_MINUS_RIGHT, MAP_CONTROLS_BOTTOM)) {
                mapView.zoom(-1, (PdaMapView.LEFT + PdaMapView.RIGHT) * .5, (PdaMapView.TOP + PdaMapView.BOTTOM) * .5);
            } else if (inside(x, y, MAP_PLUS_LEFT, MAP_CONTROLS_TOP, MAP_CONTROLS_RIGHT, MAP_CONTROLS_BOTTOM)) {
                mapView.zoom(1, (PdaMapView.LEFT + PdaMapView.RIGHT) * .5, (PdaMapView.TOP + PdaMapView.BOTTOM) * .5);
            } else if (inside(x, y, PdaMapView.LEFT, PdaMapView.TOP, PdaMapView.RIGHT, PdaMapView.BOTTOM)) {
                if (mapView.clickEvent(x, y)) ProjectYUiSounds.click();
                else mapView.startDrag((float) x, (float) y);
            }
            return true;
        }

        Tab clickedTab = tabAt(x, y);
        if (clickedTab != null) {
            setActiveTab(clickedTab);
            return true;
        }

        if (activeTab == Tab.HISTORY) {
            List<RaidHistoryEntry> entries = RaidHistoryClient.entries();
            for (int row = 0; row < entries.size(); row++) {
                int top = HISTORY_BODY_TOP + row * historyListStride() - RaidHistoryClient.listScroll();
                int bottom = top + HISTORY_ROW_HEIGHT;
                if (bottom > HISTORY_BODY_TOP && top < HISTORY_BODY_BOTTOM
                        && inside(x, y, CONTENT_LEFT, Math.max(top, HISTORY_BODY_TOP),
                        HISTORY_LIST_RIGHT, Math.min(bottom, HISTORY_BODY_BOTTOM))) {
                    ProjectYUiSounds.click();
                    RaidHistoryClient.select(row);
                    return true;
                }
            }
            return true;
        }

        if (activeTab == Tab.CONTACTS) {
            if (inside(x, y, CONTACT_SPLIT_X + 28, ACTION_TOP, CONTENT_RIGHT, ACTION_BOTTOM)) {
                if (!HubClient.current.isEmpty() && x >= CONTENT_RIGHT - 142) {
                    if (!HubClient.pending() && HubClient.unavailable.isEmpty()) HubClient.travel(-1);
                } else {
                    visitSelectedHub();
                }
                return true;
            }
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
            List<TaskRow> allRows = allTaskRows();
            List<TaskRow> tierRows = taskRowsForTier(allRows);
            for (RaidTier tier : RaidTier.values()) {
                int left = taskTierLeft(tier);
                if (inside(x, y, left, TASK_FILTER_TOP, left + TASK_TIER_WIDTH, TASK_FILTER_BOTTOM)) {
                    if (taskTier != tier) {
                        taskTier = tier;
                        resetTaskView();
                    }
                    return true;
                }
            }
            int left = taskStatusFiltersLeft();
            for (TaskFilter filter : TaskFilter.values()) {
                int right = left + taskFilterWidth(taskFilterLabel(filter, tierRows));
                if (inside(x, y, left, TASK_FILTER_TOP, right, TASK_FILTER_BOTTOM)) {
                    if (taskFilter != filter) {
                        taskFilter = filter;
                        resetTaskView();
                    }
                    return true;
                }
                left = right + TASK_FILTER_GAP;
            }
            List<TaskRow> rows = tierRows.stream().filter(taskFilter::accepts).toList();
            syncTaskSelection(rows);
            if (PdaContractBoard.maxScroll(rows.size()) > 0 && inside(x, y,
                    PdaContractBoard.SCROLLBAR_X - 5, PdaContractBoard.TOP,
                    PdaContractBoard.SCROLLBAR_X + 5, PdaContractBoard.BOTTOM)) {
                double thumbTop = PdaContractBoard.thumbTop(taskScroll.current(), rows.size());
                double thumbHeight = PdaContractBoard.thumbHeight(rows.size());
                taskScroll.stop();
                taskScrollbarGrab = y >= thumbTop && y < thumbTop + thumbHeight ? y - thumbTop : thumbHeight / 2;
                taskScrollbarDragging = true;
                taskScroll.dragThumb(y, taskScrollbarGrab, rows.size());
                return true;
            }
            int task = PdaContractBoard.at(x, y, taskScroll.current(), rows.size());
            if (task >= 0) {
                selectTask(task, rows);
                if (rows.get(task).active() && !objectiveComplete(rows.get(task))
                        && PdaContractBoard.refuseAt(x, y, taskScroll.current(), rows.size())) {
                    toggleRefusal(rows.get(task));
                } else if (!rows.get(task).active()
                        && PdaContractBoard.rerollAt(x, y, taskScroll.current(), rows.size())) {
                    if (PdaClient.canRefreshOffer(rows.get(task).id())) {
                        PdaClient.requestRefreshOffer(rows.get(task).id());
                        ProjectYUiSounds.click();
                    }
                } else if (PdaContractBoard.primaryActionAt(x, y, taskScroll.current(), rows.size(),
                        rows.get(task).active()
                                ? objectiveComplete(rows.get(task)) ? 0 : PdaContractBoard.REFUSE_WIDTH
                                : PdaContractBoard.REROLL_WIDTH)
                        && (!rows.get(task).active() || canSubmitContract(rows.get(task)) || canShowTaskMap(rows.get(task)))) {
                    refuseArmedId = "";
                    activateSelectedTask();
                } else {
                    refuseArmedId = "";
                    taskScroll.stop();
                    ProjectYUiSounds.click();
                }
            }

        } else if (activeTab == Tab.RAID) {
            int tier = raidTierAt(x, y);
            if (tier >= 0) {
                if (tier != selectedTier) {
                    selectedTier = tier;
                    ProjectYUiSounds.click();
                }
            } else if (inside(x, y, RAID_DEPLOY_LEFT, ACTION_TOP, CONTENT_RIGHT, ACTION_BOTTOM)) {
                deployToRaid();
            } }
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
        if (keyCode >= GLFW.GLFW_KEY_1 && keyCode < GLFW.GLFW_KEY_1 + VISIBLE_TABS.size()) {
            setActiveTab(VISIBLE_TABS.get(keyCode - GLFW.GLFW_KEY_1));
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
        if (keyCode == GLFW.GLFW_KEY_ENTER && activeTab == Tab.CONTACTS) {
            visitSelectedHub();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_LEFT || keyCode == GLFW.GLFW_KEY_RIGHT) {
            int direction = keyCode == GLFW.GLFW_KEY_RIGHT ? 1 : -1;
            int current = Math.max(0, VISIBLE_TABS.indexOf(activeTab));
            setActiveTab(VISIBLE_TABS.get(Math.floorMod(current + direction, VISIBLE_TABS.size())));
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
                selectedTier = Math.floorMod(selectedTier + direction, RaidTier.values().length);
                ProjectYUiSounds.click();
                return true;
            }
            if (activeTab == Tab.HISTORY) {
                List<RaidHistoryEntry> entries = RaidHistoryClient.entries();
                if (!entries.isEmpty()) {
                    RaidHistoryClient.select(RaidHistoryClient.selected() + direction);
                    revealSelectedHistory(entries.size());
                }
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
        if (activeTab == Tab.NOTIFICATIONS && delta != 0.0D) {
            if (inside(mouse.x, mouse.y, CONTENT_LEFT, CONTENT_TOP + 40, CONTENT_RIGHT, CONTENT_BOTTOM)) {
                notificationScroll = Math.max(0, Math.min(notificationMaxScroll(),
                        notificationScroll - (int) Math.signum(delta) * 36));
            }
            return true;
        }
        if (activeTab == Tab.CONTACTS && delta != 0.0D
                && inside(mouse.x, mouse.y, CONTACT_SPLIT_X + 16,
                CONTACT_OFFERS_TOP, CONTENT_RIGHT, contactOffersBottom())) {
            contactOffersScroll = clampContactOffersScroll(contactOffersScroll
                    - (int) Math.signum(delta) * 28);
            return true;
        }
        if (activeTab == Tab.HISTORY && delta != 0.0D) {
            int step = (int) -Math.signum(delta) * historyListStride();
            if (inside(mouse.x, mouse.y, CONTENT_LEFT, HISTORY_BODY_TOP,
                    HISTORY_LIST_RIGHT, HISTORY_BODY_BOTTOM)) {
                int maxScroll = historyListMaxScroll(RaidHistoryClient.entries().size());
                RaidHistoryClient.setListScroll(Math.max(0,
                        Math.min(RaidHistoryClient.listScroll() + step, maxScroll)));
            }
            return true;
        }
        if (activeTab == Tab.NOTES && delta != 0.0D
                && inside(mouse.x, mouse.y, NOTES_BODY_LEFT, NOTES_BODY_TOP,
                NOTES_BODY_RIGHT, NOTES_BODY_BOTTOM)) {
            notesScroll = clampNotesScroll(notesScroll - (int) Math.signum(delta) * 28);
            return true;
        }
        if (activeTab == Tab.TASKS && delta != 0.0D) {
            if (!taskScrollbarDragging && inside(mouse.x, mouse.y, CONTENT_LEFT, PdaContractBoard.TOP,
                    PdaContractBoard.SCROLLBAR_X + 5, PdaContractBoard.BOTTOM)) {
                taskScroll.moveBy(-delta * 60, taskRows().size());
            }
            return true;
        }

        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    /** Single entry point for tab switches; marks the journal read on History. */
    private void setActiveTab(Tab tab) {
        taskScrollbarDragging = false;
        taskScrollNanos = 0;
        refuseArmedId = "";
        if (mapView != null) mapView.stopDrag();
        if (activeTab != tab) {
            ProjectYUiSounds.pdaTab();
        }
        activeTab = tab;
        if (tab == Tab.NOTIFICATIONS) TaskNotificationClient.markHistoryRead();
        if (tab == Tab.HISTORY) {
            RaidHistoryClient.onOpen();
        }
    }

    private void showMap() {
        if (closing || mapMode) return;
        mapMode = true;
        taskScrollbarDragging = false;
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
        if (mapView != null) {
            mapView.close();
            mapView = null;
        }
    }

    // ---- chrome ----

    /** Quiet glass chrome leaves the actual content as the visual focus. */
    private void drawPdaBody(ExtendedGuiGraphics modern) {
        modern.setColor(COLOR_SURFACE);
        modern.fillRoundRect(SHELL_LEFT, SHELL_TOP, SHELL_RIGHT, SHELL_BOTTOM, 6);
        strokePanel(modern, SHELL_LEFT, SHELL_TOP, SHELL_RIGHT, SHELL_BOTTOM, 6, COLOR_SURFACE_BORDER);
        drawSectionEdge(modern, SHELL_LEFT + 1, SHELL_RIGHT - 1, 85);
        drawSectionEdge(modern, SHELL_LEFT + 1, SHELL_RIGHT - 1, 464);
    }

    /** Boundaries of navigation, data groups and rewards in the approved PDA design. */
    private void drawSectionEdge(ExtendedGuiGraphics modern, float left, float right, float y) {
        modern.setColor(COLOR_SECTION);
        modern.fillRoundRect(left, y, right, y + .5F, .25F);
    }

    private void drawSurface(ExtendedGuiGraphics modern, int left, int top,
                             int right, int bottom, boolean alternate) {
        modern.setColor(alternate ? COLOR_SURFACE_ALT : COLOR_SURFACE);
        modern.fillRoundRect(left, top, right, bottom, 5);
    }
    /** Consistent thin, inset outlines leave space for the rounded silhouette. */
    private void strokePanel(ExtendedGuiGraphics modern, float left, float top,
                             float right, float bottom, float radius, int color) {
        modern.setColor(color);
        modern.setStrokeWidth(.65F);
        modern.strokeRoundRect(left + .5F, top + .5F, right - .5F, bottom - .5F, radius);
        modern.setStrokeWidth(1);
    }

    private void drawHeader(GuiGraphics graphics, ExtendedGuiGraphics modern) {
        drawTextRight(graphics, Component.literal(currentClock()), CONTENT_RIGHT, 57, COLOR_MUTED, 10);
    }

    /** Real character-rating progress. */
    private void drawRatingMeter(ExtendedGuiGraphics modern, int left, int right, int top, int rating) {
        drawRatingMeter(modern, left, right, top, rating, RatingProgression.MAX_RATING);
    }

    /**
     * Shared reputation meter for the character rating and per-channel reputation:
     * fill from the left with a marker at the current value.
     */
    private void drawRatingMeter(ExtendedGuiGraphics modern, int left, int right, int top,
                                 int value, int max) {
        int limit = Math.max(1, max);
        int clamped = Math.max(0, Math.min(limit, value));
        float filledWidth = (right - left) * (clamped / (float) limit);
        modern.setColor(0xFF29322D);
        modern.fillRoundRect(left, top, right, top + 4, 2);
        if (clamped > 0) {
            modern.setColor(COLOR_ACCENT);
            modern.fillRoundRect(left, top, left + filledWidth, top + 4,
                    Math.min(2, filledWidth / 2));
            float markerX = Math.max(left + 2, Math.min(right - 2, left + filledWidth));
            modern.fillCircle(markerX, top + 2, 2);
        }
    }

    /** Top navigation shares its exact geometry with pointer hit testing. */
    private void drawNavigation(GuiGraphics graphics, ExtendedGuiGraphics modern, double mouseX, double mouseY) {
        for (int index = 0; index < VISIBLE_TABS.size(); index++) {
            Tab tab = VISIBLE_TABS.get(index);
            int left = navLeft(index), right = left + 98;
            boolean selected = activeTab == tab;
            boolean hovered = inside(mouseX, mouseY, left, 46, right, 78);
            if (selected || hovered) {
                modern.setColor(selected ? COLOR_ROW_ACTIVE : COLOR_ROW_HOVER);
                modern.fillRoundRect(left + 2, 48, right - 2, 76, 4);
            }
            drawControlText(graphics, Component.translatable(tab.labelKey), left, 46, right, 78,
                    selected || hovered ? COLOR_TEXT : COLOR_MUTED, 11);
            if (selected) {
                modern.setColor(COLOR_ACCENT);
                modern.fillRoundRect(left + 12, 77.5F, right - 12, 79.5F, 1);
            }
            if ((tab == Tab.HISTORY && RaidHistoryClient.unseenCount() > 0)
                    || (tab == Tab.NOTIFICATIONS && TaskNotificationClient.unreadCount() > 0)) {
                modern.setColor(COLOR_ACCENT);
                modern.fillCircle(right - 10, 55, 2.2F);
            }
        }
    }

    private void drawFooter(GuiGraphics graphics, ExtendedGuiGraphics modern) {
        PdaRankIcons.draw(graphics, PdaClient.rank(), RANK_BADGE_LEFT, RANK_BADGE_TOP, RANK_BADGE_SIZE);
        drawText(graphics, Component.translatable(PdaClient.rank().titleKey()), RANK_TEXT_LEFT,
                FOOTER_ROW_TOP - 1, COLOR_TEXT, 10);
        drawText(graphics, formatMoney(PdaClient.rating()) + " / " + formatMoney(RatingProgression.MAX_RATING),
                RANK_TEXT_LEFT, FOOTER_ROW_TOP + 13, COLOR_MUTED, 8);
        drawRatingMeter(modern, RATING_LEFT, RATING_LEFT + 220, FOOTER_ROW_TOP + 9, PdaClient.rating());
        modern.setColor(COLOR_SECTION);
        modern.fillRoundRect(CONTENT_RIGHT - 150, FOOTER_ROW_TOP,
                CONTENT_RIGHT - 149.35F, FOOTER_ROW_TOP + 23, .3F);
        drawTextRight(graphics, Component.translatable("pda.examplemod.journal.balance"),
                CONTENT_RIGHT, FOOTER_ROW_TOP - 1, COLOR_MUTED, 8);
        drawTextRight(graphics, Component.translatable("pda.examplemod.task.money", formatMoney(PdaClient.roubles())),
                CONTENT_RIGHT, FOOTER_ROW_TOP + 12, COLOR_TEXT, 11);
    }

    private record ControlHint(String key, String label) {}

    private static ControlHint controlHint(String key, String action) {
        return new ControlHint(hintKey(key),
                Component.translatable("pda.examplemod.control." + action).getString());
    }

    private int keyHintWidth(ControlHint hint) {
        return textWidth(hint.key(), HINT_SIZE) + HINT_LABEL_GAP + textWidth(hint.label(), HINT_SIZE);
    }

    private int hintRowWidth(List<ControlHint> hints) {
        return hints.stream().mapToInt(this::keyHintWidth).sum() + (hints.size() - 1) * HINT_GROUP_GAP;
    }

    /** Measure and draw the same groups, on one baseline inside the caller's bounds. */
    private void drawHintRow(GuiGraphics graphics, List<ControlHint> hints,
                             int left, int top, int right, int bottom) {
        float scale = Math.min(1.0F, (right - left) / (float) Math.max(1, hintRowWidth(hints)));
        graphics.pose().pushPose();
        graphics.pose().translate(left, top + (bottom - top - HINT_SIZE * scale) * .5F, 0);
        graphics.pose().scale(scale, scale, 1);
        float x = 0;
        for (int index = 0; index < hints.size(); index++) {
            ControlHint hint = hints.get(index);
            // The close action stays at the right edge, including custom key bindings.
            if (index == hints.size() - 1) x = (right - left) / scale - keyHintWidth(hint);
            drawText(graphics, hint.key(), x, 0, COLOR_ACCENT, HINT_SIZE);
            drawText(graphics, hint.label(), x + textWidth(hint.key(), HINT_SIZE) + HINT_LABEL_GAP,
                    0, COLOR_MUTED, HINT_SIZE);
            x += keyHintWidth(hint) + HINT_GROUP_GAP;
        }
        graphics.pose().popPose();
    }

    private static String hintKey(String key) {
        return switch (key) {
            case "wheel" -> Component.translatable("pda.examplemod.control.wheel").getString();
            case "LMB" -> Component.translatable("pda.examplemod.control.lmb").getString();
            default -> key;
        };
    }

    private void drawMap(GuiGraphics graphics, ExtendedGuiGraphics modern, double mouseX, double mouseY) {
        var assignments = raidAssignments();
        enableDesignScissor(graphics, PdaMapView.LEFT, PdaMapView.TOP, PdaMapView.RIGHT, PdaMapView.BOTTOM);
        try {
            mapView.draw(graphics, modern, mouseX, mouseY, assignmentBounds(assignments.size()));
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
                drawRaidAssignments(graphics, modern, mouseX, mouseY, assignments);

                String status = mapView.status().getString();
                int statusLeft = PdaMapView.LEFT + 44;
                int statusRight = Math.min(MAP_LOCATE_LEFT - 12, statusLeft + textWidth(status, 8) + 20);
                modern.setColor(0xED0B100E);
                modern.fillRoundRect(statusLeft, MAP_CONTROLS_TOP, statusRight, MAP_CONTROLS_BOTTOM, 4);
                drawTextTruncated(graphics, status, statusLeft + 10, statusRight - 10,
                        MAP_CONTROLS_TOP + 8, COLOR_TEXT, 8);

                String closeKey = PdaClient.closeKeyHint(true);
                List<ControlHint> hints = List.of(controlHint("LMB", "pan"),
                        controlHint("wheel", "zoom"), controlHint(closeKey, "close"));
                int hintsRight = PdaMapView.RIGHT - 24;
                int hintsLeft = Math.max(PdaMapView.LEFT + 20, hintsRight - hintRowWidth(hints));
                int hintsTop = PdaMapView.BOTTOM - 36;
                int hintsBottom = PdaMapView.BOTTOM - 8;
                modern.setColor(0xED0B100E);
                modern.fillRoundRect(hintsLeft - 12, hintsTop, PdaMapView.RIGHT - 12, hintsBottom, 4);
                drawHintRow(graphics, hints, hintsLeft, hintsTop, hintsRight, hintsBottom);
                modern.setColor(COLOR_SURFACE_BORDER);
                modern.strokeRoundRect(PdaMapView.LEFT, PdaMapView.TOP, PdaMapView.RIGHT, PdaMapView.BOTTOM, 4);
            } finally { graphics.pose().popPose(); }
        } finally { graphics.disableScissor(); }
    }

    private void drawMapButton(GuiGraphics graphics, ExtendedGuiGraphics modern, int left, int right,
                               Component label, boolean selected, double mouseX, double mouseY) {
        boolean hovered = inside(mouseX, mouseY, left, MAP_CONTROLS_TOP, right, MAP_CONTROLS_BOTTOM);
        drawFlatRow(modern, graphics, left, MAP_CONTROLS_TOP, right, MAP_CONTROLS_BOTTOM, selected, hovered);
        drawControlText(graphics, label, left + 4, MAP_CONTROLS_TOP, right - 4, MAP_CONTROLS_BOTTOM,
                selected || hovered ? COLOR_ACCENT : COLOR_TEXT, 9);
    }

    private List<com.example.examplemod.network.SyncPdaRatingPacket.TaskSnapshot> raidAssignments() {
        return PdaClient.activeTasks().stream().filter(task -> "RAID".equals(task.urgency())).toList();
    }

    private int assignmentRowHeight(int count) {
        return Math.min(38, Math.max(20, (PdaMapView.BOTTOM - PdaMapView.TOP - 130) / Math.max(1, count)));
    }

    private PdaEventMap.Bounds assignmentBounds(int count) {
        if (count == 0) return null;
        int top = PdaMapView.TOP + 46;
        return new PdaEventMap.Bounds(PdaMapView.RIGHT - 284, top, PdaMapView.RIGHT - 12,
                top + 40 + count * assignmentRowHeight(count));
    }

    private boolean assignmentPanelClick(double x, double y) {
        var tasks = raidAssignments();
        var bounds = assignmentBounds(tasks.size());
        if (bounds == null || !bounds.contains(x, y)) return false;
        int top = (int) bounds.top();
        int stride = assignmentRowHeight(tasks.size());
        int index = (int) ((y - top - 30) / stride);
        if (y >= top + 30 && index >= 0 && index < tasks.size() && !tasks.get(index).points().isEmpty()) {
            mapView.centerOn(tasks.get(index).points().get(0));
            ProjectYUiSounds.click();
        }
        return true;
    }

    private void drawRaidAssignments(GuiGraphics graphics, ExtendedGuiGraphics modern, double mouseX, double mouseY,
                                     List<com.example.examplemod.network.SyncPdaRatingPacket.TaskSnapshot> tasks) {
        var bounds = assignmentBounds(tasks.size());
        if (bounds == null) return;
        int left = (int) bounds.left(), right = (int) bounds.right(), top = (int) bounds.top();
        int stride = assignmentRowHeight(tasks.size());
        int bottom = (int) bounds.bottom();
        int completed = (int) tasks.stream().filter(task -> task.required() > 0 && task.progress() >= task.required()).count();
        modern.setColor(0xED0B100E);
        modern.fillRoundRect(left, top, right, bottom, 4);
        strokePanel(modern, left, top, right, bottom, 4, COLOR_SURFACE_BORDER);
        drawText(graphics, Component.translatable("pda.examplemod.assignments.title", completed, tasks.size()),
                left + 12, top + 10, COLOR_TEXT, 10);
        for (int index = 0; index < tasks.size(); index++) {
            var task = tasks.get(index);
            int y = top + 30 + index * stride;
            boolean done = task.required() > 0 && task.progress() >= task.required();
            boolean hovered = inside(mouseX, mouseY, left + 6, y - 2, right - 6, y + stride - 2);
            if (hovered && !task.points().isEmpty()) {
                modern.setColor(COLOR_ROW_HOVER);
                modern.fillRoundRect(left + 6, y - 2, right - 6, y + stride - 2, 3);
            }
            modern.setColor(done ? COLOR_ACCENT_SOFT : COLOR_LINE);
            modern.strokeRoundRect(left + 12, y + 1, left + 24, y + 13, 2);
            if (done) PdaGlyphs.draw(modern, PdaGlyphs.Icon.CHECK, left + 12, y + 1, 12, COLOR_ACCENT);
            var type = ProjectYPdaCatalog.typeOf(task.type());
            drawTextTruncated(graphics, Component.translatable(ProjectYPdaCatalog.titleKey(type)).getString(),
                    left + 33, right - 12, y + 2, done ? COLOR_MUTED : COLOR_TEXT, 8);
            if (stride >= 30) {
                drawText(graphics, Component.translatable("pda.examplemod.assignments.progress",
                        task.progress(), task.required()), left + 33, y + 15, COLOR_DIM, 7);
            }
        }
        int base = RaidAssignmentRules.ratingDelta(completed, tasks.size());
        int delta = RatingProgression.workDelta(PdaClient.rating(), base, tasks.get(0).tier());
        drawText(graphics, Component.translatable("pda.examplemod.assignments.rating_on_exit",
                NotificationPresentation.signedNumber(delta)), left + 12, bottom - 12, COLOR_MUTED, 7);
    }

    // ---- contacts ----

    private void drawContacts(GuiGraphics graphics, ExtendedGuiGraphics modern,
                              double mouseX, double mouseY) {
        drawText(graphics, Component.translatable("pda.examplemod.contacts.title"),
                CONTENT_LEFT, CONTENT_TOP + 4, COLOR_TEXT, SECTION_TITLE_SIZE);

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
            drawTextTruncated(graphics, contact.name().getString(), CONTENT_LEFT + 48,
                    CONTACT_SPLIT_X - 24, top + 18, COLOR_TEXT, 10);
            drawTextTruncated(graphics, contact.role().getString(), CONTENT_LEFT + 48,
                    CONTACT_SPLIT_X - 24, top + 40, COLOR_MUTED, 8);
        }

        ProjectYPdaPrototypeData.Contact contact =
                ProjectYPdaPrototypeData.CONTACTS.get(clampContact(selectedContact));
        int left = CONTACT_SPLIT_X + 16;
        int right = CONTENT_RIGHT;
        modern.setColor(COLOR_SECTION);
        modern.fillRoundRect(CONTACT_SPLIT_X, CONTENT_TOP, CONTACT_SPLIT_X + .65F, CONTENT_BOTTOM, .3F);
        drawSectionEdge(modern, left, right, CONTACT_OFFERS_SURFACE_TOP);

        drawTextTruncated(graphics, contact.name().getString(), left + 12,
                right - 12, CONTENT_TOP + 10, COLOR_TEXT, 16);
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
            int offersBottom = contactOffersBottom();
            contactOffersScroll = clampContactOffersScroll(contactOffersScroll);
            enableDesignScissor(graphics, left + 10, CONTACT_OFFERS_TOP,
                    right - 10, offersBottom);
            try {
                for (int index = 0; index < contactOffers.size(); index++) {
                    var offer = contactOffers.get(index);
                    int offerY = CONTACT_OFFERS_TOP + index * (OFFER_ROW_HEIGHT + ROW_GAP)
                            - contactOffersScroll;
                    if (offerY + OFFER_ROW_HEIGHT <= CONTACT_OFFERS_TOP
                            || offerY >= offersBottom) {
                        continue;
                    }
                    drawFlatRow(modern, graphics, left + 12, offerY, right - 16,
                            offerY + OFFER_ROW_HEIGHT, false, false);
                    ProjectYPdaCatalog.Type offerType = ProjectYPdaCatalog.typeOf(offer.type());
                    Component title = com.example.examplemod.pda.ContractRules.isContract(offerType)
                            ? ContractText.title(offerType, new com.example.examplemod.pda.ContractRules.Objective(
                                    offer.contractTarget(), offer.required()))
                            : Component.translatable(ProjectYPdaCatalog.titleKey(offerType));
                    drawTextTruncated(graphics, (ContractRules.isContract(offerType) ? "T" + offer.tier() + " · " : "")
                                    + title.getString(), left + 24,
                            right - 28, offerY + 9, COLOR_TEXT, 8);
                    var reward = Component.translatable("pda.examplemod.task.reward_scaled",
                            RatingProgression.workDelta(PdaClient.rating(), offer.ratingReward(), offer.tier()),
                            formatMoney(PdaClient.predictedMoney(offer)));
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
            drawScrollbar(modern, right - 6, CONTACT_OFFERS_TOP, offersBottom,
                    contactOffersScroll, contactOffersMaxScroll(contactOffers.size()));
        }
        boolean visitsEnabled = com.example.examplemod.hub.HubTravelRules.VISITS_ENABLED;
        if (!visitsEnabled && HubClient.current.isEmpty()) return;
        var hub = com.example.examplemod.hub.FactionHubs.forFaction(factionIndex);
        if (visitsEnabled) drawTextTruncated(graphics, Component.translatable(hub == null ? "hub.examplemod.no_hub" : hub.title()).getString(),
                left + 12, right - 12, CONTENT_BOTTOM - 72, COLOR_MUTED, 8);
        String status = !HubClient.message.isEmpty() ? HubClient.message : HubClient.unavailable;
        if (!status.isEmpty()) drawTextTruncated(graphics, Component.translatable(status).getString(),
                left + 12, right - 12, CONTENT_BOTTOM - 55, COLOR_MUTED, 7);
        int visitRight = HubClient.current.isEmpty() ? right : right - 150;
        boolean here = hub != null && hub.id().equals(HubClient.current);
        boolean enabled = hub != null && !here && HubClient.unavailable.isEmpty() && !HubClient.pending();
        if (visitsEnabled && hub != null) drawActionButton(modern, graphics, left + 12, ACTION_TOP, visitRight, ACTION_BOTTOM,
                inside(mouseX, mouseY, left + 12, ACTION_TOP, visitRight, ACTION_BOTTOM), enabled, false,
                Component.translatable(HubClient.pending() ? "hub.examplemod.loading" : here ? "hub.examplemod.here" : "hub.examplemod.visit"),
                null, COLOR_ACCENT, ActionGlyph.PLAY);
        if (!HubClient.current.isEmpty()) drawActionButton(modern, graphics, right - 142, ACTION_TOP, right, ACTION_BOTTOM,
                inside(mouseX, mouseY, right - 142, ACTION_TOP, right, ACTION_BOTTOM),
                HubClient.unavailable.isEmpty() && !HubClient.pending(), false,
                Component.translatable("hub.examplemod.return"), null, COLOR_ACCENT, null);
    }

    private void visitSelectedHub() {
        if (!com.example.examplemod.hub.HubTravelRules.VISITS_ENABLED) return;
        var contact = ProjectYPdaPrototypeData.CONTACTS.get(clampContact(selectedContact));
        var hub = com.example.examplemod.hub.FactionHubs.forFaction(contact.factionIndex());
        if (hub != null && !hub.id().equals(HubClient.current) && HubClient.unavailable.isEmpty() && !HubClient.pending()) {
            HubClient.travel(contact.factionIndex());
            ProjectYUiSounds.click();
        }
    }

    /** Physical faction representatives open the same authoritative contact board. */
    public void showHubContact(int faction) {
        mapMode = false;
        selectedContact = clampContact(faction);
        setActiveTab(Tab.CONTACTS);
    }

    private int contactOffersBottom() {
        return (com.example.examplemod.hub.HubTravelRules.VISITS_ENABLED || !HubClient.current.isEmpty())
                ? CONTACT_OFFERS_BOTTOM : CONTENT_BOTTOM;
    }

    private int contactOffersMaxScroll(int size) {
        return Math.max(0, size * (OFFER_ROW_HEIGHT + ROW_GAP) - ROW_GAP
                - (contactOffersBottom() - CONTACT_OFFERS_TOP));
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
                           com.example.examplemod.network.SyncPdaRatingPacket.TaskSnapshot snap,
                           com.example.examplemod.pda.ContractRules.Objective objective) {
        static TaskRow ofActive(com.example.examplemod.network.SyncPdaRatingPacket.TaskSnapshot task) {
            return new TaskRow(task.taskId(), true, task.type(), task.factionIndex(), task.tier(),
                    task.baseMoney(), task.ratingReward(), task.items(), task.urgency(), task,
                    new com.example.examplemod.pda.ContractRules.Objective(task.contractTarget(), task.required()));
        }

        static TaskRow ofOffer(com.example.examplemod.network.SyncPdaRatingPacket.OfferSnapshot offer) {
            return new TaskRow(offer.offerId(), false, offer.type(), offer.factionIndex(), offer.tier(),
                    offer.baseMoney(), offer.ratingReward(), offer.items(), offer.urgency(), null,
                    new com.example.examplemod.pda.ContractRules.Objective(offer.contractTarget(), offer.required()));
        }

        boolean urgent() {
            return "URGENT".equals(urgency);
        }

        Component title() {
            ProjectYPdaCatalog.Type type = ProjectYPdaCatalog.typeOf(typeName);
            if (com.example.examplemod.pda.ContractRules.isContract(type)) return ContractText.title(type, objective);
            return Component.translatable(type == null
                    ? "pda.examplemod.task.unknown.title" : ProjectYPdaCatalog.titleKey(type));
        }

        Component description() {
            ProjectYPdaCatalog.Type type = ProjectYPdaCatalog.typeOf(typeName);
            if (ContractRules.isContract(type)) {
                if (tier >= 2) {
                    String key;
                    if (type == ProjectYPdaCatalog.Type.CONTRACT_ELITE_HUNT) {
                        key = "pda.examplemod.contract.svalka.elite";
                    } else if (type == ProjectYPdaCatalog.Type.CONTRACT_HOTZONE_CASE) {
                        key = "pda.examplemod.contract.svalka.case";
                    } else if (ContractRules.isKill(type)) {
                        key = "pda.examplemod.contract.svalka.hunt";
                    } else {
                        key = "pda.examplemod.contract.svalka.cargo";
                    }
                    return Component.translatable(key, objective.required(), ContractText.target(type, objective));
                }
                return ContractText.description(type, objective);
            }
            return Component.translatable(type == null
                    ? "pda.examplemod.task.unknown.description" : ProjectYPdaCatalog.descriptionKey(type));
        }
    }

    private List<TaskRow> allTaskRows() {
        List<TaskRow> rows = new java.util.ArrayList<>();
        for (com.example.examplemod.network.SyncPdaRatingPacket.TaskSnapshot task
                : PdaClient.activeTasks()) {
            if (com.example.examplemod.pda.ContractRules.isContract(task.type())) rows.add(TaskRow.ofActive(task));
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
        return keepTaskOrder(rows);
    }

    static void replaceContractId(String previous, String replacement) {
        int index = TASK_ORDER.indexOf(previous);
        if (index >= 0) TASK_ORDER.set(index, replacement);
    }

    /**
     * Reuses ids the player already saw in their previous slots. An offer keeps
     * its card when it becomes an active task; fresh rows are appended in the
     * default active-first order. Disappeared work is dropped from the order.
     */
    private List<TaskRow> keepTaskOrder(List<TaskRow> rows) {
        java.util.Map<String, TaskRow> byId = new java.util.HashMap<>();
        for (TaskRow row : rows) {
            byId.put(row.id(), row);
        }
        List<String> order = PdaContractBoard.keepOrder(TASK_ORDER,
                rows.stream().map(TaskRow::id).toList());
        TASK_ORDER.clear();
        TASK_ORDER.addAll(order);
        List<TaskRow> ordered = new java.util.ArrayList<>(rows.size());
        for (String id : order) {
            TaskRow row = byId.get(id);
            if (row != null) {
                ordered.add(row);
            }
        }
        return ordered;
    }

    private List<TaskRow> taskRows() {
        return taskRowsForTier(allTaskRows()).stream().filter(taskFilter::accepts).toList();
    }

    private List<TaskRow> taskRowsForTier(List<TaskRow> rows) {
        return rows.stream().filter(row -> row.tier() == taskTier.number()).toList();
    }

    private void resetTaskView() {
        taskScroll.reset();
        taskScrollbarDragging = false;
        selectedTask = 0;
        selectedTaskId = "";
        refuseArmedId = "";
        ProjectYUiSounds.click();
    }

    private void drawTasks(GuiGraphics graphics, ExtendedGuiGraphics modern, double mouseX, double mouseY) {
        List<TaskRow> allRows = allTaskRows();
        List<TaskRow> tierRows = taskRowsForTier(allRows);
        List<TaskRow> rows = tierRows.stream().filter(taskFilter::accepts).toList();
        if (!refuseArmedId.isEmpty() && rows.stream()
                .noneMatch(row -> row.active() && row.id().equals(refuseArmedId))) {
            refuseArmedId = "";
        }
        syncTaskSelection(rows);
        long now = System.nanoTime();
        double elapsed = taskScrollNanos == 0 ? 0 : Math.min(.1, (now - taskScrollNanos) * 1.0e-9);
        taskScrollNanos = now;
        taskScroll.update(elapsed, rows.size());
        for (RaidTier tier : RaidTier.values()) {
            int left = taskTierLeft(tier);
            long count = allRows.stream().filter(row -> row.tier() == tier.number()).count();
            drawTaskFilter(graphics, modern, Component.literal("T" + tier.number() + "  " + count),
                    left, left + TASK_TIER_WIDTH, taskTier == tier, mouseX, mouseY);
        }
        int left = taskStatusFiltersLeft();
        for (TaskFilter filter : TaskFilter.values()) {
            Component label = taskFilterLabel(filter, tierRows);
            int right = left + taskFilterWidth(label);
            drawTaskFilter(graphics, modern, label, left, right, taskFilter == filter, mouseX, mouseY);
            left = right + TASK_FILTER_GAP;
        }
        drawBoardStatus(graphics);
        if (rows.isEmpty()) {
            PdaGlyphs.draw(modern, PdaGlyphs.Icon.JOURNAL, 462, 238, 36, COLOR_DIM);
            drawCenteredWrappedText(graphics, Component.translatable(allRows.isEmpty()
                            ? "pda.examplemod.tasks.empty.title" : "pda.examplemod.journal.filter_empty"),
                    CONTENT_LEFT, CONTENT_RIGHT, 292, COLOR_MUTED, 10, 14);
            return;
        }
        int hoveredContract = taskScrollbarDragging ? -1
                : PdaContractBoard.at(mouseX, mouseY, taskScroll.current(), rows.size());
        double maxScroll = PdaContractBoard.maxScroll(rows.size());
        enableDesignScissor(graphics, CONTENT_LEFT - 1, PdaContractBoard.TOP,
                CONTENT_RIGHT + 1, PdaContractBoard.BOTTOM);
        try {
            int end = PdaContractBoard.visibleEnd(taskScroll.current(), rows.size());
            for (int index = PdaContractBoard.firstVisible(taskScroll.current(), rows.size()); index < end; index++) {
                if (!PdaContractBoard.visible(index, taskScroll.current())) continue;
                graphics.pose().pushPose();
                try {
                    double offset = PdaContractBoard.top(index, taskScroll.current()) - PdaContractBoard.CARD_TOP;
                    graphics.pose().translate(0, offset, 0);
                    drawContract(graphics, modern, rows.get(index), index, index % PdaContractBoard.COLUMNS,
                            mouseX, mouseY - offset, hoveredContract == index);
                } finally {
                    graphics.pose().popPose();
                }
            }
            if (maxScroll > 0) {
                graphics.flush();
                if (taskScroll.current() > 1.0) {
                    graphics.fillGradient(CONTENT_LEFT - 1, PdaContractBoard.TOP, CONTENT_RIGHT + 1,
                            PdaContractBoard.TOP + 12, 0xCC0B100E, 0x000B100E);
                }
                if (taskScroll.current() < maxScroll - 1.0) {
                    graphics.fillGradient(CONTENT_LEFT - 1, PdaContractBoard.BOTTOM - 16, CONTENT_RIGHT + 1,
                            PdaContractBoard.BOTTOM, 0x000B100E, 0xEE0B100E);
                }
            }
        } finally {
            graphics.disableScissor();
        }
        if (maxScroll > 0) {
            float x = PdaContractBoard.SCROLLBAR_X;
            float top = (float) PdaContractBoard.thumbTop(taskScroll.current(), rows.size());
            float height = (float) PdaContractBoard.thumbHeight(rows.size());
            boolean barHover = inside(mouseX, mouseY, (int) x - 5, PdaContractBoard.TOP,
                    (int) x + 6, PdaContractBoard.BOTTOM);
            modern.setColor(COLOR_LINE);
            modern.fillRoundRect(x - 1, PdaContractBoard.TOP, x + 1, PdaContractBoard.BOTTOM, 1);
            modern.setColor(taskScrollbarDragging ? 0xFFE8D3A2 : barHover ? COLOR_TEXT : COLOR_ACCENT);
            modern.fillRoundRect(x - 1.5F, top, x + 1.5F, top + height, 1.5F);
        }
    }

    /** Screen action errors never create HUD cards. Each offer owns its replacement button. */
    private void drawBoardStatus(GuiGraphics graphics) {
        drawTextRight(graphics, rotationCountdown(), CONTENT_RIGHT, REFRESH_TOP + 5, COLOR_MUTED, 7);
        String status = PdaClient.taskMessage();
        if (!status.isEmpty()) {
            int y = REFRESH_TOP + 19;
            for (String line : wrappedLines(Component.literal(status), 240, 7, 2)) {
                drawText(graphics, line, CONTENT_RIGHT - 240, y, COLOR_DANGER, 7);
                y += 10;
            }
        }
    }

    private void drawContract(GuiGraphics graphics, ExtendedGuiGraphics modern, TaskRow task,
                              int index, int slot, double mouseX, double mouseY, boolean hovered) {
        int left = PdaContractBoard.left(slot), right = left + PdaContractBoard.WIDTH;
        int top = PdaContractBoard.CARD_TOP;
        int x = left + PdaContractBoard.CARD_PADDING, end = right - PdaContractBoard.CARD_PADDING;
        boolean selected = selectedTask == index;
        modern.setColor(hovered ? COLOR_ROW_HOVER : COLOR_SURFACE_ALT);
        modern.fillRoundRect(left, top, right, PdaContractBoard.CARD_BOTTOM, 6);
        strokePanel(modern, left, top, right, PdaContractBoard.CARD_BOTTOM, 6,
                selected ? COLOR_ACCENT : hovered ? COLOR_ACCENT_SOFT : COLOR_CARD_BORDER);

        boolean complete = task.active() && objectiveComplete(task);
        Component status = Component.literal("T" + task.tier() + " · ").append(taskStatus(task));
        int chipWidth = Math.max(44, textWidth(status.getString(), 7) + 12);
        int chipLeft = end - chipWidth;
        drawContractStatusChip(modern, graphics, chipLeft, top + 10, end, top + 26, status, complete);
        drawFactionGlyph(modern, task.factionIndex(), x, top + 12, 14, COLOR_MUTED);
        drawTextTruncated(graphics, factionName(task.factionIndex()).getString(), x + 20, chipLeft - 6,
                top + 14, COLOR_MUTED, 8);

        int titleY = top + 38;
        int titleLines = 0;
        for (String line : wrappedLines(journalLabel(task.title()), end - x, 14, 2)) {
            drawText(graphics, line, x, titleY + titleLines * 15, COLOR_TEXT, 14);
            titleLines++;
        }
        int descY = titleY + titleLines * 15 + 4;
        int descLines = 0;
        for (String line : wrappedLines(task.description(), end - x, 8, 2)) {
            drawText(graphics, line, x, descY + descLines * 11, COLOR_MUTED, 8);
            descLines++;
        }

        drawSectionEdge(modern, x, end, top + 100);
        int required = task.active() ? task.snap().required() : 0;
        if (task.active()) {
            Component progress = required > 0
                    ? Component.literal(task.snap().progress() + " / " + required) : null;
            int objectiveRight = progress == null ? end : end - textWidth(progress.getString(), 8) - 8;
            drawTextTruncated(graphics, taskObjective(task).getString(), x, objectiveRight,
                    top + 106, COLOR_TEXT, 8);
            if (required > 0) {
                float ratio = Math.max(0, Math.min(1, task.snap().progress() / (float) required));
                drawSegmentedProgress(modern, x, end, top + 119, ratio);
                drawTextRight(graphics, progress, end, top + 106, complete ? COLOR_ACCENT : COLOR_MUTED, 8);
            }
        }

        int metaY = task.active() && required > 0 ? top + 129 : top + 119;
        if (task.active() && !complete) {
            // Refusal terms sit cleanly below the progress bar so they never crowd it.
            ContractCancellation.Terms terms = refusalTerms(task);
            boolean allowed = PdaClient.refreshAllowed();
            boolean affordable = PdaClient.roubles() >= terms.compensation();
            int ratingLoss = -RatingProgression.workDelta(PdaClient.rating(), -terms.reputationPenalty(), task.tier());
            Component refusalLine = !allowed
                    ? Component.translatable("pda.examplemod.contract.refuse_base_only")
                    : !affordable
                            ? Component.translatable("pda.examplemod.contract.refuse_insufficient",
                                    formatMoney(terms.compensation()))
                            : ratingLoss > 0
                                    ? Component.translatable("pda.examplemod.contract.refuse_penalty",
                                            formatMoney(terms.compensation()), ratingLoss, terms.reputationPenalty())
                                    : Component.translatable("pda.examplemod.contract.refuse_penalty_no_rating",
                                            formatMoney(terms.compensation()), terms.reputationPenalty());
            drawTextTruncated(graphics, refusalLine.getString(), x, end, metaY,
                    allowed && affordable ? COLOR_DANGER : COLOR_DIM, 7);
        } else if (!task.active()) {
            String hint = !PdaClient.refreshAllowed() ? "pda.examplemod.tasks.refresh.base_only"
                    : PdaClient.roubles() < refreshPrice(task.id()) ? "pda.examplemod.tasks.refresh.insufficient"
                    : !PdaClient.canRefreshOffer(task.id()) ? "pda.examplemod.contract.no_replacement" : "";
            if (!hint.isEmpty()) {
                drawTextTruncated(graphics, Component.translatable(hint).getString(),
                        x, end, metaY, COLOR_DIM, 7);
            } else {
                Component deadline = task.urgency() != null && !task.urgency().isBlank()
                        ? urgencyBadge(task) : null;
                if (deadline != null) {
                    drawTextTruncated(graphics, deadline.getString(), x, end, metaY,
                            "URGENT".equals(task.urgency()) ? COLOR_DANGER : COLOR_DIM, 7);
                }
            }
        }
        drawSectionEdge(modern, x, end, top + 144);

        drawText(graphics, Component.translatable("pda.examplemod.journal.reward"), x, top + 151,
                COLOR_MUTED, 7);
        int ratingGain = RatingProgression.workDelta(PdaClient.rating(), task.ratingReward(), task.tier());
        Component rating = Component.translatable("pda.examplemod.journal.rating", ratingGain);
        drawTextRight(graphics, rating, end, top + 151, ratingGain > 0 ? COLOR_MUTED : COLOR_DIM, 7);
        Component money = Component.translatable("pda.examplemod.task.money",
                formatMoney(predictedMoney(task)));
        drawText(graphics, money, x, top + 162, COLOR_TEXT, 16);
        if (!task.items().isEmpty()) {
            int itemsLeft = x + textWidth(money.getString(), 16) + 10;
            drawTextTruncated(graphics, rewardItemNames(task).getString(), itemsLeft, end,
                    top + 169, COLOR_ACCENT, 7);
        }

        int actionTop = PdaContractBoard.ACTION_TOP;
        int actionBottom = PdaContractBoard.CARD_BOTTOM - 10;
        if (!task.active()) {
            int rerollLeft = end - PdaContractBoard.REROLL_WIDTH;
            int acceptRight = PdaContractBoard.actionRight(slot, PdaContractBoard.REROLL_WIDTH);
            boolean acceptHover = hovered && inside(mouseX, mouseY, x, actionTop, acceptRight, actionBottom);
            drawActionButton(modern, graphics, x, actionTop, acceptRight, actionBottom, acceptHover,
                    PdaClient.refreshAllowed(), true, Component.translatable("pda.examplemod.journal.accept"),
                    null, COLOR_ACCENT, ActionGlyph.CONFIRM);
            boolean allowed = PdaClient.canRefreshOffer(task.id());
            boolean rerollHover = hovered && inside(mouseX, mouseY, rerollLeft, actionTop, end, actionBottom);
            drawFlatRow(modern, graphics, rerollLeft, actionTop, end, actionBottom, false,
                    allowed && rerollHover);
            PdaGlyphs.draw(modern, PdaGlyphs.Icon.REFRESH, rerollLeft + 6,
                    actionTop + (actionBottom - actionTop - 12) / 2, 12, allowed ? COLOR_ACCENT : COLOR_DIM);
            drawControlText(graphics, Component.translatable("pda.examplemod.task.money",
                            formatMoney(refreshPrice(task.id()))),
                    rerollLeft + 23, actionTop, end - 5, actionBottom,
                    allowed ? COLOR_TEXT : COLOR_DIM, 8);
        } else {
            boolean showRefusal = !objectiveComplete(task);
            int actionRight = showRefusal ? PdaContractBoard.actionRight(slot) : end;
            if (canSubmitContract(task) || canShowTaskMap(task)) {
                boolean actionHover = hovered && inside(mouseX, mouseY, x, actionTop, actionRight, actionBottom);
                drawActionButton(modern, graphics, x, actionTop, actionRight, actionBottom, actionHover,
                        true, true, Component.translatable(canSubmitContract(task)
                                ? objectiveComplete(task) ? "pda.examplemod.contract.claim"
                                        : "pda.examplemod.contract.handin"
                                : "pda.examplemod.journal.show_map"),
                        null, COLOR_ACCENT, canSubmitContract(task) ? ActionGlyph.CONFIRM : ActionGlyph.MAP);
            } else {
                PdaGlyphs.draw(modern, objectiveComplete(task) ? PdaGlyphs.Icon.EVACUATION : PdaGlyphs.Icon.INFO,
                        x, actionTop + (actionBottom - actionTop - 13) / 2, 13,
                        objectiveComplete(task) ? COLOR_ACCENT : COLOR_DIM);
                drawTextTruncated(graphics, Component.translatable("pda.examplemod.contract.base_handin").getString(),
                        x + 22, actionRight, actionTop + 10,
                        objectiveComplete(task) ? COLOR_ACCENT : COLOR_MUTED, 8);
            }
            if (showRefusal) {
                int refuseLeft = actionRight + PdaContractBoard.ACTION_GAP;
                boolean refuseHover = hovered && inside(mouseX, mouseY, refuseLeft, actionTop, end, actionBottom);
                drawRefuseButton(modern, graphics, refuseLeft, actionTop, end, actionBottom, refuseHover,
                        canRefuse(task), refuseArmedId.equals(task.id()));
            }
        }
    }

    private void drawContractStatusChip(ExtendedGuiGraphics modern, GuiGraphics graphics,
                                        int left, int top, int right, int bottom,
                                        Component label, boolean highlighted) {
        modern.setColor(highlighted ? COLOR_ROW_ACTIVE : COLOR_TAB);
        modern.fillRoundRect(left, top, right, bottom, 3);
        strokePanel(modern, left, top, right, bottom, 3, highlighted ? COLOR_ACCENT : COLOR_ACCENT_SOFT);
        drawTextCentered(graphics, label, left + 4, right - 4,
                top + (bottom - top - 7) * .5F, COLOR_ACCENT, 7);
    }

    /** Five blocks keep the compact contract progress legible without a second line. */
    private void drawSegmentedProgress(ExtendedGuiGraphics modern, int left, int right, int top, float ratio) {
        int segments = PdaContractBoard.PROGRESS_SEGMENTS;
        int gap = 3;
        float width = (right - left - gap * (segments - 1)) / (float) segments;
        for (int index = 0; index < segments; index++) {
            float segmentLeft = left + index * (width + gap);
            modern.setColor(COLOR_LINE);
            modern.fillRoundRect(segmentLeft, top, segmentLeft + width, top + 4, 1.5F);
            float fill = Math.max(0, Math.min(1, ratio * segments - index));
            if (fill > 0) {
                modern.setColor(COLOR_ACCENT);
                modern.fillRoundRect(segmentLeft, top, segmentLeft + width * fill, top + 4, 1.5F);
            }
        }
    }

    private Component taskObjective(TaskRow task) {
        return task.snap().target().isBlank()
                ? Component.translatable("pda.examplemod.journal.objective_unknown")
                : Component.literal(task.snap().target());
    }

    /** Explicit item reward names for the card; empty when the quest pays only money. */
    private Component rewardItemNames(TaskRow task) {
        var names = Component.empty();
        boolean first = true;
        for (com.example.examplemod.network.SyncPdaRatingPacket.ItemView item : task.items()) {
            if (!first) {
                names.append(" • ");
            }
            first = false;
            names.append(QuestRewardTable.displayName(item.catalogId()));
            if (item.count() > 1) {
                names.append(" ×" + item.count());
            }
        }
        return names;
    }

    private boolean objectiveComplete(TaskRow task) {
        return task.active() && task.snap().required() > 0 && task.snap().progress() >= task.snap().required();
    }

    private boolean canSubmitContract(TaskRow task) {
        ProjectYPdaCatalog.Type type = ProjectYPdaCatalog.typeOf(task.typeName());
        return task.active() && com.example.examplemod.pda.ContractRules.isContract(type)
                && PdaClient.refreshAllowed()
                && (objectiveComplete(task) || !com.example.examplemod.pda.ContractRules
                        .handInItemIds(type, task.objective()).isEmpty());
    }

    private int refreshPrice(String id) {
        return PdaClient.offers().stream().filter(offer -> offer.offerId().equals(id))
                .mapToInt(com.example.examplemod.network.SyncPdaRatingPacket.OfferSnapshot::refreshPrice)
                .findFirst().orElse(20_000);
    }

    private boolean canShowTaskMap(TaskRow task) {
        return task.active() && !task.snap().points().isEmpty() && PdaTaskMap.available();
    }

    /** Refusal terms shown on the card; the server computes the same amount on click. */
    private ContractCancellation.Terms refusalTerms(TaskRow task) {
        return ContractCancellation.terms(task.baseMoney(), task.ratingReward());
    }

    /** Refusal needs an unfinished contract, the base and enough compensation money. */
    private boolean canRefuse(TaskRow task) {
        return task.active() && !objectiveComplete(task) && PdaClient.refreshAllowed()
                && PdaClient.roubles() >= refusalTerms(task).compensation();
    }

    /** Arms on the first click and sends the request on the second. */
    private void toggleRefusal(TaskRow task) {
        if (!canRefuse(task)) {
            return;
        }
        if (refuseArmedId.equals(task.id())) {
            refuseArmedId = "";
            PdaClient.requestRefuseTask(task.id(), refusalTerms(task).compensation());
        } else {
            refuseArmedId = task.id();
        }
        ProjectYUiSounds.click();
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
            case CONTRACT_MILITARY, CONTRACT_BANDITS, CONTRACT_NPC -> PdaGlyphs.Icon.TARGET;
            case CONTRACT_DOG_TAILS, CONTRACT_MUTANT_PARTS -> PdaGlyphs.Icon.CLAWS;
            default -> PdaGlyphs.Icon.CRATE;
        };
    }

    private int taskTierLeft(RaidTier tier) {
        return CONTENT_LEFT + tier.ordinal() * (TASK_TIER_WIDTH + TASK_FILTER_GAP);
    }

    private int taskStatusFiltersLeft() {
        return CONTENT_LEFT + RaidTier.values().length * (TASK_TIER_WIDTH + TASK_FILTER_GAP) + 12;
    }

    private Component taskFilterLabel(TaskFilter filter, List<TaskRow> tierRows) {
        long count = tierRows.stream().filter(filter::accepts).count();
        return Component.translatable(filter.labelKey, count);
    }

    private int taskFilterWidth(Component label) {
        return textWidth(label.getString(), 8) + 20;
    }

    private void drawTaskFilter(GuiGraphics graphics, ExtendedGuiGraphics modern, Component label,
                                int left, int right, boolean selected, double mouseX, double mouseY) {
        boolean hovered = inside(mouseX, mouseY, left, TASK_FILTER_TOP, right, TASK_FILTER_BOTTOM);
        modern.setColor(selected ? COLOR_ROW_ACTIVE : hovered ? COLOR_ROW_HOVER : COLOR_TAB);
        modern.fillRoundRect(left, TASK_FILTER_TOP, right, TASK_FILTER_BOTTOM, 4);
        strokePanel(modern, left, TASK_FILTER_TOP, right, TASK_FILTER_BOTTOM, 4,
                selected ? COLOR_ACCENT_SOFT : hovered ? COLOR_LINE : COLOR_CARD_BORDER);
        drawControlText(graphics, label, left, TASK_FILTER_TOP, right, TASK_FILTER_BOTTOM,
                selected || hovered ? COLOR_TEXT : COLOR_MUTED, 8);
    }

    /** Sentence case for old all-caps catalog labels; names and prose stay intact. */
    private Component journalLabel(Component label) {
        String text = label.getString();
        if (text.isBlank() || !text.equals(text.toUpperCase(Locale.ROOT))) return label;
        String lower = text.toLowerCase(Locale.ROOT);
        return Component.literal(lower.substring(0, 1).toUpperCase(Locale.ROOT) + lower.substring(1));
    }


    // ---- raid ----

    private void drawRaid(GuiGraphics graphics, ExtendedGuiGraphics modern, double mouseX, double mouseY) {
        selectedTier = Math.max(0, Math.min(selectedTier, RaidTier.values().length - 1));
        for (int index = 0; index < RaidTier.values().length; index++) {
            drawRaidTierCard(graphics, modern, RaidTier.values()[index], index, mouseX, mouseY);
        }
        RaidTier tier = RaidTier.values()[selectedTier];
        boolean available = !tier.locations().isEmpty() && !isRaidTierLocked(tier);
        boolean hovered = inside(mouseX, mouseY, RAID_DEPLOY_LEFT, ACTION_TOP, CONTENT_RIGHT, ACTION_BOTTOM);
        drawActionButton(modern, graphics, RAID_DEPLOY_LEFT, ACTION_TOP, CONTENT_RIGHT, ACTION_BOTTOM,
                hovered, available, true, Component.translatable("pda.examplemod.raid.deploy"),
                null, COLOR_ACCENT, null, 14);
    }

    /** The card selects a tier; the exact destination is rolled by the server. */
    private void drawRaidTierCard(GuiGraphics graphics, ExtendedGuiGraphics modern, RaidTier tier,
                                  int index, double mouseX, double mouseY) {
        int left = raidTierLeft(index);
        int width = raidTierWidth();
        int top = RAID_TIER_TOP;
        int right = left + width;
        int bottom = top + RAID_TIER_HEIGHT;
        boolean selected = index == selectedTier;
        boolean hovered = inside(mouseX, mouseY, left, top, right, bottom);
        modern.setColor(hovered ? COLOR_ROW_HOVER : COLOR_SURFACE_ALT);
        modern.fillRoundRect(left, top, right, bottom, 6);
        PdaRaidArt.draw(graphics, tier, left, top, right, top + RAID_TIER_MAP_HEIGHT);
        graphics.flush();
        modern.setColor(COLOR_CARD_BORDER);
        modern.fillRoundRect(left + 1, top + RAID_TIER_MAP_HEIGHT,
                right - 1, top + RAID_TIER_MAP_HEIGHT + 1, .5F);
        strokePanel(modern, left, top, right, bottom, 6,
                selected ? COLOR_ACCENT : hovered ? COLOR_ACCENT_SOFT : COLOR_CARD_BORDER);
        String tierTag = "T" + tier.number();
        int tagWidth = Math.max(36, textWidth(tierTag, 13) + 18);
        modern.setColor(0xC00B100E);
        modern.fillRoundRect(right - 14 - tagWidth, top + 12, right - 14, top + 34, 4);
        strokePanel(modern, right - 14 - tagWidth, top + 12, right - 14, top + 34, 4,
                selected ? COLOR_ACCENT_SOFT : COLOR_CARD_BORDER);
        drawTextCentered(graphics, Component.literal(tierTag), right - 14 - tagWidth, right - 14,
                top + 16, selected ? COLOR_ACCENT : COLOR_MUTED, 13);
        drawTextTruncated(graphics, Component.translatable(tier.nameKey()).getString(),
                left + 24, right - 24, top + 184, COLOR_TEXT, 20);
        int threatDotColor = tier.number() >= 3 ? COLOR_DANGER : tier.number() == 2 ? COLOR_ACCENT : COLOR_MUTED;
        modern.setColor(threatDotColor);
        modern.fillCircle(left + 27, top + 224, 2.5F);
        String threatLabel = Component.translatable("pda.examplemod.raid.fact.threat").getString() + ": ";
        drawText(graphics, threatLabel, left + 35, top + 218, COLOR_MUTED, 12);
        drawText(graphics, Component.translatable(tier.threatKey()),
                left + 35 + textWidth(threatLabel, 12), top + 218,
                selected ? COLOR_ACCENT : COLOR_TEXT, 12);
        // A single check badge conveys selection without repeating the card's action in text.
        if (selected && !isRaidTierLocked(tier)) {
            modern.setColor(COLOR_ROW_ACTIVE);
            modern.fillRoundRect(right - 46, top + 210, right - 20, top + 236, 5);
            strokePanel(modern, right - 46, top + 210, right - 20, top + 236, 5, COLOR_ACCENT);
            PdaGlyphs.draw(modern, PdaGlyphs.Icon.CHECK, right - 42, top + 214, 18, COLOR_ACCENT);
        }
        if (isRaidTierLocked(tier)) {
            // Visual veil in front of the whole card; the name, tier tag and threat
            // stay readable through it, and only the "not yet available" chip sits above.
            graphics.pose().pushPose();
            graphics.pose().translate(0.0F, 0.0F, 250.0F);
            modern.setColor(0xC01A2125);
            modern.fillRoundRect(left, top, right, bottom, 6);
            graphics.pose().popPose();
            graphics.pose().pushPose();
            graphics.pose().translate(0.0F, 0.0F, 300.0F);
            try {
                if (selected) strokePanel(modern, left, top, right, bottom, 6, COLOR_ACCENT_SOFT);
                Component lockLabel = Component.translatable("pda.examplemod.raid.tier.locked");
                int lockWidth = Math.min(right - left - 28, textWidth(lockLabel.getString(), 8) + 16);
                int lockLeft = right - 14 - lockWidth;
                modern.setColor(COLOR_ROW_ACTIVE);
                modern.fillRoundRect(lockLeft, top + 210, right - 14, top + 234, 4);
                strokePanel(modern, lockLeft, top + 210, right - 14, top + 234, 4, COLOR_CARD_BORDER);
                drawTextCentered(graphics, lockLabel, lockLeft, right - 14, top + 218, COLOR_MUTED, 8);
            } finally {
                graphics.pose().popPose();
            }
        }
        if (tier.locations().isEmpty()) {
            drawText(graphics, Component.translatable("pda.examplemod.raid.tier.empty"),
                    left + 24, top + 240, COLOR_DIM, 8);
        }
    }

    private int raidTierWidth() {
        int count = Math.max(1, RaidTier.values().length);
        int available = CONTENT_RIGHT - CONTENT_LEFT - (count - 1) * RAID_TIER_GAP;
        int preferred = count <= 2 ? RAID_TIER_WIDE_WIDTH : RAID_TIER_WIDTH;
        return Math.min(preferred, Math.max(1, available / count));
    }

    private int raidTierLeft(int index) {
        int count = Math.max(1, RaidTier.values().length);
        int width = raidTierWidth();
        int total = count * width + (count - 1) * RAID_TIER_GAP;
        int start = CONTENT_LEFT + (CONTENT_RIGHT - CONTENT_LEFT - total) / 2;
        return start + index * (width + RAID_TIER_GAP);
    }

    private int raidTierAt(double mouseX, double mouseY) {
        int width = raidTierWidth();
        for (int index = 0; index < RaidTier.values().length; index++) {
            int left = raidTierLeft(index);
            if (inside(mouseX, mouseY, left, RAID_TIER_TOP, left + width,
                    RAID_TIER_TOP + RAID_TIER_HEIGHT)) {
                return index;
            }
        }
        return -1;
    }

    /**
     * Temporary UI-only lock: higher tiers are shown as "not yet available" until a real
     * progression gate exists. Server logic and the enum are untouched.
     */
    private static boolean isRaidTierLocked(RaidTier tier) {
        return tier.number() >= 2;
    }

    private void deployToRaid() {
        if (minecraft == null || minecraft.player == null) {
            return;
        }
        selectedTier = Math.max(0, Math.min(selectedTier, RaidTier.values().length - 1));
        RaidTier tier = RaidTier.values()[selectedTier];
        if (tier.locations().isEmpty() || isRaidTierLocked(tier)) {
            return;
        }
        // Flourish before the blackout: same inspect animation as the H key
        // when a TaCZ gun is held; silent no-op otherwise.
        com.example.examplemod.compat.tacz.TaczInspectCompat.playInspectIfGunInHand();
        onClose();
        com.example.examplemod.network.ModNetworking.sendToServer(new StartRaidTierPacket(tier.number()));
    }

    // ---- history ----
    private void drawHistory(GuiGraphics graphics, ExtendedGuiGraphics modern,
                             double mouseX, double mouseY) {
        List<RaidHistoryEntry> entries = RaidHistoryClient.entries();
        drawText(graphics, Component.translatable("pda.examplemod.history.title"),
                CONTENT_LEFT, CONTENT_TOP + 4, COLOR_TEXT, SECTION_TITLE_SIZE);
        drawHistoryTotals(graphics, modern, RaidHistoryClient.totals());
        if (!RaidHistoryClient.synced()) {
            drawHistoryNotice(graphics, modern, "pda.examplemod.history.loading");
        } else if (entries.isEmpty()) {
            drawHistoryNotice(graphics, modern, "pda.examplemod.history.empty");
        } else {
            drawHistoryList(graphics, modern, entries, mouseX, mouseY);
        }
    }

    private void drawHistoryTotals(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                   RaidArchiveStats totals) {
        String[] labels = {"raids", "extracted", "failed", "money", "tasks"};
        String[] values = {Integer.toString(totals.raids()), Integer.toString(totals.extracted()),
                Integer.toString(totals.failed()), formatSum(totals.totalMoney()) + " ₽",
                Integer.toString(totals.tasks())};
        PdaGlyphs.Icon[] icons = {PdaGlyphs.Icon.MAP, PdaGlyphs.Icon.EVACUATION,
                PdaGlyphs.Icon.TARGET, PdaGlyphs.Icon.COIN, PdaGlyphs.Icon.NOTES};
        int available = CONTENT_RIGHT - CONTENT_LEFT + ROW_GAP;
        for (int i = 0; i < labels.length; i++) {
            int left = CONTENT_LEFT + i * available / labels.length;
            int right = CONTENT_LEFT + (i + 1) * available / labels.length - ROW_GAP;
            drawSurface(modern, left, HISTORY_STATS_TOP, right, HISTORY_STATS_BOTTOM, false);
            int accent = i == 2 ? COLOR_DANGER : i == 1 ? COLOR_ACCENT : COLOR_TEXT;
            PdaGlyphs.draw(modern, icons[i], left + 12, HISTORY_STATS_TOP + 17, 19, accent);
            drawText(graphics, Component.translatable("pda.examplemod.history.total." + labels[i]),
                    left + 42, HISTORY_STATS_TOP + 11, COLOR_MUTED, 7);
            drawTextTruncated(graphics, values[i], left + 42, right - 8,
                    HISTORY_STATS_TOP + 27, accent, 13);
        }
    }

    private void drawHistoryNotice(GuiGraphics graphics, ExtendedGuiGraphics modern, String key) {
        float centerY = (HISTORY_BODY_TOP + HISTORY_BODY_BOTTOM) * .5F - 40;
        PdaGlyphs.draw(modern, PdaGlyphs.Icon.HISTORY, (CONTENT_LEFT + CONTENT_RIGHT) * .5F - 22,
                centerY, 44, COLOR_DIM);
        drawTextCentered(graphics, Component.translatable(key), CONTENT_LEFT, CONTENT_RIGHT,
                centerY + 56, COLOR_MUTED, 11);
    }

    /** One shared grid; failed raids merge income and tasks into the cause field. */
    private void drawHistoryList(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                 List<RaidHistoryEntry> entries, double mouseX, double mouseY) {
        int maxScroll = historyListMaxScroll(entries.size());
        int scroll = Math.max(0, Math.min(RaidHistoryClient.listScroll(), maxScroll));
        RaidHistoryClient.setListScroll(scroll);
        int width = HISTORY_LIST_RIGHT - CONTENT_LEFT;
        int date = CONTENT_LEFT + width * 24 / 100;
        int duration = CONTENT_LEFT + width * 36 / 100;
        int rating = CONTENT_LEFT + width * 52 / 100;
        int result = CONTENT_LEFT + width * 67 / 100;
        int tasks = CONTENT_LEFT + width * 85 / 100;
        enableDesignScissor(graphics, CONTENT_LEFT, HISTORY_BODY_TOP,
                HISTORY_LIST_RIGHT, HISTORY_BODY_BOTTOM);
        try {
            for (int row = 0; row < entries.size(); row++) {
                int top = HISTORY_BODY_TOP + row * historyListStride() - scroll;
                int bottom = top + HISTORY_ROW_HEIGHT;
                if (bottom <= HISTORY_BODY_TOP || top >= HISTORY_BODY_BOTTOM) continue;
                RaidHistoryEntry entry = entries.get(row);
                RaidSummary summary = entry.summary();
                boolean hovered = inside(mouseX, mouseY, CONTENT_LEFT, Math.max(top, HISTORY_BODY_TOP),
                        HISTORY_LIST_RIGHT, Math.min(bottom, HISTORY_BODY_BOTTOM));
                drawFlatRow(modern, graphics, CONTENT_LEFT, top, HISTORY_LIST_RIGHT, bottom,
                        row == RaidHistoryClient.selected(), hovered);
                int accent = historyOutcomeColor(summary);
                modern.setColor(accent);
                modern.fillRoundRect(CONTENT_LEFT, top + 4, CONTENT_LEFT + 3, bottom - 4, 1);
                PdaGlyphs.draw(modern, historyOutcomeIcon(summary), CONTENT_LEFT + 14, top + 19, 20, accent);
                drawTextTruncated(graphics, historyLocationName(summary), CONTENT_LEFT + 46,
                        date - 10, top + 13, COLOR_TEXT, 12);
                drawTextTruncated(graphics, historyOutcomeLabel(summary).getString(), CONTENT_LEFT + 46,
                        date - 10, top + 34, accent, 8);
                drawHistoryFact(graphics, modern, date, duration, top, PdaGlyphs.Icon.CALENDAR,
                        "date", formatStampShort(entry.settledAtMillis()), COLOR_TEXT);
                drawHistoryFact(graphics, modern, duration, rating, top, PdaGlyphs.Icon.CLOCK,
                        "time", formatDuration(entry.durationTicks()), COLOR_TEXT);
                int delta = summary.totalRating();
                drawHistoryFact(graphics, modern, rating, result, top, PdaGlyphs.Icon.RANK,
                        "total.rating", NotificationPresentation.signedNumber(delta),
                        delta < 0 ? COLOR_DANGER : delta > 0 ? COLOR_ACCENT : COLOR_TEXT);
                if (summary.outcome() == RaidSummary.Outcome.EXTRACTED) {
                    drawHistoryFact(graphics, modern, result, tasks, top, PdaGlyphs.Icon.COIN,
                            "total.money", formatSum(entry.totalMoney()) + " ₽", COLOR_TEXT);
                    drawHistoryFact(graphics, modern, tasks, HISTORY_LIST_RIGHT, top, PdaGlyphs.Icon.NOTES,
                            "total.tasks", Integer.toString(summary.tasks().size()), COLOR_TEXT);
                } else {
                    PdaGlyphs.draw(modern, PdaGlyphs.Icon.MEDICAL, result + 10, top + 20, 18, accent);
                    drawText(graphics, Component.translatable("pda.examplemod.history."
                                    + (summary.outcome() == RaidSummary.Outcome.FAILED ? "death_cause" : "end_reason")),
                            result + 38, top + 12, COLOR_MUTED, 7);
                    Component reason = historyReason(summary);
                    int y = top + 28;
                    for (String line : wrappedLines(reason, HISTORY_LIST_RIGHT - result - 48, 9, 2)) {
                        drawText(graphics, line, result + 38, y, COLOR_TEXT, 9);
                        y += 11;
                    }
                }
            }
        } finally {
            graphics.disableScissor();
        }
        drawScrollbar(modern, HISTORY_SCROLLBAR_X, HISTORY_BODY_TOP, HISTORY_BODY_BOTTOM, scroll, maxScroll);
    }

    private void drawHistoryFact(GuiGraphics graphics, ExtendedGuiGraphics modern, int left, int right,
                                 int top, PdaGlyphs.Icon icon, String label, String value, int color) {
        PdaGlyphs.draw(modern, icon, left + 10, top + 20, 18, COLOR_MUTED);
        drawTextTruncated(graphics, Component.translatable("pda.examplemod.history." + label).getString(),
                left + 38, right - 6, top + 12, COLOR_MUTED, 7);
        drawTextTruncated(graphics, value, left + 38, right - 6, top + 29, color, 11);
    }

    private static Component historyReason(RaidSummary summary) {
        String reason = summary.reason();
        // Old archives stored this generic notice, not an actual cause of death.
        if (reason == null || reason.isBlank()
                || reason.equals("Вы погибли. Снаряжение рейда потеряно.")) {
            return Component.translatable("pda.examplemod.history.unknown_cause");
        }
        return summary.reasonComponent();
    }

    private static void revealSelectedHistory(int count) {
        int top = RaidHistoryClient.selected() * historyListStride();
        int viewport = HISTORY_BODY_BOTTOM - HISTORY_BODY_TOP;
        int scroll = RaidHistoryClient.listScroll();
        if (top < scroll) scroll = top;
        else if (top + HISTORY_ROW_HEIGHT > scroll + viewport) scroll = top + HISTORY_ROW_HEIGHT - viewport;
        RaidHistoryClient.setListScroll(Math.max(0, Math.min(scroll, historyListMaxScroll(count))));
    }

    private static Component historyOutcomeLabel(RaidSummary summary) {
        return Component.translatable("raid.examplemod.summary.outcome."
                + summary.outcome().name().toLowerCase(Locale.ROOT));
    }

    /** Sage and terracotta distinguish the two outcomes in the approved card design. */
    private static int historyOutcomeColor(RaidSummary summary) {
        return switch (summary.outcome()) {
            case EXTRACTED -> COLOR_ACCENT;
            case FAILED -> COLOR_DANGER;
            case ABORTED -> COLOR_MUTED;
        };
    }

    private static PdaGlyphs.Icon historyOutcomeIcon(RaidSummary summary) {
        return switch (summary.outcome()) {
            case EXTRACTED -> PdaGlyphs.Icon.EVACUATION;
            case FAILED -> PdaGlyphs.Icon.TARGET;
            case ABORTED -> PdaGlyphs.Icon.NAVIGATION;
        };
    }

    private static String historyLocationName(RaidSummary summary) {
        return Component.translatable("pda.examplemod.raid." + summary.locationId() + ".name").getString();
    }

    private static int historyListStride() {
        return HISTORY_ROW_HEIGHT + ROW_GAP;
    }

    private static int historyListMaxScroll(int count) {
        int viewport = HISTORY_BODY_BOTTOM - HISTORY_BODY_TOP;
        return Math.max(0, count * historyListStride() - ROW_GAP - viewport);
    }

    /** Grouped thousands for money of any size, including deltas. */
    private static String formatSum(long amount) {
        long value = Math.abs(amount);
        String digits = Long.toString(value);
        StringBuilder result = new StringBuilder(amount < 0 ? "-" : "");
        int head = digits.length() % 3;
        if (head == 0) {
            head = 3;
        }
        result.append(digits, 0, head);
        for (int index = head; index < digits.length(); index += 3) {
            result.append(' ').append(digits, index, index + 3);
        }
        return result.toString();
    }

    private String formatStamp(long millis) {
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("dd.MM HH:mm", Locale.ROOT));
    }

    private String formatStampShort(long millis) {
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("dd.MM", Locale.ROOT));
    }

    /** Raid length as minutes and seconds of the planned field time. */
    private static String formatDuration(int ticks) {
        int seconds = Math.max(0, ticks) / 20;
        return String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60);
    }

    private static String formatClock(long millis) {
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT));
    }


    // ---- notification archive ----

    private static final int NOTIFICATION_WIDTH = 460;

    private int notificationMaxScroll() {
        int height = 0;
        for (var entry : TaskNotificationClient.history()) {
            height += 20 + NotificationHud.cardHeight(font, entry.notification(), NOTIFICATION_WIDTH) + 14;
        }
        return Math.max(0, height - (CONTENT_BOTTOM - CONTENT_TOP - 40));
    }

    private void drawNotifications(GuiGraphics graphics, ExtendedGuiGraphics modern) {
        drawText(graphics, Component.translatable("pda.examplemod.nav.notifications"),
                CONTENT_LEFT, CONTENT_TOP + 4, COLOR_TEXT, SECTION_TITLE_SIZE);
        var entries = TaskNotificationClient.history();
        if (TaskNotificationClient.unreadCount() > 0) TaskNotificationClient.markHistoryRead();
        if (entries.isEmpty()) {
            drawText(graphics, Component.translatable("pda.examplemod.notifications.empty"),
                    CONTENT_LEFT, CONTENT_TOP + 52, COLOR_MUTED, 9);
            return;
        }
        int left = (CONTENT_LEFT + CONTENT_RIGHT - NOTIFICATION_WIDTH) / 2;
        int top = CONTENT_TOP + 40;
        int maxScroll = notificationMaxScroll();
        notificationScroll = Math.min(notificationScroll, maxScroll);
        int y = top - notificationScroll;
        enableDesignScissor(graphics, CONTENT_LEFT, top, CONTENT_RIGHT - 8, CONTENT_BOTTOM);
        try {
            for (var entry : entries) {
                int height = NotificationHud.cardHeight(font, entry.notification(), NOTIFICATION_WIDTH);
                if (y + height + 20 > top && y < CONTENT_BOTTOM) {
                    String time = Instant.ofEpochMilli(entry.createdAtMillis()).atZone(ZoneId.systemDefault())
                            .format(DateTimeFormatter.ofPattern("dd.MM.yyyy  HH:mm"));
                    drawText(graphics, time, left + 2, y + 2, COLOR_MUTED, 8);
                    NotificationHud.drawHistoryCard(graphics, modern, font, entry.notification(), left, y + 20,
                            NOTIFICATION_WIDTH);
                }
                y += height + 34;
            }
        } finally {
            graphics.disableScissor();
        }
        drawScrollbar(modern, CONTENT_RIGHT - 3, top, CONTENT_BOTTOM, notificationScroll, maxScroll);
    }

    // ---- notes ----

    private void drawNotes(GuiGraphics graphics, ExtendedGuiGraphics modern,
                           double mouseX, double mouseY) {
        notesSection = clampNotesSection(notesSection);
        ProjectYPdaNotes.Section section = ProjectYPdaNotes.SECTIONS.get(notesSection);

        drawText(graphics, Component.translatable("pda.examplemod.notes.title"),
                CONTENT_LEFT, CONTENT_TOP + 4, COLOR_TEXT, SECTION_TITLE_SIZE);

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
        drawActionButton(modern, graphics, left, top, right, bottom,
                hovered, enabled, primary, label, hint, accent, glyph, 9);
    }

    private void drawActionButton(ExtendedGuiGraphics modern, GuiGraphics graphics,
                                  int left, int top, int right, int bottom,
                                  boolean hovered, boolean enabled, boolean primary,
                                  Component label, Component hint, int accent, ActionGlyph glyph, int labelSize) {
        int border = !enabled ? COLOR_LINE : primary || hovered ? accent
                : accent == COLOR_ACCENT ? COLOR_ACCENT_SOFT : COLOR_LINE;
        modern.setColor(!enabled ? COLOR_TAB : primary ? hovered ? 0xFFE8D3A2 : accent
                : hovered ? COLOR_ROW_HOVER : COLOR_TAB);
        modern.fillRoundRect(left, top, right, bottom, 4);
        strokePanel(modern, left, top, right, bottom, 4, border);
        PdaGlyphs.Icon icon = glyph == null ? null : switch (glyph) {
            case PLAY -> PdaGlyphs.Icon.ARROW;
            case CONFIRM -> PdaGlyphs.Icon.CHECK;
            case TRASH -> PdaGlyphs.Icon.TRASH;
            case INFO -> PdaGlyphs.Icon.INFO;
            case PAY -> PdaGlyphs.Icon.COIN;
            case MAP -> PdaGlyphs.Icon.TARGET;
        };
        if (icon != null) {
            PdaGlyphs.draw(modern, icon, left + 10, top + (bottom - top - 13) / 2.0F,
                    13, enabled ? primary ? 0xFF0B0F0E : COLOR_MUTED : COLOR_DIM);
        }
        float textY = top + (bottom - top - (hint == null ? labelSize : labelSize + 9)) * .5F;
        drawTextCentered(graphics, label, icon == null ? left : left + 30, icon == null ? right : right - 6, textY,
                !enabled ? COLOR_DIM : primary ? 0xFF0B0F0E : accent, labelSize);
        if (hint != null) {
            drawTextCentered(graphics, hint, left + 30, right - 6, textY + 12,
                    enabled && primary ? 0xFF3A352A : COLOR_DIM, 6);
        }
    }

    /** Quiet danger segment: refusal never looks like the main card action. */
    private void drawRefuseButton(ExtendedGuiGraphics modern, GuiGraphics graphics,
                                  int left, int top, int right, int bottom,
                                  boolean hovered, boolean enabled, boolean armed) {
        int accent = enabled ? COLOR_DANGER : COLOR_DIM;
        modern.setColor(!enabled ? COLOR_TAB : armed ? COLOR_ROW_ACTIVE
                : hovered ? COLOR_ROW_HOVER : COLOR_TAB);
        modern.fillRoundRect(left, top, right, bottom, 4);
        strokePanel(modern, left, top, right, bottom, 4,
                !enabled ? COLOR_CARD_BORDER : armed || hovered ? COLOR_DANGER : COLOR_LINE);
        PdaGlyphs.draw(modern, PdaGlyphs.Icon.TRASH, left + 8, top + (bottom - top - 12) / 2.0F,
                12, accent);
        drawControlText(graphics, Component.translatable(armed
                        ? "pda.examplemod.contract.refuse_confirm" : "pda.examplemod.contract.refuse"),
                left + 24, top, right - 4, bottom, accent, 8);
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

    /** Rows use quiet surfaces and a narrow selection marker. */
    private void drawFlatRow(ExtendedGuiGraphics modern, GuiGraphics graphics,
                             int left, int top, int right, int bottom,
                             boolean selected, boolean hovered) {
        modern.setColor(selected ? COLOR_ROW_ACTIVE : hovered ? COLOR_ROW_HOVER : COLOR_TAB);
        modern.fillRoundRect(left, top, right, bottom, 4);
        strokePanel(modern, left, top, right, bottom, 4,
                selected ? COLOR_ACCENT_SOFT : hovered ? COLOR_LINE : COLOR_CARD_BORDER);
        if (selected) {
            modern.setColor(COLOR_ACCENT);
            modern.fillRoundRect(left + .5F, top + 6, left + 2, bottom - 6, .75F);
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

    private int navLeft(int index) { return CONTENT_LEFT + index * 106; }

    private Tab tabAt(double x, double y) {
        for (int index = 0; index < VISIBLE_TABS.size(); index++) {
            if (inside(x, y, navLeft(index), 46, navLeft(index) + 98, 79)) return VISIBLE_TABS.get(index);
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
        if (right <= x) return;
        int available = Math.max(0, (int) Math.floor((right - x) * 9.0F / size));
        drawText(graphics, NotificationPresentation.fit(font, text, available), x, y, color, size);
    }

    private void drawText(GuiGraphics graphics, Component text, float x, float y,
                          int color, int size) {
        // Anchor in design space before scaling the glyphs; retain fractional positions.
        graphics.pose().pushPose();
        float scale = size / 9.0F;
        graphics.pose().translate(x, y, 0);
        graphics.pose().scale(scale, scale, 1.0F);
        graphics.drawString(font, text.getString(), 0, 0, color, false);
        graphics.pose().popPose();
    }

    private void drawText(GuiGraphics graphics, String text, float x, float y,
                          int color, int size) {
        drawText(graphics, Component.literal(text), x, y, color, size);
    }

    private void drawTextCentered(GuiGraphics graphics, Component text, int left, int right,
                                   float y, int color, int size) {
        float scaledWidth = font.width(text.getString()) * (size / 9.0F);
        // Never let centered labels spill past the block they belong to.
        float x = left + (right - left - scaledWidth) * .5F;
        if (scaledWidth > right - left) {
            drawTextTruncated(graphics, text.getString(), left, right, Math.round(y), color, size);
            return;
        }
        drawText(graphics, text, x, y, color, size);
    }

    private void drawControlText(GuiGraphics graphics, Component text, int left, int top,
                                 int right, int bottom, int color, int size) {
        drawTextCentered(graphics, text, left, right, top + (bottom - top - size) * .5F, color, size);
    }

    private void drawTextRight(GuiGraphics graphics, Component text, int right, int y,
                               int color, int size) {
        float scaledWidth = font.width(text.getString()) * (size / 9.0F);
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
        if (urgency == null || urgency.isBlank() || "REGULAR".equalsIgnoreCase(urgency)) {
            return null;
        }
        return Component.translatable("pda.examplemod.task.urgency.badge."
                + urgency.toLowerCase(Locale.ROOT));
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
        return com.example.examplemod.pda.OfferEconomy.moneyFor(row.baseMoney());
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
        refuseArmedId = "";
        if (rows.isEmpty()) {
            return;
        }
        TaskRow row = rows.get(selectedTask);
        if (!row.active()) {
            if (!PdaClient.refreshAllowed()) return;
            PdaClient.requestStartTask(row.id());
            ProjectYUiSounds.confirm();
        } else if (canSubmitContract(row)) {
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

    /** Preserve contract identity and its visual row position across server updates. */
    private void syncTaskSelection(List<TaskRow> rows) {
        for (int index = 0; index < rows.size(); index++) {
            if (taskKey(rows.get(index)).equals(selectedTaskId)) {
                if (index != selectedTask) taskScroll.shift(
                        (index / PdaContractBoard.COLUMNS - selectedTask / PdaContractBoard.COLUMNS)
                                * (double) PdaContractBoard.STRIDE, rows.size());
                selectedTask = index;
                taskScroll.clampTo(rows.size());
                return;
            }
        }
        selectTask(clampTask(selectedTask, rows.size()), rows);
        taskScroll.clampTo(rows.size());
    }

    private String taskKey(TaskRow row) {
        return (row.active() ? "task:" : "offer:") + row.id();
    }

    private boolean selectTask(int index, List<TaskRow> rows) {
        selectedTask = clampTask(index, rows.size());
        String id = rows.isEmpty() ? "" : taskKey(rows.get(selectedTask));
        if (id.equals(selectedTaskId)) return false;
        selectedTaskId = id;
        refuseArmedId = "";
        return true;
    }

    private void revealSelectedTask(int size) {
        taskScroll.reveal(selectedTask, size);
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
        graphics.fill(left, top, right, bottom, 0xFF080C0A);
    }

    private Vector3f designMouse() {
        return new Vector3f(cursor.x(), cursor.y(), 0);
    }

    @Override
    public void mouseMoved(double mouseX, double mouseY) {
        if (cursorCapture.active() && minecraft.isWindowActive()) {
            cursor.move(mouseX, mouseY, layoutScale);
            if (taskScrollbarDragging && activeTab == Tab.TASKS && !mapMode
                    && !closing && PdaDeviceScene.ready()) {
                taskScroll.dragThumb(cursor.y(), taskScrollbarGrab, taskRows().size());
            }
            if (mapMode && mapView != null && !closing && PdaDeviceScene.ready()) {
                mapView.move(cursor.x(), cursor.y());
            }
        }
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            cursor.pressed(false);
            taskScrollbarDragging = false;
            if (mapView != null) mapView.stopDrag();
        }
        return true;
    }

    private void syncCursorCapture() {
        if (minecraft.screen != this || !minecraft.isWindowActive() || minecraft.getOverlay() != null) {
            taskScrollbarDragging = false;
            taskScrollNanos = 0;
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
                    : cursor.pressed() ? 0xFFE8D3A2 : COLOR_ACCENT;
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
        RAID("pda.examplemod.nav.raid", true),
        TASKS("pda.examplemod.nav.tasks", true),
        CONTACTS("pda.examplemod.nav.contacts", false),
        HISTORY("pda.examplemod.nav.history", true),
        NOTIFICATIONS("pda.examplemod.nav.notifications", true),
        /** Hidden for now: the notes data, layout and texts stay, the section is simply not shown. */
        NOTES("pda.examplemod.nav.notes", false);

        private final String labelKey;
        private final boolean visible;

        Tab(String labelKey, boolean visible) {
            this.labelKey = labelKey;
            this.visible = visible;
        }

        private boolean visible() {
            return visible;
        }
    }
}
