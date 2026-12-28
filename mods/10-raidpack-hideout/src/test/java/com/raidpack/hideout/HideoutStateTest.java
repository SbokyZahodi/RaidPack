package com.raidpack.hideout;

import com.raidpack.geometry.StaticBlockModelGeometry;
import com.raidpack.hideout.compat.TaczWorkshop;
import com.raidpack.hideout.compat.ZcraftHideoutCompat;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.tacz.guns.api.item.attachment.AttachmentType;
import io.netty.buffer.Unpooled;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipFile;

import static com.raidpack.hideout.client.WorkshopLayout.*;

/** Registry/data fixtures only. Does not start a game, server, UI or simulation. */
public final class HideoutStateTest {
    public static void main(String[] args) throws Exception {
        geometryAndPrice();
        unavailableModelIsolation();
        if (args.length > 0) installedEquipmentGeometry(args[0]);
        if (args.length > 0) compactReservations(args[0]);
        SharedConstants.tryDetectVersion();
        var bootstrapped = Bootstrap.class.getDeclaredField("isBootstrapped");
        bootstrapped.setAccessible(true);
        bootstrapped.setBoolean(null, true);
        BuiltInRegistries.bootStrap();
        net.minecraftforge.registries.GameData.vanillaSnapshot();
        characterLedger();
        armorModules();
        remainingUpgrades();
        radioTimeline();
        radioResumeState();
        workshopEconomy();
        workshopLayout();
        com.raidpack.hideout.client.compat.WorkshopGunViewTest.verify();
        com.raidpack.hideout.client.compat.WorkshopAttachmentSoundsTest.verify();
        shipmentWithdrawal();
        packetLimits();
        introScenario();
        progressionAndStorageRules();
        radioForecast();
        System.out.println("Shelter checks passed: radio and workshop stations, progression stages, cassette unlocking, attachment tiers, specialized storage rules, model/table geometry, armor NBT/durability, radio playlist state, radio forecast, persisted partial shipments, stale access, intro cutscene curves and packet bounds. No game started.");
    }

    private static void workshopEconomy() {
        require(HideoutWorkshop.quote(17_000, 0, 0).equals(new HideoutWorkshop.Quote(17_000, 0, 0)), "cash only");
        require(HideoutWorkshop.quote(3_000, 0, 1).equals(new HideoutWorkshop.Quote(3_000, 0, 0)), "kits are reserved for specializations, not tree nodes");
        require(HideoutWorkshop.quote(200_000, 0, 3).equals(new HideoutWorkshop.Quote(200_000, 0, 0)), "expensive tree node stays cash-only even with kits");
        require(HideoutWorkshop.quote(17_000, 4_000, 2).equals(new HideoutWorkshop.Quote(13_000, 0, 4_000)), "tree node spends legacy credit and keeps kits untouched");
        require(HideoutWorkshop.quote(17_000, 4_000, 0).equals(new HideoutWorkshop.Quote(13_000, 0, 4_000)), "cash scenario spends legacy credit");
        require(HideoutWorkshop.quote(3_000, 4_000, 0).equals(new HideoutWorkshop.Quote(0, 0, 3_000)), "legacy credit only spends price");
        require(HideoutWorkshop.quote(0, 4_000, 3).equals(new HideoutWorkshop.Quote(0, 0, 0)), "free upgrade spends neither");
        int[] magazinePrices = {25_000, 40_000, 70_000};
        for (int level = 1; level <= magazinePrices.length; level++) {
            for (String family : List.of("extended_mag", "light_extended_mag", "shotgun_extended_mag", "sniper_extended_mag")) {
                require(TaczWorkshop.price(new ResourceLocation("tacz", family + "_" + level),
                        AttachmentType.EXTENDED_MAG, level) == magazinePrices[level - 1],
                        "ordinary magazine price: " + family + " level " + level);
            }
        }
        require(attachmentPrice("scope_acog_ta31", AttachmentType.SCOPE)
                > attachmentPrice("grip_rk6", AttachmentType.GRIP), "optics cost more than basic grips");
        require(attachmentPrice("scope_hamr", AttachmentType.SCOPE)
                > attachmentPrice("scope_acog_ta31", AttachmentType.SCOPE), "zoom modes and accuracy affect optics price");
        require(attachmentPrice("grip_vertical_ranger", AttachmentType.GRIP)
                > attachmentPrice("grip_vertical_talon", AttachmentType.GRIP), "stronger recoil control costs more");
        require(attachmentPrice("grip_rk6", AttachmentType.GRIP)
                > attachmentPrice("grip_cobra", AttachmentType.GRIP), "ADS + hipfire grip costs more than ADS-only grip");
        require(attachmentPrice("muzzle_silencer_wraith", AttachmentType.MUZZLE)
                > attachmentPrice("muzzle_silencer_mirage", AttachmentType.MUZZLE), "silencers have distinct prices");
        require(attachmentPrice("muzzle_silencer_mirage", AttachmentType.MUZZLE)
                > attachmentPrice("muzzle_silencer_phantom_s1", AttachmentType.MUZZLE), "headshot silencer outprices range-only silencer");
        require(attachmentPrice("muzzle_silencer_knight_qd", AttachmentType.MUZZLE)
                > attachmentPrice("muzzle_silencer_ptilopsis", AttachmentType.MUZZLE), "recoil + ADS accuracy silencer outprices hipfire silencer");
        require(attachmentPrice("stock_hk_slim_line", AttachmentType.STOCK)
                > attachmentPrice("stock_m4ss", AttachmentType.STOCK)
                && attachmentPrice("stock_m4ss", AttachmentType.STOCK)
                > attachmentPrice("stock_ripstock", AttachmentType.STOCK), "stock prices follow recoil control");
        require(attachmentPrice("laser_lopro", AttachmentType.LASER)
                > attachmentPrice("laser_peq15", AttachmentType.LASER)
                && attachmentPrice("laser_peq15", AttachmentType.LASER)
                > attachmentPrice("laser_compact", AttachmentType.LASER)
                && attachmentPrice("laser_compact", AttachmentType.LASER)
                > attachmentPrice("laser_nightstick", AttachmentType.LASER), "laser prices reflect accuracy and ADS bonuses");
    }

    private static int attachmentPrice(String id, AttachmentType type) {
        return TaczWorkshop.price(new ResourceLocation("tacz", id), type, 0);
    }

    private static void workshopLayout() {
        // Geometry only: no Screen is instantiated and no game renderer is started.
        require(FOOTER.contains(INSTALL.x(), INSTALL.y()) && FOOTER.contains(INSTALL.right() - 1, INSTALL.bottom() - 1),
                "the install action fits in the footer");
        require(HEADER.contains(ARMOR_TAB.x(), ARMOR_TAB.y()) && HEADER.contains(ARMOR_TAB.right() - 1, ARMOR_TAB.bottom() - 1)
                        && HEADER.contains(GUN_TAB.x(), GUN_TAB.y()) && HEADER.contains(GUN_TAB.right() - 1, GUN_TAB.bottom() - 1)
                        && HEADER.contains(STORAGE_TAB.x(), STORAGE_TAB.y()) && HEADER.contains(STORAGE_TAB.right() - 1, STORAGE_TAB.bottom() - 1),
                "all three workshop tabs fit inside the header");
        require(ARMOR_TAB.right() + 8 <= GUN_TAB.x() && GUN_TAB.right() + 8 <= STORAGE_TAB.x(),
                "workshop tabs stay clearly separated");
        require(ARMOR_TAB.x() >= 300 && STORAGE_TAB.right() <= 1020,
                "workshop tabs leave generous clearance for the left title and right balance");
        require(REPAIR.y() > RADIAL_CENTER_Y + 140 && REPAIR.bottom() < FOOTER.y(),
                "the repair button sits below the suit durability arc and above the footer");
        for (int branches : new int[]{1, 4}) {
            List<RadialPoint> placed = new ArrayList<>();
            for (var branch : com.raidpack.armor.ArmorProgression.Branch.values()) {
                if (branches == 1 && branch != com.raidpack.armor.ArmorProgression.Branch.UTILITY) continue;
                var p1 = radialNode(branch, branches, 1, 0, false);
                var p2 = radialNode(branch, branches, 2, 0, false);
                var p3a = radialNode(branch, branches, 3, 0, true);
                var p3b = radialNode(branch, branches, 3, 1, true);
                var p3Single = radialNode(branch, branches, 3, 0, false);
                for (var pt : List.of(p1, p2, p3a, p3b)) {
                    require(pt.x() - RADIAL_NODE_RADIUS > STATS_LEFT + STATS_WIDTH + 20
                                    && pt.x() + RADIAL_NODE_RADIUS < WIDTH - 40,
                            "radial node stays clear of left stats and right edge");
                    require(pt.y() - RADIAL_NODE_RADIUS > HEADER.bottom() + 4
                                    && pt.y() + RADIAL_NODE_RADIUS < FOOTER.y(),
                            "radial node fits vertically between header and footer");
                    require(!REPAIR.contains(pt.x(), pt.y()), "radial node does not overlap repair button");
                    for (int s = 0; s < com.raidpack.armor.ArmorProgression.Specialization.PLAYABLE.size(); s++) {
                        var card = specCard(s);
                        require(pt.x() + RADIAL_NODE_RADIUS + 8 <= card.x(),
                                "radial node stays clear of specialization panel");
                    }
                    for (var other : placed) {
                        double dist = Math.hypot(pt.x() - other.x(), pt.y() - other.y());
                        require(dist >= RADIAL_NODE_RADIUS * 2.0 + 8.0,
                                "radial nodes stay separated without overlapping hit regions");
                    }
                    placed.add(pt);
                }
                require(!p3a.contains(p3b.x(), p3b.y(), RADIAL_NODE_RADIUS)
                                && p3b.contains(p3b.x(), p3b.y(), RADIAL_NODE_RADIUS),
                        "second fork cannot hit the first");
                require(p3Single.y() - RADIAL_NODE_RADIUS > HEADER.bottom() + 4
                                && p3Single.y() + RADIAL_NODE_RADIUS < FOOTER.y(),
                        "unforked tier 3 node stays within screen bounds");
            }
        }
        for (int s = 0; s < com.raidpack.armor.ArmorProgression.Specialization.PLAYABLE.size(); s++) {
            var card = specCard(s);
            require(card.right() <= WIDTH - 40 && card.y() > HEADER.bottom() + 20 && card.bottom() < FOOTER.y() - 20,
                    "specialization card fits cleanly inside workshop panel");
            if (s > 0) {
                require(card.y() >= specCard(s - 1).bottom() + 8, "specialization cards stay separated");
            }
        }
    }

