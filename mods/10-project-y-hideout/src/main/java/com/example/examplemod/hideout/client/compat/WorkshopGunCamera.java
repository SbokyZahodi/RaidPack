package com.example.examplemod.hideout.client.compat;

import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Perspective orbit and framing in TaCZ model units. */
final class WorkshopGunCamera {
    static final float FOV = (float) Math.toRadians(38);
    private static final float HALF_FOV = (float) Math.tan(FOV / 2);
    private static final float FOCUSED_FILL = .94F;
    private static final long BLEND_NANOS = 280_000_000L;

    record Bounds(Vector3f min, Vector3f max) {
        Vector3f center() {
            return new Vector3f(min).lerp(max, .5F);
        }

        float span() {
            return Math.max(max.x - min.x, Math.max(max.y - min.y, max.z - min.z));
        }
    }

    record View(Vector3f focus, Quaternionf rotation, float distance) {
        private View blend(View next, float amount) {
            return new View(new Vector3f(focus).lerp(next.focus, amount),
                    new Quaternionf(rotation).slerp(next.rotation, amount),
                    distance + amount * (next.distance - distance));
        }
    }

    private View from;
    private View to;
    private long changedAt;

    void reset() {
        from = null;
        to = null;
    }

    void aim(View target, long now) {
        from = to == null ? target : view(now);
        to = target;
        changedAt = now;
    }

    View view(long now) {
        float t = Math.min(1F, Math.max(0F, (now - changedAt) / (float) BLEND_NANOS));
        if (t == 1F) return to;
        return from.blend(to, t * t * (3 - 2 * t));
    }

    static View overview(Bounds bounds, Quaternionf rotation, float aspect) {
        Vector3f center = bounds.center();
        float distance = fitDistance(bounds, center, rotation, aspect, .80F, .86F);
        return new View(center, rotation, distance);
    }

    static View closeUp(Bounds bounds, View overview, Vector3f mount, Quaternionf rotation,
                        float authoredDistance, float aspect) {
        Vector3f center = bounds.center();
        Vector3f focus = new Vector3f(center);
        if (mount.isFinite()) focus.lerp(new Vector3f(mount).max(bounds.min).min(bounds.max), .22F);
        float desired = Float.isFinite(authoredDistance) && authoredDistance > 0
                ? authoredDistance : overview.distance * .72F;
        desired = Math.max(overview.distance * .52F, Math.min(overview.distance * .88F, desired));

        // Use the space the zoom leaves around the gun to pan toward the mount.
        var centered = keepInFrame(bounds, new View(center, rotation, desired), aspect);
        var biased = keepInFrame(bounds, new View(focus, rotation, desired), aspect);
        float zoomLimit = Math.max(centered.distance + bounds.span() * .015F, overview.distance * .95F);
        if (biased.distance <= zoomLimit) return biased;
        float bias = (zoomLimit - centered.distance) / (biased.distance - centered.distance);
        return new View(center.lerp(focus, bias), rotation, zoomLimit);
    }

    static View keepInFrame(Bounds bounds, View view, float aspect) {
        float minimum = fitDistance(bounds, view.focus, view.rotation, aspect, FOCUSED_FILL, FOCUSED_FILL);
        return view.distance >= minimum ? view : new View(view.focus, view.rotation, minimum);
    }

    private static float fitDistance(Bounds bounds, Vector3f focus, Quaternionf rotation, float aspect,
                                     float horizontalFill, float verticalFill) {
        float distance = bounds.span() * .5F;
        float near = Math.max(.008F, bounds.span() * .025F) * 1.05F;
        Vector3f corner = new Vector3f();
        for (int i = 0; i < 8; i++) {
            corner.set((i & 1) == 0 ? bounds.min.x : bounds.max.x,
                    (i & 2) == 0 ? bounds.min.y : bounds.max.y,
                    (i & 4) == 0 ? bounds.min.z : bounds.max.z).sub(focus).rotate(rotation);
            float depth = Math.max(Math.abs(corner.x) / (aspect * horizontalFill),
                    Math.abs(corner.y) / verticalFill) / HALF_FOV;
            distance = Math.max(distance, corner.z + Math.max(near, depth));
        }
        return distance;
    }
}
