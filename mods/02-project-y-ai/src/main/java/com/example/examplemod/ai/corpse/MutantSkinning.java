package com.example.examplemod.ai.corpse;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.network.ModNetworking;
import com.example.examplemod.network.ProjectYNotifications;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Server owns the corpse reservation, cancellation and the single loot/sound contact event. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class MutantSkinning {
    private record Cut(ServerPlayer player, MutantCorpseEntity corpse, long start, int slot,
                       ItemStack held, HumanoidArm arm, SkinningContact contact) { }
    private static final Map<UUID, Cut> CUTS = new HashMap<>();
    private static final Map<UUID, Long> RETURN_UNTIL = new HashMap<>();
    private MutantSkinning() { }

    public static void start(ServerPlayer player, MutantCorpseEntity corpse) {
        if (CUTS.containsKey(player.getUUID()) || !valid(player, corpse) || player.isUsingItem()
                || player.level().getGameTime() < RETURN_UNTIL.getOrDefault(player.getUUID(), Long.MIN_VALUE)) return;
        RETURN_UNTIL.remove(player.getUUID());
        if (corpse.isEmpty()) {
            ProjectYNotifications.notify(player, "С мутанта больше нечего срезать.");
            return;
        }
        if (CUTS.values().stream().anyMatch(c -> c.corpse == corpse)) return;
        long start = player.level().getGameTime();
        CUTS.put(player.getUUID(), new Cut(player, corpse, start, player.getInventory().selected,
                player.getMainHandItem().copy(), player.getMainArm(), new SkinningContact()));
        sync(player, start, false);
    }

    private static boolean valid(ServerPlayer player, MutantCorpseEntity corpse) {
        return player.isAlive() && !player.isRemoved() && !player.isSpectator() && !corpse.isRemoved()
                && player.level() == corpse.level() && player.containerMenu == player.inventoryMenu
                && corpse.getBoundingBox().distanceToSqr(player.getEyePosition()) <= 25;
    }

    public static void cancel(ServerPlayer player, long expectedStart) {
        Cut cut = CUTS.get(player.getUUID());
        if (cut == null || cut.start != expectedStart) return;
        CUTS.remove(player.getUUID());
        RETURN_UNTIL.put(player.getUUID(), player.level().getGameTime()+SkinningMotion.RETURN_TICKS);
        sync(player, cut.start, true);
    }

    private static void sync(ServerPlayer player, long start, boolean cancel) {
        ModNetworking.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player),
                new SkinningSyncPacket(player.getUUID(), start, cancel));
    }

    @SubscribeEvent
    public static void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        var iterator = CUTS.values().iterator();
        while (iterator.hasNext()) {
            Cut cut = iterator.next();
            ServerPlayer player = cut.player;
            long age = player.level().getGameTime() - cut.start;
            boolean valid = valid(player, cut.corpse) && !player.isUsingItem()
                    && cut.slot == player.getInventory().selected && cut.arm == player.getMainArm()
                    && ItemStack.isSameItemSameTags(cut.held, player.getMainHandItem());
            if (!valid || age < 0) {
                iterator.remove();
                RETURN_UNTIL.put(player.getUUID(), player.level().getGameTime()+SkinningMotion.RETURN_TICKS);
                if (!player.isRemoved()) sync(player, cut.start, true);
                continue;
            }
            if (cut.contact.advance(age) && !cut.corpse.isEmpty()) cut.corpse.finishCut(player);
            if (age >= SkinningMotion.DURATION) iterator.remove();
        }
    }

    @SubscribeEvent
    public static void stopped(net.minecraftforge.event.server.ServerStoppedEvent event) { CUTS.clear(); RETURN_UNTIL.clear(); }
}
