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
        shipmentWithdrawal();
        packetLimits();
        System.out.println("Shelter checks passed: disjoint reservations, ZCraft equipment geometry, prices, high-tier gear catalog, character isolation, persisted partial shipments, stale access and packet bounds. No game started.");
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
        for (String excluded : List.of("pistol_taurus943", "pistol_mk23", "pistol_deagle", "rifle_m4a1",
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
            }
        }
        System.out.println("Installed ZCraft shelter equipment models: bounds, separation and wall/floor contact passed");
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
        HideoutData restored = HideoutData.load(data.save(new CompoundTag()));
        require(restored.player(first).getBoolean("kitchen"), "Purchased station persists independently of player entity/death");
        require(restored.player(first).getLong("KitchenRemaining")==12345, "Cooldown persists without an offline-time skip");
        require(restored.player(first).getCompound("Order").getInt("Paid")==480000, "Paid order survives reload");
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
    private static void packetLimits() {
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            var original = new HideoutActionPacket(UUID.randomUUID(),42,"order","",List.of("rifle_ak","rifle_ak"));
            HideoutActionPacket.encode(original,buffer);
            require(HideoutActionPacket.decode(buffer).equals(original), "Repeated identical items survive request encoding");
            buffer.clear(); buffer.writeUUID(UUID.randomUUID()); buffer.writeVarInt(1);
            buffer.writeUtf("order"); buffer.writeUtf(""); buffer.writeVarInt(3);
            expectFailure(() -> HideoutActionPacket.decode(buffer));
        } finally { buffer.release(); }
    }
    private static void require(boolean value,String message) { if(!value) throw new AssertionError(message); }
    private static void expectFailure(Runnable action) {
        try { action.run(); } catch(IllegalArgumentException | ArithmeticException expected) { return; }
        throw new AssertionError("Expected invalid request to fail");
    }
}
