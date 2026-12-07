package com.example.examplemod.client.vegetation;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;

/** The active resource pack's grass-top albedo, sampled once per resource reload. */
final class GrassPalette {
    private static Integer textureColor;
    private static boolean tinted = true;
    private GrassPalette() { }
    static void clear() { textureColor = null; }
    static int albedo() { ground(0xffffff); return textureColor; }
    static int tintIndex() { return tinted ? 0 : -1; }
    static void capture(net.minecraft.client.renderer.block.model.BakedQuad quad) {
        capture(quad.getSprite());
        tinted = quad.isTinted();
    }
    static void capture(TextureAtlasSprite sprite) {
        int width = sprite.contents().width(), height = sprite.contents().height();
        int step = Math.max(1, Math.max(width, height) / 32);
        double lumSum = 0;
        long totalAlpha = 0;
        for (int x = 0; x < width; x += step) for (int y = 0; y < height; y += step) {
            int pixel = sprite.getPixelRGBA(0, x, y), alpha = pixel >>> 24;
            if (alpha == 0) continue;
            int pr = pixel & 255, pg = (pixel >> 8) & 255, pb = (pixel >> 16) & 255;
            lumSum += (0.2126 * pr + 0.7152 * pg + 0.0722 * pb) * alpha;
            totalAlpha += alpha;
        }
        if (totalAlpha == 0) { textureColor = 0x808080; return; }
        double meanLum = lumSum / totalAlpha;
        // Sample the grass-fiber half of the block texture so dark soil crevices do not pull blades into mud.
        long r = 0, g = 0, b = 0, total = 0;
        for (int x = 0; x < width; x += step) for (int y = 0; y < height; y += step) {
            int pixel = sprite.getPixelRGBA(0, x, y), alpha = pixel >>> 24;
            if (alpha == 0) continue;
            int pr = pixel & 255, pg = (pixel >> 8) & 255, pb = (pixel >> 16) & 255;
            if (0.2126 * pr + 0.7152 * pg + 0.0722 * pb + 1e-4 < meanLum) continue;
            r += pr * alpha;
            g += pg * alpha;
            b += pb * alpha;
            total += alpha;
        }
        if (total == 0) { textureColor = 0x808080; return; }
        textureColor = (int) (r / total) << 16 | (int) (g / total) << 8 | (int) (b / total);
    }
    static int ground(int biome) {
        if (textureColor == null) {
            var model = Minecraft.getInstance().getBlockRenderer().getBlockModel(Blocks.GRASS_BLOCK.defaultBlockState());
            var quads = model.getQuads(Blocks.GRASS_BLOCK.defaultBlockState(), net.minecraft.core.Direction.UP,
                    net.minecraft.util.RandomSource.create(42));
            TextureAtlasSprite sprite = quads.isEmpty() ? Minecraft.getInstance().getTextureAtlas(
                    net.minecraft.world.inventory.InventoryMenu.BLOCK_ATLAS)
                    .apply(new ResourceLocation("minecraft", "block/grass_block_top")) : quads.get(0).getSprite();
            if (quads.isEmpty()) { capture(sprite); tinted = true; }
            else capture(quads.get(0));
        }
        return GrassAppearance.tint(textureColor, tinted ? biome : 0xffffff);
    }
}
