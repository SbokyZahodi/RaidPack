package com.example.examplemod.anomalies;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;

import java.util.HashSet;
import java.util.Set;

/** Offline regression checks: save/reload, deferred cleanup, shared lights and retries. */
public final class AnomalyLightStoreTest {
    public static void main(String[] args) {
        BlockPos active = new BlockPos(-17, 70, 33);
        BlockPos unloaded = new BlockPos(100, -20, -100);
        BlockPos stale = new BlockPos(5, 64, 5);
        BlockPos failed = new BlockPos(6, 64, 5);
        AnomalyLightStore store = new AnomalyLightStore();
        BlockPos.MutableBlockPos mutable = new BlockPos.MutableBlockPos().set(stale);
        store.remember(mutable);
        mutable.set(0, 0, 0);
        store.remember(active);
        store.remember(unloaded);
        store.remember(failed);
        store = AnomalyLightStore.load(store.save(new CompoundTag()));
        check(store.owns(stale) && !store.owns(mutable), "ownership must survive mutable input and reload");

        Set<BlockPos> cleared = new HashSet<>();
        store.cleanup(Set.of(active), pos -> !pos.equals(unloaded), pos -> {
            cleared.add(pos);
            return !pos.equals(failed);
        });
        check(cleared.equals(Set.of(stale, failed)), "only loaded, inactive positions may be touched");
        check(!store.owns(stale) && store.owns(active) && store.owns(unloaded) && store.owns(failed),
                "unloaded, shared and failed lights must retain ownership");
        check(store.isDirty(), "cleanup must be persisted");

        store = AnomalyLightStore.load(store.save(new CompoundTag()));
        cleared.clear();
        store.cleanup(Set.of(active), pos -> true, pos -> { cleared.add(pos); return true; });
        check(cleared.equals(Set.of(unloaded, failed)), "deferred cleanup must resume after restart");
        check(store.owns(active), "a light shared with a surviving field must stay");
        store.cleanup(Set.of(), pos -> true, pos -> true);
        check(!store.owns(active), "last owner leaving must retire the shared light");
        System.out.println("AnomalyLightStoreTest passed");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
