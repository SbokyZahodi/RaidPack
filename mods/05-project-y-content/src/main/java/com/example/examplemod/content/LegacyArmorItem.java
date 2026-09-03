package com.example.examplemod.content;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.client.model.LegacyArmorModel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.client.extensions.common.IClientItemExtensions;

import java.util.function.Consumer;

/** Wearable chest item backed by one OFT Legacy OBJ armor model. */
public final class LegacyArmorItem extends ArmorItem {
    private final LegacyArmorDefinition definition;

    public LegacyArmorItem(LegacyArmorDefinition definition) {
        super(LegacyArmorMaterial.INSTANCE, Type.CHESTPLATE, new Item.Properties().stacksTo(1));
        this.definition = definition;
    }

    public LegacyArmorDefinition definition() {
        return definition;
    }

    @Override
    public String getArmorTexture(ItemStack stack, Entity entity, EquipmentSlot slot, String type) {
        return ExampleMod.MODID + ":" + definition.textureResourcePath();
    }

    @Override
    public void initializeClient(Consumer<IClientItemExtensions> consumer) {
        consumer.accept(new IClientItemExtensions() {
            // Item invokes initializeClient from its constructor, before the
            // subclass fields have been assigned. Create the model lazily on
            // the first render instead of dereferencing definition here.
            private LegacyArmorModel model;

            @Override
            public net.minecraft.client.model.Model getGenericArmorModel(
                    net.minecraft.world.entity.LivingEntity entity,
                    ItemStack stack,
                    EquipmentSlot slot,
                    net.minecraft.client.model.HumanoidModel<?> baseModel) {
                if (model == null) {
                    model = new LegacyArmorModel(definition.id(), definition.modelResourcePath());
                }
                model.setPoseSource(baseModel);
                return model;
            }
        });
    }
}
