package com.raidpack.client;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * Reflective bridge to the optional AmbientSounds companion mod. Keeps compile
 * coupling at zero and degrades to a silent no-op when the mod is absent.
 */
final class AmbientSoundsBridge {
    static final String NAMESPACE = "ambientsounds";

    private AmbientSoundsBridge() {
    }

    /**
     * Immediately stops all active AmbientSounds loops (e.g. blowout or deep underground entry).
     *
     * <p>AmbientSounds 6.3.8's own {@code AmbientSoundEngine.stopAll()} iterates its
     * {@code ArrayList<SoundStream> sounds} while calling {@code stop(stream)}, which removes
     * from that same list and throws {@link java.util.ConcurrentModificationException} whenever
     * more than one loop is active — leaving remaining streams playing and holding scarce
     * OpenAL {@code STREAMING} channels. Snapshotting {@code sounds} before stopping avoids
     * that crash cleanly.</p>
     */
    static void stopAll() {
        try {
            Object engine = resolveEngine();
            if (engine == null) {
                return;
            }
            if (stopAllSafely(engine)) {
                return;
            }
            engine.getClass().getMethod("stopAll").invoke(engine);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // AmbientSounds absent or changed: PlaySoundEvent filters still enforce silence.
        }
    }

    /** Returns how many streams AmbientSounds currently tracks, or 0 when unavailable. */
    static int playingCount() {
        try {
            Object engine = resolveEngine();
            if (engine == null) {
                return 0;
            }
            Object count = engine.getClass().getMethod("playingCount").invoke(engine);
            return count instanceof Integer n ? n : 0;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return 0;
        }
    }

    static boolean stopAllSafely(Object engine) throws ReflectiveOperationException {
        Field soundsField = engine.getClass().getDeclaredField("sounds");
        soundsField.setAccessible(true);
        Object rawList = soundsField.get(engine);
        if (!(rawList instanceof List<?> sounds)) {
            return false;
        }
        List<Object> snapshot;
        synchronized (sounds) {
            if (sounds.isEmpty()) {
                return true;
            }
            snapshot = new ArrayList<>(sounds);
        }
        Method stopMethod = findSingleArgMethod(engine.getClass(), "stop");
        if (stopMethod == null) {
            return false;
        }
        stopMethod.setAccessible(true);
        for (Object stream : snapshot) {
            if (stream == null) {
                continue;
            }
            stopMethod.invoke(engine, stream);
            try {
                Method onFinished = stream.getClass().getMethod("onFinished");
                onFinished.setAccessible(true);
                onFinished.invoke(stream);
            } catch (NoSuchMethodException ignored) {
                // Optional lifecycle hook on SoundStream.
            }
        }
        return true;
    }

    private static Object resolveEngine() throws ReflectiveOperationException {
        Object handler = Class.forName("team.creative.ambientsounds.AmbientSounds")
                .getField("TICK_HANDLER").get(null);
        if (handler == null) {
            return null;
        }
        return handler.getClass().getField("soundEngine").get(handler);
    }

    private static Method findSingleArgMethod(Class<?> type, String name) {
        for (Method method : type.getMethods()) {
            if (method.getName().equals(name) && method.getParameterCount() == 1) {
                return method;
            }
        }
        for (Method method : type.getDeclaredMethods()) {
            if (method.getName().equals(name) && method.getParameterCount() == 1) {
                return method;
            }
        }
        return null;
    }
}
