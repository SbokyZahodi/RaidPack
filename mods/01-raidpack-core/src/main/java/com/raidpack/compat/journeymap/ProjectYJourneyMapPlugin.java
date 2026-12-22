package com.raidpack.compat.journeymap;

import com.raidpack.ExampleMod;
import com.raidpack.client.MapDevOverlayClient;
import com.raidpack.client.MapMarkerClient;
import com.raidpack.client.PdaClient;
import com.raidpack.client.QuestMapStyle;
import com.raidpack.client.RaidHudClient;
import com.raidpack.client.RaidIntelClient;
import com.raidpack.client.SimulationSquadClient;
import com.raidpack.client.ZoneEditorClient;
import com.raidpack.client.ZoneRegionClientCache;
import com.raidpack.network.SyncPdaRatingPacket;
import com.raidpack.network.SyncSimulationSquadsPacket;
import com.raidpack.region.ZoneMarker;
import com.raidpack.region.ZoneRegion;
import com.mojang.logging.LogUtils;
import journeymap.api.v2.client.IClientAPI;
import journeymap.api.v2.client.IClientPlugin;
import journeymap.api.v2.client.display.DisplayType;
import journeymap.api.v2.client.display.MarkerOverlay;
import journeymap.api.v2.client.display.PolygonOverlay;
import journeymap.api.v2.client.event.FullscreenDisplayEvent;
import journeymap.api.v2.client.event.MappingEvent;
import journeymap.api.v2.client.event.PopupMenuEvent;
import journeymap.api.v2.client.fullscreen.ModPopupMenu;
import journeymap.api.v2.client.model.MapImage;
import journeymap.api.v2.client.model.MapPolygon;
import journeymap.api.v2.client.model.MapPolygonWithHoles;
import journeymap.api.v2.client.model.ShapeProperties;
import journeymap.api.v2.client.model.TextProperties;
import journeymap.api.v2.client.util.PolygonHelper;
import journeymap.api.v2.common.event.ClientEventRegistry;
import journeymap.api.v2.common.event.FullscreenEventRegistry;
import journeymap.api.v2.common.JourneyMapPlugin;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Optional JourneyMap API v2 read-only overlay for Project Y objects.
 * Raid boundary, anomaly zones and squads are DEV-only and can be toggled
 * with the "Map DEV overlay" key (shown by default on F8).
 */
@JourneyMapPlugin(apiVersion = "2.0.0")
public final class ProjectYJourneyMapPlugin implements IClientPlugin {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String OVERLAY_GROUP = "RaidPack zones";
    private static final String QUEST_OVERLAY_GROUP = "RaidPack quests";
    private static final String BOSS_OVERLAY_GROUP = "RaidPack bosses";
    private static final String INTEL_OVERLAY_GROUP = "RaidPack discoveries";
    private static final String EXTRACT_OVERLAY_GROUP = "RaidPack exits";
    private static final String SQUAD_OVERLAY_GROUP = "RaidPack squads";
    private static final ResourceLocation MAP_ICON = new ResourceLocation("minecraft", "textures/item/map.png");
    private static final ResourceLocation HOUSE_ICON =
            new ResourceLocation("journeymap", "textures/waypoint/icon/01_structures/jwi31house_full.png");
    private static final ResourceLocation EXIT_ICON =
            new ResourceLocation("journeymap", "textures/waypoint/icon/00_markers/jwi14x.png");
    private static final ResourceLocation SQUAD_ICON =
            new ResourceLocation("minecraft", "textures/item/iron_sword.png");
    private static final ResourceLocation QUEST_ICON =
            new ResourceLocation("journeymap", "textures/waypoint/icon/00_markers/jwi07diamond_full.png");
    private static final int ICON_DISPLAY_SIZE = 24;

    private IClientAPI journeyMap;

