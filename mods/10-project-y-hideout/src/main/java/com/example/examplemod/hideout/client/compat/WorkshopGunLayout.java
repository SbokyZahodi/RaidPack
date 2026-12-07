package com.example.examplemod.hideout.client.compat;

import com.example.examplemod.hideout.client.WorkshopLayout.Rect;

/** The attachment tray, controls and camera share the workshop design space. */
final class WorkshopGunLayout {
    static final int PARTS_PER_PAGE = 8;
    static final int WEAPONS_PER_PAGE = 4;
    static final Rect SELECTOR = new Rect(29, 98, 328, 48);
    static final Rect WEAPONS = new Rect(29, 152, 328, 278);
    static final Rect STATS_TOGGLE = new Rect(29, 157, 328, 37);
    static final Rect STATS = new Rect(29, 204, 328, 313);
    static final Rect TRAY = new Rect(29, 532, 1222, 84);
    private static final int SLOT_PITCH = 62;
    private static final int RAIL_RIGHT = 1251;

    private WorkshopGunLayout() { }

    static Rect viewport(boolean stats, boolean tray) {
        int left = stats ? STATS.x() + STATS.width() + 12 : 29;
        int top = tray ? 166 : 156;
        int bottom = tray ? TRAY.y() - 8 : 623;
        return new Rect(left, top, RAIL_RIGHT - left, bottom - top);
    }

    static Rect rail(int count) {
        int width = count * SLOT_PITCH + 6;
        return new Rect(RAIL_RIGHT - width, 98, width, 64);
    }

    static Rect slot(int index, int count) {
        Rect rail = rail(count);
        return new Rect(rail.x() + 6 + index * SLOT_PITCH, rail.y() + 6, SLOT_PITCH - 6, 52);
    }

    static Rect part(int index) {
        return new Rect(224 + index * 117, 540, 109, 68);
    }

    static Rect weapon(int index) {
        return new Rect(37, 160 + index * 55, 312, 50);
    }
}
