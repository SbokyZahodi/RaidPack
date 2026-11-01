package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.armor.ArmorProfile;
import com.example.examplemod.client.model.ArmorSkinHand;
import com.example.examplemod.client.model.LegacyArmorModel;
import com.example.examplemod.content.LegacyArmorItem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Removes only skin parts replaced by the worn suit, retaining exposed hands. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class ArmorPlayerSkin {
    private static final Map<String, LegacyArmorModel> MODELS = new ConcurrentHashMap<>();
    private static final Map<HandKey, ArmorSkinHand> HANDS = new ConcurrentHashMap<>();
    private static final Map<PlayerModel<?>, Visibility> VISIBILITY = new java.util.IdentityHashMap<>();

    private ArmorPlayerSkin() { }

    public static LegacyArmorModel model(LegacyArmorItem item) {
        return MODELS.computeIfAbsent(item.definition().id(), id ->
                new LegacyArmorModel(id, item.definition().modelResourcePath()));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void beforePlayer(RenderPlayerEvent.Pre event) {
        if (event.isCanceled() || event.getEntity().isInvisible()
                || com.example.examplemod.compat.oculus.ShadowPassState.active()) return;
        if (!(ProjectYArmorClient.armorFor(event.getEntity()).getItem() instanceof LegacyArmorItem item)) return;
        PlayerModel<?> player = event.getRenderer().getModel();
        VISIBILITY.put(player, hideCovered(player, model(item), item.definition().profile().breathing()));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void afterPlayer(RenderPlayerEvent.Post event) {
        Visibility visibility = VISIBILITY.remove(event.getRenderer().getModel());
        if (visibility != null) visibility.restore();
    }

    public static Visibility hideCovered(PlayerModel<?> player, LegacyArmorModel armor,
                                         ArmorProfile.Breathing breathing) {
        ModelPart[] parts = {player.head, player.hat, player.body, player.jacket,
                player.rightArm, player.rightSleeve, player.leftArm, player.leftSleeve,
                player.rightLeg, player.rightPants, player.leftLeg, player.leftPants};
        boolean[] previous = new boolean[parts.length];
        for (int i = 0; i < parts.length; i++) previous[i] = parts[i].visible;
        if (armor.hasBodyGroup("head")) {
            player.hat.visible = false;
            if (breathing != ArmorProfile.Breathing.NONE) player.head.visible = false;
        }
        if (armor.hasBodyGroup("body")) { player.body.visible = false; player.jacket.visible = false; }
        if (armor.hasFirstPersonArm(HumanoidArm.RIGHT)) { player.rightArm.visible = false; player.rightSleeve.visible = false; }
        if (armor.hasFirstPersonArm(HumanoidArm.LEFT)) { player.leftArm.visible = false; player.leftSleeve.visible = false; }
        if (armor.hasBodyGroup("leg_r")) { player.rightLeg.visible = false; player.rightPants.visible = false; }
        if (armor.hasBodyGroup("leg_l")) { player.leftLeg.visible = false; player.leftPants.visible = false; }
        return new Visibility(parts, previous);
    }

    /** Called with the player's model matrix after the body pose has been set. */
    public static void renderHands(PoseStack pose, MultiBufferSource buffers, int light,
                                   AbstractClientPlayer player, PlayerModel<?> model, LegacyArmorModel armor) {
        for (HumanoidArm side : HumanoidArm.values()) {
            if (!armor.hasFirstPersonArm(side)) continue;
            ModelPart arm = side == HumanoidArm.RIGHT ? model.rightArm : model.leftArm;
            // Spectators and other renderers may already have hidden the arm.
            Visibility visibility = VISIBILITY.get(model);
            if (visibility == null || !visibility.wasVisible(arm)) continue;
            float cuff = armor.firstPersonSkinStart(side);
            HandKey key = new HandKey(player.getModelName(), side, cuff);
            ArmorSkinHand hand = HANDS.computeIfAbsent(key, ignored -> {
                ModelPart root = Minecraft.getInstance().getEntityModels().bakeLayer(
                        "slim".equals(key.model()) ? ModelLayers.PLAYER_SLIM : ModelLayers.PLAYER);
                return ArmorSkinHand.bake(root.getChild(side == HumanoidArm.RIGHT ? "right_arm" : "left_arm"), cuff);
            });
            pose.pushPose();
            arm.translateAndRotate(pose);
            pose.translate((side == HumanoidArm.RIGHT ? 5.0F : -5.0F) / 16.0F, -2.0F / 16.0F, 0);
            hand.render(pose, buffers.getBuffer(RenderType.entitySolid(player.getSkinTextureLocation())), light);
            pose.popPose();
        }
    }

    public record Visibility(ModelPart[] parts, boolean[] values) {
        public void restore() { for (int i = 0; i < parts.length; i++) parts[i].visible = values[i]; }
        boolean wasVisible(ModelPart part) {
            for (int i = 0; i < parts.length; i++) if (parts[i] == part) return values[i];
            return false;
        }
    }
    private record HandKey(String model, HumanoidArm side, float cuff) { }
}
