package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.client.model.LegacyArmorModel;
import com.example.examplemod.content.LegacyArmorDefinition;
import com.example.examplemod.content.LegacyArmorItem;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderArmEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Replaces a visible first-person player arm with the matching OFT armor arm. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class LegacyArmorFirstPersonRenderer {
    private static final Map<String, LegacyArmorModel> MODELS = new ConcurrentHashMap<>();
    private static final Map<String, ResourceLocation> TEXTURES = new ConcurrentHashMap<>();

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
        ResourceLocation texture = TEXTURES.computeIfAbsent(definition.id(),
                id -> new ResourceLocation(ExampleMod.MODID, definition.textureResourcePath()));
        model.renderFirstPersonArm(
                event.getPoseStack(),
                event.getMultiBufferSource().getBuffer(RenderType.armorCutoutNoCull(texture)),
                event.getPackedLight(),
                event.getArm());

        // The armor mesh replaces the skin arm, preventing both surfaces from
        // occupying nearly the same depth in first person.
        event.setCanceled(true);
    }
}
