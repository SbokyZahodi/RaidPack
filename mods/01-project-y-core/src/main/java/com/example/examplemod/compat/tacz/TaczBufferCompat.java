package com.example.examplemod.compat.tacz;

import com.example.examplemod.compat.render.EntityQuadBufferCompat;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.VertexConsumer;

/** TaCZ entry points share the exact same verified entity layout checks as static props. */
final class TaczBufferCompat {
    private TaczBufferCompat() {}
    static BufferBuilder builder(VertexConsumer consumer) { return EntityQuadBufferCompat.builder(consumer); }
    static int stride(BufferBuilder builder) { return EntityQuadBufferCompat.stride(builder); }
    static long ids() { return EntityQuadBufferCompat.ids(); }
}
