package com.example.examplemod.hideout;

import com.example.examplemod.inventory.ProjectYCurrency;
import com.example.examplemod.network.ModNetworking;
import com.example.examplemod.network.ProjectYNotifications;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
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
        int kits, credit;
        Set<String> owned = Set.of();
        ItemStack gun = ItemStack.EMPTY;
        List<HideoutWorkshop.Armor> armors = List.of();

        Session(String kind, BlockPos pos) { this.kind = kind; this.pos = pos; }
    }

    private HideoutSessions() { }

    public static void open(ServerPlayer player, String kind, BlockPos pos) {
        if (!kind.equals("board") && !kind.equals("workshop")) return;
        if (!HideoutService.access(player, kind, pos)) {
            if (kind.equals("board") && !HideoutService.owns(player)) ProjectYNotifications.notify(player, "Это убежище другого сталкера.");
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
        if (session.revision != packet.revision()) { sync(player, session, "Состояние обновилось. Повторите действие.", false); return; }
        if (session.kind.equals("workshop")) {
            if (!player.isAlive() || player.isSpectator()) { close(player.getUUID()); return; }
            boolean armorPaymentChanged = packet.action().equals("modify") && (session.kits != HideoutWorkshop.kits(player)
                    || session.credit != Math.max(0, HideoutService.state(player).getInt("WorkshopCredit")));
            boolean ownershipChanged = packet.action().equals("attachment")
                    && session.owned.contains(packet.argument()) != (com.example.examplemod.hideout.compat.TaczWorkshop.ownedSlot(player, packet.argument()) >= 0);
            if (armorPaymentChanged || ownershipChanged) {
                session.revision++;
                sync(player, session, "Стоимость изменилась. Выберите заново.", false);
                return;
            }
        }
        String error;
        session.revision++;
        switch (packet.action()) {
            case "buy" -> error = session.kind.equals("board") ? HideoutService.purchase(player, packet.argument()) : "Покупка доступна у стенда обустройства.";
            case "modify" -> error = session.kind.equals("workshop") && !session.weaponMode
                    ? HideoutWorkshop.install(player, packet.argument(), session.armors) : "Подойдите к мастерской.";
            case "repair" -> error = session.kind.equals("workshop") && !session.weaponMode
                    ? HideoutWorkshop.repair(player, packet.argument(), session.armors) : "Подойдите к мастерской.";
            case "weapon" -> {
                if (!session.kind.equals("workshop")) error = "Подойдите к мастерской.";
                else { session.weaponMode = true; error = ""; }
            }
            case "armor" -> { session.weaponMode = false; error = ""; }
            case "weapon_select" -> {
                error = "Оружие недоступно.";
                if (session.kind.equals("workshop") && session.weaponMode) try {
                    int selector = Integer.parseInt(packet.argument());
                    var requested = session.weapons.stream().filter(w -> w.slot() == selector).findFirst().orElse(null);
                    var current = com.example.examplemod.hideout.compat.TaczWorkshop.target(player, selector);
                    if (requested != null && current != null && ItemStack.matches(requested.stack(), current.stack())) {
                        session.gunSlot = selector;
                        error = "";
                    }
                } catch (NumberFormatException ignored) { }
            }
            case "detach" -> error = session.kind.equals("workshop") && session.weaponMode
                    ? com.example.examplemod.hideout.compat.TaczWorkshop.remove(player, packet.argument(), session.gun, session.gunSlot)
                    : "Подойдите к мастерской.";
            case "laser" -> error = session.kind.equals("workshop") && session.weaponMode
                    ? com.example.examplemod.hideout.compat.TaczWorkshop.laser(player, packet.argument(), session.gun, session.gunSlot)
                    : "Подойдите к мастерской.";
            case "attachment" -> error = session.kind.equals("workshop") && session.weaponMode
                    ? com.example.examplemod.hideout.compat.TaczWorkshop.install(player, packet.argument(), session.gun, session.gunSlot)
                    : "Подойдите к мастерской.";
            default -> error = "Неизвестное действие.";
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
            details.putInt("WorkshopCredit", Math.max(0, state.getInt("WorkshopCredit")));
            details.putBoolean("WeaponMode", s.weaponMode);
            s.weapons = com.example.examplemod.hideout.compat.TaczWorkshop.weapons(player);
            if (s.weapons.stream().noneMatch(w -> w.slot() == s.gunSlot))
                s.gunSlot = s.weapons.isEmpty() ? Integer.MIN_VALUE : s.weapons.get(0).slot();
            var target = com.example.examplemod.hideout.compat.TaczWorkshop.target(player, s.gunSlot);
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
            s.credit = Math.max(0, state.getInt("WorkshopCredit"));
            s.owned = com.example.examplemod.hideout.compat.TaczWorkshop.ownedIds(player);
        }
        List<HideoutSnapshotPacket.Offer> offers = catalog && s.weaponMode
                ? com.example.examplemod.hideout.compat.TaczWorkshop.catalog(s.gun)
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
            var selectedTarget = com.example.examplemod.hideout.compat.TaczWorkshop.target(player, session.gunSlot);
            boolean gunChanged = session.weaponMode && (!ItemStack.matches(session.gun,
                    selectedTarget == null ? ItemStack.EMPTY : selectedTarget.stack())
                    || !sameArmors(session.weapons, com.example.examplemod.hideout.compat.TaczWorkshop.weapons(player)));
            boolean pricesChanged = session.kind.equals("workshop") && (session.kits != HideoutWorkshop.kits(player)
                    || session.credit != Math.max(0, HideoutService.state(player).getInt("WorkshopCredit"))
                    || !session.owned.equals(com.example.examplemod.hideout.compat.TaczWorkshop.ownedIds(player)));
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
