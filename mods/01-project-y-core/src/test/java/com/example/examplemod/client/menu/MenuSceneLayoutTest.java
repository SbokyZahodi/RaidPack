package com.example.examplemod.client.menu;

/** Offline bounds/weather arithmetic only. Does not initialize Minecraft or render/inspect the UI. */
public final class MenuSceneLayoutTest {
    public static void main(String[] args) {
        require(MenuSceneLayout.roofAt(2.3F, 9.8F) == 3.8F, "Camera must be sheltered by the canopy");
        require(MenuSceneLayout.roofAt(0, 2.95F) == 0, "Canopy-edge drips must fall outside the shelter");
        require(MenuSceneLayout.roofAt(0, -10) == 0, "Central yard must be open to rain");
        require(MenuSceneLayout.roofAt(-15, -20) == 5.4F, "Warehouse must intercept rain");
        require(MenuSceneLayout.roofAt(10, -35) == 5.8F, "Workshop must intercept rain");
        require(MenuSceneLayout.roofAt(15, -10) == 2.8F, "Container must intercept rain");
        int samples = 0;
        for (float x = -28; x <= 28; x += .7F) {
            for (float z = -60; z <= 13; z += .9F) {
                for (double seconds : new double[]{0, .001, .3, 25, 3600, 1_000_000}) {
                    float tip = MenuSceneLayout.rainTip(x, z, seconds, .37F, 12);
                    float floor = Math.max(MenuSceneLayout.roofAt(x, z),
                            MenuSceneLayout.roofAt(x + .08F, z + .025F));
                    require(Float.isFinite(tip) && tip >= floor && tip <= MenuSceneLayout.RAIN_TOP,
                            "Rain crosses a roof or leaves its vertical volume");
                    samples++;
                }
            }
        }
        for (int[] resolution : new int[][]{{1920, 1080}, {3840, 2160}, {3440, 1440}, {5120, 1440},
                {1024, 768}, {800, 1200}, {1, 1}, {0, 0}, {Integer.MAX_VALUE, Integer.MAX_VALUE}}) {
            MenuSceneLayout.Size size = MenuSceneLayout.targetSize(resolution[0], resolution[1]);
            require(size.width() > 0 && size.width() <= 1600 && size.height() > 0 && size.height() <= 900,
                    "Unbounded or empty scene framebuffer");
            if (resolution[0] > 1 && resolution[1] > 1) {
                double sourceAspect = resolution[0] / (double) resolution[1];
                require(Math.abs(size.width() - size.height() * sourceAspect) <= sourceAspect + 1,
                        "Scene framebuffer stretches the image");
            }
        }
        double period = (MenuSceneLayout.RAIN_TOP - .025) / 12;
        require(Math.abs(MenuSceneLayout.rainTip(0, 0, .5, .37F, 12)
                - MenuSceneLayout.rainTip(0, 0, .5 + period, .37F, 12)) < .0001,
                "Rain wrap changes its trajectory");
        require(MenuSceneLayout.wrap(-1.25) == .75, "Negative phases must wrap forward");
        System.out.println("Menu scene bounds/weather: " + samples + " samples and framebuffer limits passed");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
