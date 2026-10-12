package net.minecraftforge.fml.earlydisplay;

/** Compile-only stub mirroring the real Forge 47.4.10 signatures. Never bundled. */
public class ElementShader {
    public enum RenderType {
        TEXTURE,
        FONT,
        BAR
    }

    public void updateTextureUniform(int texture) {
        throw new UnsupportedOperationException("compile-only stub");
    }

    public void updateScreenSizeUniform(int width, int height) {
        throw new UnsupportedOperationException("compile-only stub");
    }

    public void updateRenderTypeUniform(RenderType type) {
        throw new UnsupportedOperationException("compile-only stub");
    }
}
