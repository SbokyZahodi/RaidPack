package com.example.examplemod.compat.tacz;

import com.example.examplemod.client.GlassHoverCard;
import com.google.gson.Gson;
import com.tacz.guns.resource.pojo.data.attachment.Modifier;

/** Pure data checks; no Minecraft client or server is started. */
public final class AttachmentHoverStatsTest {
    public static void main(String[] args) {
        check("{\"multiplier\":0.85}", "−15%"); // RK-6 ADS time
        check("{\"multiplier\":0.88}", "−12%"); // RK-6 hip-fire spread
        check("{\"percent\":0.2}", "+20%");
        check("{\"percent\":0.2,\"multiplier\":0.5}", "−40%");
        check("{\"multiplier\":1.1234}", "+12.34%");
        check("{\"multiplier\":-2}", "−100%");
        check("{\"percent\":-2}", "−100%");
        check("{}", "");
        check("{\"addend\":0.06}", ""); // Depends on the gun's base ADS time
        check("{\"addend\":0.06,\"multiplier\":0.85}", "");
        check("{\"function\":\"x + 1\"}", "");
        if (!AttachmentHoverStats.relativeChange(null).isEmpty()) {
            throw new AssertionError("Missing modifier must not produce a stat");
        }
        checkTone("tooltip.tacz.attachment.ads.increase", "+ ADS Time", "↑", GlassHoverCard.Tone.NEGATIVE);
        checkTone("tooltip.tacz.attachment.ads.decrease", "- ADS Time", "−15%", GlassHoverCard.Tone.POSITIVE);
        checkTone("tooltip.tacz.attachment.inaccuracy.increase", "+ Hipfire", "+25%", GlassHoverCard.Tone.NEGATIVE);
        checkTone("tooltip.tacz.attachment.aim_inaccuracy.decrease", "- Hipfire", "+10%", GlassHoverCard.Tone.NEGATIVE);
        checkTone("tooltip.tacz.attachment.pitch.decrease", "- Vertical Recoil", "−35%", GlassHoverCard.Tone.POSITIVE);
        checkTone("tooltip.tacz.attachment.yaw.decrease", "- Horizontal Recoil", "−30%", GlassHoverCard.Tone.POSITIVE);
        System.out.println("Attachment hover stats: 18 checks passed (no Minecraft started).");
    }

    private static void checkTone(String key, String rawText, String value, GlassHoverCard.Tone expected) {
        GlassHoverCard.Tone actual = AttachmentHoverStats.modifierTone(key, rawText, value);
        if (actual != expected) {
            throw new AssertionError(key + " (" + value + "): expected " + expected + ", got " + actual);
        }
    }

    private static void check(String json, String expected) {
        Modifier modifier = new Gson().fromJson(json, Modifier.class);
        String actual = AttachmentHoverStats.relativeChange(modifier);
        if (!expected.equals(actual)) {
            throw new AssertionError(json + ": expected " + expected + ", got " + actual);
        }
    }
}
