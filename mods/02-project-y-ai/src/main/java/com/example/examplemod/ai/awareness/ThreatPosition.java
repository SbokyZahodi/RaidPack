package com.example.examplemod.ai.awareness;

/** A contact snapshot. Selecting an unseen entity never reveals its live coordinates. */
public final class ThreatPosition {
    public record Point(double x, double y, double z) {}
    private Object identity;
    private Point point;

    public void select(Object target) {
        if (identity != target) { identity = target; point = null; }
    }

    public void observe(Object target, double x, double y, double z) {
        select(target);
        point = new Point(x, y, z);
    }

    public Point known(Object target) { return identity == target ? point : null; }
    public void clear() { identity = null; point = null; }
}
