package com.raidpack.client;

import net.minecraft.client.resources.language.I18n;

import com.raidpack.armor.ArmorStats;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

/** Shared protection labels, colors and generated PNG icons for every item screen. */
public enum ProtectionVisuals {
    BULLET("g1.protection.bullet", "bullet", 0xFFFF7A5E),
    RUPTURE("g1.protection.rupture", "rupture", 0xFFE3B341),
    BIO("g1.protection.bio", "bio", 0xFF65C178),
    ANOMALY("g1.protection.anomaly", "anomaly", 0xFF20B9D5),
    THERMAL("g1.protection.thermal", "thermal", 0xFFFF7A45),
    RADIATION("g1.protection.radiation", "radiation", 0xFFF2CD45),
    PSI("g1.protection.psi", "psi", 0xFFB388FF);

    final String label;
    final ResourceLocation icon;
    final int color;

    ProtectionVisuals(String label, String icon, int color) {
        this.label = label;
        this.icon = texture(icon);
        this.color = color;
    }

    static final ResourceLocation SHIELD = texture("shield");

    private static ResourceLocation texture(String name) {
        return new ResourceLocation("raidpack", "textures/gui/protection/" + name + ".png");
    }

    public void draw(GuiGraphics graphics, int x, int y, int size) {
        drawIcon(graphics, icon, x, y, size, 1.0F);
    }

    public void draw(GuiGraphics graphics, int x, int y, int size, float alpha) {
        drawIcon(graphics, icon, x, y, size, alpha);
    }

    public void drawTinted(GuiGraphics graphics, int x, int y, int size, float r, float g, float b, float alpha) {
        drawTintedIcon(graphics, icon, x, y, size, r, g, b, alpha);
    }

    public static void drawIcon(GuiGraphics graphics, ResourceLocation icon, int x, int y, int size, float alpha) {
        drawTintedIcon(graphics, icon, x, y, size, 1.0F, 1.0F, 1.0F, alpha);
    }

    public static void drawTintedIcon(GuiGraphics graphics, ResourceLocation icon, int x, int y, int size,
                                      float r, float g, float b, float alpha) {
        // Flush Modern UI/text batches before configuring this immediate blit:
        // their RenderTypes can clear blend state when the batch ends.
        graphics.flush();
        // GUI textures otherwise use nearest sampling, which breaks the generated
        // antialiased silhouettes at small or fractional GUI scales.
        Minecraft.getInstance().getTextureManager().getTexture(icon).setFilter(true, false);
        graphics.setColor(r, g, b, alpha);
        // This GuiGraphics.blit overload does not enable blending. Filtering
        // alone cannot composite the PNG's partially transparent edge pixels.
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        try {
            graphics.blit(icon, x, y, size, size, 0.0F, 0.0F, 64, 64, 64, 64);
        } finally {
            RenderSystem.disableBlend();
            graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
        }
    }
    public String label() { return I18n.get(label); }
    public int color() { return color; }

    public float fraction(ArmorStats stats) {
        return switch (this) {
            case BULLET -> stats.bullet();
            case RUPTURE -> stats.mutant();
            case BIO -> stats.bio();
            // Unified anomaly protection: direct discharges of all anomalies and fire.
            case ANOMALY -> stats.anomalyProtection();
            case THERMAL -> stats.thermal();
            case RADIATION -> stats.radiation();
            case PSI -> stats.psi();
        };
    }
}
