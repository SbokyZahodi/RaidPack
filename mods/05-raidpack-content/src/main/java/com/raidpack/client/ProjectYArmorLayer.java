package com.raidpack.client;

import com.raidpack.ExampleMod;
import com.raidpack.client.model.LegacyArmorModel;
import com.raidpack.content.LegacyArmorItem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Third-person armor layer for the detached Project Y armor card. Vanilla's
 * armor layer reads the (intentionally empty) chest slot, so this layer
 * renders the same {@link LegacyArmorModel} from the client armor mirror.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class ProjectYArmorLayer
        extends RenderLayer<net.minecraft.client.player.AbstractClientPlayer,
        PlayerModel<net.minecraft.client.player.AbstractClientPlayer>> {
    private static final Map<String, ResourceLocation> TEXTURES = new ConcurrentHashMap<>();

    public ProjectYArmorLayer(RenderLayerParent<net.minecraft.client.player.AbstractClientPlayer,
            PlayerModel<net.minecraft.client.player.AbstractClientPlayer>> parent) {
        super(parent);
    }

    @SubscribeEvent
    public static void onAddLayers(EntityRenderersEvent.AddLayers event) {
        for (String skin : event.getSkins()) {
            EntityRenderer<?> renderer = event.getSkin(skin);
            if (renderer instanceof net.minecraft.client.renderer.entity.player.PlayerRenderer playerRenderer) {
                playerRenderer.addLayer(new ProjectYArmorLayer(playerRenderer));
            }
        }
    }

    @Override
    public void render(PoseStack poseStack, MultiBufferSource buffer, int packedLight,
                       net.minecraft.client.player.AbstractClientPlayer player,
                       float limbSwing, float limbSwingAmount,
                       float partialTick, float ageInTicks,
                       float netHeadYaw, float headPitch) {
        if (player.isInvisible()) {
            return;
        }
        // The authored armor mesh is invisible at shadow-map resolution and its
        // per-frame re-emission in the shadow pass is costly.
        if (com.raidpack.compat.oculus.ShadowPassState.active()) {
            return;
        }
        boolean npc = NpcRenderContext.active();
        ItemStack armor = npc ? player.getItemBySlot(EquipmentSlot.CHEST) : ProjectYArmorClient.armorFor(player);
        if (!(armor.getItem() instanceof LegacyArmorItem armorItem)) {
            return;
        }
        LegacyArmorModel model = ArmorPlayerSkin.model(armorItem);
        var breathing = armorItem.definition().profile().breathing();
        ArmorPlayerSkin.renderHands(poseStack, buffer, packedLight, player, getParentModel(), model);
        boolean localFirstPerson = !npc
                && player == Minecraft.getInstance().getCameraEntity()
                && Minecraft.getInstance().options.getCameraType().isFirstPerson();
        boolean allowHead = !localFirstPerson
                && !com.raidpack.client.anim.FirstPersonArticulatedBridge.isFpmBodyPass();
        if (allowHead) {
            ArmorPlayerSkin.renderHead(poseStack, buffer, packedLight, player, getParentModel(), model, breathing);
        }
        if (npc) return; // TaCZ's equipped armor layer draws the suit.
        // Heavy servo/hose geometry is pointless far away; drop it for LOD.
        model.setDetailGroupsEnabled(player.getEyePosition().distanceToSqr(
                Minecraft.getInstance().gameRenderer.getMainCamera().getPosition())
                <= LegacyArmorModel.DETAIL_DISTANCE_SQR);
        model.setPoseSource(getParentModel());
        ResourceLocation texture = TEXTURES.computeIfAbsent(armorItem.definition().id(),
                id -> new ResourceLocation(ExampleMod.MODID,
                        armorItem.definition().textureResourcePath()));
        if (PlayerDeathClient.isBloodied(player)) {
            texture = PlayerDeathBloodTextures.armorTexture(texture, PlayerDeathClient.bloodVariant());
        }
        VertexConsumer consumer = buffer.getBuffer(RenderType.armorCutoutNoCull(texture));
        model.renderToBuffer(poseStack, consumer, packedLight, OverlayTexture.NO_OVERLAY,
                1.0F, 1.0F, 1.0F, 1.0F);
        if (PlayerDeathClient.isBloodied(player)) {
            ResourceLocation bloodOverlay = PlayerDeathBloodTextures.skinOverlay(PlayerDeathClient.bloodVariant());
            ArmorPlayerSkin.renderHandsOverlay(poseStack, buffer, packedLight, getParentModel(), model,
                    bloodOverlay, getParentModel().leftArm.getInitialPose().y > 2.0F);
            if (allowHead) {
                ArmorPlayerSkin.renderHeadOverlay(poseStack, buffer, packedLight, getParentModel(), model,
                        breathing, bloodOverlay);
            }
        }
    }
}
