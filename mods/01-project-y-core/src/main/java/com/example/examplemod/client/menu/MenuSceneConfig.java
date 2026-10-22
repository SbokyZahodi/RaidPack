package com.example.examplemod.client.menu;

import net.minecraftforge.common.ForgeConfigSpec;

/** Local presentation settings; independent of character saves and server configuration. */
public final class MenuSceneConfig {
    private static final ForgeConfigSpec.Builder BUILDER = new ForgeConfigSpec.Builder();
    public static final ForgeConfigSpec.BooleanValue ENABLED = BUILDER
            .comment("Play the looping courtyard video in the main menu and character selection. False restores image backgrounds.")
            .define("enabled", true);
    public static final ForgeConfigSpec.IntValue MAX_FPS = BUILDER
            .comment("Legacy 3D scene update limit. MP4 playback always uses the source presentation timestamps.")
            .defineInRange("maxFps", 60, 10, 60);
    public static final ForgeConfigSpec.BooleanValue RAIN_SOUND = BUILDER
            .comment("Play the video's rain soundtrack in the main menu and character selection. Uses the Weather volume slider.")
            .define("rainSound", true);
    public static final ForgeConfigSpec SPEC = BUILDER.build();

    private MenuSceneConfig() { }
}
