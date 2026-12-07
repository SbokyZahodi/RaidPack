package com.example.examplemod.compat.tacz;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.client.FieldCrosshair;
import com.example.examplemod.client.watch.WatchClient;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.model.BedrockGunModel;
import com.tacz.guns.client.model.bedrock.BedrockPart;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.lwjgl.opengl.GL11;

/** TaCZ keeps visibility/ADS/hit markers; its hip-fire reticle follows the rendered barrel. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class TaczFieldHudCompat {
    private static ItemStack renderedGun = ItemStack.EMPTY;
    private static FieldCrosshair.Offset offset;

    private TaczFieldHudCompat() {
    }

    public static boolean ownsCrosshair(Player player) {
        return IGun.getIGunOrNull(player.getMainHandItem()) != null;
    }

    /** The hand pass keeps animating a lowered gun during wristwatch inspection. */
    private static boolean watchLowersGun(Minecraft minecraft) {
        var player = minecraft.player;
        return player != null && minecraft.getCameraEntity() == player
                && minecraft.options.getCameraType().isFirstPerson() && WatchClient.ownsHands(player);
    }

    /** Called before TaCZ chooses its normal or accelerated laser renderer. */
    public static boolean hideLaser(ItemDisplayContext context) {
        return context.firstPerson() && watchLowersGun(Minecraft.getInstance());
    }

    @SubscribeEvent
    public static void onRenderTick(TickEvent.RenderTickEvent event) {
        if (event.phase == TickEvent.Phase.START) {
            // A pose is valid for this frame only: never retain a holstered gun,
            // a different world, or a hand pass skipped by another renderer.
            renderedGun = ItemStack.EMPTY;
            offset = null;
        }
    }

    /** Called by the coremod before TaCZ cleans the fully animated first-person model. */
    public static void capture(PoseStack pose, BedrockGunModel model) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || !minecraft.options.getCameraType().isFirstPerson()
                || !ownsCrosshair(minecraft.player) || watchLowersGun(minecraft)) {
            return;
        }
        ItemStack gun = model.getCurrentGunItem();
        if (gun == null || !ItemStack.isSameItemSameTags(gun, minecraft.player.getMainHandItem())) {
            return;
        }
        var path = model.getMuzzleFlashPosPath();
        if (path == null || path.isEmpty()) {
            return;
        }
        pose.pushPose();
        try {
            for (BedrockPart part : path) {
                part.translateAndRotateAndScale(pose);
            }
            Matrix4f muzzle = pose.last().pose();
            // TaCZ's model-space barrel/laser points along -Z. Project that
            // direction at infinity (w = 0) with the actual hand-pass FOV:
            // no arbitrary target distance or parallax from the hand position.
            Vector3f direction = muzzle.transformDirection(new Vector3f(0, 0, -1));
            Vector4f clip = RenderSystem.getProjectionMatrix().transform(new Vector4f(direction, 0));
            offset = FieldCrosshair.offset(clip.x, clip.y, clip.w,
                    minecraft.getWindow().getWidth(), minecraft.getWindow().getHeight());
            renderedGun = gun;
        } finally {
            pose.popPose();
        }
    }

    /** Replaces only TaCZ's crosshair drawing, after its native visibility gates. */
    public static void renderCrosshair(GuiGraphics graphics, Window window) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.screen != null || minecraft.options.hideGui
                || minecraft.options.renderDebug || minecraft.player.isSpectator()
                || !minecraft.player.isAlive() || minecraft.player.isScoping()
                || !minecraft.options.getCameraType().isFirstPerson() || !ownsCrosshair(minecraft.player)
                || watchLowersGun(minecraft)
                || renderedGun.isEmpty() || offset == null
                || !ItemStack.isSameItemSameTags(renderedGun, minecraft.player.getMainHandItem())) {
            return;
        }
        FieldCrosshair.Geometry geometry = FieldCrosshair.geometry(window.getWidth());
        int top = -geometry.thickness() / 2;
        int bottom = top + geometry.thickness();
        int inner = geometry.gap() / 2;
        int outer = inner + geometry.dash();
        // Cull only when the entire reticle has left the viewport. Its position
        // is never clamped to the centre or pinned to an edge of the screen.
        if (Math.abs(offset.x()) > window.getWidth() * 0.5F + outer
                || Math.abs(offset.y()) > window.getHeight() * 0.5F + outer) {
            return;
        }
        float guiScale = (float) window.getGuiScale();
        graphics.flush();
        graphics.pose().pushPose();
        try {
            graphics.pose().translate((window.getWidth() * 0.5F + offset.x()) / guiScale,
                    (window.getHeight() * 0.5F + offset.y()) / guiScale, 0);
            graphics.pose().scale(1.0F / guiScale, 1.0F / guiScale, 1);
            RenderSystem.enableBlend();
            RenderSystem.setShaderColor(1, 1, 1, 1);
            RenderSystem.blendFuncSeparate(GL11.GL_ONE_MINUS_DST_COLOR,
                    GL11.GL_ONE_MINUS_SRC_COLOR, GL11.GL_ONE, GL11.GL_ZERO);
            graphics.fill(-outer, top, -inner, bottom, 0xFFFFFFFF);
            graphics.fill(inner, top, outer, bottom, 0xFFFFFFFF);
            graphics.fill(top, -outer, bottom, -inner, 0xFFFFFFFF);
            graphics.fill(top, inner, bottom, outer, 0xFFFFFFFF);
            graphics.flush();
        } finally {
            RenderSystem.defaultBlendFunc();
            RenderSystem.setShaderColor(1, 1, 1, 1);
            graphics.pose().popPose();
        }
    }
}
