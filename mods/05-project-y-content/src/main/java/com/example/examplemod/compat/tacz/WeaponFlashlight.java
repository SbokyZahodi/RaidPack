package com.example.examplemod.compat.tacz;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.content.WeaponFlashlightBeam;
import com.example.examplemod.content.WeaponFlashlightContent;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.WeakHashMap;

/** Server-owned native light blocks, updated only for enabled Project Y weapon attachments. */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID)
public final class WeaponFlashlight {
    public static final String ENABLED_TAG = "ProjectYWeaponFlashlight";
    private static final String TOGGLE_TICK = "ProjectYWeaponFlashlightToggleTick";
    private static final ResourceLocation ATTACHMENT = new ResourceLocation(ExampleMod.MODID, "weapon_flashlight");
    private static final double[] CENTRE_SAMPLES = {4, 9, 14};
    private static final Map<ServerLevel, Map<BlockPos, Lease>> LIGHTS = new WeakHashMap<>();
    private record Lease(BlockState original, long expiresAt) {}

    private WeaponFlashlight() {}

    public static boolean hasAttachment(ItemStack stack) {
        IGun gun = IGun.getIGunOrNull(stack);
        return gun != null && (ATTACHMENT.equals(gun.getAttachmentId(stack, AttachmentType.LASER))
                || ATTACHMENT.equals(gun.getBuiltInAttachmentId(stack, AttachmentType.LASER)));
    }

    public static boolean enabled(ItemStack stack) {
        return stack.hasTag() && stack.getTag().getBoolean(ENABLED_TAG) && hasAttachment(stack);
    }

    public static void toggle(ServerPlayer player) {
        if (!player.isAlive() || player.isSpectator()) return;
        ItemStack stack = player.getMainHandItem();
        if (!hasAttachment(stack)) return;
        long tick = player.serverLevel().getGameTime();
        var data = player.getPersistentData();
        if (data.contains(TOGGLE_TICK) && tick >= data.getLong(TOGGLE_TICK) && tick - data.getLong(TOGGLE_TICK) < 2) return;
        data.putLong(TOGGLE_TICK, tick);
        boolean on = !enabled(stack);
        stack.getOrCreateTag().putBoolean(ENABLED_TAG, on);
        player.getInventory().setChanged();
        player.inventoryMenu.broadcastChanges();
        if (player.containerMenu != player.inventoryMenu) player.containerMenu.broadcastChanges();
        player.displayClientMessage(Component.translatable(on ? "message.examplemod.weapon_flashlight.on"
                : "message.examplemod.weapon_flashlight.off"), true);
        player.serverLevel().playSound(null, player.blockPosition(), SoundEvents.LEVER_CLICK, SoundSource.PLAYERS, .25F, on ? 1.1F : .8F);
    }

