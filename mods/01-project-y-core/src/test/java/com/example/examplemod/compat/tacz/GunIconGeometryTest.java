package com.example.examplemod.compat.tacz;

public final class GunIconGeometryTest {
    public static void main(String[] args) {
        check(!GunIconGeometry.hasProjectedArea(new float[]{
                -3, -2, 1, -3, -2, 1, -3, -2, 1, -3, -2, 1}), "missing face at bone origin");
        check(!GunIconGeometry.hasProjectedArea(new float[]{
                0, 0, 0, 0, 1, 0, 0, 1, 1, 0, 0, 1}), "edge-on face");
        check(GunIconGeometry.hasProjectedArea(new float[]{
                -2, -1, 0, 2, -1, 0, 2, 1, 0, -2, 1, 0}), "gun body");
        check(GunIconGeometry.hasProjectedArea(new float[]{
                -2, -1, 0, -2, 1, 0, 2, 1, 0, 2, -1, 0}), "reversed winding");
        check(GunIconGeometry.hasProjectedArea(new float[]{
                0, 0, 0, 0.001f, 0, 0, 0.001f, 0.001f, 0, 0, 0.001f, 0}), "small sight detail");
        check(GunIconGeometry.hasProjectedArea(new float[]{
                0, 0, 0, 0, 0, 0, 1, 1, 0, 1, 0, 0}), "second triangle only");
        check(!GunIconGeometry.hasProjectedArea(new float[]{
                Float.NaN, 0, 0, 1, 0, 0, 1, 1, 0, 0, 1, 0}), "invalid coordinates");
        System.out.println("Gun icon geometry: 7 checks passed (no Minecraft started).");
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
