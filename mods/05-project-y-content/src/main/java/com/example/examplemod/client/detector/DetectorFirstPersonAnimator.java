package com.example.examplemod.client.detector;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.content.ArtefactDetectorContent;
import com.example.examplemod.detector.DetectorContactClient;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.logging.LogUtils;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Wrist-anchored field-device scene, bypassing vanilla held-item placement. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class DetectorFirstPersonAnimator {
    private static LocalPlayer owner;
    private static ClientLevel world;
    private static ItemStack drawn = ItemStack.EMPTY;
    private static int selected = -1, drawTick;
    private static int lastHeldTick = Integer.MIN_VALUE;
    private static boolean wasHeld;
    private static float lowered, previousLowered, contact, previousContact;
    private static float yawLag, previousYawLag, pitchLag, previousPitchLag;

    private DetectorFirstPersonAnimator() { }

    /** FPM intercepts equipment getters: read the real inventory to avoid recursion. */
    public static boolean ownsHands(LocalPlayer player) {
        if (!player.isAlive() || player.isSpectator()) return false;
        return player.getInventory().getSelected().is(ArtefactDetectorContent.OTKLIK.get())
                || owner == player && world == player.level() && lastHeldTick != Integer.MIN_VALUE
                && player.tickCount >= lastHeldTick && player.tickCount - lastHeldTick <= 6;
    }

    private static void reset(LocalPlayer player, ClientLevel level) {
        owner = player;
        world = level;
        drawn = ItemStack.EMPTY;
        selected = -1;
        wasHeld = false;
        lastHeldTick = Integer.MIN_VALUE;
        lowered = previousLowered = contact = previousContact = 0;
        yawLag = previousYawLag = pitchLag = previousPitchLag = 0;
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (owner != player || world != mc.level || player == null || !player.isAlive()) reset(player, mc.level);
        if (player == null || !player.isAlive()) return;
        ItemStack held = player.getInventory().getSelected();
        boolean detector = held.is(ArtefactDetectorContent.OTKLIK.get()) && !player.isSpectator();
        if (detector && (!wasHeld || selected != player.getInventory().selected
                || !ItemStack.isSameItemSameTags(drawn, held))) {
            drawTick = player.tickCount;
            drawn = held.copy();
            selected = player.getInventory().selected;
        }
        wasHeld = detector;
        if (detector) lastHeldTick = player.tickCount;
        previousLowered = lowered;
        previousContact = contact;
        float target = player.isSprinting() || player.isSwimming() || player.isFallFlying() ? 1 : 0;
        lowered += (target - lowered) * .25F;
        contact += ((detector && DetectorContactClient.hasContact(player) ? 1 : 0) - contact) * .3F;
        previousYawLag = yawLag;
        previousPitchLag = pitchLag;
        yawLag += (Mth.clamp(Mth.wrapDegrees(player.getYRot() - player.yRotO), -12, 12) - yawLag) * .35F;
        pitchLag += (Mth.clamp(player.getXRot() - player.xRotO, -10, 10) - pitchLag) * .35F;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void render(RenderHandEvent event) {
        if (event.isCanceled() || event.getHand() != InteractionHand.MAIN_HAND
                || !event.getItemStack().is(ArtefactDetectorContent.OTKLIK.get())) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || !player.isAlive() || player.isSpectator()
                || mc.getCameraEntity() != player || !mc.options.getCameraType().isFirstPerson()) return;
        if (owner != player || world != mc.level) reset(player, mc.level);
        if (drawn.isEmpty()) {
            drawn = event.getItemStack().copy();
            drawTick = player.tickCount;
        }
        event.setCanceled(true);
        float partial = event.getPartialTick();
        boolean right = player.getMainArm() == HumanoidArm.RIGHT;
        boolean stowing = !player.getInventory().getSelected().is(ArtefactDetectorContent.OTKLIK.get());
        float low = stowing ? Math.max(Mth.lerp(partial, previousLowered, lowered), event.getEquipProgress())
                : Mth.lerp(partial, previousLowered, lowered);
        DetectorHoldMotion.Pose motion = DetectorHoldMotion.sample(player.tickCount - drawTick + partial,
                player.walkAnimation.position(partial), player.walkAnimation.speed(partial), low,
                Mth.lerp(partial, previousYawLag, yawLag), Mth.lerp(partial, previousPitchLag, pitchLag),
                Mth.lerp(partial, previousContact, contact), right);
        scene(event, player, motion, right);
    }

    private static void scene(RenderHandEvent event, LocalPlayer player, DetectorHoldMotion.Pose motion,
                              boolean right) {
        Minecraft mc = Minecraft.getInstance();
        PoseStack pose = event.getPoseStack();
        Matrix4f cameraSpace = new Matrix4f(pose.last().pose()).invert();
        Vector3f wrist = new Vector3f(right ? .16F : -.16F, -.23F, .045F);
        pose.pushPose();
        try {
            pose.translate(motion.x(), motion.y(), motion.z());
            pose.mulPose(Axis.YP.rotationDegrees(motion.yaw()));
            pose.mulPose(Axis.XP.rotationDegrees(motion.pitch()));
            pose.mulPose(Axis.ZP.rotationDegrees(motion.roll()));
            pose.scale(DetectorHoldMotion.SCALE, DetectorHoldMotion.SCALE, DetectorHoldMotion.SCALE);
            pose.last().pose().transformPosition(wrist);
            cameraSpace.transformPosition(wrist);
            // Resolve the held stack with its owner to retain the server-driven lamp override.
            var model = mc.getItemRenderer().getModel(event.getItemStack(), player.level(), player, player.getId());
            mc.getItemRenderer().render(event.getItemStack(), ItemDisplayContext.NONE, false, pose,
                    event.getMultiBufferSource(), event.getPackedLight(), OverlayTexture.NO_OVERLAY, model);
        } finally {
            pose.popPose();
        }
        if (player.isInvisible() || !(mc.getEntityRenderDispatcher().getRenderer(player)
                instanceof PlayerRenderer renderer)) return;
        pose.pushPose();
        try {
            pose.translate(wrist.x, wrist.y, wrist.z);
            pose.mulPose(Axis.ZP.rotationDegrees((right ? 22F : -22F) + motion.roll() * .6F));
            pose.mulPose(Axis.XP.rotationDegrees(-12F + motion.pitch() * .6F));
            // Extend toward the off-screen elbow around a fixed wrist; armor shares RenderArmEvent.
            pose.scale(.85F, 1.30F, .85F);
            float pivot = ("slim".equals(player.getModelName()) ? 5.5F : 6F) / 16F;
            pose.translate(right ? pivot : -pivot, -10F / 16F, 0);
            if (right) renderer.renderRightHand(pose, event.getMultiBufferSource(), event.getPackedLight(), player);
            else renderer.renderLeftHand(pose, event.getMultiBufferSource(), event.getPackedLight(), player);
        } finally {
            pose.popPose();
        }
    }

    @Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class Setup {
        @SubscribeEvent
        public static void setup(FMLClientSetupEvent event) {
            event.enqueueWork(() -> {
                if (!ModList.get().isLoaded("playeranimator")) return;
                try {
                    Class.forName("com.example.examplemod.compat.playeranimator.DetectorPlayerAnimator")
                            .getMethod("register").invoke(null);
                } catch (ReflectiveOperationException exception) {
                    LogUtils.getLogger().warn("Project Y: unable to register detector body pose", exception);
                }
            });
        }
    }
}
