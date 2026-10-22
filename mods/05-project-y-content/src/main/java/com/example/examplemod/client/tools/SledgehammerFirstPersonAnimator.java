package com.example.examplemod.client.tools;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.content.ConstructionTools;
import com.example.examplemod.content.SledgehammerMotion;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** One wrist anchors the compact hammer; the other hand retains its normal item pose. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class SledgehammerFirstPersonAnimator {
    private static LocalPlayer owner;
    private static int lastHeld = Integer.MIN_VALUE;
    private SledgehammerFirstPersonAnimator() { }

    public static boolean ownsHands(LocalPlayer player) {
        return player.isAlive() && !player.isSpectator()
                && (player.getInventory().getSelected().is(ConstructionTools.SLEDGEHAMMER.get())
                || owner == player && lastHeld != Integer.MIN_VALUE && player.tickCount >= lastHeld
                && player.tickCount - lastHeld <= 6);
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        LocalPlayer player = Minecraft.getInstance().player;
        if (owner != player || player == null || !player.isAlive()) {
            owner = player;
            lastHeld = Integer.MIN_VALUE;
        }
        if (player != null && player.getInventory().getSelected().is(ConstructionTools.SLEDGEHAMMER.get())) lastHeld = player.tickCount;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void render(RenderHandEvent event) {
        if (event.isCanceled() || event.getHand() != InteractionHand.MAIN_HAND
                || !event.getItemStack().is(ConstructionTools.SLEDGEHAMMER.get())) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || !player.isAlive() || player.isSpectator() || mc.getCameraEntity() != player
                || !mc.options.getCameraType().isFirstPerson()) return;
        event.setCanceled(true);
        boolean right = player.getMainArm() == HumanoidArm.RIGHT;
        float delta = event.getPartialTick();
        var frame = SledgehammerClientMotion.frame(player, delta);
        var motion = SledgehammerMotion.sample(player.tickCount + delta, player.walkAnimation.position(delta),
                frame.gait(), frame.progress(), event.getEquipProgress(), frame.lowered(), frame.yawLag(), frame.pitchLag(), right);
        var pose = event.getPoseStack();
        Vector3f holding = SledgehammerGripRig.holding(right);
        var scene = SledgehammerGripRig.scene(motion, right);
        pose.pushPose();
        try {
            pose.mulPoseMatrix(scene);
            // Matrix-only multiplication does not update PoseStack's normal matrix.
            pose.last().normal().rotate(new Quaternionf().rotationY((float) Math.toRadians(motion.yaw()))
                    .rotateX((float) Math.toRadians(motion.pitch())).rotateZ((float) Math.toRadians(motion.roll())));
            var model = mc.getItemRenderer().getModel(event.getItemStack(), player.level(), player, player.getId());
            mc.getItemRenderer().render(event.getItemStack(), ItemDisplayContext.NONE, false, pose,
                    event.getMultiBufferSource(), event.getPackedLight(), OverlayTexture.NO_OVERLAY, model);
        } finally { pose.popPose(); }
        scene.transformPosition(holding);
        if (player.isInvisible() || !(mc.getEntityRenderDispatcher().getRenderer(player) instanceof PlayerRenderer renderer)) return;
        arm(event, player, renderer, holding, right, motion);
    }

    private static void arm(RenderHandEvent event, LocalPlayer player, PlayerRenderer renderer,
                            Vector3f wrist, boolean right, SledgehammerMotion.Pose motion) {
        var pose = event.getPoseStack();
        pose.pushPose();
        try {
            pose.translate(wrist.x, wrist.y, wrist.z);
            // Same wrist anchoring as the detector: the sleeve extends below the screen,
            // while modest wrist rotation follows the strike without sweeping a second arm across it.
            pose.mulPose(Axis.ZP.rotationDegrees((right ? 18 : -18) + motion.roll() * .45F));
            pose.mulPose(Axis.XP.rotationDegrees(-12 + motion.pitch() * .45F));
            pose.scale(.85F, 1.15F, .85F);
            float pivot = ("slim".equals(player.getModelName()) ? 5.5F : 6F) / 16F;
            pose.translate(right ? pivot : -pivot, -10F / 16F, 0);
            if (right) renderer.renderRightHand(pose, event.getMultiBufferSource(), event.getPackedLight(), player);
            else renderer.renderLeftHand(pose, event.getMultiBufferSource(), event.getPackedLight(), player);
        } finally { pose.popPose(); }
    }

    @Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class Setup {
        @SubscribeEvent
        public static void setup(FMLClientSetupEvent event) {
            event.enqueueWork(() -> {
                if (!ModList.get().isLoaded("playeranimator")) return;
                try {
                    Class.forName("com.example.examplemod.compat.playeranimator.SledgehammerPlayerAnimator")
                            .getMethod("register").invoke(null);
                } catch (ReflectiveOperationException error) {
                    com.mojang.logging.LogUtils.getLogger().warn("Project Y: cannot register sledgehammer body animation", error);
                }
            });
        }
    }
}
