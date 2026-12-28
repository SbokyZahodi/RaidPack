package com.raidpack.client.watch;

import com.raidpack.ExampleMod;
import com.raidpack.client.NpcRenderContext;
import com.raidpack.client.SmoothWorldIcon;
import com.raidpack.client.RaidHudClient;
import com.raidpack.client.ProjectYArmorClient;
import com.raidpack.client.UiAnim;
import com.raidpack.client.model.LegacyArmorModel;
import com.raidpack.content.LegacyArmorItem;
import com.raidpack.content.watch.WatchDisplay;
import com.raidpack.content.watch.WatchEffectLayout;
import com.raidpack.content.watch.WatchVitals;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.RenderArmEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Small graphite field watch: physical strap/case, luminous amber seven-segment face. */
public final class WristwatchRenderer {
    private static final RenderType MATERIAL = RenderType.entitySolid(new ResourceLocation("minecraft", "textures/block/white_concrete.png"));
    private static final RenderType DISPLAY = RenderType.entityTranslucentEmissive(
            new ResourceLocation(ExampleMod.MODID, "textures/gui/watch/white.png"));
    /** Vitals strips flanking the digits: health above, hunger below, and a blood pH biosensor row under hunger. */
    private static final float BAR_LEFT = -.106F;
    private static final float BAR_WIDTH = .232F;
    private static final float BAR_HEIGHT = .010F;
    private static final float BAR_INSET = .0015F;
    private static final float HEALTH_BOTTOM = .0435F;
    private static final float HUNGER_BOTTOM = -.0535F;
    private static final float ABSORPTION_BOTTOM = .0555F;
    private static final float ABSORPTION_HEIGHT = .0035F;
    private static final float ICON_SIZE = .020F;
    private static final float ICON_CENTER_X = -.1215F;
    private static final float PH_LEFT = WatchEffectLayout.LEFT;
    private static final float PH_ICON_SIZE = WatchEffectLayout.ICON_SIZE;
    private static final float PH_ICON_GAP = .004F;
    private static final float PH_ROW_CENTER_Y = WatchEffectLayout.TOP - PH_ICON_SIZE * 0.5F;
    private static final float PH_TEXT_SCALE = .00165F;
    private static final float PH_MAX_TEXT_WIDTH = WatchEffectLayout.CELL_WIDTH - PH_ICON_SIZE - PH_ICON_GAP - .005F;
    private static final ResourceLocation HEALTH_ICON = new ResourceLocation(ExampleMod.MODID, "textures/gui/vitals/health.png");
    private static final ResourceLocation HUNGER_ICON = new ResourceLocation(ExampleMod.MODID, "textures/gui/vitals/hunger.png");
    private static final ResourceLocation TOXICITY_ICON = new ResourceLocation(ExampleMod.MODID, "textures/gui/vitals/toxicity.png");
    private static final int BAR_TRACK = 0x22302E;
    private static final int FACE_BG = 0x101A19;
    private static final int STRAP_COLOR = 0x33362D;
    private static final int MOUNT_ADAPTER_COLOR = 0x3A3D39;
    private static final int DAMAGE_TRAIL_COLOR = 0xD9795E;
    private static final ArmorWristMount SKIN_REGULAR = new ArmorWristMount(0, 0, 0, 2F / 16F + .025F, .153F);
    private static final ArmorWristMount SKIN_SLIM = new ArmorWristMount(0, 0, 0, 1.5F / 16F + .025F, .153F);
    private static final UiAnim.FrameClock WATCH_CLOCK = new UiAnim.FrameClock();
    private static net.minecraft.client.multiplayer.ClientLevel lastWatchLevel;
    private static int lastWatchPlayerId = Integer.MIN_VALUE;
    private static boolean vitalsInitialized;
    private static float smoothHealth = 1.0F;
    private static float trailHealth = 1.0F;
    private static float damageHoldSec;
    private static float smoothHunger = 1.0F;
    private static float watchAnimSec;

    private WristwatchRenderer() { }

    /** Called after PlayerRenderer has calculated and rendered the actual skin/sleeve pose. */
    public static void renderSkinArm(PlayerRenderer renderer, PoseStack pose, MultiBufferSource buffers,
                                    int light, AbstractClientPlayer player) {
        if (player.isInvisible() || !player.isAlive() || player.isSpectator()) return;
        boolean slim = "slim".equals(player.getModelName());
        pose.pushPose();
        try {
            WatchMount.apply(pose, renderer.getModel().leftArm, slim);
            render(pose, buffers, light, slim, player == Minecraft.getInstance().player);
        } finally { pose.popPose(); }
    }

