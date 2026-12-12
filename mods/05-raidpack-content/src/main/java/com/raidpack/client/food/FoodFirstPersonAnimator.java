package com.raidpack.client.food;

import com.raidpack.ExampleMod;
import com.raidpack.content.food.FoodPresentation;
import com.raidpack.content.food.FoodUseAnimation;
import com.raidpack.content.food.FoodUseMotion;
import com.raidpack.content.food.FoodUseMotion.Pose;
import com.raidpack.content.food.FoodUseMotion.Scene;
import com.mojang.blaze3d.vertex.PoseStack;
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
import net.minecraftforge.fml.common.Mod;

/** Tick-owned food scenes. Rendering never advances the timeline or captures a release. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class FoodFirstPersonAnimator {
    private static final State[] STATES = {new State(), new State()};
    private static LocalPlayer owner;
    private static ClientLevel world;

    private FoodFirstPersonAnimator() { }

    private static final class State {
        ItemStack stack = ItemStack.EMPTY;
        FoodUseAnimation motion;
        boolean right;
        int slot = -1;

        void clear() { stack = ItemStack.EMPTY; motion = null; slot = -1; }
        boolean matches(ItemStack held) { return motion != null && ItemStack.isSameItemSameTags(stack, held); }
    }

    private static ItemStack held(LocalPlayer player, InteractionHand hand) {
        // FPM's equipment hooks call back into its hand policy: use the real inventory here.
        return hand == InteractionHand.MAIN_HAND ? player.getInventory().getSelected()
                : player.getInventory().offhand.get(0);
    }

    public static boolean isReturningHands(LocalPlayer player) {
        if (owner != player || world != player.level() || !player.isAlive() || player.isSpectator()) return false;
        for (InteractionHand hand : InteractionHand.values()) {
            State state = STATES[hand.ordinal()];
            if (state.matches(held(player, hand)) && state.motion.ownsHands()) return true;
        }
        return false;
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (owner != player || world != mc.level || player == null || !player.isAlive() || player.isSpectator()) {
            for (State state : STATES) state.clear();
            owner = player;
            world = mc.level;
        }
        if (player == null || mc.level == null || !player.isAlive() || player.isSpectator() || mc.isPaused()) return;
        for (InteractionHand hand : InteractionHand.values()) {
            State state = STATES[hand.ordinal()];
            ItemStack stack = held(player, hand);
            FoodPresentation food = FoodPresentation.of(stack);
            if (food == null) { state.clear(); continue; }
            boolean right = (hand == InteractionHand.MAIN_HAND ? player.getMainArm()
                    : player.getMainArm().getOpposite()) == HumanoidArm.RIGHT;
            int slot = hand == InteractionHand.MAIN_HAND ? player.getInventory().selected : -1;
            if (!state.matches(stack) || state.slot != slot || state.right != right) {
                state.stack = stack.copy();
                state.right = right;
                state.slot = slot;
                state.motion = new FoodUseAnimation(food.motion, food.ticks, right);
            }
            boolean using = player.isUsingItem() && player.getUsedItemHand() == hand
                    && FoodPresentation.of(player.getUseItem()) == food;
            boolean support = held(player, hand == InteractionHand.MAIN_HAND
                    ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND).isEmpty();
            state.motion.tick(using, Math.max(0, food.ticks-player.getUseItemRemainingTicks()), support,
                    Mth.wrapDegrees(player.getYRot()-player.yRotO), player.getXRot()-player.xRotO);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void render(RenderHandEvent event) {
        if (event.isCanceled()) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || !player.isAlive() || player.isSpectator() || mc.getCameraEntity() != player
                || !mc.options.getCameraType().isFirstPerson()) return;
        InteractionHand hand = event.getHand();
        float partial = event.getPartialTick();
        State other = STATES[1-hand.ordinal()];
        InteractionHand opposite = hand == InteractionHand.MAIN_HAND ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        if (event.getItemStack().isEmpty() && owner == player && world == mc.level
                && other.matches(held(player, opposite)) && other.motion.sample(partial).help() > .001F) {
            event.setCanceled(true);
            return;
        }
        FoodPresentation food = FoodPresentation.of(event.getItemStack());
        if (food == null) return;
        event.setCanceled(true);
        boolean right = (hand == InteractionHand.MAIN_HAND ? player.getMainArm()
                : player.getMainArm().getOpposite()) == HumanoidArm.RIGHT;
        State state = STATES[hand.ordinal()];
        boolean tracked = owner == player && world == mc.level && state.matches(event.getItemStack()) && state.right == right;
        Scene frame = tracked ? state.motion.sample(partial) : FoodUseMotion.idle(food.motion, right);
        float actionWeight = tracked ? state.motion.actionWeight(partial) : 0.0F;
        PoseStack pose = event.getPoseStack();
        boolean idle = !tracked || !state.motion.ownsHands();
        if (idle && hand == InteractionHand.MAIN_HAND && held(player, InteractionHand.OFF_HAND).isEmpty()) {
            com.raidpack.movement.SprintFirstPersonAnimator.renderSpareEmptyOffhand(event, player, partial);
        }
        pose.pushPose();
        try {
            // Common restrained inertia keeps the lid, both wrists and the spoon together.
            if (tracked) transform(pose, state.motion.lag(partial, actionWeight));
            // Subtle organic breathing (figure-8 micro-sway, not a vertical piston) + restrained walk gait.
            float ambientScale = 1.0F - actionWeight * .72F;
            float breathPhase = (player.tickCount + partial) * .085F;
            pose.translate(
                    Mth.sin(breathPhase * .5F) * .0010F * ambientScale,
                    Mth.sin(breathPhase) * .0022F * ambientScale,
                    0);
            pose.mulPose(Axis.XP.rotationDegrees(Mth.cos(breathPhase) * .35F * ambientScale));
            pose.mulPose(Axis.ZP.rotationDegrees(Mth.sin(breathPhase * .5F) * .18F * ambientScale));
            if (!player.isSprinting()) {
                float walkSpeed = Mth.clamp(player.walkAnimation.speed(partial), 0.0F, 1.0F);
                if (walkSpeed > .002F) {
                    float gait = player.walkAnimation.position(partial);
                    float side = right ? 1.0F : -1.0F;
                    float sway = walkSpeed * ambientScale;
                    pose.translate(
                            Mth.cos(gait) * .0075F * sway * side,
                            -Math.abs(Mth.sin(gait)) * .0090F * sway,
                            0);
                    pose.mulPose(Axis.ZP.rotationDegrees(Mth.cos(gait) * .75F * sway * side));
                }
            }
            if (idle) {
                float swing = Mth.sin(Mth.sqrt(event.getSwingProgress())*Mth.PI);
                pose.translate(0, -event.getEquipProgress()*.25F-swing*.04F, 0);
                pose.mulPose(Axis.ZP.rotationDegrees((right ? -1 : 1)*swing*14));
                com.raidpack.movement.SprintFirstPersonAnimator.applyFoodCarry(
                        pose, player, partial, right, hand == InteractionHand.MAIN_HAND);
            }
            scene(event, player, food, frame, right, held(player, opposite).isEmpty());
        } finally { pose.popPose(); }
    }

    private static void scene(RenderHandEvent event, LocalPlayer player, FoodPresentation food,
                              Scene frame, boolean right, boolean support) {
        PoseStack pose = event.getPoseStack();
        pose.pushPose();
        try {
            transform(pose, frame.item());
            pose.scale(FoodUseMotion.SCALE, FoodUseMotion.SCALE, FoodUseMotion.SCALE);
            String suffix = "";
            boolean can = food.hasLid();
            if (can && frame.open() > .0001F) {
                if (food == FoodPresentation.STEW && frame.bites() > 0) {
                    suffix = "_open_" + Math.min(2, frame.bites());
                } else {
                    suffix = "_open";
                }
            } else if (!can && frame.bites() > 0) {
                suffix = "_bite" + Math.min(2, frame.bites());
            }
            model(event, food, suffix);
            if (can && frame.open() > .0001F) {
                pose.pushPose();
                try {
                    boolean tinned = food == FoodPresentation.STEW;
                    // Tin lid hinges at the rear rim; energy pull-tab pivots at its aluminum rivet.
                    pose.translate(0, tinned ? .145F : .199F, tinned ? -.132F : -.012F);
                    pose.mulPose(Axis.XP.rotationDegrees(frame.open()*(tinned ? -115 : 42)));
                    model(event, food, "_lid");
                } finally { pose.popPose(); }
            }
        } finally { pose.popPose(); }
        Pose holding = FoodUseMotion.holdingWrist(food.motion, frame.item(), right);
        arm(event, player, right, holding);
        if (!support || frame.help() <= .001F) return;
        if (food.usesSpoon() && frame.utensil() > .001F) {
            pose.pushPose();
            try {
                transform(pose, frame.spoon());
                pose.scale(FoodUseMotion.SCALE, FoodUseMotion.SCALE, FoodUseMotion.SCALE);
                model(event, food, frame.full() ? "_spoon_full" : "_spoon");
            } finally { pose.popPose(); }
        }
        arm(event, player, !right, frame.helper());
    }

    private static void transform(PoseStack stack, Pose pose) {
        stack.translate(pose.x(), pose.y(), pose.z());
        stack.mulPose(Axis.YP.rotationDegrees(pose.yaw()));
        stack.mulPose(Axis.XP.rotationDegrees(pose.pitch()));
        stack.mulPose(Axis.ZP.rotationDegrees(pose.roll()));
    }

    private static void model(RenderHandEvent event, FoodPresentation food, String suffix) {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.getItemRenderer().render(event.getItemStack(), ItemDisplayContext.NONE, false,
                event.getPoseStack(), event.getMultiBufferSource(), event.getPackedLight(), OverlayTexture.NO_OVERLAY,
                minecraft.getModelManager().getModel(food.model(suffix)));
    }

    private static void arm(RenderHandEvent event, LocalPlayer player, boolean right, Pose wrist) {
        if (player.isInvisible() || !(Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player)
                instanceof PlayerRenderer renderer)) return;
        PoseStack pose = event.getPoseStack();
        pose.pushPose();
        try {
            transform(pose, wrist);
            // Extend gently along the forearm axis around the wrist anchor so the cut shoulder
            // end stays cleanly outside the camera frustum on high mouth/lid poses.
            pose.scale(.90F, 1.30F, .90F);
            float pivot = ("slim".equals(player.getModelName()) ? 5.5F : 6F)/16F;
            pose.translate(right ? pivot : -pivot, -10F/16F, 0);
            if (right) renderer.renderRightHand(pose, event.getMultiBufferSource(), event.getPackedLight(), player);
            else renderer.renderLeftHand(pose, event.getMultiBufferSource(), event.getPackedLight(), player);
        } finally { pose.popPose(); }
    }
}
