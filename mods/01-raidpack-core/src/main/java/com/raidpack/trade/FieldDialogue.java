package com.raidpack.trade;

import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.function.BiConsumer;

/** Core contract for interactive field-NPC dialogue screens driven by the authoritative server. */
public final class FieldDialogue {
    public static final int MAX_OPTIONS = 6;

    public record Option(String id, String label, boolean enabled) {
        public Option {
            id = id == null ? "" : id;
            label = label == null ? "" : label;
        }
    }

    public record Choice(int entityId, String optionId) {}

    private static BiConsumer<ServerPlayer, Choice> handler;

    private FieldDialogue() {}

    public static void install(BiConsumer<ServerPlayer, Choice> service) {
        handler = service;
    }

    public static void clear() {
        handler = null;
    }

    public static void choose(ServerPlayer player, int entityId, String optionId) {
        if (handler != null) {
            handler.accept(player, new Choice(entityId, optionId == null ? "" : optionId));
        }
    }

    public static List<Option> sanitize(List<Option> options) {
        if (options == null || options.isEmpty()) return List.of();
        return options.size() > MAX_OPTIONS ? List.copyOf(options.subList(0, MAX_OPTIONS)) : List.copyOf(options);
    }
}
