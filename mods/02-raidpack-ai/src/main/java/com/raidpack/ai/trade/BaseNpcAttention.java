package com.raidpack.ai.trade;

import java.util.List;

/**
 * Pure gaze and attention selection for stationary base NPCs.
 *
 * <p>Prefers players actively trading, then players actually looking at the
 * NPC (with hysteresis so brief crosshair drift does not cause robotic snaps),
 * then players standing within personal space, and finally falls back to a
 * calm peripheral glance for passersby.</p>
 */
public final class BaseNpcAttention {
    public static final double AWARENESS_RANGE = 10.0D;
    public static final double GAZE_ENGAGE_RANGE = 9.5D;
    public static final double PERSONAL_SPACE_ENTER = 3.1D;
    public static final double PERSONAL_SPACE_STAY = 3.7D;
    public static final double GAZE_ENTER_DOT = 0.78D;
    public static final double GAZE_STAY_DOT = 0.68D;
    public static final int ENGAGED_LINGER_TICKS = 32;
    public static final int GREET_COOLDOWN_TICKS = 110;

    private BaseNpcAttention() {
    }

    public record Candidate(
            int entityId,
            double distance,
            double gazeDot,
            boolean lineOfSight,
            boolean trading) {
    }

    public record Decision(
            int playerId,
            BaseNpcBehavior.AttentionMode mode,
            int nextLingerTicks,
            boolean greet) {
    }

    /**
     * Dot product between a player's unit look vector and the direction from
     * the player's eyes to the NPC's chest or eyes (whichever is closer to
     * center of view).
     */
    public static double gazeDot(double playerEyeX, double playerEyeY, double playerEyeZ,
                                 double lookX, double lookY, double lookZ,
                                 double npcX, double npcEyeY, double npcZ) {
        double lookLen = Math.sqrt(lookX * lookX + lookY * lookY + lookZ * lookZ);
        if (lookLen < 1.0E-5D) {
            return -1.0D;
        }
        double lx = lookX / lookLen;
        double ly = lookY / lookLen;
        double lz = lookZ / lookLen;
        double toEye = directionalDot(lx, ly, lz, npcX - playerEyeX, npcEyeY - playerEyeY, npcZ - playerEyeZ);
        double toChest = directionalDot(lx, ly, lz, npcX - playerEyeX, (npcEyeY - 0.42D) - playerEyeY, npcZ - playerEyeZ);
        return Math.max(toEye, toChest);
    }

    private static double directionalDot(double lx, double ly, double lz, double dx, double dy, double dz) {
        double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < 1.0E-4D) {
            return 1.0D;
        }
        return (lx * dx + ly * dy + lz * dz) / len;
    }

    /**
     * Evaluates visible nearby players and decides whether the NPC should stay
     * idle, casually glance, turn to engage, or hold trading posture.
     */
    public static Decision evaluate(
            List<Candidate> candidates,
            int currentPlayerId,
            BaseNpcBehavior.AttentionMode currentMode,
            int currentLingerTicks,
            boolean canGreet) {
        Candidate bestTrading = null;
        Candidate bestEngaged = null;
        double bestEngagedScore = Double.NEGATIVE_INFINITY;
        Candidate bestGlance = null;
        Candidate currentCandidate = null;

        for (Candidate c : candidates) {
            if (c.entityId() == currentPlayerId) {
                currentCandidate = c;
            }
            if (!c.lineOfSight() || c.distance() > AWARENESS_RANGE) {
                continue;
            }
            if (c.trading()) {
                if (bestTrading == null || c.distance() < bestTrading.distance()) {
                    bestTrading = c;
                }
                continue;
            }
            boolean alreadyEngaged = c.entityId() == currentPlayerId
                    && (currentMode == BaseNpcBehavior.AttentionMode.ENGAGED
                    || currentMode == BaseNpcBehavior.AttentionMode.TRADING);
            boolean engaged = isEngaged(c, alreadyEngaged);
            if (engaged) {
                double score = c.gazeDot() * 3.0D - c.distance() * 0.25D + (alreadyEngaged ? 0.35D : 0.0D);
                if (score > bestEngagedScore) {
                    bestEngagedScore = score;
                    bestEngaged = c;
                }
            } else if (bestGlance == null || c.distance() < bestGlance.distance()) {
                bestGlance = c;
            }
        }

        if (bestTrading != null) {
            return new Decision(bestTrading.entityId(), BaseNpcBehavior.AttentionMode.TRADING,
                    ENGAGED_LINGER_TICKS, false);
        }

        if (bestEngaged != null) {
            boolean freshContact = canGreet
                    && (currentMode == BaseNpcBehavior.AttentionMode.IDLE
                    || currentMode == BaseNpcBehavior.AttentionMode.GLANCE
                    || bestEngaged.entityId() != currentPlayerId);
            return new Decision(bestEngaged.entityId(), BaseNpcBehavior.AttentionMode.ENGAGED,
                    ENGAGED_LINGER_TICKS, freshContact);
        }

        // Hold attention briefly when the player momentarily looks away.
        if (currentLingerTicks > 0 && currentCandidate != null
                && currentCandidate.lineOfSight() && currentCandidate.distance() <= AWARENESS_RANGE) {
            return new Decision(currentCandidate.entityId(), BaseNpcBehavior.AttentionMode.ENGAGED,
                    currentLingerTicks - 1, false);
        }

        if (bestGlance != null) {
            return new Decision(bestGlance.entityId(), BaseNpcBehavior.AttentionMode.GLANCE, 0, false);
        }

        return new Decision(-1, BaseNpcBehavior.AttentionMode.IDLE, 0, false);
    }

    private static boolean isEngaged(Candidate c, boolean alreadyEngaged) {
        double dotThreshold = alreadyEngaged ? GAZE_STAY_DOT : GAZE_ENTER_DOT;
        double rangeThreshold = alreadyEngaged ? AWARENESS_RANGE : GAZE_ENGAGE_RANGE;
        double closeRange = alreadyEngaged ? PERSONAL_SPACE_STAY : PERSONAL_SPACE_ENTER;
        return c.distance() <= closeRange || (c.distance() <= rangeThreshold && c.gazeDot() >= dotThreshold);
    }

    public static float yawTo(double fromX, double fromZ, double toX, double toZ) {
        return wrapDegrees((float) (Math.atan2(toZ - fromZ, toX - fromX) * (180.0D / Math.PI)) - 90.0F);
    }

    public static float pitchTo(double fromX, double fromEyeY, double fromZ,
                                double toX, double toEyeY, double toZ) {
        double dx = toX - fromX;
        double dy = toEyeY - fromEyeY;
        double dz = toZ - fromZ;
        double horiz = Math.sqrt(dx * dx + dz * dz);
        return clamp((float) (-Math.atan2(dy, Math.max(0.05D, horiz)) * (180.0D / Math.PI)), -32.0F, 34.0F);
    }

    public static float wrapDegrees(float angle) {
        float wrapped = angle % 360.0F;
        if (wrapped >= 180.0F) {
            wrapped -= 360.0F;
        }
        if (wrapped < -180.0F) {
            wrapped += 360.0F;
        }
        return wrapped;
    }

    public static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
