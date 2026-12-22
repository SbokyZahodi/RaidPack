package com.raidpack.ai.compat.tacznpcs.client;

import com.raidpack.ExampleMod;
import com.raidpack.client.ArmorPlayerSkin;
import com.raidpack.client.NpcRenderContext;
import com.raidpack.client.anim.CharacterAnimClient;
import com.raidpack.ai.ambient.NpcActivity;
import com.raidpack.compat.tacz.OculusGunBuffers;
import com.raidpack.content.LegacyArmorItem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.tacz.guns.api.item.GunTabType;
import com.tacz.guns.api.item.IGun;
import mod.cdv.tnpc.client.render.AutoGunOperatorRenderer;
import mod.cdv.tnpc.entity.AutoGunOperator;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.model.pipeline.VertexConsumerWrapper;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Delegates combat to TaCZ unchanged, and renders server-approved peaceful postures ourselves. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class AmbientNpcRenderer extends HumanoidMobRenderer<AutoGunOperator, PlayerModel<AutoGunOperator>> {
    private static final double SHADOW_FAR_SQR = 36 * 36;
    private final PlayerModel<AutoGunOperator> wide, slim;
    private final AutoGunOperatorRenderer combat;

    public AmbientNpcRenderer(EntityRendererProvider.Context context) {
        super(context, new AmbientNpcModel(context.bakeLayer(ModelLayers.PLAYER), false), .5F);
        wide = model;
        slim = new AmbientNpcModel(context.bakeLayer(ModelLayers.PLAYER_SLIM), true);
        combat = new AutoGunOperatorRenderer(context);
        addLayer(new HumanoidArmorLayer<>(this,
                new HumanoidModel<>(context.bakeLayer(ModelLayers.PLAYER_INNER_ARMOR)),
                new HumanoidModel<>(context.bakeLayer(ModelLayers.PLAYER_OUTER_ARMOR)), context.getModelManager()) {
            @Override public void render(PoseStack pose, MultiBufferSource buffers, int light,
                                         AutoGunOperator npc, float stride, float movement, float partial,
                                         float age, float yaw, float pitch) {
                // Legacy armor meshes are invisible at shadow-map resolution.
                if (com.raidpack.compat.oculus.ShadowPassState.active()) return;
                super.render(pose, buffers, light, npc, stride, movement, partial, age, yaw, pitch);
                if (!npc.isInvisible() && npc.getItemBySlot(EquipmentSlot.CHEST).getItem() instanceof LegacyArmorItem item) {
                    var armorModel = ArmorPlayerSkin.model(item);
                    ArmorPlayerSkin.renderHands(pose, buffers, light, getParentModel(), armorModel,
                            npc.getPlayerSkin(), npc.isSlim());
                    ArmorPlayerSkin.renderHead(pose, buffers, light, getParentModel(), armorModel,
                            item.definition().profile().breathing(), npc.getPlayerSkin());
                }
            }
        });
        // HumanoidMobRenderer already registers a vanilla ItemInHandLayer; remove it so
        // held TaCZ guns stay out of shadow passes and obey our LOW_READY posture check.
        layers.removeIf(ItemInHandLayer.class::isInstance);
        addLayer(new ItemInHandLayer<>(this, context.getItemInHandRenderer()) {
            @Override public void render(PoseStack pose, MultiBufferSource buffers, int light,
                                         AutoGunOperator npc, float stride, float movement, float partial,
                                         float age, float yaw, float pitch) {
                // A held gun's shadow at shadow-map resolution is a few pixels.
                if (com.raidpack.compat.oculus.ShadowPassState.active()) return;
                if (NpcActivityClient.activity(npc) == NpcActivity.LOW_READY)
                    super.render(pose, buffers, light, npc, stride, movement, partial, age, yaw, pitch);
            }
        });
        addLayer(new StowedWeaponLayer(this));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(AutoGunOperator.NPC_TYPE, AmbientNpcRenderer::new);
    }

    @Override public ResourceLocation getTextureLocation(AutoGunOperator npc) { return npc.getPlayerSkin(); }

    private static double distSqr(AutoGunOperator npc) {
        try {
            var at = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
            double dx = npc.getX() - at.x, dy = npc.getY() - at.y, dz = npc.getZ() - at.z;
            return dx * dx + dy * dy + dz * dz;
        } catch (RuntimeException ignored) {
            return 0;
        }
    }

    @Override public void render(AutoGunOperator npc, float yaw, float partial, PoseStack pose,
                                 MultiBufferSource buffers, int light) {
        if (com.raidpack.compat.oculus.ShadowPassState.active()) {
            if (distSqr(npc) > SHADOW_FAR_SQR) return;
            // In the shadow pass, draw only the base humanoid silhouette: armor and
            // held/stowed gun layers already skip shadows, so avoiding combat.render
            // keeps high-poly TaCZ guns and fake-player layers out of the shadow map.
            model = npc.isSlim() ? slim : wide;
            super.render(npc, yaw, partial, pose, buffers, light);
            return;
        }
        // TaCZ ignores the layer's supplied source and flushes the global Oculus
        // source for each gun/attachment. Keep those draws out of the world batch
        // for combat and stowed weapons alike.
        try (var npcScope = NpcRenderContext.enter(); var scope = OculusGunBuffers.beginNpcRender()) {
            // The hurt-overlay wrapper is only meaningful while the red flash is
            // active; otherwise it re-wraps every vertex consumer for nothing.
            MultiBufferSource untinted = (npc.hurtTime > 0 || npc.deathTime > 0)
                    ? type -> new NoHurtOverlayConsumer(buffers.getBuffer(type))
                    : buffers;
            renderNpc(npc, yaw, partial, pose, untinted, light);
        }
    }

    private void renderNpc(AutoGunOperator npc, float yaw, float partial, PoseStack pose,
                           MultiBufferSource buffers, int light) {
        if (!npc.isAlive() || npc.isPassenger() || npc.isInWaterOrBubble() || npc.isFallFlying()) {
            combat.render(npc, yaw, partial, pose, buffers, light);
            return;
        }
        if (CharacterAnimClient.tryRenderArticulatedNpc(npc, partial, pose, buffers, light)) {
            return;
        }
        if (NpcActivityClient.activity(npc) == NpcActivity.READY) {
            combat.render(npc, yaw, partial, pose, buffers, light);
            return;
        }
        model = npc.isSlim() ? slim : wide;
        var chest = npc.getItemBySlot(EquipmentSlot.CHEST);
        try (var coverage = !npc.isInvisible() && !com.raidpack.compat.oculus.ShadowPassState.active()
                && chest.getItem() instanceof LegacyArmorItem item
                ? ArmorPlayerSkin.hideCovered(model, ArmorPlayerSkin.model(item), item.definition().profile().breathing())
                : null) {
            super.render(npc, yaw, partial, pose, buffers, light);
        }
    }

    /** Covers peaceful models and TaCZ's fake-player combat model without changing entity timers. */
    private static final class NoHurtOverlayConsumer extends VertexConsumerWrapper {
        NoHurtOverlayConsumer(VertexConsumer parent) { super(parent); }

        @Override public VertexConsumer overlayCoords(int u, int v) {
            parent.overlayCoords(u, OverlayTexture.WHITE_OVERLAY_V);
            return this;
        }

        @Override public void vertex(float x, float y, float z, float red, float green, float blue, float alpha,
                                     float u, float v, int overlay, int light, float nx, float ny, float nz) {
            parent.vertex(x, y, z, red, green, blue, alpha, u, v,
                    OverlayTexture.pack(overlay & 0xFFFF, OverlayTexture.WHITE_OVERLAY_V), light, nx, ny, nz);
        }
    }

    private static final class StowedWeaponLayer extends RenderLayer<AutoGunOperator, PlayerModel<AutoGunOperator>> {
        StowedWeaponLayer(AmbientNpcRenderer parent) { super(parent); }

        @Override public void render(PoseStack pose, MultiBufferSource buffers, int light, AutoGunOperator npc,
                                     float stride, float movement, float partial, float age, float yaw, float pitch) {
            if (!NpcActivityClient.activity(npc).stowed() || npc.isInvisible()) return;
            // Slung weapons are invisible at shadow-map resolution.
            if (com.raidpack.compat.oculus.ShadowPassState.active()) return;
            var weapon = npc.getMainHandItem();
            if (IGun.getIGunOrNull(weapon) == null) return;
            pose.pushPose();
            getParentModel().body.translateAndRotate(pose);
            if (npc.heldGunType() == GunTabType.PISTOL) {
                pose.translate(-.29, .62, .04);
                pose.mulPose(Axis.ZP.rotationDegrees(180));
                pose.scale(.65F, .65F, .65F);
            } else {
                // TaCZ gun models extend along their local Z axis. Turn that axis
                // into the body's plane before canting the gun across the back;
                // a Z rotation alone leaves the barrel pointing through the NPC.
                pose.translate(.03, .3, .36);
                pose.mulPose(Axis.ZP.rotationDegrees(145));
                pose.mulPose(Axis.YP.rotationDegrees(180));
                pose.mulPose(Axis.XP.rotationDegrees(90));
                pose.scale(.8F, .8F, .8F);
            }
            // GROUND avoids TaCZ's hand-specific transforms/third-person animator for a slung gun.
            Minecraft.getInstance().getItemRenderer().renderStatic(npc, weapon, ItemDisplayContext.GROUND, false,
                    pose, buffers, npc.level(), light, OverlayTexture.NO_OVERLAY, npc.getId());
            pose.popPose();
        }
    }
}
