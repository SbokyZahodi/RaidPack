package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.client.model.LegacyArmorModel;
import com.example.examplemod.client.model.ArmorSkinHand;
import com.example.examplemod.content.LegacyArmorDefinition;
import com.example.examplemod.content.LegacyArmorItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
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
        ItemStack chestStack = com.example.examplemod.client.ProjectYArmorClient.getArmor();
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
        renderSkinHand(event, model);
        model.renderFirstPersonArm(
                event.getPoseStack(),
                event.getMultiBufferSource().getBuffer(RenderType.armorCutoutNoCull(texture)),
                event.getPackedLight(),
                event.getArm());
        com.example.examplemod.client.watch.WristwatchRenderer.renderArmorArm(event, model);
        // Both layers have been drawn here; suppress the vanilla arm/sleeve
        // and its separate watch attachment.
        event.setCanceled(true);
    }

    private static void renderSkinHand(RenderArmEvent event, LegacyArmorModel armor) {
        if (event.getPlayer().isInvisible()) {
            return;
        }
        // The full skin cube can protrude through tapered sleeves and gloves.
        // Keep only the uncovered hand below the actual expanded mesh's cuff.
        // Both meshes use neutral player space, without PlayerRenderer's idle pose.
        ModelPart skin = SKIN_MODELS.computeIfAbsent(event.getPlayer().getModelName(), name ->
                Minecraft.getInstance().getEntityModels().bakeLayer(
                        "slim".equals(name) ? ModelLayers.PLAYER_SLIM : ModelLayers.PLAYER));
        ModelPart arm = skin.getChild(event.getArm() == HumanoidArm.RIGHT ? "right_arm" : "left_arm");
        float cuffY = armor.firstPersonSkinStart(event.getArm());
        ArmorSkinHand hand = SKIN_HANDS.computeIfAbsent(
                new SkinHandKey(event.getPlayer().getModelName(), event.getArm(), cuffY),
                ignored -> ArmorSkinHand.bake(arm, cuffY));
        hand.render(event.getPoseStack(), event.getMultiBufferSource().getBuffer(
                        RenderType.entitySolid(event.getPlayer().getSkinTextureLocation())),
                event.getPackedLight());
    }

    private record SkinHandKey(String model, HumanoidArm arm, float cuffY) { }
}
