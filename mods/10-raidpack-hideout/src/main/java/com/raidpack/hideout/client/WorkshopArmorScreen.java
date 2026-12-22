package com.raidpack.hideout.client;

import com.raidpack.armor.ArmorDurability;
import com.raidpack.armor.ArmorProfile;
import com.raidpack.armor.ArmorProgression;
import com.raidpack.armor.ArmorProgression.Branch;
import com.raidpack.armor.ArmorProgression.Node;
import com.raidpack.armor.ArmorProgression.Specialization;
import com.raidpack.armor.ArmorProgression.State;
import com.raidpack.armor.ArmorStats;
import com.raidpack.client.GlassItemIcons;
import com.raidpack.client.ProtectionVisuals;
import com.raidpack.content.LegacyArmorItem;
import com.raidpack.hideout.HideoutActionPacket;
import com.raidpack.hideout.HideoutSnapshotPacket;
import com.raidpack.hideout.HideoutWorkshop;
import com.raidpack.hideout.client.WorkshopLayout.RadialPoint;
import com.raidpack.hideout.client.WorkshopLayout.Rect;
import com.raidpack.network.ModNetworking;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.raidpack.hideout.client.WorkshopCanvas.*;
import static com.raidpack.hideout.client.WorkshopLayout.*;

public final class WorkshopArmorScreen extends Screen {
    private static final String[] STAT_NAME_KEYS = {"g2.armor.stat.bullet_resistance", "g2.armor.stat.tear_resistance", "g2.armor.stat.bio_protection", "g2.armor.stat.thermal_resistance", "g2.armor.stat.radiation", "g2.armor.stat.psi_protection", "g2.armor.stat.anomaly_protection", "g2.armor.stat.mobility", "g2.armor.stat.healing"};

    private static String statName(int index) {
        return WorkshopCanvas.tr(STAT_NAME_KEYS[index]);
    }
    private static final int[] STAT_ICON_INDEX = {0, 1, 2, 4, 5, 6, 3, 7, 9};

    private final WorkshopCanvas c = new WorkshopCanvas();
    private final float[] branchHover = new float[Branch.values().length];
    private final float[] specHover = new float[Specialization.PLAYABLE.size()];
    private final float[] statHighlight = new float[STAT_NAME_KEYS.length];
    private final Map<String, Float> nodeHover = new HashMap<>();
    private HideoutSnapshotPacket state;
    private int suitSlot = HideoutWorkshop.WORN;
    private String feedback = "", lastHoveredId = "", pulseNodeId = "", pendingInstallId = "";
    private long lastFrameNanos = System.nanoTime();
    private float openProgress, elapsedSec, cardReveal, pulseAge = 1.0F;
    private float suitYaw = -12.0F;
    private float suitYawVelocity;
    private boolean draggingSuit;
    private double lastDragDesignX;
    private static final Rect SUIT_DRAG_AREA = new Rect(RADIAL_CENTER_X - 96, 206, 192, 294);
    private boolean waiting, transition;

    public WorkshopArmorScreen(HideoutSnapshotPacket packet) {
        super(Component.translatable("g2.workshop.title"));
        accept(packet);
    }

    public UUID session() { return state.session(); }
    public void transition() { transition = true; }

