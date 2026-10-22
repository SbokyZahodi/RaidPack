package com.example.examplemod.compat.tacz;

import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Checks the loot attachment pool without starting Minecraft: the pool must
 * cover the whole TaCZ index, drop placeholders and keep a working fallback.
 */
public final class TaczAttachmentPoolTest {
    private TaczAttachmentPoolTest() {
    }

    public static void main(String[] args) {
        // The curated fallback is a valid, duplicate-free id list.
        List<ResourceLocation> fallback = TaczAttachmentPool.fallback();
        check(!fallback.isEmpty(), "fallback is not empty");
        check(new HashSet<>(fallback).size() == fallback.size(), "fallback has no duplicates");
        for (ResourceLocation id : fallback) {
            check(id.getNamespace().equals("tacz"), "fallback id namespace: " + id);
        }
        // The pool used before the TaCZ index is loaded is the fallback.
        check(TaczAttachmentPool.ids().size() >= fallback.size(), "pool is not smaller than the fallback");

        // The index list keeps every real attachment and sorts them.
        List<ResourceLocation> raw = new ArrayList<>();
        raw.add(new ResourceLocation("tacz:sight_t1"));
        raw.add(new ResourceLocation("tacz:scope_acog_ta31"));
        raw.add(new ResourceLocation("examplemod:weapon_flashlight"));
        raw.add(null);
        List<ResourceLocation> prepared = TaczAttachmentPool.prepare(raw);
        check(prepared.size() == 3, "null ids are dropped");
        Set<String> preparedIds = new HashSet<>();
        for (ResourceLocation id : prepared) {
            preparedIds.add(id.toString());
        }
        check(preparedIds.equals(Set.of("tacz:sight_t1", "tacz:scope_acog_ta31",
                "examplemod:weapon_flashlight")), "pool keeps every attachment");
        for (int i = 1; i < prepared.size(); i++) {
            check(prepared.get(i - 1).compareTo(prepared.get(i)) <= 0, "pool is sorted");
        }

        // A pack without attachments falls back instead of failing the roll.
        check(TaczAttachmentPool.prepare(List.of()).isEmpty(), "empty index stays empty");
        check(!TaczAttachmentPool.ids().isEmpty(), "pool always offers ids");

        // Ids are unique, so no attachment is rolled twice as often.
        Set<ResourceLocation> unique = new HashSet<>(TaczAttachmentPool.ids());
        check(unique.size() == TaczAttachmentPool.ids().size(), "pool has no duplicates");

        System.out.println("TaczAttachmentPool OK: " + TaczAttachmentPool.ids().size()
                + " attachments available, fallback " + fallback.size());
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
