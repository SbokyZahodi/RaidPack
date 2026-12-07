package com.example.examplemod.movement;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.ai.corpse.client.SkinningClient;
import com.example.examplemod.client.PdaDeviceScene;
import com.tacz.guns.api.client.other.KeepingItemRenderer;
import com.tacz.guns.api.item.IGun;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ShieldItem;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.TridentItem;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * Shared client-side sprint timeline per player, driving both third-person
 * body poses and first-person arm/item carry motion on one clock.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class SprintClientMotion {
    private static final Map<AbstractClientPlayer, SprintMotion.State> STATES = new WeakHashMap<>();
    private static final SprintMotion.Frame IDLE_FRAME = new SprintMotion.Frame(0, 0, 1, 0, 0, 0, 0);
    private static ClientLevel world;

    private SprintClientMotion() {
    }

    /** Reads the main-hand stack from inventory directly to bypass FPM's equipment hooks. */
    public static ItemStack mainHand(Player player) {
        return player == null ? ItemStack.EMPTY : player.getInventory().getSelected();
    }

    /** Reads the off-hand stack from inventory directly to bypass FPM's equipment hooks. */
    public static ItemStack offHand(Player player) {
        return player == null ? ItemStack.EMPTY : player.getInventory().offhand.get(0);
    }

    /** True for TaCZ firearms and vanilla weapons that retain their own sprint poses. */
    public static boolean isWeapon(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        if (IGun.getIGunOrNull(stack) != null) {
            return true;
        }
        Item item = stack.getItem();
        return item instanceof SwordItem
                || item instanceof BowItem
                || item instanceof CrossbowItem
                || item instanceof TridentItem
                || item instanceof ShieldItem;
    }

    public static boolean hasWeaponInHands(Player player) {
        return isWeapon(mainHand(player)) || isWeapon(offHand(player));
    }

    public static boolean isTaczKeepingGun(LocalPlayer player) {
        Minecraft mc = Minecraft.getInstance();
        if (player == null || mc.player != player) {
            return false;
        }
        var renderer = KeepingItemRenderer.getRenderer();
        return renderer != null && IGun.getIGunOrNull(renderer.getCurrentItem()) != null;
    }

    public static boolean isSprintEligible(AbstractClientPlayer player) {
        if (player == null || !player.isAlive() || player.isSpectator()
                || player.isSleeping() || player.isPassenger()
                || player.isSwimming() || player.isVisuallySwimming()
                || player.isFallFlying() || player.getAbilities().flying
                || player.onClimbable() || player.isUsingItem()) {
            return false;
        }
        Pose pose = player.getPose();
        if (pose == Pose.SWIMMING || pose == Pose.FALL_FLYING || pose == Pose.SLEEPING) {
            return false;
        }
        if (!player.isSprinting() || hasWeaponInHands(player)) {
            return false;
        }
        if (player instanceof LocalPlayer local) {
            if (PdaDeviceScene.ownsHands(local) || SkinningClient.ownsHands(local)) {
                return false;
            }
        }
        return true;
    }

    public static SprintMotion.Frame frame(AbstractClientPlayer player, float partial) {
        if (player == null || !player.isAlive()) {
            return IDLE_FRAME;
        }
        SprintMotion.State state = STATES.get(player);
        return state == null ? IDLE_FRAME : state.sample(partial);
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (world != mc.level) {
            STATES.clear();
            world = mc.level;
        }
        if (world == null || mc.isPaused()) {
            return;
        }
        for (AbstractClientPlayer player : world.players()) {
            if (!player.isAlive()) {
                STATES.remove(player);
                continue;
            }
            boolean eligible = isSprintEligible(player);
            SprintMotion.State state = STATES.get(player);
            if (!eligible && state == null) {
                continue;
            }
            if (state == null) {
                state = new SprintMotion.State();
                STATES.put(player, state);
            }
            ItemStack main = mainHand(player);
            ItemStack off = offHand(player);
            state.tick(
                    eligible,
                    player.walkAnimation.speed(),
                    player.onGround(),
                    !main.isEmpty(),
                    !off.isEmpty(),
                    Mth.wrapDegrees(player.getYRot() - player.yRotO),
                    player.getXRot() - player.xRotO);
            if (!eligible && state.sample(1.0F).sprint() <= 0.0005F) {
                STATES.remove(player);
            }
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        STATES.clear();
        world = null;
    }
}
