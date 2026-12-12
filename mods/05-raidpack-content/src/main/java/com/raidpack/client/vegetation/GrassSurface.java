package com.raidpack.client.vegetation;

import java.util.List;

/** Actual rendered triangles: roots follow slopes instead of voxel collision steps. */
public record GrassSurface(List<Triangle> triangles) {
    public GrassSurface { triangles = List.copyOf(triangles); }
    public record Point(float x, float y, float z) { }
    public record Triangle(Point a, Point b, Point c, boolean grass) {
        Point normal() {
            float ux = b.x - a.x, uy = b.y - a.y, uz = b.z - a.z;
            float vx = c.x - a.x, vy = c.y - a.y, vz = c.z - a.z;
            float nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx;
            float length = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            float scale = (ny < 0 ? -1 : 1) / length;
            return new Point(nx * scale, ny * scale, nz * scale);
        }

        float height(float x, float z) {
            float denominator = (b.z - c.z) * (a.x - c.x) + (c.x - b.x) * (a.z - c.z);
            if (Math.abs(denominator) < 1e-7f) return Float.NaN;
            float u = ((b.z - c.z) * (x - c.x) + (c.x - b.x) * (z - c.z)) / denominator;
            float v = ((c.z - a.z) * (x - c.x) + (a.x - c.x) * (z - c.z)) / denominator;
            if (u < -1e-5f || v < -1e-5f || u + v > 1.00001f) return Float.NaN;
            return u * a.y + v * b.y + (1 - u - v) * c.y;
        }
    }
    public static GrassSurface flat(float y) {
        Point a = new Point(0, y, 0), b = new Point(1, y, 0), c = new Point(1, y, 1), d = new Point(0, y, 1);
        return new GrassSurface(List.of(new Triangle(a, b, c, true), new Triangle(a, c, d, true)));
    }
    public boolean hasGrass() { return triangles.stream().anyMatch(Triangle::grass); }
    public float height(float x, float z) {
        Triangle triangle = grassTriangle(x, z);
        return triangle == null ? Float.NaN : triangle.height(x, z);
    }
    /** Highest upward-facing triangle height at (x, z) regardless of camo material. */
    public float anyHeight(float x, float z) {
        float top = -Float.MAX_VALUE;
        for (Triangle triangle : triangles) {
            float y = triangle.height(x, z);
            if (Float.isFinite(y) && y > top + 1e-5f) top = y;
        }
        return top > -Float.MAX_VALUE ? top : Float.NaN;
    }
    /** A cursor owns one probe, avoiding allocation and a second barycentric evaluation per root. */
    static final class Probe {
        Triangle triangle;
        float height;
    }

    boolean sample(float x, float z, Probe result) {
        float top = -Float.MAX_VALUE;
        Triangle selected = null;
        for (Triangle triangle : triangles) {
            float y = triangle.height(x, z);
            if (Float.isFinite(y) && y > top + 1e-5f) { top = y; selected = triangle; }
        }
        result.triangle = selected;
        result.height = top;
        return selected != null && selected.grass;
    }
    /** The visible grass triangle supplies both root height and its lighting plane. */
    public Triangle grassTriangle(float x, float z) {
        float top = -Float.MAX_VALUE;
        Triangle selected = null;
        for (Triangle triangle : triangles) {
            float y = triangle.height(x, z);
            if (Float.isFinite(y) && y > top + 1e-5f) { top = y; selected = triangle; }
        }
        return selected != null && selected.grass ? selected : null;
    }
}
