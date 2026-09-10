package net.minecraftforge.fml.earlydisplay;

/**
 * Project Y branding inside Forge's early loading window.
 *
 * <p>Installed by the {@code project-y-early-agent} javaagent, which runs
 * before Forge's own early-display classes load (a mod coremod can never do
 * this: the early window renders before coremods are discovered). This class
 * lives in Forge's package so it can use the package-private rendering
 * primitives; at runtime it shares the application classloader with the real
 * early-display classes, before any module layers exist.</p>
 */
public final class ProjectYBrand {
    /** Inscription drawn in the top-left corner of the Forge loading screen. */
    public static final String BRAND_TEXT = "PROJECT Y // THE ZONE";

    private ProjectYBrand() {
    }

    /** Replacement for the anvil element: renders nothing. */
    public static RenderElement empty(SimpleFont font) {
        return new RenderElement(() -> (bb, ctx, frame) -> {
        });
    }

    /** Replacement for the log overlay: vanilla messages plus our inscription. */
    public static RenderElement logWithBrand(SimpleFont font) {
        return new RenderElement(() -> (bb, ctx, frame) -> {
            RenderElement.startupLogMessages(bb, font, ctx);
            drawBrand(bb, font, ctx);
        });
    }

    private static void drawBrand(SimpleBufferBuilder bb, SimpleFont font,
            RenderElement.DisplayContext ctx) {
        int colour = ctx.colourScheme().foreground().packedint(RenderElement.globalAlpha);
        ctx.elementShader().updateTextureUniform(font.textureNumber());
        ctx.elementShader().updateRenderTypeUniform(ElementShader.RenderType.FONT);
        bb.begin(SimpleBufferBuilder.Format.POS_TEX_COLOR, SimpleBufferBuilder.Mode.QUADS);
        int scale = ctx.scale();
        font.generateVerticesForTexts(10 * scale, 10 * scale + font.lineSpacing(), bb,
                new SimpleFont.DisplayText(BRAND_TEXT, colour));
        bb.draw();
    }
}
