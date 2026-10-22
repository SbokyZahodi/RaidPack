package com.example.examplemod.client.menu;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;

/** Small authored set, independent of saves, registries of world entities, chunk loading and server ticks. */
final class MenuSceneMesh {
    private final BufferBuilder builder;
    private final Map<String, TextureAtlasSprite> sprites = new HashMap<>();

    MenuSceneMesh(BufferBuilder builder) {
        this.builder = builder;
    }

    void courtyard() {
        builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL);
        // Tile atlas sprites in geometry: repeating atlas UVs would sample neighbouring blocks.
        plane(-36, 0, 15, 72, 0, 0, 0, 0, -84, 0, 1, 0, "stone", 0x8C9698);
        roofBuilding(MenuSceneLayout.WAREHOUSE, "bricks", 0x9A8978);
        roofBuilding(MenuSceneLayout.WORKSHOP, "stone_bricks", 0x9DA79D);
        roofBuilding(MenuSceneLayout.CONTAINER, "green_terracotta", 0x8E9B8B);

        // Recess-like dark panels sit just outside the solid walls. All frames are physically attached.
        for (int z = -43; z <= -3; z += 6) {
            box(-10.01F, 1.9F, z, .10F, 1.4F, 3.1F, "deepslate_tiles", 0x89918B);
            box(-9.9F, 2, z + .10F, .025F, 1.2F, 2.9F, "black_concrete", 0x667A79);
            box(-9.86F, 2, z + 1.50F, .06F, 1.2F, .065F, "iron_block", 0x71827E);
        }
        box(-9.9F, 0, -17.5F, .10F, 3.5F, 4, "gray_concrete", 0x58605A);
        for (float z = -17.5F; z < -13.5F; z += .4F)
            box(-9.78F, .12F, z, .05F, 3.25F, .045F, "iron_block", 0x626C65);
        for (int x = -5; x < 19; x += 5) {
            box(x, 2, -31.98F, 3.1F, 1.35F, .10F, "deepslate_tiles", 0x7D8B85);
            box(x + .1F, 2.1F, -31.86F, 2.9F, 1.15F, .025F, "black_concrete", 0x71817D);
            box(x + 1.5F, 2.1F, -31.81F, .06F, 1.15F, .055F, "iron_block", 0x7A8780);
        }
        box(5, 0, -31.78F, 3.6F, 3.6F, .18F, "gray_concrete", 0x555C55);
        box(5.2F, .08F, -31.55F, 3.2F, 3.3F, .04F, "black_concrete", 0x535E56);
        box(4.8F, 3.8F, -31.5F, 4, .16F, .2F, "iron_block", 0x6C7268);
        box(6.2F, 3.65F, -31.48F, 1.2F, .12F, .12F, "yellow_concrete", 0xFFDB91);

        // Corrugations and end doors identify the shipping container without a new block/entity type.
        for (float z = -19.7F; z < -8; z += .55F)
            box(11.95F, .15F, z, .08F, 2.5F, .06F, "green_terracotta", 0x717F71);
        box(12.12F, .12F, -7.98F, 5.76F, 2.5F, .06F, "green_terracotta", 0x6F7E70);
        box(14.94F, .12F, -7.88F, .10F, 2.5F, .08F, "iron_block", 0x8A9388);

        MenuSceneLayout.Roof canopy = MenuSceneLayout.CANOPY;
        box(canopy.minX(), canopy.height() - .24F, canopy.minZ(),
                canopy.maxX() - canopy.minX(), .24F, canopy.maxZ() - canopy.minZ(), "stone", 0x90958D);
        for (float x : new float[]{-8.4F, 8.5F}) {
            for (float z : new float[]{3.4F, 12.2F}) {
                box(x, 0, z, .22F, 3.6F, .22F, "dark_oak_log", 0x67665A);
                box(x - .08F, 0, z - .08F, .38F, .10F, .38F, "stone", 0x737A74);
            }
        }
        box(-8.5F, 3.35F, 3.24F, 17.3F, .22F, .30F, "iron_block", 0x626C66);
        box(-8.5F, 3.35F, 11.9F, 17.3F, .22F, .30F, "iron_block", 0x626C66);