    /** Legacy armor renders its authored mesh directly in the event's arm space, without a ModelPart pose. */
    public static void renderArmorArm(RenderArmEvent event, LegacyArmorModel model) {
        if (event.getArm() != HumanoidArm.LEFT || event.getPlayer().isInvisible() || !event.getPlayer().isAlive()) return;
        ArmorWristMount mount = model.leftWristMount();
        if (mount == null) return;
        PoseStack pose = event.getPoseStack();
        pose.pushPose();
        try {
            pose.translate(mount.x(), mount.y(), mount.z());
            renderMounted(pose, event.getMultiBufferSource(), event.getPackedLight(), true, mount);
        } finally { pose.popPose(); }
    }

    public static void render(PoseStack pose, MultiBufferSource buffers, int light, boolean slim, boolean local) {
        renderMounted(pose, buffers, light, local, slim ? SKIN_SLIM : SKIN_REGULAR);
    }

    /** Renders the physical wristwatch directly in the articulated 22-bone left forearm space. */
    public static void renderOnArticulatedForearm(PoseStack pose, MultiBufferSource buffers, int light,
                                                  boolean slim, boolean local,
                                                  @javax.annotation.Nullable ArmorWristMount mount) {
        if (mount == null) {
            render(pose, buffers, light, slim, local);
        } else {
            renderMounted(pose, buffers, light, local, mount);
        }
    }

    private static void renderMounted(PoseStack pose, MultiBufferSource buffers, int light, boolean local,
                                      ArmorWristMount mount) {
        VertexConsumer out = buffers.getBuffer(MATERIAL);
        // Contoured tapered hollow strap hugs the real sleeve profile without boxy corner overhangs.
        renderStrap(pose, out, mount, light);
        float depth = mount.caseDepth();
        float caseBackZ = -depth + .008F * WatchMount.CASE_SCALE;
        float bridgeBackZ = -mount.strapFrontMin() + .006F;
        if (bridgeBackZ > caseBackZ + .001F) {
            float bridgeFrontZ = caseBackZ - .004F;
            float bridgeH = (ArmorWristMount.STRAP_TOP - ArmorWristMount.STRAP_BOTTOM) - .008F;
            box(pose, out, -.088F, ArmorWristMount.STRAP_BOTTOM + .004F, bridgeFrontZ,
                    .176F, bridgeH, bridgeBackZ - bridgeFrontZ, MOUNT_ADAPTER_COLOR, light);
        }
        pose.pushPose();
        try {
            // Shrink the case/display around the strap surface, retaining the wrist circumference.
            pose.translate(0, 0, -depth * (1 - WatchMount.CASE_SCALE));
            pose.scale(WatchMount.CASE_SCALE, WatchMount.CASE_SCALE, WatchMount.CASE_SCALE);
            float faceBottom = WatchEffectLayout.DISPLAY_BOTTOM;
            float caseBottom = faceBottom - .017F;
            box(pose, out, -.152F, caseBottom, -depth - .035F, .304F, .078F - caseBottom, .043F, 0x484B49, light);
            box(pose, out, -.135F, faceBottom, -depth - .044F, .27F, .061F - faceBottom, .012F, 0x101A19, light);
            box(pose, out, -.165F, -.026F, -depth - .012F, .02F, .036F, .025F, 0xB49B65, light);
            // Four small fasteners make the bezel legible even when the display cannot be read at distance.
            for (float x : new float[]{-.141F, .132F}) for (float y : new float[]{caseBottom + .011F, .058F})
                box(pose, out, x, y, -depth - .038F, .009F, .009F, .004F, 0xABAEA4, light);

            var raid = RaidHudClient.snapshot();
            int[] digits = WatchDisplay.segments(local && raid.active(), raid.remainingSeconds());
            int color = local && raid.active() && raid.remainingSeconds() <= 60 ? 0xF18B51 : 0xEDC478;
            // This is emissive world geometry on the watch, not an overlay or a separate HUD timer.
            // Full-bright solid boxes still receive material shading, including their tiny side walls.
            // The readout uses flat emissive faces and a uniform mask instead of concrete grain.
            out = buffers.getBuffer(DISPLAY);
            int displayLight = 0xF000F0;
            for (int i = 0; i < 4; i++) digit(pose, out, .116F - i * .059F - (i >= 2 ? .014F : 0),
                    -depth - .048F, digits[i], color, displayLight);
            if (local && raid.active()) {
                // Calm 1 Hz OLED dimming pulse on the raid clock colon.
                double phase = (System.currentTimeMillis() % 1000L) / 1000.0D;
                float colonBrightness = 0.42F + 0.58F * (0.5F + 0.5F * (float) Math.cos(phase * Math.PI * 2.0D));
                int colonColor = blendRgb(FACE_BG, color, colonBrightness);
                face(pose, out, -.003F, -.018F, -depth - .048F, .006F, .006F, colonColor, displayLight);
                face(pose, out, -.003F, .012F, -depth - .048F, .006F, .006F, colonColor, displayLight);
            }
            // Health, hunger and toxicity are part of the watch face now; no HUD bars or toxicity ring.
            if (local) {
                drawVitals(pose, out, buffers, depth, displayLight, raid.toxicity());
                WatchStatusEffects.draw(pose, buffers, DISPLAY, -depth - .051F);
            }
        } finally { pose.popPose(); }
    }

