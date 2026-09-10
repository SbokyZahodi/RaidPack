package com.example.examplemod.client;

import com.example.examplemod.pda.ProjectYPdaCatalog;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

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

    private static final int TASK_ROW_TOP = 141;
    private static final int TASK_ROW_HEIGHT = 60;
    private static final int TASK_ROW_GAP = 5;
    private static final int CONTACT_ROW_TOP = 147;
    private static final int CONTACT_ROW_HEIGHT = 43;
    private static final int CONTACT_ROW_GAP = 5;

    private static final int RAID_MAP_LEFT = MAIN_LEFT;
    private static final int RAID_MAP_RIGHT = 560;
    private static final int RAID_DETAIL_LEFT = 572;
    private static final int RAID_DEPLOY_LEFT = RAID_DETAIL_LEFT;
    private static final int RAID_PREVIEW_LEFT = RAID_MAP_LEFT + 12;
    private static final int RAID_PREVIEW_RIGHT = RAID_MAP_RIGHT - 12;
    private static final int RAID_PREVIEW_TOP = 208;
    private static final int RAID_PREVIEW_BOTTOM = 338;
    private static final int RAID_CARD_TOP = 166;
    private static final int RAID_CARD_HEIGHT = 32;
    private static final int RAID_MOD_TOP = 208;
    private static final int RAID_MOD_HEIGHT = 62;
    private static final int RAID_MOD_GAP = 6;

    // GLASS: dark stalker glass — translucent bodies, teal identity kept.
    private static final int COLOR_BACKDROP = 0xA8080B10;
    private static final int COLOR_SHELL = 0xB311161E;
    private static final int COLOR_SCREEN = 0xB311161E;
    private static final int COLOR_PANEL = GlassTheme.TEAL_PANEL;
    private static final int COLOR_ROW = GlassTheme.TEAL_ROW;
    private static final int COLOR_ROW_HOVER = GlassTheme.TEAL_ROW_HOVER;
    private static final int COLOR_ROW_SELECTED = 0xA625443F;
    private static final int COLOR_TEXT = 0xFFF1F5F9;
    private static final int COLOR_MUTED = 0xFFBBC7D6;
    private static final int COLOR_DIM = 0xFF99AABE;
    private static final int COLOR_FAINT = 0xFF536477;
    private static final int COLOR_ACCENT = 0xFF73E2C2;
    private static final int COLOR_ACCENT_BRIGHT = 0xFFA1F2DA;
    private static final int COLOR_ACCENT_SOFT = 0xFF385B56;
    private static final int COLOR_ACCENT_GLOW = 0x553E2D1C;
    private static final int COLOR_GREEN = 0xFF91D9AD;
    private static final int COLOR_TEAL = 0xFF87BFE5;

    private float layoutScale = 1.0F;
    private float originX;
    private float originY;
    private Tab activeTab = Tab.OVERVIEW;
    private int selectedContact;
    private int selectedTask;
    private int selectedRaid;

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
                case RAID -> drawRaid(graphics, modern, designMouseX, designMouseY);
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
        } else if (activeTab == Tab.RAID) {
            int raid = raidAt(designMouseX, designMouseY);
            if (raid >= 0) {
                selectedRaid = raid;
            } else if (inside(designMouseX, designMouseY, RAID_DEPLOY_LEFT + 12, 438,
                    MAIN_RIGHT - 12, 476)) {
                deployToRaid();
            }
        } else if (activeTab == Tab.OVERVIEW) {
            int contact = overviewContactAt(designMouseX, designMouseY);
            if (contact >= 0) {
                selectedContact = contact;
                activeTab = Tab.CONTACTS;
            }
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
        if (keyCode == GLFW.GLFW_KEY_ENTER && activeTab == Tab.RAID) {
            deployToRaid();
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
            if (activeTab == Tab.RAID) {
                selectedRaid = Math.floorMod(selectedRaid + direction,
                        Math.max(1, ProjectYPdaPrototypeData.RAID_MAPS.size()));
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
        GlassTheme.drawBackdrop(graphics, DESIGN_WIDTH, DESIGN_HEIGHT);
    }

    private void drawShell(GuiGraphics graphics, ExtendedGuiGraphics modern) {
        GlassTheme.drawGlassBody(modern, graphics, SHELL_LEFT - 1, SHELL_TOP - 1,
                SHELL_RIGHT + 1, SHELL_BOTTOM + 1, 14.0F, COLOR_SHELL, 0x662A3442);
        graphics.fill(40, 85, 920, 86, 0xFF2A3442);
        drawText(graphics, Component.translatable("pda.examplemod.controls"), 48, 501, COLOR_DIM, 8);
    }

    private void drawHeader(GuiGraphics graphics, ExtendedGuiGraphics modern,
                            double mouseX, double mouseY) {
        drawBrandMark(graphics, modern, 55, 53, COLOR_ACCENT);
        drawText(graphics, "PROJECT Y", 82, 36, COLOR_TEXT, 16);
        drawText(graphics, Component.translatable("pda.examplemod.header.title"), 83, 59, COLOR_DIM, 8);
        drawText(graphics, currentDimension(), 650, 39, COLOR_MUTED, 9);
        drawText(graphics, currentClock(), 650, 57, COLOR_ACCENT, 10);
        boolean hovered = inside(mouseX, mouseY, SCREEN_RIGHT - 72, HEADER_TOP + 7,
                SCREEN_RIGHT - 12, HEADER_TOP + 38);
        fillRoundRect(modern, SCREEN_RIGHT - 72, HEADER_TOP + 7, SCREEN_RIGHT - 12,
                HEADER_TOP + 38, hovered ? COLOR_ROW_HOVER : COLOR_ROW, 7);
        drawTextCentered(graphics, Component.translatable("pda.examplemod.close"),
                SCREEN_RIGHT - 72, SCREEN_RIGHT - 12, 49, COLOR_TEXT, 8);
    }

    private void drawNavigation(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                double mouseX, double mouseY) {
        drawPanel(graphics, modern, NAV_LEFT, NAV_TOP, NAV_RIGHT, NAV_BOTTOM);
        for (int index = 0; index < Tab.values().length; index++) {
            Tab tab = Tab.values()[index];
            int top = NAV_TOP + 15 + index * 58;
            boolean selected = activeTab == tab;
            boolean hovered = inside(mouseX, mouseY, NAV_LEFT + 8, top, NAV_RIGHT - 8, top + 52);
            int fill = selected ? COLOR_ROW_SELECTED : hovered ? COLOR_ROW_HOVER : COLOR_PANEL;
            fillRoundRect(modern, NAV_LEFT + 8, top, NAV_RIGHT - 8, top + 52, fill, 3.0F);
            graphics.fill(NAV_LEFT + 8, top + 8, NAV_LEFT + 11, top + 44,
                    selected ? COLOR_ACCENT : COLOR_PANEL);
            drawNavIcon(graphics, modern, tab, NAV_LEFT + 29, top + 26,
                    selected ? COLOR_ACCENT : COLOR_DIM);
            drawText(graphics, Component.translatable(tab.labelKey),
                    NAV_LEFT + 47, top + 20, selected ? COLOR_TEXT : COLOR_MUTED, 8);
        }

    }

    private void drawOverview(GuiGraphics graphics, ExtendedGuiGraphics modern,
                              double mouseX, double mouseY) {
        drawText(graphics, Component.translatable("pda.examplemod.overview.title"), MAIN_LEFT, 112, COLOR_TEXT, 20);
        drawText(graphics, Component.translatable("pda.examplemod.overview.hint"), MAIN_LEFT, 140, COLOR_MUTED, 9);
        drawPanel(graphics, modern, 193, 166, 416, 231);
        drawText(graphics, Component.translatable("pda.examplemod.overview.operations"), 209, 180, COLOR_MUTED, 8);
        drawText(graphics, String.valueOf(PdaClient.activeTasks().size()), 209, 198, COLOR_ACCENT, 22);
        drawPanel(graphics, modern, 428, 166, 650, 231);
        drawText(graphics, Component.translatable("pda.examplemod.overview.contacts"), 444, 180, COLOR_MUTED, 8);
        drawText(graphics, String.valueOf(ProjectYPdaPrototypeData.CONTACTS.size()), 444, 198, COLOR_TEXT, 22);
        drawPanel(graphics, modern, 662, 166, 920, 231);
        drawText(graphics, Component.translatable("pda.examplemod.overview.location"), 678, 180, COLOR_MUTED, 8);
        drawText(graphics, currentDimension(), 678, 196, COLOR_TEXT, 10);
        drawText(graphics, currentCoordinates(), 678, 215, COLOR_DIM, 8);
        drawPanel(graphics, modern, 193, 245, 650, 487);
        drawText(graphics, Component.translatable("pda.examplemod.overview.activity"), 209, 259, COLOR_TEXT, 12);
        for (int index = 0; index < ProjectYPdaPrototypeData.TASKS.size(); index++) {
            drawCompactTask(graphics, modern, ProjectYPdaPrototypeData.TASKS.get(index), index,
                    209, 289 + index * 46, 634, overviewTaskAt(mouseX, mouseY) == index);
        }
        drawPanel(graphics, modern, 662, 245, 920, 487);
        drawText(graphics, Component.translatable("pda.examplemod.nav.contacts"), 678, 259, COLOR_TEXT, 12);
        for (int index = 0; index < ProjectYPdaPrototypeData.CONTACTS.size(); index++) {
            int top = 289 + index * 36;
            if (overviewContactAt(mouseX, mouseY) == index) {
                fillRoundRect(modern, 672, top, 910, top + 33, COLOR_ROW_HOVER, 6);
            }
            drawContactSummary(graphics, modern, ProjectYPdaPrototypeData.CONTACTS.get(index), 684, top, 904);
        }
    }

    private int overviewContactAt(double x, double y) {
        for (int i = 0; i < ProjectYPdaPrototypeData.CONTACTS.size(); i++) {
            if (inside(x, y, 672, 289 + i * 36, 910, 322 + i * 36)) return i;
        }
        return -1;
    }

    private void drawContacts(GuiGraphics graphics, ExtendedGuiGraphics modern,
                              double mouseX, double mouseY) {
        drawText(graphics, Component.translatable("pda.examplemod.contacts.title"),
                MAIN_LEFT, CONTENT_TOP + 12, COLOR_TEXT, 16);

        drawPanel(graphics, modern, MAIN_LEFT, 166, CONTACT_LIST_RIGHT, CONTENT_BOTTOM);
        drawText(graphics, Component.translatable("pda.examplemod.contacts.count",
                        ProjectYPdaPrototypeData.CONTACTS.size()),
                MAIN_LEFT + 16, 184, COLOR_DIM, 9);
        graphics.fill(MAIN_LEFT + 16, 201, CONTACT_LIST_RIGHT - 16, 202, 0x573B514C);

        for (int index = 0; index < ProjectYPdaPrototypeData.CONTACTS.size(); index++) {
            ProjectYPdaPrototypeData.Contact contact = ProjectYPdaPrototypeData.CONTACTS.get(index);
            int top = CONTACT_ROW_TOP + 69 + index * (CONTACT_ROW_HEIGHT + CONTACT_ROW_GAP);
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
                TASK_LIST_LEFT + 16, 184, COLOR_DIM, 9);
        graphics.fill(TASK_LIST_LEFT + 16, 201, TASK_LIST_RIGHT - 16, 202, 0x573B514C);

        for (int index = 0; index < ProjectYPdaPrototypeData.TASKS.size(); index++) {
            ProjectYPdaPrototypeData.Task task = ProjectYPdaPrototypeData.TASKS.get(index);
            int top = TASK_ROW_TOP + 69 + index * (TASK_ROW_HEIGHT + TASK_ROW_GAP);
            boolean selected = selectedTask == index;
            boolean hovered = inside(mouseX, mouseY, TASK_LIST_LEFT + 10, top,
                    TASK_LIST_RIGHT - 10, top + TASK_ROW_HEIGHT);
            drawTaskRow(graphics, modern, task, index, TASK_LIST_LEFT + 10, top,
                    TASK_LIST_RIGHT - 10, selected, hovered);
        }

        ProjectYPdaPrototypeData.Task task = ProjectYPdaPrototypeData.TASKS.get(selectedTask);
        boolean active = PdaClient.isTaskActive(task.id());
        drawPanel(graphics, modern, TASK_DETAIL_LEFT, 166, MAIN_RIGHT, CONTENT_BOTTOM);
        drawWrappedText(graphics, task.title(), TASK_DETAIL_LEFT + 20, 184, MAIN_RIGHT - 20, COLOR_TEXT, 14, 19);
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
            drawText(graphics, progressText(task), TASK_DETAIL_LEFT + 20, 410, COLOR_GREEN, 8);
            drawMeter(graphics, TASK_DETAIL_LEFT + 20, 426, MAIN_RIGHT - 20, 429,
                    taskProgress(task), COLOR_GREEN);
        }

        boolean actionHovered = inside(mouseX, mouseY, TASK_DETAIL_LEFT + 12, 438,
                MAIN_RIGHT - 12, 476);
        drawTaskAction(graphics, modern, task, actionHovered);
    }

    private void drawRaid(GuiGraphics graphics, ExtendedGuiGraphics modern,
                          double mouseX, double mouseY) {
        drawText(graphics, Component.translatable("pda.examplemod.raid.title"),
                MAIN_LEFT, CONTENT_TOP + 12, COLOR_TEXT, 16);
        drawText(graphics, Component.translatable("pda.examplemod.raid.hint"),
                MAIN_LEFT, CONTENT_TOP + 38, COLOR_MUTED, 9);

        if (selectedRaid < 0 || selectedRaid >= ProjectYPdaPrototypeData.RAID_MAPS.size()) {
            selectedRaid = 0;
        }
        ProjectYPdaPrototypeData.RaidMap map = ProjectYPdaPrototypeData.RAID_MAPS.get(selectedRaid);

        drawPanel(graphics, modern, RAID_MAP_LEFT, 166, RAID_MAP_RIGHT, CONTENT_BOTTOM);
        drawText(graphics, Component.translatable("pda.examplemod.raid.map_label",
                        ProjectYPdaPrototypeData.RAID_MAPS.size()),
                RAID_MAP_LEFT + 16, 184, COLOR_DIM, 9);
        graphics.fill(RAID_MAP_LEFT + 16, 201, RAID_MAP_RIGHT - 16, 202, 0x573B514C);

        for (int index = 0; index < ProjectYPdaPrototypeData.RAID_MAPS.size(); index++) {
            ProjectYPdaPrototypeData.RaidMap candidate = ProjectYPdaPrototypeData.RAID_MAPS.get(index);
            int top = RAID_CARD_TOP + 42 + index * (RAID_CARD_HEIGHT + 6);
            boolean selected = selectedRaid == index;
            boolean hovered = inside(mouseX, mouseY, RAID_MAP_LEFT + 10, top,
                    RAID_MAP_RIGHT - 10, top + RAID_CARD_HEIGHT);
            int fill = selected ? COLOR_ROW_SELECTED : hovered ? COLOR_ROW_HOVER : COLOR_ROW;
            fillRoundRect(modern, RAID_MAP_LEFT + 10, top, RAID_MAP_RIGHT - 10,
                    top + RAID_CARD_HEIGHT, fill, 3.0F);
            graphics.fill(RAID_MAP_LEFT + 10, top + 1, RAID_MAP_LEFT + 13,
                    top + RAID_CARD_HEIGHT - 1, selected ? COLOR_ACCENT : COLOR_ACCENT_SOFT);
            drawText(graphics, candidate.name(), RAID_MAP_LEFT + 24, top + 6,
                    selected ? COLOR_TEXT : COLOR_MUTED, 9);
            drawText(graphics, candidate.subtitle(), RAID_MAP_LEFT + 24, top + 20,
                    COLOR_DIM, 6);
        }

        int previewTop = RAID_PREVIEW_TOP + ProjectYPdaPrototypeData.RAID_MAPS.size() * 8;
        graphics.fill(RAID_PREVIEW_LEFT, previewTop, RAID_PREVIEW_RIGHT,
                previewTop + (RAID_PREVIEW_BOTTOM - RAID_PREVIEW_TOP), 0xFF0B1114);
        graphics.blit(map.preview(), RAID_PREVIEW_LEFT, previewTop,
                RAID_PREVIEW_RIGHT - RAID_PREVIEW_LEFT,
                RAID_PREVIEW_BOTTOM - RAID_PREVIEW_TOP,
                0.0F, 0.0F, 16, 9, 16, 9);
        strokeRect(graphics, RAID_PREVIEW_LEFT, previewTop, RAID_PREVIEW_RIGHT,
                previewTop + (RAID_PREVIEW_BOTTOM - RAID_PREVIEW_TOP), COLOR_ACCENT_SOFT);

        drawText(graphics, map.name(), RAID_PREVIEW_LEFT, 352, COLOR_TEXT, 11);
        drawText(graphics, map.subtitle(), RAID_PREVIEW_LEFT, 370, COLOR_ACCENT, 7);
        drawText(graphics, Component.translatable("pda.examplemod.raid.territory_label"),
                RAID_PREVIEW_LEFT, 388, COLOR_DIM, 7);
        drawWrappedText(graphics, map.territory(), RAID_PREVIEW_LEFT, 404,
                RAID_PREVIEW_RIGHT, COLOR_MUTED, 8, 13);
        drawWrappedText(graphics, map.description(), RAID_PREVIEW_LEFT, 442,
                RAID_PREVIEW_RIGHT, COLOR_FAINT, 7, 11);

        drawPanel(graphics, modern, RAID_DETAIL_LEFT, 166, MAIN_RIGHT, CONTENT_BOTTOM);
        drawText(graphics, Component.translatable("pda.examplemod.raid.modifiers_label",
                        ProjectYPdaPrototypeData.RAID_MODIFIERS.size()),
                RAID_DETAIL_LEFT + 16, 184, COLOR_DIM, 9);
        graphics.fill(RAID_DETAIL_LEFT + 16, 201, MAIN_RIGHT - 16, 202, 0x573B514C);
        drawText(graphics, Component.translatable("pda.examplemod.raid.modifiers_hint"),
                RAID_DETAIL_LEFT + 16, 208, COLOR_FAINT, 7);

        for (int index = 0; index < ProjectYPdaPrototypeData.RAID_MODIFIERS.size(); index++) {
            ProjectYPdaPrototypeData.RaidModifier modifier =
                    ProjectYPdaPrototypeData.RAID_MODIFIERS.get(index);
            int top = RAID_MOD_TOP + 32 + index * (RAID_MOD_HEIGHT + RAID_MOD_GAP);
            fillRoundRect(modern, RAID_DETAIL_LEFT + 10, top, MAIN_RIGHT - 10,
                    top + RAID_MOD_HEIGHT, COLOR_ROW, 3.0F);
            graphics.fill(RAID_DETAIL_LEFT + 10, top + 1, RAID_DETAIL_LEFT + 13,
                    top + RAID_MOD_HEIGHT - 1, COLOR_ACCENT_SOFT);
            drawText(graphics, String.format(java.util.Locale.ROOT, "%02d", index + 1),
                    RAID_DETAIL_LEFT + 22, top + 12, COLOR_FAINT, 7);
            drawText(graphics, modifier.title(), RAID_DETAIL_LEFT + 48, top + 8,
                    COLOR_MUTED, 8);
            drawWrappedText(graphics, modifier.description(), RAID_DETAIL_LEFT + 48, top + 24,
                    MAIN_RIGHT - 22, COLOR_DIM, 7, 11);
            drawText(graphics, Component.translatable("pda.examplemod.raid.mod.stub"),
                    MAIN_RIGHT - 68, top + 10, COLOR_FAINT, 6);
        }

        boolean deployHovered = inside(mouseX, mouseY, RAID_DEPLOY_LEFT + 12, 438,
                MAIN_RIGHT - 12, 476);
        fillRoundRect(modern, RAID_DEPLOY_LEFT + 12, 438, MAIN_RIGHT - 12, 476,
                deployHovered ? COLOR_ACCENT_BRIGHT : COLOR_ACCENT, 3.0F);
        drawTextCentered(graphics, Component.translatable("pda.examplemod.raid.deploy"),
                RAID_DEPLOY_LEFT + 24, MAIN_RIGHT - 24, 452, COLOR_SHELL, 9);
        drawTextCentered(graphics, Component.translatable("pda.examplemod.raid.deploy_hint"),
                RAID_DEPLOY_LEFT + 24, MAIN_RIGHT - 24, 466, 0xFF3B4A44, 6);
    }

    private int raidAt(double mouseX, double mouseY) {
        for (int index = 0; index < ProjectYPdaPrototypeData.RAID_MAPS.size(); index++) {
            int top = RAID_CARD_TOP + 42 + index * (RAID_CARD_HEIGHT + 6);
            if (inside(mouseX, mouseY, RAID_MAP_LEFT + 10, top,
                    RAID_MAP_RIGHT - 10, top + RAID_CARD_HEIGHT)) {
                return index;
            }
        }
        return -1;
    }

    private void deployToRaid() {
        if (minecraft == null || minecraft.player == null
                || minecraft.player.connection == null) {
            return;
        }
        if (selectedRaid < 0 || selectedRaid >= ProjectYPdaPrototypeData.RAID_MAPS.size()) {
            selectedRaid = 0;
        }
        onClose();
        minecraft.player.connection.sendCommand("projecty raid start");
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
                hovered ? COLOR_ROW_HOVER : COLOR_ROW, 7.0F);
        drawTaskIcon(graphics, modern, task.type(), left + 22, top + 20,
                taskStatusColor(task));
        drawFittedText(graphics, task.title(), left + 42, top + 8, COLOR_TEXT, 8);
        drawText(graphics, taskStatus(task), left + 42, top + 24,
                taskStatusColor(task), 6);
        drawText(graphics, ">",
                right - 25, top + 13, COLOR_MUTED, 9);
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
        drawFittedText(graphics, task.title(), left + 70, top + 10,
                selected ? COLOR_TEXT : COLOR_MUTED, 9);
        drawText(graphics, taskType(task), left + 70, top + 33, COLOR_DIM, 6);
        drawText(graphics, taskStatus(task), left + 70, top + 46, taskStatusColor(task), 7);
    }

    private void drawTaskAction(GuiGraphics graphics, ExtendedGuiGraphics modern,
                                ProjectYPdaPrototypeData.Task task, boolean hovered) {
        boolean active = PdaClient.isTaskActive(task.id());
        int fill = active ? COLOR_ROW_SELECTED : hovered ? COLOR_ACCENT_BRIGHT : COLOR_ACCENT;
        fillRoundRect(modern, TASK_DETAIL_LEFT + 12, 438, MAIN_RIGHT - 12, 476, fill, 3.0F);
        int textColor = active ? COLOR_GREEN : COLOR_SHELL;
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
            case RAID -> {
                graphics.fill(centerX - 8, centerY - 8, centerX + 8, centerY - 6, color);
                graphics.fill(centerX - 8, centerY + 6, centerX + 8, centerY + 8, color);
                graphics.fill(centerX - 8, centerY - 6, centerX - 6, centerY + 6, color);
                graphics.fill(centerX + 6, centerY - 6, centerX + 8, centerY + 6, color);
                graphics.fill(centerX - 4, centerY - 1, centerX + 4, centerY + 3, color);
                graphics.fill(centerX - 1, centerY - 4, centerX + 1, centerY + 6, color);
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
        GlassTheme.drawGlassBody(modern, graphics, left, top, right, bottom, 9.0F,
                COLOR_PANEL, 0x59565E60);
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

    private void drawFittedText(GuiGraphics graphics, Component text, int x, int y, int color, int size) {
        int right = x >= TASK_DETAIL_LEFT ? MAIN_RIGHT - 20 : activeTab == Tab.TASKS ? TASK_LIST_RIGHT - 20 : 600;
        int available = Math.max(1, Math.round((right - x) * 9.0F / size));
        String value = text.getString();
        if (font.width(value) > available) value = font.plainSubstrByWidth(value, Math.max(0, available - font.width("..."))) + "...";
        drawText(graphics, value, x, y, color, size);
    }

    private void drawText(GuiGraphics graphics, Component text, int x, int y,
                          int color, int size) {
        graphics.pose().pushPose();
        float scale = size / 9.0F;
        graphics.pose().scale(scale, scale, 1.0F);
        graphics.drawString(font, text, Math.round(x / scale), Math.round(y / scale),
                color, false);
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
            int top = CONTACT_ROW_TOP + 69 + index * (CONTACT_ROW_HEIGHT + CONTACT_ROW_GAP);
            if (inside(mouseX, mouseY, MAIN_LEFT + 10, top,
                    CONTACT_LIST_RIGHT - 10, top + CONTACT_ROW_HEIGHT)) {
                return index;
            }
        }
        return -1;
    }

    private int taskAt(double mouseX, double mouseY) {
        for (int index = 0; index < ProjectYPdaPrototypeData.TASKS.size(); index++) {
            int top = TASK_ROW_TOP + 69 + index * (TASK_ROW_HEIGHT + TASK_ROW_GAP);
            if (inside(mouseX, mouseY, TASK_LIST_LEFT + 10, top,
                    TASK_LIST_RIGHT - 10, top + TASK_ROW_HEIGHT)) {
                return index;
            }
        }
        return -1;
    }

    private int overviewTaskAt(double mouseX, double mouseY) {
        for (int index = 0; index < ProjectYPdaPrototypeData.TASKS.size(); index++) {
            int top = 289 + index * 46;
            if (inside(mouseX, mouseY, 209, top, 634, top + 40)) {
                return index;
            }
        }
        return -1;
    }

    private Tab navigationAt(double mouseX, double mouseY) {
        for (int index = 0; index < Tab.values().length; index++) {
            int top = NAV_TOP + 15 + index * 58;
            if (inside(mouseX, mouseY, NAV_LEFT + 8, top, NAV_RIGHT - 8, top + 52)) {
                return Tab.values()[index];
            }
        }
        return null;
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
        RAID("pda.examplemod.nav.raid");

        private final String labelKey;

        Tab(String labelKey) {
            this.labelKey = labelKey;
        }
    }
}