    @SubscribeEvent
    public static void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.getServer().getTickCount() % WeaponFlashlightBeam.UPDATE_TICKS != 0) return;
        for (ServerLevel level : event.getServer().getAllLevels()) {
            Map<BlockPos, Integer> desired = new LinkedHashMap<>();
            BlockGetter view = null;
            for (ServerPlayer player : level.players()) {
                if (!player.isAlive() || player.isSpectator() || !enabled(player.getMainHandItem())) continue;
                if (view == null) view = loadedView(level);
                collect(level, view, player, desired);
            }
            Map<BlockPos, Lease> existing = LIGHTS.get(level);
            if (desired.isEmpty() && (existing == null || existing.isEmpty())) continue;
            apply(level, desired);
        }
    }

    private static void collect(ServerLevel level, BlockGetter view, ServerPlayer player, Map<BlockPos, Integer> desired) {
        Vec3 origin = player.getEyePosition();
        Vec3 aim = player.getLookAngle();
        var rays = WeaponFlashlightBeam.rays(aim.x, aim.y, aim.z);
        Map<BlockPos, Integer> local = new LinkedHashMap<>();
        for (int i = 0; i < rays.length; i++) {
            var ray = rays[i];
            Vec3 direction = new Vec3(ray.x(), ray.y(), ray.z());
            Vec3 target = origin.add(direction.scale(WeaponFlashlightBeam.RANGE));
            var hit = view.clip(new ClipContext(origin, target, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
            double distance = Math.max(0, Math.min(WeaponFlashlightBeam.RANGE, origin.distanceTo(hit.getLocation())) - .45);
            // The centre supports nearby light; outer rays place light before the first solid surface.
            if (i == 0) for (double step : CENTRE_SAMPLES) {
                if (step < distance) add(level, origin.add(direction.scale(step)), step, local);
            }
            if (distance > .5) add(level, origin.add(direction.scale(distance)), distance, local);
        }
        for (var entry : local.entrySet()) {
            if (desired.size() >= WeaponFlashlightBeam.MAX_SOURCES_PER_LEVEL && !desired.containsKey(entry.getKey())) break;
            desired.merge(entry.getKey(), entry.getValue(), Math::max);
        }
    }

    private static void add(ServerLevel level, Vec3 point, double distance, Map<BlockPos, Integer> desired) {
        BlockPos pos = BlockPos.containing(point);
        if (level.isOutsideBuildHeight(pos) || !level.hasChunkAt(pos)) return;
        BlockState state = level.getBlockState(pos);
        // Preserve other mods' invisible light blocks as well as all real blocks and fluids.
        if (!state.is(Blocks.AIR) && !state.is(Blocks.CAVE_AIR) && !state.is(Blocks.VOID_AIR)
                && !state.is(WeaponFlashlightContent.LIGHT.get())) return;
        if (desired.size() < WeaponFlashlightBeam.MAX_SOURCES_PER_PLAYER || desired.containsKey(pos))
            desired.merge(pos, WeaponFlashlightBeam.brightness(distance), Math::max);
    }

    private static void apply(ServerLevel level, Map<BlockPos, Integer> desired) {
        Map<BlockPos, Lease> leases = LIGHTS.computeIfAbsent(level, ignored -> new HashMap<>());
        var iterator = leases.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            if (desired.containsKey(entry.getKey())) continue;
            if (level.hasChunkAt(entry.getKey()) && level.getBlockState(entry.getKey()).is(WeaponFlashlightContent.LIGHT.get()))
                level.setBlock(entry.getKey(), entry.getValue().original, Block.UPDATE_CLIENTS);
            iterator.remove();
        }
        long expiry = level.getGameTime() + WeaponFlashlightBeam.LIFETIME_TICKS;
        for (var entry : desired.entrySet()) {
            BlockPos pos = entry.getKey();
            if (!level.hasChunkAt(pos)) continue;
            BlockState before = level.getBlockState(pos);
            Lease lease = leases.get(pos);
            BlockState original = lease != null ? lease.original : before.is(WeaponFlashlightContent.LIGHT.get())
                    ? (before.getValue(LightBlock.WATERLOGGED) ? Blocks.WATER.defaultBlockState() : Blocks.AIR.defaultBlockState()) : before;
            BlockState light = WeaponFlashlightContent.LIGHT.get().defaultBlockState()
                    .setValue(LightBlock.LEVEL, entry.getValue())
                    .setValue(LightBlock.WATERLOGGED, before.is(WeaponFlashlightContent.LIGHT.get()) && before.getValue(LightBlock.WATERLOGGED));
            if (!before.equals(light)) level.setBlock(pos, light, Block.UPDATE_CLIENTS);
            leases.put(pos, new Lease(original, expiry));
            level.scheduleTick(pos, WeaponFlashlightContent.LIGHT.get(), WeaponFlashlightBeam.LIFETIME_TICKS);
        }
        if (leases.isEmpty()) LIGHTS.remove(level);
    }

    /** Scheduled ticks also retire saved lights after a crash or an unloaded chunk returns. */
    public static void expire(ServerLevel level, BlockPos pos, BlockState state) {
        Map<BlockPos, Lease> leases = LIGHTS.get(level);
        Lease lease = leases == null ? null : leases.get(pos);
        if (lease != null && lease.expiresAt > level.getGameTime()) {
            level.scheduleTick(pos, WeaponFlashlightContent.LIGHT.get(), (int) (lease.expiresAt - level.getGameTime()));
            return;
        }
        BlockState original = lease == null ? (state.getValue(LightBlock.WATERLOGGED)
                ? Blocks.WATER.defaultBlockState() : Blocks.AIR.defaultBlockState()) : lease.original;
        level.setBlock(pos, original, Block.UPDATE_CLIENTS);
        if (leases != null) leases.remove(pos);
    }

    private static BlockGetter loadedView(ServerLevel level) {
        return new BlockGetter() {
            public BlockEntity getBlockEntity(BlockPos pos) { return level.hasChunkAt(pos) ? level.getBlockEntity(pos) : null; }
            public BlockState getBlockState(BlockPos pos) { return level.hasChunkAt(pos) ? level.getBlockState(pos) : Blocks.BEDROCK.defaultBlockState(); }
            public FluidState getFluidState(BlockPos pos) { return level.hasChunkAt(pos) ? level.getFluidState(pos) : Fluids.EMPTY.defaultFluidState(); }
            public int getHeight() { return level.getHeight(); }
            public int getMinBuildHeight() { return level.getMinBuildHeight(); }
        };
    }

    @SubscribeEvent public static void stop(ServerStoppedEvent event) { LIGHTS.clear(); }
}
