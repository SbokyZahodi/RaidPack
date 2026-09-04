package com.example.examplemod.client;

import com.example.examplemod.network.SyncPdaReputationPacket;
import com.example.examplemod.pda.ProjectYPdaCatalog;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.Locale;

/**
 * Field-grade PDA interface.
 *
 * <p>The screen is intentionally drawn in a design space so the same layout
 * survives different GUI scales. Modern UI supplies the rounded surfaces;
 * vanilla GuiGraphics remains responsible for crisp text and small technical
 * marks. The data shown here is a view of the existing server-synchronised
 * PDA state, not a second gameplay model.</p>
 */
public final class ProjectYPdaScreen extends Screen {
    private static final int DESIGN_WIDTH = 960;
    private static final int DESIGN_HEIGHT = 540;

    private static final int SHELL_LEFT = 18;
    private static final int SHELL_TOP = 16;
    private static final int SHELL_RIGHT = 942;
    private static final int SHELL_BOTTOM = 524;
    private static final int SCREEN_LEFT = 29;
    private static final int SCREEN_TOP = 27;
    private static final int SCREEN_RIGHT = 931;
    private static final int SCREEN_BOTTOM = 513;

    private static final int HEADER_TOP = 31;
    private static final int NAV_TOP = 99;
    private static final int NAV_LEFT = 40;
    private static final int NAV_RIGHT = 180;
    private static final int NAV_BOTTOM = 487;
    private static final int MAIN_LEFT = 193;
    private static final int MAIN_RIGHT = 920;
    private static final int CONTENT_TOP = 101;
    private static final int CONTENT_BOTTOM = 487;

    private static final int TASK_LIST_LEFT = MAIN_LEFT;
    private static final int TASK_LIST_RIGHT = 529;
    private static final int TASK_DETAIL_LEFT = 542;
    private static final int CONTACT_LIST_RIGHT = 414;
    private static final int CONTACT_DETAIL_LEFT = 426;
    private static final int MAP_LEFT = MAIN_LEFT;
    private static final int MAP_RIGHT = 678;
    private static final int MAP_DETAIL_LEFT = 690;

    private static final int TASK_ROW_TOP = 141;
    private static final int TASK_ROW_HEIGHT = 60;
    private static final int TASK_ROW_GAP = 5;
    private static final int CONTACT_ROW_TOP = 147;
    private static final int CONTACT_ROW_HEIGHT = 43;
    private static final int CONTACT_ROW_GAP = 5;
    private static final int MAP_TOP = 128;
    private static final int MAP_BOTTOM = 487;
    private static final int MAP_WORLD_RADIUS = 512;

    private static final int COLOR_BACKDROP = 0xD7070B0C;
    private static final int COLOR_SHELL = 0xFF101718;
    private static final int COLOR_SCREEN = 0xF511191A;
    private static final int COLOR_PANEL = 0xF1192425;
    private static final int COLOR_ROW = 0xE61A2627;
    private static final int COLOR_ROW_HOVER = 0xF32B3A38;
    private static final int COLOR_ROW_SELECTED = 0xF43A4035;
    private static final int COLOR_TEXT = 0xFFF1EEE5;
    private static final int COLOR_MUTED = 0xFFB0B9B3;
    private static final int COLOR_DIM = 0xFF71817B;
    private static final int COLOR_FAINT = 0xFF40504C;
    private static final int COLOR_ACCENT = 0xFFFFB04A;
    private static final int COLOR_ACCENT_BRIGHT = 0xFFFFC36A;
    private static final int COLOR_ACCENT_SOFT = 0xFF8D6B3B;
    private static final int COLOR_ACCENT_GLOW = 0x553E2D1C;
    private static final int COLOR_GREEN = 0xFF9CCDA3;
    private static final int COLOR_TEAL = 0xFF78B0A2;

    private float layoutScale = 1.0F;
    private float originX;
    private float originY;
    private Tab activeTab = Tab.OVERVIEW;
    private int selectedContact;
    private int selectedTask;

    public ProjectYPdaScreen() {
        super(Component.translatable("screen.examplemod.pda"));
    }

