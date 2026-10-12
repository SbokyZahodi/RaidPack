package net.minecraftforge.fml.earlydisplay;

import java.util.function.Supplier;

/**
 * Compile-only stub mirroring the real Forge 47.4.10 signatures.
 *
 * <p>Never bundled into the agent jar: it only lets the screen bytecode template
 * compile against package-private Forge types. Every descriptor declared here
 * must match the real jar exactly; {@code EarlyAgentSelfTest} asserts that
 * against the real library bytes.</p>
 */
public class RenderElement {
    public interface Initializer extends Supplier<Renderer> {
        @Override
        Renderer get();
    }

    public interface Renderer {
        void accept(SimpleBufferBuilder bb, DisplayContext ctx, int frame);
    }

    public record DisplayContext(int width, int height, int scale, ElementShader elementShader,
            ColourScheme colourScheme, PerformanceInfo performance) {
        public int scaledWidth() {
            return scale() * width();
        }

        public int scaledHeight() {
            return scale() * height();
        }
    }

    public static int globalAlpha;

    public RenderElement(Initializer rendererInitializer) {
        throw new UnsupportedOperationException("compile-only stub");
    }

    public static void startupLogMessages(SimpleBufferBuilder bb, SimpleFont font, DisplayContext ctx) {
        throw new UnsupportedOperationException("compile-only stub");
    }
}
