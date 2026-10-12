package com.example.examplemod.ai.corpse;

import com.example.examplemod.ai.RaidSquadDirector;
import com.example.examplemod.ai.NpcLootTable;
import com.example.examplemod.ai.compat.tacznpcs.TaczSimulationAdapter;
import com.example.examplemod.ai.mutant.MutantContent;
import com.example.examplemod.ai.mutant.MutantEntity;
import mod.cdv.tnpc.entity.AutoGunOperator;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Project Y's custom physical corpse path for mutants and raid NPCs.
 *
 * <p>Runs at LOWEST priority so quest/awareness handlers read the victim
 * first; afterwards the victim is discarded to skip the 20-tick vanilla fall.
 * All vanilla drops are suppressed (loot already lives inside the corpse), so
 * no loose items or separate backpacks scatter around the body.</p>
 */
@Mod.EventBusSubscriber(modid = com.example.examplemod.ExampleMod.MODID,
        bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class CorpseSpawnEvents {
    /** Rolled once on the server when an NPC becomes a lootable body. */
    private static final List<String> NPC_NICKNAMES = List.of(
            "Шрам", "Хмурый", "Кедр", "Седой", "Ворон", "Бродяга", "Леший", "Барс",
            "Клык", "Туман", "Сыч", "Гриф", "Филин", "Крот", "Лис", "Волк",
            "Дым", "Пепел", "Уголь", "Кремень", "Камень", "Гранит", "Скала", "Шершень",
            "Овод", "Шмель", "Жук", "Ёж", "Уж", "Бобр", "Рысь", "Медведь",
            "Тихий", "Молчун", "Угрюмый", "Шустрый", "Лютый", "Рваный", "Косой", "Рыжий",
            "Борода", "Усатый", "Лысый", "Долговязый", "Хромой", "Щербатый", "Чумазый", "Пыльный",
            "Сухарь", "Хруст", "Скрип", "Шорох", "Шёпот", "Эхо", "Гром", "Буран",
            "Иней", "Мороз", "Ветер", "Север", "Закат", "Сумрак", "Мрак", "Призрак",
            "Следопыт", "Скиталец", "Кочевник", "Проводник", "Охотник", "Егерь", "Рыбак", "Лесник",
            "Кузнец", "Механик", "Технарь", "Сапёр", "Радист", "Штурман", "Док", "Фельдшер",
            "Болт", "Гвоздь", "Шуруп", "Патрон", "Гильза", "Фитиль", "Кастет", "Крюк",
            "Ржавый", "Свист", "Сокол", "Ястреб", "Коршун", "Стриж", "Дятел", "Кабан");

    /** Victims already replaced by a corpse; their drops must be suppressed. */
    private static final Set<UUID> REPLACED = new HashSet<>();

    private CorpseSpawnEvents() {
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDeath(LivingDeathEvent event) {
        LivingEntity victim = event.getEntity();
        if (event.isCanceled() || victim.level().isClientSide()
                || !(victim.level() instanceof ServerLevel level)) {
            return;
        }
        if (victim instanceof MutantEntity mutant) {
            if (spawnMutantCorpse(mutant, level, event.getSource())) {
                replaceVictim(victim);
            }
            return;
        }
        if (victim instanceof AutoGunOperator operator && isProjectYNpc(operator)) {
            if (spawnNpcCorpse(operator, level)) {
                replaceVictim(victim);
            }
        }
    }

    /** Suppresses every vanilla/XP-adjacent drop of a replaced victim: loot is inside the corpse. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onDrops(LivingDropsEvent event) {
        if (REPLACED.remove(event.getEntity().getUUID())) {
            event.getDrops().clear();
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onCorpseInteract(PlayerInteractEvent.EntityInteract event) {
        if (event.getHand() != net.minecraft.world.InteractionHand.MAIN_HAND
                || event.getLevel().isClientSide
                || !(event.getEntity() instanceof ServerPlayer player)
                || !(event.getTarget() instanceof CorpseEntity corpse)) {
            return;
        }
        event.setCanceled(true);
        event.setCancellationResult(net.minecraft.world.InteractionResult.CONSUME);
        corpse.interact(player);
    }

    private static void replaceVictim(LivingEntity victim) {
        REPLACED.add(victim.getUUID());
        // Instant swap: no vanilla 20-tick fall, the corpse owns the frame immediately.
        victim.discard();
        if (REPLACED.size() > 256) {
            REPLACED.clear();
        }
    }

    private static boolean isProjectYNpc(AutoGunOperator operator) {
        return operator.getTags().contains(TaczSimulationAdapter.TAG)
                || RaidSquadDirector.usesCorpseLoot(operator);
    }

    private static boolean spawnMutantCorpse(MutantEntity mutant, ServerLevel level, DamageSource source) {
        MutantCorpseEntity corpse = CorpseContent.MUTANT_CORPSE.get().create(level);
        if (corpse == null) {
            return false;
        }
        Vec3 impulse = killImpulse(mutant, source, level);
        corpse.moveTo(mutant.getX(), mutant.getY(), mutant.getZ(), mutant.yBodyRot, 0.0F);
        corpse.setup(MutantContent.kind(mutant.getType()).id(), mutant.yBodyRot, impulse,
                level.random.nextInt());
        corpse.launch(impulse);
        corpse.setCustomName(Component.literal("Тело // " + MutantContent.kind(mutant.getType()).id()));
        corpse.addLoot(new ItemStack(MutantContent.part(mutant.getType())));
        if (level.addFreshEntity(corpse)) {
            mutant.markCorpseSpawned();
            enforceCap(level);
            return true;
        }
        corpse.discard();
        return false;
    }

    private static boolean spawnNpcCorpse(AutoGunOperator operator, ServerLevel level) {
        NpcCorpseEntity corpse = CorpseContent.NPC_CORPSE.get().create(level);
        if (corpse == null) {
            return false;
        }
        corpse.moveTo(operator.getX(), operator.getY(), operator.getZ(), operator.yBodyRot, 0.0F);
        // NPC bodies use one deterministic prone fall. The old kill impulse
        // launched the whole articulated body across the terrain and made it
        // look as if corpses were flying instead of settling on the ground.
        corpse.setup(operator, Vec3.ZERO, level.random.nextInt());
        corpse.launch(Vec3.ZERO);
        String nickname = NPC_NICKNAMES.get(level.random.nextInt(NPC_NICKNAMES.size()));
        corpse.setCustomName(Component.literal("Тело // " + nickname));
        com.example.examplemod.ai.NpcSupplies.dropInto(operator, corpse, level);
        if (level.addFreshEntity(corpse)) {
            enforceCap(level);
            return true;
        }
        corpse.discard();
        return false;
    }

    /** Death fling: inherited knockback when present, otherwise a push from the attack direction. */
    private static Vec3 killImpulse(LivingEntity victim, DamageSource source, ServerLevel level) {
        Vec3 knock = victim.getDeltaMovement();
        Vec3 direction;
        if (knock.horizontalDistanceSqr() > 0.01D) {
            direction = knock;
        } else {
            Entity attacker = source.getEntity() != null ? source.getEntity() : source.getDirectEntity();
            if (attacker != null) {
                direction = victim.position().subtract(attacker.position());
            } else if (source.getSourcePosition() != null) {
                direction = victim.position().subtract(source.getSourcePosition());
            } else {
                direction = new Vec3(level.random.nextGaussian(), 0.0D, level.random.nextGaussian());
            }
        }
        Vec3 horizontal = new Vec3(direction.x, 0.0D, direction.z);
        if (horizontal.lengthSqr() < 1.0E-4D) {
            horizontal = new Vec3(0.0D, 0.0D, 1.0D);
        }
        double strength = Math.min(horizontal.length(),
                CorpseBalance.IMPULSE_BASE + level.random.nextDouble() * 0.02D);
        strength = Math.min(strength, CorpseBalance.IMPULSE_MAX);
        return horizontal.normalize().scale(strength)
                .add(0.0D, CorpseBalance.IMPULSE_UP, 0.0D);
    }

    /** Keeps the corpse population bounded; the oldest bodies give way first. */
    public static void enforceCap(ServerLevel level) {
        List<CorpseEntity> corpses = new ArrayList<>();
        for (Entity entity : level.getAllEntities()) {
            if (entity instanceof CorpseEntity corpse && corpse.isAlive()) {
                corpses.add(corpse);
            }
        }
        if (corpses.size() <= CorpseBalance.MAX_CORPSES) {
            return;
        }
        corpses.sort((a, b) -> Integer.compare(a.tickCount, b.tickCount));
        for (int i = CorpseBalance.MAX_CORPSES; i < corpses.size(); i++) {
            corpses.get(i).discard();
        }
    }

    /** Discards every corpse in every loaded level; called when a raid ends. */
    public static void cleanupCorpses(MinecraftServer server) {
        if (server == null) {
            return;
        }
        for (ServerLevel level : server.getAllLevels()) {
            List<CorpseEntity> corpses = new ArrayList<>();
            for (Entity entity : level.getAllEntities()) {
                if (entity instanceof CorpseEntity corpse) {
                    corpses.add(corpse);
                }
            }
            for (CorpseEntity corpse : corpses) {
                corpse.discard();
            }
        }
    }
}
