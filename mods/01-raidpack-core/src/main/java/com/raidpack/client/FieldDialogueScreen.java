package com.raidpack.client;

import com.raidpack.network.FieldDialogueActionPacket;
import com.raidpack.network.ModNetworking;
import com.raidpack.network.OpenFieldDialoguePacket;
import com.raidpack.trade.FieldDialogue;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/**
 * Windowless cinematic bottom-third dialogue overlay for field encounters.
 *
 * <p>Keeps the speaker and world fully unobstructed above a soft vertical
 * shadow vignette, with framerate-independent animations for entrance,
 * progressive text reveal, cross-dissolve speech changes, hover gliding,
 * tactile click confirmation, and smooth fade-out.</p>
 */
public final class FieldDialogueScreen extends Screen {
    private static final int CONTENT_WIDTH = 472;
    private static final int CONTENT_LEFT = (960 - CONTENT_WIDTH) / 2;
    private static final int CONTENT_RIGHT = CONTENT_LEFT + CONTENT_WIDTH;
    private static final int BOTTOM_Y = 516;
    private static final int MIN_TOP_Y = 190;

    private static final int ROLE_INLINE_GAP = 8;
    private static final int HEADER_BODY_GAP = 6;
    private static final int BODY_LINE_HEIGHT = 12;
    private static final int BODY_STATUS_GAP = 9;
    private static final int STATUS_LINE_HEIGHT = 11;
    private static final int OPTIONS_TOP_GAP = 11;
    private static final int OPTION_HEIGHT = 20;
    private static final int OPTION_GAP = 3;
    private static final int KEY_SIZE = 15;
    private static final int OPTION_TEXT_OFFSET = KEY_SIZE + 9;

    // Palette matching Project Y's cold graphite & warm amber aesthetic.
    private static final int ROLE_COLOR = 0xFFD9A043;
    private static final int STATUS_COLOR = 0xFF9EA4A6;
    private static final int OPTION_TEXT_IDLE = 0xFFC6CAC8;
    private static final int OPTION_TEXT_HOVER = 0xFFFFD180;
    private static final int OPTION_TEXT_CLICK = 0xFFFFF4D6;
    private static final int KEY_FILL_IDLE = 0x7814181B;
    private static final int KEY_FILL_HOVER = 0xBE342310;
    private static final int KEY_FILL_CLICK = 0xE8694414;
    private static final int KEY_FILL_DISABLED = 0x40121618;
    private static final int KEY_BORDER_IDLE = 0x66565E61;
    private static final int KEY_BORDER_HOVER = 0xFFE5A43B;
    private static final int KEY_BORDER_CLICK = 0xFFFFE29E;
    private static final int KEY_BORDER_DISABLED = 0x38464C4F;
    private static final int KEY_DIGIT_IDLE = 0xFFB4B9B7;
    private static final int KEY_DIGIT_HOVER = 0xFFFFCA68;
    private static final int KEY_DIGIT_CLICK = 0xFFFFF5D9;
    private static final int KEY_GLOW_AMBER = 0x22FFAF32;

    private static final float MIN_TEXT_ALPHA = 4.0F / 255.0F;

    private record OptionRect(int index, FieldDialogue.Option option,
                              float left, float top, float right, float bottom) {
        boolean contains(double x, double y) {
            return x >= left && x < right && y >= top && y < bottom;
        }
    }

    private record PageSnapshot(
            OpenFieldDialoguePacket packet,
            boolean roleInline,
            int speakerWidth,
            int headerHeight,
            List<String> bodyLines,
            int bodyCharCount,
            List<String> statusLines,
            List<String> optionLabels,
            float contentHeight
    ) {}

    private OpenFieldDialoguePacket state;
    private PageSnapshot snapshot;
    private final FieldDialogueAnimator<PageSnapshot> animator = new FieldDialogueAnimator<>();
    private final List<OptionRect> optionRects = new ArrayList<>();

