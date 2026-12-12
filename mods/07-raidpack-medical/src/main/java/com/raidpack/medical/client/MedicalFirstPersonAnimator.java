package com.raidpack.medical.client;

import com.raidpack.ExampleMod;
import com.raidpack.medical.MedicalItem;
import com.raidpack.medical.MedicalUseAnimation;
import com.raidpack.medical.MedicalUseAnimation.Frame;
import com.raidpack.medical.MedicalUseAnimation.Kind;
import com.raidpack.medical.MedicalUseAnimation.Lag;
import com.raidpack.medical.MedicalUseAnimation.Vec;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Tick-owned first-person application animation for medical items.
 *
 * <p>All timeline progression, camera-turn spring inertia, cancellation tails
 * and rapid re-entry transitions run at fixed 20 Hz ticks in
 * {@link MedicalUseAnimation} (pause-safe, FPS-independent). Rendering only
 * samples the current state at {@code partialTick} and applies subtle shared
 * breathing and walk-gait motion to the whole scene so hand-to-item grips
 * never drift apart.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class MedicalFirstPersonAnimator {
    private static final State[] STATES = {new State(), new State()};
    private static LocalPlayer owner;
    private static ClientLevel world;

    private MedicalFirstPersonAnimator() {
    }

    private static final class State {
        ItemStack stack = ItemStack.EMPTY;
        Kind kind;
        MedicalUseAnimation motion;
        int slot = -1;

        void clear() {
            stack = ItemStack.EMPTY;
            kind = null;
            motion = null;
            slot = -1;
        }

        boolean matches(ItemStack held, Kind expectedKind, int currentSlot) {
            return motion != null
                    && kind == expectedKind
                    && slot == currentSlot
                    && ItemStack.isSameItem(stack, held);
        }
    }

    private static ItemStack held(LocalPlayer player, InteractionHand hand) {
        // FPM intercepts equipment getters during its body pass and calls back into
        // the hand policy; read the inventory directly to avoid recursion.
        var inventory = player.getInventory();
        return hand == InteractionHand.MAIN_HAND ? inventory.getSelected() : inventory.offhand.get(0);
    }

    private static Kind medicalKind(ItemStack stack) {
        if (stack.getItem() instanceof MedicalItem medical) {
            return Kind.fromKey(medical.animationKey());
        }
        return null;
    }

    /** Whether any medical scene still owns the first-person hands (during active use or smooth return). */
    public static boolean isReturningHands(LocalPlayer player) {
        if (owner != player || world != player.level() || !player.isAlive() || player.isSpectator()) {
            return false;
        }
        for (InteractionHand hand : InteractionHand.values()) {
            State state = STATES[hand.ordinal()];
            ItemStack stack = held(player, hand);
            Kind kind = medicalKind(stack);
            int slot = hand == InteractionHand.MAIN_HAND ? player.getInventory().selected : -1;
            if (kind != null && state.matches(stack, kind, slot) && state.motion.ownsHands()) {
                return true;
            }
        }
        return false;
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (owner != player || world != mc.level || player == null || !player.isAlive() || player.isSpectator()) {
            for (State state : STATES) {
                state.clear();
            }
            owner = player;
            world = mc.level;
        }
        if (player == null || mc.level == null || !player.isAlive() || player.isSpectator() || mc.isPaused()) {
            return;
        }
        float yawDelta = Mth.wrapDegrees(player.getYRot() - player.yRotO);
        float pitchDelta = player.getXRot() - player.xRotO;

        for (InteractionHand hand : InteractionHand.values()) {
            State state = STATES[hand.ordinal()];
            ItemStack stack = held(player, hand);
            Kind kind = medicalKind(stack);
            if (kind == null) {
                state.clear();
                continue;
            }
            int slot = hand == InteractionHand.MAIN_HAND ? player.getInventory().selected : -1;
            if (!state.matches(stack, kind, slot)) {
                state.stack = stack.copy();
                state.kind = kind;
                state.slot = slot;
                state.motion = new MedicalUseAnimation(kind);
            }
            boolean using = player.isUsingItem()
                    && player.getUsedItemHand() == hand
                    && medicalKind(player.getUseItem()) == kind;
            int duration = using ? Math.max(1, player.getUseItem().getUseDuration()) : stack.getUseDuration();
            float elapsed = using ? Math.max(0, duration - player.getUseItemRemainingTicks()) : 0.0F;
            state.motion.tick(using, elapsed, duration, yawDelta, pitchDelta);
        }
    }

    @SubscribeEvent
    public static void onRenderHand(RenderHandEvent event) {
        if (event.isCanceled()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || !player.isAlive() || player.isSpectator()
                || mc.getCameraEntity() != player || !mc.options.getCameraType().isFirstPerson()) {
            return;
        }

        InteractionHand hand = event.getHand();
        InteractionHand opposite = hand == InteractionHand.MAIN_HAND
                ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;

        // Two-hand medical scenes temporarily reserve the opposite hand (including its item)
        // both during active use and throughout the smooth return tail.
        State other = STATES[opposite.ordinal()];
        ItemStack otherStack = held(player, opposite);
        Kind otherKind = medicalKind(otherStack);
        int otherSlot = opposite == InteractionHand.MAIN_HAND ? player.getInventory().selected : -1;
        boolean otherUsing = player.isUsingItem()
                && player.getUsedItemHand() == opposite
                && otherKind != null;
        if (otherUsing || (owner == player && world == mc.level && otherKind != null
                && other.matches(otherStack, otherKind, otherSlot) && other.motion.ownsHands())) {
            event.setCanceled(true);
            return;
        }

        ItemStack stack = event.getItemStack();
        Kind kind = medicalKind(stack);
        if (kind == null) {
            return;
        }
        int slot = hand == InteractionHand.MAIN_HAND ? player.getInventory().selected : -1;
        State state = STATES[hand.ordinal()];
        boolean tracked = owner == player && world == mc.level && state.matches(stack, kind, slot);
        boolean activeUse = player.isUsingItem()
                && player.getUsedItemHand() == hand
                && medicalKind(player.getUseItem()) == kind;
        if (!activeUse && (!tracked || !state.motion.ownsHands())) {
            return;
        }
        // Wait cleanly if use started on the current frame before its first client tick:
        // vanilla renders the exact same starting pose so there is zero pop.
        if (!tracked || !state.motion.ownsHands()) {
            return;
        }

        float partial = event.getPartialTick();
        Frame frame = state.motion.sample(partial);
        Lag lag = state.motion.lag(partial);
        float precision = state.motion.precisionWeight(partial);

        HumanoidArm arm = hand == InteractionHand.MAIN_HAND
                ? player.getMainArm() : player.getMainArm().getOpposite();
        float side = arm == HumanoidArm.RIGHT ? 1.0F : -1.0F;

        event.setCanceled(true);
        PoseStack pose = event.getPoseStack();
        pose.pushPose();
        try {
            // Apply shared camera-turn inertia, subtle breathing and restrained gait bob to the
            // whole scene together so hands, blister/case/syringe, lid and pill stay locked.
            applySceneMotion(pose, player, partial, lag, precision, side);
            switch (kind) {
                case TABLETS -> renderTablets(event, player, frame, side);
                case MEDKIT -> renderMedkit(event, player, frame, side);
                case MEDCOCKTAIL -> renderMedCocktail(event, player, frame, side);
            }
        } finally {
            pose.popPose();
        }
    }

    private static void applySceneMotion(PoseStack pose, LocalPlayer player, float partial,
                                         Lag lag, float precision, float side) {
        // Bounded spring lag from camera turns.
        pose.translate(lag.x(), lag.y(), lag.z());
        pose.mulPose(Axis.YP.rotationDegrees(lag.yaw()));
        pose.mulPose(Axis.XP.rotationDegrees(lag.pitch()));
        pose.mulPose(Axis.ZP.rotationDegrees(lag.roll()));

        // Subtle organic breathing and walk gait, damped down during fine contact.
        float ambient = 1.0F - precision * 0.70F;
        float breathPhase = (player.tickCount + partial) * 0.085F;
        pose.translate(0.0F, Mth.sin(breathPhase) * 0.0020F * ambient, 0.0F);
        pose.mulPose(Axis.XP.rotationDegrees(Mth.cos(breathPhase) * 0.30F * ambient));

        if (!player.isSprinting()) {
            float walkSpeed = Mth.clamp(player.walkAnimation.speed(partial), 0.0F, 1.0F);
            if (walkSpeed > 0.002F) {
                float gait = player.walkAnimation.position(partial);
                float sway = walkSpeed * ambient;
                pose.translate(
                        Mth.cos(gait) * 0.0055F * sway * side,
                        -Math.abs(Mth.sin(gait)) * 0.0065F * sway,
                        0.0F);
                pose.mulPose(Axis.ZP.rotationDegrees(Mth.cos(gait) * 0.55F * sway * side));
            }
        }
    }

    private static void renderTablets(RenderHandEvent event, LocalPlayer player, Frame frame, float side) {
        PoseStack pose = event.getPoseStack();
        MultiBufferSource buffer = event.getMultiBufferSource();
        int light = event.getPackedLight();

        if (frame.armAlpha() > 0.01F && !player.isInvisible()
                && Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player) instanceof PlayerRenderer renderer) {
            renderArm(pose, buffer, light, player, renderer, side > 0.0F,
                    frame.leadHandPos(), frame.leadHandRot(), side, 12.0F / 16.0F, 1.35F);
            renderArm(pose, buffer, light, player, renderer, side < 0.0F,
                    frame.freeHandPos(), frame.freeHandRot(), side, 12.0F / 16.0F, 1.35F);
            if (frame.tabletScale() > 0.004F) {
                Vec tab = frame.tabletPos();
                Vec tabRot = frame.tabletRot();
                pose.pushPose();
                pose.translate(side * tab.x(), tab.y(), tab.z());
                pose.mulPose(Axis.YP.rotationDegrees(side * tabRot.y()));
                pose.mulPose(Axis.ZP.rotationDegrees(side * tabRot.z()));
                pose.mulPose(Axis.XP.rotationDegrees(tabRot.x()));
                float scale = 0.65F * frame.tabletScale();
                pose.scale(scale, scale, scale);
                TabletVisual.render(event.getItemStack(), pose, buffer, light);
                pose.popPose();
            }
        }

        Vec pack = frame.itemPos();
        Vec packRot = frame.itemRot();
        pose.pushPose();
        pose.translate(side * pack.x(), pack.y(), pack.z());
        pose.mulPose(Axis.YP.rotationDegrees(side * packRot.y()));
        pose.mulPose(Axis.ZP.rotationDegrees(side * packRot.z()));
        pose.mulPose(Axis.XP.rotationDegrees(packRot.x()));
        float s = frame.itemScale();
        pose.scale(s, s, s);
        CaffeineBlisterVisual.render(event.getItemStack(), pose, buffer, light, frame.aux(), side < 0.0F);
        pose.popPose();
    }

    private static void renderMedkit(RenderHandEvent event, LocalPlayer player, Frame frame, float side) {
        PoseStack pose = event.getPoseStack();
        MultiBufferSource buffer = event.getMultiBufferSource();
        int light = event.getPackedLight();

        if (frame.armAlpha() > 0.01F && !player.isInvisible()
                && Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player) instanceof PlayerRenderer renderer) {
            // Supporting fist stays below the side of the tray; working hand operates lid & pill.
            renderArm(pose, buffer, light, player, renderer, side > 0.0F,
                    frame.leadHandPos(), frame.leadHandRot(), side, 12.0F / 16.0F, 1.35F);
            renderArm(pose, buffer, light, player, renderer, side < 0.0F,
                    frame.freeHandPos(), frame.freeHandRot(), side, 12.0F / 16.0F, 1.35F);
        }

        Vec kit = frame.itemPos();
        Vec kitRot = frame.itemRot();
        pose.pushPose();
        pose.translate(side * kit.x(), kit.y(), kit.z());
        pose.mulPose(Axis.YP.rotationDegrees(side * kitRot.y()));
        pose.mulPose(Axis.XP.rotationDegrees(kitRot.x()));
        pose.mulPose(Axis.ZP.rotationDegrees(side * kitRot.z()));
        float s = frame.itemScale();
        pose.scale(s, s, s);
        MedkitVisual.renderCase(event.getItemStack(), pose, buffer, light, frame.aux());
        pose.popPose();

        if (frame.tabletScale() > 0.004F) {
            Vec tab = frame.tabletPos();
            Vec tabRot = frame.tabletRot();
            pose.pushPose();
            pose.translate(side * tab.x(), tab.y(), tab.z());
            pose.mulPose(Axis.YP.rotationDegrees(side * tabRot.y()));
            pose.mulPose(Axis.ZP.rotationDegrees(side * tabRot.z()));
            pose.mulPose(Axis.XP.rotationDegrees(tabRot.x()));
            float scale = 0.65F * frame.tabletScale();
            pose.scale(scale, scale, scale);
            TabletVisual.render(pose, buffer, light);
            pose.popPose();
        }
    }

    private static void renderMedCocktail(RenderHandEvent event, LocalPlayer player, Frame frame, float side) {
        PoseStack pose = event.getPoseStack();
        MultiBufferSource buffer = event.getMultiBufferSource();
        int light = event.getPackedLight();

        if (frame.armAlpha() > 0.01F && !player.isInvisible()
                && Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player) instanceof PlayerRenderer renderer) {
            renderArm(pose, buffer, light, player, renderer, side < 0.0F,
                    frame.freeHandPos(), frame.freeHandRot(), side, 12.0F / 16.0F, 1.35F);
            renderArm(pose, buffer, light, player, renderer, side > 0.0F,
                    frame.leadHandPos(), frame.leadHandRot(), side, 12.0F / 16.0F, 1.35F);
        }

        Vec syr = frame.itemPos();
        Vec syrRot = frame.itemRot();
        pose.pushPose();
        pose.translate(side * syr.x(), syr.y(), syr.z());
        // Rotate the syringe's -X needle toward the wrist; mirror using a proper Y rotation.
        pose.mulPose(Axis.ZP.rotationDegrees(side * syrRot.z()));
        pose.mulPose(Axis.XP.rotationDegrees(syrRot.x()));
        if (side < 0.0F) {
            pose.mulPose(Axis.YP.rotationDegrees(180.0F));
        }
        float s = frame.itemScale();
        pose.scale(s, s, s);
        MedCocktailVisual.render(event.getItemStack(), pose, buffer, light, frame.aux());
        pose.popPose();
    }

    private static void renderArm(PoseStack pose, MultiBufferSource buffer, int light,
                                  LocalPlayer player, PlayerRenderer renderer, boolean right,
                                  Vec position, Vec rotation, float side,
                                  float wristY, float armLength) {
        pose.pushPose();
        pose.translate(side * position.x(), position.y(), position.z());
        pose.mulPose(Axis.YP.rotationDegrees(side * rotation.y()));
        pose.mulPose(Axis.ZP.rotationDegrees(side * rotation.z()));
        pose.mulPose(Axis.XP.rotationDegrees(rotation.x()));
        // Extend along the arm only, around the wrist anchor below. The shoulder end
        // stays outside the camera frustum while width, depth and contact points hold.
        pose.scale(0.8F, armLength, 0.8F);
        float wristX = ("slim".equals(player.getModelName()) ? 5.5F : 6.0F) / 16.0F;
        pose.translate(right ? wristX : -wristX, -wristY, 0.0F);
        if (right) {
            renderer.renderRightHand(pose, buffer, light, player);
        } else {
            renderer.renderLeftHand(pose, buffer, light, player);
        }
        pose.popPose();
    }
}
