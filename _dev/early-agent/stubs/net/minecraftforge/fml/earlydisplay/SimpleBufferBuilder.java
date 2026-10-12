package net.minecraftforge.fml.earlydisplay;

/** Compile-only stub mirroring the real Forge 47.4.10 signatures. Never bundled. */
public class SimpleBufferBuilder {
    public enum Format {
        POS_TEX_COLOR,
        POS_COLOR
    }

    public enum Mode {
        QUADS,
        TRIANGLES
    }

    public SimpleBufferBuilder begin(Format format, Mode mode) {
        throw new UnsupportedOperationException("compile-only stub");
    }

    public SimpleBufferBuilder pos(float x, float y) {
        throw new UnsupportedOperationException("compile-only stub");
    }

    public SimpleBufferBuilder tex(float u, float v) {
        throw new UnsupportedOperationException("compile-only stub");
    }

    public SimpleBufferBuilder colour(int colour) {
        throw new UnsupportedOperationException("compile-only stub");
    }

    public SimpleBufferBuilder endVertex() {
        throw new UnsupportedOperationException("compile-only stub");
    }

    public void draw() {
        throw new UnsupportedOperationException("compile-only stub");
    }
}
