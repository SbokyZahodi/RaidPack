package com.example.examplemod.compat.journeymap;

import java.awt.geom.Rectangle2D;
import java.util.List;

/** Screen-space placement independent of Minecraft and the map projection. */
final class QuestLabelLayout {
    static Rectangle2D.Float place(float x, float y, float w, float h, float width, float height,
                                   List<Rectangle2D.Float> occupied) {
        for (int row = 0; row < 7; row++) {
            float dy = row == 0 ? -h / 2 : ((row + 1) / 2) * (h + 5) * (row % 2 == 1 ? -1 : 1);
            for (boolean right : new boolean[]{true, false}) {
                float left = right ? x + 24 : x - 24 - w;
                var box = new Rectangle2D.Float(left, y + dy, w, h);
                if (left < 8 || left + w > width - 8 || box.y < 8 || box.y + h > height - 8) continue;
                var padded = new Rectangle2D.Float(left - 3, box.y - 3, w + 6, h + 6);
                if (occupied.stream().noneMatch(padded::intersects)) return box;
            }
        }
        return null;
    }

}