    @Override
    protected void init() {
        updateLayout();
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        updateLayout();
        double designMouseX = toDesignX(mouseX);
        double designMouseY = toDesignY(mouseY);

        graphics.fill(0, 0, width, height, COLOR_BACKDROP);
        graphics.pose().pushPose();
        graphics.pose().translate(originX, originY, 0.0F);
        graphics.pose().scale(layoutScale, layoutScale, 1.0F);
        try {
            ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
            drawBackdrop(graphics);
            drawShell(graphics, modern);
            drawHeader(graphics, modern, designMouseX, designMouseY);
            drawNavigation(graphics, modern, designMouseX, designMouseY);
            switch (activeTab) {
                case OVERVIEW -> drawOverview(graphics, modern, designMouseX, designMouseY);
                case CONTACTS -> drawContacts(graphics, modern, designMouseX, designMouseY);
                case TASKS -> drawTasks(graphics, modern, designMouseX, designMouseY);
                case MAP -> drawMap(graphics, modern, designMouseX, designMouseY);
            }
        } finally {
            graphics.pose().popPose();
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            return true;
        }

        double designMouseX = toDesignX(mouseX);
        double designMouseY = toDesignY(mouseY);
        if (inside(designMouseX, designMouseY, SCREEN_RIGHT - 72, HEADER_TOP + 7,
                SCREEN_RIGHT - 12, HEADER_TOP + 38)) {
            onClose();
            return true;
        }

        Tab clickedTab = navigationAt(designMouseX, designMouseY);
        if (clickedTab != null) {
            activeTab = clickedTab;
            return true;
        }

        if (activeTab == Tab.CONTACTS) {
            int contact = contactAt(designMouseX, designMouseY);
            if (contact >= 0) {
                selectedContact = contact;
            }
        } else if (activeTab == Tab.TASKS) {
            int task = taskAt(designMouseX, designMouseY);
            if (task >= 0) {
                selectedTask = task;
            } else if (inside(designMouseX, designMouseY, TASK_DETAIL_LEFT + 12, 438,
                    MAIN_RIGHT - 12, 476)) {
                activateSelectedTask();
            }
        } else if (activeTab == Tab.MAP) {
            SyncPdaReputationPacket.TaskSnapshot marker = mapTaskAt(designMouseX, designMouseY);
            if (marker != null) {
                int taskIndex = taskIndex(marker.taskId());
                if (taskIndex >= 0) {
                    selectedTask = taskIndex;
                    activeTab = Tab.TASKS;
                }
            }
        } else if (activeTab == Tab.OVERVIEW) {
            int task = overviewTaskAt(designMouseX, designMouseY);
            if (task >= 0) {
                selectedTask = task;
                activeTab = Tab.TASKS;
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
        if (keyCode >= GLFW.GLFW_KEY_1 && keyCode <= GLFW.GLFW_KEY_4) {
            activeTab = Tab.values()[keyCode - GLFW.GLFW_KEY_1];
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ENTER && activeTab == Tab.TASKS) {
            activateSelectedTask();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_LEFT || keyCode == GLFW.GLFW_KEY_RIGHT) {
            int direction = keyCode == GLFW.GLFW_KEY_RIGHT ? 1 : -1;
            activeTab = Tab.values()[Math.floorMod(activeTab.ordinal() + direction,
                    Tab.values().length)];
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
                selectedTask = Math.floorMod(selectedTask + direction,
                        ProjectYPdaPrototypeData.TASKS.size());
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private void drawBackdrop(GuiGraphics graphics) {
        graphics.fill(0, 0, DESIGN_WIDTH, DESIGN_HEIGHT, 0xFF080D0E);
        for (int y = 0; y < DESIGN_HEIGHT; y += 4) {
            graphics.fill(0, y, DESIGN_WIDTH, y + 1, 0x101B2524);
        }
        for (int x = 0; x < DESIGN_WIDTH; x += 48) {
            graphics.fill(x, 0, x + 1, DESIGN_HEIGHT, 0x0C4F655C);
        }
    }

    private void drawShell(GuiGraphics graphics, ExtendedGuiGraphics modern) {
        modern.setColor(0x603D514B);
        modern.fillRoundRect(SHELL_LEFT - 2, SHELL_TOP - 1, SHELL_RIGHT + 2,
                SHELL_BOTTOM + 1, 10.0F);
        modern.setColor(COLOR_SHELL);
        modern.fillRoundRect(SHELL_LEFT, SHELL_TOP, SHELL_RIGHT, SHELL_BOTTOM, 8.0F);
        modern.setColor(COLOR_SCREEN);
        modern.fillRoundRect(SCREEN_LEFT, SCREEN_TOP, SCREEN_RIGHT, SCREEN_BOTTOM, 5.0F);

        graphics.fill(SCREEN_LEFT + 17, SCREEN_TOP + 58, SCREEN_RIGHT - 17, SCREEN_TOP + 59,
                COLOR_ACCENT_SOFT);
        graphics.fill(SCREEN_LEFT + 17, SCREEN_BOTTOM - 16, SCREEN_RIGHT - 17, SCREEN_BOTTOM - 15,
                COLOR_ACCENT_GLOW);
        graphics.fill(SCREEN_LEFT + 1, SCREEN_TOP + 16, SCREEN_LEFT + 2, SCREEN_BOTTOM - 16,
                0x3A334B47);
        graphics.fill(SCREEN_RIGHT - 2, SCREEN_TOP + 16, SCREEN_RIGHT - 1, SCREEN_BOTTOM - 16,
                0x3A334B47);
        drawCornerBrackets(graphics, SCREEN_LEFT + 7, SCREEN_TOP + 7, SCREEN_RIGHT - 7,
                SCREEN_BOTTOM - 7, COLOR_TEAL);
    }

    private void drawHeader(GuiGraphics graphics, ExtendedGuiGraphics modern,
                            double mouseX, double mouseY) {
        drawBrandMark(graphics, modern, 52, 53, COLOR_ACCENT);
        drawText(graphics, Component.translatable("pda.examplemod.header.title"),
                75, 36, COLOR_TEXT, 17);
        drawSignalBars(graphics, 744, 38, COLOR_GREEN);
        drawText(graphics, Component.translatable("pda.examplemod.header.signal.value"),
                759, 37, COLOR_GREEN, 7);
        drawText(graphics, currentDimension(), 649, 58, COLOR_MUTED, 7);
        drawText(graphics, currentClock(), 759, 58, COLOR_ACCENT_BRIGHT, 8);

        boolean hovered = inside(mouseX, mouseY, SCREEN_RIGHT - 72, HEADER_TOP + 7,
                SCREEN_RIGHT - 12, HEADER_TOP + 38);
        fillRoundRect(modern, SCREEN_RIGHT - 70, HEADER_TOP + 6, SCREEN_RIGHT - 12,
                HEADER_TOP + 39, hovered ? COLOR_ROW_HOVER : 0x5A1E2A29, 3.0F);
        graphics.fill(SCREEN_RIGHT - 60, HEADER_TOP + 17, SCREEN_RIGHT - 58, HEADER_TOP + 29,
                hovered ? COLOR_ACCENT_BRIGHT : COLOR_ACCENT);
        graphics.fill(SCREEN_RIGHT - 56, HEADER_TOP + 17, SCREEN_RIGHT - 54, HEADER_TOP + 29,
                hovered ? COLOR_ACCENT_BRIGHT : COLOR_ACCENT);
        drawText(graphics, Component.translatable("pda.examplemod.close"),
                SCREEN_RIGHT - 47, HEADER_TOP + 17, hovered ? COLOR_TEXT : COLOR_DIM, 7);
    }

    private void drawNavigation(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                double mouseX, double mouseY) {
        drawPanel(graphics, modern, NAV_LEFT, NAV_TOP, NAV_RIGHT, NAV_BOTTOM);
        for (int index = 0; index < Tab.values().length; index++) {
            Tab tab = Tab.values()[index];
            int top = NAV_TOP + 15 + index * 62;
            boolean selected = activeTab == tab;
            boolean hovered = inside(mouseX, mouseY, NAV_LEFT + 8, top, NAV_RIGHT - 8, top + 52);
            int fill = selected ? COLOR_ROW_SELECTED : hovered ? COLOR_ROW_HOVER : 0x351A2928;
            fillRoundRect(modern, NAV_LEFT + 8, top, NAV_RIGHT - 8, top + 52, fill, 3.0F);
            graphics.fill(NAV_LEFT + 8, top + 8, NAV_LEFT + 11, top + 44,
                    selected ? COLOR_ACCENT : COLOR_FAINT);
            drawNavIcon(graphics, modern, tab, NAV_LEFT + 29, top + 26,
                    selected ? COLOR_ACCENT : COLOR_DIM);
            drawText(graphics, Component.translatable(tab.labelKey),
                    NAV_LEFT + 47, top + 20, selected ? COLOR_TEXT : COLOR_MUTED, 8);
            drawText(graphics, String.format(Locale.ROOT, "%02d", index + 1),
                    NAV_RIGHT - 32, top + 21, selected ? COLOR_ACCENT : COLOR_FAINT, 7);
        }

    }

    private void drawOverview(GuiGraphics graphics, ExtendedGuiGraphics modern,
                              double mouseX, double mouseY) {
        drawText(graphics, Component.translatable("pda.examplemod.overview.title"),
                MAIN_LEFT, CONTENT_TOP + 12, COLOR_TEXT, 16);

        drawPanel(graphics, modern, 193, 166, 416, 225);
        drawText(graphics, Component.translatable("pda.examplemod.overview.connection"),
                209, 181, COLOR_DIM, 7);
        drawText(graphics, Component.translatable("pda.examplemod.overview.online"),
                209, 198, COLOR_GREEN, 11);
        drawPulse(graphics, modern, 378, 193, COLOR_GREEN);
        drawText(graphics, Component.translatable("pda.examplemod.overview.sync"),
                209, 216, COLOR_MUTED, 7);

        drawPanel(graphics, modern, 426, 166, 650, 225);
        drawText(graphics, Component.translatable("pda.examplemod.overview.operations"),
                442, 181, COLOR_DIM, 7);
        drawText(graphics, String.valueOf(PdaClient.activeTasks().size()), 442, 195,
                COLOR_ACCENT_BRIGHT, 20);
        drawMiniBars(graphics, 442, 222, PdaClient.activeTasks().size(), 4, COLOR_ACCENT);

        drawPanel(graphics, modern, 660, 166, 920, 225);
        drawText(graphics, Component.translatable("pda.examplemod.overview.location"),
                676, 181, COLOR_DIM, 7);
        drawText(graphics, currentDimension(), 676, 198, COLOR_TEAL, 9);
        drawText(graphics, currentCoordinates(), 676, 218, COLOR_MUTED, 7);
        drawText(graphics, Component.translatable("pda.examplemod.overview.session"),
                676, 235, COLOR_DIM, 6);
        drawText(graphics, currentClock(), 838, 232, COLOR_ACCENT, 8);

        drawPanel(graphics, modern, 193, 237, 650, 487);
        drawText(graphics, Component.translatable("pda.examplemod.overview.activity"),
                209, 252, COLOR_TEXT, 10);
        drawText(graphics, Component.translatable("pda.examplemod.overview.activity_count",
                        ProjectYPdaPrototypeData.TASKS.size()), 512, 254, COLOR_DIM, 7);
        graphics.fill(209, 271, 634, 272, 0x573B514C);
        for (int index = 0; index < ProjectYPdaPrototypeData.TASKS.size(); index++) {
            ProjectYPdaPrototypeData.Task task = ProjectYPdaPrototypeData.TASKS.get(index);
            int top = 279 + index * 48;
            boolean hovered = overviewTaskAt(mouseX, mouseY) == index;
            drawCompactTask(graphics, modern, task, index, 209, top, 634, hovered);
        }

        drawPanel(graphics, modern, 660, 237, 920, 487);
        drawText(graphics, Component.translatable("pda.examplemod.overview.contacts"),
                676, 252, COLOR_TEXT, 10);
        graphics.fill(676, 286, 904, 287, 0x573B514C);
        for (int index = 0; index < ProjectYPdaPrototypeData.CONTACTS.size(); index++) {
            ProjectYPdaPrototypeData.Contact contact = ProjectYPdaPrototypeData.CONTACTS.get(index);
            int top = 295 + index * 35;
            drawContactSummary(graphics, modern, contact, 676, top, 904);
        }
    }

    private void drawContacts(GuiGraphics graphics, ExtendedGuiGraphics modern,
                              double mouseX, double mouseY) {
        drawText(graphics, Component.translatable("pda.examplemod.contacts.title"),
                MAIN_LEFT, CONTENT_TOP + 12, COLOR_TEXT, 16);

        drawPanel(graphics, modern, MAIN_LEFT, 166, CONTACT_LIST_RIGHT, CONTENT_BOTTOM);
        drawText(graphics, Component.translatable("pda.examplemod.contacts.count",
                        ProjectYPdaPrototypeData.CONTACTS.size()),
                MAIN_LEFT + 16, 199, COLOR_DIM, 7);
        graphics.fill(MAIN_LEFT + 16, 217, CONTACT_LIST_RIGHT - 16, 218, 0x573B514C);

        for (int index = 0; index < ProjectYPdaPrototypeData.CONTACTS.size(); index++) {
            ProjectYPdaPrototypeData.Contact contact = ProjectYPdaPrototypeData.CONTACTS.get(index);
            int top = CONTACT_ROW_TOP + 83 + index * (CONTACT_ROW_HEIGHT + CONTACT_ROW_GAP);
            boolean selected = selectedContact == index;
            boolean hovered = inside(mouseX, mouseY, MAIN_LEFT + 10, top,
                    CONTACT_LIST_RIGHT - 10, top + CONTACT_ROW_HEIGHT);
            drawContactRow(graphics, modern, contact, index, MAIN_LEFT + 10, top,
                    CONTACT_LIST_RIGHT - 10, selected, hovered);
        }

        ProjectYPdaPrototypeData.Contact contact = ProjectYPdaPrototypeData.CONTACTS.get(selectedContact);
        int reputation = PdaClient.reputationFor(contact.traderIndex());
        drawPanel(graphics, modern, CONTACT_DETAIL_LEFT, 166, MAIN_RIGHT, CONTENT_BOTTOM);
        drawContactPortrait(graphics, modern, CONTACT_DETAIL_LEFT + 47, 232,
                contact.icon(), COLOR_ACCENT);
        drawText(graphics, contact.name(), CONTACT_DETAIL_LEFT + 86, 204, COLOR_TEXT, 20);
        drawText(graphics, contact.role(), CONTACT_DETAIL_LEFT + 88, 232, COLOR_ACCENT, 8);
        drawStatusChip(graphics, modern, contact.status(), CONTACT_DETAIL_LEFT + 86, 252);
        graphics.fill(CONTACT_DETAIL_LEFT + 20, 284, MAIN_RIGHT - 20, 285, COLOR_ACCENT_SOFT);

        drawText(graphics, Component.translatable("pda.examplemod.contact.reputation"),
                CONTACT_DETAIL_LEFT + 20, 300, COLOR_DIM, 7);
        drawText(graphics, Component.translatable("pda.examplemod.contact.reputation.value",
                        reputation), MAIN_RIGHT - 145, 299, COLOR_ACCENT_BRIGHT, 9);
        drawMeter(graphics, CONTACT_DETAIL_LEFT + 20, 318, MAIN_RIGHT - 20, 326,
                reputationProgress(reputation), COLOR_ACCENT);
        drawText(graphics, Component.translatable("pda.examplemod.contact.reputation.min"),
                CONTACT_DETAIL_LEFT + 20, 334, COLOR_FAINT, 6);
        drawText(graphics, Component.translatable("pda.examplemod.contact.reputation.max"),
                MAIN_RIGHT - 45, 334, COLOR_FAINT, 6);

        drawPanel(graphics, modern, CONTACT_DETAIL_LEFT + 20, 359, MAIN_RIGHT - 20, 467);
        drawSignalBars(graphics, CONTACT_DETAIL_LEFT + 43, 387, statusColor(contact.status()));
        drawText(graphics, contact.status(), CONTACT_DETAIL_LEFT + 82, 382,
                statusColor(contact.status()), 9);
        drawText(graphics, Component.translatable("pda.examplemod.contact.channel"),
                CONTACT_DETAIL_LEFT + 82, 407, COLOR_DIM, 7);
    }

    private void drawTasks(GuiGraphics graphics, ExtendedGuiGraphics modern,
                           double mouseX, double mouseY) {
        drawText(graphics, Component.translatable("pda.examplemod.tasks.title"),
                MAIN_LEFT, CONTENT_TOP + 12, COLOR_TEXT, 16);

        drawPanel(graphics, modern, TASK_LIST_LEFT, 166, TASK_LIST_RIGHT, CONTENT_BOTTOM);
        drawText(graphics, Component.translatable("pda.examplemod.tasks.count",
                        ProjectYPdaPrototypeData.TASKS.size()),
                TASK_LIST_LEFT + 16, 199, COLOR_DIM, 7);
        graphics.fill(TASK_LIST_LEFT + 16, 217, TASK_LIST_RIGHT - 16, 218, 0x573B514C);

        for (int index = 0; index < ProjectYPdaPrototypeData.TASKS.size(); index++) {
            ProjectYPdaPrototypeData.Task task = ProjectYPdaPrototypeData.TASKS.get(index);
            int top = TASK_ROW_TOP + 83 + index * (TASK_ROW_HEIGHT + TASK_ROW_GAP);
            boolean selected = selectedTask == index;
            boolean hovered = inside(mouseX, mouseY, TASK_LIST_LEFT + 10, top,
                    TASK_LIST_RIGHT - 10, top + TASK_ROW_HEIGHT);
            drawTaskRow(graphics, modern, task, index, TASK_LIST_LEFT + 10, top,
                    TASK_LIST_RIGHT - 10, selected, hovered);
        }

        ProjectYPdaPrototypeData.Task task = ProjectYPdaPrototypeData.TASKS.get(selectedTask);
        boolean active = PdaClient.isTaskActive(task.id());
        drawPanel(graphics, modern, TASK_DETAIL_LEFT, 166, MAIN_RIGHT, CONTENT_BOTTOM);
        drawText(graphics, task.title(), TASK_DETAIL_LEFT + 20, 203, COLOR_TEXT, 15);
        drawStatusChip(graphics, modern, taskStatus(task), TASK_DETAIL_LEFT + 20, 235);
        graphics.fill(TASK_DETAIL_LEFT + 20, 267, MAIN_RIGHT - 20, 268, COLOR_ACCENT_SOFT);

        drawText(graphics, Component.translatable("pda.examplemod.task.objective_label"),
                TASK_DETAIL_LEFT + 20, 283, COLOR_DIM, 7);
        drawWrappedText(graphics, task.description(), TASK_DETAIL_LEFT + 20, 301,
                MAIN_RIGHT - 20, COLOR_MUTED, 8, 13);

        drawText(graphics, Component.translatable("pda.examplemod.task.reward_label"),
                TASK_DETAIL_LEFT + 20, 347, COLOR_DIM, 7);
        drawText(graphics, Component.translatable("pda.examplemod.task.reward",
                        task.reputationReward(), task.moneyReward()),
                TASK_DETAIL_LEFT + 20, 365, COLOR_ACCENT_BRIGHT, 9);

        if (active) {
            drawText(graphics, Component.translatable("pda.examplemod.task.target",
                            PdaClient.taskTarget(task.id())),
                    TASK_DETAIL_LEFT + 20, 389, COLOR_MUTED, 7);
            drawText(graphics, progressText(task), MAIN_RIGHT - 150, 389, COLOR_GREEN, 7);
            drawMeter(graphics, TASK_DETAIL_LEFT + 20, 405, MAIN_RIGHT - 20, 412,
                    taskProgress(task), COLOR_GREEN);
        }

        boolean actionHovered = inside(mouseX, mouseY, TASK_DETAIL_LEFT + 12, 438,
                MAIN_RIGHT - 12, 476);
        drawTaskAction(graphics, modern, task, actionHovered);
    }

    private void drawMap(GuiGraphics graphics, ExtendedGuiGraphics modern,
                         double mouseX, double mouseY) {
        drawText(graphics, Component.translatable("pda.examplemod.map.title"),
                MAIN_LEFT, CONTENT_TOP + 12, COLOR_TEXT, 16);

        drawPanel(graphics, modern, MAP_LEFT, MAP_TOP, MAP_RIGHT, MAP_BOTTOM);
        drawMapSurface(graphics, modern, mouseX, mouseY);

        drawPanel(graphics, modern, MAP_DETAIL_LEFT, MAP_TOP, MAIN_RIGHT, MAP_BOTTOM);
        drawText(graphics, Component.translatable("pda.examplemod.map.legend"),
                MAP_DETAIL_LEFT + 16, MAP_TOP + 16, COLOR_TEXT, 10);
        drawText(graphics, Component.translatable("pda.examplemod.map.legend_hint"),
                MAP_DETAIL_LEFT + 16, MAP_TOP + 34, COLOR_DIM, 6);
        graphics.fill(MAP_DETAIL_LEFT + 16, MAP_TOP + 53, MAIN_RIGHT - 16, MAP_TOP + 54,
                0x573B514C);

        List<SyncPdaReputationPacket.TaskSnapshot> activeTasks = PdaClient.activeTasks();
        if (activeTasks.isEmpty()) {
            drawMapEmptyState(graphics, modern, MAP_DETAIL_LEFT + 16, MAP_TOP + 91);
        } else {
            for (int index = 0; index < Math.min(activeTasks.size(), 5); index++) {
                SyncPdaReputationPacket.TaskSnapshot snapshot = activeTasks.get(index);
                ProjectYPdaPrototypeData.Task task = taskFor(snapshot.taskId());
                int top = MAP_TOP + 70 + index * 57;
                boolean hovered = mapTaskAt(mouseX, mouseY) == snapshot;
                drawMapTaskRow(graphics, modern, snapshot, task, index,
                        MAP_DETAIL_LEFT + 12, top, MAIN_RIGHT - 12, hovered);
            }
        }
    }

    private void drawMapSurface(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                double mouseX, double mouseY) {
        graphics.fill(MAP_LEFT + 1, MAP_TOP + 1, MAP_RIGHT - 1, MAP_BOTTOM - 1, 0xF0162827);
        for (int x = MAP_LEFT + 17; x < MAP_RIGHT - 10; x += 32) {
            graphics.fill(x, MAP_TOP + 11, x + 1, MAP_BOTTOM - 11, 0x433D6A60);
        }
        for (int y = MAP_TOP + 11; y < MAP_BOTTOM - 10; y += 32) {
            graphics.fill(MAP_LEFT + 11, y, MAP_RIGHT - 11, y + 1, 0x433D6A60);
        }

        drawText(graphics, Component.translatable("pda.examplemod.map.north"),
                MAP_RIGHT - 35, MAP_TOP + 15, COLOR_ACCENT, 8);
        drawLine(graphics, MAP_LEFT + 36, MAP_TOP + 281, MAP_RIGHT - 34, MAP_TOP + 44,
                0x754D7269);
        drawLine(graphics, MAP_LEFT + 50, MAP_TOP + 52, MAP_RIGHT - 40, MAP_TOP + 299,
                0x6344605B);
        drawLine(graphics, MAP_LEFT + 25, MAP_TOP + 171, MAP_RIGHT - 18, MAP_TOP + 171,
                0x3B5E8278);
        drawLine(graphics, MAP_LEFT + 260, MAP_TOP + 18, MAP_LEFT + 260, MAP_BOTTOM - 20,
                0x3B5E8278);

        drawMapLandmark(graphics, modern, MAP_LEFT + 93, MAP_TOP + 92, COLOR_TEAL);
        drawMapLandmark(graphics, modern, MAP_LEFT + 392, MAP_TOP + 223, COLOR_ACCENT_SOFT);
        drawMapLandmark(graphics, modern, MAP_LEFT + 176, MAP_TOP + 303, COLOR_TEAL);

        int playerX = MAP_LEFT + (MAP_RIGHT - MAP_LEFT) / 2;
        int playerY = MAP_TOP + (MAP_BOTTOM - MAP_TOP) / 2 + 14;
        drawMapPlayer(graphics, modern, playerX, playerY);
        drawText(graphics, Component.translatable("pda.examplemod.map.you"),
                playerX + 12, playerY - 4, COLOR_GREEN, 6);

        List<SyncPdaReputationPacket.TaskSnapshot> activeTasks = PdaClient.activeTasks();
        for (int index = 0; index < activeTasks.size(); index++) {
            SyncPdaReputationPacket.TaskSnapshot snapshot = activeTasks.get(index);
            int[] marker = mapMarker(snapshot);
            boolean hovered = mapTaskAt(mouseX, mouseY) == snapshot;
            drawMapMarker(graphics, modern, marker[0], marker[1], index + 1,
                    hovered ? COLOR_ACCENT_BRIGHT : COLOR_ACCENT);
        }

        if (activeTasks.isEmpty()) {
            drawTextCentered(graphics, Component.translatable("pda.examplemod.map.no_markers"),
                    MAP_LEFT + 45, MAP_RIGHT - 45, MAP_TOP + 179, COLOR_DIM, 8);
            drawTextCentered(graphics, Component.translatable("pda.examplemod.map.no_markers_hint"),
                    MAP_LEFT + 45, MAP_RIGHT - 45, MAP_TOP + 201, COLOR_FAINT, 6);
        }
        drawText(graphics, currentCoordinates(), MAP_LEFT + 16, MAP_BOTTOM - 22,
                COLOR_MUTED, 6);
        drawText(graphics, Component.translatable("pda.examplemod.map.scale"),
                MAP_RIGHT - 103, MAP_BOTTOM - 22, COLOR_DIM, 6);
    }

    private void drawContactRow(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                ProjectYPdaPrototypeData.Contact contact, int index,
                                int left, int top, int right, boolean selected, boolean hovered) {
        int rowColor = selected ? COLOR_ROW_SELECTED : hovered ? COLOR_ROW_HOVER : COLOR_ROW;
        fillRoundRect(modern, left, top, right, top + CONTACT_ROW_HEIGHT, rowColor, 3.0F);
        graphics.fill(left, top + 1, left + 3, top + CONTACT_ROW_HEIGHT - 1,
                selected ? COLOR_ACCENT : COLOR_ACCENT_SOFT);
        drawText(graphics, String.format(Locale.ROOT, "%02d", index + 1),
                left + 13, top + 17, selected ? COLOR_ACCENT : COLOR_FAINT, 7);
        drawContactIcon(graphics, modern, contact.icon(), left + 43, top + 26,
                selected ? COLOR_ACCENT_BRIGHT : COLOR_MUTED);
        drawText(graphics, contact.name(), left + 68, top + 10,
                selected ? COLOR_TEXT : COLOR_MUTED, 10);
        drawText(graphics, contact.role(), left + 68, top + 29, COLOR_DIM, 6);
        drawSignalDot(graphics, modern, right - 22, top + 26, statusColor(contact.status()));
    }

    private void drawContactSummary(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                    ProjectYPdaPrototypeData.Contact contact,
                                    int left, int top, int right) {
        drawContactIcon(graphics, modern, contact.icon(), left + 11, top + 14, COLOR_TEAL);
        drawText(graphics, contact.name(), left + 28, top + 4, COLOR_MUTED, 8);
        drawText(graphics, contact.role(), left + 28, top + 20, COLOR_DIM, 6);
        drawMeter(graphics, right - 77, top + 11, right - 20, top + 16,
                reputationProgress(PdaClient.reputationFor(contact.traderIndex())), COLOR_TEAL);
    }

    private void drawCompactTask(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                 ProjectYPdaPrototypeData.Task task, int index,
                                 int left, int top, int right, boolean hovered) {
        fillRoundRect(modern, left, top, right, top + 40,
                hovered ? COLOR_ROW_HOVER : 0xB51A2929, 3.0F);
        drawTaskIcon(graphics, modern, task.type(), left + 22, top + 20,
                taskStatusColor(task));
        drawText(graphics, task.title(), left + 42, top + 8, COLOR_TEXT, 8);
        drawText(graphics, taskStatus(task), left + 42, top + 24,
                taskStatusColor(task), 6);
        drawText(graphics, String.format(Locale.ROOT, "%02d", index + 1),
                right - 25, top + 13, COLOR_FAINT, 7);
    }

    private void drawTaskRow(GuiGraphics graphics, ExtendedGuiGraphics modern,
                             ProjectYPdaPrototypeData.Task task, int index,
                             int left, int top, int right, boolean selected, boolean hovered) {
        int rowColor = selected ? COLOR_ROW_SELECTED : hovered ? COLOR_ROW_HOVER : COLOR_ROW;
        fillRoundRect(modern, left, top, right, top + TASK_ROW_HEIGHT, rowColor, 3.0F);
        graphics.fill(left, top + 1, left + 3, top + TASK_ROW_HEIGHT - 1,
                selected ? COLOR_ACCENT : COLOR_ACCENT_SOFT);
        drawText(graphics, String.format(Locale.ROOT, "%02d", index + 1),
                left + 13, top + 17, selected ? COLOR_ACCENT : COLOR_FAINT, 7);
        drawTaskIcon(graphics, modern, task.type(), left + 45, top + 30,
                selected ? COLOR_ACCENT_BRIGHT : COLOR_MUTED);
        drawText(graphics, task.title(), left + 70, top + 11,
                selected ? COLOR_TEXT : COLOR_MUTED, 9);
        drawText(graphics, taskType(task), left + 70, top + 33, COLOR_DIM, 6);
        drawStatusChip(graphics, modern, taskStatus(task), right - 116, top + 20);
    }

    private void drawMapTaskRow(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                SyncPdaReputationPacket.TaskSnapshot snapshot,
                                ProjectYPdaPrototypeData.Task task, int index,
                                int left, int top, int right, boolean hovered) {
        fillRoundRect(modern, left, top, right, top + 47,
                hovered ? COLOR_ROW_HOVER : 0x9D1A2929, 3.0F);
        drawMapMarker(graphics, modern, left + 18, top + 23, index + 1,
                hovered ? COLOR_ACCENT_BRIGHT : COLOR_ACCENT);
        if (task != null) {
            drawText(graphics, task.title(), left + 37, top + 8, COLOR_TEXT, 7);
        } else {
            drawText(graphics, snapshot.taskId(), left + 37, top + 8, COLOR_TEXT, 7);
        }
        drawText(graphics, Component.translatable("pda.examplemod.map.marker",
                        snapshot.targetX(), snapshot.targetZ()), left + 37, top + 25,
                COLOR_MUTED, 6);
    }

    private void drawMapEmptyState(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                   int x, int y) {
        drawPulse(graphics, modern, x + 91, y + 8, COLOR_FAINT);
        drawTextCentered(graphics, Component.translatable("pda.examplemod.map.empty"),
                x + 20, MAIN_RIGHT - 20, y + 30, COLOR_MUTED, 7);
        drawTextCentered(graphics, Component.translatable("pda.examplemod.map.empty_hint"),
                x + 20, MAIN_RIGHT - 20, y + 49, COLOR_FAINT, 6);
    }

    private void drawTaskAction(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                ProjectYPdaPrototypeData.Task task, boolean hovered) {
        boolean active = PdaClient.isTaskActive(task.id());
        int fill = active ? 0x5A274035 : hovered ? COLOR_ACCENT : COLOR_ACCENT_SOFT;
        fillRoundRect(modern, TASK_DETAIL_LEFT + 12, 438, MAIN_RIGHT - 12, 476, fill, 3.0F);
        int textColor = active ? COLOR_GREEN : hovered ? COLOR_SHELL : COLOR_TEXT;
        Component label = active
                ? Component.translatable("pda.examplemod.task.active_action")
                : PdaClient.isTaskCompleted(task.id())
                ? Component.translatable("pda.examplemod.task.repeat")
                : Component.translatable("pda.examplemod.task.accept");
        drawTextCentered(graphics, label, TASK_DETAIL_LEFT + 24, MAIN_RIGHT - 24,
                452, textColor, 8);
        if (!active) {
            graphics.fill(TASK_DETAIL_LEFT + 25, 468, MAIN_RIGHT - 25, 469,
                    hovered ? 0x883B2A16 : 0x553A2918);
        }
    }

    private void drawStatusChip(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                Component text, int x, int y) {
        String value = text.getString();
        String lower = value.toLowerCase(Locale.ROOT);
        int width = Math.max(57, textWidth(value, 6) + 16);
        int color = lower.contains("работ") || lower.contains("progress")
                ? COLOR_GREEN : lower.contains("выполн") || lower.contains("complete")
                ? COLOR_TEAL : COLOR_ACCENT;
        fillRoundRect(modern, x, y - 4, x + width, y + 14, 0x5931453D, 3.0F);
        graphics.fill(x + 6, y + 4, x + 8, y + 6, color);
        drawText(graphics, text, x + 13, y, color, 6);
    }

    private void drawContactPortrait(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                     int centerX, int centerY,
                                     ProjectYPdaPrototypeData.ContactIcon icon, int color) {
        modern.setColor(0x74364B45);
        modern.fillRoundRect(centerX - 28, centerY - 28, centerX + 28, centerY + 28, 27.0F);
        modern.setColor(0x813B594F);
        modern.fillRoundRect(centerX - 23, centerY - 23, centerX + 23, centerY + 23, 23.0F);
        drawContactIcon(graphics, modern, icon, centerX, centerY, color);
    }

    private void drawContactIcon(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                 ProjectYPdaPrototypeData.ContactIcon icon,
                                 int centerX, int centerY, int color) {
        modern.setColor(0x51344742);
        modern.fillRoundRect(centerX - 12, centerY - 12, centerX + 12, centerY + 12, 3.0F);
        switch (icon) {
            case COIN -> {
                graphics.fill(centerX - 5, centerY - 8, centerX + 5, centerY - 6, color);
                graphics.fill(centerX - 7, centerY - 6, centerX + 7, centerY + 6, color);
                graphics.fill(centerX - 5, centerY + 6, centerX + 5, centerY + 8, color);
                graphics.fill(centerX - 1, centerY - 4, centerX + 2, centerY + 4, 0xFF654B2E);
            }
            case CRATE -> {
                strokeRect(graphics, centerX - 8, centerY - 8, centerX + 8, centerY + 8, color);
                graphics.fill(centerX - 1, centerY - 7, centerX + 1, centerY + 7, color);
                graphics.fill(centerX - 7, centerY - 1, centerX + 7, centerY + 1, color);
            }
            case BARS -> {
                graphics.fill(centerX - 8, centerY + 4, centerX - 4, centerY + 8, color);
                graphics.fill(centerX - 2, centerY - 1, centerX + 2, centerY + 8, color);
                graphics.fill(centerX + 4, centerY - 8, centerX + 8, centerY + 8, color);
            }
            case COMPASS -> {
                graphics.fill(centerX - 1, centerY - 9, centerX + 1, centerY + 9, color);
                graphics.fill(centerX - 9, centerY - 1, centerX + 9, centerY + 1, color);
                graphics.fill(centerX - 5, centerY - 5, centerX - 2, centerY - 2, color);
                graphics.fill(centerX + 2, centerY + 2, centerX + 5, centerY + 5, color);
            }
            case BIRD -> {
                graphics.fill(centerX - 8, centerY - 1, centerX + 5, centerY + 5, color);
                graphics.fill(centerX - 2, centerY - 6, centerX + 4, centerY + 1, color);
                graphics.fill(centerX + 5, centerY - 1, centerX + 10, centerY + 1, color);
                graphics.fill(centerX - 10, centerY - 6, centerX - 6, centerY + 1, color);
                graphics.fill(centerX + 1, centerY - 3, centerX + 3, centerY - 1, 0xFF182223);
            }
        }
    }

    private void drawTaskIcon(GuiGraphics graphics, ExtendedGuiGraphics modern,
                              ProjectYPdaCatalog.Type type, int centerX, int centerY, int color) {
        modern.setColor(0x52394B45);
        modern.fillRoundRect(centerX - 11, centerY - 11, centerX + 11, centerY + 11, 4.0F);
        if (type == null) {
            graphics.fill(centerX - 5, centerY - 1, centerX + 5, centerY + 1, color);
            return;
        }
        switch (type) {
            case TERRITORY_CHECK -> {
                graphics.fill(centerX - 7, centerY - 1, centerX + 7, centerY + 1, color);
                graphics.fill(centerX - 1, centerY - 7, centerX + 1, centerY + 7, color);
                graphics.fill(centerX - 5, centerY - 5, centerX - 2, centerY - 2, color);
                graphics.fill(centerX + 2, centerY + 2, centerX + 5, centerY + 5, color);
            }
            case SQUAD_HUNT -> {
                graphics.fill(centerX - 7, centerY - 5, centerX + 7, centerY + 5, color);
                graphics.fill(centerX - 4, centerY - 8, centerX + 4, centerY + 8, color);
                graphics.fill(centerX - 2, centerY - 2, centerX + 2, centerY + 2, 0xFF192526);
            }
            case SUPPLY_DELIVERY -> strokeRect(graphics, centerX - 7, centerY - 7,
                    centerX + 7, centerY + 7, color);
            case INFORMANT_EXTRACTION -> {
                graphics.fill(centerX - 7, centerY - 5, centerX + 7, centerY - 3, color);
                graphics.fill(centerX - 7, centerY + 3, centerX + 7, centerY + 5, color);
                graphics.fill(centerX - 1, centerY - 3, centerX + 1, centerY + 3, color);
            }
        }
    }

    private void drawNavIcon(GuiGraphics graphics, ExtendedGuiGraphics modern, Tab tab,
                             int centerX, int centerY, int color) {
        switch (tab) {
            case OVERVIEW -> {
                graphics.fill(centerX - 8, centerY - 7, centerX - 4, centerY + 7, color);
                graphics.fill(centerX - 1, centerY - 3, centerX + 3, centerY + 7, color);
                graphics.fill(centerX + 6, centerY - 10, centerX + 10, centerY + 7, color);
            }
            case CONTACTS -> {
                modern.setColor(color);
                modern.fillRoundRect(centerX - 8, centerY - 8, centerX + 8, centerY + 8, 8.0F);
                graphics.fill(centerX - 2, centerY - 2, centerX + 3, centerY + 3, 0xFF1A2526);
                graphics.fill(centerX - 5, centerY + 5, centerX + 6, centerY + 7, color);
            }
            case TASKS -> {
                graphics.fill(centerX - 8, centerY - 7, centerX + 9, centerY - 5, color);
                graphics.fill(centerX - 8, centerY - 1, centerX + 9, centerY + 1, color);
                graphics.fill(centerX - 8, centerY + 5, centerX + 9, centerY + 7, color);
                graphics.fill(centerX - 11, centerY - 7, centerX - 9, centerY - 5, color);
                graphics.fill(centerX - 11, centerY - 1, centerX - 9, centerY + 1, color);
                graphics.fill(centerX - 11, centerY + 5, centerX - 9, centerY + 7, color);
            }
            case MAP -> {
                graphics.fill(centerX - 8, centerY - 7, centerX - 5, centerY + 7, color);
                graphics.fill(centerX - 1, centerY - 7, centerX + 2, centerY + 7, color);
                graphics.fill(centerX + 6, centerY - 7, centerX + 9, centerY + 7, color);
                graphics.fill(centerX - 5, centerY - 1, centerX - 1, centerY + 1, color);
                graphics.fill(centerX + 2, centerY + 4, centerX + 6, centerY + 6, color);
            }
        }
    }

    private void drawBrandMark(GuiGraphics graphics, ExtendedGuiGraphics modern,
                               int centerX, int centerY, int color) {
        modern.setColor(0x5D3A4D46);
        modern.fillRoundRect(centerX - 17, centerY - 17, centerX + 17, centerY + 17, 17.0F);
        modern.setColor(0x81476158);
        modern.fillRoundRect(centerX - 12, centerY - 12, centerX + 12, centerY + 12, 12.0F);
        graphics.fill(centerX - 8, centerY - 1, centerX + 8, centerY + 1, color);
        graphics.fill(centerX - 1, centerY - 8, centerX + 1, centerY + 8, color);
        graphics.fill(centerX - 5, centerY - 5, centerX - 2, centerY - 2, color);
        graphics.fill(centerX + 2, centerY + 2, centerX + 5, centerY + 5, color);
    }

    private void drawMapLandmark(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                 int x, int y, int color) {
        modern.setColor(0x463F665D);
        modern.fillRoundRect(x - 8, y - 8, x + 8, y + 8, 8.0F);
        graphics.fill(x - 2, y - 2, x + 3, y + 3, color);
    }

    private void drawMapPlayer(GuiGraphics graphics, ExtendedGuiGraphics modern, int x, int y) {
        modern.setColor(0x563F6C56);
        modern.fillRoundRect(x - 13, y - 13, x + 13, y + 13, 13.0F);
        graphics.fill(x - 2, y - 10, x + 2, y + 10, COLOR_GREEN);
        graphics.fill(x - 10, y - 2, x + 10, y + 2, COLOR_GREEN);
        graphics.fill(x - 3, y - 3, x + 3, y + 3, COLOR_SCREEN);
    }

    private void drawMapMarker(GuiGraphics graphics, ExtendedGuiGraphics modern,
                               int x, int y, int number, int color) {
        modern.setColor(0x503E5C50);
        modern.fillRoundRect(x - 12, y - 12, x + 12, y + 12, 12.0F);
        graphics.fill(x - 2, y - 7, x + 3, y + 7, color);
        graphics.fill(x - 7, y - 2, x + 8, y + 3, color);
        drawTextCentered(graphics, Component.literal(String.valueOf(number)),
                x - 6, x + 7, y - 4, COLOR_SHELL, 6);
    }

    private void drawCornerBrackets(GuiGraphics graphics, int left, int top, int right,
                                    int bottom, int color) {
        int length = 11;
        graphics.fill(left, top, left + length, top + 1, color);
        graphics.fill(left, top, left + 1, top + length, color);
        graphics.fill(right - length, top, right, top + 1, color);
        graphics.fill(right - 1, top, right, top + length, color);
        graphics.fill(left, bottom - 1, left + length, bottom, color);
        graphics.fill(left, bottom - length, left + 1, bottom, color);
        graphics.fill(right - length, bottom - 1, right, bottom, color);
        graphics.fill(right - 1, bottom - length, right, bottom, color);
    }

    private void drawSignalBars(GuiGraphics graphics, int x, int y, int color) {
        for (int index = 0; index < 4; index++) {
            int height = 4 + index * 3;
            graphics.fill(x + index * 7, y + 12 - height, x + index * 7 + 4, y + 12,
                    color);
        }
    }

    private void drawSignalDot(GuiGraphics graphics, ExtendedGuiGraphics modern,
                              int x, int y, int color) {
        modern.setColor(0x59374A44);
        modern.fillRoundRect(x - 6, y - 6, x + 6, y + 6, 6.0F);
        graphics.fill(x - 2, y - 2, x + 3, y + 3, color);
    }

    private void drawPulse(GuiGraphics graphics, ExtendedGuiGraphics modern,
                           int x, int y, int color) {
        modern.setColor(0x40394E46);
        modern.fillRoundRect(x - 12, y - 12, x + 12, y + 12, 12.0F);
        graphics.fill(x - 4, y - 4, x + 5, y + 5, color);
        graphics.fill(x - 14, y - 1, x - 10, y + 2, color);
        graphics.fill(x + 10, y - 1, x + 14, y + 2, color);
    }

    private void drawMiniBars(GuiGraphics graphics, int x, int y, int value,
                              int max, int color) {
        for (int index = 0; index < max; index++) {
            int fill = index < value ? color : COLOR_FAINT;
            graphics.fill(x + index * 27, y, x + index * 27 + 20, y + 5, fill);
        }
    }

    private void drawMeter(GuiGraphics graphics, int left, int top, int right, int bottom,
                           float progress, int color) {
        graphics.fill(left, top, right, bottom, 0xA92A3735);
        int filledRight = left + Math.round((right - left)
                * Math.max(0.0F, Math.min(1.0F, progress)));
        if (filledRight > left) {
            graphics.fill(left, top, filledRight, bottom, color);
        }
        graphics.fill(left, top, right, top + 1, 0x663F6257);
    }

    private void drawLine(GuiGraphics graphics, int x1, int y1, int x2, int y2, int color) {
        int steps = Math.max(Math.abs(x2 - x1), Math.abs(y2 - y1));
        if (steps == 0) {
            graphics.fill(x1, y1, x1 + 1, y1 + 1, color);
            return;
        }
        for (int index = 0; index <= steps; index++) {
            int x = x1 + (x2 - x1) * index / steps;
            int y = y1 + (y2 - y1) * index / steps;
            graphics.fill(x, y, x + 2, y + 2, color);
        }
    }

    private void drawPanel(GuiGraphics graphics, ExtendedGuiGraphics modern,
                           int left, int top, int right, int bottom) {
        modern.setColor(0x593C514B);
        modern.fillRoundRect(left - 1, top - 1, right + 1, bottom + 1, 5.0F);
        modern.setColor(COLOR_PANEL);
        modern.fillRoundRect(left, top, right, bottom, 4.0F);
        graphics.fill(left + 10, top + 2, right - 10, top + 3, 0x4C668078);
        graphics.fill(left + 2, top + 15, left + 3, bottom - 12, 0x221F3733);
    }

    private void fillRoundRect(ExtendedGuiGraphics modern, int left, int top,
                               int right, int bottom, int color, float radius) {
        modern.setColor(color);
        modern.fillRoundRect(left, top, right, bottom, radius);
    }

    private void strokeRect(GuiGraphics graphics, int left, int top, int right,
                            int bottom, int color) {
        graphics.fill(left, top, right, top + 2, color);
        graphics.fill(left, bottom - 2, right, bottom, color);
        graphics.fill(left, top, left + 2, bottom, color);
        graphics.fill(right - 2, top, right, bottom, color);
    }

    private void drawWrappedText(GuiGraphics graphics, Component text, int x, int y,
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
        }
    }

    private void drawText(GuiGraphics graphics, Component text, int x, int y,
                          int color, int size) {
        graphics.pose().pushPose();
        float scale = size / 9.0F;
        graphics.pose().scale(scale, scale, 1.0F);
        graphics.drawString(font, text, Math.round(x / scale), Math.round(y / scale),
                color, true);
        graphics.pose().popPose();
    }

    private void drawText(GuiGraphics graphics, String text, int x, int y,
                          int color, int size) {
        drawText(graphics, Component.literal(text), x, y, color, size);
    }

    private void drawTextCentered(GuiGraphics graphics, Component text, int left, int right,
                                  int y, int color, int size) {
        int scaledWidth = Math.round(font.width(text) * (size / 9.0F));
        drawText(graphics, text, left + (right - left - scaledWidth) / 2, y, color, size);
    }

    private int textWidth(String text, int size) {
        return Math.round(font.width(text) * (size / 9.0F));
    }

    private Component taskStatus(ProjectYPdaPrototypeData.Task task) {
        if (PdaClient.isTaskActive(task.id())) {
            return Component.translatable("pda.examplemod.task.active");
        }
        if (PdaClient.isTaskCompleted(task.id())) {
            return Component.translatable("pda.examplemod.task.completed");
        }
        return task.status();
    }

    private Component taskType(ProjectYPdaPrototypeData.Task task) {
        if (task.type() == null) {
            return Component.translatable("pda.examplemod.task.type.unknown");
        }
        return Component.translatable("pda.examplemod.task.type."
                + task.type().name().toLowerCase(Locale.ROOT));
    }

    private Component progressText(ProjectYPdaPrototypeData.Task task) {
        int progress = PdaClient.taskProgress(task.id());
        int required = PdaClient.taskRequired(task.id());
        if (task.type() == ProjectYPdaCatalog.Type.TERRITORY_CHECK) {
            progress /= 20;
            required = Math.max(1, required / 20);
        }
        return Component.translatable("pda.examplemod.task.progress", progress, required);
    }

    private float taskProgress(ProjectYPdaPrototypeData.Task task) {
        int required = PdaClient.taskRequired(task.id());
        if (required <= 0) {
            return 0.0F;
        }
        int progress = PdaClient.taskProgress(task.id());
        if (task.type() == ProjectYPdaCatalog.Type.TERRITORY_CHECK) {
            progress /= 20;
            required = Math.max(1, required / 20);
        }
        return progress / (float) required;
    }

    private int taskStatusColor(ProjectYPdaPrototypeData.Task task) {
        if (PdaClient.isTaskActive(task.id())) {
            return COLOR_GREEN;
        }
        if (PdaClient.isTaskCompleted(task.id())) {
            return COLOR_TEAL;
        }
        return COLOR_ACCENT;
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
        if (selectedTask < 0 || selectedTask >= ProjectYPdaPrototypeData.TASKS.size()) {
            return;
        }
        ProjectYPdaPrototypeData.Task task = ProjectYPdaPrototypeData.TASKS.get(selectedTask);
        if (!PdaClient.isTaskActive(task.id())) {
            PdaClient.requestStartTask(task.id());
        }
    }

    private int contactAt(double mouseX, double mouseY) {
        for (int index = 0; index < ProjectYPdaPrototypeData.CONTACTS.size(); index++) {
            int top = CONTACT_ROW_TOP + 83 + index * (CONTACT_ROW_HEIGHT + CONTACT_ROW_GAP);
            if (inside(mouseX, mouseY, MAIN_LEFT + 10, top,
                    CONTACT_LIST_RIGHT - 10, top + CONTACT_ROW_HEIGHT)) {
                return index;
            }
        }
        return -1;
    }

    private int taskAt(double mouseX, double mouseY) {
        for (int index = 0; index < ProjectYPdaPrototypeData.TASKS.size(); index++) {
            int top = TASK_ROW_TOP + 83 + index * (TASK_ROW_HEIGHT + TASK_ROW_GAP);
            if (inside(mouseX, mouseY, TASK_LIST_LEFT + 10, top,
                    TASK_LIST_RIGHT - 10, top + TASK_ROW_HEIGHT)) {
                return index;
            }
        }
        return -1;
    }

    private int overviewTaskAt(double mouseX, double mouseY) {
        for (int index = 0; index < ProjectYPdaPrototypeData.TASKS.size(); index++) {
            int top = 279 + index * 48;
            if (inside(mouseX, mouseY, 209, top, 634, top + 40)) {
                return index;
            }
        }
        return -1;
    }

    private Tab navigationAt(double mouseX, double mouseY) {
        for (int index = 0; index < Tab.values().length; index++) {
            int top = NAV_TOP + 15 + index * 62;
            if (inside(mouseX, mouseY, NAV_LEFT + 8, top, NAV_RIGHT - 8, top + 52)) {
                return Tab.values()[index];
            }
        }
        return null;
    }

    private SyncPdaReputationPacket.TaskSnapshot mapTaskAt(double mouseX, double mouseY) {
        List<SyncPdaReputationPacket.TaskSnapshot> activeTasks = PdaClient.activeTasks();
        for (SyncPdaReputationPacket.TaskSnapshot snapshot : activeTasks) {
            int[] marker = mapMarker(snapshot);
            if (Math.abs(mouseX - marker[0]) <= 14 && Math.abs(mouseY - marker[1]) <= 14) {
                return snapshot;
            }
        }
        return null;
    }

    private int[] mapMarker(SyncPdaReputationPacket.TaskSnapshot snapshot) {
        double playerX = minecraft.player == null ? 0.0D : minecraft.player.getX();
        double playerZ = minecraft.player == null ? 0.0D : minecraft.player.getZ();
        double relativeX = (snapshot.targetX() - playerX) / MAP_WORLD_RADIUS;
        double relativeZ = (snapshot.targetZ() - playerZ) / MAP_WORLD_RADIUS;
        int mapCenterX = MAP_LEFT + (MAP_RIGHT - MAP_LEFT) / 2;
        int mapCenterY = MAP_TOP + (MAP_BOTTOM - MAP_TOP) / 2 + 14;
        int radiusX = (MAP_RIGHT - MAP_LEFT) / 2 - 27;
        int radiusY = (MAP_BOTTOM - MAP_TOP) / 2 - 27;
        int x = mapCenterX + (int) Math.round(Math.max(-1.0D, Math.min(1.0D, relativeX)) * radiusX);
        int y = mapCenterY + (int) Math.round(Math.max(-1.0D, Math.min(1.0D, relativeZ)) * radiusY);
        return new int[]{x, y};
    }

    private int taskIndex(String taskId) {
        for (int index = 0; index < ProjectYPdaPrototypeData.TASKS.size(); index++) {
            if (ProjectYPdaPrototypeData.TASKS.get(index).id().equals(taskId)) {
                return index;
            }
        }
        return -1;
    }

    private ProjectYPdaPrototypeData.Task taskFor(String taskId) {
        int index = taskIndex(taskId);
        return index < 0 ? null : ProjectYPdaPrototypeData.TASKS.get(index);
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
        OVERVIEW("pda.examplemod.nav.overview"),
        CONTACTS("pda.examplemod.nav.contacts"),
        TASKS("pda.examplemod.nav.tasks"),
        MAP("pda.examplemod.nav.map");

        private final String labelKey;

        Tab(String labelKey) {
            this.labelKey = labelKey;
        }
    }
}
