package com.raidpack.ai.corpse.client;

import com.raidpack.ExampleMod;
import com.raidpack.ai.corpse.SkinningMotion;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.ArmedModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ModelEvent;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;
import java.lang.reflect.Method;
import java.lang.reflect.InvocationTargetException;

/** The palm and imported knife share one wrist transform, including its small follow-through. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class SkinningRenderer {
    private static final ResourceLocation MODEL = new ResourceLocation(ExampleMod.MODID, "item/tools/skinning_knife");
    private static final ItemStack RENDER_STACK = new ItemStack(Items.IRON_SWORD);
    private static boolean nativePass;
    private static Method nativeHand;
    private SkinningRenderer() { }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void render(RenderHandEvent event) {
        if (nativePass) return;
        Minecraft mc = Minecraft.getInstance();
        var player = mc.player;
        if (player == null || mc.getCameraEntity() != player || !mc.options.getCameraType().isFirstPerson()) return;
        if (player.isUsingItem() || com.raidpack.client.PdaDeviceScene.ownsHands(player)
                || com.raidpack.client.AnomalyReactionFirstPersonAnimator.ownsHands(player)) return;
        SkinningClient.State state = SkinningClient.state(player);
        if (state == null) return;
        event.setCanceled(true);
        float age = state.age(event.getPartialTick());
        // Stow the real equipped scene below the screen, then bring the actual current item back.
        // Replay Forge's pipeline so TaCZ and the existing special item animators keep their setup.
        float lower = SkinningMotion.smooth(Math.min(age/3, (SkinningMotion.DURATION-age)/2.5F));
        lower *= 1-state.exit(event.getPartialTick());
        if (lower < .999F) nativeHand(event, lower);
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        var frame = SkinningMotion.sample(state.age(event.getPartialTick()), state.right);
        PoseStack pose = event.getPoseStack();
        pose.pushPose();
        try {
            float exit = state.exit(event.getPartialTick());
            pose.translate(frame.x(), frame.y()-exit*.65F, frame.z()+exit*.08F);
            pose.mulPose(Axis.YP.rotationDegrees(frame.yaw()));
            pose.mulPose(Axis.XP.rotationDegrees(frame.pitch()));
            pose.mulPose(Axis.ZP.rotationDegrees(frame.roll()));
            knife(pose, event.getMultiBufferSource(), event.getPackedLight(), state.right);
            if (!player.isInvisible() && mc.getEntityRenderDispatcher().getRenderer(player) instanceof PlayerRenderer renderer) {
                pose.mulPose(Axis.ZP.rotationDegrees(state.right ? 18 : -18));
                pose.mulPose(Axis.XP.rotationDegrees(-12));
                float pivot = ("slim".equals(player.getModelName()) ? 5.5F : 6F)/16;
                pose.translate(state.right ? pivot : -pivot, -10F/16, 0);
                if (state.right) renderer.renderRightHand(pose, event.getMultiBufferSource(), event.getPackedLight(), player);
                else renderer.renderLeftHand(pose, event.getMultiBufferSource(), event.getPackedLight(), player);
            }
        } finally { pose.popPose(); }
    }

    private static void nativeHand(RenderHandEvent source, float lower) {
        PoseStack pose = source.getPoseStack();
        pose.pushPose();
        nativePass = true;
        try {
            pose.translate(0, -lower*.95F, 0);
            var nested = new RenderHandEvent(source.getHand(), pose, source.getMultiBufferSource(), source.getPackedLight(),
                    source.getPartialTick(), source.getInterpolatedPitch(), 0, source.getEquipProgress(), source.getItemStack());
            if (MinecraftForge.EVENT_BUS.post(nested)) return;
            if (nativeHand == null) nativeHand = ObfuscationReflectionHelper.findMethod(ItemInHandRenderer.class,
                    "m_109371_", AbstractClientPlayer.class, float.class, float.class, InteractionHand.class,
                    float.class, ItemStack.class, float.class, PoseStack.class, MultiBufferSource.class, int.class);
            Minecraft mc = Minecraft.getInstance();
            nativeHand.invoke(mc.gameRenderer.itemInHandRenderer, mc.player, source.getPartialTick(),
                    source.getInterpolatedPitch(), source.getHand(), 0F, source.getItemStack(), source.getEquipProgress(),
                    pose, source.getMultiBufferSource(), source.getPackedLight());
        } catch (IllegalAccessException | InvocationTargetException error) {
            throw new IllegalStateException("Unable to render equipped hand during skinning transition", error);
        } finally { nativePass = false; pose.popPose(); }
    }

    private static void knife(PoseStack pose, MultiBufferSource buffer, int light, boolean right) {
        pose.pushPose();
        try {
            // Mesh is centred by the importer; source handle centre (0,-.15,0) is the wrist origin.
            pose.mulPose(Axis.ZP.rotationDegrees(right ? 62 : -62));
            pose.mulPose(Axis.YP.rotationDegrees(right ? 76 : -76));
            pose.scale(.70F, .70F, .70F);
            pose.translate(.003174F, .1497555F, .000427F);
            Minecraft mc = Minecraft.getInstance();
            mc.getItemRenderer().render(RENDER_STACK, ItemDisplayContext.NONE, false, pose, buffer, light,
                    OverlayTexture.NO_OVERLAY, mc.getModelManager().getModel(MODEL));
        } finally { pose.popPose(); }
    }

    /** ItemInHandLayer entry hook also runs when both real hands are empty. Never edits the inventory. */
    public static boolean renderBody(ItemInHandLayer<?, ?> layer, PoseStack pose, MultiBufferSource buffer,
                                     int light, LivingEntity entity) {
        if (!(entity instanceof AbstractClientPlayer player)) return false;
        SkinningClient.State state = SkinningClient.state(player);
        if (state == null) return false;
        Minecraft mc = Minecraft.getInstance();
        // FPM hides the arms during the dedicated camera scene; do not add its body knife back.
        if (entity == mc.getCameraEntity() && mc.options.getCameraType().isFirstPerson() || entity.isInvisible()) return true;
        pose.pushPose();
        try {
            ((ArmedModel) layer.getParentModel()).translateToHand(state.right ? HumanoidArm.RIGHT : HumanoidArm.LEFT, pose);
            pose.translate(state.right ? -.0625F : .0625F, .625F, -.02F);
            pose.mulPose(Axis.XP.rotationDegrees(180));
            pose.translate(0, -state.exit(mc.getFrameTime())*.18F, 0);
            knife(pose, buffer, light, state.right);
        } finally { pose.popPose(); }
        return true;
    }

    @Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class Setup {
        @SubscribeEvent public static void models(ModelEvent.RegisterAdditional event) { event.register(MODEL); }
        @SubscribeEvent public static void setup(FMLClientSetupEvent event) {
            event.enqueueWork(() -> {
                if (!net.minecraftforge.fml.ModList.get().isLoaded("playeranimator")) return;
                try {
                    Class.forName("com.raidpack.ai.corpse.compat.SkinningPlayerAnimator").getMethod("register").invoke(null);
                } catch (ReflectiveOperationException error) { ExampleMod.LOGGER.warn("Cannot register skinning body animation", error); }
            });
        }
    }
}