    private static void remainingUpgrades() {
        require(HideoutRules.UPGRADES.equals(List.of("radio", "workshop", "laptop", "medbay")),
                "Radio, workshop, laptop and medbay are purchasable");
        require(HideoutRules.price("radio") == 50_000 && HideoutRules.price("workshop") == 100_000
                        && HideoutRules.price("laptop") == 45_000 && HideoutRules.price("medbay") == 40_000,
                "Station budgets");
        require(HideoutRules.title("radio").equals("g2.radio.title")
                        && HideoutRules.title("workshop").equals("g2.workshop.title")
                        && HideoutRules.title("laptop").equals("g2.laptop.title")
                        && HideoutRules.title("medbay").equals("g2.medbay.title"),
                "Station titles");
        require(HideoutRadio.TRACK_TITLES.equals(List.of("g2.radio.track.kino_cigarette_pack", "g2.radio.track.lumen_three_paths",
                "g2.radio.track.moral_code_first_snow", "g2.radio.track.mikhail_krug_vladimir_central",
                "g2.radio.track.pyatiletka_shira_abakan", "g2.radio.track.alliance_at_dawn", "g2.radio.track.kino_blood_group",
                "g2.radio.track.firelake_time_to_live", "g2.radio.track.dispetcher_2000_bucks",
                "g2.radio.track.vodkasalo_choice")), "Radio playlist keeps ten tracks in order");
        for (String retired : List.of("kitchen", "laboratory")) {
            expectFailure(() -> HideoutRules.price(retired));
            require(HideoutLayout.equipment(retired).isEmpty(), "Retired upgrade places no equipment: " + retired);
            require(HideoutLayout.SITES.stream().noneMatch(s -> s.id().equals(retired)),
                    "Retired upgrade reserves no site: " + retired);
        }
        AABB dose = new AABB(.2, 1, .4, .8, 1.5, .6);
        require(HideoutSupports.onSurface(List.of(dose), List.of(new AABB(0, .9, 0, 1, 1, 1))), "Planned table can support radio before either exists");
        require(!HideoutSupports.onSurface(List.of(dose), List.of(new AABB(0, .9, 0, 1, .99, 1))), "Floating device must be rejected");
        require(!HideoutSupports.onSurface(List.of(dose), List.of(new AABB(.3, .9, 0, 1, 1, 1))), "Overhanging device foot must be rejected");
    }

    /** Autonomous broadcast schedule: shuffled cycles, no seam repeats, interludes, and continuous clock. */
    private static void radioTimeline() {
        long seed = 0x1234_5678_9ABC_DEF0L;

        // Every cycle plays all 10 tracks once; adjacent cycles never repeat the boundary track.
        int[] firstCycle = RadioSchedule.cycleOrder(seed, 0L);
        boolean sawDifferentOrder = false;
        int prevLast = -1;
        for (long c = 0L; c < 200L; c++) {
            int[] order = RadioSchedule.cycleOrder(seed, c);
            require(order.length == RadioSchedule.TRACK_COUNT, "Cycle order must contain all tracks");
            boolean[] seen = new boolean[RadioSchedule.TRACK_COUNT];
            for (int t : order) {
                require(t >= 0 && t < RadioSchedule.TRACK_COUNT && !seen[t],
                        "Cycle " + c + " must be a bijection of 0..9");
                seen[t] = true;
            }
            if (c > 0L) {
                require(order[0] != prevLast, "Cycle boundary must never repeat last track: cycle " + c);
                if (!java.util.Arrays.equals(order, firstCycle)) sawDifferentOrder = true;
            }
            prevLast = order[order.length - 1];
        }
        require(sawDifferentOrder, "Shuffled cycles must vary across cycles");

        // O(1) far-future cycle boundary still avoids repeat.
        long farCycle = 1_000_000L;
        int farPrevLast = RadioSchedule.cycleOrder(seed, farCycle - 1L)[RadioSchedule.TRACK_COUNT - 1];
        int farNextFirst = RadioSchedule.cycleOrder(seed, farCycle)[0];
        require(farNextFirst != farPrevLast, "Far-future cycle boundary must also avoid repeat");

        // Slot transitions: track -> interlude -> next track at exact tick boundaries.
        int t0 = firstCycle[0];
        long t0Len = RadioSchedule.TRACK_DURATION_TICKS[t0];
        int t1 = firstCycle[1];

        var s = RadioSchedule.sample(seed, 0L);
        require(s.cycle() == 0L && s.slot() == 0 && s.track() == t0
                && s.phase() == RadioSchedule.Phase.TRACK && s.phaseOffsetTicks() == 0L,
                "Broadcast starts at tick 0 of first shuffled track");

        s = RadioSchedule.sample(seed, t0Len - 1L);
        require(s.track() == t0 && s.phase() == RadioSchedule.Phase.TRACK && s.phaseOffsetTicks() == t0Len - 1L,
                "Track stays active through its final tick");

        s = RadioSchedule.sample(seed, t0Len);
        require(s.track() == t0 && s.phase() == RadioSchedule.Phase.INTERLUDE && s.phaseOffsetTicks() == 0L,
                "Interlude starts immediately after track end");

        s = RadioSchedule.sample(seed, t0Len + RadioSchedule.INTERLUDE_TICKS - 1L);
        require(s.phase() == RadioSchedule.Phase.INTERLUDE
                && s.phaseOffsetTicks() == RadioSchedule.INTERLUDE_TICKS - 1L,
                "Interlude lasts exactly INTERLUDE_TICKS");

        s = RadioSchedule.sample(seed, t0Len + RadioSchedule.INTERLUDE_TICKS);
        require(s.cycle() == 0L && s.slot() == 1 && s.track() == t1
                && s.phase() == RadioSchedule.Phase.TRACK && s.phaseOffsetTicks() == 0L,
                "Next track starts at offset 0 right after interlude");

        // Returning after a 15-minute raid (18,000 ticks) lands several tracks ahead mid-song.
        var afterRaid = RadioSchedule.sample(seed, 18_000L);
        require(afterRaid.slot() >= 2 && afterRaid.track() != t0,
                "Long absence advances through multiple tracks independently of the player");

        // Cycle wrap lands on cycle 1 slot 0 with no seam repeat.
        var wrapped = RadioSchedule.sample(seed, RadioSchedule.CYCLE_TICKS);
        require(wrapped.cycle() == 1L && wrapped.slot() == 0
                && wrapped.track() != firstCycle[RadioSchedule.TRACK_COUNT - 1]
                && wrapped.phase() == RadioSchedule.Phase.TRACK && wrapped.phaseOffsetTicks() == 0L,
                "Cycle wrap lands cleanly on next cycle's first track without repeating");

        // Manual skip and legacy migration.
        CompoundTag legacy = new CompoundTag();
        legacy.putBoolean("radio", true);
        legacy.putInt("RadioTrack", 3);
        legacy.putLong("RadioTrackStart", 4_000L);
        legacy.putBoolean("RadioPaused", true);
        legacy.putLong("RadioEpoch", 9L);
        UUID owner = UUID.randomUUID();
        require(HideoutRadio.ensureInitialized(legacy, owner, 10_000L), "Legacy radio state migrates once");
        require(!legacy.contains("RadioPaused") && !legacy.contains("RadioEpoch")
                && !legacy.contains("RadioTrack") && !legacy.contains("RadioTrackStart")
                && legacy.contains(HideoutRadio.SEED) && legacy.contains(HideoutRadio.CLOCK_OFFSET)
                && legacy.getBoolean(HideoutRadio.PLAYING),
                "Migration strips legacy keys and preserves enabled state");

        // Skipping 10 times visits all 10 tracks cleanly at offset 0 when all cassettes are unlocked.
        CompoundTag station = new CompoundTag();
        station.putBoolean("radio", true);
        station.putBoolean(HideoutRadio.PLAYING, true);
        station.putInt(HideoutRadio.UNLOCKED_MASK, RadioSchedule.ALL_TRACKS_MASK);
        station.putLong(HideoutRadio.SEED, seed);
        station.putLong(HideoutRadio.CLOCK_OFFSET, -1_000L);
        long now = 1_000L + 1_234L; // mid-track 0
        int first = HideoutRadio.currentSample(station, now).track();
        boolean[] visited = new boolean[RadioSchedule.TRACK_COUNT];
        visited[first] = true;
        for (int step = 1; step < RadioSchedule.TRACK_COUNT; step++) {
            var next = HideoutRadio.advanceTrack(station, now);
            require(next.phase() == RadioSchedule.Phase.TRACK && next.phaseOffsetTicks() == 0L,
                    "Manual skip lands at offset 0 of next track");
            require(!visited[next.track()], "Skipping across a cycle visits each track once");
            visited[next.track()] = true;
        }

        // Powering off does not freeze the station clock: turning back on later rejoins live air.
        long savedOffset = station.getLong(HideoutRadio.CLOCK_OFFSET);
        station.putBoolean(HideoutRadio.PLAYING, false);
        long later = now + 15_000L;
        station.putBoolean(HideoutRadio.PLAYING, true);
        require(station.getLong(HideoutRadio.CLOCK_OFFSET) == savedOffset,
                "Power toggle must not reset or pause the broadcast clock");
        require(HideoutRadio.currentSample(station, later).slotId() > HideoutRadio.currentSample(station, now).slotId(),
                "Turning receiver back on rejoins live broadcast further down the schedule");

        // Direct track selection jumps to offset 0 of any unlocked track and rejects locked tracks.
        CompoundTag starterRadio = new CompoundTag();
        starterRadio.putBoolean("radio", true);
        starterRadio.putBoolean(HideoutRadio.PLAYING, false);
        starterRadio.putInt(HideoutRadio.UNLOCKED_MASK, RadioSchedule.DEFAULT_UNLOCKED_MASK);
        starterRadio.putLong(HideoutRadio.SEED, seed);
        starterRadio.putLong(HideoutRadio.CLOCK_OFFSET, -1_000L);
        require(HideoutRadio.selectTrack(starterRadio, now, 6) == null,
                "Locked cassette track must be rejected by selectTrack");
        require(!starterRadio.getBoolean(HideoutRadio.PLAYING),
                "Rejected track selection must not power on the receiver");
        var picked = HideoutRadio.selectTrack(starterRadio, now, 2);
        require(picked != null && picked.track() == 2
                        && picked.phase() == RadioSchedule.Phase.TRACK
                        && picked.phaseOffsetTicks() == 0L
                        && starterRadio.getBoolean(HideoutRadio.PLAYING),
                "Selecting an unlocked track powers on the radio and starts at offset 0");
    }

