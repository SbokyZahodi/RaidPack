package com.raidpack.compat.tacz;

import com.raidpack.client.GlassHoverCard;
import com.google.gson.Gson;
import com.tacz.guns.resource.pojo.data.attachment.Modifier;

/** Pure data checks; no Minecraft client or server is started. */
public final class AttachmentHoverStatsTest {
    private static int checks;

    public static void main(String[] args) {
        check("{\"multiplier\":0.85}", ".ads.", "−15%"); // RK-6 ADS time
        check("{\"multiplier\":0.88}", ".inaccuracy.", "−12%"); // RK-6 hip-fire spread
        check("{\"percent\":0.2}", ".damage.", "+20%");
        check("{\"percent\":0.2,\"multiplier\":0.5}", ".damage.", "−40%");
        check("{\"multiplier\":1.1234}", ".damage.", "+12.34%");
        check("{\"multiplier\":-2}", ".damage.", "−100%");
        check("{\"percent\":-2}", ".damage.", "−100%");
        check("{}", ".damage.", "");
        check("{\"addend\":0.06}", ".ads.", "+30%"); // silencer aim time: +0.06 over the 0.2 reference
        check("{\"addend\":0.06,\"multiplier\":0.85}", ".ads.", "+10.5%");
        check("{\"addend\":5}", "effective_range", "+20%"); // golden barrel: +5 m over the 25 reference
        check("{\"addend\":0.25}", "head_shot", "+12.5%"); // +0.25 over the 2.0 reference
        check("{\"addend\":-24}", "sound_distance", "−37.5%"); // silencer: -24 blocks over 64
        check("{\"function\":\"if (x > 0.5) then y = x*1.5 else y = x*1.75 end\"}", "armor_ignore", "+75%");
        check("{\"function\":\"if (x > 2) then y = x + 2 else y = x end\"}", "pierce", "+40%");
        check("{\"function\":\"y = x * 1.1\"}", ".damage.", "+10%");
        check("{\"function\":\"y = 1\"}", "head_shot", "−50%");
        if (!AttachmentHoverStats.relativeChange(null, "").isEmpty()) {
            throw new AssertionError("Missing modifier must not produce a stat");
        }
        checks++;
        checkTone("tooltip.tacz.attachment.ads.increase", "+ ADS Time", "+30%", GlassHoverCard.Tone.NEGATIVE);
        checkTone("tooltip.tacz.attachment.ads.decrease", "- ADS Time", "−15%", GlassHoverCard.Tone.POSITIVE);
        checkTone("tooltip.tacz.attachment.inaccuracy.increase", "+ Hipfire", "+25%", GlassHoverCard.Tone.NEGATIVE);
        checkTone("tooltip.tacz.attachment.aim_inaccuracy.decrease", "- Hipfire", "+10%", GlassHoverCard.Tone.NEGATIVE);
        checkTone("tooltip.tacz.attachment.pitch.decrease", "- Vertical Recoil", "−35%", GlassHoverCard.Tone.POSITIVE);
        checkTone("tooltip.tacz.attachment.yaw.decrease", "- Horizontal Recoil", "−30%", GlassHoverCard.Tone.POSITIVE);
        // TaCZ emits the .increase key for both sound-distance directions; the number decides.
        checkTone("tooltip.tacz.attachment.sound_distance.increase", "- Sound Distance", "−37.5%", GlassHoverCard.Tone.POSITIVE);
        checkTone("tooltip.tacz.attachment.silence", "+ Silenced Shot", "+", GlassHoverCard.Tone.POSITIVE);
        System.out.println("Attachment hover stats: " + checks + " checks passed (no Minecraft started).");
    }

    private static void checkTone(String key, String rawText, String value, GlassHoverCard.Tone expected) {
        checks++;
        GlassHoverCard.Tone actual = AttachmentHoverStats.modifierTone(key, rawText, value);
        if (actual != expected) {
            throw new AssertionError(key + " (" + value + "): expected " + expected + ", got " + actual);
        }
    }

    private static void check(String json, String key, String expected) {
        checks++;
        Modifier modifier = new Gson().fromJson(json, Modifier.class);
        String actual = AttachmentHoverStats.relativeChange(modifier, key);
        if (!expected.equals(actual)) {
            throw new AssertionError(json + " (" + key + "): expected " + expected + ", got " + actual);
        }
    }
}
