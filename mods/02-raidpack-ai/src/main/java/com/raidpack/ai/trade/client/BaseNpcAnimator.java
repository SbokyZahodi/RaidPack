package com.raidpack.ai.trade.client;

import com.raidpack.ExampleMod;
import com.raidpack.ai.trade.BaseNpcAttention;
import com.raidpack.ai.trade.BaseNpcBehavior;
import com.raidpack.ai.trade.BaseNpcPose;
import com.raidpack.ai.trade.BaseNpcState;
import com.raidpack.ai.trade.FenceEntity;
import com.raidpack.ai.trade.TraderEntity;
import com.raidpack.client.ProjectYFenceScreen;
import com.raidpack.client.ProjectYTraderScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Client-side fixed-tick animation owner for stationary base NPCs (Trader and Fence).
 *
 * <p>Advances kinematic springs strictly once per client entity tick (never
 * inside render callbacks, and automatically frozen when singleplayer is
 * paused). Renderers sample interpolated poses with {@code partialTick} and
 * apply them to the pose-only {@link PlayerModel} with hip-pivoted torso
 * socket tracking so shoulders and collars never detach on bulky suits.</p>
 */
@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
public final class BaseNpcAnimator {
    private static final Map<Integer, BaseNpcPose.State> STATES = new HashMap<>();
    private static ClientLevel activeWorld;
    private static int pruneCounter;

    private BaseNpcAnimator() {
    }

