package com.raidpack.client;

import com.raidpack.ExampleMod;
import com.raidpack.network.SyncPdaRatingPacket;
import com.raidpack.pda.ContractLoot;
import com.raidpack.pda.ContractRules;
import com.raidpack.pda.ProjectYPdaCatalog;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Star marker over stacks that can still be handed in to an accepted item
 * contract. The marker is shared by the backpack, loot cells, the fence and
 * trader stock so a needed find stays recognizable wherever it appears.
 *
 * <p>The needed set is derived from the same {@link ContractRules} hand-in
 * table the server uses; no extra contract state is created on the client.</p>
 */
public final class ContractItemMarker {
    public static final ResourceLocation TEXTURE = new ResourceLocation(
            ExampleMod.MODID, "textures/gui/contract/contract_star.png");
    /** Bookkeeping size of the source PNG; every blit scales from it. */
    public static final int SOURCE_SIZE = 64;
    /** Soft silhouette under the glyph so it reads on bright item icons. */
    private static final int SHADOW = 0x90000000;
    private static final int COLOR = FieldInventoryTheme.ACCENT;

    private static List<SyncPdaRatingPacket.TaskSnapshot> cachedTasks;
    private static Set<String> cachedItemIds = Set.of();
    private static Set<String> cachedSvalkaItemIds = Set.of();

    private ContractItemMarker() {
    }

    /** True when at least one accepted contract still accepts this stack. */
    public static boolean needed(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        ResourceLocation id = ForgeRegistries.ITEMS.getKey(stack.getItem());
        if (id == null) return false;
        updateNeededItemIds();
        String itemId = id.toString();
        return cachedItemIds.contains(itemId) || (cachedSvalkaItemIds.contains(itemId)
                && (ContractLoot.canSubmit(stack, 2)
                    || (RaidHudClient.snapshot().active() && ContractLoot.sourcedOnSvalka(stack))));
    }

    /**
     * Draws the star in the top-right corner of an item rectangle. The badge
     * scales with the cell, so a 30 px quick slot and a 54 px backpack cell
     * both keep the same visual weight.
     */
    public static void drawBadge(GuiGraphics graphics, ItemStack stack,
                                 int left, int top, int right, int bottom) {
        if (graphics == null || !needed(stack)) {
            return;
        }
        int cell = Math.max(1, Math.min(right - left, bottom - top));
        int size = Math.max(9, Math.min(13, cell / 4));
        drawBadge(graphics, right - 4, top + 4, size);
    }

    /** Draws multiple contract star badges with a single GL state setup and flush pair. */
    public static void drawBadges(GuiGraphics graphics, Runnable emitter) {
        if (graphics == null || emitter == null) {
            return;
        }
        graphics.pose().pushPose();
        graphics.pose().translate(0.0F, 0.0F, 200.0F);
        graphics.flush();
        try {
            Minecraft.getInstance().getTextureManager().getTexture(TEXTURE).setFilter(true, false);
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableDepthTest();
            try {
                emitter.run();
                graphics.flush();
            } finally {
                RenderSystem.enableDepthTest();
            }
        } finally {
            RenderSystem.disableBlend();
            graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
            graphics.pose().popPose();
        }
    }

    /** Emits one star badge inside {@link #drawBadges(GuiGraphics, Runnable)} without per-item flushes. */
    public static void emitBadge(GuiGraphics graphics, ItemStack stack,
                                 int left, int top, int right, int bottom) {
        if (graphics == null || !needed(stack)) {
            return;
        }
        int cell = Math.max(1, Math.min(right - left, bottom - top));
        int size = Math.max(9, Math.min(13, cell / 4));
        int shadow = size >= 12 ? 1 : 0;
        int anchorRight = right - 4;
        int anchorTop = top + 4;
        blit(graphics, anchorRight - size + shadow, anchorTop + shadow, size, SHADOW);
        blit(graphics, anchorRight - size, anchorTop, size, COLOR);
    }

    /** Small corner badge; {@code right}/{@code top} are its top-right anchor. */
    public static void drawBadge(GuiGraphics graphics, int right, int top, int size) {
        if (graphics == null || size <= 0) {
            return;
        }
        int shadow = size >= 12 ? 1 : 0;
        // One flush and one blend state cover both the silhouette and the
        // tinted star, so a full backpack does not flush per item twice.
        // The star must stay over the item itself: flat icons are drawn at
        // z=0 and 3D gun models reach z=100+, so lift the badge above both
        // and ignore the item's depth while it is drawn.
        graphics.pose().pushPose();
        graphics.pose().translate(0.0F, 0.0F, 200.0F);
        graphics.flush();
        try {
            Minecraft.getInstance().getTextureManager().getTexture(TEXTURE).setFilter(true, false);
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableDepthTest();
            try {
                blit(graphics, right - size + shadow, top + shadow, size, SHADOW);
                blit(graphics, right - size, top, size, COLOR);
                graphics.flush();
            } finally {
                RenderSystem.enableDepthTest();
            }
        } finally {
            RenderSystem.disableBlend();
            graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
            graphics.pose().popPose();
        }
    }

    /** Item ids accepted by at least one active contract with work left. */
    private static void updateNeededItemIds() {
        List<SyncPdaRatingPacket.TaskSnapshot> tasks = PdaClient.activeTasks();
        if (tasks == cachedTasks) {
            return;
        }
        Set<String> ids = new HashSet<>();
        Set<String> svalkaIds = new HashSet<>();
        for (SyncPdaRatingPacket.TaskSnapshot task : tasks) {
            if (task == null) {
                continue;
            }
            ProjectYPdaCatalog.Type type = ProjectYPdaCatalog.typeOf(task.type());
            if (!ContractRules.isContract(type) || task.progress() >= task.required()) {
                continue;
            }
            Set<String> destination = task.tier() >= 2 ? svalkaIds : ids;
            destination.addAll(ContractRules.handInItemIds(type,
                    new ContractRules.Objective(task.contractTarget(), task.required())));
        }
        cachedTasks = tasks;
        cachedItemIds = Set.copyOf(ids);
        cachedSvalkaItemIds = Set.copyOf(svalkaIds);
    }

    /** Blits the white star tinted by {@code argb}. Caller owns filtering/blend. */
    private static void blit(GuiGraphics graphics, int x, int y, int size, int argb) {
        float alpha = ((argb >>> 24) & 0xFF) / 255.0F;
        float red = ((argb >>> 16) & 0xFF) / 255.0F;
        float green = ((argb >>> 8) & 0xFF) / 255.0F;
        float blue = (argb & 0xFF) / 255.0F;
        graphics.setColor(red, green, blue, alpha);
        graphics.blit(TEXTURE, x, y, size, size,
                0.0F, 0.0F, SOURCE_SIZE, SOURCE_SIZE, SOURCE_SIZE, SOURCE_SIZE);
    }
}
