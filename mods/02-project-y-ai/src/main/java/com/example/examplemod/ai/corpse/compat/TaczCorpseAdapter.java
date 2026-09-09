package com.example.examplemod.ai.corpse.compat;

import com.example.examplemod.ai.corpse.NpcCorpseEntity;
import mod.cdv.tnpc.entity.AutoGunOperator;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import java.util.Optional;

/**
 * Bridge to TACZ: NPCs for corpse presentation. Isolated here so the corpse
 * domain never imports the third-party entity type directly.
 */
public final class TaczCorpseAdapter {
    /** Presentation data captured from a dying operator. */
    public record Capture(String skin, boolean slim, int parentId, ItemStack[] equipment) {}

    private TaczCorpseAdapter() {
    }

    /** Capture data of a dying operator, or empty for any other entity. */
    public static Optional<Capture> capture(LivingEntity victim) {
        if (!(victim instanceof AutoGunOperator operator)) {
            return Optional.empty();
        }
        ResourceLocation skin = operator.getPlayerSkin();
        ItemStack[] equipment = new ItemStack[NpcCorpseEntity.SLOTS.length];
        for (int i = 0; i < equipment.length; i++) {
            equipment[i] = operator.getItemBySlot(NpcCorpseEntity.SLOTS[i]).copy();
        }
        return Optional.of(new Capture(skin == null ? "" : skin.toString(),
                operator.isSlim(), operator.getId(), equipment));
    }
}