    @Override
    public void initialize(IClientAPI api) {
        journeyMap = api;
        JourneyMapFieldHud.initialize();
        com.raidpack.client.PdaTaskMap.install(new PdaJourneyMap(api));
        PdaJourneyMap.initializeInput();
        QuestMapLabels.initialize(api);
        ZoneRegionClientCache.addListener(this::refreshOverlays);
        PdaClient.addTaskMapListener(this::refreshOverlays);
        MapMarkerClient.addListener(this::refreshOverlays);
        RaidHudClient.addListener(this::refreshOverlays);
        RaidIntelClient.addListener(this::refreshOverlays);
        com.raidpack.hideout.client.HideoutClient.addMapListener(this::refreshOverlays);
        SimulationSquadClient.addListener(this::refreshOverlays);
        MapDevOverlayClient.addListener(this::refreshOverlays);
        ClientEventRegistry.MAPPING_EVENT.subscribe(ExampleMod.MODID, this::onMapping);
        FullscreenEventRegistry.ADDON_BUTTON_DISPLAY_EVENT.subscribe(ExampleMod.MODID, this::addEditorButton);
        FullscreenEventRegistry.FULLSCREEN_POPUP_MENU_EVENT.subscribe(ExampleMod.MODID, this::addPopupItem);
        refreshOverlays();
        LOGGER.info("RaidPack JourneyMap read-only overlay initialized");
    }

    @Override
    public String getModId() {
        return ExampleMod.MODID;
    }

    private void onMapping(MappingEvent event) {
        if (event.getStage() == MappingEvent.Stage.MAPPING_STARTED) {
            refreshOverlays();
        } else if (journeyMap != null) {
            journeyMap.removeAll(ExampleMod.MODID);
        }
    }

    private void addEditorButton(FullscreenDisplayEvent.AddonButtonDisplayEvent event) {
        if (!MapDevOverlayClient.isEnabled()) {
            return;
        }
        event.getThemeButtonDisplay().addThemeButton(
                ExampleMod.MODID, tr("g5.map.theme_button"), MAP_ICON,
                button -> ZoneEditorClient.open());
    }

    private void addPopupItem(PopupMenuEvent.FullscreenPopupMenuEvent event) {
        if (!MapDevOverlayClient.isEnabled()) {
            return;
        }
        ModPopupMenu menu = event.getPopupMenu();
        menu.addMenuItem(tr("g5.map.open_editor"), ignored -> ZoneEditorClient.open());
    }

    private static boolean isGameplayType(String type) {
        return switch (type) {
            case "safe", "spawn", "extraction", "loot" -> true;
            default -> false;
        };
    }

    private void refreshOverlays() {
        if (journeyMap == null) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            journeyMap.removeAll(ExampleMod.MODID);
            return;
        }

        ResourceKey<Level> dimension = minecraft.level.dimension();
        String dimensionId = dimension.location().toString();
        int mapY = minecraft.player == null ? 70 : minecraft.player.blockPosition().getY();
        boolean markersAccepted = journeyMap.playerAccepts(ExampleMod.MODID, DisplayType.Marker);
        boolean polygonsAccepted = journeyMap.playerAccepts(ExampleMod.MODID, DisplayType.Polygon);
        journeyMap.removeAll(ExampleMod.MODID);

        List<String> activeExits = RaidHudClient.snapshot().activeExits();
        List<String> lockedExits = RaidHudClient.snapshot().lockedExits();

        for (ZoneRegion region : ZoneRegionClientCache.getRegions()) {
            if (!region.dimensionId().equals(dimensionId)) {
                continue;
            }
            String type = region.type().toLowerCase(Locale.ROOT);
            try {
                if (!isGameplayType(type) && !MapDevOverlayClient.isEnabled()) {
                    // DEV-only zones (raid boundary, anomaly zones, ...).
                    continue;
                }
                switch (type) {
                    case "safe" -> {
                        if (markersAccepted) {
                            journeyMap.show(createSafeMarker(region, dimension));
                        }
                    }
                    case "extraction" -> {
                        if (!markersAccepted) {
                            break;
                        }
                        if (activeExits.contains(region.id())) {
                            journeyMap.show(createExitMarker(region, dimension));
                        } else if (lockedExits.contains(region.id())) {
                            journeyMap.show(createLockedExitMarker(region, dimension));
                        }
                    }
                    default -> {
                        if (polygonsAccepted
                                && (MapDevOverlayClient.isEnabled() || type.equals("loot"))) {
                            for (PolygonOverlay overlay : createOverlays(region, dimension, mapY)) {
                                journeyMap.show(overlay);
                            }
                        }
                    }
                }
            } catch (Exception exception) {
                LOGGER.warn("Unable to show RaidPack zone {} in JourneyMap", region.id(), exception);
            }
        }

