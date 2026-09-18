package com.example.examplemod.builder;

import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.List;

public final class BuilderDecorationQualityTest {
    public static void main(String[] args) {
        List<String> goodIds = new ArrayList<>();
        List<BlockPos> goodPositions = new ArrayList<>();
        for (int i = 0; i < 18; i++) {
            goodIds.add("zcraft_decorations:" + (i < 9 ? "paper_" + i : i < 11 ? "broken_chair_" + i : "old_monitor_" + i));
            goodPositions.add(new BlockPos((i % 3) * 4, 1, ((i / 3) % 3) * 4));
        }
        assert BuilderService.decorationQualityErrors("Обустрой комнату", 10, 10, goodIds, goodPositions).isEmpty();

        List<String> pileIds = new ArrayList<>();
        List<BlockPos> pilePositions = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            pileIds.add("zcraft_decorations:" + (i % 2 == 0 ? "broken_table_1" : "broken_chair_1"));
            pilePositions.add(new BlockPos(i / 2, 1 + i % 2, 1));
        }
        String errors = String.join(" | ", BuilderService.decorationQualityErrors(
                "Обустрой комнату", 10, 10, pileIds, pilePositions));
        assert errors.contains("мало осмысленного беспорядка");
        assert errors.contains("мебель не должна");
        assert errors.contains("запрещены штабели мебели");
        assert BuilderService.decorationQualityErrors("Пустая минималистичная комната", 10, 10,
                List.of(), List.of()).isEmpty();
        System.out.println("Builder decoration quality: passed");
    }
}
