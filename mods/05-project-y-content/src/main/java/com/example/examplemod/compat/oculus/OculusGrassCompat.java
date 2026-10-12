package com.example.examplemod.compat.oculus;

import net.minecraftforge.fml.ModList;
import java.lang.reflect.Method;

/** Optional API resolved once; the vegetation renderer also runs without Oculus. */
public final class OculusGrassCompat {
    private static Object api;
    private static Method enabled;
    static {
        if (ModList.get().isLoaded("oculus")) {
            try {
                Class<?> type = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
                api = type.getMethod("getInstance").invoke(null);
                enabled = type.getMethod("isShaderPackInUse");
            } catch (ReflectiveOperationException | LinkageError ignored) { }
        }
    }
    private OculusGrassCompat() { }
    public static boolean shaderPack() {
        if (enabled == null) return false;
        try { return (boolean) enabled.invoke(api); }
        catch (ReflectiveOperationException | LinkageError ignored) { return false; }
    }
}