    private float scale = 1.0F;
    private float ox;
    private float oy;
    private long pendingUntil;
    private boolean initialized;
    private int keyboardFocus = -1;
    private double lastMouseX = Double.NaN;
    private double lastMouseY = Double.NaN;

    private FieldDialogueScreen(OpenFieldDialoguePacket state) {
        super(Component.literal(""));
        this.state = state;
    }

    public static void accept(OpenFieldDialoguePacket packet) {
        var mc = Minecraft.getInstance();
        if (packet.closing()) {
            if (mc.screen instanceof FieldDialogueScreen screen && screen.state.entityId() == packet.entityId()) {
                screen.beginClose();
            }
            return;
        }
        if (mc.screen instanceof FieldDialogueScreen screen && screen.state.entityId() == packet.entityId()) {
            screen.applyPacket(packet);
        } else {
            mc.setScreen(new FieldDialogueScreen(packet));
        }
    }

    private void applyPacket(OpenFieldDialoguePacket next) {
        OpenFieldDialoguePacket previous = this.state;
        this.state = next;
        this.pendingUntil = 0;

        boolean bodyChanged = !previous.body().equals(next.body())
                || !previous.speaker().equals(next.speaker())
                || !previous.role().equals(next.role());
        boolean statusChanged = !previous.status().equals(next.status())
                || previous.statusDanger() != next.statusDanger();

        if (bodyChanged) {
            keyboardFocus = -1;
        } else if (keyboardFocus >= next.options().size()) {
            keyboardFocus = -1;
        }

        if (statusChanged && next.statusDanger()) {
            ProjectYUiSounds.itemDeny();
        }

        if (initialized && font != null) {
            snapshot = buildSnapshot(next);
            animator.transitionTo(
                    System.nanoTime(),
                    snapshot,
                    snapshot.bodyCharCount(),
                    next.options().size(),
                    snapshot.contentHeight(),
                    bodyChanged,
                    statusChanged,
                    next.statusDanger()
            );
        }
    }

    private void beginClose() {
        if (!initialized) {
            super.onClose();
            return;
        }
        animator.beginClose(System.nanoTime());
    }

    @Override
    protected void init() {
        super.init();
        ensureInitialized();
    }

