package com.example.examplemod.compat.journeymap;

import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.List;

/** Non-game checks for crowded labels, edge placement and exhausted space. */
public final class QuestLabelLayoutTest {
    public static void main(String[] args) {
        List<Rectangle2D.Float> occupied = new ArrayList<>();
        occupied.add(new Rectangle2D.Float(388, 258, 24, 24));
        for (int i = 0; i < 6; i++) {
            var box = QuestLabelLayout.place(400, 270, 120, 28, 960, 540, occupied);
            require(box != null, "cluster retains six labels");
            require(occupied.stream().noneMatch(box::intersects), "labels avoid icons and other cards");
            occupied.add(box);
        }
        var edge = QuestLabelLayout.place(940, 270, 120, 28, 960, 540, List.of());
        require(edge != null && edge.x < 940, "right edge flips card to left");
        require(QuestLabelLayout.place(100, 100, 120, 28, 200, 200,
                List.of(new Rectangle2D.Float(0, 0, 200, 200))) == null,
                "full viewport omits a label instead of covering another");
        require(QuestLabelLayout.place(100, 100, 300, 28, 200, 200, List.of()) == null,
                "oversized label stays outside viewport");
        System.out.println("Quest label layout: cluster, edge and crowded viewport passed.");
    }

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
