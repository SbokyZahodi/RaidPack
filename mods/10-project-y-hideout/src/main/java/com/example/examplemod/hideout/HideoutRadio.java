package com.example.examplemod.hideout;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.extraction.AgropromRaid;
import com.example.examplemod.hideout.compat.ZcraftHideoutCompat;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ClientboundStopSoundPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;

import java.util.List;

/**
 * The shelter record player. Three tracks loop at the receiver; a right click
 * on the radio skips to the next one and a sneak right click switches it off.
 * The station has no screen: feedback is a single action bar line.
 */
public final class HideoutRadio {
    /** Titles shown on the action bar, in playlist order. */
    public static final List<String> TRACK_TITLES = List.of(
            "Кино — Пачка сигарет",
            "Люмен — Три пути",
            "Моральный кодекс — Первый снег");
    /** Ogg lengths in ticks (269.009 s, 275.513 s, 251.101 s) plus a short tail. */
    private static final long[] TRACK_LENGTHS = {5420L, 5550L, 5060L};
    private static final int TRACK_COUNT = TRACK_LENGTHS.length;
    private static final String PLAYING = "RadioPlaying";
    private static final String TRACK = "RadioTrack";
    private static final String START = "RadioTrackStart";
    private static final String PAUSED = "RadioPaused";
    private static final String NEAR = "RadioNear";
    /** Track restarts when the owner comes back within this radius of the receiver. */
    private static final double HEAR_SQR = 16 * 16;
    private static final double FORGET_SQR = 24 * 24;

    private HideoutRadio() { }

    /** A fresh station starts the playlist from the first track. */
    public static void purchase(ServerPlayer player) {
        var state = HideoutService.state(player);
        state.putBoolean(PLAYING, true);
        state.putBoolean(NEAR, true);
        start(player, 0, false);
    }

    /** Entering the world restarts the current track for its owner. */
    public static void resume(ServerPlayer player) {
        var state = HideoutService.state(player);
        if (!state.getBoolean("radio")) return;
        // Stations bought before the record player existed start their music once.
        if (!state.contains(PLAYING)) state.putBoolean(PLAYING, true);
        if (!state.getBoolean(PLAYING)) return;
        boolean audible = near(player) && HideoutService.applicable(player.serverLevel())
                && !AgropromRaid.isActive(player);
        state.putBoolean(PAUSED, false);
        state.putBoolean(NEAR, audible);
        HideoutData.get(player.serverLevel()).setDirty();
        if (audible) start(player, state.getInt(TRACK), false);
    }

    public static void tick(ServerPlayer player) {
        var state = HideoutService.state(player);
        if (!state.getBoolean("radio") || !state.getBoolean(PLAYING)) return;
        if (AgropromRaid.isActive(player) || !HideoutService.applicable(player.serverLevel())) {
            pause(player, state);
            return;
        }
        if (state.getBoolean(PAUSED)) {
            state.putBoolean(PAUSED, false);
            state.putBoolean(NEAR, false);
            HideoutData.get(player.serverLevel()).setDirty();
        }
        // The base is silent while its owner is away; the track restarts on return.
        if (!near(player)) {
            if (state.getBoolean(NEAR)) {
                state.putBoolean(NEAR, false);
                HideoutData.get(player.serverLevel()).setDirty();
            }
            return;
        }
        if (!state.getBoolean(NEAR)) {
            state.putBoolean(NEAR, true);
            start(player, state.getInt(TRACK), false);
            return;
        }
        int track = Math.floorMod(state.getInt(TRACK), TRACK_COUNT);
        if (player.serverLevel().getGameTime() - state.getLong(START) >= TRACK_LENGTHS[track]) {
            start(player, track + 1, false);
        }
    }

    /**
     * A right click on the receiver skips a track (or switches the radio on),
     * a sneak right click switches it off. {@code pos} may be a ZCraft proxy.
     */
    public static void use(ServerPlayer player, BlockPos pos, boolean shift) {
        if (!HideoutService.access(player, "radio", pos)) return;
        var state = HideoutService.state(player);
        if (!state.getBoolean("radio")) return;
        BlockPos receiver = receiver();
        if (!pos.equals(receiver) && !ZcraftHideoutCompat.proxyOf(player.serverLevel(), pos, receiver)) return;
        if (shift) {
            if (!state.getBoolean(PLAYING)) return;
            stopAll(player);
            state.putBoolean(PLAYING, false);
            state.putBoolean(PAUSED, false);
            HideoutData.get(player.serverLevel()).setDirty();
            player.displayClientMessage(Component.literal("Радио выключено"), true);
            return;
        }
        if (!state.getBoolean(PLAYING) || state.getBoolean(PAUSED)) {
            state.putBoolean(PLAYING, true);
            state.putBoolean(NEAR, true);
            start(player, state.getInt(TRACK), true);
            return;
        }
        start(player, state.getInt(TRACK) + 1, true);
    }

    private static void start(ServerPlayer player, int index, boolean announce) {
        int track = Math.floorMod(index, TRACK_COUNT);
        var state = HideoutService.state(player);
        state.putBoolean(PAUSED, false);
        state.putInt(TRACK, track);
        state.putLong(START, player.serverLevel().getGameTime());
        HideoutData.get(player.serverLevel()).setDirty();
        stopAll(player);
        play(player, track);
        if (announce) player.displayClientMessage(Component.literal("♪ " + TRACK_TITLES.get(track)), true);
    }

    /** Raids silence the base: the current track restarts when the owner is back. */
    private static void pause(ServerPlayer player, CompoundTag state) {
        if (state.getBoolean(PAUSED)) return;
        state.putBoolean(PAUSED, true);
        HideoutData.get(player.serverLevel()).setDirty();
        stopAll(player);
    }

    private static void play(ServerPlayer player, int index) {
        BlockPos pos = receiver();
        player.connection.send(new ClientboundSoundPacket(Holder.direct(track(index)), SoundSource.RECORDS,
                pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5, 0.9F, 1F,
                player.serverLevel().getRandom().nextLong()));
    }

    private static void stopAll(ServerPlayer player) {
        for (int i = 0; i < TRACK_COUNT; i++) {
            player.connection.send(new ClientboundStopSoundPacket(track(i).getLocation(), SoundSource.RECORDS));
        }
    }

    private static SoundEvent track(int index) {
        return ExampleMod.RADIO_MUSIC.get(Math.floorMod(index, TRACK_COUNT)).get();
    }

    private static boolean near(ServerPlayer player) {
        BlockPos pos = receiver();
        double distance = player.distanceToSqr(pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5);
        var state = HideoutService.state(player);
        return distance <= (state.getBoolean(NEAR) ? FORGET_SQR : HEAR_SQR);
    }

    /** The old radio on the station table; ZCraft exposes it through collision proxies. */
    private static BlockPos receiver() {
        return HideoutLayout.equipment("radio").stream()
                .filter(part -> part.block().equals("sfz_laoshishouyinji"))
                .findFirst().orElseThrow().pos();
    }
}
