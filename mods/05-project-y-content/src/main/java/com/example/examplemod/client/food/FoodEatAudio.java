package com.example.examplemod.client.food;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.content.food.FoodPresentation;
import com.example.examplemod.content.food.FoodSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.EntityBoundSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class FoodEatAudio {
    private static final Map<Integer, Active> PLAYING = new HashMap<>();

    private FoodEatAudio() { }

    private static final class Active {
        final SoundInstance sound;
        int remaining;

        Active(SoundInstance sound, int remaining) {
            this.sound = sound;
            this.remaining = remaining;
        }
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            stopAll(mc);
            return;
        }
        if (mc.isPaused()) return;
        Set<Integer> seen = new HashSet<>();
        for (Player player : mc.level.players()) {
            int id = player.getId();
            seen.add(id);
            FoodPresentation food = player.isUsingItem() ? FoodPresentation.of(player.getUseItem()) : null;
            Active active = PLAYING.get(id);
            if (food == null) {
                if (active != null) {
                    PLAYING.remove(id);
                    if (active.remaining > 4) mc.getSoundManager().stop(active.sound);
                }
                continue;
            }
            if (active == null) {
                SoundInstance sound = new EntityBoundSoundInstance(FoodSounds.of(food), SoundSource.PLAYERS,
                        1.0F, 1.0F, player, player.getRandom().nextLong());
                PLAYING.put(id, new Active(sound, player.getUseItemRemainingTicks()));
                mc.getSoundManager().play(sound);
            } else {
                active.remaining = player.getUseItemRemainingTicks();
            }
        }
        Iterator<Map.Entry<Integer, Active>> iterator = PLAYING.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<Integer, Active> entry = iterator.next();
            if (seen.contains(entry.getKey())) continue;
            mc.getSoundManager().stop(entry.getValue().sound);
            iterator.remove();
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        stopAll(Minecraft.getInstance());
    }

    private static void stopAll(Minecraft mc) {
        if (mc.getSoundManager() != null) {
            for (Active active : PLAYING.values()) mc.getSoundManager().stop(active.sound);
        }
        PLAYING.clear();
    }
}
