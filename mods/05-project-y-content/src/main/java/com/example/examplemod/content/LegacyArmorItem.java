package com.example.examplemod.content;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.armor.ArmorStats;
import com.example.examplemod.client.model.LegacyArmorModel;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraftforge.client.extensions.common.IClientItemExtensions;

import javax.annotation.Nullable;
import java.util.List;
import java.util.function.Consumer;

/** Wearable chest item backed by one OFT Legacy OBJ armor model. */
public final class LegacyArmorItem extends ArmorItem {
    private final LegacyArmorDefinition definition;

    public LegacyArmorItem(LegacyArmorDefinition definition) {
        super(LegacyArmorMaterial.forDefinition(definition), Type.CHESTPLATE,
                new Item.Properties().stacksTo(1).durability(definition.stats().durability()));
        this.definition = definition;
    }

    public LegacyArmorDefinition definition() {
        return definition;
    }

    public ArmorStats stats() {
        return definition.stats();
    }

    @Override
    public String getArmorTexture(ItemStack stack, Entity entity, EquipmentSlot slot, String type) {
        return ExampleMod.MODID + ":" + definition.textureResourcePath();
    }

    /**
     * Balance readout: vanilla armor first, then the three requested axes —
     * bullets, mutant claws, and the four contamination channels.
     */
    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level,
                                List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, level, tooltip, flag);
        ArmorStats stats = definition.stats();
        tooltip.add(Component.translatable("tooltip.examplemod.armor.defense",
                stats.defense(), String.format(java.util.Locale.ROOT, "%.1f", stats.toughness()))
                .withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.examplemod.armor.bullet",
                percent(stats.bullet())).withStyle(ChatFormatting.RED));
        tooltip.add(Component.translatable("tooltip.examplemod.armor.mutant",
                percent(stats.mutant())).withStyle(ChatFormatting.YELLOW));
        tooltip.add(Component.translatable("tooltip.examplemod.armor.infection",
                percent(stats.bio()), percent(stats.thermal()),
                percent(stats.radiation()), percent(stats.psi()))
                .withStyle(ChatFormatting.GREEN));
    }

    private static String percent(float fraction) {
        return String.valueOf(Math.round(fraction * 100.0F));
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