        // Freight and curb leave a clear central route through the yard.
        box(-8.7F, 0, -28, 1.1F, 1.1F, 1.1F, "spruce_planks", 0xA39A7B);
        box(-8.6F, 1.1F, -27.9F, .9F, .8F, .9F, "spruce_planks", 0x92896D);
        box(-8.7F, 0, -26.6F, 1.1F, .8F, 1.1F, "spruce_planks", 0x958D73);
        box(19.5F, 0, -9, .9F, 1.2F, .9F, "gray_terracotta", 0x81867C);
        box(-10, 0, -48, .5F, .16F, 50, "stone_bricks", 0x8D968B);
        box(23, 0, -42, .5F, .14F, 52, "stone_bricks", 0x8D968B);
        for (int z = -40; z < 8; z += 4) {
            box(24, 0, z, .10F, 2.2F, .10F, "iron_block", 0x778477);
            box(24, .8F, z, .08F, .06F, 4, "iron_block", 0x7A8779);
            box(24, 1.6F, z, .08F, .06F, 4, "iron_block", 0x7A8779);
        }
        Random random = new Random(20261019L);
        for (int tree = 0; tree < 42; tree++) {
            float x = -34 + random.nextFloat() * 68;
            float z = -51 - random.nextFloat() * 15;
            spruce(x, z, 7 + random.nextFloat() * 6);
        }
        for (int tree = 0; tree < 10; tree++)
            spruce(28 + random.nextFloat() * 5, -40 + tree * 4, 7 + random.nextFloat() * 4);
    }

    private void roofBuilding(MenuSceneLayout.Roof roof, String texture, int tint) {
        float width = roof.maxX() - roof.minX(), length = roof.maxZ() - roof.minZ();
        box(roof.minX(), 0, roof.minZ(), width, roof.height() - .25F, length, texture, tint);
        box(roof.minX(), roof.height() - .25F, roof.minZ(),
                width, .25F, length, "deepslate_tiles", 0x7B847C);
        box(roof.minX(), 0, roof.minZ(), width, .42F, length, "stone_bricks", 0x6B786E);
    }

    private void spruce(float x, float z, float height) {
        // minecraft:spruce_wood uses spruce_log's bark on ALL six faces; never use the end-grain sprite.
        box(x - .20F, 0, z - .20F, .4F, height * .86F, .4F, "spruce_log", 0x8C8B76);
        for (int tier = 0; tier < 5; tier++) {
            float bottom = height * (.20F + tier * .145F);
            float radius = height * (.22F - tier * .033F);
            float top = Math.min(height, bottom + height * .32F);
            for (int side = 0; side < 8; side++) {
                double a = side * Math.PI / 4, b = (side + 1) * Math.PI / 4;
                float ax = (float) Math.cos(a), az = (float) Math.sin(a);
                float bx = (float) Math.cos(b), bz = (float) Math.sin(b);
                TextureAtlasSprite sprite = sprite("spruce_leaves");
                vertex(x + ax * radius, bottom, z + az * radius, sprite.getU0(), sprite.getV1(), 0x788775, 255, ax, .4F, az);
                vertex(x + bx * radius, bottom, z + bz * radius, sprite.getU1(), sprite.getV1(), 0x788775, 255, bx, .4F, bz);
                vertex(x, top, z, sprite.getU1(), sprite.getV0(), 0x788775, 255, bx, .4F, bz);
                vertex(x, top, z, sprite.getU0(), sprite.getV0(), 0x788775, 255, ax, .4F, az);
            }
        }
    }

    private void box(float x, float y, float z, float w, float h, float d, String material, int color) {
        plane(x, y + h, z, w, 0, 0, 0, 0, d, 0, 1, 0, material, color);
        plane(x, y, z + d, w, 0, 0, 0, 0, -d, 0, -1, 0, material, color);
        plane(x, y, z, w, 0, 0, 0, h, 0, 0, 0, -1, material, color);
        plane(x + w, y, z + d, -w, 0, 0, 0, h, 0, 0, 0, 1, material, color);
        plane(x, y, z + d, 0, 0, -d, 0, h, 0, -1, 0, 0, material, color);
        plane(x + w, y, z, 0, 0, d, 0, h, 0, 1, 0, 0, material, color);
    }

    private void plane(float x, float y, float z, float ux, float uy, float uz, float vx, float vy, float vz,
                       float nx, float ny, float nz, String material, int color) {
        int columns = Math.max(1, (int) Math.ceil(Math.sqrt(ux * ux + uy * uy + uz * uz)));
        int rows = Math.max(1, (int) Math.ceil(Math.sqrt(vx * vx + vy * vy + vz * vz)));
        TextureAtlasSprite sprite = sprite(material);
        for (int row = 0; row < rows; row++) {
            for (int col = 0; col < columns; col++) {
                float u = col / (float) columns, v = row / (float) rows;
                float a = x + ux * u + vx * v, b = y + uy * u + vy * v, c = z + uz * u + vz * v;
                float dux = ux / columns, duy = uy / columns, duz = uz / columns;
                float dvx = vx / rows, dvy = vy / rows, dvz = vz / rows;
                vertex(a, b, c, sprite.getU0(), sprite.getV1(), color, 255, nx, ny, nz);
                vertex(a + dux, b + duy, c + duz, sprite.getU1(), sprite.getV1(), color, 255, nx, ny, nz);
                vertex(a + dux + dvx, b + duy + dvy, c + duz + dvz, sprite.getU1(), sprite.getV0(), color, 255, nx, ny, nz);
                vertex(a + dvx, b + dvy, c + dvz, sprite.getU0(), sprite.getV0(), color, 255, nx, ny, nz);
            }
        }
    }

    void puddles() {
        builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL);
        Random random = new Random(741L);
        for (int patch = 0; patch < 32; patch++) {
            float x = -8 + random.nextFloat() * 29, z = -30 + random.nextFloat() * 31;
            if (MenuSceneLayout.roofAt(x, z) > 0) continue;
            float rx = .4F + random.nextFloat() * 1.4F, rz = .3F + random.nextFloat();
            for (int side = 0; side < 16; side++) {
                double a = side * Math.PI / 8, b = (side + 1) * Math.PI / 8;
                raw(x, .012F, z, .5F, .5F, 0xA2ADB0, 180);
                raw(x + (float) Math.cos(a) * rx, .012F, z + (float) Math.sin(a) * rz, 0, 0, 0xA2ADB0, 0);
                raw(x + (float) Math.cos(b) * rx, .012F, z + (float) Math.sin(b) * rz, 1, 0, 0xA2ADB0, 0);
                raw(x, .012F, z, .5F, .5F, 0xA2ADB0, 180);
            }
        }
    }

    void weather(double seconds) {
        builder.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL);
        // Far-to-near strips, depth tested against buildings, posts, trees and the canopy.
        Random random = new Random(42819L);
        for (int drop = 0; drop < 1450; drop++) {
            float z = -60 + drop / 1450F * 72;
            float x = -32 + random.nextFloat() * 64, phase = random.nextFloat();
            float speed = 9 + random.nextFloat() * 6, length = .18F + random.nextFloat() * .3F;
            float y = MenuSceneLayout.rainTip(x, z, seconds, phase, speed);
            streak(x, y, z, length, .008F + random.nextFloat() * .008F, 0xB9C8CB, 95);
        }
        // Individual drips leave the canopy's front edge, outside its covered footprint.
        for (int drip = 0; drip < 46; drip++) {
            float x = -8.7F + drip * .4F;
            float y = .03F + 3.5F * (float) MenuSceneLayout.wrap(drip * .6180339 - seconds * 1.7);
            streak(x, y, 2.95F, .13F, .011F, 0xC7D0CD, 135);
        }
        for (int splash = 0; splash < 90; splash++) {
            float x = -9 + random.nextFloat() * 31, z = -30 + random.nextFloat() * 33;
            if (MenuSceneLayout.roofAt(x, z) > 0) continue;
            float phase = (float) MenuSceneLayout.wrap(seconds * 1.4 + splash * .6180339);
            float r = .015F + phase * .16F;
            int alpha = (int) (65 * (1 - phase));
            for (int side = 0; side < 8; side++) {
                double a = side * Math.PI / 4, b = (side + 1) * Math.PI / 4;
                raw(x + (float) Math.cos(a) * r, .025F, z + (float) Math.sin(a) * r, 0, 0, 0xCDD4CC, alpha);
                raw(x + (float) Math.cos(b) * r, .025F, z + (float) Math.sin(b) * r, 1, 0, 0xCDD4CC, alpha);
                raw(x + (float) Math.cos(b) * (r + .012F), .025F, z + (float) Math.sin(b) * (r + .012F), 1, 1, 0xCDD4CC, alpha);
                raw(x + (float) Math.cos(a) * (r + .012F), .025F, z + (float) Math.sin(a) * (r + .012F), 0, 1, 0xCDD4CC, alpha);
            }
        }
    }

    private void streak(float x, float y, float z, float length, float halfWidth, int tint, int alpha) {
        raw(x - halfWidth, y, z, 0, 0, tint, 0);
        raw(x + halfWidth, y, z, 1, 0, tint, 0);
        raw(x + halfWidth + .08F, y + length, z + .025F, 1, 1, tint, alpha);
        raw(x - halfWidth + .08F, y + length, z + .025F, 0, 1, tint, alpha);
    }

    private TextureAtlasSprite sprite(String name) {
        return sprites.computeIfAbsent(name, key -> Minecraft.getInstance().getTextureAtlas(TextureAtlas.LOCATION_BLOCKS)
                .apply(new ResourceLocation("minecraft", "block/" + key)));
    }

    private void raw(float x, float y, float z, float u, float v, int color, int alpha) {
        vertex(x, y, z, u, v, color, alpha, 0, 1, 0);
    }

    private void vertex(float x, float y, float z, float u, float v, int color, int alpha, float nx, float ny, float nz) {
        builder.vertex(x, y, z).uv(u, v).color((color >> 16) & 255, (color >> 8) & 255, color & 255, alpha)
                .normal(nx, ny, nz).endVertex();
    }

}
