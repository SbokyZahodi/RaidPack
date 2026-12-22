package com.raidpack.combat;

import com.raidpack.ExampleMod;
import com.raidpack.ai.mutant.MutantEntity;
import com.raidpack.anomalies.AnomalyImpactDamage;
import com.raidpack.anomalies.AnomalyType;
import com.raidpack.armor.ArmorProtectionEvents;
import com.raidpack.armor.ArmorStats;
import com.raidpack.combat.PlayerDeathRadio.RadioCause;
import com.raidpack.combat.PlayerDeathScenario.ImpactStyle;
import com.raidpack.combat.PlayerDeathScenario.Kind;
import com.raidpack.compat.tacz.TaczPlayerHitZones;
import com.raidpack.infection.InfectionLevels;
import com.raidpack.infection.PlayerInfections;
import com.raidpack.infection.PlayerToxicity;
import com.raidpack.network.ModNetworking;
import com.raidpack.network.ProjectYNotifications;
import com.raidpack.network.StartDeathSequencePacket;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Server-side coordinator for player death presentation and post-respawn
 * stalker radio reports.
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class PlayerDeathEvents {
    private record PendingCause(String playerName, RadioCause cause) { }
    private record ScheduledRadio(String playerName, RadioCause cause, int deliverAtTick) { }

    public record Classification(Kind kind, ImpactStyle impactStyle, RadioCause radioCause) { }

    private static final Map<UUID, Classification> FORCED_DEATH = new ConcurrentHashMap<>();
    private static final Map<UUID, PendingCause> PENDING_AFTER_DEATH = new ConcurrentHashMap<>();
    private static final Map<UUID, ScheduledRadio> SCHEDULED_RADIOS = new ConcurrentHashMap<>();
    private static final Random RANDOM = new Random();

    private PlayerDeathEvents() {
    }

    /** Kills the target player using a specific death animation and radio cause. */
    public static void triggerForcedDeath(ServerPlayer target, Classification classification) {
        if (target == null || classification == null) {
            return;
        }
        FORCED_DEATH.put(target.getUUID(), classification);
        target.kill();
    }

    /** Immersive localized cause of death (who, weapon, hit zone / mutant / anomaly) for raid summary and archive. */
    public static Component summaryDeathCause(DamageSource source, ServerPlayer player) {
        if (player == null) {
            return Component.translatable("death.raidpack.summary.generic");
        }
        Classification forced = FORCED_DEATH.get(player.getUUID());
        Classification classified = forced != null ? forced : classify(source, player);
        return PlayerDeathReport.fromDeath(source, player, forced, classified);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDeath(LivingDeathEvent event) {
        if (event.isCanceled() || !(event.getEntity() instanceof ServerPlayer player)
                || player.level().isClientSide) {
            return;
        }
        Classification forced = FORCED_DEATH.remove(player.getUUID());
        Classification classified = forced != null ? forced : classify(event.getSource(), player);
        ModNetworking.sendToPlayer(player, new StartDeathSequencePacket(
                classified.kind().ordinal(), classified.impactStyle().ordinal()));

        if (PlayerDeathRadio.ENABLED) {
            String displayName = player.getDisplayName().getString();
            PENDING_AFTER_DEATH.put(player.getUUID(), new PendingCause(displayName, classified.radioCause()));
        } else {
            PENDING_AFTER_DEATH.remove(player.getUUID());
        }
        SCHEDULED_RADIOS.remove(player.getUUID());
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (!PlayerDeathRadio.ENABLED || !(event.getEntity() instanceof ServerPlayer player)
                || player.level().isClientSide) {
            return;
        }
        PendingCause pending = PENDING_AFTER_DEATH.remove(player.getUUID());
        if (pending == null) {
            return;
        }
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        SCHEDULED_RADIOS.put(player.getUUID(), new ScheduledRadio(
                pending.playerName(),
                pending.cause(),
                server.getTickCount() + PlayerDeathRadio.RESPAWN_DELAY_TICKS));
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (!PlayerDeathRadio.ENABLED || event.phase != TickEvent.Phase.END || SCHEDULED_RADIOS.isEmpty()) {
            return;
        }
        MinecraftServer server = event.getServer();
        if (server == null) {
            return;
        }
        int now = server.getTickCount();
        Iterator<Map.Entry<UUID, ScheduledRadio>> it = SCHEDULED_RADIOS.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, ScheduledRadio> entry = it.next();
            ScheduledRadio scheduled = entry.getValue();
            if (now < scheduled.deliverAtTick()) {
                continue;
            }
            it.remove();
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
            if (player == null || !player.isAlive()) {
                continue;
            }
            String sender = PlayerDeathRadio.pickSender(RANDOM);
            String text = PlayerDeathRadio.formatMessage(scheduled.cause(), scheduled.playerName(), RANDOM);
            ProjectYNotifications.radio(player, sender, text);
        }
    }

    @SubscribeEvent
    public static void onLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            FORCED_DEATH.remove(player.getUUID());
            PENDING_AFTER_DEATH.remove(player.getUUID());
            SCHEDULED_RADIOS.remove(player.getUUID());
        }
    }

    public static Classification classify(DamageSource source, ServerPlayer player) {
        if (source == null) {
            return new Classification(Kind.TORSO, ImpactStyle.NONE, RadioCause.GENERIC);
        }
        String msgId = safeMsgId(source);

        // 1. Contamination / drug toxicity
        if (msgId.contains("infection") || source.is(DamageTypes.WITHER)) {
            return new Classification(Kind.CONTAMINATION, ImpactStyle.NONE, dominantInfectionCause(player));
        }

        // 2. Direct anomaly impacts (with exact AnomalyType for the radio report)
        if (source instanceof AnomalyImpactDamage anomalyDamage) {
            if (anomalyDamage.roamingType() != null) {
                RadioCause cause = switch (anomalyDamage.roamingType()) {
                    case BALL_LIGHTNING -> RadioCause.ANOMALY_ELECTRA;
                    case KATUN, VORTEX -> RadioCause.ANOMALY_CAROUSEL;
                    case MOLE -> RadioCause.ANOMALY_TRAMPOLINE;
                };
                return new Classification(Kind.TORSO, ImpactStyle.NONE, cause);
            }
            AnomalyType type = anomalyDamage.anomalyType();
            Kind animKind = (type == AnomalyType.KISSEL || type == AnomalyType.STEAM)
                    ? Kind.CONTAMINATION : Kind.TORSO;
            return new Classification(animKind, ImpactStyle.NONE, anomalyRadioCause(type));
        }

        // 3. Bullet hits (headshot vs torso/limbs)
        ArmorStats.DamageCategory category = ArmorProtectionEvents.classify(source);
        if (category == ArmorStats.DamageCategory.BULLET) {
            PlayerHitZone zone = TaczPlayerHitZones.zone(source, player);
            if (zone == PlayerHitZone.HEAD) {
                return new Classification(Kind.HEADSHOT, ImpactStyle.BULLET, RadioCause.HEADSHOT);
            }
            return new Classification(Kind.TORSO, ImpactStyle.BULLET, RadioCause.GUNFIRE);
        }

        // 4. Mutants (reuse torso animation with mutant impact sound + species-aware radio)
        if (category == ArmorStats.DamageCategory.MUTANT
                || source.getEntity() instanceof MutantEntity
                || source.getDirectEntity() instanceof MutantEntity) {
            return new Classification(Kind.TORSO, ImpactStyle.MUTANT, mutantRadioCause(source));
        }

        // 5. Blowout / Emission
        if (msgId.contains("blowout") || msgId.contains("emission")) {
            return new Classification(Kind.CONTAMINATION, ImpactStyle.NONE, RadioCause.BLOWOUT);
        }

        // 6. Explosions, fall, fire, drowning, generic
        if (source.is(DamageTypeTags.IS_EXPLOSION)) {
            return new Classification(Kind.TORSO, ImpactStyle.BULLET, RadioCause.EXPLOSION);
        }
        if (source.is(DamageTypes.FALL)) {
            return new Classification(Kind.TORSO, ImpactStyle.NONE, RadioCause.FALL);
        }
        if (source.is(DamageTypeTags.IS_FIRE) || source.is(DamageTypes.LAVA) || source.is(DamageTypes.HOT_FLOOR)) {
            return new Classification(Kind.TORSO, ImpactStyle.NONE, RadioCause.FIRE);
        }
        if (source.is(DamageTypes.DROWN)) {
            return new Classification(Kind.CONTAMINATION, ImpactStyle.NONE, RadioCause.DROWN);
        }
        if (source.is(DamageTypes.MAGIC) || source.is(DamageTypes.INDIRECT_MAGIC)) {
            return new Classification(Kind.CONTAMINATION, ImpactStyle.NONE, RadioCause.ANOMALY_GENERIC);
        }
        return new Classification(Kind.TORSO, ImpactStyle.NONE, RadioCause.GENERIC);
    }

    private static RadioCause dominantInfectionCause(ServerPlayer player) {
        if (player == null) {
            return RadioCause.INFECTION_BIO;
        }
        InfectionLevels levels = PlayerInfections.get(player);
        int bio = levels.bio();
        int thermal = levels.thermal();
        int rad = levels.radiation();
        int psi = levels.psi();
        int maxInf = Math.max(Math.max(bio, thermal), Math.max(rad, psi));
        int toxicity = PlayerToxicity.get(player);
        if (maxInf <= 0 && toxicity > 0) {
            return RadioCause.INFECTION_TOXICITY;
        }
        if (rad >= bio && rad >= thermal && rad >= psi) {
            return RadioCause.INFECTION_RADIATION;
        }
        if (bio >= thermal && bio >= psi) {
            return RadioCause.INFECTION_BIO;
        }
        if (psi >= thermal) {
            return RadioCause.INFECTION_PSI;
        }
        return RadioCause.INFECTION_THERMAL;
    }

    private static RadioCause anomalyRadioCause(AnomalyType type) {
        if (type == null) {
            return RadioCause.ANOMALY_GENERIC;
        }
        return switch (type) {
            case ELECTRA -> RadioCause.ANOMALY_ELECTRA;
            case LIGHTER -> RadioCause.ANOMALY_LIGHTER;
            case KISSEL -> RadioCause.ANOMALY_KISSEL;
            case STEAM -> RadioCause.ANOMALY_STEAM;
            case CAROUSEL -> RadioCause.ANOMALY_CAROUSEL;
            case TRAMPOLINE -> RadioCause.ANOMALY_TRAMPOLINE;
            case BLACKHOLE -> RadioCause.ANOMALY_BLACKHOLE;
        };
    }

    private static RadioCause mutantRadioCause(DamageSource source) {
        Entity attacker = source.getEntity() != null ? source.getEntity() : source.getDirectEntity();
        if (attacker == null) {
            return RadioCause.MUTANT_GENERIC;
        }
        ResourceLocation key = ForgeRegistries.ENTITY_TYPES.getKey(attacker.getType());
        if (key == null) {
            return RadioCause.MUTANT_GENERIC;
        }
        String path = key.getPath().toLowerCase(Locale.ROOT);
        if (path.contains("krovosos") || path.contains("bloodsucker")) return RadioCause.MUTANT_BLOODSUCKER;
        if (path.contains("snork")) return RadioCause.MUTANT_SNORK;
        if (path.contains("chimera")) return RadioCause.MUTANT_CHIMERA;
        if (path.contains("pseudodog")) return RadioCause.MUTANT_PSEUDODOG;
        if (path.contains("dog")) return RadioCause.MUTANT_DOG;
        if (path.contains("boar")) return RadioCause.MUTANT_BOAR;
        if (path.contains("flesh")) return RadioCause.MUTANT_FLESH;
        if (path.contains("pseudogigant") || path.contains("giant")) return RadioCause.MUTANT_GIANT;
        if (path.contains("cat")) return RadioCause.MUTANT_CAT;
        if (path.contains("tushkan")) return RadioCause.MUTANT_TUSHKAN;
        return RadioCause.MUTANT_GENERIC;
    }

    private static String safeMsgId(DamageSource source) {
        try {
            return source.type().msgId().toLowerCase(Locale.ROOT);
        } catch (Exception ignored) {
            return "";
        }
    }
}