    @SubscribeEvent
    public static void onLivingTick(LivingEvent.LivingTickEvent event) {
        if (!event.getEntity().level().isClientSide
                || !(event.getEntity() instanceof Mob mob)
                || !(mob instanceof BaseNpcState npc)) {
            return;
        }
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || mob.level() != level) {
            return;
        }
        if (activeWorld != level) {
            STATES.clear();
            activeWorld = level;
        }
        BaseNpcPose.State state = STATES.computeIfAbsent(mob.getId(),
                ignored -> new BaseNpcPose.State(mob.getUUID().getLeastSignificantBits()));
        state.tick(buildInput(mob, npc, level));
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        ClientLevel level = Minecraft.getInstance().level;
        if (level != activeWorld) {
            STATES.clear();
            activeWorld = level;
            pruneCounter = 0;
            return;
        }
        if (level == null || STATES.isEmpty()) {
            return;
        }
        if (++pruneCounter >= 60) {
            pruneCounter = 0;
            Iterator<Map.Entry<Integer, BaseNpcPose.State>> it = STATES.entrySet().iterator();
            while (it.hasNext()) {
                Entity entity = level.getEntity(it.next().getKey());
                if (entity == null || !entity.isAlive()) {
                    it.remove();
                }
            }
        }
    }

    /** Samples the current interpolated frame without advancing any animation clock. */
    public static BaseNpcPose.Frame sample(Mob mob, BaseNpcState npc, float partialTick) {
        ClientLevel level = Minecraft.getInstance().level;
        BaseNpcPose.State state = STATES.get(mob.getId());
        if (state == null && level != null && mob.level() == level) {
            if (activeWorld != level) {
                STATES.clear();
                activeWorld = level;
            }
            state = new BaseNpcPose.State(mob.getUUID().getLeastSignificantBits());
            state.tick(buildInput(mob, npc, level));
            STATES.put(mob.getId(), state);
        }
        if (state == null) {
            BaseNpcPose.State fallback = new BaseNpcPose.State(mob.getUUID().getLeastSignificantBits());
            fallback.tick(new BaseNpcPose.Input(
                    npc.npcRole(), BaseNpcBehavior.AttentionMode.IDLE, BaseNpcBehavior.IdleRoutine.RELAXED_LEFT,
                    mob.yBodyRot, false, mob.yHeadRot, mob.getXRot(), mob.walkAnimation.speed(),
                    BaseNpcBehavior.Gesture.NONE, 0, false, mob.yBodyRot));
            return fallback.sample(0.0F);
        }
        return state.sample(partialTick);
    }

    /** Applies the sampled frame to a shared {@link PlayerModel}, keeping sockets locked to the torso. */
    public static void applyToModel(PlayerModel<?> model, BaseNpcPose.Frame frame) {
        float w = frame.stationaryWeight();
        // Pose models are shared across entities: reset pivots every frame before applying offsets.
        model.body.setPos(0.0F, 0.0F, 0.0F);
        model.head.setPos(0.0F, 0.0F, 0.0F);
        model.rightArm.setPos(model.rightArm.getInitialPose().x, 2.0F, 0.0F);
        model.leftArm.setPos(model.leftArm.getInitialPose().x, 2.0F, 0.0F);
        model.rightLeg.setPos(-1.9F, BaseNpcPose.LEG_LENGTH, 0.0F);
        model.leftLeg.setPos(1.9F, BaseNpcPose.LEG_LENGTH, 0.0F);

        if (w <= 0.001F) {
            syncOuterLayers(model);
            return;
        }

        float[] a = frame.angles();
        blendRotation(model.body, a[0], a[1], a[2], w);
        blendRotation(model.head, a[3], a[4], a[5], w);
        blendRotation(model.rightArm, a[6], a[7], a[8], w);
        blendRotation(model.leftArm, a[9], a[10], a[11], w);
        blendRotation(model.rightLeg, a[12], a[13], a[14], w);
        blendRotation(model.leftLeg, a[15], a[16], a[17], w);

        float drop = frame.hipDrop() * w;
        float shift = frame.hipShift() * w;
        float armLift = frame.armYOffset() * w;
        float hipY = BaseNpcPose.LEG_LENGTH + drop;

        model.body.y += drop;
        model.head.y += drop;
        model.rightArm.y += drop + armLift;
        model.leftArm.y += drop + armLift;

        // Rotate upper body around the hips so neck and shoulders stay locked to the torso sockets.
        Quaternionf torso = new Quaternionf().rotationZYX(model.body.zRot, model.body.yRot, model.body.xRot);
        Vector3f offset = new Vector3f();
        followTorso(model.body, torso, offset, hipY, shift, w);
        followTorso(model.head, torso, offset, hipY, shift, w);
        followTorso(model.rightArm, torso, offset, hipY, shift, w);
        followTorso(model.leftArm, torso, offset, hipY, shift, w);

        model.rightLeg.x += shift;
        model.leftLeg.x += shift;
        model.rightLeg.y += frame.rightLegYOffset() * w;
        model.leftLeg.y += frame.leftLegYOffset() * w;

        syncOuterLayers(model);
    }

    public static float resolveBodyYaw(float vanillaBodyRot, BaseNpcPose.Frame frame) {
        return BaseNpcAttention.wrapDegrees(vanillaBodyRot
                + BaseNpcAttention.wrapDegrees(frame.bodyYaw() - vanillaBodyRot) * frame.stationaryWeight());
    }

    private static BaseNpcPose.Input buildInput(Mob mob, BaseNpcState npc, ClientLevel level) {
        boolean fullPosture = npc.usesBaseNpcPosture();
        BaseNpcBehavior.AttentionMode mode = BaseNpcBehavior.AttentionMode.fromId(npc.getAttentionMode());
        BaseNpcBehavior.IdleRoutine routine = BaseNpcBehavior.IdleRoutine.fromId(npc.getIdleRoutine());
        BaseNpcBehavior.Gesture gesture = BaseNpcBehavior.Gesture.fromId(npc.getGestureType());
        int gestureSeq = npc.getGestureSeq();
        float homeYaw = npc.getHomeYaw();

        int focusId = npc.getAttentionPlayerId();
        Player focus = focusId >= 0 && level.getEntity(focusId) instanceof Player p && p.isAlive() ? p : null;

        // Instant local-player screen responsiveness (eliminates delay when opening/closing trade UI).
        Minecraft mc = Minecraft.getInstance();
        Player local = mc.player;
        if (fullPosture && local != null && local.isAlive() && mob.distanceToSqr(local) <= 64.0D) {
            boolean localTradingThis = (mob instanceof TraderEntity && mc.screen instanceof ProjectYTraderScreen
                    && mob.distanceToSqr(local) <= 36.0D)
                    || (mob instanceof FenceEntity && mc.screen instanceof ProjectYFenceScreen);
            if (localTradingThis) {
                mode = BaseNpcBehavior.AttentionMode.TRADING;
                focus = local;
            } else if (mode == BaseNpcBehavior.AttentionMode.TRADING
                    && focus == local
                    && mob instanceof TraderEntity
                    && !(mc.screen instanceof ProjectYTraderScreen)) {
                mode = BaseNpcBehavior.AttentionMode.ENGAGED;
            }
        }

        boolean hasLookTarget;
        float lookYaw;
        float lookPitch;

        if (!fullPosture) {
            hasLookTarget = true;
            lookYaw = mob.yHeadRot;
            lookPitch = mob.getXRot();
        } else if (focus != null && (mode == BaseNpcBehavior.AttentionMode.ENGAGED
                || mode == BaseNpcBehavior.AttentionMode.TRADING)) {
            double dx = focus.getX() - mob.getX();
            double dz = focus.getZ() - mob.getZ();
            if (dx * dx + dz * dz >= 0.25D) {
                hasLookTarget = true;
                lookYaw = BaseNpcAttention.yawTo(mob.getX(), mob.getZ(), focus.getX(), focus.getZ());
                lookPitch = BaseNpcAttention.pitchTo(
                        mob.getX(), mob.getEyeY(), mob.getZ(),
                        focus.getX(), focus.getEyeY(), focus.getZ());
            } else {
                // Player is almost inside the NPC's column: hold prior yaw instead of snapping atan2.
                hasLookTarget = false;
                lookYaw = npc.getHomeYaw();
                lookPitch = 0.0F;
            }
        } else if (mode == BaseNpcBehavior.AttentionMode.GLANCE) {
            hasLookTarget = true;
            lookYaw = npc.getGlanceYaw();
            if (focus != null) {
                float toPlayerYaw = BaseNpcAttention.yawTo(mob.getX(), mob.getZ(), focus.getX(), focus.getZ());
                if (Math.abs(BaseNpcAttention.wrapDegrees(lookYaw - toPlayerYaw)) <= 22.0F) {
                    lookYaw = toPlayerYaw;
                    lookPitch = BaseNpcAttention.pitchTo(
                            mob.getX(), mob.getEyeY(), mob.getZ(),
                            focus.getX(), focus.getEyeY(), focus.getZ());
                } else {
                    lookPitch = 0.0F;
                }
            } else {
                lookPitch = 0.0F;
            }
        } else {
            hasLookTarget = true;
            lookYaw = npc.getGlanceYaw();
            lookPitch = 0.0F;
        }

        return new BaseNpcPose.Input(
                npc.npcRole(),
                mode,
                routine,
                homeYaw,
                hasLookTarget,
                lookYaw,
                lookPitch,
                mob.walkAnimation.speed(),
                gesture,
                gestureSeq,
                fullPosture,
                mob.yBodyRot);
    }

    private static void blendRotation(ModelPart part, float x, float y, float z, float w) {
        part.xRot = Mth.lerp(w, part.xRot, x);
        part.yRot = Mth.lerp(w, part.yRot, y);
        part.zRot = Mth.lerp(w, part.zRot, z);
    }

    private static void followTorso(ModelPart part, Quaternionf torso, Vector3f offset,
                                    float hipY, float shift, float weight) {
        offset.set(part.x, part.y - hipY, part.z);
        torso.transform(offset).add(0.0F, hipY, 0.0F);
        part.x += (offset.x - part.x) * weight + shift;
        part.y += (offset.y - part.y) * weight;
        part.z += (offset.z - part.z) * weight;
    }

    private static void syncOuterLayers(PlayerModel<?> model) {
        model.hat.copyFrom(model.head);
        model.jacket.copyFrom(model.body);
        model.rightSleeve.copyFrom(model.rightArm);
        model.leftSleeve.copyFrom(model.leftArm);
        model.rightPants.copyFrom(model.rightLeg);
        model.leftPants.copyFrom(model.leftLeg);
    }
}
