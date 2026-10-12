package com.example.examplemod.client.vegetation;

/** Reusable animated-blade writer. Shared segment edges are evaluated once, with legacy float order. */
final class GrassBladeMesh {
    @FunctionalInterface
    interface Sink {
        void vertex(float x, float y, float z, float t, float height, float edgeX, float edgeZ, int side);
    }

    private static final float[][] LEVELS = new float[4][], TAPERS = new float[4][];
    static {
        for (int segments = 1; segments <= 3; segments++) {
            LEVELS[segments] = new float[segments + 1];
            TAPERS[segments] = new float[segments + 1];
            for (int edge = 0; edge <= segments; edge++) {
                float t = (float) edge / segments;
                LEVELS[segments][edge] = t;
                TAPERS[segments][edge] = (float) Math.pow(1 - t, 0.7);
            }
        }
    }

    private final Edge[] edges = {new Edge(), new Edge(), new Edge(), new Edge()};

    void write(Sink sink, long seed, float x, float y, float z, float height, int segments) {
        if (segments < 1 || segments > 3) throw new IllegalArgumentException("Unsupported animated grass LOD");
        float angle = GrassGeometry.random(seed, 1) * (float) (Math.PI * 2);
        float sx = (float) Math.cos(angle), sz = (float) Math.sin(angle);
        float bend = GrassGeometry.random(seed, 2) * (float) (Math.PI * 2);
        float lean = height * (0.10f + GrassGeometry.random(seed, 3) * 0.36f);
        float bx = (float) Math.cos(bend) * lean, bz = (float) Math.sin(bend) * lean;
        float width = 0.012f + GrassGeometry.random(seed, 4) * 0.017f;
        float slope = -(sz * bx - sx * bz) * 2;
        for (int index = 0; index <= segments; index++) {
            Edge edge = edges[index];
            float t = LEVELS[segments][index];
            float halfWidth = width * TAPERS[segments][index] * 0.5f;
            float ny = slope * t / height;
            float inv = 1 / (float) Math.sqrt(1 + ny * ny);
            float nx = sz * inv, nz = -sx * inv;
            float invHorizontal = 1 / (float) Math.sqrt(nx * nx + nz * nz);
            edge.x = x + bx * t * t;
            edge.y = y + height * t;
            edge.z = z + bz * t * t;
            edge.t = t;
            edge.offsetX = sx * halfWidth;
            edge.offsetZ = sz * halfWidth;
            edge.filterX = -nz * invHorizontal * halfWidth;
            edge.filterZ = nx * invHorizontal * halfWidth;
        }
        for (int segment = 0; segment < segments; segment++) {
            edges[segment].emit(sink, height, -1);
            edges[segment + 1].emit(sink, height, 1);
        }
    }

    private static final class Edge {
        float x, y, z, t, offsetX, offsetZ, filterX, filterZ;

        void emit(Sink sink, float height, int firstSide) {
            sink.vertex(x + offsetX * firstSide, y, z + offsetZ * firstSide, t, height, filterX, filterZ, firstSide);
            int side = -firstSide;
            sink.vertex(x + offsetX * side, y, z + offsetZ * side, t, height, filterX, filterZ, side);
        }
    }
}
