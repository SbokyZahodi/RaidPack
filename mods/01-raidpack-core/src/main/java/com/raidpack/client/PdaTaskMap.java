package com.raidpack.client;

import com.raidpack.network.SyncPdaRatingPacket.TaskSnapshot;
import com.raidpack.network.SyncPdaRatingPacket.PointView;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import icyllis.modernui.mc.ExtendedGuiGraphics;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

import java.util.List;
import java.util.function.Consumer;

/** Screen-owned map image; optional map implementations never leak into the core UI. */
public final class PdaTaskMap implements AutoCloseable {
    public interface Provider {
        void request(ResourceKey<Level> dimension, Bounds bounds, Consumer<NativeImage> callback);
        boolean open(ResourceKey<Level> dimension, PointView point);
        default Terrain createTerrain() { return null; }
    }

    /** Native map rendering stays behind the optional integration boundary. */
    public interface Terrain extends AutoCloseable {
        View render(GuiGraphics graphics, ResourceKey<Level> dimension, View view, int left, int top);
        @Override void close();
    }

    /** Actual projection returned by the map renderer, including its zoom and pixel snapping. */
    public record View(double centerX, double centerZ, double scale, int width, int height) { }

    /** Inclusive chunk bounds match JourneyMap's exported image exactly, including negative coordinates. */
    public record Bounds(int minChunkX, int minChunkZ, int maxChunkX, int maxChunkZ) {
        public int minX() { return minChunkX * 16; }
        public int minZ() { return minChunkZ * 16; }
        public int width() { return (maxChunkX - minChunkX + 1) * 16; }
        public int height() { return (maxChunkZ - minChunkZ + 1) * 16; }
    }

    private record Selection(String id, List<PointView> points, int radius, ResourceKey<Level> dimension,
                             QuestMapStyle style) { }

    private static Provider provider;
    private Selection selection;
    private Bounds bounds;
    private ResourceLocation imageLocation;
    private int imageWidth;
    private int imageHeight;
    private int requestRevision;
    private boolean loading;

    public static void install(Provider value) { provider = value; }
    public static boolean available() { return PdaMapAtlas.hasSectors() || provider != null; }

    static Terrain createTerrain() {
        Terrain fallback = provider == null ? null : provider.createTerrain();
        return new PdaAtlasTerrain(fallback);
    }

    public void select(TaskSnapshot task) {
        Minecraft mc = Minecraft.getInstance();
        if (task == null || task.points().isEmpty() || mc.level == null) {
            if (selection != null) clear();
            return;
        }
        Selection next = new Selection(task.taskId(), List.copyOf(task.points()),
                task.targetRadius(), mc.level.dimension(), QuestMapStyle.of(task));
        if (next.equals(selection)) return;
        clear();
        selection = next;
        bounds = bounds(next.points(), next.radius());
        if (provider == null) return;
        loading = true;
        int revision = requestRevision;
        try {
            provider.request(next.dimension(), bounds, image -> mc.execute(() -> acceptImage(revision, image)));
        } catch (RuntimeException | LinkageError failure) {
            loading = false;
            LogUtils.getLogger().warn("Could not request PDA map preview", failure);
        }
    }

    private void acceptImage(int revision, NativeImage image) {
        if (revision != requestRevision || selection == null) {
            if (image != null) image.close();
            return;
        }
        loading = false;
        if (image == null) return;
        DynamicTexture texture = null;
        try {
            imageWidth = image.getWidth();
            imageHeight = image.getHeight();
            texture = new DynamicTexture(image);
            texture.setFilter(true, false);
            imageLocation = Minecraft.getInstance().getTextureManager().register("project_y_pda_map", texture);
        } catch (RuntimeException | LinkageError failure) {
            if (texture != null) texture.close();
            else image.close();
            LogUtils.getLogger().warn("Could not upload PDA map preview", failure);
        }
    }

    private static Bounds bounds(List<PointView> points, int radius) {
        int minX = points.stream().mapToInt(PointView::x).min().orElseThrow();
        int maxX = points.stream().mapToInt(PointView::x).max().orElseThrow();
        int minZ = points.stream().mapToInt(PointView::z).min().orElseThrow();
        int maxZ = points.stream().mapToInt(PointView::z).max().orElseThrow();
        int padding = Math.max(0, radius) * 2 + 96;
        int worldWidth = Math.min(1536, Math.max(384, Math.max(maxX - minX + padding, (maxZ - minZ + padding) * 3)));
        int columns = (worldWidth + 15) / 16;
        int rows = Math.max(8, (columns + 2) / 3);
        int firstX = Math.floorDiv(minX + (maxX - minX) / 2 - columns * 8, 16);
        int firstZ = Math.floorDiv(minZ + (maxZ - minZ) / 2 - rows * 8, 16);
        return new Bounds(firstX, firstZ, firstX + columns - 1, firstZ + rows - 1);
    }

    /** Caller clips to this rectangle and the enclosing scrolling detail viewport. */
    public void draw(GuiGraphics graphics, ExtendedGuiGraphics ui, int left, int top, int right, int bottom) {
        ui.setColor(0xF0141B1E);
        ui.fillRoundRect(left, top, right, bottom, 4);
        if (imageLocation != null) {
            graphics.blit(imageLocation, left, top, right - left, bottom - top,
                    0, 0, imageWidth, imageHeight, imageWidth, imageHeight);
            graphics.fill(left, top, right, bottom, 0x50101518);
        } else {
            Component label = Component.translatable(loading ? "pda.raidpack.journal.map_loading"
                    : available() ? "pda.raidpack.journal.map_unexplored" : "pda.raidpack.journal.map_unavailable");
            graphics.pose().pushPose();
            graphics.pose().scale(7f / 9f, 7f / 9f, 1);
            graphics.drawString(Minecraft.getInstance().font, label.getString(),
                    (left + 10) * 9f / 7f, (top + 10) * 9f / 7f, GlassTheme.MUTED, false);
            graphics.pose().popPose();
        }
        if (selection != null && bounds != null) {
            for (PointView point : selection.points()) {
                float x = left + (point.x() - bounds.minX()) * (right - left) / (float) bounds.width();
                float y = top + (point.z() - bounds.minZ()) * (bottom - top) / (float) bounds.height();
                if (selection.radius() > 0) {
                    float r = selection.radius() * Math.min((right - left) / (float) bounds.width(),
                            (bottom - top) / (float) bounds.height());
                    ui.setColor(0x30FFAF32);
                    ui.fillCircle(x, y, r);
                    ui.setColor(GlassTheme.ACCENT_SOFT);
                    ui.strokeCircle(x, y, r);
                }
                selection.style().drawIcon(graphics, x, y);
            }
        }
        ui.setColor(0x99626A6C);
        ui.strokeRoundRect(left, top, right, bottom, 4);
    }

    public boolean open(TaskSnapshot task) {
        Minecraft mc = Minecraft.getInstance();
        if (!available() || task == null || task.points().isEmpty() || mc.level == null) return false;
        try {
            return provider.open(mc.level.dimension(), task.points().get(0));
        } catch (RuntimeException | LinkageError failure) {
            LogUtils.getLogger().warn("Could not open the PDA task map", failure);
            return false;
        }
    }

    public void clear() {
        requestRevision++;
        selection = null;
        bounds = null;
        loading = false;
        if (imageLocation != null) {
            Minecraft.getInstance().getTextureManager().release(imageLocation);
            imageLocation = null;
        }
    }

    @Override
    public void close() { clear(); }
}