    /** The remembered on/off switch survives a relog, including legacy stations. */
    private static void radioResumeState() {
        CompoundTag off = new CompoundTag();
        off.putBoolean("RadioPlaying", false);
        require(!HideoutRadio.enabledOnResume(off) && off.contains("RadioPlaying") && !off.getBoolean("RadioPlaying"),
                "A stored off radio stays off when the player returns");

        CompoundTag on = new CompoundTag();
        on.putBoolean("RadioPlaying", true);
        require(HideoutRadio.enabledOnResume(on) && on.getBoolean("RadioPlaying"),
                "A stored on radio resumes when the player returns");

        CompoundTag legacy = new CompoundTag();
        require(HideoutRadio.enabledOnResume(legacy) && legacy.contains("RadioPlaying")
                        && legacy.getBoolean("RadioPlaying"),
                "A legacy station without a switch starts on and records it");
    }

    private static void armorModules() {
        ItemStack original = new ItemStack(Items.DIAMOND_CHESTPLATE);
        original.setDamageValue(123);
        original.getOrCreateTag().putString("CustomOwner", "retained");
        original.enchant(net.minecraft.world.item.enchantment.Enchantments.UNBREAKING, 2);
        ItemStack modified = com.raidpack.armor.ArmorModifications.install(original, "lightweight");
        require(com.raidpack.armor.ArmorModifications.module(original).isEmpty(), "Preview must not mutate original armor");
        require(modified.getDamageValue() == 123 && modified.getTag().getString("CustomOwner").equals("retained")
                && modified.getEnchantmentTags().equals(original.getEnchantmentTags()), "Installation preserves durability, ownership and enchantments");
        ItemStack replaced = com.raidpack.armor.ArmorModifications.install(modified, "life_support");
        require(com.raidpack.armor.ArmorModifications.module(replaced).equals("life_support")
                && replaced.getDamageValue() == 123, "Module replacement never repairs armor");
        // A save written before the rework still reads its module after the rename.
        replaced.getOrCreateTag().putString("project_y_armor_module", "mobility");
        require(com.raidpack.armor.ArmorModifications.module(replaced).equals("lightweight")
                && com.raidpack.armor.ArmorModifications.title(
                        com.raidpack.armor.ArmorModifications.module(replaced))
                        .equals(net.minecraft.client.resources.language.I18n.get("g5.armor.mod.lightweight")),
                "Legacy module ids migrate on read");
        ItemStack restored = ItemStack.of(replaced.save(new CompoundTag()));
        require(ItemStack.matches(replaced, restored), "Module survives storage/transfer/save with all suit data");

        ItemStack wornSuit = new ItemStack(Items.DIAMOND_CHESTPLATE);
        int maxWear = wornSuit.getMaxDamage();
        com.raidpack.armor.ArmorDurability.applyWear(wornSuit, 0.4F);
        require(wornSuit.getDamageValue() == 0, "Sub-unit wear accumulates without premature integer damage");
        com.raidpack.armor.ArmorDurability.applyWear(wornSuit, 0.7F);
        require(wornSuit.getDamageValue() == 1, "Accumulated fractional wear increments durability");
        com.raidpack.armor.ArmorDurability.applyWear(wornSuit, maxWear * 2.0F);
        require(!wornSuit.isEmpty() && wornSuit.getDamageValue() == maxWear
                && com.raidpack.armor.ArmorDurability.protectionFactor(wornSuit) == 0.0F,
                "Broken armor never vanishes at zero durability");
        int fullRepair = com.raidpack.armor.ArmorDurability.repairCost(wornSuit);
        var partialRepair = com.raidpack.armor.ArmorDurability.repair(wornSuit, fullRepair / 2);
        require(partialRepair.restoredPoints() > 0 && partialRepair.restoredPoints() < maxWear
                && partialRepair.spentRoubles() <= fullRepair / 2, "Partial repair restores proportional durability");
        var fullResult = com.raidpack.armor.ArmorDurability.repair(wornSuit, fullRepair);
        require(fullResult.stack().getDamageValue() == 0 && fullResult.spentRoubles() == fullRepair,
                "Full repair restores 100% durability");

        expectFailure(() -> com.raidpack.armor.ArmorModifications.install(new ItemStack(Items.APPLE), "lightweight"));
        expectFailure(() -> com.raidpack.armor.ArmorModifications.install(original, "unknown"));
    }

    private static void geometryAndPrice() {
        require(HideoutLayout.SITES.size() == 5, "Board, radio, workshop, laptop and medbay occupy shelter sites");
        for (var r : HideoutLayout.SITES) {
            for (var other : HideoutLayout.SITES) if (r != other)
                require(!r.bounds().intersects(other.bounds()), "Station layout limits must stay separate: " + r.id());
            require(r.bounds().contains(r.anchor().getX() + .5, r.anchor().getY() + .5, r.anchor().getZ() + .5), "Anchor belongs to its site");
        }
        var sparse = HideoutFootprint.cells(List.of(new AABB(-2, 0, 0, -1, 1, 1), new AABB(1, 0, 0, 2, 1, 1)));
        require(sparse.size() == 2 && !sparse.contains(BlockPos.ZERO), "Empty space between separate equipment parts stays free");
        var boundary = HideoutFootprint.cells(List.of(new AABB(-1.00000001, 0, 0, .00000001, 1, 1)));
        require(boundary.equals(Set.of(new BlockPos(-1, 0, 0))), "Touching a boundary does not reserve the neighboring cell");
        var crossing = HideoutFootprint.cells(List.of(new AABB(-1, 0, 0, .1, 1, 1)));
        require(crossing.contains(BlockPos.ZERO), "A real model overhang must reserve its neighboring cell");
    }

