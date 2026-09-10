package net.minecraftforge.fml.earlydisplay;

/** Compile-only stub mirroring the real Forge 47.4.10 signatures. Never bundled. */
public class SimpleFont {
    public record DisplayText(String string, int colour) {
    }

    public int lineSpacing() {
        throw new UnsupportedOperationException("compile-only stub");
    }

    public int textureNumber() {
        throw new UnsupportedOperationException("compile-only stub");
    }

    public int descent() {
        throw new UnsupportedOperationException("compile-only stub");
    }

    public int stringWidth(String text) {
        throw new UnsupportedOperationException("compile-only stub");
    }

    public SimpleBufferBuilder generateVerticesForTexts(int x, int y, SimpleBufferBuilder bb,
            DisplayText... texts) {
        throw new UnsupportedOperationException("compile-only stub");
    }
}
