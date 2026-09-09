package com.example.examplemod.compat.journeymap;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.client.PdaClient;
import com.example.examplemod.client.RaidHudClient;
import com.example.examplemod.client.SimulationSquadClient;
import com.example.examplemod.client.ZoneEditorClient;
import com.example.examplemod.client.ZoneRegionClientCache;
import com.example.examplemod.network.SyncPdaReputationPacket;
import com.example.examplemod.network.SyncSimulationSquadsPacket;
import com.example.examplemod.pda.ProjectYPdaCatalog;
import com.example.examplemod.region.ZoneMarker;
import com.example.examplemod.region.ZoneRegion;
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
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Optional JourneyMap API v2 read-only overlay for Project Y objects. */
@JourneyMapPlugin(apiVersion = "2.0.0")
public final class ProjectYJourneyMapPlugin implements IClientPlugin {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String OVERLAY_GROUP = "Project Y zones";
    private static final String QUEST_OVERLAY_GROUP = "Project Y quests";
    private static final String EXTRACT_OVERLAY_GROUP = "Project Y exits";
    private static final String SQUAD_OVERLAY_GROUP = "Project Y squads";
    private static final ResourceLocation MAP_ICON = new ResourceLocation("minecraft", "textures/item/map.png");
    private static final ResourceLocation HOUSE_ICON =
            new ResourceLocation("journeymap", "textures/waypoint/icon/01_structures/jwi31house_full.png");
    private static final ResourceLocation EXIT_ICON =
            new ResourceLocation("journeymap", "textures/waypoint/icon/00_markers/jwi14x.png");
    private static final ResourceLocation SQUAD_ICON =
            new ResourceLocation("minecraft", "textures/item/iron_sword.png");
    private static final int ICON_DISPLAY_SIZE = 24;

    private IClientAPI journeyMap;

    @Override
    public void initialize(IClientAPI api) {
        journeyMap = api;
        ZoneRegionClientCache.addListener(this::refreshOverlays);
        PdaClient.addTaskMapListener(this::refreshOverlays);
        RaidHudClient.addListener(this::refreshOverlays);
        SimulationSquadClient.addListener(this::refreshOverlays);
        ClientEventRegistry.MAPPING_EVENT.subscribe(ExampleMod.MODID, this::onMapping);
        FullscreenEventRegistry.ADDON_BUTTON_DISPLAY_EVENT.subscribe(ExampleMod.MODID, this::addEditorButton);
        FullscreenEventRegistry.FULLSCREEN_POPUP_MENU_EVENT.subscribe(ExampleMod.MODID, this::addPopupItem);
        refreshOverlays();
        LOGGER.info("Project Y JourneyMap read-only overlay initialized");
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
        event.getThemeButtonDisplay().addThemeButton(
                ExampleMod.MODID,
                "Project Y: зоны",
                MAP_ICON,
                button -> ZoneEditorClient.open());
    }

