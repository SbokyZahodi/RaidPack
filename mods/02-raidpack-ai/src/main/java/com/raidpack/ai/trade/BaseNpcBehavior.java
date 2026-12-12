package com.raidpack.ai.trade;

/**
 * Shared behavioral vocabulary for stationary base NPCs (Trader and Fence).
 * Synced as compact byte ids over Minecraft entity data and interpreted by
 * {@link BaseNpcPose} on the client.
 */
public final class BaseNpcBehavior {
    private BaseNpcBehavior() {
    }

    public enum Role {
        TRADER,
        FENCE
    }

    public enum AttentionMode {
        IDLE(0),
        GLANCE(1),
        ENGAGED(2),
        TRADING(3);

        public final byte id;

        AttentionMode(int id) {
            this.id = (byte) id;
        }

        public static AttentionMode fromId(byte id) {
            for (AttentionMode mode : values()) {
                if (mode.id == id) {
                    return mode;
                }
            }
            return IDLE;
        }
    }

    public enum IdleRoutine {
        RELAXED_LEFT(0),
        RELAXED_RIGHT(1),
        INSPECT_GEAR(2),
        SURVEY_ROOM(3),
        ADJUST_POSTURE(4);

        public final byte id;

        IdleRoutine(int id) {
            this.id = (byte) id;
        }

        public static IdleRoutine fromId(byte id) {
            for (IdleRoutine routine : values()) {
                if (routine.id == id) {
                    return routine;
                }
            }
            return RELAXED_LEFT;
        }
    }

    public enum Gesture {
        NONE(0, 0),
        GREET_NOD(1, 22),
        TRADE_OPEN(2, 20),
        DEAL_COMPLETE(3, 26);

        public final byte id;
        public final int durationTicks;

        Gesture(int id, int durationTicks) {
            this.id = (byte) id;
            this.durationTicks = durationTicks;
        }

        public static Gesture fromId(byte id) {
            for (Gesture gesture : values()) {
                if (gesture.id == id) {
                    return gesture;
                }
            }
            return NONE;
        }
    }
}
