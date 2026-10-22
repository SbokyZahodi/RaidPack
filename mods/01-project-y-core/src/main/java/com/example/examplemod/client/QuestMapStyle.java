package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.network.SyncPdaRatingPacket;
import com.example.examplemod.pda.ProjectYPdaCatalog;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * Shared quest identity and badges for the PDA and optional JourneyMap maps.
 * This class has no JourneyMap dependency; both maps use the same approved assets.
 */
public record QuestMapStyle(String id, int color, String title) {
    public static final int TEXTURE_SIZE = 128;
    public static final int DISPLAY_SIZE = 36;

    public ResourceLocation icon() {
        return new ResourceLocation(ExampleMod.MODID, "textures/gui/quest_map/" + id + ".png");
    }

    public static QuestMapStyle of(SyncPdaRatingPacket.TaskSnapshot task) {
        var legacy = ProjectYPdaCatalog.task(task.taskId());
        String type = legacy == null ? task.type() : legacy.type().name();
        String id = switch (type) {
            case "TERRITORY_CHECK" -> "territory_check";
            case "SQUAD_HUNT" -> "squad_hunt";
            case "STASH_RAID" -> "stash_raid";
            case "INFORMANT_EXTRACTION" -> "informant_extraction";
            case "POTERYASHKA" -> "poteryashka";
            case "ARTIFACT_DELIVERY" -> "artifact_delivery";
            case "MUTANT_HUNT" -> "mutant_hunt";
            case "HUNTER_HUNT" -> "hunter_hunt";
            default -> "territory_check";
        };
        int color = switch (id) {
            case "squad_hunt", "hunter_hunt" -> 0xF07868;
            case "poteryashka", "stash_raid" -> 0xFFB347;
            case "artifact_delivery" -> 0x45DCD4;
            case "mutant_hunt" -> 0xD99A64;
            case "informant_extraction" -> 0xA9B8E8;
            default -> 0xB5CBA6;
        };
        return new QuestMapStyle(id, color,
                Component.translatable("map.examplemod.quest." + id).getString());
    }

    public String label(SyncPdaRatingPacket.TaskSnapshot task, int pointIndex) {
        return title + (task.points().size() > 1
                ? " · " + (pointIndex + 1) + "/" + task.points().size() : "");
    }

    /** Color and the charcoal medallion are baked into the badge: never tint it. */
    public void drawIcon(GuiGraphics graphics, float x, float y) {
        graphics.flush();
        RenderSystem.setShaderColor(1, 1, 1, 1);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        graphics.blit(icon(), Math.round(x - DISPLAY_SIZE / 2f), Math.round(y - DISPLAY_SIZE / 2f),
                DISPLAY_SIZE, DISPLAY_SIZE, 0, 0, TEXTURE_SIZE, TEXTURE_SIZE, TEXTURE_SIZE, TEXTURE_SIZE);
    }
}