    private void ensureInitialized() {
        if (font == null) {
            return;
        }
        if (!initialized) {
            snapshot = buildSnapshot(state);
            animator.open(
                    System.nanoTime(),
                    snapshot,
                    snapshot.bodyCharCount(),
                    state.options().size(),
                    snapshot.contentHeight(),
                    state.statusDanger()
            );
            initialized = true;
        } else if (snapshot == null) {
            snapshot = buildSnapshot(state);
            animator.updateTargetHeight(snapshot.contentHeight());
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void tick() {
        if (minecraft == null || minecraft.level == null || minecraft.player == null) {
            super.onClose();
            return;
        }
        if (animator.isCloseFinished()) {
            super.onClose();
            return;
        }
        var npc = minecraft.level.getEntity(state.entityId());
        if (npc == null || !npc.isAlive() || minecraft.player.distanceToSqr(npc) > 49.0D) {
            beginClose();
        }
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partialTick) {
        ensureInitialized();
        if (!initialized || snapshot == null) {
            return;
        }

        scale = Math.min(width / 960.0F, height / 540.0F);
        ox = (width - 960.0F * scale) / 2.0F;
        oy = (height - 540.0F * scale) / 2.0F;
        double x = (mx - ox) / scale;
        double y = (my - oy) / scale;

        if (!Double.isNaN(lastMouseX)
                && (Math.abs(mx - lastMouseX) > 0.5D || Math.abs(my - lastMouseY) > 0.5D)) {
            keyboardFocus = -1;
        }
        lastMouseX = mx;
        lastMouseY = my;

        int hoveredIndex = findHoveredOption(x, y);
        int focusedIndex = hoveredIndex >= 0 ? hoveredIndex : keyboardFocus;
        FieldDialogueAnimator.RenderState<PageSnapshot> anim = animator.update(System.nanoTime(), focusedIndex);
        if (anim == null || anim.closeFinished()) {
            super.onClose();
            return;
        }

        float screenAlpha = anim.screenAlpha();
        if (screenAlpha < 0.004F) {
            return;
        }

        float blockTop = Math.max(MIN_TOP_Y, BOTTOM_Y - anim.displayHeight());
        drawBottomVignette(g, blockTop, anim.displayHeight(), screenAlpha);

        g.pose().pushPose();
        g.pose().translate(ox, oy, 0.0F);
        g.pose().scale(scale, scale, 1.0F);
        var ui = new ExtendedGuiGraphics(g);

        PageSnapshot cur = anim.current();
        float headerY = blockTop + anim.screenOffsetY();
        drawHeader(g, cur, headerY, screenAlpha);

        float bodyStartY = headerY + cur.headerHeight() + HEADER_BODY_GAP;

        if (anim.outgoing() != null && anim.outgoingAlpha() > 0.015F) {
            drawOutgoingBodyAndOptions(g, ui, anim.outgoing(),
                    bodyStartY + anim.outgoingOffsetY(),
                    screenAlpha * anim.outgoingAlpha(),
                    anim.outgoingClickedIndex(),
                    anim.outgoingClickPulse());
        }

        drawActiveBodyAndOptions(g, ui, cur, bodyStartY, anim);

        g.flush();
        g.pose().popPose();
    }

    private void drawBottomVignette(GuiGraphics g, float blockTopDesignY, float blockHeightDesign, float alpha) {
        if (alpha <= 0.004F) {
            return;
        }
        int blockTopPx = Math.round(oy + blockTopDesignY * scale);
        int featherPx = Math.round(78.0F * scale);
        int shadowTop = Math.max(0, blockTopPx - featherPx);
        int band1End = Math.min(height, Math.max(shadowTop + 1, blockTopPx - Math.round(12.0F * scale)));
        int band2End = Math.min(height, Math.max(band1End + 1,
                blockTopPx + Math.round(Math.min(blockHeightDesign * 0.48F, 74.0F) * scale)));

        int c0 = GlassTheme.withAlpha(0x0007090B, alpha);
        int c1 = GlassTheme.withAlpha(0x4207090B, alpha);
        int c2 = GlassTheme.withAlpha(0xA607090B, alpha);
        int c3 = GlassTheme.withAlpha(0xDE050709, alpha);

        g.fillGradient(0, shadowTop, width, band1End, c0, c1);
        g.fillGradient(0, band1End, width, band2End, c1, c2);
        if (band2End < height) {
            g.fillGradient(0, band2End, width, height, c2, c3);
        }
    }

    private void drawHeader(GuiGraphics g, PageSnapshot page, float topY, float alpha) {
        if (alpha < MIN_TEXT_ALPHA) {
            return;
        }
        String speaker = page.packet().speaker();
        String role = page.packet().role();
        g.pose().pushPose();
        g.pose().translate(CONTENT_LEFT, topY, 0.0F);
        drawAlphaString(g, speaker, 0, 0, GlassTheme.TEXT, alpha);
        if (!role.isEmpty()) {
            if (page.roleInline()) {
                drawAlphaString(g, role, page.speakerWidth() + ROLE_INLINE_GAP, 0, ROLE_COLOR, alpha);
            } else {
                drawAlphaString(g, role, 0, 12, ROLE_COLOR, alpha);
            }
        }
        g.pose().popPose();
    }

    private void drawOutgoingBodyAndOptions(GuiGraphics g, ExtendedGuiGraphics ui, PageSnapshot out,
                                            float startY, float alpha, int clickedIndex, float clickPulse) {
        if (alpha < MIN_TEXT_ALPHA) {
            return;
        }
        float cursorY = startY;
        g.pose().pushPose();
        g.pose().translate(CONTENT_LEFT, cursorY, 0.0F);
        for (int i = 0; i < out.bodyLines().size(); i++) {
            drawAlphaString(g, out.bodyLines().get(i), 0, i * BODY_LINE_HEIGHT, GlassTheme.TEXT, alpha);
        }
        g.pose().popPose();
        cursorY += out.bodyLines().size() * BODY_LINE_HEIGHT;

        if (!out.statusLines().isEmpty()) {
            cursorY += BODY_STATUS_GAP;
            int statusColor = out.packet().statusDanger() ? GlassTheme.DANGER : STATUS_COLOR;
            g.pose().pushPose();
            g.pose().translate(CONTENT_LEFT, cursorY, 0.0F);
            for (int i = 0; i < out.statusLines().size(); i++) {
                drawAlphaString(g, out.statusLines().get(i), 0, i * STATUS_LINE_HEIGHT, statusColor, alpha);
            }
            g.pose().popPose();
            cursorY += out.statusLines().size() * STATUS_LINE_HEIGHT;
        }

        List<FieldDialogue.Option> options = out.packet().options();
        if (!options.isEmpty()) {
            cursorY += OPTIONS_TOP_GAP;
            for (int i = 0; i < options.size(); i++) {
                FieldDialogue.Option opt = options.get(i);
                boolean clicked = i == clickedIndex;
                float rowAlpha = clicked ? Math.min(1.0F, alpha * 1.25F) : alpha * 0.45F;
                float hoverT = clicked ? 1.0F : 0.0F;
                float pulse = clicked ? clickPulse : 0.0F;
                drawOptionRow(g, ui, i, opt, out.optionLabels().get(i), cursorY, rowAlpha, hoverT, pulse);
                cursorY += OPTION_HEIGHT + OPTION_GAP;
            }
        }
    }

    private void drawActiveBodyAndOptions(GuiGraphics g, ExtendedGuiGraphics ui, PageSnapshot page,
                                          float bodyStartY,
                                          FieldDialogueAnimator.RenderState<PageSnapshot> anim) {
        float screenAlpha = anim.screenAlpha();
        float bodyAlpha = screenAlpha * anim.incomingAlpha();
        float cursorY = bodyStartY + anim.incomingOffsetY();

        if (bodyAlpha >= MIN_TEXT_ALPHA) {
            drawRevealedBody(g, page.bodyLines(), cursorY, bodyAlpha, anim.revealedChars());
        }
        cursorY += page.bodyLines().size() * BODY_LINE_HEIGHT;

        if (!page.statusLines().isEmpty()) {
            cursorY += BODY_STATUS_GAP;
            float statusAlpha = screenAlpha * anim.statusAlpha();
            if (statusAlpha >= MIN_TEXT_ALPHA) {
                int statusColor = page.packet().statusDanger() ? GlassTheme.DANGER : STATUS_COLOR;
                g.pose().pushPose();
                g.pose().translate(CONTENT_LEFT + anim.statusOffsetX(), cursorY + anim.statusOffsetY(), 0.0F);
                for (int i = 0; i < page.statusLines().size(); i++) {
                    drawAlphaString(g, page.statusLines().get(i), 0, i * STATUS_LINE_HEIGHT, statusColor, statusAlpha);
                }
                g.pose().popPose();
            }
            cursorY += page.statusLines().size() * STATUS_LINE_HEIGHT;
        }

        optionRects.clear();
        List<FieldDialogue.Option> options = page.packet().options();
        if (!options.isEmpty()) {
            cursorY += OPTIONS_TOP_GAP;
            for (int i = 0; i < options.size(); i++) {
                FieldDialogue.Option opt = options.get(i);
                float top = cursorY;
                float bottom = top + OPTION_HEIGHT;
                optionRects.add(new OptionRect(i, opt, CONTENT_LEFT - 4.0F, top, CONTENT_RIGHT, bottom));

                float reveal = anim.optionReveal(i);
                float rowAlpha = screenAlpha * reveal * anim.optionDimFactor(i);
                if (rowAlpha >= MIN_TEXT_ALPHA) {
                    float hoverT = opt.enabled() ? anim.optionHoverAt(i) : 0.0F;
                    float pulse = opt.enabled() ? anim.optionClickPulseAt(i) : 0.0F;
                    drawOptionRow(g, ui, i, opt, page.optionLabels().get(i),
                            top + anim.optionOffsetY(i), rowAlpha, hoverT, pulse);
                }
                cursorY += OPTION_HEIGHT + OPTION_GAP;
            }
        }
    }

    private void drawRevealedBody(GuiGraphics g, List<String> lines, float topY,
                                  float alpha, float revealedChars) {
        if (revealedChars <= 0.01F) {
            return;
        }
        float remaining = revealedChars;
        g.pose().pushPose();
        g.pose().translate(CONTENT_LEFT, topY, 0.0F);
        for (int i = 0; i < lines.size() && remaining > 0.01F; i++) {
            String line = lines.get(i);
            int y = i * BODY_LINE_HEIGHT;
            int len = line.length();
            if (remaining >= len) {
                drawAlphaString(g, line, 0, y, GlassTheme.TEXT, alpha);
                remaining -= len;
            } else {
                int whole = (int) Math.floor(remaining);
                float frac = remaining - whole;
                int prefixWidth = 0;
                if (whole > 0) {
                    String prefix = line.substring(0, whole);
                    drawAlphaString(g, prefix, 0, y, GlassTheme.TEXT, alpha);
                    prefixWidth = font.width(prefix);
                }
                if (whole < len && frac > 0.03F) {
                    String tip = line.substring(whole, whole + 1);
                    drawAlphaString(g, tip, prefixWidth, y, GlassTheme.TEXT, alpha * frac);
                }
                remaining = 0.0F;
            }
        }
        g.pose().popPose();
    }

    private void drawOptionRow(GuiGraphics g, ExtendedGuiGraphics ui, int index,
                               FieldDialogue.Option opt, String label, float topY,
                               float alpha, float hoverT, float pulse) {
        if (alpha < MIN_TEXT_ALPHA) {
            return;
        }
        boolean enabled = opt.enabled();
        float focusT = enabled ? Math.min(1.0F, hoverT + pulse * 0.65F) : 0.0F;
        float shiftX = enabled ? (hoverT * 4.0F + pulse * 4.5F) : 0.0F;

        g.pose().pushPose();
        g.pose().translate(CONTENT_LEFT + shiftX, topY, 0.0F);

        float keyTop = (OPTION_HEIGHT - KEY_SIZE) * 0.5F;
        if (enabled && focusT > 0.03F) {
            int glow = GlassTheme.withAlpha(KEY_GLOW_AMBER, alpha * focusT * (1.0F + pulse * 0.65F));
            if ((glow >>> 24) > 1) {
                ui.setColor(glow);
                ui.fillRoundRect(-2.5F, keyTop - 2.5F, KEY_SIZE + 2.5F, keyTop + KEY_SIZE + 2.5F, 5.0F);
            }
        }

        int keyFill;
        int keyBorder;
        int digitColor;
        int textColor;
        if (!enabled) {
            keyFill = KEY_FILL_DISABLED;
            keyBorder = KEY_BORDER_DISABLED;
            digitColor = GlassTheme.DIM;
            textColor = GlassTheme.DIM;
        } else {
            keyFill = lerpColor(lerpColor(KEY_FILL_IDLE, KEY_FILL_HOVER, focusT), KEY_FILL_CLICK, pulse * 0.75F);
            keyBorder = lerpColor(lerpColor(KEY_BORDER_IDLE, KEY_BORDER_HOVER, focusT), KEY_BORDER_CLICK, pulse);
            digitColor = lerpColor(lerpColor(KEY_DIGIT_IDLE, KEY_DIGIT_HOVER, focusT), KEY_DIGIT_CLICK, pulse);
            textColor = lerpColor(lerpColor(OPTION_TEXT_IDLE, OPTION_TEXT_HOVER, focusT), OPTION_TEXT_CLICK, pulse * 0.85F);
        }

        ui.setColor(GlassTheme.withAlpha(keyFill, alpha));
        ui.fillRoundRect(0.0F, keyTop, KEY_SIZE, keyTop + KEY_SIZE, 3.0F);
        ui.setColor(GlassTheme.withAlpha(keyBorder, alpha));
        ui.setStrokeWidth(1.0F);
        ui.strokeRoundRect(0.5F, keyTop + 0.5F, KEY_SIZE - 0.5F, keyTop + KEY_SIZE - 0.5F, 2.8F);

        String digit = String.valueOf(index + 1);
        int digitX = Math.round((KEY_SIZE - font.width(digit)) * 0.5F);
        int digitY = Math.round(keyTop + (KEY_SIZE - 8.0F) * 0.5F);
        drawAlphaString(g, digit, digitX, digitY, digitColor, alpha);

        int labelY = Math.round((OPTION_HEIGHT - 8.0F) * 0.5F);
        drawAlphaString(g, label, OPTION_TEXT_OFFSET, labelY, textColor, alpha);

        g.pose().popPose();
    }

    private void drawAlphaString(GuiGraphics g, String text, int x, int y, int baseColor, float alpha) {
        int faded = GlassTheme.withAlpha(baseColor, alpha);
        // Minecraft's Font treats alpha < 4 as opaque; skip to prevent 1-frame pops.
        if (((faded >>> 24) & 0xFF) < 4) {
            return;
        }
        g.drawString(font, text, x, y, faded, false);
    }

    private PageSnapshot buildSnapshot(OpenFieldDialoguePacket packet) {
        int speakerWidth = font.width(packet.speaker());
        boolean hasRole = !packet.role().isEmpty();
        boolean roleInline = hasRole && (speakerWidth + ROLE_INLINE_GAP + font.width(packet.role()) <= CONTENT_WIDTH);
        int headerHeight = !hasRole ? 11 : (roleInline ? 11 : 23);

        List<String> bodyLines = splitPlainLines(packet.body(), CONTENT_WIDTH);
        int bodyChars = 0;
        for (String line : bodyLines) {
            bodyChars += line.length();
        }

        List<String> statusLines = packet.status().isEmpty()
                ? List.of()
                : splitPlainLines(packet.status(), CONTENT_WIDTH);

        int maxOptionTextWidth = CONTENT_WIDTH - OPTION_TEXT_OFFSET - 6;
        List<String> optionLabels = new ArrayList<>(packet.options().size());
        for (FieldDialogue.Option opt : packet.options()) {
            optionLabels.add(fit(opt.label(), maxOptionTextWidth));
        }

        float totalHeight = headerHeight + HEADER_BODY_GAP + bodyLines.size() * BODY_LINE_HEIGHT;
        if (!statusLines.isEmpty()) {
            totalHeight += BODY_STATUS_GAP + statusLines.size() * STATUS_LINE_HEIGHT;
        }
        int optCount = packet.options().size();
        if (optCount > 0) {
            totalHeight += OPTIONS_TOP_GAP + optCount * OPTION_HEIGHT + (optCount - 1) * OPTION_GAP;
        }

        return new PageSnapshot(
                packet,
                roleInline,
                speakerWidth,
                headerHeight,
                bodyLines,
                bodyChars,
                statusLines,
                List.copyOf(optionLabels),
                totalHeight
        );
    }

    private List<String> splitPlainLines(String text, int maxWidth) {
        if (text == null || text.isEmpty()) {
            return List.of();
        }
        List<FormattedText> wrapped = font.getSplitter().splitLines(text, Math.max(16, maxWidth), Style.EMPTY);
        List<String> result = new ArrayList<>(wrapped.size());
        for (FormattedText line : wrapped) {
            result.add(line.getString());
        }
        return List.copyOf(result);
    }

    private int findHoveredOption(double x, double y) {
        for (OptionRect rect : optionRects) {
            if (rect.option().enabled() && rect.contains(x, y)) {
                return rect.index();
            }
        }
        return -1;
    }

    private String fit(String text, int maxWidth) {
        return font.width(text) <= maxWidth ? text
                : font.plainSubstrByWidth(text, Math.max(8, maxWidth - font.width("…"))) + "…";
    }

    private void choose(int index, FieldDialogue.Option opt) {
        if (!animator.isAcceptingInput()) {
            return;
        }
        if (!opt.enabled()) {
            ProjectYUiSounds.itemDeny();
            return;
        }
        long nowMs = System.currentTimeMillis();
        if (nowMs < pendingUntil) {
            return;
        }
        pendingUntil = nowMs + 3000;
        ProjectYUiSounds.click();
        animator.onOptionClicked(System.nanoTime(), index);
        ModNetworking.sendToServer(new FieldDialogueActionPacket(state.entityId(), opt.id()));
    }

    private void moveKeyboardFocus(int delta) {
        List<FieldDialogue.Option> options = state.options();
        if (options.isEmpty()) {
            keyboardFocus = -1;
            return;
        }
        int count = options.size();
        int start = keyboardFocus < 0 ? (delta > 0 ? -1 : 0) : keyboardFocus;
        for (int step = 1; step <= count; step++) {
            int candidate = Math.floorMod(start + delta * step, count);
            if (options.get(candidate).enabled()) {
                keyboardFocus = candidate;
                return;
            }
        }
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button != 0) {
            return super.mouseClicked(mx, my, button);
        }
        if (animator.isClosing()) {
            return true;
        }
        double x = (mx - ox) / scale;
        double y = (my - oy) / scale;
        for (OptionRect rect : optionRects) {
            if (rect.contains(x, y)) {
                choose(rect.index(), rect.option());
                return true;
            }
        }
        animator.skipReveal();
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            if (animator.isClosing()) {
                super.onClose();
            } else {
                beginClose();
            }
            return true;
        }
        if (animator.isClosing()) {
            return true;
        }
        int digitIndex = -1;
        if (keyCode >= GLFW.GLFW_KEY_1 && keyCode <= GLFW.GLFW_KEY_6) {
            digitIndex = keyCode - GLFW.GLFW_KEY_1;
        } else if (keyCode >= GLFW.GLFW_KEY_KP_1 && keyCode <= GLFW.GLFW_KEY_KP_6) {
            digitIndex = keyCode - GLFW.GLFW_KEY_KP_1;
        }
        if (digitIndex >= 0 && digitIndex < state.options().size()) {
            choose(digitIndex, state.options().get(digitIndex));
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_DOWN || keyCode == GLFW.GLFW_KEY_TAB) {
            moveKeyboardFocus(1);
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_UP) {
            moveKeyboardFocus(-1);
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_SPACE) {
            if (!animator.skipReveal() && keyboardFocus >= 0 && keyboardFocus < state.options().size()) {
                choose(keyboardFocus, state.options().get(keyboardFocus));
            }
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
            if (keyboardFocus >= 0 && keyboardFocus < state.options().size()) {
                choose(keyboardFocus, state.options().get(keyboardFocus));
            } else {
                animator.skipReveal();
            }
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private static int lerpColor(int a, int b, float t) {
        float clamped = FieldDialogueAnimator.clamp01(t);
        int aa = (a >>> 24) & 0xFF;
        int ar = (a >>> 16) & 0xFF;
        int ag = (a >>> 8) & 0xFF;
        int ab = a & 0xFF;

        int ba = (b >>> 24) & 0xFF;
        int br = (b >>> 16) & 0xFF;
        int bg = (b >>> 8) & 0xFF;
        int bb = b & 0xFF;

        int oa = Math.round(aa + (ba - aa) * clamped);
        int or = Math.round(ar + (br - ar) * clamped);
        int og = Math.round(ag + (bg - ag) * clamped);
        int ob = Math.round(ab + (bb - ab) * clamped);
        return (oa << 24) | (or << 16) | (og << 8) | ob;
    }
}
