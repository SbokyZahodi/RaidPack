package com.example.examplemod.medical.client;

import com.example.examplemod.medical.CaffeineTabletsItem;
import com.example.examplemod.medical.CaffeineUseSequence;
import com.example.examplemod.medical.MedicalItem;
import com.example.examplemod.medical.MedkitUseSequence;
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
        if (player.isInvisible() || !player.isUsingItem()) {
            return;
        }
        float progress = (player.getUseItem().getUseDuration() - player.getUseItemRemainingTicks() + partialTick)
                / player.getUseItem().getUseDuration();
        if (player.getUseItem().getItem() instanceof MedicalItem medical
                && "medkit".equals(medical.animationKey())) {
            renderMedkitTablet(pose, buffer, light, player, MedkitUseSequence.at(progress));
            return;
        }
        if (!(player.getUseItem().getItem() instanceof CaffeineTabletsItem)) return;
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
        float palmX = ("slim".equals(player.getModelName()) ? .5F : 1.0F) / 16.0F;
        Vector3f palm = pointOnPart(packRight ? model.leftArm : model.rightArm,
                packRight ? palmX : -palmX, 0.60F, -0.16F);
        Vector3f tablet;
        if (progress < CaffeineUseSequence.DROP_END) {
            tablet = pack.lerp(palm, sequence.drop());
        } else {
            Vector3f mouth = pointOnPart(model.head, 0.0F, -0.06F, -0.28F);
            tablet = palm.lerp(mouth, sequence.swallow());
        }
        pose.pushPose();
        pose.translate(tablet.x, tablet.y, tablet.z);
        float scale = .65F * sequence.tabletScale();
        pose.scale(scale, scale, scale);
        TabletVisual.render(player.getUseItem(), pose, buffer, light);
        pose.popPose();
    }

    private void renderMedkitTablet(PoseStack pose, MultiBufferSource buffer, int light,
                                    AbstractClientPlayer player, MedkitUseSequence.Pose frame) {
        if (!frame.tabletVisible()) return;
        HumanoidArm caseArm = player.getUsedItemHand() == InteractionHand.MAIN_HAND
                ? player.getMainArm() : player.getMainArm().getOpposite();
        PlayerModel<AbstractClientPlayer> model = getParentModel();
        ModelPart workingArm = caseArm == HumanoidArm.RIGHT ? model.leftArm : model.rightArm;
        float palmX = ("slim".equals(player.getModelName()) ? .5F : 1.0F) / 16.0F;
        // ModelPart supplies the 2px shoulder pivot; local Y=.60 stays on the hand mesh.
        Vector3f palm = pointOnPart(workingArm, caseArm == HumanoidArm.RIGHT ? palmX : -palmX,
                .60F, -.16F);
        Vector3f mouth = pointOnPart(model.head, 0.0F, -.06F, -.28F);
        Vector3f tablet = palm.lerp(mouth, frame.swallow());
        pose.pushPose();
        pose.translate(tablet.x, tablet.y, tablet.z);
        float scale = .65F * frame.tabletScale();
        pose.scale(scale, scale, scale);
        TabletVisual.render(pose, buffer, light);
        pose.popPose();
    }

    private static Vector3f pointOnPart(ModelPart part, float x, float y, float z) {
        PoseStack local = new PoseStack();
        part.translateAndRotate(local);
        return local.last().pose().transformPosition(new Vector3f(x, y, z));
    }
}
