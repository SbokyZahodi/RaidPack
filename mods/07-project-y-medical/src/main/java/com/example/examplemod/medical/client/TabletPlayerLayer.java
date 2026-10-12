package com.example.examplemod.medical.client;

import com.example.examplemod.medical.CaffeineTabletsItem;
import com.example.examplemod.medical.CaffeineUseSequence;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import org.joml.Vector3f;

/** Loose tablet follows the animated receiving palm, then leaves toward the face. */
public final class TabletPlayerLayer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
    public TabletPlayerLayer(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> parent) {
        super(parent);
    }

    @Override
    public void render(PoseStack pose, MultiBufferSource buffer, int light, AbstractClientPlayer player,
                       float limbSwing, float limbSwingAmount, float partialTick, float age,
                       float headYaw, float headPitch) {
        if (player.isInvisible() || !player.isUsingItem()
                || !(player.getUseItem().getItem() instanceof CaffeineTabletsItem)) {
            return;
        }
        float progress = (player.getUseItem().getUseDuration() - player.getUseItemRemainingTicks() + partialTick)
                / player.getUseItem().getUseDuration();
        CaffeineUseSequence.Pose sequence = CaffeineUseSequence.at(progress);
        if (!sequence.tabletVisible()) {
            return;
        }
        HumanoidArm packArm = player.getUsedItemHand() == InteractionHand.MAIN_HAND
                ? player.getMainArm() : player.getMainArm().getOpposite();
        PlayerModel<AbstractClientPlayer> model = getParentModel();
        boolean packRight = packArm == HumanoidArm.RIGHT;
        Vector3f pack = pointOnPart(packRight ? model.rightArm : model.leftArm,
                packRight ? -0.03F : 0.03F, 0.66F, -0.03F);
        Vector3f palm = pointOnPart(packRight ? model.leftArm : model.rightArm,
                packRight ? 0.03F : -0.03F, 0.60F, -0.08F);
        Vector3f tablet;
        if (progress < CaffeineUseSequence.DROP_END) {
            float drop = (progress - CaffeineUseSequence.DROP_START)
                    / (CaffeineUseSequence.DROP_END - CaffeineUseSequence.DROP_START);
            tablet = pack.lerp(palm, Math.max(0.0F, Math.min(1.0F, drop)));
        } else {
            Vector3f mouth = pointOnPart(model.head, 0.0F, -0.06F, -0.28F);
            tablet = palm.lerp(mouth, sequence.toss());
            tablet.y -= (float) Math.sin(Math.PI * sequence.toss()) * 0.055F;
        }
        pose.pushPose();
        pose.translate(tablet.x, tablet.y, tablet.z);
        TabletVisual.render(pose, buffer, light);
        pose.popPose();
    }

    private static Vector3f pointOnPart(ModelPart part, float x, float y, float z) {
        PoseStack local = new PoseStack();
        part.translateAndRotate(local);
        return local.last().pose().transformPosition(new Vector3f(x, y, z));
    }
}
