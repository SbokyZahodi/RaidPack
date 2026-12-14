package com.raidpack.hideout;

import com.raidpack.inventory.ProjectYCurrency;
import com.raidpack.network.ModNetworking;
import com.raidpack.network.ProjectYNotifications;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** A screen session is bound to its real object, distance and monotonically increasing revision. */
public final class HideoutSessions {
    private static final Map<UUID, Session> OPEN = new HashMap<>();

    private static final class Session {
        final UUID token = UUID.randomUUID();
        final String kind;
        final BlockPos pos;
        int revision;
        boolean weaponMode;
        int gunSlot = Integer.MIN_VALUE;
        List<HideoutWorkshop.Armor> weapons = List.of();
        int kits, smallKits, credit;
        Set<String> owned = Set.of();
        ItemStack gun = ItemStack.EMPTY;
        List<HideoutWorkshop.Armor> armors = List.of();

        Session(String kind, BlockPos pos) { this.kind = kind; this.pos = pos; }
    }

    private HideoutSessions() { }

    public static void open(ServerPlayer player, String kind, BlockPos pos) {
        if (!kind.equals("board") && !kind.equals("workshop")) return;
        if (!HideoutService.access(player, kind, pos)) {
            if (kind.equals("board") && !HideoutService.owns(player)) ProjectYNotifications.notify(player, Component.translatable("g2.hideout.other_stalker_shelter"));
            return;
        }
        if (!kind.equals("board") && !HideoutService.state(player).getBoolean(kind)) return;
        player.closeContainer();
        Session session = new Session(kind, pos);
        OPEN.put(player.getUUID(), session);
        sync(player, session, "", true);
    }

    public static void action(ServerPlayer player, HideoutActionPacket packet) {
        Session session = OPEN.get(player.getUUID());
        if (session == null || !session.token.equals(packet.session()) || !HideoutService.access(player, session.kind, session.pos)) return;
        if (!session.kind.equals("board") && !HideoutService.state(player).getBoolean(session.kind)) return;
        if (packet.action().equals("close")) { close(player.getUUID()); return; }
        if (session.revision != packet.revision()) { sync(player, session, "g2.session.state_updated_retry", false); return; }
        if (session.kind.equals("workshop")) {
            if (!player.isAlive() || player.isSpectator()) { close(player.getUUID()); return; }
            boolean armorPaymentChanged = (packet.action().equals("modify")
                    && session.credit != Math.max(0, HideoutService.state(player).getInt("WorkshopCredit")))
                    || (packet.action().equals("modify_branch") && session.smallKits != HideoutWorkshop.smallKits(player))
                    || (packet.action().equals("specialize") && session.kits != HideoutWorkshop.kits(player));
            boolean ownershipChanged = packet.action().equals("attachment")
                    && session.owned.contains(packet.argument()) != (com.raidpack.hideout.compat.TaczWorkshop.ownedSlot(player, packet.argument()) >= 0);
            if (armorPaymentChanged || ownershipChanged) {
                session.revision++;
                sync(player, session, "g2.session.price_changed", false);
                return;
            }
        }
        String error;
        session.revision++;
        switch (packet.action()) {
            case "buy" -> error = session.kind.equals("board") ? HideoutService.purchase(player, packet.argument()) : "g2.session.buy_at_board";
            case "modify" -> error = session.kind.equals("workshop") && !session.weaponMode
                    ? HideoutWorkshop.install(player, packet.argument(), session.armors) : "g2.session.approach_workshop";
            case "modify_branch" -> error = session.kind.equals("workshop") && !session.weaponMode
                    ? HideoutWorkshop.installBranch(player, packet.argument(), session.armors) : "g2.session.approach_workshop";
            case "specialize" -> error = session.kind.equals("workshop") && !session.weaponMode
                    ? HideoutWorkshop.specialize(player, packet.argument(), session.armors) : "g2.session.approach_workshop";
            case "repair" -> error = session.kind.equals("workshop") && !session.weaponMode
                    ? HideoutWorkshop.repair(player, packet.argument(), session.armors) : "g2.session.approach_workshop";
            case "weapon" -> {
                if (!session.kind.equals("workshop")) error = "g2.session.approach_workshop";
                else { session.weaponMode = true; error = ""; }
            }
            case "armor" -> { session.weaponMode = false; error = ""; }
            case "weapon_select" -> {
                error = "g2.weapon.unavailable";
                if (session.kind.equals("workshop") && session.weaponMode) try {
                    int selector = Integer.parseInt(packet.argument());
                    var requested = session.weapons.stream().filter(w -> w.slot() == selector).findFirst().orElse(null);
                    var current = com.raidpack.hideout.compat.TaczWorkshop.target(player, selector);
                    if (requested != null && current != null && ItemStack.matches(requested.stack(), current.stack())) {
                        session.gunSlot = selector;
                        error = "";
                    }
                } catch (NumberFormatException ignored) { }
            }
            case "detach" -> error = session.kind.equals("workshop") && session.weaponMode
                    ? com.raidpack.hideout.compat.TaczWorkshop.remove(player, packet.argument(), session.gun, session.gunSlot)
                    : "g2.session.approach_workshop";
            case "laser" -> error = session.kind.equals("workshop") && session.weaponMode
                    ? com.raidpack.hideout.compat.TaczWorkshop.laser(player, packet.argument(), session.gun, session.gunSlot)
                    : "g2.session.approach_workshop";
            case "attachment" -> error = session.kind.equals("workshop") && session.weaponMode
                    ? com.raidpack.hideout.compat.TaczWorkshop.install(player, packet.argument(), session.gun, session.gunSlot)
                    : "g2.session.approach_workshop";
            default -> error = "g2.session.unknown_action";
        }
        sync(player, session, error, packet.action().equals("weapon") || packet.action().equals("armor") || packet.action().equals("weapon_select"));
    }

