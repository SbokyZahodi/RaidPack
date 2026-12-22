package com.raidpack.client;

import com.raidpack.ExampleMod;
import com.raidpack.client.model.LegacyArmorModel;
import com.raidpack.client.model.ArmorSkinHand;
import com.raidpack.client.model.ArmorSleeveCuff;
import com.raidpack.content.LegacyArmorDefinition;
import com.raidpack.content.LegacyArmorItem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderArmEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Replaces the covered skin arm with OFT armor, retaining only an exposed hand. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class LegacyArmorFirstPersonRenderer {
    private static final Map<String, LegacyArmorModel> MODELS = new ConcurrentHashMap<>();
    private static final Map<String, ResourceLocation> TEXTURES = new ConcurrentHashMap<>();
    private static final Map<String, ModelPart> SKIN_MODELS = new ConcurrentHashMap<>();
    private static final Map<SkinHandKey, ArmorSkinHand> SKIN_HANDS = new ConcurrentHashMap<>();

    private LegacyArmorFirstPersonRenderer() {
    }

    @SubscribeEvent
    public static void onRenderArm(RenderArmEvent event) {
        ItemStack chestStack = com.raidpack.client.ProjectYArmorClient.getArmor();
        if (chestStack.isEmpty()) {
            chestStack = event.getPlayer().getItemBySlot(EquipmentSlot.CHEST);
        }
        if (!(chestStack.getItem() instanceof LegacyArmorItem armorItem)) {
            return;
        }

        LegacyArmorDefinition definition = armorItem.definition();
        LegacyArmorModel model = MODELS.computeIfAbsent(definition.id(), ignored ->
                new LegacyArmorModel(definition.id(), definition.modelResourcePath()));
        // Sleeveless vests (no arm groups in the mesh) keep the vanilla skin
        // arm; canceling it would leave the first person view with no arm at all.
        if (!model.hasFirstPersonArm(event.getArm())) {
            return;
        }
        ResourceLocation texture = TEXTURES.computeIfAbsent(definition.id(),
                id -> new ResourceLocation(ExampleMod.MODID, definition.textureResourcePath()));
        if (PlayerDeathClient.isBloodied(event.getPlayer())) {
            texture = PlayerDeathBloodTextures.armorTexture(texture, PlayerDeathClient.bloodVariant());
        }
        renderSkinHand(event.getPlayer(), event.getPoseStack(), event.getMultiBufferSource(),
                event.getPackedLight(), event.getArm(), model);
        model.renderFirstPersonArm(
                event.getPoseStack(),
                event.getMultiBufferSource().getBuffer(RenderType.armorCutoutNoCull(texture)),
                event.getPackedLight(),
                event.getArm());
        com.raidpack.client.watch.WristwatchRenderer.renderArmorArm(event, model);
        // Both layers have been drawn here; suppress the vanilla arm/sleeve
        // and its separate watch attachment.
        event.setCanceled(true);
    }

    /**
     * Renders the armored first-person arm inside the PDA's private scene.
     * The supplied pose is already in bare arm-part space (PdaDeviceGrip);
     * armor meshes use neutral player space, so the limb pivot is cancelled.
     *
     * @return false when vanilla skin arm/sleeve should be used instead
     */
    public static boolean renderPdaArm(PoseStack pose, MultiBufferSource.BufferSource buffers,
                                       int packedLight, AbstractClientPlayer player, HumanoidArm arm) {
        ItemStack chestStack = ProjectYArmorClient.getArmor();
        if (chestStack.isEmpty()) {
            chestStack = player.getItemBySlot(EquipmentSlot.CHEST);
        }
        if (!(chestStack.getItem() instanceof LegacyArmorItem armorItem)) {
            return false;
        }
        LegacyArmorDefinition definition = armorItem.definition();
        LegacyArmorModel model = MODELS.computeIfAbsent(definition.id(), ignored ->
                new LegacyArmorModel(definition.id(), definition.modelResourcePath()));
        if (!model.hasFirstPersonArm(arm)) {
            return false;
        }
        ResourceLocation texture = TEXTURES.computeIfAbsent(definition.id(),
                id -> new ResourceLocation(ExampleMod.MODID, definition.textureResourcePath()));
        if (PlayerDeathClient.isBloodied(player)) {
            texture = PlayerDeathBloodTextures.armorTexture(texture, PlayerDeathClient.bloodVariant());
        }
        pose.pushPose();
        try {
            pose.translate((arm == HumanoidArm.RIGHT ? 5.0F : -5.0F) / 16.0F, -2.0F / 16.0F, 0);
            renderSkinHand(player, pose, buffers, packedLight, arm, model);
            // Baked armor writes directly with GL; flush buffered skin and
            // device geometry first so draw order stays deterministic.
            buffers.endBatch();
            model.renderFirstPersonArm(pose, buffers,
                    RenderType.armorCutoutNoCull(texture), packedLight, arm);
        } finally {
            pose.popPose();
        }
        return true;
    }

    private static void renderSkinHand(AbstractClientPlayer player, PoseStack pose,
                                       MultiBufferSource buffers, int packedLight,
                                       HumanoidArm arm, LegacyArmorModel armor) {
        if (player.isInvisible()) {
            return;
        }
        ArmorSleeveCuff cuff = armor.handCuff(arm);
        if (cuff == null) return;
        // Both meshes use neutral player space, without PlayerRenderer's idle pose.
        ModelPart skin = SKIN_MODELS.computeIfAbsent(player.getModelName(), name ->
                Minecraft.getInstance().getEntityModels().bakeLayer(
                        "slim".equals(name) ? ModelLayers.PLAYER_SLIM : ModelLayers.PLAYER));
        ModelPart armPart = skin.getChild(arm == HumanoidArm.RIGHT ? "right_arm" : "left_arm");
        ArmorSkinHand hand = SKIN_HANDS.computeIfAbsent(
                new SkinHandKey(player.getModelName(), arm, cuff),
                ignored -> ArmorSkinHand.bake(armPart, cuff));
        hand.render(pose, buffers.getBuffer(
                        RenderType.entitySolid(player.getSkinTextureLocation())),
                packedLight);
        if (PlayerDeathClient.isBloodied(player)) {
            hand.render(pose, buffers.getBuffer(
                            RenderType.entityTranslucent(PlayerDeathBloodTextures.skinOverlay(PlayerDeathClient.bloodVariant()))),
                    packedLight);
        }
    }

    private record SkinHandKey(String model, HumanoidArm arm, ArmorSleeveCuff cuff) { }
}
