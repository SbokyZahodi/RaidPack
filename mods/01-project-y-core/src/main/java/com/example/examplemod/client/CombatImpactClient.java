package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.combat.CombatImpact;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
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
 * vignette and a few ticks of vanilla-oof suppression.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class CombatImpactClient {
    private static final int SUPPRESS_TICKS = 12;
    private static int suppressHurtSound;
    private static CombatImpact.Kind lastKind;
    private static float lastRelativeYaw;
    private static boolean lastArmored;

    private CombatImpactClient() {
    }

    public static void onHit(int kindOrdinal, float amount, float dirX, float dirZ, boolean armored) {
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
        CombatImpact.Punch punch = CombatImpact.punch(dirX, dirZ, lookYaw, trauma);
        lastKind = kind;
        lastRelativeYaw = CombatImpact.relativeYaw(dirX, dirZ, lookYaw);
        lastArmored = armored;
        CombatShakeClient.addPunch(punch);
        suppressHurtSound = SUPPRESS_TICKS;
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
        if (suppressHurtSound > 0) {
            suppressHurtSound--;
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        suppressHurtSound = 0;
        lastKind = null;
        lastRelativeYaw = 0.0F;
        lastArmored = false;
        CombatShakeClient.reset();
        CombatOverlay.reset();
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onPlaySound(PlaySoundEvent event) {
        if (event.getSound() == null) {
            return;
        }
        if (suppressHurtSound <= 0 && !CombatOverlay.active()) {
            return;
        }
        String path = event.getSound().getLocation().getPath();
        if ("entity.player.hurt".equals(path) || "entity.generic.hurt".equals(path)) {
            event.setSound(null);
        }
    }

    private static void playImpactSounds(Minecraft mc, CombatImpact.Kind kind, float trauma, boolean armored) {
        if (armored) {
            playLocal(mc, ExampleMod.COMBAT_ARMOR_HIT.get(), 0.95F + 0.05F * trauma,
                    0.94F + mc.level.random.nextFloat() * 0.12F);
            if (trauma >= 0.75F) {
                playLocal(mc, ExampleMod.COMBAT_ARMOR_HIT.get(), 0.55F, 0.78F);
            }
            return;
        }
        float pitch = 0.92F + mc.level.random.nextFloat() * 0.12F;
        SoundEvent impact = kind == CombatImpact.Kind.MUTANT
                ? ExampleMod.COMBAT_MUTANT_HIT.get() : ExampleMod.COMBAT_FLESH_HIT.get();
        playLocal(mc, impact, 0.7F + 0.3F * trauma,
                pitch * (kind == CombatImpact.Kind.MUTANT ? 0.82F : 1.0F));
        if (kind == CombatImpact.Kind.MUTANT) {
            playLocal(mc, SoundEvents.RAVAGER_ATTACK, 0.22F + 0.2F * trauma, 0.55F);
        }
        if (trauma >= 0.75F) {
            playLocal(mc, SoundEvents.PLAYER_ATTACK_STRONG, 0.5F, 0.55F);
        }
    }

    private static void playLocal(Minecraft mc, SoundEvent sound, float volume, float pitch) {
        if (mc.player == null || sound == null || volume <= 0.0F) {
            return;
        }
        mc.player.playNotifySound(sound, SoundSource.PLAYERS, volume, pitch);
    }

    private static CombatImpact.Kind kindOf(int ordinal) {
        CombatImpact.Kind[] values = CombatImpact.Kind.values();
        if (ordinal < 0 || ordinal >= values.length) {
            return null;
        }
        return values[ordinal];
    }
}
