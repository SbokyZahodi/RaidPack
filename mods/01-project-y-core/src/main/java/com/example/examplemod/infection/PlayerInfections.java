package com.example.examplemod.infection;

import com.example.examplemod.ExampleMod;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Server-authoritative persistent contamination state for one player. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class PlayerInfections {
    private static final String ROOT_KEY = "project_y_infections";

    private PlayerInfections() {
    }

    public static InfectionLevels get(Player player) {
        if (player == null) {
            return InfectionLevels.zero();
        }
        CompoundTag data = player.getPersistentData().getCompound(ROOT_KEY);
        return new InfectionLevels(
                data.getInt(InfectionType.BIO.id()),
                data.getInt(InfectionType.THERMAL.id()),
                data.getInt(InfectionType.RADIATION.id()),
                data.getInt(InfectionType.PSI.id()));
    }

    public static InfectionLevels add(ServerPlayer player, InfectionType type, int amount) {
        InfectionLevels current = get(player);
        if (player == null || player.level().isClientSide || type == null || amount <= 0) {
            return current;
        }
        InfectionLevels updated = current.add(type, amount);
        persist(player, updated);
        return updated;
    }

    /** Lowers one contamination channel, floored at zero (medical treatment). */
    public static InfectionLevels reduce(ServerPlayer player, InfectionType type, int amount) {
        InfectionLevels current = get(player);
        if (player == null || player.level().isClientSide || type == null || amount <= 0) {
            return current;
        }
        InfectionLevels updated = current.reduce(type, amount);
        persist(player, updated);
        return updated;
    }

    private static void persist(ServerPlayer player, InfectionLevels updated) {
        CompoundTag data = new CompoundTag();
        data.putInt(InfectionType.BIO.id(), updated.bio());
        data.putInt(InfectionType.THERMAL.id(), updated.thermal());
        data.putInt(InfectionType.RADIATION.id(), updated.radiation());
        data.putInt(InfectionType.PSI.id(), updated.psi());
        player.getPersistentData().put(ROOT_KEY, data);
    }

    @SubscribeEvent
    public static void onClone(PlayerEvent.Clone event) {
        CompoundTag source = event.getOriginal().getPersistentData();
        if (source.contains(ROOT_KEY, Tag.TAG_COMPOUND)) {
            event.getEntity().getPersistentData().put(ROOT_KEY,
                    source.getCompound(ROOT_KEY).copy());
        }
    }
}
