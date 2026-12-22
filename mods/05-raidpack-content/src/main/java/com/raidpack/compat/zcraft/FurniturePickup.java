package com.raidpack.compat.zcraft;

import com.raidpack.ExampleMod;
import com.raidpack.content.ConstructionTools;
import com.raidpack.decor.DecorCrateEvents;
import com.raidpack.decor.DecorCrateStorage;
import com.raidpack.inventory.BackpackInsertion;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;

/** All ZCraft interaction stays here; removal and inventory admission are server-authoritative. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class FurniturePickup {
    private FurniturePickup() { }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void attack(PlayerInteractEvent.LeftClickBlock event) {
        if (!event.getItemStack().is(ConstructionTools.SLEDGEHAMMER.get())) return;
        // Cancel vanilla mining on both sides; only START packets request a server pickup.
        event.setCanceled(true);
        if (event.getAction() != PlayerInteractEvent.LeftClickBlock.Action.START
                || !(event.getEntity() instanceof ServerPlayer player)) return;
        pickup(player, event.getPos());
        player.connection.send(new ClientboundBlockUpdatePacket(player.serverLevel(), event.getPos()));
    }

    public static BlockPos origin(Level level, BlockPos hit) {
        var entity = level.getBlockEntity(hit);
        if (entity != null && entity.getClass().getName().equals(
                "com.zcraft.decorations.block.entity.CollisionProxyBlockEntity")) {
            try {
                Object result = entity.getClass().getMethod("getOrigin").invoke(entity);
                if (result instanceof BlockPos pos && level.hasChunkAt(pos)) return pos.immutable();
            } catch (ReflectiveOperationException error) {
                com.mojang.logging.LogUtils.getLogger().warn("RaidPack: cannot resolve furniture anchor", error);
            }
            return null;
        }
        return hit;
    }

    private static void pickup(ServerPlayer player, BlockPos hit) {
        ServerLevel level = player.serverLevel();
        if (player.isSpectator() || !player.mayBuild() || !level.hasChunkAt(hit)
                || !player.canReach(hit, 0) || !level.getWorldBorder().isWithinBounds(hit) || !level.mayInteract(player, hit)) return;
        BlockPos pos = origin(level, hit);
        if (pos == null || !level.getWorldBorder().isWithinBounds(pos) || !level.mayInteract(player, pos)
                || player.blockActionRestricted(level, pos, player.gameMode.getGameModeForPlayer())) return;
        var state = level.getBlockState(pos);
        var id = ForgeRegistries.BLOCKS.getKey(state.getBlock());
        boolean supported = id != null && (id.getNamespace().equals("zcraft_decorations")
                || com.raidpack.content.HideoutStorageContent.isStorageId(id));
        if (!supported || state.isAir()
                || state.getDestroySpeed(level, pos) < 0 || state.getBlock().asItem() == Items.AIR) return;
        if (player.getCooldowns().isOnCooldown(ConstructionTools.SLEDGEHAMMER.get())) return;
        player.getCooldowns().addCooldown(ConstructionTools.SLEDGEHAMMER.get(), 6);
        if (!DecorCrateEvents.permitsPickup(player, pos) || !level.getBlockState(pos).equals(state)) return;

        ItemStack furniture = new ItemStack(state.getBlock().asItem());
        // Only proxy block entities are expected in this mod; don't discard an unknown real container.
        if (level.getBlockEntity(pos) != null) return;
        var storage = DecorCrateStorage.get(level);
        var contents = storage.getIfExists(pos);
        var incoming = new ArrayList<ItemStack>();
        incoming.add(furniture);
        if (contents != null) for (int slot = 0; slot < contents.getSlots(); slot++) {
            if (!contents.getStackInSlot(slot).isEmpty()) incoming.add(contents.getStackInSlot(slot).copy());
        }
        BackpackInsertion insertion = BackpackInsertion.prepare(player, incoming);
        if (insertion == null) {
            player.displayClientMessage(Component.translatable("message.raidpack.sledgehammer.full"), true);
            return;
        }
        // destroyBlock(false) invokes ZCraft onRemove, which cleans up the owned collision proxies.
        // No playerWillDestroy callback: the proxy callback would otherwise spawn a second furniture drop.
        if (!level.destroyBlock(pos, false, player)) return;
        if (contents != null) for (int slot = 0; slot < contents.getSlots(); slot++) contents.setStackInSlot(slot, ItemStack.EMPTY);
        storage.remove(pos);
        insertion.commit(player);
        player.awardStat(Stats.ITEM_USED.get(ConstructionTools.SLEDGEHAMMER.get()));
        level.playSound(null, pos, net.minecraft.sounds.SoundEvents.ANVIL_HIT,
                net.minecraft.sounds.SoundSource.BLOCKS, .55F, .85F + level.random.nextFloat() * .15F);
    }
}
