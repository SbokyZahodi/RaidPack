package com.raidpack.client.detector;

import com.raidpack.ExampleMod;
import com.raidpack.content.ArtefactDetectorContent;
import com.raidpack.detector.DetectorContactClient;
import com.raidpack.movement.SprintClientMotion;
import com.raidpack.movement.SprintFirstPersonAnimator;
import com.raidpack.movement.SprintMotion;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.logging.LogUtils;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.sounds.SoundSource;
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
    private static int lastPowerSoundDrawTick = Integer.MIN_VALUE;
    private static int lastHeldTick = Integer.MIN_VALUE;
    private static boolean wasHeld;
    private static float lowered, previousLowered, contact, previousContact;
    private static float yawLag, previousYawLag, pitchLag, previousPitchLag;

    private DetectorFirstPersonAnimator() { }

    /** FPM intercepts equipment getters: read the real inventory to avoid recursion. */
    public static boolean ownsHands(LocalPlayer player) {
        if (!player.isAlive() || player.isSpectator()) return false;
        return ArtefactDetectorContent.isAnyDetector(player.getInventory().getSelected())
                || owner == player && world == player.level() && lastHeldTick != Integer.MIN_VALUE
                && player.tickCount >= lastHeldTick && player.tickCount - lastHeldTick <= 6;
    }

    private static void reset(LocalPlayer player, ClientLevel level) {
        owner = player;
        world = level;
        drawn = ItemStack.EMPTY;
        selected = -1;
        wasHeld = false;
        lastPowerSoundDrawTick = Integer.MIN_VALUE;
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
        boolean detector = ArtefactDetectorContent.isAnyDetector(held) && !player.isSpectator();
        if (detector && (!wasHeld || selected != player.getInventory().selected
                || !ItemStack.isSameItem(drawn, held))) {
            drawTick = player.tickCount;
            drawn = held.copy();
            selected = player.getInventory().selected;
            lastPowerSoundDrawTick = Integer.MIN_VALUE;
        }
        if (detector && held.is(ArtefactDetectorContent.RADAR.get())
                && player.tickCount - drawTick >= 8 && lastPowerSoundDrawTick != drawTick) {
            lastPowerSoundDrawTick = drawTick;
            player.playNotifySound(ArtefactDetectorContent.RADAR_POWER_ON.get(), SoundSource.PLAYERS, 0.42F, 1.0F);
        }
        wasHeld = detector;
        if (detector) lastHeldTick = player.tickCount;
        previousLowered = lowered;
        previousContact = contact;
        float target = player.isSwimming() || player.isFallFlying() ? 1 : 0;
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
                || !ArtefactDetectorContent.isAnyDetector(event.getItemStack())) return;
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
        boolean radar = event.getItemStack().is(ArtefactDetectorContent.RADAR.get());
        boolean stowing = !ArtefactDetectorContent.isAnyDetector(player.getInventory().getSelected());
        float low = stowing ? Math.max(Mth.lerp(partial, previousLowered, lowered), event.getEquipProgress())
                : Mth.lerp(partial, previousLowered, lowered);
        float age = player.tickCount - drawTick + partial;
        SprintMotion.Frame sprintFrame = SprintClientMotion.frame(player, partial);
        DetectorHoldMotion.Pose motion = DetectorHoldMotion.sample(age,
                player.walkAnimation.position(partial), player.walkAnimation.speed(partial), low,
                Mth.lerp(partial, previousYawLag, yawLag), Mth.lerp(partial, previousPitchLag, pitchLag),
                Mth.lerp(partial, previousContact, contact), right, radar,
                stowing ? 0.0F : sprintFrame.sprint(), sprintFrame.gait());
        float powerGlow = radar && !stowing ? DetectorHoldMotion.radarScreenGlow(age) : 0.0F;
        if (!stowing && SprintClientMotion.offHand(player).isEmpty()) {
            SprintFirstPersonAnimator.renderEmptyOffhandSprint(event, player, partial);
        }
        scene(event, player, motion, right, radar, powerGlow);
    }

    private static void scene(RenderHandEvent event, LocalPlayer player, DetectorHoldMotion.Pose motion,
                              boolean right, boolean radar, float powerGlow) {
        Minecraft mc = Minecraft.getInstance();
        PoseStack pose = event.getPoseStack();
        pose.pushPose();
        try {
            if (radar) {
                // Anchor the OLED radar pose to camera space (like WatchArmScene) so inherited
                // vanilla view-bob, damage tilt, and turn jitter do not crawl under TAA.
                pose.last().pose().identity();
                pose.last().normal().identity();
            }
            Matrix4f cameraSpace = new Matrix4f(pose.last().pose()).invert();
            // Anchor the wrist underneath the bottom palm grip rather than on the side flank.
            Vector3f wrist = new Vector3f(right ? .02F : -.02F, -.30F, -.01F);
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
                if (!com.raidpack.compat.render.BakedModelPacket.render(model, event.getItemStack(),
                        ItemDisplayContext.NONE, false, pose, event.getMultiBufferSource(),
                        event.getPackedLight(), OverlayTexture.NO_OVERLAY)) {
                    mc.getItemRenderer().render(event.getItemStack(), ItemDisplayContext.NONE, false, pose,
                            event.getMultiBufferSource(), event.getPackedLight(), OverlayTexture.NO_OVERLAY, model);
                }
                if (radar && powerGlow > 0.01F) {
                    RadarScreenRenderer.render(pose, event.getMultiBufferSource(), player,
                            event.getPartialTick(), powerGlow, event.getPackedLight());
                }
            } finally {
                pose.popPose();
            }
            if (player.isInvisible() || !(mc.getEntityRenderDispatcher().getRenderer(player)
                    instanceof PlayerRenderer renderer)) return;
            pose.pushPose();
            try {
                pose.translate(wrist.x, wrist.y, wrist.z);
                pose.mulPose(Axis.ZP.rotationDegrees((right ? 7F : -7F) + motion.roll() * .45F));
                pose.mulPose(Axis.XP.rotationDegrees(-26F + motion.pitch() * .45F));
                pose.mulPose(Axis.YP.rotationDegrees(right ? -10F : 10F));
                // Extend downward from beneath the bottom handle; armor shares RenderArmEvent.
                pose.scale(.82F, 1.25F, .82F);
                float pivot = ("slim".equals(player.getModelName()) ? 5.5F : 6F) / 16F;
                pose.translate(right ? pivot : -pivot, -10F / 16F, 0);
                if (right) renderer.renderRightHand(pose, event.getMultiBufferSource(), event.getPackedLight(), player);
                else renderer.renderLeftHand(pose, event.getMultiBufferSource(), event.getPackedLight(), player);
            } finally {
                pose.popPose();
            }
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
                    Class.forName("com.raidpack.compat.playeranimator.DetectorPlayerAnimator")
                            .getMethod("register").invoke(null);
                } catch (ReflectiveOperationException exception) {
                    LogUtils.getLogger().warn("RaidPack: unable to register detector body pose", exception);
                }
            });
        }
    }
}