    private static void renderStrap(PoseStack pose, VertexConsumer out, ArmorWristMount mount, int light) {
        float y0 = ArmorWristMount.STRAP_BOTTOM;
        float y1 = ArmorWristMount.STRAP_TOP;
        for (int k = 0; k < ArmorWristMount.SIDES; k++) {
            int prev = (k + ArmorWristMount.SIDES - 1) % ArmorWristMount.SIDES;
            float nx = ArmorWristMount.dirX(k);
            float nz = ArmorWristMount.dirZ(k);
            float bOutX0 = mount.botOutX(prev), bOutZ0 = mount.botOutZ(prev);
            float bOutX1 = mount.botOutX(k), bOutZ1 = mount.botOutZ(k);
            float tOutX0 = mount.topOutX(prev), tOutZ0 = mount.topOutZ(prev);
            float tOutX1 = mount.topOutX(k), tOutZ1 = mount.topOutZ(k);
            float bInX0 = mount.botInX(prev), bInZ0 = mount.botInZ(prev);
            float bInX1 = mount.botInX(k), bInZ1 = mount.botInZ(k);
            float tInX0 = mount.topInX(prev), tInZ0 = mount.topInZ(prev);
            float tInX1 = mount.topInX(k), tInZ1 = mount.topInZ(k);

            quad(pose, out, bOutX0, y0, bOutZ0, tOutX0, y1, tOutZ0, tOutX1, y1, tOutZ1, bOutX1, y0, bOutZ1,
                    nx, 0, nz, STRAP_COLOR, light);
            quad(pose, out, bInX1, y0, bInZ1, tInX1, y1, tInZ1, tInX0, y1, tInZ0, bInX0, y0, bInZ0,
                    -nx, 0, -nz, STRAP_COLOR, light);
            quad(pose, out, tInX0, y1, tInZ0, tInX1, y1, tInZ1, tOutX1, y1, tOutZ1, tOutX0, y1, tOutZ0,
                    0, 1, 0, STRAP_COLOR, light);
            quad(pose, out, bOutX0, y0, bOutZ0, bOutX1, y0, bOutZ1, bInX1, y0, bInZ1, bInX0, y0, bInZ0,
                    0, -1, 0, STRAP_COLOR, light);
        }
    }

