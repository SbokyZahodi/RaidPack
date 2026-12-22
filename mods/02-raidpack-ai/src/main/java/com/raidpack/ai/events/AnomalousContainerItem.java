package com.raidpack.ai.events;

import com.raidpack.ExampleMod;
import com.raidpack.extraction.AgropromRaid;
import com.raidpack.hideout.HideoutLayout;
import com.raidpack.hideout.HideoutService;
import com.raidpack.infection.*;
import com.raidpack.inventory.ProjectYBackpackInventory;
import com.raidpack.inventory.ProjectYWeaponLoadout;
import com.raidpack.inventory.InventoryOpenableItem;
import com.raidpack.region.ZoneRegionStore;
import com.raidpack.world.RaidTier;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.List;

/** Sealed, pre-rolled loot; consumption transfers its exact contents to a persistent six-slot case. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class AnomalousContainerItem extends Item implements InventoryOpenableItem {
    private final boolean unstable;
    private final boolean rarePack;
    public AnomalousContainerItem(boolean unstable) { this(unstable, false); }
    public AnomalousContainerItem(boolean unstable, boolean rarePack) {
        super(new Properties().stacksTo(1));
        this.unstable = unstable;
        this.rarePack = rarePack;
    }
    public static ItemStack sealedUnstable(ServerLevel level, RaidTier raidTier) {
        return sealed(AnomalousEventContent.UNSTABLE_CASE.get(), RaidEventLoot.unstableArtefacts(level, raidTier));
    }
    public static ItemStack sealedRarePack(ServerLevel level) {
        return sealed(AnomalousEventContent.RARE_PACK.get(), RaidEventLoot.rareTier2Artefacts(level));
    }
    public static ItemStack sealedRift(ServerLevel level, int locationLevel,
                                       com.raidpack.anomalies.AnomalyType type) {
        return sealed(AnomalousEventContent.ARTEFACT_CASE.get(),
                RaidEventLoot.riftArtefacts(level, locationLevel, type));
    }
    public static ItemStack sealedConvoy(ServerLevel level, RaidTier raidTier) {
        return sealed(AnomalousEventContent.ARTEFACT_CASE.get(),
                RaidEventLoot.convoyArtefacts(level, raidTier));
    }
    private static ItemStack sealed(Item item, List<ItemStack> rewards) {
        ItemStack stack = new ItemStack(item);
        NonNullList<ItemStack> items = NonNullList.withSize(AnomalousEventRules.CASE_SLOTS, ItemStack.EMPTY);
        for (int i = 0; i < rewards.size(); i++) items.set(i, rewards.get(i));
        CompoundTag contents = new CompoundTag();
        ContainerHelper.saveAllItems(contents, items);
        stack.getOrCreateTag().put("SealedContents", contents);
        return stack;
    }
    public static boolean inHideout(ServerPlayer player) {
        if (AgropromRaid.isActive(player) || !HideoutService.applicable(player.serverLevel()) || !HideoutService.owns(player)) return false;
        var safe = ZoneRegionStore.get(player.serverLevel()).find("safe_zone").orElse(null);
        return safe != null && safe.contains(player.level().dimension().location().toString(), player.blockPosition())
                && safe.contains(player.level().dimension().location().toString(), HideoutLayout.BOARD);
    }
    @Override public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack source = player.getItemInHand(hand);
        if (level.isClientSide) return InteractionResultHolder.success(source);
        if (!(player instanceof ServerPlayer owner) || !owner.isAlive() || owner.isSpectator()) return InteractionResultHolder.fail(source);
        Result result = openFromInventory(owner, source);
        if (result != Result.OPENED) {
            owner.displayClientMessage(Component.translatable(result.translationKey()), true);
            return InteractionResultHolder.fail(source);
        }
        return InteractionResultHolder.consume(source);
    }
    @Override public Result openFromInventory(ServerPlayer owner, ItemStack source) {
        if (source.isEmpty() || source.getItem() != this || !owner.isAlive() || owner.isSpectator()) return Result.UNAVAILABLE;
        if (unstable && !inHideout(owner)) {
            return Result.HIDEOUT_REQUIRED;
        }
        if (source.getTag() == null || !source.getTag().contains("SealedContents", net.minecraft.nbt.Tag.TAG_COMPOUND)) {
            return Result.EMPTY;
        }
        var opened = AnomalousEventContent.DEVICE.get().create(owner.serverLevel());
        if (opened == null) return Result.UNAVAILABLE;
        opened.moveTo(owner.getX(), owner.getY(), owner.getZ(), owner.getYRot(), 0);
        CompoundTag contents = source.getTag().getCompound("SealedContents");
        opened.opened(owner, unstable ? currentContents(owner.serverLevel(), contents) : contents);
        if (opened.isEmpty()) return Result.EMPTY;
        if (!owner.serverLevel().addFreshEntity(opened)) return Result.UNAVAILABLE;
        source.shrink(1);
        for (var slot : owner.containerMenu.slots) {
            if (slot.getItem() == source) slot.setChanged();
        }
        // Commit the consumed source (including an equipped quick slot) before
        // loading the inventory snapshot for the new loot screen.
        owner.containerMenu.broadcastChanges();
        owner.closeContainer();
        opened.openLoot(owner);
        if (unstable) {
            com.raidpack.achievement.ProjectYAchievements.onUnstableCaseOpened(owner);
        } else if (!rarePack) {
            ConvoyEventDirector.onCaseOpened(owner, source);
        }
        return Result.OPENED;
    }
    /** Pre-update one-artefact cases have no stored raid tier; use the first tier. */
    private static CompoundTag currentContents(ServerLevel level, CompoundTag sealed) {
        NonNullList<ItemStack> stored = NonNullList.withSize(AnomalousEventRules.CASE_SLOTS, ItemStack.EMPTY);
        ContainerHelper.loadAllItems(sealed, stored);
        int present = 0;
        for (ItemStack item : stored) if (!item.isEmpty()) present++;
        if (present >= AnomalousEventRules.UNSTABLE_ARTEFACTS) return sealed;
        for (int i = 0; i < stored.size(); i++) stored.set(i, ItemStack.EMPTY);
        var rewards = RaidEventLoot.unstableArtefacts(level, RaidTier.SOUTH);
        for (int i = 0; i < rewards.size(); i++) stored.set(i, rewards.get(i));
        CompoundTag refreshed = new CompoundTag();
        ContainerHelper.saveAllItems(refreshed, stored);
        return refreshed;
    }
    private static boolean contains(Container inventory) {
        for (int i = 0; i < inventory.getContainerSize(); i++) if (inventory.getItem(i).is(AnomalousEventContent.UNSTABLE_CASE.get())) return true;
        return false;
    }
    @SubscribeEvent public static void tick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)
                || !player.isAlive() || player.isCreative() || player.isSpectator()) return;
        if (contains(ProjectYBackpackInventory.of(player)) || contains(ProjectYWeaponLoadout.loadFor(player))
                || player.getOffhandItem().is(AnomalousEventContent.UNSTABLE_CASE.get()))
            PlayerInfections.addPerSecond(player, InfectionType.RADIATION, AnomalousEventRules.CARRIED_DOSE, InfectionTier.TIER_4);
    }
}
