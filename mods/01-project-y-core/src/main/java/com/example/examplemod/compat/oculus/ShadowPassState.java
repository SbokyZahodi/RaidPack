package com.example.examplemod.compat.oculus;

/**
 * True while Iris/Oculus is rendering its shadow pass. Cosmetic entity layers
 * (wristwatches, slung weapons, corpse suits) skip themselves there: the shadow
 * map is a depth-only silhouette at low resolution, where these details are
 * invisible, and the re-render is a large part of the entity render cost.
 */
public final class ShadowPassState {
    private static java.lang.reflect.Method method;
    private static boolean unavailable;

    private ShadowPassState() { }

    public static boolean active() {
        if (unavailable) {
            return false;
        }
        if (method == null) {
            try {
                method = Class.forName("net.irisshaders.iris.shadows.ShadowRenderingState")
                        .getMethod("areShadowsCurrentlyBeingRendered");
            } catch (Throwable error) {
                unavailable = true;
                return false;
            }
        }
        try {
            return Boolean.TRUE.equals(method.invoke(null));
        } catch (Throwable error) {
            unavailable = true;
            return false;
        }
    }
}
