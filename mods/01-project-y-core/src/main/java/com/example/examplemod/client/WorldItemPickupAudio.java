package com.example.examplemod.client;

import com.example.examplemod.inventory.ItemPickupCatalog;
import com.example.examplemod.inventory.LootFoleySounds;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.protocol.game.ClientboundTakeItemEntityPacket;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.item.ItemEntity;

/** Replaces only the item contact within the real take-item packet, before its stack is removed. */
public final class WorldItemPickupAudio {
    private WorldItemPickupAudio() { }

    public static void play(ClientLevel level, double x, double y, double z, SoundEvent sound,
                            SoundSource category, float volume, float pitch, boolean delay,
                            ClientboundTakeItemEntityPacket packet) {
        if (sound == SoundEvents.ITEM_PICKUP && level.getEntity(packet.getItemId()) instanceof ItemEntity item) {
            String key = ItemPickupCatalog.named(item.getItem());
            if (key != null) {
                level.playLocalSound(x, y, z, LootFoleySounds.pickup(key), category, .45F, 1.0F, delay);
                return;
            }
        }
        // XP, unknown items, source position and vanilla distance policy stay intact.
        level.playLocalSound(x, y, z, sound, category, volume, pitch, delay);
    }
}
