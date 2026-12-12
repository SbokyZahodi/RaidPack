package com.raidpack.client;

import com.raidpack.ExampleMod;
import com.raidpack.combat.CombatImpact;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import java.util.ArrayList;
import java.util.List;

/** Soft peripheral impact wash; each hit keeps its world direction while the player turns. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class CombatOverlay {
    private static final List<Hit> HITS = new ArrayList<>();
    private static LocalPlayer owner;
    private static final int SEGMENTS = 96;
    private static final int RINGS = 8;

    private CombatOverlay() {}

    public static void addHit(float strength, CombatImpact.Kind kind, boolean armored, float x, float z) {
        if (HITS.size() >= 4) HITS.remove(0);
        HITS.add(new Hit(strength, kind, armored, x, z));
    }

    public static void reset() { HITS.clear(); }
    public static boolean active() { return !HITS.isEmpty(); }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != owner) {
            reset();
            owner = mc.player;
        }
        if (mc.level == null || mc.player == null
                || (!mc.player.isAlive() && !PlayerDeathClient.preserveScreenEffects(mc.player))) {
            reset();
            return;
        }
        if (mc.isPaused()) return;
        for (Hit hit : HITS) {
            hit.previous = hit.strength;
            hit.strength *= 0.82F;
        }
        HITS.removeIf(hit -> hit.previous < 0.012F);
    }

    @SubscribeEvent
    public static void render(RenderGuiEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.options.hideGui || HITS.isEmpty()) return;
        float w = mc.getWindow().getGuiScaledWidth();
        float h = mc.getWindow().getGuiScaledHeight();
        // Flush GUI batches before submitting our smoothly interpolated color mesh.
        event.getGuiGraphics().flush();
        Matrix4f pose = event.getGuiGraphics().pose().last().pose();
        VertexConsumer buffer = event.getGuiGraphics().bufferSource().getBuffer(RenderType.gui());
        for (Hit hit : HITS) {
            float amount = Mth.lerp(event.getPartialTick(), hit.previous, hit.strength);
            float direction = (float) Math.toRadians(CombatImpact.wrapDegrees(hit.worldYaw - mc.player.getYRot()));
            int rgb = hit.armored ? 0x79685B : hit.kind == CombatImpact.Kind.MUTANT ? 0x702A22 : 0x851C23;
            // Ellipse reaches beyond the corners; center stays completely clear.
            for (int ring = 0; ring < RINGS; ring++) {
                float inner = 0.64F + ring * 0.12F;
                float outer = inner + 0.12F;
                for (int segment = 0; segment < SEGMENTS; segment++) {
                    double a = segment * Math.PI * 2 / SEGMENTS;
                    double b = (segment + 1) * Math.PI * 2 / SEGMENTS;
                    vertex(buffer, pose, w, h, inner, a, rgb, amount, direction, hit.directional);
                    vertex(buffer, pose, w, h, outer, a, rgb, amount, direction, hit.directional);
                    vertex(buffer, pose, w, h, outer, b, rgb, amount, direction, hit.directional);
                    vertex(buffer, pose, w, h, inner, b, rgb, amount, direction, hit.directional);
                }
            }
        }
        event.getGuiGraphics().flush();
    }

    private static void vertex(VertexConsumer buffer, Matrix4f pose, float w, float h, float radius,
                               double angle, int rgb, float amount, float direction, boolean directional) {
        // Angle zero is the top of the screen, positive angles run clockwise.
        float side = directional ? (float) Math.pow(Math.max(0, Math.cos(angle - direction)), 6) : 0;
        float edge = Mth.clamp((radius - 0.64F) / 0.65F, 0, 1);
        int alpha = (int) (amount * edge * edge * (28 + 110 * side));
        buffer.vertex(pose, w * 0.5F + (float) Math.sin(angle) * w * 0.5F * radius,
                h * 0.5F - (float) Math.cos(angle) * h * 0.5F * radius, 0)
                .color(rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, alpha).endVertex();
    }

    private static final class Hit {
        float strength;
        float previous;
        final CombatImpact.Kind kind;
        final boolean armored;
        final boolean directional;
        final float worldYaw;

        Hit(float strength, CombatImpact.Kind kind, boolean armored, float x, float z) {
            this.strength = this.previous = CombatImpact.clamp(strength);
            this.kind = kind;
            this.armored = armored;
            this.directional = x != 0 || z != 0;
            this.worldYaw = CombatImpact.yawTo(x, z);
        }
    }
}
