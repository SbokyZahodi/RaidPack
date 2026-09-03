package com.example.examplemod.client;

import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/**
 * First-pass PDA surface: contacts on the info tab and a shared task list on
 * the tasks tab. The content is deliberately static until a server-backed PDA
 * data model is ready.
 */
public final class ProjectYPdaScreen extends Screen {
    private static final int DESIGN_WIDTH = 960;
    private static final int DESIGN_HEIGHT = 540;

    private static final int SHELL_LEFT = 24;
    private static final int SHELL_TOP = 22;
    private static final int SHELL_RIGHT = 936;
    private static final int SHELL_BOTTOM = 518;

    private static final int TAB_TOP = 69;
    private static final int TAB_HEIGHT = 33;
    private static final int TAB_INFO_LEFT = 40;
    private static final int TAB_INFO_RIGHT = 178;
    private static final int TAB_TASKS_LEFT = 184;
    private static final int TAB_TASKS_RIGHT = 338;

    private static final int CONTENT_TOP = 116;
    private static final int CONTENT_BOTTOM = 486;

    private static final int CONTACTS_LEFT = 40;
    private static final int CONTACTS_RIGHT = 340;
    private static final int CONTACT_ROW_TOP = 162;
    private static final int CONTACT_ROW_HEIGHT = 57;
    private static final int CONTACT_ROW_GAP = 5;

    private static final int TASK_LIST_LEFT = 40;
    private static final int TASK_LIST_RIGHT = 614;
    private static final int TASK_ROW_TOP = 162;
    private static final int TASK_ROW_HEIGHT = 57;
    private static final int TASK_ROW_GAP = 5;
    private static final int TASK_DETAIL_LEFT = 630;

    private static final int DETAIL_LEFT = 356;
    private static final int DETAIL_RIGHT = 920;

    private static final int COLOR_BACKDROP = 0xC915191B;
    private static final int COLOR_SHELL = 0xF0131719;
    private static final int COLOR_PANEL = 0xEE171D20;
    private static final int COLOR_PANEL_ALT = 0xE21C2427;
    private static final int COLOR_ROW = 0xE520282A;
    private static final int COLOR_ROW_HOVER = 0xF0323C3D;
    private static final int COLOR_ROW_SELECTED = 0xF13A403A;
    private static final int COLOR_TEXT = 0xFFF1EEE5;
    private static final int COLOR_MUTED = 0xFFA7B0AC;
    private static final int COLOR_DIM = 0xFF68736F;
    private static final int COLOR_ACCENT = 0xFFFFB347;
    private static final int COLOR_ACCENT_SOFT = 0xFF8E6B3D;
    private static final int COLOR_ACCENT_GLOW = 0x553D3020;
    private static final int COLOR_GREEN = 0xFF9CC79F;

    private float layoutScale = 1.0F;
    private float originX;
    private float originY;
    private Tab activeTab = Tab.INFO;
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
            drawShell(graphics, modern);
            drawHeader(graphics);
            drawTabs(graphics, modern, designMouseX, designMouseY);
            if (activeTab == Tab.INFO) {
                drawInfoTab(graphics, modern, designMouseX, designMouseY);
            } else {
                drawTasksTab(graphics, modern, designMouseX, designMouseY);
            }
            drawFooter(graphics);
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
        if (inside(designMouseX, designMouseY, TAB_INFO_LEFT, TAB_TOP,
                TAB_INFO_RIGHT, TAB_TOP + TAB_HEIGHT)) {
            activeTab = Tab.INFO;
            return true;
        }
        if (inside(designMouseX, designMouseY, TAB_TASKS_LEFT, TAB_TOP,
                TAB_TASKS_RIGHT, TAB_TOP + TAB_HEIGHT)) {
            activeTab = Tab.TASKS;
            return true;
        }
        if (inside(designMouseX, designMouseY, SHELL_RIGHT - 94, SHELL_TOP + 10,
                SHELL_RIGHT - 14, SHELL_TOP + 43)) {
            onClose();
            return true;
        }

