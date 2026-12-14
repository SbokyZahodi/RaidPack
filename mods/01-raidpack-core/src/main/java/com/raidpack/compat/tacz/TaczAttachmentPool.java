package com.raidpack.compat.tacz;

import com.mojang.logging.LogUtils;
import com.tacz.guns.api.DefaultAssets;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.resource.CommonAssetsManager;
import com.tacz.guns.resource.index.CommonAttachmentIndex;
import com.tacz.guns.resource.pojo.data.attachment.AttachmentData;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Rollable loot and workshop attachments from the active TaCZ packs.
 *
 * <p>The pool is read from the server-side common index
 * ({@code CommonAssetsManager.getAllAttachments()}). The pool includes parts
 * from bundled and custom packs, and excludes magazines that change ammunition
 * properties.</p>
 *
 * <p>The index only exists after the first datapack reload, so a curated list
 * acts as a fallback and keeps early raid fills working. Unknown ids resolve
 * to an empty item, so a drifting pack never breaks a loot roll.</p>
 */
public final class TaczAttachmentPool {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Set<String> AMMO_MODIFIERS = Set.of(
            "armor_ignore", "pierce", "damage", "head_shot", "ammo_speed", "ignite", "explosion");

    /**
     * Built-in or gun-exclusive attachments that cannot be mounted on any
     * weapon available in Project Y (AUG/P90 built-in optics and the HK Mk23
     * laser).
     */
    private static final Set<ResourceLocation> EXCLUDED_IDS = Set.of(
            new ResourceLocation("tacz", "scope_aug_default"),
            new ResourceLocation("tacz", "sight_p90"),
            new ResourceLocation("tacz", "laser_peq6"));

    /**
     * Curated fallback used before the TaCZ index is loaded: the attachments
     * Project Y hardcoded before the pool became dynamic.
     */
    static final List<String> FALLBACK_IDS = List.of(
            "tacz:sight_t1", "tacz:sight_t2", "tacz:sight_552",
            "tacz:sight_acro_rifle", "tacz:muzzle_silencer_mirage",
            "tacz:muzzle_silencer_phantom_s1", "tacz:grip_vertical_military",
            "tacz:grip_rk6", "tacz:scope_acog_ta31", "tacz:laser_compact",
            "tacz:extended_mag_1", "tacz:stock_moe");

    private TaczAttachmentPool() {
    }

    /**
     * Eligible attachment ids, sorted for a stable roll.
     * Falls back to {@link #fallback()} while the TaCZ index is missing.
     */
    public static List<ResourceLocation> ids() {
        List<ResourceLocation> ids = fromIndex();
        return ids.isEmpty() ? fallback() : ids;
    }

    /** The curated fallback as ids. */
    public static List<ResourceLocation> fallback() {
        List<ResourceLocation> ids = new ArrayList<>(FALLBACK_IDS.size());
        for (String id : FALLBACK_IDS) {
            ids.add(new ResourceLocation(id));
        }
        return List.copyOf(ids);
    }

    /** Attachment ids known to the server, empty when TaCZ is not loaded yet. */
    private static List<ResourceLocation> fromIndex() {
        try {
            CommonAssetsManager manager = CommonAssetsManager.getInstance();
            if (manager == null) {
                return List.of();
            }
            Set<Map.Entry<ResourceLocation, CommonAttachmentIndex>> all = manager.getAllAttachments();
            if (all == null || all.isEmpty()) {
                return List.of();
            }
            List<ResourceLocation> raw = new ArrayList<>(all.size());
            for (Map.Entry<ResourceLocation, CommonAttachmentIndex> entry : all) {
                CommonAttachmentIndex index = entry.getValue();
                if (!hasAmmoModifiers(index.getType(), index.getData())) {
                    raw.add(entry.getKey());
                }
            }
            return prepare(raw);
        } catch (Throwable e) {
            LOGGER.warn("[Loot] TaCZ attachment index is unavailable, using the fallback list: {}", e.toString());
            return List.of();
        }
    }

    static boolean hasAmmoModifiers(AttachmentType type, AttachmentData data) {
        return type == AttachmentType.EXTENDED_MAG && data != null
                && !Collections.disjoint(data.getModifier().keySet(), AMMO_MODIFIERS);
    }

    /** Drops placeholders, built-in/unusable parts and TaCZ's built-in ammunition conversions. */
    static List<ResourceLocation> prepare(Collection<ResourceLocation> raw) {
        List<ResourceLocation> ids = new ArrayList<>(raw.size());
        for (ResourceLocation id : raw) {
            if (id == null || DefaultAssets.isEmptyAttachmentId(id)) {
                continue;
            }
            if (id.getNamespace().equals("tacz") && id.getPath().startsWith("ammo_mod_")) {
                continue;
            }
            if (EXCLUDED_IDS.contains(id)) {
                continue;
            }
            ids.add(id);
        }
        Collections.sort(ids);
        return List.copyOf(ids);
    }
}
