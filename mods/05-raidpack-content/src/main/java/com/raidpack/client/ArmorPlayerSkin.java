package com.raidpack.client;

import com.raidpack.ExampleMod;
import com.raidpack.armor.ArmorProfile;
import com.raidpack.client.model.ArmorSkinHand;
import com.raidpack.client.model.ArmorSkinHead;
import com.raidpack.client.model.ArmorSleeveCuff;
import com.raidpack.client.model.LegacyArmorModel;
import com.raidpack.content.LegacyArmorDefinition;
import com.raidpack.content.LegacyArmorItem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

/** Removes only skin parts replaced by the worn suit, retaining exposed hands. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class ArmorPlayerSkin {
    private static final Map<String, LegacyArmorModel> MODELS = new ConcurrentHashMap<>();
    private static final Map<HandKey, ArmorSkinHand> HANDS = new ConcurrentHashMap<>();
    private static volatile ArmorSkinHead HEAD;
    private static final Map<PlayerModel<?>, Visibility> VISIBILITY = new IdentityHashMap<>();
    private static final Set<PlayerRenderer> NPC_HAND_LAYERS = Collections.newSetFromMap(new WeakHashMap<>());

    private ArmorPlayerSkin() { }

    public static LegacyArmorModel model(LegacyArmorItem item) {
        return model(item.definition());
    }

    public static LegacyArmorModel model(LegacyArmorDefinition definition) {
        return MODELS.computeIfAbsent(definition.id(), id -> new LegacyArmorModel(id, definition.modelResourcePath()));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void beforePlayer(RenderPlayerEvent.Pre event) {
        if (event.isCanceled() || event.getEntity().isInvisible() || event.getEntity().isSpectator()
                || com.raidpack.compat.oculus.ShadowPassState.active()) return;
        boolean npc = NpcRenderContext.active();
        var stack = npc ? event.getEntity().getItemBySlot(EquipmentSlot.CHEST)
                : ProjectYArmorClient.armorFor(event.getEntity());
        if (!(stack.getItem() instanceof LegacyArmorItem item)) return;
        PlayerRenderer renderer = event.getRenderer();
        // TaCZ constructs its own PlayerRenderers, outside Forge's AddLayers event.
        if (npc && NPC_HAND_LAYERS.add(renderer)) renderer.addLayer(new ProjectYArmorLayer(renderer));
        hideCovered(renderer.getModel(), model(item), item.definition().profile().breathing());
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void afterPlayer(RenderPlayerEvent.Post event) {
        Visibility visibility = VISIBILITY.get(event.getRenderer().getModel());
        if (visibility != null) visibility.close();
    }

    public static Visibility hideCovered(PlayerModel<?> player, LegacyArmorModel armor,
                                         ArmorProfile.Breathing breathing) {
        ModelPart[] parts = {player.head, player.hat, player.body, player.jacket,
                player.rightArm, player.rightSleeve, player.leftArm, player.leftSleeve,
                player.rightLeg, player.rightPants, player.leftLeg, player.leftPants};
        boolean[] previous = new boolean[parts.length];
        for (int i = 0; i < parts.length; i++) previous[i] = parts[i].visible;
        if (armor.hasBodyGroup("head")) {
            // Hide both hat and the full 8x8x8 head cube whenever the suit has headwear:
            // closed masks omit the skin face completely, while open hoods/helmets/caps
            // draw the fitted ArmorSkinHead so the skull never pokes through the mesh.
            player.head.visible = false;
            player.hat.visible = false;
        }
        if (armor.hasBodyGroup("body")) { player.body.visible = false; player.jacket.visible = false; }
        if (armor.hasFirstPersonArm(HumanoidArm.RIGHT)) { player.rightArm.visible = false; player.rightSleeve.visible = false; }
        if (armor.hasFirstPersonArm(HumanoidArm.LEFT)) { player.leftArm.visible = false; player.leftSleeve.visible = false; }
        if (armor.hasBodyGroup("leg_r")) { player.rightLeg.visible = false; player.rightPants.visible = false; }
        if (armor.hasBodyGroup("leg_l")) { player.leftLeg.visible = false; player.leftPants.visible = false; }
        Visibility visibility = new Visibility(player, parts, previous, VISIBILITY.get(player));
        VISIBILITY.put(player, visibility);
        return visibility;
    }

    /** True when the suit has open headwear that should render the fitted under-hood skin head. */
    public static boolean showsFittedHead(LegacyArmorModel armor, ArmorProfile.Breathing breathing) {
        return armor.hasBodyGroup("head")
                && breathing == ArmorProfile.Breathing.NONE
                && !armor.coversFace();
    }

    /** Called with the player's model matrix after the body pose has been set. */
    public static void renderHead(PoseStack pose, MultiBufferSource buffers, int light,
                                  AbstractClientPlayer player, PlayerModel<?> model,
                                  LegacyArmorModel armor, ArmorProfile.Breathing breathing) {
        renderHead(pose, buffers, light, model, armor, breathing, player.getSkinTextureLocation());
    }

    public static void renderHead(PoseStack pose, MultiBufferSource buffers, int light,
                                  PlayerModel<?> model, LegacyArmorModel armor,
                                  ArmorProfile.Breathing breathing, ResourceLocation texture) {
        renderHead(pose, buffers, light, model, armor, breathing, RenderType.entityCutoutNoCull(texture));
    }

    public static void renderHeadOverlay(PoseStack pose, MultiBufferSource buffers, int light,
                                         PlayerModel<?> model, LegacyArmorModel armor,
                                         ArmorProfile.Breathing breathing, ResourceLocation texture) {
        renderHead(pose, buffers, light, model, armor, breathing, RenderType.entityTranslucent(texture));
    }

    private static void renderHead(PoseStack pose, MultiBufferSource buffers, int light,
                                   PlayerModel<?> model, LegacyArmorModel armor,
                                   ArmorProfile.Breathing breathing, RenderType renderType) {
        if (!showsFittedHead(armor, breathing)) return;
        Visibility visibility = VISIBILITY.get(model);
        if (visibility == null || !visibility.wasVisible(model.head)) return;
        ArmorSkinHead head = HEAD;
        if (head == null) {
            ModelPart root = Minecraft.getInstance().getEntityModels().bakeLayer(ModelLayers.PLAYER);
            head = ArmorSkinHead.bake(root.getChild("head"));
            HEAD = head;
        }
        pose.pushPose();
        try {
            model.head.translateAndRotate(pose);
            head.render(pose, buffers.getBuffer(renderType), light);
        } finally {
            pose.popPose();
        }
    }

    /** Called with the player's model matrix after the body pose has been set. */
    public static void renderHands(PoseStack pose, MultiBufferSource buffers, int light,
                                   AbstractClientPlayer player, PlayerModel<?> model, LegacyArmorModel armor) {
        renderHands(pose, buffers, light, model, armor, player.getSkinTextureLocation(),
                model.leftArm.getInitialPose().y > 2.0F);
    }

    public static void renderHands(PoseStack pose, MultiBufferSource buffers, int light,
                                   PlayerModel<?> model, LegacyArmorModel armor, ResourceLocation texture, boolean slim) {
        renderHands(pose, buffers, light, model, armor, RenderType.entitySolid(texture), slim);
    }

    public static void renderHandsOverlay(PoseStack pose, MultiBufferSource buffers, int light,
                                          PlayerModel<?> model, LegacyArmorModel armor, ResourceLocation texture, boolean slim) {
        renderHands(pose, buffers, light, model, armor, RenderType.entityTranslucent(texture), slim);
    }

    private static void renderHands(PoseStack pose, MultiBufferSource buffers, int light,
                                    PlayerModel<?> model, LegacyArmorModel armor, RenderType renderType, boolean slim) {
        Visibility visibility = VISIBILITY.get(model);
        if (visibility == null) return;
        for (HumanoidArm side : HumanoidArm.values()) {
            if (!armor.hasFirstPersonArm(side)) continue;
            ModelPart arm = side == HumanoidArm.RIGHT ? model.rightArm : model.leftArm;
            // Spectators and other renderers may already have hidden the arm.
            if (!visibility.wasVisible(arm)) continue;
            ArmorSleeveCuff cuff = armor.handCuff(side);
            if (cuff == null) continue;
            HandKey key = new HandKey(slim, side, cuff);
            ArmorSkinHand hand = HANDS.computeIfAbsent(key, ignored -> {
                ModelPart root = Minecraft.getInstance().getEntityModels().bakeLayer(
                        key.slim() ? ModelLayers.PLAYER_SLIM : ModelLayers.PLAYER);
                return ArmorSkinHand.bake(root.getChild(side == HumanoidArm.RIGHT ? "right_arm" : "left_arm"), cuff);
            });
            pose.pushPose();
            try {
                arm.translateAndRotate(pose);
                pose.translate((side == HumanoidArm.RIGHT ? 5.0F : -5.0F) / 16.0F, -2.0F / 16.0F, 0);
                hand.render(pose, buffers.getBuffer(renderType), light);
            } finally {
                pose.popPose();
            }
        }
    }

    public static final class Visibility implements AutoCloseable {
        private final PlayerModel<?> model;
        private final ModelPart[] parts;
        private final boolean[] values;
        private final Visibility previous;

        private Visibility(PlayerModel<?> model, ModelPart[] parts, boolean[] values, Visibility previous) {
            this.model = model;
            this.parts = parts;
            this.values = values;
            this.previous = previous;
        }

        @Override public void close() {
            if (VISIBILITY.get(model) != this) return;
            for (int i = 0; i < parts.length; i++) parts[i].visible = values[i];
            if (previous == null) VISIBILITY.remove(model);
            else VISIBILITY.put(model, previous);
        }

        boolean wasVisible(ModelPart part) {
            for (int i = 0; i < parts.length; i++) if (parts[i] == part) return values[i];
            return false;
        }
    }
    private record HandKey(boolean slim, HumanoidArm side, ArmorSleeveCuff cuff) { }
}
