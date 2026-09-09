package com.example.examplemod.builder;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;

import java.lang.reflect.Method;
import java.util.Optional;

/** Optional WorldEdit bridge: no compile-time WorldEdit dependency is required. */
final class WorldEditSelectionCompat {
    private WorldEditSelectionCompat() {
    }

    static Optional<Selection> get(ServerPlayer player) {
        try {
            Class<?> worldEditClass = Class.forName("com.sk89q.worldedit.WorldEdit");
            Class<?> adapterClass = Class.forName("com.sk89q.worldedit.forge.ForgeAdapter");
            Object adaptedPlayer = adapterClass.getMethod("adaptPlayer", ServerPlayer.class).invoke(null, player);
            Object adaptedWorld = adapt(adapterClass, player.serverLevel());
            Object worldEdit = worldEditClass.getMethod("getInstance").invoke(null);
            Object sessions = worldEditClass.getMethod("getSessionManager").invoke(worldEdit);
            Method getSession = findMethod(sessions.getClass(), "get", adaptedPlayer.getClass());
            Object session = getSession.invoke(sessions, adaptedPlayer);
            Method getSelection = findMethod(session.getClass(), "getSelection", adaptedWorld.getClass());
            Object region = getSelection.invoke(session, adaptedWorld);
            Object min = region.getClass().getMethod("getMinimumPoint").invoke(region);
            Object max = region.getClass().getMethod("getMaximumPoint").invoke(region);
            return Optional.of(new Selection(vector(min), vector(max)));
        } catch (ClassNotFoundException exception) {
            return Optional.empty();
        } catch (ReflectiveOperationException | RuntimeException exception) {
            return Optional.empty();
        }
    }

    private static Object adapt(Class<?> adapterClass, Object value) throws ReflectiveOperationException {
        return findMethod(adapterClass, "adapt", value.getClass()).invoke(null, value);
    }

    private static Method findMethod(Class<?> type, String name, Class<?> argument) throws NoSuchMethodException {
        for (Method method : type.getMethods()) {
            if (method.getName().equals(name) && method.getParameterCount() == 1
                    && method.getParameterTypes()[0].isAssignableFrom(argument)) {
                return method;
            }
        }
        throw new NoSuchMethodException(name);
    }

    private static BlockPos vector(Object vector) throws ReflectiveOperationException {
        Class<?> type = vector.getClass();
        return new BlockPos((int) type.getMethod("getBlockX").invoke(vector),
                (int) type.getMethod("getBlockY").invoke(vector),
                (int) type.getMethod("getBlockZ").invoke(vector));
    }

    record Selection(BlockPos min, BlockPos max) {
    }
}