    private void addPopupItem(PopupMenuEvent.FullscreenPopupMenuEvent event) {
        ModPopupMenu menu = event.getPopupMenu();
        menu.addMenuItem("Открыть редактор зон Project Y", ignored -> ZoneEditorClient.open());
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

        for (ZoneRegion region : ZoneRegionClientCache.getRegions()) {
            if (!region.dimensionId().equals(dimensionId)) {
                continue;
            }
            String type = region.type().toLowerCase(Locale.ROOT);
            try {
                switch (type) {
                    case "safe" -> {
                        if (markersAccepted) {
                            journeyMap.show(createSafeMarker(region, dimension));
                        }
                    }
                    case "extraction" -> {
                        // Exits are only shown while they are active in the current raid.
                        if (markersAccepted && activeExits.contains(region.id())) {
                            journeyMap.show(createExitMarker(region, dimension));
                        }
                    }
                    default -> {
                        if (polygonsAccepted) {
                            for (PolygonOverlay overlay : createOverlays(region, dimension, mapY)) {
                                journeyMap.show(overlay);
                            }
                        }
                    }
                }
            } catch (Exception exception) {
                LOGGER.warn("Unable to show Project Y zone {} in JourneyMap", region.id(), exception);
            }
        }

        for (SyncPdaReputationPacket.TaskSnapshot task : PdaClient.activeTasks()) {
            PolygonOverlay questOverlay = createQuestOverlay(dimension, task);
            if (questOverlay == null) {
                continue;
            }
            try {
                journeyMap.show(questOverlay);
            } catch (Exception exception) {
                LOGGER.warn("Unable to show Project Y quest area in JourneyMap", exception);
            }
        }

        SimulationSquadClient.Snapshot squadSnapshot = SimulationSquadClient.snapshot();
        if (squadSnapshot.dimension().equals(dimensionId)) {
            for (SyncSimulationSquadsPacket.Squad squad : squadSnapshot.squads()) {
                if (!markersAccepted) {
                    continue;
                }
                try {
                    journeyMap.show(createSquadMarker(squad, dimension));
                } catch (Exception exception) {
                    LOGGER.warn("Unable to show Project Y squad {} in JourneyMap", squad.name(), exception);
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
        overlay.setTitle("Сейв-зона");
        overlay.setLabel(markerLabel(region, "Сейв-зона: база"));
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
        overlay.setTitle("Активный выход");
        overlay.setLabel(markerLabel(region, "Активный выход: " + region.id()));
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
        overlay.setTitle("Отряд симуляции");
        overlay.setLabel(squadLabel(squad));
        overlay.setDisplayOrder(130);
        return overlay;
    }

    private static String squadLabel(SyncSimulationSquadsPacket.Squad squad) {
        StringBuilder label = new StringBuilder("Отряд ").append(squad.name())
                .append(" [").append(presenceLabel(squad.presence())).append("]");
        label.append(" · живых ").append(squad.living()).append('/').append(squad.members());
        label.append(" · ").append(squad.behavior()).append(" wp").append(squad.waypoint());
        label.append(" · поколение ").append(squad.generation());
        if (!"NONE".equals(squad.denial())) {
            label.append(" · отказ ").append(squad.denial());
        }
        return label.toString();
    }

    private static String presenceLabel(String presence) {
        return switch (presence) {
            case "VIRTUAL" -> "ОФЛАЙН";
            case "MATERIALIZING" -> "МАТЕРИАЛИЗАЦИЯ";
            case "ACTIVE" -> "АКТИВЕН";
            case "DEMATERIALIZING" -> "ДЕМАТЕРИАЛИЗАЦИЯ";
            case "FINISHED" -> "ЗАВЕРШЁН";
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
            SyncPdaReputationPacket.TaskSnapshot task) {
        String taskId = task.taskId();
        int radius = task.targetRadius();
        if (taskId.isBlank() || radius <= 0) {
            return null;
        }

        int x = task.targetX();
        int y = task.targetY();
        int z = task.targetZ();
        MapPolygonWithHoles polygon = new MapPolygonWithHoles(
                PolygonHelper.createBlockRect(
                        new BlockPos(x - radius, y, z - radius),
                        new BlockPos(x + radius, y, z + radius)),
                List.of());
        int color = colorFor("quest");
        ShapeProperties shape = new ShapeProperties()
                .setStrokeWidth(3.0f)
                .setStrokeColor(color)
                .setStrokeOpacity(1.0f)
                .setFillColor(color)
                .setFillOpacity(0.24f);
        TextProperties text = new TextProperties()
                .setColor(color)
                .setBackgroundColor(0x101820)
                .setOpacity(1.0f)
                .setBackgroundOpacity(0.9f)
                .setFontShadow(true)
                .setMinZoom(1);
        PolygonOverlay overlay = new PolygonOverlay(ExampleMod.MODID, dimension, shape, polygon);
        overlay.setOverlayGroupName(QUEST_OVERLAY_GROUP);
        overlay.setTitle("Зона для выполнения задания");
        overlay.setLabel("Зона задания: " + taskLabel(taskId));
        overlay.setTextProperties(text);
        overlay.setDisplayOrder(220);
        return overlay;
    }

    private static String taskLabel(String taskId) {
        ProjectYPdaCatalog.Task task = ProjectYPdaCatalog.task(taskId);
        if (task == null) {
            return taskId;
        }
        String translationKey = switch (task.type()) {
            case TERRITORY_CHECK -> "pda.examplemod.task.territory_check.title";
            case SQUAD_HUNT -> "pda.examplemod.task.squad_hunt.title";
            case SUPPLY_DELIVERY -> "pda.examplemod.task.supply_run.title";
            case INFORMANT_EXTRACTION -> "pda.examplemod.task.informant_pda.title";
        };
        return net.minecraft.network.chat.Component.translatable(translationKey).getString();
    }

    private static List<PolygonOverlay> createOverlays(ZoneRegion region, ResourceKey<Level> dimension, int mapY) {
        boolean outlineOnly = region.type().equalsIgnoreCase("raid");
        ShapeProperties shape = new ShapeProperties()
                .setStrokeWidth(outlineOnly ? 2.5f : 2.0f)
                .setStrokeColor(colorFor(region.type()))
                .setStrokeOpacity(0.9f)
                .setFillColor(colorFor(region.type()))
                .setFillOpacity(outlineOnly ? 0.0f : 0.28f);
        TextProperties text = new TextProperties()
                .setColor(colorFor(region.type()))
                .setBackgroundColor(0x101820)
                .setOpacity(1.0f)
                .setBackgroundOpacity(0.78f)
                .setFontShadow(true)
                .setMinZoom(1);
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
            overlay.setTitle("Project Y zone");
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
                .setStrokeWidth(outlineOnly ? 2.5f : 2.0f)
                .setStrokeColor(colorFor(type))
                .setStrokeOpacity(0.9f)
                .setFillColor(colorFor(type))
                .setFillOpacity(outlineOnly ? 0.0f : 0.28f);
        TextProperties text = new TextProperties()
                .setColor(colorFor(type))
                .setBackgroundColor(0x101820)
                .setOpacity(1.0f)
                .setBackgroundOpacity(0.78f)
                .setFontShadow(true)
                .setMinZoom(1);
        List<PolygonOverlay> overlays = new ArrayList<>();
        for (MapPolygonWithHoles polygon : PolygonHelper.createChunksPolygon(chunks, mapY)) {
            PolygonOverlay overlay = new PolygonOverlay(
                    ExampleMod.MODID, dimension, shape, polygon);
            overlay.setOverlayGroupName(OVERLAY_GROUP);
            overlay.setTitle("Project Y zone");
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
