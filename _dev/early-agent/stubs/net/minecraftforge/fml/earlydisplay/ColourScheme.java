package net.minecraftforge.fml.earlydisplay;

/** Compile-only stub mirroring the real Forge 47.4.10 signatures. Never bundled. */
public class ColourScheme {
    public record Colour(int red, int green, int blue) {
        public int packedint(int alpha) {
            throw new UnsupportedOperationException("compile-only stub");
        }
    }

    public Colour foreground() {
        throw new UnsupportedOperationException("compile-only stub");
    }
}