    public void accept(HideoutSnapshotPacket packet) {
        if (state != null && state.revision() != packet.revision()) {
            if (!pendingInstallId.isEmpty() && packet.message().isBlank()) {
                pulseNodeId = pendingInstallId;
                pulseAge = 0.0F;
            }
            pendingInstallId = "";
            waiting = false;
            feedback = "";
        }
        state = packet;
        if (!packet.message().isBlank()) {
            feedback = WorkshopCanvas.trMessage(packet.message());
            pendingInstallId = "";
            waiting = false;
        }
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override public void tick() {
        if (minecraft.player == null || !minecraft.player.isAlive()
                || minecraft.player.distanceToSqr(state.pos().getCenter()) > 36) onClose();
    }

    @Override public void render(GuiGraphics g, int x, int y, float delta) {
        c.begin(g, width, height, x, y);
        try {
            c.armorFrame(state.roubles(), () -> request("weapon", ""), () -> request("storage", ""));
            c.closeControl(this::onClose);

            var suits = state.armors();
            var suit = suits.stream().filter(entry -> entry.slot() == suitSlot).findFirst()
                    .orElse(suits.isEmpty() ? null : suits.get(0));
            if (suit == null) {
                c.center(WorkshopCanvas.tr("g2.armor.no_suit"), RADIAL_CENTER_X, 344, 1.24F, MUTED);
                c.center(WorkshopCanvas.tr("g2.armor.equip_suit_hint"), RADIAL_CENTER_X, 372, 1.08F, DIM);
                if (!feedback.isBlank()) {
                    c.center(feedback, RADIAL_CENTER_X, 660, 1.02F, ERROR);
                }
                return;
            }

            suitSlot = suit.slot();
            var profile = ArmorProgression.profile(suit.stack());
            var progress = ArmorProgression.state(suit.stack());
            var nodes = ArmorProgression.nodes(profile);
            int branches = (int) nodes.stream().map(Node::branch).distinct().count();
            int credit = Math.max(0, state.details().getInt("WorkshopCredit"));
            int kits = Math.max(0, state.details().getInt("Kits"));
            int smallKits = Math.max(0, state.details().getInt("SmallKits"));

            Node hovered = findHoveredNode(profile, nodes, branches);
            Specialization hoveredSpec = hovered == null ? findHoveredSpec(profile, branches) : null;
            float dt = stepClock();
            if (!draggingSuit && Math.abs(suitYawVelocity) > 0.05F) {
                suitYaw += suitYawVelocity * dt;
                suitYawVelocity *= (float) Math.exp(-dt * 4.8F);
                if (Math.abs(suitYawVelocity) <= 0.05F) suitYawVelocity = 0.0F;
            }
            openProgress = Math.min(1.0F, openProgress + dt * 4.2F);
            float openEase = 1.0F - (float) Math.pow(1.0F - openProgress, 3);
            if (pulseAge < 1.0F) {
                pulseAge = Math.min(1.0F, pulseAge + dt * 2.2F);
            }
            stepNodeAndBranchAnims(nodes, hovered, hoveredSpec, dt);

            boolean canPreviewNode = hovered != null && ArmorProgression.canInstall(profile, progress, hovered);
            boolean canPreviewBranch = hovered != null && !canPreviewNode
                    && smallKits > 0 && ArmorProgression.canInstallBranch(profile, progress, hovered);
            State after = progress;
            if (canPreviewNode) {
                after = ArmorProgression.install(profile, progress, hovered);
            } else if (canPreviewBranch) {
                after = ArmorProgression.installBranch(profile, progress, hovered);
            } else if (hoveredSpec != null && hoveredSpec != progress.specialization()) {
                after = previewWithSpec(progress, hoveredSpec);
            }

            drawSuitHeader(suit, profile);
            if (profile != null) {
                drawStats(suit.stack(), profile, progress, after, dt);
            }
            drawCenterSuit(g, suit, openEase);
            drawConditionAndRepair(suit.stack(), openEase);

            if (branches == 0) {
                c.center(WorkshopCanvas.tr("g2.armor.no_mods"), RADIAL_CENTER_X, 594, 1.08F, MUTED);
            } else {
                drawRadialTree(g, suit.stack(), profile, progress, nodes, branches, hovered, after, credit, smallKits, openEase);
                drawSpecializations(suit.stack(), profile, progress, hoveredSpec, kits, openEase);
            }

            drawFooterInfo(credit, kits, smallKits);
        } finally {
            c.end();
        }
    }

    private float stepClock() {
        long now = System.nanoTime();
        float dt = Math.max(0.001F, Math.min(0.05F, (now - lastFrameNanos) / 1_000_000_000.0F));
        lastFrameNanos = now;
        elapsedSec += dt;
        return dt;
    }

    private void stepNodeAndBranchAnims(List<Node> nodes, Node hovered, Specialization hoveredSpec, float dt) {
        String hoveredId = hovered != null ? hovered.id()
                : hoveredSpec != null ? "spec:" + hoveredSpec.id() : "";
        if (!hoveredId.equals(lastHoveredId)) {
            cardReveal = hoveredId.isEmpty() ? 0.0F : 0.18F;
            lastHoveredId = hoveredId;
        }
        if (!hoveredId.isEmpty()) {
            cardReveal = approach(cardReveal, 1.0F, dt * 16.0F);
        }
        Branch hoveredBranch = hovered == null ? null : hovered.branch();
        for (Branch b : Branch.values()) {
            branchHover[b.ordinal()] = approach(branchHover[b.ordinal()], b == hoveredBranch ? 1.0F : 0.0F, dt * 12.0F);
        }
        for (int i = 0; i < Specialization.PLAYABLE.size(); i++) {
            specHover[i] = approach(specHover[i], Specialization.PLAYABLE.get(i) == hoveredSpec ? 1.0F : 0.0F, dt * 15.0F);
        }
        for (Node entry : nodes) {
            float cur = nodeHover.getOrDefault(entry.id(), 0.0F);
            float target = entry.id().equals(hoveredId) ? 1.0F : 0.0F;
            nodeHover.put(entry.id(), approach(cur, target, dt * 15.0F));
        }
    }

    private static float approach(float current, float target, float rate) {
        float t = 1.0F - (float) Math.exp(-rate);
        float next = current + (target - current) * t;
        return Math.abs(target - next) < 0.002F ? target : next;
    }

    private void drawSuitHeader(HideoutWorkshop.Armor suit, ArmorProfile profile) {
        int left = 46;
        c.textFit(suit.stack().getHoverName().getString(), left, 102, 1.44F, 272, TEXT);
        String source = suit.slot() == HideoutWorkshop.WORN ? WorkshopCanvas.tr("g2.armor.worn_source") : WorkshopCanvas.tr("g2.common.backpack_slot", suit.slot() + 1);
        String meta = profile == null ? source
                : Component.translatable(profile.rank().titleKey()).getString()
                + " · " + Component.translatable(profile.suitClass().titleKey()).getString()
                + " · " + source;
        if (state.armors().size() > 1) {
            c.button(new Rect(left, 132, 22, 22), "‹", !waiting, () -> cycle(-1));
            c.textFit(meta, left + 28, 137, 0.98F, 212, 0xFFC4C6CA);
            c.button(new Rect(left + 246, 132, 22, 22), "›", !waiting, () -> cycle(1));
        } else {
            c.textFit(meta, left, 132, 1.00F, 272, 0xFFC4C6CA);
        }
    }

    private void drawCenterSuit(GuiGraphics g, HideoutWorkshop.Armor suit, float openEase) {
        c.sprite(RADIAL_STAGE, RADIAL_CENTER_X - 300, RADIAL_CENTER_Y - 300, 600, 600,
                0, 0, 1200, 1200, 1200, 1200, openEase);
        g.flush();
        c.scissor(RADIAL_CENTER_X - 115, 194, 230, 314);
        try {
            if (suit.stack().getItem() instanceof LegacyArmorItem) {
                WorkshopArmorFigure.draw(g, suit.stack(), RADIAL_CENTER_X, 500, 286, suitYaw, elapsedSec);
            } else {
                GlassItemIcons.renderModel(g, c.font, suit.stack(), RADIAL_CENTER_X, 356, 126, 126);
            }
        } finally {
            g.flush();
            g.disableScissor();
        }
    }

    private void drawConditionAndRepair(ItemStack stack, float openEase) {
        if (!stack.isDamageableItem() || stack.getMaxDamage() <= 0) return;
        int max = stack.getMaxDamage();
        int cur = Math.max(0, max - stack.getDamageValue());
        float ratio = Math.max(0.0F, Math.min(1.0F, cur / (float) max)) * openEase;
        float factor = ArmorDurability.protectionFactor(stack);
        int color = factor >= 1.0F ? ACCENT : factor >= 0.75F ? ACCENT_BRIGHT : factor > 0.0F ? ERROR : DIM;

        String label = cur + " / " + max;
        if (factor < 1.0F) {
            label += factor <= 0.0F ? " " + WorkshopCanvas.tr("g2.armor.broken_suffix") : " " + WorkshopCanvas.tr("g2.armor.damaged_percent", Math.round(factor * 100));
        }
        c.center(label, RADIAL_CENTER_X, 513, 0.98F, withAlpha(factor >= 1.0F ? TEXT : color, openEase));

        float arcStart = 108F;
        float arcEnd = 72F;
        c.arc(RADIAL_CENTER_X, RADIAL_CENTER_Y, 182, arcEnd, arcStart, 2.1F, withAlpha(0x46383B42, openEase));
        if (ratio > 0.005F) {
            c.arc(RADIAL_CENTER_X, RADIAL_CENTER_Y, 182, arcStart - (arcStart - arcEnd) * ratio, arcStart, 2.1F,
                    withAlpha(color, openEase));
        }

        if (stack.isDamaged()) {
            int fullCost = ArmorDurability.repairCost(stack);
            if (state.roubles() >= fullCost) {
                c.button(REPAIR, WorkshopCanvas.tr("g2.armor.repair_full", money(fullCost)), !waiting, () -> request("repair", suitSlot + ":full"));
            } else {
                var partial = ArmorDurability.repair(stack, state.roubles());
                if (partial.restoredPoints() > 0 && partial.spentRoubles() > 0) {
                    c.button(REPAIR, WorkshopCanvas.tr("g2.armor.repair_partial", money(partial.spentRoubles())), !waiting,
                            () -> request("repair", suitSlot + ":partial"));
                } else {
                    c.button(REPAIR, money(fullCost), false, () -> {});
                    if (c.over(REPAIR)) {
                        c.tooltip(WorkshopCanvas.tr("g2.armor.repair_no_funds_title"), WorkshopCanvas.tr("g2.armor.repair_requires", money(fullCost)), ERROR, null);
                    }
                }
            }
        }
    }

    private Node findHoveredNode(ArmorProfile profile, List<Node> nodes, int branches) {
        if (waiting || profile == null || branches == 0) return null;
        for (Node entry : nodes) {
            boolean fork = ArmorProgression.hasChoice(profile, entry.branch());
            RadialPoint point = radialNode(entry.branch(), branches, entry.tier(), entry.choice(), entry.tier() == 3 && fork);
            if (c.overCircle(point, RADIAL_NODE_RADIUS + 4)) return entry;
        }
        return null;
    }

    private Specialization findHoveredSpec(ArmorProfile profile, int branches) {
        if (waiting || profile == null || branches == 0) return null;
        for (int i = 0; i < Specialization.PLAYABLE.size(); i++) {
            if (c.over(specCard(i))) return Specialization.PLAYABLE.get(i);
        }
        return null;
    }

    private static State previewWithSpec(State progress, Specialization spec) {
        return new State(progress.ballistics(), progress.mutants(), progress.anomaly(), progress.utility(),
                progress.physicalChoice(), progress.anomalyChoice(), progress.utilityChoice(), spec);
    }

    private void drawSpecializations(ItemStack suit, ArmorProfile profile, State progress,
                                     Specialization hoveredSpec, int kits, float openEase) {
        boolean unlocked = ArmorProgression.isFullyUpgraded(profile, progress);
        c.text(WorkshopCanvas.tr("g2.armor.spec_heading"), SPEC_LEFT, SPEC_TOP, 0.84F, withAlpha(MUTED, openEase));
        if (unlocked) {
            String kitStatus = WorkshopCanvas.tr("g2.armor.kits_footer", kits);
            c.textFit(kitStatus, SPEC_LEFT, SPEC_TOP + 17, 0.92F, SPEC_WIDTH,
                    withAlpha(kits > 0 ? ACCENT : MUTED, openEase));
        } else {
            c.lock(SPEC_LEFT, SPEC_TOP + 17, withAlpha(MUTED, openEase));
            c.textFit(WorkshopCanvas.tr("g2.armor.spec_locked_short"), SPEC_LEFT + 13, SPEC_TOP + 17, 0.90F,
                    SPEC_WIDTH - 13, withAlpha(MUTED, openEase));
        }

        for (int i = 0; i < Specialization.PLAYABLE.size(); i++) {
            Specialization spec = Specialization.PLAYABLE.get(i);
            Rect card = specCard(i);
            boolean installed = progress.specialization() == spec;
            boolean available = unlocked && !installed;
            boolean canApply = available && kits > 0;
            float h = specHover[i];

            int body = installed ? withAlpha(ACCENT_FILL, openEase)
                    : available ? withAlpha(h > 0.01F ? 0x62261F16 : 0x4E14161A, openEase)
                    : withAlpha(0x360C0D0F, openEase);
            int border = installed ? withAlpha(ACCENT, openEase)
                    : canApply && h > 0.01F ? withAlpha(ACCENT_BRIGHT, openEase)
                    : available ? withAlpha(0x7650545C, openEase)
                    : withAlpha(0x42363940, openEase);
            c.box(card, body, border, 5);

            String pulseId = "spec:" + spec.id();
            if (pulseId.equals(pulseNodeId) && pulseAge < 1.0F) {
                float pulseAlpha = (1.0F - pulseAge) * (1.0F - pulseAge);
                c.outline(card, withAlpha(ACCENT_BRIGHT, pulseAlpha), 2.0F, 5);
            }

            int iconIdx = specIconIndex(spec);
            float iconAlpha = openEase * (installed || available ? 0.95F : 0.45F);
            float tint = installed ? 1.0F : 0.84F + 0.12F * h;
            c.tintedSprite(STAT_ICONS, card.x() + 12, card.y() + 14, 22, 22,
                    iconIdx * 64F, 0F, 64, 64, 640, 64, tint, tint * (installed ? 0.90F : 0.96F),
                    installed ? 0.62F : 0.88F, iconAlpha);

            int titleColor = withAlpha(installed ? ACCENT_BRIGHT : available ? TEXT : MUTED, openEase);
            c.textFit(WorkshopCanvas.tr(spec.titleKey()), card.x() + 42, card.y() + 13, 1.02F,
                    card.width() - 68, titleColor);

            if (installed) {
                c.right("✓", card.right() - 12, card.y() + 13, 1.08F, withAlpha(ACCENT, openEase));
            } else if (!unlocked) {
                c.lock(card.right() - 20, card.y() + 14, withAlpha(DIM, openEase));
            }

            int descColor = withAlpha(installed ? ACCENT : available ? MUTED : DIM, openEase);
            c.textFit(WorkshopCanvas.tr(spec.descKey()), card.x() + 12, card.y() + 46, 0.86F,
                    card.width() - 24, descColor);

            if (spec == hoveredSpec) {
                State base = installed ? previewWithSpec(progress, Specialization.NONE) : progress;
                State target = installed ? progress : previewWithSpec(progress, spec);
                List<String> effects = new ArrayList<>(collectEffects(suit, profile, base, target));
                addSpecUniqueEffects(spec, effects);

                String priceLine = installed ? "" : WorkshopCanvas.tr("g2.armor.spec_cost_kit");
                String status;
                int statusColor;
                String hint;
                if (installed) {
                    status = WorkshopCanvas.tr("g2.armor.installed");
                    statusColor = ACCENT;
                    hint = WorkshopCanvas.tr("g2.armor.spec_badge");
                } else if (!unlocked) {
                    status = WorkshopCanvas.tr("g2.armor.spec_requires_full");
                    statusColor = MUTED;
                    hint = WorkshopCanvas.tr("g2.armor.spec_badge");
                } else if (kits <= 0) {
                    status = WorkshopCanvas.tr("g2.armor.spec_missing_kit");
                    statusColor = ERROR;
                    hint = WorkshopCanvas.tr("g2.armor.spec_badge");
                } else {
                    status = progress.specialization() == Specialization.NONE
                            ? WorkshopCanvas.tr("g2.armor.consumes_kit")
                            : WorkshopCanvas.tr("g2.armor.spec_replaces_current");
                    statusColor = ACCENT;
                    hint = WorkshopCanvas.tr("g2.armor.install_hint");
                }

                c.hoverCard(card.x(), card.centerY(), false, cardReveal,
                        WorkshopCanvas.tr(spec.titleKey()), effects, priceLine, status, statusColor, hint);
            }

            if (canApply && !waiting) {
                c.hit(card, () -> {
                    pendingInstallId = "spec:" + spec.id();
                    request("specialize", suitSlot + ":" + spec.id());
                });
            }
        }
    }

    private static int specIconIndex(Specialization spec) {
        return switch (spec) {
            case COMBAT -> 0;
            case SCIENTIFIC -> 3;
            case EXPLORER -> 8;
            default -> 0;
        };
    }

    private static void addSpecUniqueEffects(Specialization spec, List<String> out) {
        switch (spec) {
            case COMBAT -> out.add(WorkshopCanvas.tr("g2.armor.spec_fx.wear"));
            case SCIENTIFIC -> out.add(WorkshopCanvas.tr("g2.armor.spec_fx.clearance"));
            case EXPLORER -> {
                out.add(WorkshopCanvas.tr("g2.armor.spec_fx.exhaustion"));
                out.add(WorkshopCanvas.tr("g2.armor.spec_fx.regen"));
            }
            default -> {}
        }
    }

    private void drawRadialTree(GuiGraphics g, ItemStack suit, ArmorProfile profile, State progress, List<Node> nodes,
                                int branches, Node hovered, State after, int credit, int smallKits, float openEase) {
        float wheelScale = 0.94F + 0.06F * openEase;
        g.pose().pushPose();
        g.pose().translate(RADIAL_CENTER_X, RADIAL_CENTER_Y, 0);
        g.pose().scale(wheelScale, wheelScale, 1.0F);
        g.pose().translate(-RADIAL_CENTER_X, -RADIAL_CENTER_Y, 0);
        try {
            for (Branch branch : Branch.values()) {
                if (!ArmorProgression.available(profile, branch)) continue;
                boolean fork = ArmorProgression.hasChoice(profile, branch);
                int level = progress.level(branch);
                float bHover = branchHover[branch.ordinal()];

                ResourceLocation baseQuad = level > 0 ? RADIAL_QUADRANTS_INST : RADIAL_QUADRANTS_IDLE;
                drawQuadrantSprite(baseQuad, branch, openEase);
                if (bHover > 0.01F) {
                    drawQuadrantSprite(RADIAL_QUADRANTS_ACT, branch, openEase * bHover);
                }

                if (fork) {
                    boolean secondInstalled = nodes.stream().anyMatch(e -> e.branch() == branch && e.tier() == 3
                            && e.choice() == 1 && ArmorProgression.installed(progress, e));
                    boolean thirdAvailable = nodes.stream().anyMatch(e -> e.branch() == branch && e.tier() == 3
                            && (ArmorProgression.canInstall(profile, progress, e)
                            || (smallKits > 0 && ArmorProgression.canInstallBranch(profile, progress, e))));
                    float secondHover = nodes.stream()
                            .filter(e -> e.branch() == branch && e.tier() == 3 && e.choice() == 1)
                            .map(e -> nodeHover.getOrDefault(e.id(), 0.0F)).findFirst().orElse(0.0F);

                    ResourceLocation baseFork = secondInstalled || thirdAvailable ? RADIAL_FORKS_INST : RADIAL_FORKS_IDLE;
                    drawQuadrantSprite(baseFork, branch, openEase);
                    float actAlpha = Math.max(secondHover, thirdAvailable ? bHover : 0.0F);
                    if (actAlpha > 0.01F) {
                        drawQuadrantSprite(RADIAL_FORKS_ACT, branch, openEase * actAlpha);
                    }
                }
            }

            float availPulse = 0.78F + 0.22F * (float) Math.sin(elapsedSec * 2.5);
            for (Node entry : nodes) {
                boolean fork = ArmorProgression.hasChoice(profile, entry.branch());
                RadialPoint point = radialNode(entry.branch(), branches, entry.tier(), entry.choice(), entry.tier() == 3 && fork);
                drawRadialNode(g, suit, profile, progress, after, entry, point, entry.equals(hovered),
                        credit, smallKits, openEase, availPulse);
            }
        } finally {
            g.pose().popPose();
        }
    }

    private void drawQuadrantSprite(ResourceLocation tex, Branch branch, float alpha) {
        if (alpha <= 0.005F) return;
        boolean right = branch == Branch.ANOMALY || branch == Branch.UTILITY;
        boolean bottom = branch == Branch.MUTANTS || branch == Branch.UTILITY;
        int dx = right ? RADIAL_CENTER_X : RADIAL_CENTER_X - 400;
        int dy = bottom ? RADIAL_CENTER_Y : RADIAL_CENTER_Y - 400;
        float u = right ? 1200F : 0F;
        float v = bottom ? 1200F : 0F;
        c.sprite(tex, dx, dy, 400, 400, u, v, 1200, 1200, 2400, 2400, alpha);
    }

    private void drawRadialNode(GuiGraphics g, ItemStack suit, ArmorProfile profile, State progress, State after, Node entry,
                                RadialPoint p, boolean isHovered, int credit, int smallKits, float openEase, float availPulse) {
        boolean installed = ArmorProgression.installed(progress, entry);
        boolean available = ArmorProgression.canInstall(profile, progress, entry);
        boolean branchViaSmallKit = smallKits > 0 && ArmorProgression.canInstallBranch(profile, progress, entry);
        boolean interactive = available || branchViaSmallKit;
        boolean skipped = !installed && progress.level(entry.branch()) >= entry.tier();

        int listed = ArmorProgression.price(profile, entry);
        var quote = HideoutWorkshop.quote(listed, credit);
        int payable = quote.roubles();
        boolean canBuy = available && payable <= state.roubles();

        float h = nodeHover.getOrDefault(entry.id(), 0.0F);
        float nodeScale = 1.0F + 0.09F * h;

        g.pose().pushPose();
        g.pose().translate(p.x(), p.y(), 0);
        g.pose().scale(nodeScale, nodeScale, 1.0F);
        try {
            int baseIdx = installed ? 1 : interactive ? 2 : 0;
            float baseAlpha = openEase * (interactive && !isHovered ? availPulse : 1.0F);
            c.sprite(RADIAL_NODES, -48, -48, 96, 96, baseIdx * 288F, 0F, 288, 288, 1440, 288, baseAlpha);
            if (h > 0.01F) {
                int hoverIdx = interactive ? 3 : 4;
                c.sprite(RADIAL_NODES, -48, -48, 96, 96, hoverIdx * 288F, 0F, 288, 288, 1440, 288, openEase * h);
            }

            float artAlpha = openEase * (installed || interactive || h > 0.05F
                    ? 0.94F + 0.06F * h : skipped ? 0.38F : 0.62F);
            c.art(artIndex(entry), new Rect(-21, -21, 42, 42), artAlpha);
        } finally {
            g.pose().popPose();
        }

        // Expanding install shockwave ring when an upgrade succeeds
        if (entry.id().equals(pulseNodeId) && pulseAge < 1.0F) {
            float ease = 1.0F - (float) Math.pow(1.0F - pulseAge, 2);
            float pulseRadius = RADIAL_NODE_RADIUS * (1.0F + 0.72F * ease);
            float pulseAlpha = (1.0F - pulseAge) * (1.0F - pulseAge);
            c.circle(p.x(), p.y(), pulseRadius, 0, withAlpha(ACCENT_BRIGHT, pulseAlpha), 2.2F);
        }

        if (isHovered) {
            State previewBase;
            State previewAfter;
            if (!available && branchViaSmallKit) {
                previewBase = progress;
                previewAfter = ArmorProgression.installBranch(profile, progress, entry);
            } else {
                previewBase = available ? progress : hypotheticalBase(profile, progress, entry);
                previewAfter = ArmorProgression.canInstall(profile, previewBase, entry)
                        ? ArmorProgression.install(profile, previewBase, entry) : previewBase;
            }
            List<String> effects = !installed ? collectEffects(suit, profile, previewBase, previewAfter) : List.of();

            String priceLine = "";
            String status = "";
            int statusColor = TEXT;
            String hint = "";
            if (installed) {
                status = WorkshopCanvas.tr("g2.armor.installed");
                statusColor = ACCENT;
                hint = WorkshopCanvas.tr("g2.armor.tier", roman(entry.tier()));
            } else if (!available && branchViaSmallKit) {
                priceLine = WorkshopCanvas.tr("g2.armor.small_kit_cost");
                status = WorkshopCanvas.tr("g2.armor.small_kit_branch");
                statusColor = ACCENT;
                hint = WorkshopCanvas.tr("g2.armor.small_kit_install_hint");
            } else if (available) {
                if (quote.credit() > 0) {
                    priceLine = payable == 0 ? WorkshopCanvas.tr("g2.armor.free") : money(payable);
                    status = WorkshopCanvas.tr("g2.armor.with_credit", money(quote.credit()));
                    statusColor = payable <= state.roubles() ? ACCENT_BRIGHT : ERROR;
                } else {
                    priceLine = listed == 0 ? WorkshopCanvas.tr("g2.armor.free") : money(payable);
                    statusColor = payable <= state.roubles() ? TEXT : ERROR;
                }
                if (payable > state.roubles()) {
                    if (branchViaSmallKit) {
                        status = WorkshopCanvas.tr("g2.armor.small_kit_rmb_alt");
                        statusColor = ACCENT;
                        hint = WorkshopCanvas.tr("g2.armor.small_kit_rmb_hint");
                    } else {
                        status = WorkshopCanvas.tr("g2.armor.not_enough", money(payable - state.roubles()));
                        statusColor = ERROR;
                        hint = WorkshopCanvas.tr("g2.armor.tier", roman(entry.tier()));
                    }
                } else if (branchViaSmallKit) {
                    if (status.isEmpty()) status = WorkshopCanvas.tr("g2.armor.small_kit_rmb_alt");
                    hint = WorkshopCanvas.tr("g2.armor.install_or_small_kit_hint");
                } else {
                    hint = WorkshopCanvas.tr("g2.armor.install_hint");
                }
            } else {
                priceLine = listed == 0 ? "" : money(listed);
                status = requirement(profile, progress, entry, smallKits);
                statusColor = MUTED;
                hint = WorkshopCanvas.tr("g2.armor.tier", roman(entry.tier()));
            }

            boolean rightSide = p.x() >= RADIAL_CENTER_X;
            float anchorX = p.x() + (rightSide ? RADIAL_NODE_RADIUS : -RADIAL_NODE_RADIUS);
            c.hoverCard(anchorX, p.y(), rightSide, cardReveal, WorkshopCanvas.tr(entry.nameKey()), effects, priceLine, status, statusColor, hint);
        }

        if (!waiting) {
            if (canBuy) {
                c.hitCircle(p, RADIAL_NODE_RADIUS, () -> {
                    pendingInstallId = entry.id();
                    request("modify", suitSlot + ":" + entry.id());
                });
            } else if (!available && branchViaSmallKit) {
                c.hitCircle(p, RADIAL_NODE_RADIUS, () -> {
                    pendingInstallId = entry.id();
                    request("modify_branch", suitSlot + ":" + entry.id());
                });
            }
            if (branchViaSmallKit) {
                c.hitCircleRight(p, RADIAL_NODE_RADIUS, () -> {
                    pendingInstallId = entry.id();
                    request("modify_branch", suitSlot + ":" + entry.id());
                });
            }
        }
    }

    private static State hypotheticalBase(ArmorProfile profile, State progress, Node entry) {
        int tier = entry.tier();
        int b = entry.branch() == Branch.BALLISTICS ? tier - 1 : progress.ballistics();
        int m = entry.branch() == Branch.MUTANTS ? tier - 1 : progress.mutants();
        int a = entry.branch() == Branch.ANOMALY ? tier - 1 : progress.anomaly();
        int u = entry.branch() == Branch.UTILITY ? tier - 1 : progress.utility();
        if (entry.branch() == Branch.BALLISTICS && tier == 3 && ArmorProgression.available(profile, Branch.MUTANTS)) {
            m = Math.max(m, 2);
        }
        return new State(b, m, a, u, progress.physicalChoice(), progress.anomalyChoice(), progress.utilityChoice(),
                progress.specialization());
    }

    private static String roman(int tier) {
        return tier == 1 ? "I" : tier == 2 ? "II" : "III";
    }

    private List<String> collectEffects(ItemStack stack, ArmorProfile profile, State before, State after) {
        float wearFactor = ArmorDurability.protectionFactor(stack);
        boolean intact = wearFactor > 0.0F;
        ArmorStats a = ArmorDurability.applyDurability(ArmorProgression.effective(profile, before), wearFactor);
        ArmorStats b = ArmorDurability.applyDurability(ArmorProgression.effective(profile, after), wearFactor);
        float[] initial = statValues(profile, before, a, intact);
        float[] preview = statValues(profile, after, b, intact);
        List<String> out = new ArrayList<>();
        for (int i = 0; i < STAT_NAME_KEYS.length; i++) {
            float diff = preview[i] - initial[i];
            if (Math.abs(diff) < 0.0005F) continue;
            String oldStr = formatStat(i, initial[i]);
            String newStr = formatStat(i, preview[i]);
            if (!oldStr.equals(newStr)) {
                out.add(statName(i) + "  " + oldStr + " → " + newStr);
            }
        }
        return out;
    }

    private void drawStats(ItemStack stack, ArmorProfile profile, State before, State after, float dt) {
        float wearFactor = ArmorDurability.protectionFactor(stack);
        boolean intact = wearFactor > 0.0F;
        ArmorStats a = ArmorDurability.applyDurability(ArmorProgression.effective(profile, before), wearFactor);
        ArmorStats b = ArmorDurability.applyDurability(ArmorProgression.effective(profile, after), wearFactor);
        float[] initial = statValues(profile, before, a, intact);
        float[] preview = statValues(profile, after, b, intact);

        int visibleRows = 0;
        for (int i = 0; i < STAT_NAME_KEYS.length; i++) {
            boolean isProtection = i < ProtectionVisuals.values().length;
            boolean changed = !formatStat(i, initial[i]).equals(formatStat(i, preview[i]));
            if (isProtection || Math.abs(initial[i]) > 0.0001F || changed) visibleRows++;
        }
        int step = 42;
        int y = Math.max(STATS_TOP, 382 - (visibleRows * step) / 2);
        for (int i = 0; i < STAT_NAME_KEYS.length; i++) {
            boolean isProtection = i < ProtectionVisuals.values().length;
            String old = formatStat(i, initial[i]);
            String value = formatStat(i, preview[i]);
            boolean changed = !old.equals(value);
            if (!isProtection && Math.abs(initial[i]) <= 0.0001F && !changed) continue;

            statHighlight[i] = approach(statHighlight[i], changed ? 1.0F : 0.0F, dt * 14.0F);
            float hi = statHighlight[i];

            Rect row = new Rect(STATS_LEFT - 10, y - 5, STATS_WIDTH, 34);
            if (hi > 0.01F) {
                c.box(row, withAlpha(0x2EFFAF32, hi), 0, 4);
                c.g.fill(row.x(), row.y() + 4, row.x() + 2, row.bottom() - 4, withAlpha(ACCENT, hi));
            }

            float r = 0.80F + (0.96F - 0.80F) * hi;
            float gr = 0.82F + (0.82F - 0.82F) * hi;
            float bl = 0.80F + (0.50F - 0.80F) * hi;
            float al = 0.88F + 0.12F * hi;
            c.tintedSprite(STAT_ICONS, STATS_LEFT, y, 24, 24,
                    STAT_ICON_INDEX[i] * 64F, 0F, 64, 64, 640, 64, r, gr, bl, al);

            if (changed) {
                c.text(old + " → ", STATS_LEFT + 36, y + 6, 1.10F, MUTED);
                c.text(value, STATS_LEFT + 36 + c.measure(old + " → ", 1.10F), y + 6, 1.16F, ACCENT_BRIGHT);
            } else {
                c.text(value, STATS_LEFT + 36, y + 6, 1.14F, TEXT);
            }

            if (c.over(row)) {
                c.tooltip(statName(i));
            }
            y += step;
        }
    }

    private void drawFooterInfo(int credit, int kits, int smallKits) {
        if (!feedback.isBlank()) {
            c.center(feedback, RADIAL_CENTER_X, 660, 1.02F, ERROR);
            return;
        }
        if (kits <= 0 && smallKits <= 0 && credit <= 0) return;
        String summary = "";
        if (smallKits > 0) summary += WorkshopCanvas.tr("g2.armor.small_kits_footer", smallKits);
        if (kits > 0) summary += (summary.isEmpty() ? "" : "  ·  ") + WorkshopCanvas.tr("g2.armor.kits_footer", kits);
        if (credit > 0) summary += (summary.isEmpty() ? "" : "  ·  ") + WorkshopCanvas.tr("g2.armor.credit_footer", money(credit));
        c.right(summary, 1244, 660, 1.0F, MUTED);
    }

    private static String requirement(ArmorProfile profile, State progress, Node node, int smallKits) {
        if (progress.level(node.branch()) >= node.tier()) return WorkshopCanvas.tr("g2.armor.other_variant_installed");
        Branch branch = node.branch();
        int tier = node.tier() - 1;
        if (branch == Branch.BALLISTICS && tier == 2
                && (progress.level(branch) >= tier || smallKits > 0)
                && ArmorProgression.available(profile, Branch.MUTANTS) && progress.mutants() < 2) {
            branch = Branch.MUTANTS;
        }
        for (Node entry : ArmorProgression.nodes(profile)) {
            if (entry.branch() == branch && entry.tier() == tier) return WorkshopCanvas.tr("g2.armor.requires_entry", WorkshopCanvas.tr(entry.nameKey()));
        }
        return WorkshopCanvas.tr("g2.armor.needs_previous_tier");
    }

    private static int artIndex(Node node) {
        return switch (node.branch()) {
            case BALLISTICS -> node.tier() < 3 ? node.tier() - 1 : 2 + node.choice();
            case MUTANTS -> 3 + node.tier();
            case ANOMALY -> node.tier() < 3 ? 6 + node.tier() : switch (node.nameKey()) {
                case "g5.armor.node.anomaly_charcoal" -> 9;
                case "g5.armor.node.anomaly_tungsten" -> 10;
                case "g5.armor.node.anomaly_silica" -> 11;
                default -> 12;
            };
            case UTILITY -> node.tier() < 3 ? 12 + node.tier() : 15 + node.choice();
        };
    }

    private static String formatStat(int index, float value) {
        if (index == 7) {
            int pct = Math.round(value * 100);
            if (pct > 0) return "+" + pct + "%";
            if (pct < 0) return "−" + (-pct) + "%";
            return "0%";
        }
        return percent(value);
    }

    private static float[] statValues(ArmorProfile profile, State state, ArmorStats stats, boolean intact) {
        return new float[]{
                stats.bullet(), stats.mutant(), stats.bio(), stats.thermal(),
                stats.radiation(), stats.psi(), stats.anomalyProtection(),
                ArmorProgression.netSpeedModifier(profile, state, intact),
                ArmorProgression.healingBonus(profile, state)
        };
    }

    private void cycle(int step) {
        var suits = state.armors();
        int index = 0;
        for (int i = 0; i < suits.size(); i++) {
            if (suits.get(i).slot() == suitSlot) index = i;
        }
        suitSlot = suits.get(Math.floorMod(index + step, suits.size())).slot();
        suitYaw = -12.0F;
        suitYawVelocity = 0.0F;
        draggingSuit = false;
        feedback = "";
    }

    private void request(String action, String argument) {
        if (waiting) return;
        waiting = true;
        feedback = "";
        ModNetworking.sendToServer(new HideoutActionPacket(state.session(), state.revision(), action, argument, List.of()));
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (c.click(x, y, button)) return true;
        if (button == 0 && c.over(SUIT_DRAG_AREA)) {
            draggingSuit = true;
            lastDragDesignX = c.mx;
            suitYawVelocity = 0.0F;
            return true;
        }
        return false;
    }

    @Override public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (draggingSuit && button == 0) {
            c.point(x, y);
            double deltaX = c.mx - lastDragDesignX;
            lastDragDesignX = c.mx;
            float deltaDeg = (float) deltaX * 0.85F;
            suitYaw += deltaDeg;
            suitYawVelocity = deltaDeg * 24.0F;
            return true;
        }
        return super.mouseDragged(x, y, button, dx, dy);
    }

    @Override public boolean mouseReleased(double x, double y, int button) {
        if (draggingSuit && button == 0) {
            draggingSuit = false;
            return true;
        }
        return super.mouseReleased(x, y, button);
    }

    @Override public void removed() {
        if (!transition) {
            HideoutClient.closed(state.session());
            ModNetworking.sendToServer(new HideoutActionPacket(state.session(), state.revision(), "close", "", List.of()));
        }
        super.removed();
    }
}
