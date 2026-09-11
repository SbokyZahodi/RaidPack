package com.example.examplemod.client;

import com.example.examplemod.pda.ProjectYPdaCatalog;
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
 * Minimal field PDA on the shared pause-menu language.
 *
 * <p>One dark-glass panel ({@link GlassTheme#drawMinimalPanel}), a 1px
 * status header, a single row of text tabs and flat list rows separated by
 * 1px lines. No side rails, no gloss stripes, no card stacks — only the
 * GlassTheme palette (text / muted / dim / amber line). The world stays
 * visible under the shared backdrop wash so the device reads as a handheld
 * terminal rather than a fullscreen menu.</p>
 */
public final class ProjectYPdaScreen extends Screen {
    private static final int DESIGN_WIDTH = 960;
    private static final int DESIGN_HEIGHT = 540;

    private static final int SHELL_LEFT = 18;
    private static final int SHELL_TOP = 16;
    private static final int SHELL_RIGHT = 942;
    private static final int SHELL_BOTTOM = 524;

    private static final int MARGIN = 34;
    private static final int HEADER_TOP = 30;
    private static final int HEADER_BOTTOM = 62;
    private static final int TAB_TOP = 72;
    private static final int TAB_HEIGHT = 30;
    private static final int TAB_GAP = 8;
    private static final int CONTENT_TOP = 114;
    private static final int CONTENT_BOTTOM = 480;
    private static final int FOOTER_Y = 496;

    private static final int CONTACT_SPLIT_X = 332;
    private static final int TASK_SPLIT_X = 372;
    private static final int RAID_SPLIT_X = 572;

    private static final int ROW_GAP = 4;

    // History tab layout: log viewport above the clear button.
    private static final int HISTORY_ROW_HEIGHT = 44;
    private static final int HISTORY_LIST_TOP = CONTENT_TOP + 52;
    private static final int HISTORY_LIST_BOTTOM = 424;
    private static final int HISTORY_LIST_RIGHT = SHELL_RIGHT - MARGIN - 8;
    private static final int HISTORY_SCROLLBAR_X = SHELL_RIGHT - MARGIN - 3;

    // MINIMAL: pause-menu palette only. Teal identity dropped on purpose.
    private static final int COLOR_TEXT = GlassTheme.TEXT;
    private static final int COLOR_MUTED = GlassTheme.MUTED;
    private static final int COLOR_DIM = GlassTheme.DIM;
    private static final int COLOR_ACCENT = GlassTheme.ACCENT;
    private static final int COLOR_ACCENT_SOFT = GlassTheme.ACCENT_SOFT;
    private static final int COLOR_LINE = GlassTheme.LINE;
    private static final int COLOR_ROW_HOVER = GlassTheme.MENU_BUTTON_HOVER;
    private static final int COLOR_ROW_ACTIVE = GlassTheme.MENU_BUTTON_HOVER;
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
    private final long openTimeMillis = System.currentTimeMillis();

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

        // World stays visible under the shared wash — the PDA is a device, not a menu wall.
        GlassTheme.drawBackdrop(graphics, width, height);
        graphics.pose().pushPose();
        graphics.pose().translate(originX, originY, 0.0F);
        graphics.pose().scale(layoutScale, layoutScale, 1.0F);
        try {
            ExtendedGuiGraphics modern = new ExtendedGuiGraphics(graphics);
            GlassTheme.drawMinimalPanel(modern, SHELL_LEFT, SHELL_TOP, SHELL_RIGHT, SHELL_BOTTOM);
            drawHeader(graphics, modern, designMouseX, designMouseY);
            drawTabs(graphics, modern, designMouseX, designMouseY);
            switch (activeTab) {
                case CONTACTS -> drawContacts(graphics, modern, designMouseX, designMouseY);
                case TASKS -> drawTasks(graphics, modern, designMouseX, designMouseY);
                case RAID -> drawRaid(graphics, modern, designMouseX, designMouseY);
                case HISTORY -> drawHistory(graphics, modern, designMouseX, designMouseY);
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

        double x = toDesignX(mouseX);
        double y = toDesignY(mouseY);
        if (inside(x, y, closeLeft(), HEADER_TOP, SHELL_RIGHT - 16, HEADER_TOP + 24)) {
            onClose();
            return true;
        }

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
            }
            return true;
        }

        if (activeTab == Tab.CONTACTS) {
            int contact = contactAt(x, y);
            if (contact >= 0) {
                selectedContact = contact;
            }
        } else if (activeTab == Tab.TASKS) {
            int task = taskAt(x, y);
            if (task >= 0) {
                selectedTask = task;
            } else if (inside(x, y, TASK_SPLIT_X + 12, 436, SHELL_RIGHT - MARGIN, 470)) {
                activateSelectedTask();
            }
        } else if (activeTab == Tab.RAID) {
            int raid = raidAt(x, y);
            if (raid >= 0) {
                selectedRaid = raid;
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
                selectedTask = Math.floorMod(selectedTask + direction,
                        ProjectYPdaPrototypeData.TASKS.size());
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
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    /** Single entry point for tab switches; marks the journal read on History. */
    private void setActiveTab(Tab tab) {
        activeTab = tab;
        if (tab == Tab.HISTORY) {
            TaskNotificationClient.markHistoryRead();
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ---- chrome ----

    private void drawHeader(GuiGraphics graphics, ExtendedGuiGraphics modern,
                            double mouseX, double mouseY) {
        drawText(graphics, "ПДА", MARGIN, HEADER_TOP, COLOR_TEXT, 16);
        drawText(graphics, Component.translatable("pda.examplemod.header.title"),
                MARGIN + 46, HEADER_TOP + 7, COLOR_DIM, 8);

        // Immersive status line: wake-up flicker, then live clock + coordinates.
        String status = booting()
                ? "● ПОДКЛЮЧЕНИЕ…"
                : currentClock() + "   " + currentCoordinates() + "   " + currentDimension();
        int statusColor = booting() && ((System.currentTimeMillis() / 400) % 2 == 0)
                ? COLOR_DIM : COLOR_MUTED;
        drawTextRight(graphics, Component.literal(status), closeLeft() - 12,
                HEADER_TOP + 7, statusColor, 8);

        boolean hovered = inside(mouseX, mouseY, closeLeft(), HEADER_TOP,
                SHELL_RIGHT - 16, HEADER_TOP + 24);
        GlassTheme.drawMinimalButton(modern, closeLeft(), HEADER_TOP,
                SHELL_RIGHT - 16, HEADER_TOP + 24, hovered, true, false,
                COLOR_ACCENT, COLOR_ACCENT_SOFT);
        drawTextCentered(graphics, Component.translatable("pda.examplemod.close"),
                closeLeft(), SHELL_RIGHT - 16, HEADER_TOP + 8, hovered ? COLOR_TEXT : COLOR_MUTED, 8);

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
            GlassTheme.drawMinimalButton(modern, left, TAB_TOP, right, TAB_TOP + TAB_HEIGHT,
                    selected || hovered, true, selected, COLOR_ACCENT, COLOR_ACCENT_SOFT);
            String label = String.format(Locale.ROOT, "%d  %s", index + 1,
                    Component.translatable(tabs[index].labelKey).getString().toUpperCase(Locale.ROOT));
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
            drawFlatRow(graphics, MARGIN, top, CONTACT_SPLIT_X - 12, top + 46, selected, hovered);
            drawText(graphics, String.format(Locale.ROOT, "%02d", index + 1),
                    MARGIN + 10, top + 18, selected ? COLOR_ACCENT : COLOR_DIM, 7);
            drawText(graphics, contact.name(), MARGIN + 34, top + 8,
                    selected ? COLOR_TEXT : COLOR_MUTED, 10);
            drawText(graphics, contact.role(), MARGIN + 34, top + 26, COLOR_DIM, 7);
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
        drawText(graphics, contact.status(), left, CONTENT_TOP + 120, statusColor(contact.status()), 9);
        drawText(graphics, Component.translatable("pda.examplemod.contact.channel"),
                left, CONTENT_TOP + 140, COLOR_DIM, 7);
        drawText(graphics, currentClock() + "  //  " + currentCoordinates(),
                left, CONTENT_TOP + 156, COLOR_DIM, 8);

        // Quiet hint instead of a boxed button: contacts are read-only.
        drawText(graphics, "↑ ↓  ВЫБОР   1–3  РАЗДЕЛЫ", left, CONTENT_BOTTOM - 16, COLOR_DIM, 7);
    }

    // ---- tasks ----

    private void drawTasks(GuiGraphics graphics, ExtendedGuiGraphics modern,
                           double mouseX, double mouseY) {
        drawText(graphics, Component.translatable("pda.examplemod.tasks.title"),
                MARGIN, CONTENT_TOP + 4, COLOR_TEXT, 14);
        drawText(graphics, Component.translatable("pda.examplemod.tasks.count",
                        ProjectYPdaPrototypeData.TASKS.size()),
                MARGIN, CONTENT_TOP + 26, COLOR_DIM, 8);
        graphics.fill(MARGIN, CONTENT_TOP + 42, TASK_SPLIT_X - 12, CONTENT_TOP + 43, COLOR_LINE);

        for (int index = 0; index < ProjectYPdaPrototypeData.TASKS.size(); index++) {
            ProjectYPdaPrototypeData.Task task = ProjectYPdaPrototypeData.TASKS.get(index);
            int top = CONTENT_TOP + 52 + index * (62 + ROW_GAP);
            boolean selected = selectedTask == index;
            boolean hovered = inside(mouseX, mouseY, MARGIN, top, TASK_SPLIT_X - 12, top + 62);
            drawFlatRow(graphics, MARGIN, top, TASK_SPLIT_X - 12, top + 62, selected, hovered);
            drawText(graphics, String.format(Locale.ROOT, "%02d", index + 1),
                    MARGIN + 10, top + 24, selected ? COLOR_ACCENT : COLOR_DIM, 7);
            drawFittedText(graphics, task.title(), MARGIN + 34, top + 8,
                    selected ? COLOR_TEXT : COLOR_MUTED, 9);
            drawText(graphics, taskType(task), MARGIN + 34, top + 26, COLOR_DIM, 7);
            drawText(graphics, taskStatus(task), MARGIN + 34, top + 41, taskStatusColor(task), 7);
        }

        ProjectYPdaPrototypeData.Task task =
                ProjectYPdaPrototypeData.TASKS.get(clampTask(selectedTask));
        boolean active = PdaClient.isTaskActive(task.id());
        int left = TASK_SPLIT_X + 16;
        int right = SHELL_RIGHT - MARGIN;

        drawWrappedText(graphics, task.title(), left, CONTENT_TOP + 4, right, COLOR_TEXT, 13, 18);
        drawText(graphics, "● " + taskStatus(task).getString(), left, CONTENT_TOP + 52,
                taskStatusColor(task), 8);
        graphics.fill(left, CONTENT_TOP + 70, right, CONTENT_TOP + 71, COLOR_LINE);

        drawText(graphics, Component.translatable("pda.examplemod.task.objective_label"),
                left, CONTENT_TOP + 82, COLOR_DIM, 7);
        drawWrappedText(graphics, task.description(), left, CONTENT_TOP + 98, right, COLOR_MUTED, 9, 14);

        drawText(graphics, Component.translatable("pda.examplemod.task.reward_label"),
                left, CONTENT_TOP + 152, COLOR_DIM, 7);
        drawText(graphics, Component.translatable("pda.examplemod.task.reward",
                        task.reputationReward(), task.moneyReward()),
                left, CONTENT_TOP + 168, COLOR_TEXT, 9);

        if (active) {
            drawText(graphics, Component.translatable("pda.examplemod.task.target",
                            PdaClient.taskTarget(task.id())),
                    left, CONTENT_TOP + 192, COLOR_MUTED, 8);
            drawText(graphics, progressText(task), left, CONTENT_TOP + 210, COLOR_GREEN, 8);
            drawMeter(graphics, left, CONTENT_TOP + 228, right, CONTENT_TOP + 230,
                    taskProgress(task), COLOR_GREEN);
        }

        boolean actionHovered = inside(mouseX, mouseY, left, 436, right, 470);
        boolean completed = PdaClient.isTaskCompleted(task.id());
        GlassTheme.drawMinimalButton(modern, left, 436, right, 470,
                actionHovered, !active, !active, COLOR_ACCENT, COLOR_ACCENT_SOFT);
        Component label = active
                ? Component.translatable("pda.examplemod.task.active_action")
                : completed
                ? Component.translatable("pda.examplemod.task.repeat")
                : Component.translatable("pda.examplemod.task.accept");
        drawTextCentered(graphics, label, left, right, 449,
                active ? COLOR_GREEN : COLOR_TEXT, 9);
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
            drawFlatRow(graphics, MARGIN, top, RAID_SPLIT_X - 12, top + 36, selected, hovered);
            drawText(graphics, candidate.name(), MARGIN + 18, top + 6,
                    selected ? COLOR_TEXT : COLOR_MUTED, 9);
            drawText(graphics, candidate.subtitle(), MARGIN + 18, top + 21, COLOR_DIM, 7);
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
            drawText(graphics, String.format(Locale.ROOT, "%02d  %s", index + 1,
                            modifier.title().getString().toUpperCase(Locale.ROOT)),
                    left, top, COLOR_MUTED, 8);
            drawWrappedText(graphics, modifier.description(), left, top + 16,
                    right - 70, COLOR_DIM, 8, 12);
            drawTextRight(graphics, Component.translatable("pda.examplemod.raid.mod.stub"),
                    right, top + 2, COLOR_DIM, 6);
            graphics.fill(left, top + 46, right, top + 47, COLOR_LINE);
        }

        boolean deployHovered = inside(mouseX, mouseY, left, 436, right, 470);
        GlassTheme.drawMinimalButton(modern, left, 436, right, 470,
                deployHovered, true, true, COLOR_ACCENT, COLOR_ACCENT_SOFT);
        drawTextCentered(graphics, Component.translatable("pda.examplemod.raid.deploy"),
                left, right, 446, COLOR_TEXT, 10);
        drawTextCentered(graphics, Component.translatable("pda.examplemod.raid.deploy_hint"),
                left, right, 460, COLOR_DIM, 7);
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
        if (minecraft == null || minecraft.player == null
                || minecraft.player.connection == null) {
            return;
        }
        if (selectedRaid < 0 || selectedRaid >= ProjectYPdaPrototypeData.RAID_MAPS.size()) {
            selectedRaid = 0;
        }
        // Flourish before the blackout: same inspect animation as the H key
        // when a TaCZ gun is held; silent no-op otherwise.
        com.example.examplemod.compat.tacz.TaczInspectCompat.playInspectIfGunInHand();
        onClose();
        minecraft.player.connection.sendCommand("projecty raid start");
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
            drawFlatRow(graphics, MARGIN, top, HISTORY_LIST_RIGHT, bottom, false, hovered);

            // Unread marker + wall-clock time of the entry.
            if (unreadEntry) {
                graphics.fill(MARGIN + 10, top + 9, MARGIN + 12, top + 11, kindColor);
            }
            drawText(graphics, formatClock(entry.createdAtMillis()),
                    MARGIN + (unreadEntry ? 18 : 10), top + 6,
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
            drawTextTruncated(graphics, notification.title().getString(), MARGIN + 10,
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
                    HISTORY_SCROLLBAR_X + 1, thumbTop + thumbHeight, COLOR_ACCENT_SOFT);
        }

        boolean clearHovered = inside(mouseX, mouseY, MARGIN, 436, SHELL_RIGHT - MARGIN, 470);
        GlassTheme.drawMinimalButton(modern, MARGIN, 436, SHELL_RIGHT - MARGIN, 470,
                clearHovered, true, false, COLOR_ACCENT, COLOR_ACCENT_SOFT);
        drawTextCentered(graphics, Component.translatable("pda.examplemod.history.clear"),
                MARGIN, SHELL_RIGHT - MARGIN, 449, COLOR_TEXT, 8);
        drawTextCentered(graphics, Component.translatable("pda.examplemod.history.clear_hint"),
                MARGIN, SHELL_RIGHT - MARGIN, 461, COLOR_DIM, 6);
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

    // ---- shared primitives (flat, no gloss) ----

    /** Flat row: transparent by default, glass fill on hover/select, amber tick + 1px divider. */
    private void drawFlatRow(GuiGraphics graphics, int left, int top, int right, int bottom,
                             boolean selected, boolean hovered) {
        if (selected || hovered) {
            graphics.fill(left, top, right, bottom, selected ? COLOR_ROW_ACTIVE : COLOR_ROW_HOVER);
        }
        if (selected) {
            graphics.fill(left, top, left + 2, bottom, COLOR_ACCENT);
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

    private int closeLeft() {
        return SHELL_RIGHT - 16 - 110;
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
        int right = activeTab == Tab.TASKS ? TASK_SPLIT_X - 24 : SHELL_RIGHT - MARGIN - 12;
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

    private void drawTextRight(GuiGraphics graphics, Component text, int right, int y,
                               int color, int size) {
        int scaledWidth = Math.round(font.width(text) * (size / 9.0F));
        drawText(graphics, text, right - scaledWidth, y, color, size);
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

    private int clampContact(int index) {
        return Math.max(0, Math.min(ProjectYPdaPrototypeData.CONTACTS.size() - 1, index));
    }

    private int clampTask(int index) {
        return Math.max(0, Math.min(ProjectYPdaPrototypeData.TASKS.size() - 1, index));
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

    private int taskAt(double mouseX, double mouseY) {
        for (int index = 0; index < ProjectYPdaPrototypeData.TASKS.size(); index++) {
            int top = CONTENT_TOP + 52 + index * (62 + ROW_GAP);
            if (inside(mouseX, mouseY, MARGIN, top, TASK_SPLIT_X - 12, top + 62)) {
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
