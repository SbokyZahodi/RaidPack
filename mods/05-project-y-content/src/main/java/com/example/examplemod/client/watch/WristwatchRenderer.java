package com.example.examplemod.client.watch;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.client.NpcRenderContext;
import com.example.examplemod.client.SmoothWorldIcon;
import com.example.examplemod.client.RaidHudClient;
import com.example.examplemod.client.ProjectYArmorClient;
import com.example.examplemod.client.model.LegacyArmorModel;
import com.example.examplemod.content.LegacyArmorItem;
import com.example.examplemod.content.watch.WatchDisplay;
import com.example.examplemod.content.watch.WatchEffectLayout;
import com.example.examplemod.content.watch.WatchVitals;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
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
    /** Vitals strips flanking the digits: one above and one below the numbers, each with its glyph. */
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
    private static final ResourceLocation HEALTH_ICON = new ResourceLocation(ExampleMod.MODID, "textures/gui/vitals/health.png");
    private static final ResourceLocation HUNGER_ICON = new ResourceLocation(ExampleMod.MODID, "textures/gui/vitals/hunger.png");
    private static final int BAR_TRACK = 0x22302E;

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
            renderSized(pose, event.getMultiBufferSource(), event.getPackedLight(), true,
                    mount.halfWidth(), mount.halfDepth());
        } finally { pose.popPose(); }
    }

    public static void render(PoseStack pose, MultiBufferSource buffers, int light, boolean slim, boolean local) {
        renderSized(pose, buffers, light, local, (slim ? 1.5F : 2F) / 16F + .025F, .153F);
    }

    private static void renderSized(PoseStack pose, MultiBufferSource buffers, int light, boolean local,
                                    float width, float depth) {
        VertexConsumer out = buffers.getBuffer(MATERIAL);
        // Hollow strap leaves the skin/armor intact instead of cutting a solid block through the arm.
        box(pose, out, -width, -.032F, -depth, width * 2, .064F, .016F, 0x33362D, light);
        box(pose, out, -width, -.032F, depth - .016F, width * 2, .064F, .016F, 0x33362D, light);
        box(pose, out, -width, -.032F, -depth, .016F, .064F, depth * 2, 0x33362D, light);
        box(pose, out, width - .016F, -.032F, -depth, .016F, .064F, depth * 2, 0x33362D, light);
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
                face(pose, out, -.003F, -.018F, -depth - .048F, .006F, .006F, color, displayLight);
                face(pose, out, -.003F, .012F, -depth - .048F, .006F, .006F, color, displayLight);
            }
            // Health and hunger are part of the watch face now; the corner vitals panel is gone.
            if (local) {
                drawVitals(pose, out, buffers, depth, displayLight);
                WatchStatusEffects.draw(pose, buffers, DISPLAY, -depth - .051F);
            }
        } finally { pose.popPose(); }
    }

    /**
     * Two luminous strips flanking the digits, health above and hunger below, each
     * introduced by a small glyph. Only the owner's watch carries them: another
     * player's wrist must never show someone else's health, so neither the bars nor
     * their state are read for remote watches.
     */
    private static void drawVitals(PoseStack pose, VertexConsumer out, MultiBufferSource buffers, float depth, int light) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null) return;
        WatchVitals vitals = WatchVitals.of(minecraft.player.getHealth(), minecraft.player.getMaxHealth(),
                minecraft.player.getAbsorptionAmount(), minecraft.player.getFoodData().getFoodLevel());
        float z = -depth - .048F;
        strip(pose, out, z, HEALTH_BOTTOM, vitals.health(), vitals.healthColor(), light);
        if (vitals.absorption() > 0) {
            face(pose, out, BAR_LEFT, ABSORPTION_BOTTOM, z, BAR_WIDTH * vitals.absorption(),
                    ABSORPTION_HEIGHT, WatchVitals.ABSORPTION_COLOR, light);
        }
        strip(pose, out, z, HUNGER_BOTTOM, vitals.hunger(), vitals.hungerColor(), light);
        SmoothWorldIcon.draw(pose, buffers, HEALTH_ICON, ICON_CENTER_X, HEALTH_BOTTOM + BAR_HEIGHT / 2F,
                z - .002F, ICON_SIZE, ICON_SIZE, vitals.healthColor());
        SmoothWorldIcon.draw(pose, buffers, HUNGER_ICON, ICON_CENTER_X, HUNGER_BOTTOM + BAR_HEIGHT / 2F,
                z - .002F, ICON_SIZE, ICON_SIZE, vitals.hungerColor());
    }

    /** Dark calibrated track with an emissive fill, the same language as the seven-segment digits. */
    private static void strip(PoseStack pose, VertexConsumer out, float z, float bottomY, float fill,
                              int color, int light) {
        // Tile the track around the fill on one plane. No stacked surfaces can compete in depth.
        float innerWidth = BAR_WIDTH - BAR_INSET * 2;
        float innerHeight = BAR_HEIGHT - BAR_INSET * 2;
        float filledWidth = innerWidth * fill;
        face(pose, out, BAR_LEFT, bottomY, z, BAR_WIDTH, BAR_INSET, BAR_TRACK, light);
        face(pose, out, BAR_LEFT, bottomY + BAR_HEIGHT - BAR_INSET, z,
                BAR_WIDTH, BAR_INSET, BAR_TRACK, light);
        face(pose, out, BAR_LEFT, bottomY + BAR_INSET, z, BAR_INSET, innerHeight, BAR_TRACK, light);
        face(pose, out, BAR_LEFT + BAR_WIDTH - BAR_INSET, bottomY + BAR_INSET, z,
                BAR_INSET, innerHeight, BAR_TRACK, light);
        face(pose, out, BAR_LEFT + BAR_INSET, bottomY + BAR_INSET, z,
                filledWidth, innerHeight, color, light);
        face(pose, out, BAR_LEFT + BAR_INSET + filledWidth, bottomY + BAR_INSET, z,
                innerWidth - filledWidth, innerHeight, BAR_TRACK, light);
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
            if (com.example.examplemod.compat.oculus.ShadowPassState.active()) return;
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
                    renderSized(pose, buffers, light, local, mount.halfWidth(), mount.halfDepth());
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