        for (SyncPdaRatingPacket.TaskSnapshot task : PdaClient.activeTasks()) {
            for (SyncPdaRatingPacket.PointView point : task.points()) {
                // Подпись полигона рисуется по центру круга — прямо под иконкой пина.
                // Поэтому подпись живёт только на пине (JourneyMap выносит её в сторону
                // от иконки), а полигон остаётся без подписи, пока пин виден.
                // Если маркеры отключены, подпись возвращается полигону —
                // иконки тогда нет и перекрывать нечему.
                boolean showArea = polygonsAccepted;
                boolean showPin = markersAccepted;
                PolygonOverlay questOverlay = showArea
                        ? createQuestOverlay(dimension, task, point, !showPin)
                        : null;
                if (questOverlay != null) {
                    try {
                        journeyMap.show(questOverlay);
                        if (QuestMapStyle.of(task).id().equals("artifact_delivery")) {
                            // Fullscreen uses a dashed Modern UI perimeter. Keep a native
                            // outline for the minimap and web map, where that layer is absent.
                            PolygonOverlay border = createQuestOverlay(dimension, task, point, false);
                            border.getShapeProperties().setFillOpacity(0).setStrokeOpacity(0.9f);
                            border.setActiveUIs(journeymap.api.v2.common.Context.UI.Minimap,
                                    journeymap.api.v2.common.Context.UI.Webmap);
                            journeyMap.show(border);
                        }
                    } catch (Exception exception) {
                        LOGGER.warn("Unable to show RaidPack quest area in JourneyMap", exception);
                    }
                }
                MarkerOverlay questPin = showPin
                        ? createQuestPin(dimension, task, point)
                        : null;
                if (questPin != null) {
                    try {
                        journeyMap.show(questPin);
                    } catch (Exception exception) {
                        LOGGER.warn("Unable to show RaidPack quest marker in JourneyMap", exception);
                    }
                }
            }
        }

        if (markersAccepted || polygonsAccepted) {
            for (var marker : MapMarkerClient.markers(dimensionId)) {
                try {
                    int color = switch (marker.kind()) {
                        case "boss", "hotzone" -> 0xFF7A6B;
                        case "rift" -> 0xCBBDE1;
                        default -> 0xD9A657;
                    };
                    if (marker.radius() > 0) {
                        if (!polygonsAccepted) continue;
                        var polygon = new MapPolygonWithHoles(new MapPolygon(
                                createCircle(marker.x(), mapY, marker.z(), marker.radius())), List.of());
                        var shape = new ShapeProperties().setFillColor(color).setFillOpacity(.14f)
                                .setStrokeColor(color).setStrokeWidth(1.5f)
                                .setStrokeOpacity("unstable".equals(marker.kind()) ? .25f : .8f);
                        var area = new PolygonOverlay(ExampleMod.MODID, dimension, shape, polygon);
                        String markerLabel = MapMarkerClient.displayLabel(marker);
                        area.setOverlayGroupName(BOSS_OVERLAY_GROUP);
                        area.setTitle(markerLabel);
                        area.setLabel(markerLabel);
                        area.setDisplayOrder(220);
                        journeyMap.show(area);
                        continue;
                    }
                    if (!markersAccepted) continue;
                    boolean convoy = "convoy".equals(marker.kind());
                    MapImage icon = (convoy
                            ? new MapImage(new ResourceLocation(ExampleMod.MODID, "textures/gui/factions/mercenary.png"), 128, 128)
                            : new MapImage(QUEST_ICON, 16, 16))
                            .setDisplayWidth(ICON_DISPLAY_SIZE).setDisplayHeight(ICON_DISPLAY_SIZE)
                            .setColor(color).centerAnchors();
                    MarkerOverlay pin = new MarkerOverlay(ExampleMod.MODID,
                            new BlockPos(marker.x(), mapY, marker.z()), icon);
                    pin.setDimension(dimension);
                    String markerLabel = MapMarkerClient.displayLabel(marker);
                    pin.setOverlayGroupName(BOSS_OVERLAY_GROUP);
                    pin.setTitle(markerLabel);
                    pin.setLabel(markerLabel);
                    pin.setDisplayOrder(220);
                    journeyMap.show(pin);
                } catch (Exception exception) {
                    LOGGER.warn("Unable to show RaidPack world marker in JourneyMap", exception);
                }
            }
        }

