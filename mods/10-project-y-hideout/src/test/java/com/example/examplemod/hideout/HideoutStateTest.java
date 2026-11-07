package com.example.examplemod.hideout;

import net.minecraft.SharedConstants;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.core.BlockPos;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import com.example.examplemod.geometry.StaticBlockModelGeometry;
import com.example.examplemod.pda.RatingProgression.Rank;
import com.example.examplemod.trade.ProjectYTradeCatalog;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.Map;
import java.util.ArrayList;
import java.util.zip.ZipFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.Files;
import java.util.Set;
import java.util.LinkedHashSet;
import java.util.HashMap;
import java.util.zip.GZIPInputStream;

/** Registry/data fixtures only. Does not start a game, server, UI or simulation. */
public final class HideoutStateTest {
    public static void main(String[] args) throws Exception {
        geometryAndPrice();
        orderCatalog();
        unavailableModelIsolation();
        if (args.length > 0) installedEquipmentGeometry(args[0]);
        if (args.length > 0) compactReservations(args[0]);
        SharedConstants.tryDetectVersion();
        var bootstrapped = Bootstrap.class.getDeclaredField("isBootstrapped");
        bootstrapped.setAccessible(true); bootstrapped.setBoolean(null, true);
        BuiltInRegistries.bootStrap();
        net.minecraftforge.registries.GameData.vanillaSnapshot();
        characterLedger();
        armorModules();
        remainingUpgrades();
        shipmentWithdrawal();
        radioStashWithdrawal();
        packetLimits();
        System.out.println("Shelter checks passed: all five stations, model/table geometry, mutagen recipes, armor NBT/durability, radio timers/ledger/markers, persisted partial shipments, stale access and packet bounds. No game started.");
    }
    private static void orderCatalog() {
        var offers = HideoutOrders.catalog();
        var ids = offers.stream().map(ProjectYTradeCatalog.Offer::id).collect(java.util.stream.Collectors.toSet());
        require(ids.size() == offers.size(), "Order catalog IDs must be unique");
        require(ids.containsAll(List.of("pistol_timeless50", "sniper_m95", "armor_rigel", "armor_legion",
                "armor_alba_m", "armor_alba_h", "armor_ao5", "armor_zivcas",
                "order_m249", "order_evolys", "order_minigun", "order_m107", "order_m320", "order_rpg7",
                "order_hk416d", "order_lonetrail")),
                "Master merchant gear and laptop-exclusive gear remain orderable");
        for (String excluded : List.of("pistol_mk23", "pistol_deagle", "rifle_m4a1",
                "armor_kyrtka", "armor_ao2", "armor_bover_balon", "armor_bulat", "armor_ao4",
                "armor_tonga", "armor_albatros_scout", "ammo_556", "caffeine_tablets",
                "ration_bread", "detector_otklik", "construction_sledgehammer", "order_40mm", "order_rpg_rocket")) {
            require(!ids.contains(excluded), "Not eligible for laptop orders: " + excluded);
        }
        for (var offer : offers) {
            require(offer.minRank() == Rank.MASTER || offer.minRank() == Rank.LEGEND,
                    "Order gear must be strictly above Veteran: " + offer.id());
            require(offer.category() == ProjectYTradeCatalog.Category.ARMOR
                            || offer.category() == ProjectYTradeCatalog.Category.WEAPONS && offer.gunId() != null,
                    "Only armor and actual guns belong in laptop orders: " + offer.id());
            require(offer.ammoId() == null && offer.sub() != ProjectYTradeCatalog.Sub.AMMO,
                    "No ammunition, including launcher rounds, can be ordered: " + offer.id());
        }
        for (String ordinary : List.of("ammo_556", "caffeine_tablets", "detector_otklik", "armor_legion"))
            require(ProjectYTradeCatalog.byId(ordinary) != null, "Laptop filtering must preserve ordinary trade: " + ordinary);
    }
    private static void remainingUpgrades() {
        require(HideoutRules.UPGRADES.size() == 5, "All five stations are purchasable");
        require(HideoutRules.price("radio") == 100_000 && HideoutRules.price("workshop") == 250_000
                && HideoutRules.price("laboratory") == 500_000, "Remaining station budgets");
        require(HideoutRules.advanceRadio(20, 40, false) == 0, "Signal cannot overshoot below ready");
        require(HideoutRules.advanceRadio(20, 40, true) == 20, "Pending intel cannot accumulate another signal");
        require(HideoutRules.advanceRadio(20, 0, false) == 20, "Offline time does not advance the radio");
        require(HideoutRules.RADIO_MIN_COOLDOWN == 60 * 60 * 20
                && HideoutRules.RADIO_MIN_COOLDOWN + HideoutRules.RADIO_COOLDOWN_RANGE == 120 * 60 * 20, "Signal interval is 60 to 120 minutes");
        var recipes = HideoutLaboratory.RECIPES;
        require(recipes.size() == 2 && recipes.stream().map(HideoutLaboratory.Recipe::id).distinct().count() == 2, "Two distinct mutagen recipes");
        for (var recipe : recipes) for (var ingredient : recipe.ingredients()) {
            require(ingredient.item().startsWith("mutant_part_") && ingredient.count() > 0, "Only harvested mutant parts are consumed");
        }
        AABB dose = new AABB(.2, 1, .4, .8, 1.5, .6);
        require(HideoutSupports.onSurface(List.of(dose), List.of(new AABB(0, .9, 0, 1, 1, 1))), "Planned table can support radio before either exists");
        require(!HideoutSupports.onSurface(List.of(dose), List.of(new AABB(0, .9, 0, 1, .99, 1))), "Floating device must be rejected");
        require(!HideoutSupports.onSurface(List.of(dose), List.of(new AABB(.3, .9, 0, 1, 1, 1))), "Overhanging device foot must be rejected");
    }
    private static void armorModules() {
        ItemStack original = new ItemStack(Items.DIAMOND_CHESTPLATE);
        original.setDamageValue(123);
        original.getOrCreateTag().putString("CustomOwner", "retained");
        original.enchant(net.minecraft.world.item.enchantment.Enchantments.UNBREAKING, 2);
        ItemStack modified = com.example.examplemod.armor.ArmorModifications.install(original, "lightweight");
        require(com.example.examplemod.armor.ArmorModifications.module(original).isEmpty(), "Preview must not mutate original armor");
        require(modified.getDamageValue() == 123 && modified.getTag().getString("CustomOwner").equals("retained")
                && modified.getEnchantmentTags().equals(original.getEnchantmentTags()), "Installation preserves durability, ownership and enchantments");
        ItemStack replaced = com.example.examplemod.armor.ArmorModifications.install(modified, "life_support");
        require(com.example.examplemod.armor.ArmorModifications.module(replaced).equals("life_support")
                && replaced.getDamageValue() == 123, "Module replacement never repairs armor");
        // A save written before the rework still reads its module after the rename.
        replaced.getOrCreateTag().putString("project_y_armor_module", "mobility");
        require(com.example.examplemod.armor.ArmorModifications.module(replaced).equals("lightweight")
                && com.example.examplemod.armor.ArmorModifications.title(
                        com.example.examplemod.armor.ArmorModifications.module(replaced))
                        .equals("Облегчённые материалы"),
                "Legacy module ids migrate on read");
        ItemStack restored = ItemStack.of(replaced.save(new CompoundTag()));
        require(ItemStack.matches(replaced, restored), "Module survives storage/transfer/save with all suit data");
        expectFailure(() -> com.example.examplemod.armor.ArmorModifications.install(new ItemStack(Items.APPLE), "lightweight"));
        expectFailure(() -> com.example.examplemod.armor.ArmorModifications.install(original, "unknown"));
    }
    private static void geometryAndPrice() {
        for (var r : HideoutLayout.SITES) {
            for (var other : HideoutLayout.SITES) if (r != other)
                require(!r.bounds().intersects(other.bounds()), "Station layout limits must stay separate: " + r.id());
            require(r.bounds().contains(r.anchor().getX()+.5,r.anchor().getY()+.5,r.anchor().getZ()+.5), "Anchor belongs to its site");
        }
        require(!HideoutLayout.site("kitchen").intersects(new AABB(HideoutLayout.BOARD)), "Board cannot block kitchen");
        var sparse = HideoutFootprint.cells(List.of(new AABB(-2,0,0,-1,1,1), new AABB(1,0,0,2,1,1)));
        require(sparse.size() == 2 && !sparse.contains(BlockPos.ZERO), "Empty space between separate equipment parts stays free");
        var boundary = HideoutFootprint.cells(List.of(new AABB(-1.00000001,0,0,.00000001,1,1)));
        require(boundary.equals(java.util.Set.of(new BlockPos(-1,0,0))), "Touching a boundary does not reserve the neighboring cell");
        var crossing = HideoutFootprint.cells(List.of(new AABB(-1,0,0,.1,1,1)));
        require(crossing.contains(BlockPos.ZERO), "A real model overhang must reserve its neighboring cell");
        require(HideoutRules.orderPrice(120_000,2) == 480_000, "Two copies cost twice each merchant price");
        expectFailure(() -> HideoutRules.orderPrice(120_000,3));
        expectFailure(() -> HideoutRules.orderPrice(0,1));
        expectFailure(() -> HideoutRules.orderPrice(Integer.MAX_VALUE,2));
        require(HideoutRules.advanceKitchen(1,20)==0, "Ready meal cannot wrap below zero");
        require(HideoutRules.advanceKitchen(HideoutRules.MEAL_COOLDOWN,0)==HideoutRules.MEAL_COOLDOWN,
                "No elapsed play time does not cook another portion");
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
                    require(registered.contains(p.block()), "Planned equipment must be registered by the installed ZCraft, not just have JSON assets: " + p.block());
                    JsonObject model = StaticBlockModelGeometry.describe("zcraft_decorations:" + p.block(),
                            Map.of("facing", p.facing().getName()), key -> {
                                try {
                                    var entry = zip.getEntry(key);
                                    if (entry == null) return null;
                                    try (var stream = zip.getInputStream(entry)) {
                                        return JsonParser.parseString(new String(stream.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
                                    }
                                } catch (Exception error) { throw new IllegalArgumentException(error); }
                            }, 2048);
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
                    if (kind.equals("kitchen") || kind.equals("laptop")) require(Math.abs(bounds.minY - p.pos().getY()) < .000001,
                            "Floor equipment must have floor contact: " + p.block());
                    if (p.block().equals("dian_nao_zhuo")) require(Math.abs(bounds.minX - p.pos().getX()) < .000001,
                            "Computer desk back must touch the west wall");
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
                            && HideoutSupports.onSurface(entry.getValue(), other.getValue())), "Radio must rest on a real tabletop, not an air cell");
            }
        }
        System.out.println("Installed ZCraft shelter equipment models: bounds, separation and wall/floor/table contact passed");
    }
    private static void unavailableModelIsolation() {
        var failures = new ArrayList<String>();
        var areas = HideoutReservations.fromModelsSafely(p -> {
            if (p.block().equals("gong_zuo_tai_3")) throw new IllegalStateException("Missing registered block");
            if (p.block().equals("yao_xiang_2")) throw new NoClassDefFoundError("Optional model API unavailable");
            return List.of(p.pos());
        }, (p, error) -> failures.add(p.block()));
        require(failures.equals(List.of("gong_zuo_tai_3", "yao_xiang_2")), "Unavailable models report their exact identity once per calculation");
        require(areas.stream().filter(a -> a.id().equals("workshop")).findFirst().orElseThrow().cells().isEmpty(),
                "Unavailable equipment cannot invent a room-sized fallback reservation");
        require(HideoutReservations.conflict(areas, List.of(HideoutLayout.KITCHEN)) != null,
                "A missing future model cannot disable the real kitchen reservation");
        require(HideoutReservations.conflict(areas, List.of(HideoutLayout.BOARD)) != null,
                "The board reservation remains available when another model fails");
        require(HideoutReservations.conflict(areas, List.of(new BlockPos(-5363,75,2720))) != null,
                "Other equipment in the same laboratory remains protected");
        try {
            HideoutReservations.fromModels(p -> { throw new IllegalStateException("Missing model"); });
            throw new AssertionError("Strict asset verification must still reject broken data");
        } catch (IllegalStateException expected) { }
    }
    private static void characterLedger() {
        HideoutData data = new HideoutData(); UUID first = UUID.randomUUID(), second = UUID.randomUUID();
        data.player(first).putBoolean("kitchen",true);
        data.player(first).putLong("KitchenRemaining",12345);
        CompoundTag shipment = new CompoundTag(); shipment.putUUID("Id",UUID.randomUUID());
        shipment.putInt("Paid",480000); data.player(first).put("Order",shipment);
        CompoundTag radio = new CompoundTag(); radio.putUUID("Id", UUID.randomUUID());
        ListTag loot = new ListTag(); loot.add(new ItemStack(Items.EMERALD, 3).save(new CompoundTag()));
        radio.put("Items", loot); data.player(first).put("RadioIntel", radio);
        data.player(first).putBoolean("laboratory", true); data.player(first).putBoolean("workshop", true);
        data.player(first).putBoolean("radio", true); data.player(first).putLong("RadioRemaining", 54321);
        HideoutData restored = HideoutData.load(data.save(new CompoundTag()));
        require(restored.player(first).getBoolean("kitchen"), "Purchased station persists independently of player entity/death");
        require(restored.player(first).getLong("KitchenRemaining")==12345, "Cooldown persists without an offline-time skip");
        require(restored.player(first).getCompound("Order").getInt("Paid")==480000, "Paid order survives reload");
        require(restored.player(first).getBoolean("laboratory") && restored.player(first).getBoolean("workshop")
                && restored.player(first).getBoolean("radio"), "Remaining purchases survive player replacement");
        require(restored.player(first).getLong("RadioRemaining") == 54321
                && HideoutOrders.remaining(restored.player(first).getCompound("RadioIntel")).get(0).getCount() == 3,
                "Radio timer and frozen unclaimed loot survive separately from laptop order");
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
                var model = StaticBlockModelGeometry.describe("zcraft_decorations:" + p.block(), Map.of("facing", p.facing().getName()),
                        key -> assets.computeIfAbsent(key, k -> {
                            try {
                                var entry = zip.getEntry(k);
                                if (entry == null) return null;
                                try (var stream = zip.getInputStream(entry)) {
                                    return JsonParser.parseString(new String(stream.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
                                }
                            } catch (Exception error) { throw new IllegalArgumentException(error); }
                        }), 2048);
                require(model.get("known").getAsBoolean(), "Real planned equipment must have known geometry: " + p.block());
                Set<BlockPos> cells = new LinkedHashSet<>(); cells.add(p.pos());
                var boxes = new ArrayList<AABB>();
                for (var element : model.getAsJsonArray("boxes")) {
                    var b = element.getAsJsonArray();
                    boxes.add(new AABB(b.get(0).getAsDouble(),b.get(1).getAsDouble(),b.get(2).getAsDouble(),
                            b.get(3).getAsDouble(),b.get(4).getAsDouble(),b.get(5).getAsDouble()).move(p.pos()));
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
                require(!area.cells().isEmpty(), "All five upgrades and board need concrete model footprints");
                for (var cell : area.cells()) {
                    require(all.add(cell), "Two stations cannot own the same cell: " + cell);
                    require(HideoutLayout.site(area.id()).bounds().contains(cell.getCenter()), "Equipment footprint exceeds site: " + area.id() + " " + cell);
                }
                System.out.println("Reserved model cells: " + area.id() + " = " + area.cells().size());
            }
            var firstFloor = all.stream().filter(p -> p.getY() < 74).toList();
            require(firstFloor.size() < 80, "Room must not be reserved as large boxes again");
            for (BlockPos cell : BlockPos.betweenClosed(-5355,71,2715,-5350,73,2732))
                require(!all.contains(cell), "Central aisle is not an equipment reservation: " + cell);
            for (BlockPos cell : BlockPos.betweenClosed(-5363,71,2724,-5342,73,2725))
                require(!all.contains(cell), "Stair aisle is not an equipment reservation: " + cell);
            for (BlockPos cell : List.of(new BlockPos(-5360,71,2721), new BlockPos(-5360,73,2727),
                    HideoutLayout.LEGACY_BOARD, new BlockPos(-5358,71,2728), new BlockPos(-5357,75,2723)))
                require(!all.contains(cell), "Unused side/upper cells must stay available for personal furniture: " + cell);
            require(HideoutReservations.conflict(areas, List.of(HideoutLayout.KITCHEN)) != null, "Kitchen protected before purchase");
            var overhang = HideoutFootprint.cells(List.of(new AABB(-5364,71,2720,-5362.9,72,2721)));
            require(HideoutReservations.conflict(areas, overhang) != null, "Outside anchor cannot hide an overhang into equipment");
            System.out.println("Compact reservations: " + firstFloor.size() + " first-floor cells; aisles, work areas, empty gaps and upper space remain free.");
        }
    }
    private static int signedOffset(long value) { int n = (int)(value & 0x1fffff); return n >= 0x100000 ? n - 0x200000 : n; }
    private static void shipmentWithdrawal() {
        ItemStack first = new ItemStack(Items.IRON_SWORD);
        first.getOrCreateTag().putString("CustomOrderData","preserve me");
        ItemStack second = new ItemStack(Items.ARROW,60);
        AtomicReference<CompoundTag> persisted = new AtomicReference<>();
        AtomicBoolean valid = new AtomicBoolean(true);
        var save = (java.util.function.Consumer<List<ItemStack>>) stacks -> {
            CompoundTag order = new CompoundTag(); ListTag list = new ListTag();
            stacks.stream().filter(s -> !s.isEmpty()).forEach(s -> list.add(s.save(new CompoundTag())));
            order.put("Items",list); persisted.set(order);
        };
        ShipmentContents contents = new ShipmentContents(List.of(first,second),save,valid::get);
        require(!contents.canPlaceItem(0,new ItemStack(Items.DIAMOND)), "Shipment cannot act as a free storage cache");
        ItemStack taken = contents.removeItem(0,1);
        require(taken.getTag().getString("CustomOrderData").equals("preserve me"), "Paid item data preserved on extraction");
        require(contents.removeItem(0,1).isEmpty(), "Repeated extraction cannot issue the same item twice");
        // Real shift-click transfers may mutate an existing stack and call setChanged afterwards.
        contents.getItem(1).shrink(17); contents.setChanged();
        List<ItemStack> remaining = HideoutOrders.remaining(persisted.get());
        require(remaining.size()==1 && remaining.get(0).getCount()==43, "Partial stack withdrawal updates persistent order");
        ShipmentContents reopened = new ShipmentContents(remaining,save,valid::get);
        require(reopened.getItem(0).is(Items.ARROW) && reopened.getItem(1).isEmpty(), "Next raid delivers only outstanding contents");
        valid.set(false);
        require(reopened.removeItem(0,43).isEmpty(), "Closed/interrupted raid cannot withdraw through a stale container");
        valid.set(true); reopened.removeItemNoUpdate(0);
        require(HideoutOrders.remaining(persisted.get()).isEmpty(), "Final withdrawal closes order contents without another payment");
    }
    private static void radioStashWithdrawal() {
        int capacity = com.example.examplemod.decor.DecorCrateStorage.CRATE_SLOTS;
        List<ItemStack> initial = new ArrayList<>(java.util.Collections.nCopies(capacity, ItemStack.EMPTY));
        for (int slot = 0; slot < 6; slot++) {
            ItemStack stack = new ItemStack(Items.EMERALD, slot + 1);
            stack.getOrCreateTag().putInt("RadioEntry", slot);
            initial.set(slot, stack);
        }
        initial.set(capacity - 1, new ItemStack(Items.ARROW, 60));
        AtomicReference<CompoundTag> persisted = new AtomicReference<>();
        AtomicBoolean valid = new AtomicBoolean(true);
        var save = (java.util.function.Consumer<List<ItemStack>>) stacks -> {
            CompoundTag intel = new CompoundTag(); ListTag items = new ListTag();
            stacks.stream().filter(stack -> !stack.isEmpty()).forEach(stack -> items.add(stack.save(new CompoundTag())));
            intel.put("Items", items); persisted.set(intel);
        };
        ShipmentContents contents = new ShipmentContents(initial, capacity, save, valid::get);
        require(contents.getContainerSize() == 30 && contents.getItem(5).getCount() == 6,
                "Radio uses the standard crate grid and holds more than two reward entries");
        require(!contents.canPlaceItem(capacity - 1, new ItemStack(Items.DIAMOND)), "Radio cache remains withdrawal-only");
        contents.removeItemNoUpdate(0);
        contents.getItem(capacity - 1).shrink(17); contents.setChanged();
        List<ItemStack> remaining = HideoutOrders.remaining(persisted.get());
        require(remaining.size() == 6 && remaining.get(5).is(Items.ARROW) && remaining.get(5).getCount() == 43,
                "All radio rewards and the partial last-slot stack persist without truncation");
        ShipmentContents reopened = new ShipmentContents(remaining, capacity, save, valid::get);
        require(reopened.getItem(0).getTag().getInt("RadioEntry") == 1,
                "Reopening a radio stash preserves item data and cannot regenerate withdrawn rewards");
        valid.set(false);
        require(reopened.removeItem(5, 43).isEmpty(), "An expired radio container cannot grant its remaining loot");
        valid.set(true);
        for (int slot = 0; slot < reopened.getContainerSize(); slot++) reopened.removeItemNoUpdate(slot);
        require(HideoutOrders.remaining(persisted.get()).isEmpty(), "Full radio withdrawal leaves no saved rewards");
        expectFailure(() -> new ShipmentContents(remaining, save, valid::get));
    }
    private static void packetLimits() {
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            var original = new HideoutActionPacket(UUID.randomUUID(),42,"order","",List.of("rifle_ak","rifle_ak"));
            HideoutActionPacket.encode(original,buffer);
            require(HideoutActionPacket.decode(buffer).equals(original), "Repeated identical items survive request encoding");
            buffer.clear(); buffer.writeUUID(UUID.randomUUID()); buffer.writeVarInt(1);
            buffer.writeUtf("order"); buffer.writeUtf(""); buffer.writeVarInt(3);
            expectFailure(() -> HideoutActionPacket.decode(buffer));
            buffer.clear();
            CompoundTag details = new CompoundTag(); details.putBoolean("laboratory", true); details.putLong("RadioRemaining", 54321);
            var snapshot = new HideoutSnapshotPacket(UUID.randomUUID(), 7, "workshop", BlockPos.ZERO, 800000,
                    true, true, 0, "", "", List.of(), "", false, List.of(), details,
                    List.of(new HideoutWorkshop.Armor(-1, new ItemStack(Items.DIAMOND_CHESTPLATE))));
            HideoutSnapshotPacket.encode(snapshot, buffer);
            var copy = HideoutSnapshotPacket.decode(buffer);
            require(copy.details().equals(details) && copy.armors().get(0).slot() == -1
                    && ItemStack.matches(copy.armors().get(0).stack(), snapshot.armors().get(0).stack()), "Station state and detached suit survive snapshot encoding");
            buffer.clear();
            var marker = new DeliveryMapPacket(true, "minecraft:overworld", new BlockPos(-5200, 71, 2500), true);
            DeliveryMapPacket.encode(marker, buffer);
            require(marker.equals(DeliveryMapPacket.decode(buffer)), "Radio map source cannot be confused with a paid delivery");
        } finally { buffer.release(); }
    }
    private static void require(boolean value,String message) { if(!value) throw new AssertionError(message); }
    private static void expectFailure(Runnable action) {
        try { action.run(); } catch(IllegalArgumentException | ArithmeticException expected) { return; }
        throw new AssertionError("Expected invalid request to fail");
    }
}
