package com.example.examplemod.client.food;

import com.example.examplemod.content.food.FoodPresentation;
import com.example.examplemod.content.food.SyntheticUseSequence;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemDisplayContext;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Third-person cap leaves the actual bottle neck and stays in the free hand. */
public final class SyntheticCapPlayerLayer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
    public SyntheticCapPlayerLayer(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent) {
        super(parent);
    }

    @Override
    public void render(PoseStack pose, MultiBufferSource buffer, int light, AbstractClientPlayer player,
                       float limbSwing, float limbAmount, float partial, float age, float headYaw, float headPitch) {
        if (player.isInvisible() || !player.isUsingItem()
                || FoodPresentation.of(player.getUseItem()) != FoodPresentation.SYNTHETIC) return;
        float time = (FoodPresentation.SYNTHETIC.ticks-player.getUseItemRemainingTicks()+partial)/20F;
        // Matches the entity-resolved bottle model's closed/open switch.
        if ((FoodPresentation.SYNTHETIC.ticks-player.getUseItemRemainingTicks())/20F
                <= SyntheticUseSequence.TWIST_START) return;
        float open = SyntheticUseSequence.opening(time);
        HumanoidArm holding = player.getUsedItemHand() == InteractionHand.MAIN_HAND
                ? player.getMainArm() : player.getMainArm().getOpposite();
        Matrix4f attached = hand(holding);
        attached.translate(0,SyntheticUseSequence.CAP_Y+SyntheticUseSequence.capHeight(open),0)
                .rotateY((float)Math.toRadians(SyntheticUseSequence.capTurn(open)));
        Matrix4f carried = hand(holding.getOpposite());
        carried.translate(0,.015F,0);
        float blend = SyntheticUseSequence.detached(open);
        Vector3f position = attached.getTranslation(new Vector3f()).lerp(carried.getTranslation(new Vector3f()),blend);
        Quaternionf rotation = attached.getUnnormalizedRotation(new Quaternionf())
                .slerp(carried.getUnnormalizedRotation(new Quaternionf()),blend);
        pose.pushPose();
        try {
            pose.translate(position.x,position.y,position.z);
            pose.mulPose(rotation);
            pose.scale(.65F,.65F,.65F);
            Minecraft mc = Minecraft.getInstance();
            mc.getItemRenderer().render(player.getUseItem(),ItemDisplayContext.NONE,false,pose,buffer,light,
                    OverlayTexture.NO_OVERLAY,mc.getModelManager().getModel(FoodPresentation.SYNTHETIC.model("_lid")));
        } finally { pose.popPose(); }
    }

    /** Same arm/item transforms as vanilla ItemInHandLayer and the bottle's display entry. */
    private Matrix4f hand(HumanoidArm arm) {
        PoseStack local = new PoseStack();
        getParentModel().translateToHand(arm,local);
        local.mulPose(Axis.XP.rotationDegrees(-90));
        local.mulPose(Axis.YP.rotationDegrees(180));
        local.translate(arm == HumanoidArm.RIGHT ? .0625F : -.0625F,.125F,-.625F);
        local.translate(0,.125F,0);
        local.scale(.65F,.65F,.65F);
        return new Matrix4f(local.last().pose());
    }
}