        var intel = RaidIntelClient.snapshot();
        for (var cache : intel.caches()) {
            if (cache.radius() <= 0 || cache.found() || !intel.dimension().equals(dimensionId)) continue;
            try {
                String label = Component.translatable("ui.raidpack.intel.map_label", cache.level()).getString();
                int color = 0xD9A657;
                if (polygonsAccepted) {
                    MapPolygonWithHoles polygon = new MapPolygonWithHoles(
                            new MapPolygon(createCircle(cache.x(), mapY, cache.z(), cache.radius())), List.of());
                    ShapeProperties shape = new ShapeProperties()
                            .setStrokeWidth(1.5f).setStrokeColor(color).setStrokeOpacity(0.9f)
                            .setFillColor(color).setFillOpacity(0.12f);
                    PolygonOverlay area = new PolygonOverlay(ExampleMod.MODID, dimension, shape, polygon);
                    area.setOverlayGroupName(INTEL_OVERLAY_GROUP);
                    area.setTitle(label);
                    if (!markersAccepted) area.setLabel(label);
                    area.setDisplayOrder(225);
                    journeyMap.show(area);
                }
                if (markersAccepted) {
                    MapImage icon = new MapImage(QUEST_ICON, 16, 16)
                            .setDisplayWidth(ICON_DISPLAY_SIZE).setDisplayHeight(ICON_DISPLAY_SIZE)
                            .setColor(color).centerAnchors();
                    MarkerOverlay pin = new MarkerOverlay(ExampleMod.MODID,
                            new BlockPos(cache.x(), mapY, cache.z()), icon);
                    pin.setDimension(dimension);
                    pin.setOverlayGroupName(INTEL_OVERLAY_GROUP);
                    pin.setTitle(label);
                    pin.setLabel(label);
                    pin.setDisplayOrder(226);
                    journeyMap.show(pin);
                }
            } catch (Exception exception) {
                LOGGER.warn("Unable to show RaidPack discovery area in JourneyMap", exception);
            }
        }

        var shipment = com.raidpack.hideout.client.HideoutClient.delivery();
        if (shipment.active() && shipment.dimension().equals(dimensionId)) {
            try {
                int color = 0xFFAF32;
                String title = tr("g5.map.shipment");
                String group = "RaidPack shipment";
                if (polygonsAccepted) {
                    MapPolygonWithHoles polygon = new MapPolygonWithHoles(
                            new MapPolygon(createCircle(shipment.pos().getX(), mapY, shipment.pos().getZ(), 24)), List.of());
                    ShapeProperties shape = new ShapeProperties().setStrokeWidth(1.5f)
                            .setStrokeColor(color).setStrokeOpacity(.9f).setFillColor(color).setFillOpacity(.12f);
                    PolygonOverlay area = new PolygonOverlay(ExampleMod.MODID, dimension, shape, polygon);
                    area.setOverlayGroupName(group); area.setTitle(title);
                    if (!markersAccepted) area.setLabel(title);
                    journeyMap.show(area);
                }
                if (markersAccepted) {
                    MapImage icon = new MapImage(QUEST_ICON,16,16).setDisplayWidth(ICON_DISPLAY_SIZE)
                            .setDisplayHeight(ICON_DISPLAY_SIZE).setColor(color).centerAnchors();
                    MarkerOverlay pin = new MarkerOverlay(ExampleMod.MODID, shipment.pos(), icon);
                    pin.setDimension(dimension); pin.setOverlayGroupName(group);
                    pin.setTitle(title); pin.setLabel(title); pin.setDisplayOrder(230);
                    journeyMap.show(pin);
                }
            } catch (Exception exception) { LOGGER.warn("Unable to show shipment in JourneyMap", exception); }
        }

