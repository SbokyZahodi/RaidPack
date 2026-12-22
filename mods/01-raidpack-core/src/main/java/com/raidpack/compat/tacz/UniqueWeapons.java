package com.raidpack.compat.tacz;

import com.raidpack.pda.RatingProgression.Rank;
import com.raidpack.discovery.StashLootRules;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import com.tacz.guns.api.item.IAttachment;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.api.item.builder.AttachmentItemBuilder;
import com.tacz.guns.api.item.builder.GunItemBuilder;
import com.tacz.guns.api.item.gun.FireMode;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.util.RandomSource;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Fixed reward blueprints shared by stash loot; never offered in shops. */
public final class UniqueWeapons {
    public static final String RESOURCE = "/data/raidpack/unique_weapons.json";
    public static final String ID_TAG = "ProjectYUniqueWeapon";

    public record Blueprint(String id, Rank rank, String gun, String name, String description,
                            Map<AttachmentType, String> attachments, boolean bossOnly,
                            List<FireMode> fireModes) {
        public Blueprint {
            attachments = Collections.unmodifiableMap(new LinkedHashMap<>(attachments));
            fireModes = fireModes == null ? List.of() : List.copyOf(fireModes);
        }

        public Blueprint(String id, Rank rank, String gun, String name, String description,
                         Map<AttachmentType, String> attachments, boolean bossOnly) {
            this(id, rank, gun, name, description, attachments, bossOnly, List.of());
        }
    }

    private static final Map<String, Blueprint> BLUEPRINTS = load();

    private UniqueWeapons() { }

    public static List<Blueprint> all() { return List.copyOf(BLUEPRINTS.values()); }
    /** Random stash/quest rewards never include boss-exclusive weapons. */
    public static List<Blueprint> forRewards() {
        return all().stream().filter(b -> !b.bossOnly()).toList();
    }
    public static List<Blueprint> forRank(Rank rank) {
        return all().stream().filter(b -> !b.bossOnly() && b.rank() == rank).toList();
    }
    public static Blueprint get(String id) { return BLUEPRINTS.get(id); }

    /** 10% replacement roll shared by ordinary stashes. */
    public static ItemStack rollReward(List<Blueprint> eligible, RandomSource random) {
        return rollReward(eligible, random, StashLootRules.UNIQUE_GUN_CHANCE);
    }

    /**
     * Replacement roll with a caller-supplied chance: the vault safe raises it
     * above the ordinary stash rate. Tries each eligible blueprint at most
     * once, without changing rank.
     */
    public static ItemStack rollReward(List<Blueprint> eligible, RandomSource random, double chance) {
        if (eligible.isEmpty() || !(random.nextDouble() < chance)) return ItemStack.EMPTY;
        List<Blueprint> remaining = new ArrayList<>(eligible);
        while (!remaining.isEmpty()) {
            ItemStack stack = create(remaining.remove(random.nextInt(remaining.size())).id());
            if (!stack.isEmpty()) return stack;
        }
        // The caller falls back to its normal gun pool when pack content is unavailable.
        return ItemStack.EMPTY;
    }

    public static Blueprint of(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !stack.hasTag()) return null;
        Blueprint blueprint = get(stack.getTag().getString(ID_TAG));
        IGun gun = IGun.getIGunOrNull(stack);
        return blueprint != null && gun != null
                && new ResourceLocation(blueprint.gun()).equals(gun.getGunId(stack)) ? blueprint : null;
    }

    /** Effective fire modes for a gun stack: unique blueprint overrides take precedence over base pack data. */
    public static List<FireMode> fireModes(List<FireMode> baseModes, ItemStack stack) {
        Blueprint blueprint = of(stack);
        if (blueprint != null && !blueprint.fireModes().isEmpty()) {
            return blueprint.fireModes();
        }
        return baseModes;
    }

    /** Fresh, unloaded stack; a missing/incompatible part rejects the entire blueprint. */
    public static ItemStack create(String id) {
        Blueprint blueprint = get(id);
        if (blueprint == null) return ItemStack.EMPTY;
        try {
            ItemStack stack = GunItemBuilder.create().setId(new ResourceLocation(blueprint.gun())).build();
            IGun gun = IGun.getIGunOrNull(stack);
            if (gun == null || !new ResourceLocation(blueprint.gun()).equals(gun.getGunId(stack))) {
                throw new IllegalStateException("Base gun unavailable");
            }
            for (var entry : blueprint.attachments().entrySet()) {
                ResourceLocation attachmentId = new ResourceLocation(entry.getValue());
                ItemStack part = AttachmentItemBuilder.create().setId(attachmentId).build();
                IAttachment attachment = IAttachment.getIAttachmentOrNull(part);
                if (attachment == null || attachment.getType(part) != entry.getKey()
                        || !gun.allowAttachmentType(stack, entry.getKey()) || !gun.allowAttachment(stack, part)
                        || !gun.getBuiltinAttachment(stack, entry.getKey()).isEmpty()) {
                    throw new IllegalStateException("Incompatible attachment: " + attachmentId);
                }
                gun.installAttachment(stack, part);
                if (!attachmentId.equals(gun.getAttachmentId(stack, entry.getKey()))) {
                    throw new IllegalStateException("Attachment installation failed: " + attachmentId);
                }
            }
            // TaCZ checks this persistent NBT flag on the server for both refit and removal packets.
            gun.setAttachmentLock(stack, true);
            stack.getOrCreateTag().putString(ID_TAG, id);
            stack.setHoverName(Component.literal(blueprint.name()));
            return GeneratedGunMode.preferAutomatic(stack);
        } catch (Exception failure) {
            LogUtils.getLogger().error("Cannot create unique weapon {}", id, failure);
            return ItemStack.EMPTY;
        }
    }

    private static Map<String, Blueprint> load() {
        Map<String, Blueprint> result = new LinkedHashMap<>();
        try (var reader = new InputStreamReader(Objects.requireNonNull(
                UniqueWeapons.class.getResourceAsStream(RESOURCE)), StandardCharsets.UTF_8)) {
            for (var element : JsonParser.parseReader(reader).getAsJsonArray()) {
                var json = element.getAsJsonObject();
                Map<AttachmentType, String> parts = new LinkedHashMap<>();
                json.getAsJsonObject("attachments").entrySet().forEach(e ->
                        parts.put(AttachmentType.valueOf(e.getKey()), e.getValue().getAsString()));
                List<FireMode> modes = new ArrayList<>();
                if (json.has("fireModes") && json.get("fireModes").isJsonArray()) {
                    for (var mode : json.getAsJsonArray("fireModes")) {
                        modes.add(FireMode.valueOf(mode.getAsString().trim().toUpperCase(java.util.Locale.ROOT)));
                    }
                }
                Blueprint b = new Blueprint(json.get("id").getAsString(),
                        Rank.valueOf(json.get("rank").getAsString()), json.get("gun").getAsString(),
                        json.get("name").getAsString(), json.get("description").getAsString(), parts,
                        json.has("bossOnly") && json.get("bossOnly").getAsBoolean(), modes);
                if (result.putIfAbsent(b.id(), b) != null) throw new IllegalStateException("Duplicate " + b.id());
            }
            return Collections.unmodifiableMap(result);
        } catch (Exception failure) {
            throw new IllegalStateException("Invalid unique weapon catalog", failure);
        }
    }
}
