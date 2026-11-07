package com.example.examplemod.ai.events;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.extraction.AgropromRaid;
import com.example.examplemod.hideout.HideoutLayout;
import com.example.examplemod.hideout.HideoutService;
import com.example.examplemod.infection.*;
import com.example.examplemod.inventory.ProjectYBackpackInventory;
import com.example.examplemod.inventory.ProjectYWeaponLoadout;
import com.example.examplemod.region.ZoneRegionStore;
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

/** Sealed, pre-rolled loot; consumption transfers its exact contents to a persistent six-slot case. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class AnomalousContainerItem extends Item {
    private final boolean unstable;
    public AnomalousContainerItem(boolean unstable) { super(new Properties().stacksTo(1)); this.unstable = unstable; }
    public static ItemStack sealed(ServerLevel level, boolean unstable) {
        ItemStack stack = new ItemStack((unstable ? AnomalousEventContent.UNSTABLE_CASE : AnomalousEventContent.ARTEFACT_CASE).get());
        NonNullList<ItemStack> items = NonNullList.withSize(AnomalousEventRules.CASE_SLOTS, ItemStack.EMPTY);
        var rewards = RaidEventLoot.eventArtefacts(level, unstable);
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
        if (unstable && !inHideout(owner)) {
            owner.displayClientMessage(Component.literal("Вскрыть контейнер можно в своём убежище."), true);
            return InteractionResultHolder.fail(source);
        }
        if (source.getTag() == null || !source.getTag().contains("SealedContents")) {
            owner.displayClientMessage(Component.literal("Контейнер пуст."), true);
            return InteractionResultHolder.fail(source);
        }
        var opened = AnomalousEventContent.DEVICE.get().create(owner.serverLevel());
        if (opened == null) return InteractionResultHolder.fail(source);
        opened.moveTo(owner.getX(), owner.getY(), owner.getZ(), owner.getYRot(), 0);
        opened.opened(owner, source.getTag().getCompound("SealedContents"));
        if (!owner.serverLevel().addFreshEntity(opened)) return InteractionResultHolder.fail(source);
        source.shrink(1);
        opened.openLoot(owner);
        return InteractionResultHolder.consume(source);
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
