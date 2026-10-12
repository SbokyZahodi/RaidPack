package com.example.examplemod.client.food;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.content.food.FoodPresentation;
import com.example.examplemod.content.food.FoodUseMotion;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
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
import org.joml.Vector3f;
import org.joml.Matrix4f;

/** Hand-anchored food scenes, with independent state for either use hand. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class FoodFirstPersonAnimator {
    private static final State[] STATES = {new State(), new State()};
    private static LocalPlayer owner;
    private static final float SCALE = .75F;

    private FoodFirstPersonAnimator() { }

    private static final class State {
        ItemStack stack = ItemStack.EMPTY;
        boolean using;
        float progress;
        float blend;
        long releasedAt;

        void clear() { stack = ItemStack.EMPTY; using = false; blend = 0; progress = 0; }
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        LocalPlayer player = Minecraft.getInstance().player;
        if (owner != player || player == null || !player.isAlive()) {
            for (State state : STATES) state.clear();
            owner = player;
        }
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void render(RenderHandEvent event) {
        if (event.isCanceled()) return;
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || !player.isAlive()) return;
        FoodPresentation used = player.isUsingItem() ? FoodPresentation.of(player.getUseItem()) : null;
        // The supporting empty hand is drawn in the consuming hand's scene.
        // An occupied opposite hand always keeps its own renderer.
        State otherState = STATES[1 - event.getHand().ordinal()];
        ItemStack opposite = event.getHand() == InteractionHand.MAIN_HAND
                ? player.getOffhandItem() : player.getMainHandItem();
        boolean returning = otherState.blend > .01F && ItemStack.isSameItemSameTags(otherState.stack, opposite)
                && (otherState.using || Util.getMillis() - otherState.releasedAt < 300);
        if (event.getItemStack().isEmpty()
                && ((used != null && event.getHand() != player.getUsedItemHand()) || returning)) {
            event.setCanceled(true);
            return;
        }
        FoodPresentation food = FoodPresentation.of(event.getItemStack());
        if (food == null) {
            STATES[event.getHand().ordinal()].clear();
            return;
        }
        event.setCanceled(true);
        State state = STATES[event.getHand().ordinal()];
        boolean consuming = used == food && player.getUsedItemHand() == event.getHand();
        float blend = 0;
        if (consuming) {
            float elapsed = Math.max(0, food.ticks - player.getUseItemRemainingTicks() + event.getPartialTick());
            state.progress = Mth.clamp(elapsed / food.ticks, 0, 1);
            state.blend = FoodUseMotion.smooth(elapsed / 8);
            state.stack = event.getItemStack().copy();
            state.using = true;
            blend = state.blend;
        } else if (ItemStack.isSameItemSameTags(state.stack, event.getItemStack())) {
            if (state.using) { state.using = false; state.releasedAt = Util.getMillis(); }
            blend = state.blend * (1 - FoodUseMotion.smooth((Util.getMillis() - state.releasedAt) / 300F));
        } else {
            state.clear();
        }
        if (!consuming && blend < .002F) state.clear();

        HumanoidArm arm = event.getHand() == InteractionHand.MAIN_HAND
                ? player.getMainArm() : player.getMainArm().getOpposite();
        float side = arm == HumanoidArm.RIGHT ? 1 : -1;
        boolean support = (event.getHand() == InteractionHand.MAIN_HAND
                ? player.getOffhandItem() : player.getMainHandItem()).isEmpty();
        scene(event, player, food, state.progress, blend, side, support);
    }

    private static void scene(RenderHandEvent event, LocalPlayer player, FoodPresentation food,
                              float t, float blend, float side, boolean support) {
        float mouth = FoodUseMotion.mouth(t);
        float finish = FoodUseMotion.finish(t);
        float open = FoodUseMotion.opening(t);
        float breath = Mth.sin((player.tickCount + event.getPartialTick()) * .09F) * .003F;
        float x = side * .43F, y = -.49F + breath, z = -.78F;
        float pitch = 5, roll = -side * 12, yaw = -side * 15;

        switch (food) {
            case BREAD, SAUSAGE -> {
                x = side * Mth.lerp(blend, .43F, .23F - mouth * .12F);
                y += blend * (.10F + mouth * .22F - finish * .19F);
                z += blend * (.04F + mouth * .28F);
                pitch += blend * (mouth * 32F - finish * 12F);
                roll += side * blend * (8F + mouth * 8F);
                yaw += side * blend * (mouth * 8F);
            }
            case ENERGY -> {
                float drink = FoodUseMotion.window(t, .32F, .45F, .76F, .87F);
                float swallow = Mth.sin(t * 55) * .006F * drink;
                x = side * Mth.lerp(blend, .43F, .22F - drink * .13F);
                y += blend * (.10F + drink * .24F + swallow - finish * .17F);
                z += blend * (.01F + drink * .32F);
                // Raise the bottom while the drinking aperture approaches
                // the mouth; the top points toward the camera, not away.
                pitch += blend * (drink * 88F - finish * 8F);
                roll += side * blend * (9F + drink * 4F);
            }
            case STEW -> {
                x = side * Mth.lerp(blend, .43F, .23F);
                y += blend * (.08F - finish * .19F);
                z += blend * (-.06F + finish * .07F);
                roll += side * blend * 12F;
                pitch += blend * -5F;
                // With an occupied other hand, lift the tin to the mouth;
                // never conjure a duplicate arm through the held equipment.
                if (!support) {
                    x -= side * mouth * .10F * blend;
                    y += mouth * .24F * blend;
                    z += mouth * .27F * blend;
                    pitch += mouth * 67F * blend;
                }
            }
        }
        // A restrained equip/swing response while idle, fading out as the
        // food sequence takes control. Camera pitch itself is never changed.
        float swing = Mth.sin(Mth.sqrt(event.getSwingProgress()) * Mth.PI) * (1 - blend);
        y -= event.getEquipProgress() * .25F * (1 - blend) + swing * .04F;
        roll -= side * swing * 14;

        PoseStack pose = event.getPoseStack();
        Matrix4f sceneSpace = new Matrix4f(pose.last().pose()).invert();
        pose.pushPose();
        pose.translate(x, y, z);
        pose.mulPose(Axis.YP.rotationDegrees(yaw));
        pose.mulPose(Axis.XP.rotationDegrees(pitch));
        pose.mulPose(Axis.ZP.rotationDegrees(roll));
        pose.scale(SCALE, SCALE, SCALE);
        // Transform grip anchors with the item, then draw the player's own
        // skin/armor arm against them. This prevents a floating prop.
        Vector3f grip = anchor(pose, sceneSpace, new Vector3f(side * .065F, -.12F, .03F));
        String suffix = "";
        if (blend > .05F) {
            if (food == FoodPresentation.BREAD || food == FoodPresentation.SAUSAGE) {
                int bites = FoodUseMotion.bites(t);
                if (bites > 0) suffix = "_bite" + bites;
            } else if (t >= .14F) suffix = "_open";
        }
        model(event, food, suffix);
        if (blend > .05F && t >= .14F && (food == FoodPresentation.STEW || food == FoodPresentation.ENERGY)) {
            pose.pushPose();
            if (food == FoodPresentation.STEW) {
                pose.translate(0, .145F, -.132F);
                pose.mulPose(Axis.XP.rotationDegrees(-open * 112F));
            } else {
                pose.translate(0, .212F, -.012F);
                pose.mulPose(Axis.XP.rotationDegrees(open * 38F));
            }
            model(event, food, "_lid");
            pose.popPose();
        }
        Vector3f top = anchor(pose, sceneSpace, new Vector3f(0, food == FoodPresentation.STEW ? .15F : .21F, 0));
        pose.popPose();

        arm(event, player, side > 0, grip, side * 18F, -17F);
        if (!support || blend < .01F) return;
        if (food == FoodPresentation.STEW) {
            // The opposite hand lifts a spoon from inside the tin, pauses
            // near the mouth and returns to scoop the next portion.
            float reach = FoodUseMotion.smooth(t / .15F);
            float scoop = FoodUseMotion.window(t, .26F, .30F, .48F, .53F)
                    + FoodUseMotion.window(t, .57F, .61F, .76F, .81F);
            Vector3f spoon = new Vector3f(
                    Mth.lerp(mouth, top.x, -side * .045F),
                    Mth.lerp(mouth, top.y + .035F, -.12F),
                    Mth.lerp(mouth, top.z, -.35F));
            spoon.y -= (1 - blend * reach) * .65F + finish * .35F;
            if (t < .30F) {
                // Opening hand follows the far edge of the lid first.
                Vector3f opener = new Vector3f(top.x, top.y + open * .14F, top.z - .10F + open * .16F);
                opener.y -= (1 - blend * reach) * .65F;
                arm(event, player, side < 0, opener, -side * 28, -12);
            } else {
                pose.pushPose();
                pose.translate(spoon.x, spoon.y, spoon.z);
                pose.mulPose(Axis.ZP.rotationDegrees(side * (40 + mouth * 65)));
                pose.mulPose(Axis.XP.rotationDegrees(mouth * 35));
                pose.scale(SCALE, SCALE, SCALE);
                Vector3f spoonGrip = anchor(pose, sceneSpace, new Vector3f(0, .18F, 0));
                model(event, food, scoop > .5F ? "_spoon_full" : "_spoon");
                pose.popPose();
                arm(event, player, side < 0, spoonGrip, -side * 28, -12);
            }
        } else if (food == FoodPresentation.ENERGY) {
            float reach = FoodUseMotion.window(t, .07F, .14F, .24F, .35F) * blend;
            if (reach <= .001F) return;
            Vector3f finger = new Vector3f(top.x - side * .025F, top.y + open * .035F, top.z);
            finger.y -= (1 - reach) * .7F;
            arm(event, player, side < 0, finger, -side * 35, -14);
        }
    }

    private static Vector3f anchor(PoseStack pose, Matrix4f sceneSpace, Vector3f point) {
        pose.last().pose().transformPosition(point);
        return sceneSpace.transformPosition(point);
    }

    private static void model(RenderHandEvent event, FoodPresentation food, String suffix) {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.getItemRenderer().render(event.getItemStack(), ItemDisplayContext.NONE, false,
                event.getPoseStack(), event.getMultiBufferSource(), event.getPackedLight(), OverlayTexture.NO_OVERLAY,
                minecraft.getModelManager().getModel(food.model(suffix)));
    }

    private static void arm(RenderHandEvent event, LocalPlayer player, boolean right,
                            Vector3f wrist, float yaw, float pitch) {
        if (player.isInvisible() || !(Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player)
                instanceof PlayerRenderer renderer)) return;
        PoseStack pose = event.getPoseStack();
        MultiBufferSource buffers = event.getMultiBufferSource();
        pose.pushPose();
        pose.translate(wrist.x, wrist.y, wrist.z);
        pose.mulPose(Axis.ZP.rotationDegrees(yaw));
        pose.mulPose(Axis.XP.rotationDegrees(pitch));
        // Skin and armor share this wrist coordinate, including slim skins.
        float pivot = ("slim".equals(player.getModelName()) ? 5.5F : 6F) / 16F;
        pose.translate(right ? pivot : -pivot, -10F / 16F, 0);
        if (right) renderer.renderRightHand(pose, buffers, event.getPackedLight(), player);
        else renderer.renderLeftHand(pose, buffers, event.getPackedLight(), player);
        pose.popPose();
    }
}
