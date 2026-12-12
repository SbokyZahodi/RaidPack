package com.raidpack.client;

import com.raidpack.ExampleMod;
import com.raidpack.combat.CombatImpact;
import com.raidpack.combat.PlayerHitZone;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.sound.PlaySoundEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Applies a server combat hit on the local client: impact audio, camera punch,
 * vignette and replacement of the local player's vanilla hurt audio.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class CombatImpactClient {
    private static final int SUPPRESS_TICKS = 3;
    private static int suppressHurtSound;
    private static long pendingHurtTick = -1L;
    private static CombatImpact.Kind lastKind;
    private static float lastRelativeYaw;
    private static boolean lastArmored;

    private CombatImpactClient() {
    }

    public static void onHit(int kindOrdinal, float amount, float dirX, float dirZ, boolean armored, int zoneOrdinal) {
        onHit(kindOrdinal, amount, dirX, dirZ, armored, zoneOrdinal, 1.0F);
    }

    public static void onHit(int kindOrdinal, float amount, float dirX, float dirZ,
                             boolean armored, int zoneOrdinal, float punchScale) {
        CombatImpact.Kind kind = kindOf(kindOrdinal);
        if (kind == null) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            return;
        }
        float trauma = CombatImpact.trauma(amount, kind);
        if (trauma <= 0.0F) {
            return;
        }
        float lookYaw = mc.player.getYRot();
        float clampedPunch = Float.isFinite(punchScale) ? Math.max(0.10F, Math.min(1.50F, punchScale)) : 1.0F;
        CombatImpact.Punch punch = CombatImpact.punch(dirX, dirZ, lookYaw, trauma * clampedPunch);
        lastKind = kind;
        lastRelativeYaw = CombatImpact.relativeYaw(dirX, dirZ, lookYaw);
        lastArmored = armored;
        CombatShakeClient.addPunch(punch);
        if (PlayerHitZone.fromOrdinal(zoneOrdinal) == PlayerHitZone.HEAD) {
            HeadImpactClient.addHit(trauma);
        }
        CombatOverlay.addHit(trauma, kind, armored, dirX, dirZ);
        pendingHurtTick = -1L;
        suppressHurtSound = SUPPRESS_TICKS;
        AmbientMusicClient.pulseDanger(0.75F);
        playImpactSounds(mc, kind, trauma, armored);
    }

    public static CombatImpact.Kind lastKind() {
        return lastKind;
    }

    public static float lastRelativeYaw() {
        return lastRelativeYaw;
    }

    public static boolean lastArmored() {
        return lastArmored;
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        if (Minecraft.getInstance().isPaused()) return;
        if (suppressHurtSound > 0) {
            suppressHurtSound--;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            pendingHurtTick = -1L;
            return;
        }
        if (pendingHurtTick >= 0L && mc.level.getGameTime() >= pendingHurtTick) {
            pendingHurtTick = -1L;
            playLocal(mc, ExampleMod.COMBAT_FLESH_HIT.get(), CombatHurtSound.FALLBACK_VOLUME, nextPitch(mc));
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        suppressHurtSound = 0;
        pendingHurtTick = -1L;
        lastKind = null;
        lastRelativeYaw = 0.0F;
        lastArmored = false;
        CombatShakeClient.reset();
        CombatOverlay.reset();
        HeadImpactClient.reset();
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onPlaySound(PlaySoundEvent event) {
        SoundInstance sound = event.getSound();
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null
                || !CombatHurtSound.isLocalPlayerHurt(sound, mc.player.getX(), mc.player.getY(), mc.player.getZ())) {
            return;
        }
        event.setSound(null);
        if (suppressHurtSound <= 0) {
            // Give the server impact packet one tick to replace this fallback;
            // packet and vanilla entity events can arrive in either order.
            if (pendingHurtTick < 0L) {
                pendingHurtTick = mc.level.getGameTime() + 1L;
            }
        }
    }

    private static void playImpactSounds(Minecraft mc, CombatImpact.Kind kind, float trauma, boolean armored) {
        if (armored && kind == CombatImpact.Kind.BULLET) {
            playLocal(mc, ExampleMod.COMBAT_ARMOR_HIT.get(), 0.48F + 0.32F * trauma, nextPitch(mc));
            return;
        }
        SoundEvent impact = kind == CombatImpact.Kind.MUTANT
                ? ExampleMod.COMBAT_MUTANT_HIT.get() : ExampleMod.COMBAT_FLESH_HIT.get();
        playLocal(mc, impact, (armored ? 0.38F : 0.48F) + 0.32F * trauma, nextPitch(mc));
        if (armored) {
            playLocal(mc, ExampleMod.COMBAT_ARMOR_HIT.get(), 0.14F + 0.1F * trauma, nextPitch(mc));
        }
    }

    private static float nextPitch(Minecraft mc) {
        return 0.97F + mc.level.random.nextFloat() * 0.06F;
    }

    private static void playLocal(Minecraft mc, SoundEvent sound, float volume, float pitch) {
        if (mc.player == null || sound == null || volume <= 0.0F) {
            return;
        }
        // Incoming hits belong to the listener, including in third-person view.
        mc.getSoundManager().play(new SimpleSoundInstance(sound.getLocation(), SoundSource.PLAYERS,
                volume, pitch, SoundInstance.createUnseededRandom(), false, 0,
                SoundInstance.Attenuation.NONE, 0.0D, 0.0D, 0.0D, true));
    }

    private static CombatImpact.Kind kindOf(int ordinal) {
        CombatImpact.Kind[] values = CombatImpact.Kind.values();
        if (ordinal < 0 || ordinal >= values.length) {
            return null;
        }
        return values[ordinal];
    }
}