    /** Inspect the actual installed models, including inherited elements and every element/blockstate rotation. */
    private static void installedEquipmentGeometry(String path) throws Exception {
        try (ZipFile zip = new ZipFile(path)) {
            // A shipped JSON asset is not proof that ZCraft registers a usable block.
            Set<String> registered;
            try (var stream = zip.getInputStream(zip.getEntry("block_list.txt"))) {
                registered = new String(stream.readAllBytes(), StandardCharsets.UTF_8).lines().map(String::trim)
                        .filter(line -> !line.isBlank() && !line.startsWith("#")).collect(java.util.stream.Collectors.toSet());
            }
            for (String kind : HideoutLayout.SITES.stream().map(HideoutLayout.Site::id).toList()) {
                var reservation = HideoutLayout.site(kind).bounds().inflate(.000001);
                var parts = new ArrayList<AABB>();
                var modelParts = new HashMap<HideoutLayout.Equipment, List<AABB>>();
                for (var p : HideoutLayout.equipment(kind)) {
                    if (!HideoutLayout.isCustomZcraftBlock(p.block()))
                        require(registered.contains(p.block()), "Planned ZCraft equipment must be registered: " + p.block());
                    JsonObject model = StaticBlockModelGeometry.describe(ZcraftHideoutCompat.equipmentId(p.block()).toString(),
                            Map.of("facing", p.facing().getName()), key -> equipmentAsset(zip, key), 2048);
                    require(model.get("known").getAsBoolean(), "Equipment model must resolve: " + p.block());
                    List<AABB> boxes = new ArrayList<>();
                    for (var element : model.getAsJsonArray("boxes")) {
                        var box = element.getAsJsonArray();
                        boxes.add(new AABB(box.get(0).getAsDouble(), box.get(1).getAsDouble(), box.get(2).getAsDouble(),
                                box.get(3).getAsDouble(), box.get(4).getAsDouble(), box.get(5).getAsDouble()).move(p.pos()));
                    }
                    modelParts.put(p, boxes);
                    var b = model.getAsJsonArray("bounds");
                    AABB bounds = new AABB(b.get(0).getAsDouble(), b.get(1).getAsDouble(), b.get(2).getAsDouble(),
                            b.get(3).getAsDouble(), b.get(4).getAsDouble(), b.get(5).getAsDouble()).move(p.pos());
                    require(bounds.minX >= reservation.minX && bounds.maxX <= reservation.maxX
                            && bounds.minY >= reservation.minY && bounds.maxY <= reservation.maxY
                            && bounds.minZ >= reservation.minZ && bounds.maxZ <= reservation.maxZ,
                            "Equipment visual model exceeds reservation: " + p.block() + " " + bounds);
                    for (var other : parts) require(!other.deflate(.000001).intersects(bounds), "Equipment models intersect: " + p.block());
                    parts.add(bounds);
                    if (p.block().equals(HideoutContent.WORKSHOP_BLOCK))
                        require(bounds.minZ >= 2719 && bounds.minZ < 2719.07 && Math.abs(bounds.minY - 71) < .000001,
                                "The workbench must meet the floor and sit close to the wall with no clipping");
                    if (p.block().equals(HideoutContent.MEDBAY_BLOCK))
                        require(Math.abs(bounds.minX - (-5363)) < .0001 && Math.abs(bounds.maxX - (-5362)) < .0001
                                        && Math.abs(bounds.minY - 71) < .0001,
                                "The medbay table must sit flush against the west wall and floor with no clipping");
                    if (p.block().equals(HideoutContent.IV_STAND_BLOCK))
                        require(bounds.minY >= 71 && bounds.minY < 71.01 && bounds.minZ >= 2719 && bounds.maxZ <= 2720,
                                "The IV drip stand must rest cleanly on the floor beside the medbay table");
                    if (kind.equals("board")) {
                        require(p.block().equals("gao_shi_pai_1") && p.pos().getY() == 71,
                                "Upgrade menu uses the complete freestanding planning board, not a wall poster");
                        // The native ZCraft foot caps start at 0.1/16 above its block origin.
                        require(bounds.minY >= p.pos().getY() && bounds.minY - p.pos().getY() < .01
                                && Math.abs(bounds.maxY - p.pos().getY() - 2) < .000001,
                                "Planning board must stand on its feet at floor level");
                    }
                }
                for (var entry : modelParts.entrySet()) if (entry.getKey().mount() == HideoutLayout.Mount.TABLE)
                    require(modelParts.entrySet().stream().anyMatch(other -> other.getKey() != entry.getKey()
                            && HideoutSupports.onSurface(entry.getValue(), other.getValue())),
                            "Tabletop device must rest on a real tabletop, not an air cell: " + entry.getKey().block());
            }
            require(HideoutLayout.equipment("laptop").stream().anyMatch(p -> p.block().equals("bi_ji_ben")),
                    "Laptop station must place the ZCraft laptop model bi_ji_ben");
        }
        System.out.println("Installed ZCraft shelter equipment models: bounds, separation and wall/floor/table contact passed");
    }