    /**
     * Two luminous strips flanking the digits (health above, hunger below) plus a
     * left-aligned blood pH readout for drug toxicity under the hunger strip. Only the
     * owner's watch carries them: another player's wrist must never show someone
     * else's state, so neither the bars nor the biosensor are drawn for remote watches.
     */
    private static void drawVitals(PoseStack pose, VertexConsumer out, MultiBufferSource buffers,
                                   float depth, int light, int toxicity) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null) return;
        WatchVitals vitals = WatchVitals.of(minecraft.player.getHealth(), minecraft.player.getMaxHealth(),
                minecraft.player.getAbsorptionAmount(), minecraft.player.getFoodData().getFoodLevel(), toxicity);
        stepLocalVitals(minecraft, vitals);
        float z = -depth - .048F;
        float lowHpPulse = vitals.health() <= 0.25F
                ? (0.74F + 0.26F * (0.5F + 0.5F * (float) Math.sin(watchAnimSec * 10.0F)))
                : 1.0F;
        int healthColor = lowHpPulse < 0.999F ? blendRgb(BAR_TRACK, vitals.healthColor(), lowHpPulse) : vitals.healthColor();
        stripWithTrail(pose, out, z, HEALTH_BOTTOM, smoothHealth, trailHealth, healthColor, light);
        if (vitals.absorption() > 0) {
            face(pose, out, BAR_LEFT, ABSORPTION_BOTTOM, z, BAR_WIDTH * vitals.absorption(),
                    ABSORPTION_HEIGHT, WatchVitals.ABSORPTION_COLOR, light);
        }
        strip(pose, out, z, HUNGER_BOTTOM, smoothHunger, vitals.hungerColor(), light);
        SmoothWorldIcon.draw(pose, buffers, HEALTH_ICON, ICON_CENTER_X, HEALTH_BOTTOM + BAR_HEIGHT / 2F,
                z - .002F, ICON_SIZE, ICON_SIZE, healthColor);
        SmoothWorldIcon.draw(pose, buffers, HUNGER_ICON, ICON_CENTER_X, HUNGER_BOTTOM + BAR_HEIGHT / 2F,
                z - .002F, ICON_SIZE, ICON_SIZE, vitals.hungerColor());
        drawBloodPh(pose, buffers, minecraft.font, z, vitals, toxicity);
    }

    private static void stepLocalVitals(Minecraft mc, WatchVitals vitals) {
        if (mc.level != lastWatchLevel || mc.player.getId() != lastWatchPlayerId || !vitalsInitialized) {
            lastWatchLevel = mc.level;
            lastWatchPlayerId = mc.player.getId();
            vitalsInitialized = true;
            WATCH_CLOCK.reset();
            smoothHealth = vitals.health();
            trailHealth = vitals.health();
            damageHoldSec = 0.0F;
            smoothHunger = vitals.hunger();
            return;
        }
        float rawDt = WATCH_CLOCK.step();
        if (mc.isPaused() || rawDt <= 0.0F) {
            return;
        }
        watchAnimSec = (watchAnimSec + rawDt) % 600.0F;
        if (vitals.health() < smoothHealth - 0.005F) {
            trailHealth = Math.max(trailHealth, smoothHealth);
            damageHoldSec = 0.35F;
        }
        smoothHealth = UiAnim.approach(smoothHealth, vitals.health(), rawDt, 14.0F, 0.001F);
        if (trailHealth > smoothHealth) {
            if (damageHoldSec > 0.0F) {
                damageHoldSec = Math.max(0.0F, damageHoldSec - rawDt);
            } else {
                trailHealth = UiAnim.approach(trailHealth, smoothHealth, rawDt, 4.5F, 0.001F);
            }
        } else {
            trailHealth = smoothHealth;
        }
        smoothHunger = UiAnim.approach(smoothHunger, vitals.hunger(), rawDt, 10.0F, 0.001F);
    }

    /** Left-aligned flask glyph + "pH 7.40" readout in the first lower cell below the hunger strip. */
    private static void drawBloodPh(PoseStack pose, MultiBufferSource buffers, Font font,
                                    float z, WatchVitals vitals, int toxicity) {
        String label = "pH ";
        String value = vitals.bloodPhText();
        int labelPx = font.width(label);
        int valuePx = font.width(value);
        float scale = Math.min(PH_TEXT_SCALE, PH_MAX_TEXT_WIDTH / Math.max(1, labelPx + valuePx));
        float textTop = PH_ROW_CENTER_Y + 3.5F * scale;
        float toxPulse = toxicity >= 650
                ? (0.74F + 0.26F * (0.5F + 0.5F * (float) Math.sin(watchAnimSec * 8.5F)))
                : 1.0F;
        int toxIconColor = toxPulse < 0.999F ? blendRgb(FACE_BG, vitals.toxicityColor(), toxPulse) : vitals.toxicityColor();
        int phValueRgb = toxPulse < 0.999F ? blendRgb(FACE_BG, vitals.phValueColor(), toxPulse) : vitals.phValueColor();
        SmoothWorldIcon.draw(pose, buffers, TOXICITY_ICON,
                PH_LEFT - PH_ICON_SIZE * 0.5F, PH_ROW_CENTER_Y, z - .002F,
                PH_ICON_SIZE, PH_ICON_SIZE, toxIconColor);
        float labelX = PH_LEFT - PH_ICON_SIZE - PH_ICON_GAP;
        drawWatchText(pose, buffers, font, label, labelX, textTop, z - .0022F,
                scale, 0xFF000000 | vitals.phLabelColor());
        drawWatchText(pose, buffers, font, value, labelX - labelPx * scale, textTop,
                z - .0022F, scale, 0xFF000000 | phValueRgb);
    }

    private static void drawWatchText(PoseStack pose, MultiBufferSource buffers, Font font, String text,
                                      float x, float y, float z, float scale, int argb) {
        pose.pushPose();
        try {
            pose.translate(x, y, z);
            // Match the watch face: screen right is -X, screen down is -Y.
            pose.scale(-scale, -scale, scale);
            font.drawInBatch(text, 0, 0, argb, false, pose.last().pose(), buffers,
                    Font.DisplayMode.NORMAL, 0, 0xF000F0);
        } finally { pose.popPose(); }
    }

    /** Dark calibrated track with an emissive fill, the same language as the seven-segment digits. */
    private static void strip(PoseStack pose, VertexConsumer out, float z, float bottomY, float fill,
                              int color, int light) {
        stripWithTrail(pose, out, z, bottomY, fill, fill, color, light);
    }

    /** Same single-plane strip with an optional delayed damage ghost segment between {@code fill} and {@code trail}. */
    private static void stripWithTrail(PoseStack pose, VertexConsumer out, float z, float bottomY,
                                       float fill, float trail, int color, int light) {
        // Tile the track around the fill on one plane. No stacked surfaces can compete in depth.
        float innerWidth = BAR_WIDTH - BAR_INSET * 2;
        float innerHeight = BAR_HEIGHT - BAR_INSET * 2;
        float f = UiAnim.clamp01(fill);
        float tr = Math.max(f, UiAnim.clamp01(trail));
        float filledWidth = innerWidth * f;
        float trailWidth = innerWidth * (tr - f);
        face(pose, out, BAR_LEFT, bottomY, z, BAR_WIDTH, BAR_INSET, BAR_TRACK, light);
        face(pose, out, BAR_LEFT, bottomY + BAR_HEIGHT - BAR_INSET, z,
                BAR_WIDTH, BAR_INSET, BAR_TRACK, light);
        face(pose, out, BAR_LEFT, bottomY + BAR_INSET, z, BAR_INSET, innerHeight, BAR_TRACK, light);
        face(pose, out, BAR_LEFT + BAR_WIDTH - BAR_INSET, bottomY + BAR_INSET, z,
                BAR_INSET, innerHeight, BAR_TRACK, light);
        face(pose, out, BAR_LEFT + BAR_INSET, bottomY + BAR_INSET, z,
                filledWidth, innerHeight, color, light);
        if (trailWidth > 0.0005F) {
            face(pose, out, BAR_LEFT + BAR_INSET + filledWidth, bottomY + BAR_INSET, z,
                    trailWidth, innerHeight, blendRgb(BAR_TRACK, DAMAGE_TRAIL_COLOR, 0.72F), light);
        }
        face(pose, out, BAR_LEFT + BAR_INSET + filledWidth + trailWidth, bottomY + BAR_INSET, z,
                innerWidth - filledWidth - trailWidth, innerHeight, BAR_TRACK, light);
    }

    private static int blendRgb(int from, int to, float t) {
        float k = UiAnim.clamp01(t);
        int r0 = (from >> 16) & 0xFF, g0 = (from >> 8) & 0xFF, b0 = from & 0xFF;
        int r1 = (to >> 16) & 0xFF, g1 = (to >> 8) & 0xFF, b1 = to & 0xFF;
        int r = Math.round(r0 + (r1 - r0) * k);
        int g = Math.round(g0 + (g1 - g0) * k);
        int b = Math.round(b0 + (b1 - b0) * k);
        return (r << 16) | (g << 8) | b;
    }

    private static void digit(PoseStack pose, VertexConsumer out, float x, float z, int mask, int color, int light) {
        // Face coordinates: right is -X, top is +Y when the back of the left wrist faces the camera.
        float[][] segments = {{-.039F, .032F, .033F, .007F}, {-.044F, .003F, .007F, .032F},
                {-.044F, -.032F, .007F, .032F}, {-.039F, -.039F, .033F, .007F},
                {-.009F, -.032F, .007F, .032F}, {-.009F, .003F, .007F, .032F},
                {-.039F, -.0035F, .033F, .007F}};
        for (int segment = 0; segment < segments.length; segment++) {
            if ((mask & (1 << segment)) == 0) continue;
            float[] part = segments[segment];
            face(pose, out, x + part[0], part[1], z, part[2], part[3], color, light);
        }
    }

    private static void face(PoseStack pose, VertexConsumer out, float x, float y, float z,
                             float w, float h, int color, int light) {
        if (w <= 0 || h <= 0) return;
        quad(pose, out, x, y, z, x, y+h, z, x+w, y+h, z, x+w, y, z, 0, 0, -1, color, light);
    }

    private static void box(PoseStack pose, VertexConsumer out, float x, float y, float z,
                            float w, float h, float d, int color, int light) {
        quad(pose, out, x, y, z, x, y+h, z, x+w, y+h, z, x+w, y, z, 0, 0, -1, color, light);
        quad(pose, out, x+w, y, z+d, x+w, y+h, z+d, x, y+h, z+d, x, y, z+d, 0, 0, 1, color, light);
        quad(pose, out, x, y, z+d, x, y+h, z+d, x, y+h, z, x, y, z, -1, 0, 0, color, light);
        quad(pose, out, x+w, y, z, x+w, y+h, z, x+w, y+h, z+d, x+w, y, z+d, 1, 0, 0, color, light);
        quad(pose, out, x, y, z+d, x, y, z, x+w, y, z, x+w, y, z+d, 0, -1, 0, color, light);
        quad(pose, out, x, y+h, z, x, y+h, z+d, x+w, y+h, z+d, x+w, y+h, z, 0, 1, 0, color, light);
    }

    private static void quad(PoseStack pose, VertexConsumer out, float x1, float y1, float z1,
                             float x2, float y2, float z2, float x3, float y3, float z3,
                             float x4, float y4, float z4, float nx, float ny, float nz, int color, int light) {
        vertex(pose, out, x1, y1, z1, 0, 0, nx, ny, nz, color, light);
        vertex(pose, out, x2, y2, z2, 0, 1, nx, ny, nz, color, light);
        vertex(pose, out, x3, y3, z3, 1, 1, nx, ny, nz, color, light);
        vertex(pose, out, x4, y4, z4, 1, 0, nx, ny, nz, color, light);
    }

    private static void vertex(PoseStack pose, VertexConsumer out, float x, float y, float z, float u, float v,
                               float nx, float ny, float nz, int color, int light) {
        out.vertex(pose.last().pose(), x, y, z).color(color >> 16 & 255, color >> 8 & 255, color & 255, 255)
                .uv(u, v).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light)
                .normal(pose.last().normal(), nx, ny, nz).endVertex();
    }

    private static final class Layer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
        private final boolean slim;
        Layer(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent, boolean slim) {
            super(parent);
            this.slim = slim;
        }
        @Override
        public void render(PoseStack pose, MultiBufferSource buffers, int light, AbstractClientPlayer player,
                           float swing, float speed, float partial, float age, float yaw, float pitch) {
            // TaCZ's combat NPC is a synthetic player, without a player watch.
            // Do not build hundreds of tiny watch faces in main/shadow passes.
            if (NpcRenderContext.active()) return;
            // The watch face is invisible at shadow-map resolution; skipping it
            // here removes a full re-emission of the watch mesh every frame.
            if (com.raidpack.compat.oculus.ShadowPassState.active()) return;
            if (player.isInvisible() || !player.isAlive() || player.isSpectator()) return;
            // FPM hides these arms while the dedicated hand scene owns them.
            if (!getParentModel().leftArm.visible) return;
            var armor = ProjectYArmorClient.armorFor(player);
            if (armor.isEmpty()) armor = player.getItemBySlot(EquipmentSlot.CHEST);
            ArmorWristMount mount = armor.getItem() instanceof LegacyArmorItem item
                    ? LegacyArmorModel.leftWristMount(item.definition().id(), item.definition().modelResourcePath()) : null;
            pose.pushPose();
            try {
                boolean local = player == Minecraft.getInstance().player;
                if (mount == null) {
                    WatchMount.apply(pose, getParentModel().leftArm, slim);
                    WristwatchRenderer.render(pose, buffers, light, slim, local);
                } else {
                    WatchMount.applyArmor(pose, getParentModel().leftArm, mount);
                    renderMounted(pose, buffers, light, local, mount);
                }
            } finally { pose.popPose(); }
        }
    }

    @Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class Setup {
        @SubscribeEvent
        public static void layers(EntityRenderersEvent.AddLayers event) {
            for (String skin : event.getSkins()) {
                PlayerRenderer renderer = event.getSkin(skin);
                if (renderer != null) renderer.addLayer(new Layer(renderer, "slim".equals(skin)));
            }
        }
    }
}