    private static void sync(ServerPlayer player, Session s, String message, boolean catalog) {
        var state = HideoutService.state(player);
        var details = new CompoundTag();
        for (String kind : HideoutRules.UPGRADES) {
            details.putBoolean(kind, state.getBoolean(kind));
            if (s.kind.equals("board")) details.putString(kind + "Error", HideoutService.installationError(player, kind));
        }
        details.putBoolean("RadioPlaying", state.getBoolean("RadioPlaying"));
        if (s.kind.equals("workshop")) {
            s.armors = HideoutWorkshop.armors(player);
            details.putInt("Kits", HideoutWorkshop.kits(player));
            details.putInt("SmallKits", HideoutWorkshop.smallKits(player));
            details.putInt("WorkshopCredit", Math.max(0, state.getInt("WorkshopCredit")));
            details.putBoolean("WeaponMode", s.weaponMode);
            s.weapons = com.raidpack.hideout.compat.TaczWorkshop.weapons(player);
            if (s.weapons.stream().noneMatch(w -> w.slot() == s.gunSlot))
                s.gunSlot = s.weapons.isEmpty() ? Integer.MIN_VALUE : s.weapons.get(0).slot();
            var target = com.raidpack.hideout.compat.TaczWorkshop.target(player, s.gunSlot);
            s.gun = target == null ? ItemStack.EMPTY : target.stack().copy();
            details.putInt("WeaponSlot", s.gunSlot);
            details.put("Weapon", s.gun.save(new CompoundTag()));
            var weaponList = new ListTag();
            for (var weapon : s.weapons) {
                var entry = new CompoundTag();
                entry.putInt("Slot", weapon.slot());
                entry.put("Stack", weapon.stack().save(new CompoundTag()));
                weaponList.add(entry);
            }
            details.put("Weapons", weaponList);
            s.kits = HideoutWorkshop.kits(player);
            s.smallKits = HideoutWorkshop.smallKits(player);
            s.credit = Math.max(0, state.getInt("WorkshopCredit"));
            s.owned = com.raidpack.hideout.compat.TaczWorkshop.ownedIds(player);
        }
        List<HideoutSnapshotPacket.Offer> offers = catalog && s.weaponMode
                ? com.raidpack.hideout.compat.TaczWorkshop.catalog(s.gun)
                : List.of();
        ModNetworking.sendToPlayer(player, new HideoutSnapshotPacket(s.token, s.revision, s.kind, s.pos,
                ProjectYCurrency.getRoubles(player), false, false, 0L, "", "", List.of(),
                message, catalog, offers, details, s.armors));
    }

    public static void tick(ServerPlayer player) {
        Session session = OPEN.get(player.getUUID());
        if (session == null) return;
        if (!HideoutService.access(player, session.kind, session.pos)) { close(player.getUUID()); return; }
        if (player.tickCount % 20 == 0) {
            var selectedTarget = com.raidpack.hideout.compat.TaczWorkshop.target(player, session.gunSlot);
            boolean gunChanged = session.weaponMode && (!ItemStack.matches(session.gun,
                    selectedTarget == null ? ItemStack.EMPTY : selectedTarget.stack())
                    || !sameArmors(session.weapons, com.raidpack.hideout.compat.TaczWorkshop.weapons(player)));
            boolean pricesChanged = session.kind.equals("workshop") && (session.kits != HideoutWorkshop.kits(player)
                    || session.smallKits != HideoutWorkshop.smallKits(player)
                    || session.credit != Math.max(0, HideoutService.state(player).getInt("WorkshopCredit"))
                    || !session.owned.equals(com.raidpack.hideout.compat.TaczWorkshop.ownedIds(player)));
            if (session.kind.equals("workshop") && (!sameArmors(session.armors, HideoutWorkshop.armors(player)) || gunChanged || pricesChanged)) session.revision++;
            sync(player, session, "", gunChanged);
        }
    }

    private static boolean sameArmors(List<HideoutWorkshop.Armor> a, List<HideoutWorkshop.Armor> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) if (a.get(i).slot() != b.get(i).slot()
                || !ItemStack.matches(a.get(i).stack(), b.get(i).stack())) return false;
        return true;
    }

    public static void close(UUID id) { OPEN.remove(id); }

    public static void clear() { OPEN.clear(); }
}