    private static JsonObject equipmentAsset(ZipFile zcraft, String path) {
        try {
            var entry = zcraft.getEntry(path);
            try (var stream = entry != null ? zcraft.getInputStream(entry)
                    : HideoutStateTest.class.getClassLoader().getResourceAsStream(path)) {
                return stream == null ? null : JsonParser.parseString(
                        new String(stream.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
            }
        } catch (Exception error) {
            throw new IllegalArgumentException(path, error);
        }
    }

    private static void unavailableModelIsolation() {
        var failures = new ArrayList<String>();
        var areas = HideoutReservations.fromModelsSafely(p -> {
            if (p.block().equals(HideoutContent.WORKSHOP_BLOCK)) throw new IllegalStateException("Missing registered block");
            if (p.block().equals("sfz_laoshishouyinji")) throw new NoClassDefFoundError("Optional model API unavailable");
            return List.of(p.pos());
        }, (p, error) -> failures.add(p.block()));
        require(failures.equals(List.of(HideoutContent.WORKSHOP_BLOCK, "sfz_laoshishouyinji")), "Unavailable models report their exact identity once per calculation");
        Set<BlockPos> workshopDecor = HideoutLayout.equipment("workshop").stream()
                .filter(p -> !p.block().equals(HideoutContent.WORKSHOP_BLOCK)).map(HideoutLayout.Equipment::pos)
                .collect(java.util.stream.Collectors.toSet());
        require(areas.stream().filter(a -> a.id().equals("workshop")).findFirst().orElseThrow().cells().equals(workshopDecor),
                "Unavailable workbench reserves no fallback cells and keeps the decoration reservations");
        require(HideoutReservations.conflict(areas, List.of(new BlockPos(-5358, 71, 2731))) != null,
                "Radio table remains protected when the receiver model fails");
        require(HideoutReservations.conflict(areas, List.of(HideoutLayout.BOARD)) != null,
                "The board reservation remains available when another model fails");
        try {
            HideoutReservations.fromModels(p -> { throw new IllegalStateException("Missing model"); });
            throw new AssertionError("Strict asset verification must still reject broken data");
        } catch (IllegalStateException expected) { }
    }

    private static void characterLedger() {
        HideoutData data = new HideoutData();
        UUID first = UUID.randomUUID(), second = UUID.randomUUID(), muted = UUID.randomUUID();
        data.player(first).putBoolean("workshop", true);
        data.player(first).putBoolean("radio", true);
        data.player(first).putBoolean("RadioPlaying", true);
        data.player(first).putInt("RadioTrack", 2);
        data.player(first).putLong("RadioTrackStart", 54321);
        data.player(muted).putBoolean("radio", true);
        data.player(muted).putBoolean("RadioPlaying", false);
        data.player(muted).putInt("RadioTrack", 1);
        data.player(muted).putLong("RadioTrackStart", 65432);
        HideoutData restored = HideoutData.load(data.save(new CompoundTag()));
        require(restored.player(first).getBoolean("workshop") && restored.player(first).getBoolean("radio"),
                "Purchased stations survive player replacement");
        require(restored.player(first).getBoolean("RadioPlaying") && restored.player(first).getInt("RadioTrack") == 2
                && restored.player(first).getLong("RadioTrackStart") == 54321,
                "Radio playlist state survives reload");
        require(restored.player(muted).getBoolean("radio") && restored.player(muted).contains("RadioPlaying")
                && !restored.player(muted).getBoolean("RadioPlaying")
                && restored.player(muted).getInt("RadioTrack") == 1,
                "A switched-off radio keeps that state across reload");
        require(restored.player(second).isEmpty(), "Different character UUID cannot inherit ledger");
        require(new HideoutData().player(first).isEmpty(), "Same account in a new world has no inherited progress");
    }

    private static void compactReservations(String path) throws Exception {
        try (ZipFile zip = new ZipFile(path)) {
            Map<String, JsonObject> assets = new HashMap<>();
            JsonObject collision = new JsonObject();
            Path cache = Path.of(path).getParent().getParent().resolve("zcraft_decorations/shape_cache_v1.json.gz");
            if (Files.isRegularFile(cache)) try (var stream = new GZIPInputStream(Files.newInputStream(cache))) {
                collision = JsonParser.parseString(new String(stream.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonObject("entries");
            }
            JsonObject cachedCollision = collision;
            var areas = HideoutReservations.fromModels(p -> {
                var model = StaticBlockModelGeometry.describe(ZcraftHideoutCompat.equipmentId(p.block()).toString(),
                        Map.of("facing", p.facing().getName()), key -> assets.computeIfAbsent(key, k -> equipmentAsset(zip, k)), 2048);
                require(model.get("known").getAsBoolean(), "Real planned equipment must have known geometry: " + p.block());
                Set<BlockPos> cells = new LinkedHashSet<>();
                cells.add(p.pos());
                var boxes = new ArrayList<AABB>();
                for (var element : model.getAsJsonArray("boxes")) {
                    var b = element.getAsJsonArray();
                    boxes.add(new AABB(b.get(0).getAsDouble(), b.get(1).getAsDouble(), b.get(2).getAsDouble(),
                            b.get(3).getAsDouble(), b.get(4).getAsDouble(), b.get(5).getAsDouble()).move(p.pos()));
                }
                cells.addAll(HideoutFootprint.cells(boxes));
                String key = p.block() + "|" + switch (p.facing()) { case EAST -> 1; case SOUTH -> 2; case WEST -> 3; default -> 0; } + "|FULL";
                if (cachedCollision.has(key)) for (var shape : cachedCollision.getAsJsonObject(key).getAsJsonObject("shapes").entrySet()) {
                    if (shape.getValue().getAsJsonArray().isEmpty()) continue;
                    long packed = Long.parseLong(shape.getKey());
                    cells.add(p.pos().offset(signedOffset(packed >>> 42), signedOffset(packed >>> 21), signedOffset(packed)));
                }
                return cells;
            });
            Set<BlockPos> all = new LinkedHashSet<>();
            for (var area : areas) {
                require(!area.cells().isEmpty(), "Board, radio and workshop need concrete model footprints");
                for (var cell : area.cells()) {
                    require(all.add(cell), "Two stations cannot own the same cell: " + cell);
                    require(HideoutLayout.site(area.id()).bounds().contains(cell.getCenter()), "Equipment footprint exceeds site: " + area.id() + " " + cell);
                }
                System.out.println("Reserved model cells: " + area.id() + " = " + area.cells().size());
            }
            var firstFloor = all.stream().filter(p -> p.getY() < 74).toList();
            require(firstFloor.size() < 55, "Room must not be reserved as large boxes");
            for (var prop : HideoutLayout.RETIRED_WORKSHOP_DECOR)
                require(!all.contains(prop.pos()), "Former workshop decoration anchors return to the room: " + prop.pos());
            for (BlockPos cell : BlockPos.betweenClosed(-5355, 71, 2715, -5350, 73, 2732))
                require(!all.contains(cell), "Central aisle is not an equipment reservation: " + cell);
            for (BlockPos cell : BlockPos.betweenClosed(-5363, 71, 2724, -5342, 73, 2725))
                require(!all.contains(cell), "Stair aisle is not an equipment reservation: " + cell);
            for (BlockPos cell : List.of(
                    new BlockPos(-5363, 71, 2727), new BlockPos(-5363, 75, 2720),
                    HideoutLayout.LEGACY_BOARD,
                    new BlockPos(-5358, 71, 2728), new BlockPos(-5357, 75, 2723)))
                require(!all.contains(cell), "Retired station spots and unused cells must stay available for personal furniture: " + cell);
            require(HideoutReservations.conflict(areas, List.of(new BlockPos(-5345, 71, 2719))) != null, "Workshop protected before purchase");
            require(HideoutReservations.conflict(areas, List.of(new BlockPos(-5345, 71, 2718))) == null, "Workshop does not reserve the wall behind it");
            require(HideoutReservations.conflict(areas, List.of(new BlockPos(-5345, 71, 2722))) == null, "Standing space in front of the bench remains open");
            require(HideoutReservations.conflict(areas, List.of(new BlockPos(-5358, 71, 2731))) != null, "Radio protected before purchase");
            require(HideoutReservations.conflict(areas, List.of(new BlockPos(-5361, 71, 2731))) != null, "Laptop desk protected before purchase");
            require(HideoutReservations.conflict(areas, List.of(new BlockPos(-5361, 72, 2731))) != null, "Laptop unit protected before purchase");
            var overhang = HideoutFootprint.cells(List.of(new AABB(-5346.1, 71, 2719, -5345.9, 72, 2720)));
            require(HideoutReservations.conflict(areas, overhang) != null, "Outside anchor cannot hide an overhang into equipment");
            System.out.println("Compact reservations: " + firstFloor.size() + " first-floor cells; aisles, retired sites, empty gaps and upper space remain free.");
        }
    }

    private static int signedOffset(long value) { int n = (int) (value & 0x1fffff); return n >= 0x100000 ? n - 0x200000 : n; }

    private static void shipmentWithdrawal() {
        ItemStack first = new ItemStack(Items.IRON_SWORD);
        first.getOrCreateTag().putString("CustomOrderData", "preserve me");
        ItemStack second = new ItemStack(Items.ARROW, 60);
        AtomicReference<CompoundTag> persisted = new AtomicReference<>();
        AtomicBoolean valid = new AtomicBoolean(true);
        var save = (java.util.function.Consumer<List<ItemStack>>) stacks -> {
            CompoundTag order = new CompoundTag();
            ListTag list = new ListTag();
            stacks.stream().filter(s -> !s.isEmpty()).forEach(s -> list.add(s.save(new CompoundTag())));
            order.put("Items", list);
            persisted.set(order);
        };
        ShipmentContents contents = new ShipmentContents(List.of(first, second), save, valid::get);
        require(!contents.canPlaceItem(0, new ItemStack(Items.DIAMOND)), "Shipment cannot act as a free storage cache");
        ItemStack taken = contents.removeItem(0, 1);
        require(taken.getTag().getString("CustomOrderData").equals("preserve me"), "Paid item data preserved on extraction");
        require(contents.removeItem(0, 1).isEmpty(), "Repeated extraction cannot issue the same item twice");
        // Real shift-click transfers may mutate an existing stack and call setChanged afterwards.
        contents.getItem(1).shrink(17);
        contents.setChanged();
        List<ItemStack> remaining = HideoutOrders.remaining(persisted.get());
        require(remaining.size() == 1 && remaining.get(0).getCount() == 43, "Partial stack withdrawal updates persistent order");
        ShipmentContents reopened = new ShipmentContents(remaining, save, valid::get);
        require(reopened.getItem(0).is(Items.ARROW) && reopened.getItem(1).isEmpty(), "Next raid delivers only outstanding contents");
        valid.set(false);
        require(reopened.removeItem(0, 43).isEmpty(), "Closed/interrupted raid cannot withdraw through a stale container");
        valid.set(true);
        reopened.removeItemNoUpdate(0);
        require(HideoutOrders.remaining(persisted.get()).isEmpty(), "Final withdrawal closes order contents without another payment");
    }

    private static void packetLimits() {
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            var original = new HideoutActionPacket(UUID.randomUUID(), 42, "buy", "radio", List.of("rifle_ak", "rifle_ak"));
            HideoutActionPacket.encode(original, buffer);
            require(HideoutActionPacket.decode(buffer).equals(original), "Repeated identical items survive request encoding");
            buffer.clear();
            buffer.writeUUID(UUID.randomUUID());
            buffer.writeVarInt(1);
            buffer.writeUtf("order");
            buffer.writeUtf("");
            buffer.writeVarInt(3);
            expectFailure(() -> HideoutActionPacket.decode(buffer));
            buffer.clear();
            CompoundTag details = new CompoundTag();
            details.putBoolean("RadioPlaying", true);
            details.putInt("RadioTrack", 2);
            var snapshot = new HideoutSnapshotPacket(UUID.randomUUID(), 7, "workshop", BlockPos.ZERO, 800000,
                    false, false, 0, "", "", List.of(), "", false, List.of(), details,
                    List.of(new HideoutWorkshop.Armor(-1, new ItemStack(Items.DIAMOND_CHESTPLATE))));
            HideoutSnapshotPacket.encode(snapshot, buffer);
            var copy = HideoutSnapshotPacket.decode(buffer);
            require(copy.details().equals(details) && copy.armors().get(0).slot() == -1
                    && ItemStack.matches(copy.armors().get(0).stack(), snapshot.armors().get(0).stack()), "Station state and detached suit survive snapshot encoding");
            buffer.clear();
            var marker = new DeliveryMapPacket(true, "minecraft:overworld", new BlockPos(-5200, 71, 2500));
            DeliveryMapPacket.encode(marker, buffer);
            require(marker.equals(DeliveryMapPacket.decode(buffer)), "Shipment map source survives round trip");
            buffer.clear();
            var radioPacket = new HideoutRadioPacket(true, true, 1, RadioSchedule.DEFAULT_UNLOCKED_MASK, 0xCAFE_BABEL, -12_345L, 98_765L,
                    new BlockPos(-5358, 72, 2731), HideoutRadioPacket.ACTION_SKIP);
            HideoutRadioPacket.encode(radioPacket, buffer);
            require(radioPacket.equals(HideoutRadioPacket.decode(buffer)), "Radio state packet survives round trip");
            buffer.clear();
            var introPacket = new StartHideoutIntroPacket(new BlockPos(-5342, 71, 2728), 90.0F,
                    -5342.5D, 71.0D, 2728.5D);
            StartHideoutIntroPacket.encode(introPacket, buffer);
            require(introPacket.equals(StartHideoutIntroPacket.decode(buffer)), "Hideout intro packet survives round trip");
        } finally {
            buffer.release();
        }
    }

    private static void introScenario() {
        var start = HideoutIntroScenario.sample(0.0F);
        require(start.pitchDeg() < -15.0F, "Intro starts leaning back looking slightly upward");
        require(start.eyeY() < 1.30F, "Intro starts at relaxed seated sofa eye height");
        require(start.hidingHands() && start.movementLocked() && start.cameraControlled(),
                "Hands hidden and movement locked while seated");

        var lookFwd = HideoutIntroScenario.sample(HideoutIntroScenario.T_LOOK_END);
        require(lookFwd.pitchDeg() > 0.0F && lookFwd.pitchDeg() < 5.0F,
                "Gaze settles forward before stand-up begins");

        var stood = HideoutIntroScenario.sample(HideoutIntroScenario.T_STAND_END);
        require(Math.abs(stood.eyeY() - HideoutIntroScenario.STANDING_EYE_Y) < 0.002F,
                "Standing end matches vanilla eye height without snap");
        require(Math.abs(stood.forwardOffset() - HideoutIntroScenario.STAND_FORWARD_DISTANCE) < 0.002F,
                "Standing end matches player standing block center");
        require(Math.abs(stood.pitchDeg()) < 0.05F && Math.abs(stood.rollDeg()) < 0.05F,
                "Camera levels cleanly at end of stand-up");
        require(!stood.cameraControlled(), "Camera hands over to native look at stand end");
        require(!stood.hidingHands() && !stood.movementLocked(),
                "Hands and movement return as soon as the player finishes standing");
        require(HideoutIntroScenario.duration() == HideoutIntroScenario.T_STAND_END
                        && HideoutIntroScenario.controlUnlockTime() == HideoutIntroScenario.T_STAND_END,
                "Intro ends on stand-up without a weapon draw or inspect stage");

        // C1 continuity sanity check across the entire seated + stand-up curve (25ms steps).
        HideoutIntroScenario.Frame prev = start;
        for (int i = 1; i <= 220; i++) {
            float t = i * 0.025F;
            var cur = HideoutIntroScenario.sample(t);
            require(Math.abs(cur.eyeY() - prev.eyeY()) < 0.03F, "No abrupt vertical eye snap at t=" + t);
            require(Math.abs(cur.forwardOffset() - prev.forwardOffset()) < 0.04F, "No abrupt forward jump at t=" + t);
            require(Math.abs(cur.pitchDeg() - prev.pitchDeg()) < 1.2F, "No abrupt pitch jump at t=" + t);
            prev = cur;
        }

        // Foley cues stay strictly ordered and unique; no weapon cue remains.
        float prevTime = -1.0F;
        Set<HideoutIntroScenario.CueKind> seen = new java.util.HashSet<>();
        for (var cue : HideoutIntroScenario.cues()) {
            require(cue.timeSeconds() >= prevTime, "Intro cues must be monotonically ordered");
            require(seen.add(cue.kind()), "Duplicate intro cue kind: " + cue.kind());
            prevTime = cue.timeSeconds();
        }
        require(seen.equals(java.util.EnumSet.of(
                        HideoutIntroScenario.CueKind.CLOTH_HEAD,
                        HideoutIntroScenario.CueKind.SOFA_LEAN,
                        HideoutIntroScenario.CueKind.SOFA_RISE,
                        HideoutIntroScenario.CueKind.GEAR_STAND,
                        HideoutIntroScenario.CueKind.BOOT_STEP_1,
                        HideoutIntroScenario.CueKind.BOOT_STEP_2)),
                "Intro plays only seated/stand-up foley cues");
    }

    private static void progressionAndStorageRules() {
        // Legacy boolean ownership migrates to level 1 cleanly.
        CompoundTag state = new CompoundTag();
        require(HideoutProgression.level(state, "workshop") == 0, "Empty state starts at level 0");
        state.putBoolean("workshop", true);
        require(HideoutProgression.level(state, "workshop") == 1, "Legacy boolean maps to level 1");

        // Stage 2 requires gradual contribution of all items before completion.
        var w2 = HideoutProgression.nextStage("workshop", 1);
        require(w2 != null && w2.level() == 2 && !w2.items().isEmpty(), "Workshop level 2 requires raid materials");
        require(!HideoutProgression.itemsComplete(state, w2), "Stage 2 starts incomplete");
        var initialNeeded = HideoutProgression.neededForNextUpgrades(state);
        require(initialNeeded.size() == w2.items().size(), "Needed entries match missing workshop level 2 items");

        for (var req : w2.items()) {
            HideoutProgression.setContributed(state, "workshop", 2, req.itemId(), req.count());
        }
        require(HideoutProgression.itemsComplete(state, w2), "All items contributed completes stage 2 requirements");
        require(HideoutProgression.neededForNextUpgrades(state).isEmpty(), "Completed stage leaves no missing needs");

        HideoutProgression.setLevel(state, "workshop", 2);
        HideoutProgression.clearStageProgress(state, "workshop", 2);
        require(HideoutProgression.level(state, "workshop") == 2, "Level persists after upgrade");
        require(!HideoutProgression.neededForNextUpgrades(state).isEmpty(), "Level 3 needs appear after reaching level 2");

        // HideoutNeededSyncPacket round-trip preserves entries.
        var needed = HideoutProgression.neededForNextUpgrades(state);
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        HideoutNeededSyncPacket.encode(new HideoutNeededSyncPacket(needed), buf);
        var decodedNeeded = HideoutNeededSyncPacket.decode(buf);
        require(decodedNeeded.entries().equals(needed), "HideoutNeededSyncPacket round-trips intact");

        // Radio starter mask plays only tracks 0..2; unlocking cassette 6 adds it and advanceToTrack lands at offset 0.
        int starterMask = RadioSchedule.DEFAULT_UNLOCKED_MASK;
        require(Integer.bitCount(starterMask) == 3, "Starter radio has exactly 3 built-in tracks");
        for (int t = 0; t < 10; t++) {
            var s = RadioSchedule.sample(0x1234L, t * 5000L, starterMask);
            require(s.track() >= 0 && s.track() <= 2, "Starter radio never plays locked cassette track: " + s.track());
        }
        int withBloodGroup = starterMask | (1 << 6);
        long jump = RadioSchedule.advanceToTrackTicks(0x1234L, 2500L, withBloodGroup, 6);
        var landed = RadioSchedule.sample(0x1234L, 2500L + jump, withBloodGroup);
        require(landed.track() == 6 && landed.phase() == RadioSchedule.Phase.TRACK && landed.phaseOffsetTicks() == 0L,
                "Inserting a cassette jumps cleanly to the start of the unlocked track");

        // HideoutRadioPacket round-trip preserves level and unlockedMask.
        FriendlyByteBuf radioBuf = new FriendlyByteBuf(Unpooled.buffer());
        HideoutRadioPacket radioPacket = new HideoutRadioPacket(true, true, 3, withBloodGroup, 99L, -50L, 1200L,
                new BlockPos(1, 2, 3), HideoutRadioPacket.ACTION_SKIP);
        HideoutRadioPacket.encode(radioPacket, radioBuf);
        require(HideoutRadioPacket.decode(radioBuf).equals(radioPacket), "HideoutRadioPacket round-trips with level & mask");

        // TaCZ attachment tier gating: collimators/basic grips at lvl 1, mid optics/mags I-II/entry silencers at lvl 2, top gear at lvl 3.
        require(TaczWorkshop.requiredWorkshopLevel(new ResourceLocation("tacz", "sight_okp7"), AttachmentType.SCOPE, 0) == 1,
                "Collimators unlock at Workshop level 1");
        require(TaczWorkshop.requiredWorkshopLevel(new ResourceLocation("tacz", "grip_cobra"), AttachmentType.GRIP, 0) == 1,
                "Basic grips unlock at Workshop level 1");
        require(TaczWorkshop.requiredWorkshopLevel(new ResourceLocation("tacz", "laser_nightstick"), AttachmentType.LASER, 0) == 1,
                "Basic laser unlocks at Workshop level 1");
        require(TaczWorkshop.requiredWorkshopLevel(new ResourceLocation("tacz", "scope_acog_ta31"), AttachmentType.SCOPE, 0) == 2,
                "Mid optics unlock at Workshop level 2");
        require(TaczWorkshop.requiredWorkshopLevel(new ResourceLocation("tacz", "muzzle_silencer_phantom_s1"), AttachmentType.MUZZLE, 0) == 2,
                "Entry suppressors unlock at Workshop level 2");
        require(TaczWorkshop.requiredWorkshopLevel(new ResourceLocation("tacz", "extended_mag_1"), AttachmentType.EXTENDED_MAG, 1) == 2,
                "Extended mag I unlocks at Workshop level 2");
        require(TaczWorkshop.requiredWorkshopLevel(new ResourceLocation("tacz", "extended_mag_3"), AttachmentType.EXTENDED_MAG, 3) == 3,
                "Extended mag III unlocks at Workshop level 3");
        require(TaczWorkshop.requiredWorkshopLevel(new ResourceLocation("tacz", "scope_mk5hd"), AttachmentType.SCOPE, 0) == 3,
                "Top optics unlock at Workshop level 3");
        require(TaczWorkshop.requiredWorkshopLevel(new ResourceLocation("tacz", "muzzle_silencer_wraith"), AttachmentType.MUZZLE, 0) == 3,
                "Top suppressors unlock at Workshop level 3");

        // Specialized storage capacities and filters match recipes.
        for (var recipe : HideoutProgression.STORAGES) {
            require(com.raidpack.decor.CrateCapacity.configured(recipe.blockId()) == recipe.capacity(),
                    "CrateCapacity matches recipe for " + recipe.blockId());
            require(com.raidpack.decor.CrateFilter.forId(recipe.blockId()) != com.raidpack.decor.CrateFilter.NONE,
                    "Specialized storage must define a filter: " + recipe.blockId());
        }

        // Tier 2 route scouting rules (North Trail Map barter lives solely in Laptop Level II).
        CompoundTag t2State = new CompoundTag();
        require(!HideoutProgression.isTier2Unlocked(t2State), "T2 route starts locked");
        HideoutProgression.setLevel(t2State, "radio", 1);
        require(HideoutProgression.neededForNextUpgrades(t2State).stream()
                .anyMatch(e -> HideoutProgression.TIER2_ROUTE_STATION.equals(e.station())),
                "T2 route requirements surface in needed list once radio is installed");
        for (var req : HideoutProgression.TIER2_ROUTE_STAGE.items()) {
            HideoutProgression.setContributed(t2State, HideoutProgression.TIER2_ROUTE_STATION, 1, req.itemId(), req.count());
        }
        require(HideoutProgression.itemsComplete(t2State, HideoutProgression.TIER2_ROUTE_STAGE),
                "All T2 route documents complete the stage");
        HideoutProgression.setTier2Unlocked(t2State, true);
        require(HideoutProgression.isTier2Unlocked(t2State), "T2 unlock flag persists");
        FriendlyByteBuf t2Buf = new FriendlyByteBuf(Unpooled.buffer());
        HideoutNeededSyncPacket.encode(new HideoutNeededSyncPacket(List.of(), true), t2Buf);
        require(HideoutNeededSyncPacket.decode(t2Buf).tier2Unlocked(),
                "HideoutNeededSyncPacket round-trips tier2Unlocked flag");

        // Laptop barter & Medbay progression checks.
        require(HideoutProgression.nextStage("laptop", 1) != null && HideoutProgression.nextStage("laptop", 2) != null,
                "Laptop has stages II and III");
        require(HideoutProgression.nextStage("medbay", 1) != null && HideoutProgression.nextStage("medbay", 2) != null,
                "Medbay has stages II and III");
        require(HideoutProgression.LAPTOP_BARTERS.size() == 6, "Laptop defines 6 barter orders across levels I..III");
        for (int tier = 1; tier <= HideoutProgression.MAX_BARTER_LEVEL; tier++) {
            require(!HideoutProgression.bartersForLevel(tier).isEmpty(), "Barter orders exist for laptop level " + tier);
        }
        require(HideoutProgression.isBarterIngredient("raidpack:flight_recorder_module")
                        && HideoutProgression.isBarterIngredient("raidpack:sealed_research_container")
                        && HideoutProgression.isBarterIngredient("raidpack:prototype_night_optics")
                        && HideoutProgression.isBarterIngredient("raidpack:encrypted_flash_drive")
                        && HideoutProgression.isBarterIngredient("raidpack:object_y_folder")
                        && HideoutProgression.isBarterIngredient("raidpack:secret_file")
                        && HideoutProgression.isBarterIngredient("raidpack:convoy_cipher")
                        && HideoutProgression.isBarterIngredient("raidpack:substation_resonator"),
                "Rare finds flag as laptop barter ingredients");
        require(HideoutProgression.LAPTOP_BARTERS.stream()
                        .anyMatch(r -> HideoutProgression.RARE_ARTEFACT_PACK_ITEM_ID.equals(r.outputItemId())
                                && r.requiredLaptopLevel() == 3
                                && r.roubles() == 0),
                "Rare artefact pack is available via level III pure barter");
        require(HideoutProgression.LAPTOP_BARTERS.stream()
                        .anyMatch(r -> HideoutProgression.TIER2_PASS_ITEM_ID.equals(r.outputItemId())
                                && r.requiredLaptopLevel() == 2),
                "North Trail Map (T2) is available via level II laptop barter");
        var granitBarter = HideoutProgression.barter("granit_dungeon_pass");
        require(granitBarter != null
                        && HideoutProgression.GRANIT_DUNGEON_PASS_ITEM_ID.equals(granitBarter.outputItemId())
                        && granitBarter.requiredLaptopLevel() == 2
                        && granitBarter.roubles() == 0
                        && granitBarter.items().size() == 4,
                "Granit dungeon pass is available via level II pure laptop barter with 4 ingredients");
        int granitBarterValue = granitBarter.items().stream()
                .mapToInt(req -> com.raidpack.content.TradeLootContent
                        .find(req.itemId().replace("raidpack:", "")).orElseThrow().price() * req.count())
                .sum();
        require(granitBarterValue == 120_000,
                "Granit dungeon pass barter ingredients total 120,000 RUB, got " + granitBarterValue);
        require(HideoutProgression.LAPTOP_BARTERS.stream()
                        .noneMatch(r -> r.outputItemId().contains("key")
                                || r.outputItemId().contains("container")
                                || r.outputItemId().contains("medkit")
                                || r.outputItemId().contains("mutagen")
                                || r.outputItemId().equals("raidpack:modification_kit")),
                "Keys, containers, medkits, mutagens, and full modification kit are excluded from laptop barter orders");

        // Medbay medicine crafting recipes (Level II, zero rouble fee).
        require(HideoutProgression.MEDBAY_CRAFTS.size() == 2,
                "Medbay must provide adrenaline and morphine crafting recipes");
        var adrenalineCraft = HideoutProgression.medicalCraft("adrenaline");
        require(adrenalineCraft != null
                        && "raidpack:adrenaline".equals(adrenalineCraft.outputItemId())
                        && adrenalineCraft.requiredMedbayLevel() == 2
                        && adrenalineCraft.roubles() == 0
                        && adrenalineCraft.items().size() == 4,
                "Adrenaline craft recipe must be Medbay Lvl II, free, with 4 ingredients");
        var morphineCraft = HideoutProgression.medicalCraft("morphine");
        require(morphineCraft != null
                        && "raidpack:morphine".equals(morphineCraft.outputItemId())
                        && morphineCraft.requiredMedbayLevel() == 2
                        && morphineCraft.roubles() == 0
                        && morphineCraft.items().size() == 4,
                "Morphine craft recipe must be Medbay Lvl II, free, with 4 ingredients");

        // Custom field medkit rules (kept detached from the current medbay UI for future use).
        require(com.raidpack.medical.CustomMedkitRules.maxComponentsForMedbayLevel(1) == 0,
                "Medbay level 1 cannot assemble custom medkits");
        require(com.raidpack.medical.CustomMedkitRules.maxComponentsForMedbayLevel(2) == 3,
                "Medbay level 2 allows up to 3 components");
        require(com.raidpack.medical.CustomMedkitRules.maxComponentsForMedbayLevel(3) == 4,
                "Medbay level 3 allows up to 4 components");
        require(!com.raidpack.medical.CustomMedkitRules.validate(List.of("raidpack:medkit"), 2).isBlank(),
                "Single component must be rejected");
        require(!com.raidpack.medical.CustomMedkitRules.validate(
                        List.of("raidpack:medkit", "raidpack:medkit"), 2).isBlank(),
                "Duplicate components must be rejected");
        require(!com.raidpack.medical.CustomMedkitRules.validate(
                        List.of("raidpack:medkit", "raidpack:mutagen_mobility"), 2).isBlank(),
                "Non-medical or mutagen items must be rejected");
        require(com.raidpack.medical.CustomMedkitRules.validate(
                        List.of("raidpack:sci_medkit", "raidpack:antirad_tablets", "raidpack:enterosorbent_tablets"), 2).isBlank(),
                "Three distinct valid drugs pass on Medbay level 2");
        require(!com.raidpack.medical.CustomMedkitRules.validate(
                        List.of("raidpack:sci_medkit", "raidpack:morphine", "raidpack:antirad_tablets", "raidpack:enterosorbent_tablets"), 2).isBlank(),
                "Four components exceed Medbay level 2 cap");
        require(com.raidpack.medical.CustomMedkitRules.validate(
                        List.of("raidpack:sci_medkit", "raidpack:morphine", "raidpack:antirad_tablets", "raidpack:enterosorbent_tablets"), 3).isBlank(),
                "Four distinct valid drugs pass on Medbay level 3");
    }

    private static void radioForecast() {
        var locked = RadioForecast.evaluate(2, true, com.raidpack.blowout.BlowoutPhase.IDLE,
                1000L, 1000L + 600L * 20L, true, com.raidpack.world.RaidModifier.ANOMALY_SURGE);
        require(!locked.unlocked() && !locked.blowoutAvailable() && !locked.surgeNextRaid(),
                "Forecast stays locked below radio level 3");

        // Spread is always 3..5 minutes, deterministic for a given blowout deadline, and contains actual ETA.
        long target = 1000L + 10L * 1200L; // 10 minutes out
        var f1 = RadioForecast.evaluate(3, true, com.raidpack.blowout.BlowoutPhase.IDLE,
                1000L, target, false, com.raidpack.world.RaidModifier.NONE);
        var f2 = RadioForecast.evaluate(3, true, com.raidpack.blowout.BlowoutPhase.IDLE,
                1000L, target, false, com.raidpack.world.RaidModifier.NONE);
        require(f1.equals(f2), "Forecast window is deterministic per blowout deadline");
        int spread = f1.blowoutMaxMin() - f1.blowoutMinMin();
        require(f1.blowoutAvailable() && spread >= 3 && spread <= 5,
                "Blowout ETA spread must be 3..5 minutes, got " + spread);
        require(f1.blowoutMinMin() <= 10 && f1.blowoutMaxMin() >= 10,
                "Actual ETA must fall inside the forecasted window");

        // Active strike / warning / fading do not emit useless live-phase blowout ETA.
        var strike = RadioForecast.evaluate(3, true, com.raidpack.blowout.BlowoutPhase.STRIKE,
                1000L, target, false, com.raidpack.world.RaidModifier.NONE);
        require(!strike.blowoutAvailable(), "No blowout ETA during active strike");

        // Pre-rolled ANOMALY_SURGE modifier flags surge for next raid.
        var modSurge = RadioForecast.evaluate(3, true, com.raidpack.blowout.BlowoutPhase.IDLE,
                1000L, target, false, com.raidpack.world.RaidModifier.ANOMALY_SURGE);
        require(modSurge.surgeNextRaid(), "Pre-rolled ANOMALY_SURGE forecasts next-raid surge");

        // Pending post-blowout aftermath also flags surge for next raid.
        var aftermathSurge = RadioForecast.evaluate(3, true, com.raidpack.blowout.BlowoutPhase.IDLE,
                1000L, target, true, com.raidpack.world.RaidModifier.NONE);
        require(aftermathSurge.surgeNextRaid(), "Pending blowout aftermath forecasts next-raid surge");

        // Disabled blowouts report no blowout ETA while still allowing surge forecast.
        var disabled = RadioForecast.evaluate(3, false, com.raidpack.blowout.BlowoutPhase.IDLE,
                1000L, target, false, com.raidpack.world.RaidModifier.ANOMALY_SURGE);
        require(!disabled.blowoutAvailable() && disabled.surgeNextRaid(),
                "Disabled blowouts omit ETA but preserve surge forecast");

        // Stable per-cycle seed keeps the UI ETA window constant while rain shifts nextBlowoutGameTime.
        long stableSeed = 42L * 0x9E3779B97F4A7C15L ^ 24000L;
        var rainHold1 = RadioForecast.evaluate(3, true, com.raidpack.blowout.BlowoutPhase.IDLE,
                50000L, 50100L, stableSeed, false, com.raidpack.world.RaidModifier.NONE);
        var rainHold2 = RadioForecast.evaluate(3, true, com.raidpack.blowout.BlowoutPhase.IDLE,
                50100L, 50200L, stableSeed, false, com.raidpack.world.RaidModifier.NONE);
        var rainBoundary = RadioForecast.evaluate(3, true, com.raidpack.blowout.BlowoutPhase.IDLE,
                50100L, 50100L, stableSeed, false, com.raidpack.world.RaidModifier.NONE);
        require(rainHold1.equals(rainHold2) && rainHold1.equals(rainBoundary) && rainHold1.blowoutAvailable(),
                "Rain-hold deadline shifts keep the radio UI ETA window stable");

        // Upcoming-blowout radio alert fires once per cycle and never spams during rain holds.
        var farOut = RadioForecast.evaluateBlowoutAlert(true, com.raidpack.blowout.BlowoutPhase.IDLE,
                1000L, 1000L + RadioForecast.ALERT_BLOWOUT_THRESHOLD_TICKS + 1L, 0L, false, 0L);
        require(!farOut.sendAlert() && !farOut.nextAlerted(),
                "No blowout radio alert outside the 5-minute threshold");

        var enterWindow = RadioForecast.evaluateBlowoutAlert(true, com.raidpack.blowout.BlowoutPhase.IDLE,
                1000L, 1000L + RadioForecast.ALERT_BLOWOUT_THRESHOLD_TICKS, 0L, false, 0L);
        require(enterWindow.sendAlert() && enterWindow.nextAlerted() && enterWindow.nextAlertCycle() == 0L,
                "Blowout radio alert fires once when entering the 5-minute window");

        // Repeated 5-second rain holds shift nextBlowoutGameTime without advancing blowoutCycle.
        var alertState = enterWindow;
        for (int step = 0; step < 30; step++) {
            long tick = 7000L + step * 100L;
            // Including exact deadline tick (now == nextBlowout) before BlowoutDirector shifts it.
            alertState = RadioForecast.evaluateBlowoutAlert(true, com.raidpack.blowout.BlowoutPhase.IDLE,
                    tick, tick, 0L, alertState.nextAlerted(), alertState.nextAlertCycle());
            require(!alertState.sendAlert() && alertState.nextAlerted(),
                    "Exact deadline tick during rain hold must not re-arm or resend the alert");
            alertState = RadioForecast.evaluateBlowoutAlert(true, com.raidpack.blowout.BlowoutPhase.IDLE,
                    tick, tick + 100L, 0L, alertState.nextAlerted(), alertState.nextAlertCycle());
            require(!alertState.sendAlert() && alertState.nextAlerted(),
                    "Rain hold step must not spam repeat blowout alerts");
        }

        // Entering an active phase clears the armed flag so the next calm cycle alerts again.
        var warningStart = RadioForecast.evaluateBlowoutAlert(true, com.raidpack.blowout.BlowoutPhase.WARNING,
                10000L, 10000L, 1L, alertState.nextAlerted(), alertState.nextAlertCycle());
        require(!warningStart.sendAlert() && !warningStart.nextAlerted(),
                "Active blowout phase clears the alert latch");

        // Returning offline player who missed an entire emission still receives the alert for the new cycle.
        var missedCycle = RadioForecast.evaluateBlowoutAlert(true, com.raidpack.blowout.BlowoutPhase.IDLE,
                50000L, 52000L, 2L, true, 0L);
        require(missedCycle.sendAlert() && missedCycle.nextAlerted() && missedCycle.nextAlertCycle() == 2L,
                "New blowout cycle alerts even if the player missed the previous active phase");
    }

    private static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }

    private static void expectFailure(Runnable action) {
        try { action.run(); } catch (IllegalArgumentException | ArithmeticException expected) { return; }
        throw new AssertionError("Expected invalid request to fail");
    }
}