        SimulationSquadClient.Snapshot squadSnapshot = SimulationSquadClient.snapshot();
        if (MapDevOverlayClient.isEnabled() && squadSnapshot.dimension().equals(dimensionId)) {
            for (SyncSimulationSquadsPacket.Squad squad : squadSnapshot.squads()) {
                if (!markersAccepted) {
                    continue;
                }
                try {
                    journeyMap.show(createSquadMarker(squad, dimension));
                } catch (Exception exception) {
                    LOGGER.warn("Unable to show RaidPack squad {} in JourneyMap", squad.name(), exception);
                }
            }
        }
    }

    private static MarkerOverlay createSafeMarker(ZoneRegion region, ResourceKey<Level> dimension) {
        MapImage icon = new MapImage(HOUSE_ICON, 16, 16)
                .setDisplayWidth(ICON_DISPLAY_SIZE)
                .setDisplayHeight(ICON_DISPLAY_SIZE)
                .centerAnchors();
        MarkerOverlay overlay = new MarkerOverlay(
                ExampleMod.MODID, regionCenter(region), icon);
        overlay.setDimension(dimension);
        overlay.setOverlayGroupName(OVERLAY_GROUP);
        overlay.setTitle(tr("g5.map.safezone"));
        overlay.setLabel(markerLabel(region, tr("g5.map.safezone_base")));
        overlay.setDisplayOrder(110);
        return overlay;
    }

    private static MarkerOverlay createExitMarker(ZoneRegion region, ResourceKey<Level> dimension) {
        MapImage icon = new MapImage(EXIT_ICON, 16, 16)
                .setDisplayWidth(ICON_DISPLAY_SIZE)
                .setDisplayHeight(ICON_DISPLAY_SIZE)
                .setColor(0xFF8C42)
                .centerAnchors();
        MarkerOverlay overlay = new MarkerOverlay(
                ExampleMod.MODID, regionCenter(region), icon);
        overlay.setDimension(dimension);
        overlay.setOverlayGroupName(EXTRACT_OVERLAY_GROUP);
        overlay.setTitle(tr("g5.map.active_exit"));
        overlay.setLabel(markerLabel(region, tr("g5.map.active_exit_label", region.id())));
        overlay.setDisplayOrder(120);
        return overlay;
    }

    private static MarkerOverlay createLockedExitMarker(ZoneRegion region, ResourceKey<Level> dimension) {
        MapImage icon = new MapImage(EXIT_ICON, 16, 16)
                .setDisplayWidth(ICON_DISPLAY_SIZE)
                .setDisplayHeight(ICON_DISPLAY_SIZE)
                .setColor(0xFF878E8A)
                .centerAnchors();
        MarkerOverlay overlay = new MarkerOverlay(
                ExampleMod.MODID, regionCenter(region), icon);
        overlay.setDimension(dimension);
        overlay.setOverlayGroupName(EXTRACT_OVERLAY_GROUP);
        overlay.setTitle(tr("g5.map.locked_exit"));
        overlay.setLabel(tr("pda.raidpack.map.exit_locked"));
        overlay.setDisplayOrder(120);
        return overlay;
    }

    private static MarkerOverlay createSquadMarker(
            SyncSimulationSquadsPacket.Squad squad, ResourceKey<Level> dimension) {
        MapImage icon = new MapImage(SQUAD_ICON, 16, 16)
                .setDisplayWidth(ICON_DISPLAY_SIZE)
                .setDisplayHeight(ICON_DISPLAY_SIZE)
                .setColor(presenceColor(squad.presence()))
                .centerAnchors();
        MarkerOverlay overlay = new MarkerOverlay(
                ExampleMod.MODID,
                new BlockPos((int) Math.floor(squad.x()), (int) Math.floor(squad.y()),
                        (int) Math.floor(squad.z())),
                icon);
        overlay.setDimension(dimension);
        overlay.setOverlayGroupName(SQUAD_OVERLAY_GROUP);
        overlay.setTitle(tr("g5.map.squad_title"));
        overlay.setLabel(squadLabel(squad));
        overlay.setDisplayOrder(130);
        return overlay;
    }

    private static String tr(String key, Object... args) {
        return I18n.get(key, args);
    }

    private static String squadLabel(SyncSimulationSquadsPacket.Squad squad) {
        String base = tr("g5.map.squad_label", squad.name(), presenceLabel(squad.presence()), squad.living(), squad.members(), squad.behavior(), squad.waypoint(), squad.generation());
        String status = com.raidpack.client.SimulationSquadStatus.describe(
                squad.presence(), squad.denial(), squad.denialDetail());
        return status.isEmpty() ? base : tr("g5.map.squad_label_status", base, status);
    }

    private static String presenceLabel(String presence) {
        return switch (presence) {
            case "VIRTUAL" -> tr("g5.map.presence_virtual");
            case "MATERIALIZING" -> tr("g5.map.presence_materializing");
            case "ACTIVE" -> tr("g5.map.presence_active");
            case "DEMATERIALIZING" -> tr("g5.map.presence_dematerializing");
            case "FINISHED" -> tr("g5.map.presence_finished");
            default -> presence;
        };
    }

    private static int presenceColor(String presence) {
        return switch (presence) {
            case "VIRTUAL" -> 0x4EA1FF;
            case "MATERIALIZING" -> 0xF5C542;
            case "ACTIVE" -> 0xF06464;
            case "DEMATERIALIZING" -> 0xBF5AF2;
            case "FINISHED" -> 0x8E8E93;
            default -> 0xFFFFFF;
        };
    }

    private static String markerLabel(ZoneRegion region, String fallback) {
        String markerId = region.id() + "_marker";
        for (ZoneMarker marker : ZoneRegionClientCache.getMarkers()) {
            if (marker.id().equals(markerId) && !marker.label().isBlank()) {
                return marker.label();
            }
        }
        return fallback;
    }

    private static BlockPos regionCenter(ZoneRegion region) {
        return new BlockPos(
                (region.min().getX() + region.max().getX()) / 2,
                (region.min().getY() + region.max().getY()) / 2,
                (region.min().getZ() + region.max().getZ()) / 2);
    }

    private static PolygonOverlay createQuestOverlay(
            ResourceKey<Level> dimension,
            SyncPdaRatingPacket.TaskSnapshot task,
            SyncPdaRatingPacket.PointView point,
            boolean withLabel) {
        String taskId = task.taskId();
        int radius = task.targetRadius();
        if (taskId.isBlank() || radius <= 0) {
            return null;
        }

        int x = point.x();
        int y = point.y();
        int z = point.z();
        MapPolygonWithHoles polygon = new MapPolygonWithHoles(
                new MapPolygon(createCircle(x, y, z, radius)), List.of());
        int color = QuestMapStyle.of(task).color();
        ShapeProperties shape = new ShapeProperties()
                .setStrokeWidth(1.0f)
                .setStrokeColor(color)
                .setStrokeOpacity(QuestMapStyle.of(task).id().equals("artifact_delivery") ? 0 : 0.9f)
                .setFillColor(color)
                .setFillOpacity(0.07f);
        PolygonOverlay overlay = new PolygonOverlay(ExampleMod.MODID, dimension, shape, polygon);
        overlay.setOverlayGroupName(QUEST_OVERLAY_GROUP);
        // No native title: JourneyMap would draw its legacy hover tooltip above the
        // zone. Fullscreen already uses the Modern UI quest card and pin label.
        if (withLabel) {
            int pointIndex = task.points().indexOf(point) + 1;
            overlay.setLabel(QuestMapStyle.of(task).label(task, pointIndex - 1));
        }
        overlay.setDisplayOrder(220);
        return overlay;
    }

    /** Smooth circle approximation around a quest point. */
    private static List<BlockPos> createCircle(int cx, int y, int cz, int radius) {
        List<BlockPos> points = new ArrayList<>(64);
        for (int i = 0; i < 64; i++) {
            double angle = Math.PI * 2 * i / 64d;
            points.add(new BlockPos(
                    (int) Math.round(cx + Math.cos(angle) * radius),
                    y,
                    (int) Math.round(cz + Math.sin(angle) * radius)));
        }
        return points;
    }

    private static MarkerOverlay createQuestPin(
            ResourceKey<Level> dimension,
            SyncPdaRatingPacket.TaskSnapshot task,
            SyncPdaRatingPacket.PointView point) {
        String taskId = task.taskId();
        if (taskId.isBlank()) {
            return null;
        }
        QuestMapStyle style = QuestMapStyle.of(task);
        MapImage icon = new MapImage(style.icon(), QuestMapStyle.TEXTURE_SIZE, QuestMapStyle.TEXTURE_SIZE)
                .setDisplayWidth(QuestMapStyle.DISPLAY_SIZE).setDisplayHeight(QuestMapStyle.DISPLAY_SIZE)
                .setColor(0xFFFFFF).setBlur(true).centerAnchors();
        MarkerOverlay overlay = new MarkerOverlay(
                ExampleMod.MODID, new BlockPos(point.x(), point.y(), point.z()), icon);
        overlay.setDimension(dimension);
        overlay.setOverlayGroupName(QUEST_OVERLAY_GROUP);
        overlay.setTitle(tr("g5.map.quest_point"));
        overlay.setLabel(style.label(task, task.points().indexOf(point)));
        // Fullscreen pins and collision-aware cards are drawn by Modern UI.
        // Native markers remain available to the minimap and web map.
        overlay.setActiveUIs(journeymap.api.v2.common.Context.UI.Minimap,
                journeymap.api.v2.common.Context.UI.Webmap);
        overlay.setTextProperties(new TextProperties().setColor(0xF0EEE6)
                .setBackgroundColor(0x141B1E).setBackgroundOpacity(0.94f)
                .setFontShadow(false).setOffsetX(18).setOffsetY(-9));
        overlay.setDisplayOrder(221);
        return overlay;
    }

    private static List<PolygonOverlay> createOverlays(ZoneRegion region, ResourceKey<Level> dimension, int mapY) {
        boolean outlineOnly = region.type().equalsIgnoreCase("raid");
        ShapeProperties shape = new ShapeProperties()
                .setStrokeWidth(1.5f)
                .setStrokeColor(colorFor(region.type()))
                .setStrokeOpacity(0.85f)
                .setFillColor(colorFor(region.type()))
                .setFillOpacity(outlineOnly ? 0.0f : 0.15f);
        TextProperties text = new TextProperties()
                .setColor(colorFor(region.type()))
                .setBackgroundColor(0x101820)
                .setOpacity(0.9f)
                .setBackgroundOpacity(0.7f)
                .setFontShadow(true)
                .setMinZoom(2);
        List<MapPolygonWithHoles> polygons = new ArrayList<>();
        if (region.shape() == ZoneRegion.Shape.CHUNKS) {
            List<ChunkPos> chunks = region.chunks().stream().map(ChunkPos::new).toList();
            return createChunkOverlays(region.id(), region.type(), dimension, mapY, chunks, outlineOnly);
        } else if (region.shape() == ZoneRegion.Shape.POLYGON) {
            polygons.add(new MapPolygonWithHoles(new MapPolygon(region.polygon()), List.of()));
        } else {
            polygons.add(new MapPolygonWithHoles(
                    PolygonHelper.createBlockRect(region.min(), region.max()), List.of()));
        }

        List<PolygonOverlay> overlays = new ArrayList<>(polygons.size());
        for (MapPolygonWithHoles polygon : polygons) {
            PolygonOverlay overlay = new PolygonOverlay(
                    ExampleMod.MODID, dimension, shape, polygon);
            overlay.setOverlayGroupName(OVERLAY_GROUP);
            overlay.setTitle("RaidPack zone");
            overlay.setLabel(region.id() + " [" + region.type() + "]");
            overlay.setTextProperties(text);
            overlay.setDisplayOrder(100);
            overlays.add(overlay);
        }
        return overlays;
    }

    private static List<PolygonOverlay> createChunkOverlays(
            String id,
            String type,
            ResourceKey<Level> dimension,
            int mapY,
            List<ChunkPos> chunks,
            boolean outlineOnly) {
        ShapeProperties shape = new ShapeProperties()
                .setStrokeWidth(1.5f)
                .setStrokeColor(colorFor(type))
                .setStrokeOpacity(0.85f)
                .setFillColor(colorFor(type))
                .setFillOpacity(outlineOnly ? 0.0f : 0.15f);
        TextProperties text = new TextProperties()
                .setColor(colorFor(type))
                .setBackgroundColor(0x101820)
                .setOpacity(0.9f)
                .setBackgroundOpacity(0.7f)
                .setFontShadow(true)
                .setMinZoom(2);
        List<PolygonOverlay> overlays = new ArrayList<>();
        for (MapPolygonWithHoles polygon : PolygonHelper.createChunksPolygon(chunks, mapY)) {
            PolygonOverlay overlay = new PolygonOverlay(
                    ExampleMod.MODID, dimension, shape, polygon);
            overlay.setOverlayGroupName(OVERLAY_GROUP);
            overlay.setTitle("RaidPack zone");
            overlay.setLabel(id + " [" + type + "]");
            overlay.setTextProperties(text);
            overlay.setDisplayOrder(100);
            overlays.add(overlay);
        }
        return overlays;
    }

    private static int colorFor(String type) {
        return switch (type.toLowerCase(Locale.ROOT)) {
            case "safe" -> 0x34C759;
            case "spawn" -> 0x4EA1FF;
            case "extraction" -> 0xFF8C42;
            case "loot" -> 0xF5C542;
            case "anomaly" -> 0xBF5AF2;
            case "quest" -> 0x35D0BA;
            case "raid" -> 0xF06464;
            default -> 0xFFFFFF;
        };
    }
}
