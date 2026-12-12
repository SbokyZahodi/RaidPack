package com.raidpack.builder.compat;

import com.google.gson.*;
import net.minecraft.network.chat.Component;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraftforge.registries.ForgeRegistries;
import java.util.*;

/** Optional FramedBlocks 9.x integration; no client classes or arbitrary block-entity NBT. */
public final class FramedBlocksCompat {
    private static final Map<String, String> SHAPES = Map.of(
            "framed_cube", "Основа корпуса и бронеплиты",
            "framed_slope", "Наклон капота, лобовая и кормовая броня",
            "framed_corner_slope", "Скос угла корпуса",
            "framed_half_slope", "Плавный переход и низкий скос",
            "framed_slab", "Тонкая крыша, днище и горизонтальная обшивка",
            "framed_panel", "Вертикальная тонкая обшивка",
            "framed_prism", "Клиновидный профиль",
            "framed_corner_pillar", "Узкий угловой элемент");
    public static final Set<String> MATERIALS;
    static {
        Set<String> materials = new TreeSet<>(List.of("minecraft:iron_block", "minecraft:stone", "minecraft:smooth_stone", "minecraft:cobblestone"));
        for (String color : List.of("white","orange","magenta","light_blue","yellow","lime","pink","gray","light_gray","cyan","purple","blue","brown","green","red","black")) materials.add("minecraft:" + color + "_concrete");
        MATERIALS = Collections.unmodifiableSet(materials);
    }
    private FramedBlocksCompat() { }
    private static String tr(String key, Object... args) {
        return Component.translatable(key, args).getString();
    }
    public static boolean editableExisting(ServerLevel level, BlockPos pos) {
        var entity = level.getBlockEntity(pos);
        ResourceLocation id = ForgeRegistries.BLOCKS.getKey(level.getBlockState(pos).getBlock());
        return id != null && id.getNamespace().equals("framedblocks") && SHAPES.containsKey(id.getPath())
                && entity != null && entity.getClass().getName().equals("xfacthd.framedblocks.api.block.FramedBlockEntity");
    }
    public static Set<String> ids() {
        Set<String> result = new TreeSet<>();
        for (String shape : SHAPES.keySet()) {
            String id = "framedblocks:" + shape;
            if (ForgeRegistries.BLOCKS.containsKey(new ResourceLocation(id))) result.add(id);
        }
        return result;
    }
    public static JsonObject catalog() {
        JsonObject result = new JsonObject(); JsonArray shapes = new JsonArray(), materials = new JsonArray();
        for (String id : ids()) { JsonObject shape = new JsonObject(); shape.addProperty("id", id); shape.addProperty("purpose", SHAPES.get(id.substring(id.indexOf(':') + 1))); shapes.add(shape); }
        MATERIALS.forEach(materials::add); result.add("shapes", shapes); result.add("materials", materials);
        result.addProperty("placement", "camo is one material ID. Use variants from runtime geometry; solid/glowing/skylight are derived and must be omitted. Single-material shapes only.");
        return result;
    }
    public static void validate(String shape, String material) {
        if (!ids().contains(shape)) throw new IllegalArgumentException(tr("g3.framed.camo_shape_only"));
        if (!MATERIALS.contains(material) || !ForgeRegistries.BLOCKS.containsKey(new ResourceLocation(material)))
            throw new IllegalArgumentException(tr("g3.framed.choose_camo", material));
    }
    public static void apply(ServerLevel level, BlockPos pos, String material) {
        try {
            var entity = level.getBlockEntity(pos);
            Class<?> api = Class.forName("xfacthd.framedblocks.api.block.FramedBlockEntity");
            Class<?> containerType = Class.forName("xfacthd.framedblocks.api.camo.CamoContainer");
            if (!api.isInstance(entity)) throw new IllegalArgumentException(tr("g3.framed.no_entity", pos));
            Class<?> factory = Class.forName("xfacthd.framedblocks.common.data.camo.BlockCamoContainer$Factory");
            Object instance = factory.getConstructor().newInstance();
            var block = ForgeRegistries.BLOCKS.getValue(new ResourceLocation(material));
            Object camo = factory.getMethod("fromItem", ItemStack.class).invoke(instance, new ItemStack(block));
            api.getMethod("setCamo", containerType, boolean.class).invoke(entity, camo, false);
            entity.setChanged();
            if (!material.equals(materialAt(level, pos))) throw new IllegalArgumentException(tr("g3.framed.material_not_saved", pos));
        } catch (ReflectiveOperationException error) { throw new IllegalArgumentException(tr("g3.framed.incompatible_api", error.getClass().getSimpleName()), error); }
    }
    public static String materialAt(ServerLevel level, BlockPos pos) {
        try {
            var entity = level.getBlockEntity(pos);
            Class<?> api = Class.forName("xfacthd.framedblocks.api.block.FramedBlockEntity");
            if (!api.isInstance(entity)) return "";
            Object camo = api.getMethod("getCamo").invoke(entity);
            BlockState state = (BlockState) Class.forName("xfacthd.framedblocks.api.camo.CamoContainer").getMethod("getState").invoke(camo);
            return Objects.requireNonNull(ForgeRegistries.BLOCKS.getKey(state.getBlock())).toString();
        } catch (ReflectiveOperationException error) { return ""; }
    }
    public static boolean matchesGeometry(BlockState expected, BlockState actual) {
        if (expected.getBlock() != actual.getBlock()) return false;
        try {
            Class<?> properties = Class.forName("xfacthd.framedblocks.api.block.FramedProperties");
            Set<Object> derived = Set.of(properties.getField("SOLID").get(null), properties.getField("GLOWING").get(null), properties.getField("PROPAGATES_SKYLIGHT").get(null));
            for (Property<?> property : expected.getProperties())
                if (!derived.contains(property) && !expected.getValue(property).equals(actual.getValue(property))) return false;
            return true;
        } catch (ReflectiveOperationException error) { throw new IllegalArgumentException(tr("g3.framed.cannot_check_properties"), error); }
    }
    public static boolean derived(Property<?> property) {
        try {
            Class<?> properties = Class.forName("xfacthd.framedblocks.api.block.FramedProperties");
            for (String name : List.of("SOLID", "GLOWING", "PROPAGATES_SKYLIGHT"))
                if (properties.getField(name).get(null).equals(property)) return true;
            return false;
        } catch (ReflectiveOperationException error) { throw new IllegalArgumentException(tr("g3.framed.incompatible_properties"), error); }
    }
}