        if (activeTab == Tab.INFO) {
            int contact = contactAt(designMouseX, designMouseY);
            if (contact >= 0) {
                selectedContact = contact;
            }
        } else {
            int task = taskAt(designMouseX, designMouseY);
            if (task >= 0) {
                selectedTask = task;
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
        if (keyCode == GLFW.GLFW_KEY_1) {
            activeTab = Tab.INFO;
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_2) {
            activeTab = Tab.TASKS;
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ENTER && activeTab == Tab.TASKS) {
            ProjectYPdaPrototypeData.Task task = ProjectYPdaPrototypeData.TASKS.get(selectedTask);
            if (!PdaClient.isTaskActive(task.id())) {
                PdaClient.requestStartTask(task.id());
            }
            return true;
        }

        if (keyCode == GLFW.GLFW_KEY_UP || keyCode == GLFW.GLFW_KEY_DOWN) {
            int direction = keyCode == GLFW.GLFW_KEY_DOWN ? 1 : -1;
            if (activeTab == Tab.INFO) {
                selectedContact = Math.floorMod(selectedContact + direction,
                        ProjectYPdaPrototypeData.CONTACTS.size());
            } else {
                selectedTask = Math.floorMod(selectedTask + direction,
                        ProjectYPdaPrototypeData.TASKS.size());
            }
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private void drawShell(GuiGraphics graphics, ExtendedGuiGraphics modern) {
        modern.setColor(0x604F6761);
        modern.fillRoundRect(SHELL_LEFT - 1, SHELL_TOP - 1, SHELL_RIGHT + 1, SHELL_BOTTOM + 1, 10.0F);
        modern.setColor(COLOR_SHELL);
        modern.fillRoundRect(SHELL_LEFT, SHELL_TOP, SHELL_RIGHT, SHELL_BOTTOM, 9.0F);
        modern.setColor(0x5F789087);
        modern.fillRoundRect(SHELL_LEFT + 2, SHELL_TOP + 2, SHELL_RIGHT - 2, SHELL_TOP + 5, 3.0F);
        graphics.fill(SHELL_LEFT + 18, SHELL_TOP + 52, SHELL_RIGHT - 18, SHELL_TOP + 53, COLOR_ACCENT_SOFT);
        graphics.fill(SHELL_LEFT + 18, SHELL_BOTTOM - 31, SHELL_RIGHT - 18, SHELL_BOTTOM - 30, COLOR_ACCENT_GLOW);
    }

    private void drawHeader(GuiGraphics graphics) {
        drawText(graphics, Component.translatable("pda.examplemod.header.title"), 40, 35,
                COLOR_TEXT, 22);
        drawText(graphics, Component.translatable("pda.examplemod.header.subtitle"), 42, 61,
                COLOR_ACCENT, 8);
        drawText(graphics, Component.translatable("pda.examplemod.header.signal"), 758, 38,
                COLOR_GREEN, 8);
        drawText(graphics, Component.literal("P"), 875, 35, COLOR_ACCENT, 13);
        drawText(graphics, Component.translatable("pda.examplemod.close"), 891, 39,
                COLOR_DIM, 7);
    }

    private void drawTabs(GuiGraphics graphics, ExtendedGuiGraphics modern,
                          double mouseX, double mouseY) {
        drawTab(graphics, modern, Tab.INFO, TAB_INFO_LEFT, TAB_INFO_RIGHT,
                Component.translatable("pda.examplemod.tab.info"), mouseX, mouseY);
        drawTab(graphics, modern, Tab.TASKS, TAB_TASKS_LEFT, TAB_TASKS_RIGHT,
                Component.translatable("pda.examplemod.tab.tasks"), mouseX, mouseY);
    }

    private void drawTab(GuiGraphics graphics, ExtendedGuiGraphics modern, Tab tab,
                         int left, int right, Component label, double mouseX, double mouseY) {
        boolean selected = activeTab == tab;
        boolean hovered = inside(mouseX, mouseY, left, TAB_TOP, right, TAB_TOP + TAB_HEIGHT);
        int fill = selected ? COLOR_PANEL_ALT : hovered ? COLOR_ROW_HOVER : 0x9A1B2224;
        int border = selected || hovered ? COLOR_ACCENT : 0x5C52645E;

        modern.setColor(border);
        modern.fillRoundRect(left - 1, TAB_TOP - 1, right + 1, TAB_TOP + TAB_HEIGHT + 1, 5.0F);
        modern.setColor(fill);
        modern.fillRoundRect(left, TAB_TOP, right, TAB_TOP + TAB_HEIGHT, 4.0F);
        graphics.fill(left + 10, TAB_TOP + 8, left + 12, TAB_TOP + TAB_HEIGHT - 8,
                selected ? COLOR_ACCENT : COLOR_ACCENT_SOFT);
        drawTextCentered(graphics, label, left + 18, right - 7, TAB_TOP + 11,
                selected ? COLOR_TEXT : COLOR_MUTED, 10);
    }

    private void drawInfoTab(GuiGraphics graphics, ExtendedGuiGraphics modern,
                             double mouseX, double mouseY) {
        drawPanel(graphics, modern, CONTACTS_LEFT, CONTENT_TOP, CONTACTS_RIGHT, CONTENT_BOTTOM);
        drawPanel(graphics, modern, DETAIL_LEFT, CONTENT_TOP, DETAIL_RIGHT, CONTENT_BOTTOM);

        drawText(graphics, Component.translatable("pda.examplemod.contacts.title"),
                CONTACTS_LEFT + 16, CONTENT_TOP + 14, COLOR_TEXT, 11);
        drawText(graphics, Component.translatable("pda.examplemod.contacts.count",
                        ProjectYPdaPrototypeData.CONTACTS.size()), CONTACTS_LEFT + 17,
                CONTENT_TOP + 32, COLOR_DIM, 7);
        graphics.fill(CONTACTS_LEFT + 16, CONTENT_TOP + 48, CONTACTS_RIGHT - 16,
                CONTENT_TOP + 49, 0x553E514A);

        for (int index = 0; index < ProjectYPdaPrototypeData.CONTACTS.size(); index++) {
            ProjectYPdaPrototypeData.Contact contact = ProjectYPdaPrototypeData.CONTACTS.get(index);
            int top = CONTACT_ROW_TOP + index * (CONTACT_ROW_HEIGHT + CONTACT_ROW_GAP);
            boolean selected = index == selectedContact;
            boolean hovered = inside(mouseX, mouseY, CONTACTS_LEFT + 10, top,
                    CONTACTS_RIGHT - 10, top + CONTACT_ROW_HEIGHT);
            int rowColor = selected ? COLOR_ROW_SELECTED : hovered ? COLOR_ROW_HOVER : COLOR_ROW;
            fillRoundRect(modern, CONTACTS_LEFT + 10, top, CONTACTS_RIGHT - 10,
                    top + CONTACT_ROW_HEIGHT, rowColor, 4.0F);
            graphics.fill(CONTACTS_LEFT + 10, top + 1, CONTACTS_LEFT + 13,
                    top + CONTACT_ROW_HEIGHT - 1, selected ? COLOR_ACCENT : COLOR_ACCENT_SOFT);
            drawText(graphics, Component.literal(String.format("%02d", index + 1)),
                    CONTACTS_LEFT + 24, top + 12, selected ? COLOR_ACCENT : COLOR_DIM, 8);
            drawContactIcon(graphics, contact.icon(), CONTACTS_LEFT + 44, top + 28,
                    selected ? COLOR_ACCENT : COLOR_MUTED);
            drawText(graphics, contact.name(), CONTACTS_LEFT + 58, top + 9,
                    selected ? COLOR_TEXT : COLOR_MUTED, 11);
            drawText(graphics, contact.role(), CONTACTS_LEFT + 58, top + 28, COLOR_DIM, 7);
        }

        ProjectYPdaPrototypeData.Contact contact = ProjectYPdaPrototypeData.CONTACTS.get(selectedContact);
        drawText(graphics, Component.translatable("pda.examplemod.contact.card_label"),
                DETAIL_LEFT + 20, CONTENT_TOP + 18, COLOR_DIM, 8);
        drawText(graphics, contact.name(), DETAIL_LEFT + 20, CONTENT_TOP + 47,
                COLOR_TEXT, 24);
        drawText(graphics, contact.role(), DETAIL_LEFT + 22, CONTENT_TOP + 79,
                COLOR_ACCENT, 9);
        graphics.fill(DETAIL_LEFT + 20, CONTENT_TOP + 101, DETAIL_RIGHT - 20,
                CONTENT_TOP + 103, COLOR_ACCENT_SOFT);
        drawText(graphics, Component.translatable("pda.examplemod.contact.channel"),
                DETAIL_LEFT + 20, CONTENT_TOP + 121, COLOR_DIM, 7);
        drawText(graphics, contact.status(), DETAIL_LEFT + 20, CONTENT_TOP + 139,
                COLOR_GREEN, 9);
        drawText(graphics, Component.translatable("pda.examplemod.contact.reputation"),
                DETAIL_LEFT + 20, CONTENT_TOP + 158, COLOR_DIM, 7);
        drawText(graphics, Component.translatable("pda.examplemod.contact.reputation.value",
                        PdaClient.reputationFor(contact.traderIndex())), DETAIL_LEFT + 126,
                CONTENT_TOP + 156, COLOR_ACCENT, 9);

        drawPanel(graphics, modern, DETAIL_LEFT + 20, CONTENT_TOP + 178,
                DETAIL_RIGHT - 20, CONTENT_BOTTOM - 20);
        drawText(graphics, Component.translatable("pda.examplemod.info.title"),
                DETAIL_LEFT + 36, CONTENT_TOP + 195, COLOR_TEXT, 10);
        drawText(graphics, Component.translatable("pda.examplemod.info.line_one"),
                DETAIL_LEFT + 36, CONTENT_TOP + 222, COLOR_MUTED, 8);
        drawText(graphics, Component.translatable("pda.examplemod.info.line_two"),
                DETAIL_LEFT + 36, CONTENT_TOP + 242, COLOR_MUTED, 8);
        drawText(graphics, Component.translatable("pda.examplemod.info.line_three"),
                DETAIL_LEFT + 36, CONTENT_TOP + 262, COLOR_DIM, 8);
        drawText(graphics, Component.translatable("pda.examplemod.info.placeholder"),
                DETAIL_LEFT + 36, CONTENT_BOTTOM - 39, COLOR_ACCENT, 7);
    }

    private void drawTasksTab(GuiGraphics graphics, ExtendedGuiGraphics modern,
                              double mouseX, double mouseY) {
        drawPanel(graphics, modern, TASK_LIST_LEFT, CONTENT_TOP, TASK_LIST_RIGHT, CONTENT_BOTTOM);
        drawPanel(graphics, modern, TASK_DETAIL_LEFT, CONTENT_TOP, DETAIL_RIGHT, CONTENT_BOTTOM);

        drawText(graphics, Component.translatable("pda.examplemod.tasks.title"),
                TASK_LIST_LEFT + 16, CONTENT_TOP + 14, COLOR_TEXT, 11);
        drawText(graphics, Component.translatable("pda.examplemod.tasks.count",
                        ProjectYPdaPrototypeData.TASKS.size()), TASK_LIST_LEFT + 17,
                CONTENT_TOP + 32, COLOR_DIM, 7);
        graphics.fill(TASK_LIST_LEFT + 16, CONTENT_TOP + 48, TASK_LIST_RIGHT - 16,
                CONTENT_TOP + 49, 0x553E514A);

        for (int index = 0; index < ProjectYPdaPrototypeData.TASKS.size(); index++) {
            ProjectYPdaPrototypeData.Task task = ProjectYPdaPrototypeData.TASKS.get(index);
            int top = TASK_ROW_TOP + index * (TASK_ROW_HEIGHT + TASK_ROW_GAP);
            boolean selected = index == selectedTask;
            boolean hovered = inside(mouseX, mouseY, TASK_LIST_LEFT + 10, top,
                    TASK_LIST_RIGHT - 10, top + TASK_ROW_HEIGHT);
            int rowColor = selected ? COLOR_ROW_SELECTED : hovered ? COLOR_ROW_HOVER : COLOR_ROW;
            fillRoundRect(modern, TASK_LIST_LEFT + 10, top, TASK_LIST_RIGHT - 10,
                    top + TASK_ROW_HEIGHT, rowColor, 4.0F);
            graphics.fill(TASK_LIST_LEFT + 10, top + 1, TASK_LIST_LEFT + 13,
                    top + TASK_ROW_HEIGHT - 1, selected ? COLOR_ACCENT : COLOR_ACCENT_SOFT);
            drawText(graphics, Component.literal(String.format("%02d", index + 1)),
                    TASK_LIST_LEFT + 24, top + 12, selected ? COLOR_ACCENT : COLOR_DIM, 8);
            drawText(graphics, task.title(), TASK_LIST_LEFT + 58, top + 9,
                    selected ? COLOR_TEXT : COLOR_MUTED, 10);
            drawText(graphics, taskStatus(task), TASK_LIST_LEFT + 58, top + 29, COLOR_DIM, 7);
        }

        ProjectYPdaPrototypeData.Task task = ProjectYPdaPrototypeData.TASKS.get(selectedTask);
        drawText(graphics, Component.translatable("pda.examplemod.task.card_label"),
                TASK_DETAIL_LEFT + 20, CONTENT_TOP + 18, COLOR_DIM, 8);
        drawText(graphics, task.title(), TASK_DETAIL_LEFT + 20, CONTENT_TOP + 47,
                COLOR_TEXT, 18);
        graphics.fill(TASK_DETAIL_LEFT + 20, CONTENT_TOP + 79, DETAIL_RIGHT - 20,
                CONTENT_TOP + 81, COLOR_ACCENT_SOFT);
        drawText(graphics, Component.translatable("pda.examplemod.task.status_label"),
                TASK_DETAIL_LEFT + 20, CONTENT_TOP + 99, COLOR_DIM, 7);
        drawText(graphics, taskStatus(task), TASK_DETAIL_LEFT + 20, CONTENT_TOP + 116,
                COLOR_GREEN, 9);
        drawText(graphics, Component.translatable("pda.examplemod.task.objective_label"),
                TASK_DETAIL_LEFT + 20, CONTENT_TOP + 151, COLOR_DIM, 7);
        drawWrappedText(graphics, task.description(), TASK_DETAIL_LEFT + 20, CONTENT_TOP + 169,
                DETAIL_RIGHT - 20, COLOR_MUTED, 9, 14);
        drawText(graphics, Component.translatable("pda.examplemod.task.reward_label"),
                TASK_DETAIL_LEFT + 20, CONTENT_TOP + 203, COLOR_DIM, 7);
        drawText(graphics, Component.translatable("pda.examplemod.task.reward",
                        task.reputationReward(), task.moneyReward()), TASK_DETAIL_LEFT + 20,
                CONTENT_TOP + 219,
                COLOR_ACCENT, 9);

        drawPanel(graphics, modern, TASK_DETAIL_LEFT + 20, CONTENT_TOP + 239,
                DETAIL_RIGHT - 20, CONTENT_BOTTOM - 20);
        drawText(graphics, Component.translatable("pda.examplemod.task.note_title"),
                TASK_DETAIL_LEFT + 36, CONTENT_TOP + 256, COLOR_TEXT, 9);
        drawText(graphics, taskNote(task),
                TASK_DETAIL_LEFT + 36, CONTENT_TOP + 280, COLOR_ACCENT, 8);
        if (PdaClient.isTaskActive(task.id())) {
            drawText(graphics, Component.translatable("pda.examplemod.task.target",
                            PdaClient.taskTarget(task.id())),
                    TASK_DETAIL_LEFT + 36, CONTENT_TOP + 301, COLOR_MUTED, 8);
            drawText(graphics, progressText(task),
                    TASK_DETAIL_LEFT + 36, CONTENT_TOP + 320, COLOR_GREEN, 8);
        }
    }

    private void drawFooter(GuiGraphics graphics) {
        drawText(graphics, Component.literal("P"), SHELL_LEFT + 22, SHELL_BOTTOM - 21,
                COLOR_ACCENT, 9);
        drawText(graphics, Component.translatable("pda.examplemod.footer.close"),
                SHELL_LEFT + 37, SHELL_BOTTOM - 21, COLOR_MUTED, 7);
        drawText(graphics, Component.translatable("pda.examplemod.footer.tabs"),
                SHELL_RIGHT - 270, SHELL_BOTTOM - 21, COLOR_DIM, 7);
    }

    private void drawContactIcon(GuiGraphics graphics, ProjectYPdaPrototypeData.ContactIcon icon,
                                 int centerX, int centerY, int color) {
        graphics.fill(centerX - 11, centerY - 11, centerX + 11, centerY + 11, 0x4A32403B);
        switch (icon) {
            case COIN -> {
                graphics.fill(centerX - 4, centerY - 8, centerX + 4, centerY - 6, color);
                graphics.fill(centerX - 6, centerY - 6, centerX + 6, centerY + 6, color);
                graphics.fill(centerX - 4, centerY + 6, centerX + 4, centerY + 8, color);
                graphics.fill(centerX - 1, centerY - 4, centerX + 2, centerY + 4, 0xFF5B4530);
            }
            case CRATE -> {
                strokeRect(graphics, centerX - 7, centerY - 7, centerX + 7, centerY + 7, color);
                graphics.fill(centerX - 1, centerY - 6, centerX + 1, centerY + 6, color);
                graphics.fill(centerX - 6, centerY - 1, centerX + 6, centerY + 1, color);
            }
            case BARS -> {
                graphics.fill(centerX - 7, centerY + 4, centerX - 3, centerY + 7, color);
                graphics.fill(centerX - 1, centerY - 1, centerX + 3, centerY + 7, color);
                graphics.fill(centerX + 5, centerY - 7, centerX + 9, centerY + 7, color);
                graphics.fill(centerX - 7, centerY - 8, centerX + 2, centerY - 6, color);
            }
            case COMPASS -> {
                graphics.fill(centerX - 1, centerY - 8, centerX + 1, centerY + 8, color);
                graphics.fill(centerX - 8, centerY - 1, centerX + 8, centerY + 1, color);
                graphics.fill(centerX - 5, centerY - 5, centerX - 2, centerY - 2, color);
                graphics.fill(centerX + 2, centerY + 2, centerX + 5, centerY + 5, color);
            }
            case BIRD -> {
                graphics.fill(centerX - 7, centerY - 1, centerX + 5, centerY + 5, color);
                graphics.fill(centerX - 2, centerY - 5, centerX + 4, centerY + 1, color);
                graphics.fill(centerX + 5, centerY - 1, centerX + 9, centerY + 1, color);
                graphics.fill(centerX - 9, centerY - 5, centerX - 5, centerY + 1, color);
                graphics.fill(centerX + 1, centerY - 3, centerX + 3, centerY - 1, 0xFF171D20);
            }
        }
    }

    private void strokeRect(GuiGraphics graphics, int left, int top, int right, int bottom, int color) {
        graphics.fill(left, top, right, top + 2, color);
        graphics.fill(left, bottom - 2, right, bottom, color);
        graphics.fill(left, top, left + 2, bottom, color);
        graphics.fill(right - 2, top, right, bottom, color);
    }

    private Component taskStatus(ProjectYPdaPrototypeData.Task task) {
        return PdaClient.isTaskActive(task.id())
                ? Component.translatable("pda.examplemod.task.active") : task.status();
    }

    private Component taskNote(ProjectYPdaPrototypeData.Task task) {
        return PdaClient.isTaskActive(task.id())
                ? Component.translatable("pda.examplemod.task.accepted_note")
                : Component.translatable("pda.examplemod.task.note");
    }

    private Component progressText(ProjectYPdaPrototypeData.Task task) {
        int progress = PdaClient.taskProgress(task.id());
        int required = PdaClient.taskRequired(task.id());
        if (task.type() == com.example.examplemod.pda.ProjectYPdaCatalog.Type.TERRITORY_CHECK) {
            progress /= 20;
            required = Math.max(1, required / 20);
        }
        return Component.translatable("pda.examplemod.task.progress", progress, required);
    }

    private void drawPanel(GuiGraphics graphics, ExtendedGuiGraphics modern,
                           int left, int top, int right, int bottom) {
        modern.setColor(0x4A4F6761);
        modern.fillRoundRect(left - 1, top - 1, right + 1, bottom + 1, 7.0F);
        modern.setColor(COLOR_PANEL);
        modern.fillRoundRect(left, top, right, bottom, 6.0F);
        modern.setColor(0x3F789087);
        modern.fillRoundRect(left + 2, top + 2, right - 2, top + 4, 2.0F);
    }

    private void fillRoundRect(ExtendedGuiGraphics modern, int left, int top,
                               int right, int bottom, int color, float radius) {
        modern.setColor(color);
        modern.fillRoundRect(left, top, right, bottom, radius);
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

    private int contactAt(double mouseX, double mouseY) {
        for (int index = 0; index < ProjectYPdaPrototypeData.CONTACTS.size(); index++) {
            int top = CONTACT_ROW_TOP + index * (CONTACT_ROW_HEIGHT + CONTACT_ROW_GAP);
            if (inside(mouseX, mouseY, CONTACTS_LEFT + 10, top,
                    CONTACTS_RIGHT - 10, top + CONTACT_ROW_HEIGHT)) {
                return index;
            }
        }
        return -1;
    }

    private int taskAt(double mouseX, double mouseY) {
        for (int index = 0; index < ProjectYPdaPrototypeData.TASKS.size(); index++) {
            int top = TASK_ROW_TOP + index * (TASK_ROW_HEIGHT + TASK_ROW_GAP);
            if (inside(mouseX, mouseY, TASK_LIST_LEFT + 10, top,
                    TASK_LIST_RIGHT - 10, top + TASK_ROW_HEIGHT)) {
                return index;
            }
        }
        return -1;
    }

    private void drawText(GuiGraphics graphics, Component text, int x, int y, int color, int size) {
        graphics.pose().pushPose();
        float scale = size / 9.0F;
        graphics.pose().scale(scale, scale, 1.0F);
        graphics.drawString(font, text, Math.round(x / scale), Math.round(y / scale), color, true);
        graphics.pose().popPose();
    }

    private void drawTextCentered(GuiGraphics graphics, Component text, int left, int right,
                                  int y, int color, int size) {
        int textWidth = Math.round(font.width(text) * (size / 9.0F));
        drawText(graphics, text, left + (right - left - textWidth) / 2, y, color, size);
    }

    private int textWidth(String text, int size) {
        return Math.round(font.width(text) * (size / 9.0F));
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

    private static boolean inside(double x, double y, int left, int top, int right, int bottom) {
        return x >= left && x < right && y >= top && y < bottom;
    }

    private enum Tab {
        INFO,
        TASKS
    }
}
