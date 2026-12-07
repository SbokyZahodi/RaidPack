package com.example.examplemod.compat.render;

import com.example.examplemod.atmosphere.RainPuddleProfile;
import com.mojang.logging.LogUtils;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.lang.reflect.Method;
import java.util.Locale;
import java.util.Optional;

/** Optional Oculus integration. Keeps the alpha mask on the CPU and refreshes it on a pack reload. */
public final class HysteriaPuddles {
    private static final String IRIS = "net.irisshaders.iris.";
    private static final Access ACCESS = findAccess();
    private static Object currentPack;
    private static RainPuddleProfile profile = RainPuddleProfile.OUTDOOR;
    private static boolean reportedFailure;

    private HysteriaPuddles() {}

    public static RainPuddleProfile current() {
        if (ACCESS == null) return RainPuddleProfile.OUTDOOR;
        try {
            Object pack = Boolean.TRUE.equals(ACCESS.inUse.invoke(ACCESS.api))
                    ? optionalValue(ACCESS.pack.invoke(null)) : null;
            if (pack != currentPack) {
                currentPack = pack;
                profile = RainPuddleProfile.OUTDOOR;
                if (pack != null && ((String) ACCESS.name.invoke(null)).toLowerCase(Locale.ROOT).startsWith("hysteria")) {
                    profile = readProfile(pack);
                }
            }
        } catch (ReflectiveOperationException | IOException | RuntimeException | LinkageError failure) {
            if (!reportedFailure) {
                LogUtils.getLogger().warn("Could not read Hysteria puddles for weather audio", failure);
                reportedFailure = true;
            }
            profile = RainPuddleProfile.OUTDOOR;
        }
        return profile;
    }

    private static RainPuddleProfile readProfile(Object pack) throws ReflectiveOperationException, IOException {
        Object options = invoke(pack, "getShaderPackOptions");
        Object values = invoke(options, "getOptionValues");
        Object enabled = Class.forName(IRIS + "shaderpack.option.values.OptionValues")
                .getMethod("getBooleanValue", String.class).invoke(values, "RAIN_PUDDLES");
        boolean puddles = (boolean) enabled.getClass().getMethod("orElse", boolean.class).invoke(enabled, true);
        Class<?> id = Class.forName(IRIS + "shaderpack.materialmap.NamespacedId");
        Object overworld = id.getConstructor(String.class).newInstance("minecraft:overworld");
        Object program = pack.getClass().getMethod("getProgramSet", id).invoke(pack, overworld);
        Object directives = invoke(program, "getPackDirectives");
        // Oculus SmoothedFloat uses one tenth of the pack directive as seconds.
        float wetting = (float) invoke(directives, "getWetnessHalfLife") * 0.1F;
        float drying = (float) invoke(directives, "getDrynessHalfLife") * 0.1F;
        RainPuddleProfile.Mask mask = puddles ? readMask(pack) : null;
        return new RainPuddleProfile(wetting, drying, puddles ? 1.0F : 0.0F, mask);
    }

    private static RainPuddleProfile.Mask readMask(Object pack) throws ReflectiveOperationException, IOException {
        Object texture = optionalValue(invoke(pack, "getCustomNoiseTexture"));
        if (texture == null) throw new IOException("Hysteria puddle noise texture is absent");
        byte[] content = (byte[]) invoke(texture, "getContent");
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(content));
        if (image == null || !image.getColorModel().hasAlpha()) throw new IOException("Invalid Hysteria puddle mask");
        int width = image.getWidth();
        int height = image.getHeight();
        byte[] alpha = new byte[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                alpha[y * width + x] = (byte) (image.getRGB(x, y) >>> 24);
            }
        }
        return new RainPuddleProfile.Mask(width, height, alpha);
    }

    private static Object invoke(Object target, String method) throws ReflectiveOperationException {
        return target.getClass().getMethod(method).invoke(target);
    }

    private static Object optionalValue(Object option) {
        return ((Optional<?>) option).orElse(null);
    }

    private static Access findAccess() {
        try {
            Class<?> api = Class.forName(IRIS + "api.v0.IrisApi");
            Class<?> iris = Class.forName(IRIS + "Iris");
            return new Access(api.getMethod("getInstance").invoke(null), api.getMethod("isShaderPackInUse"),
                    iris.getMethod("getCurrentPack"), iris.getMethod("getCurrentPackName"));
        } catch (ReflectiveOperationException | LinkageError ignored) {
            return null;
        }
    }

    private record Access(Object api, Method inUse, Method pack, Method name) {}
}
