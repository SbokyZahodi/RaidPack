package com.example.examplemod.content.food;

import com.example.examplemod.content.food.FoodUseMotion.Arm;
import com.example.examplemod.content.food.FoodUseMotion.Body;
import com.example.examplemod.content.food.FoodUseMotion.Pose;
import com.example.examplemod.content.food.FoodUseMotion.Scene;

import static com.example.examplemod.content.food.FoodUseMotion.*;

/** Bottle: brace, twist, release/regrip, twist, lift cap, two swallows, stow. */
public final class SyntheticUseSequence {
    public static final float CAP_Y = .218F, MOUTH_Y = .240F;
    public static final float TWIST_START = .65F, DETACH_START = 1.45F, DETACH_END = 1.85F;
    public static final int TWIST_ONE_TICK = 14, TWIST_TWO_TICK = 23, LIFT_TICK = 31;
    public static final int SIP_ONE_TICK = 56, SIP_TWO_TICK = 75;

    // time, xyz, pitch/yaw/roll. Mouth keys are derived from the real neck rim.
    private static final float[][] KEYS = {
            {0, .43F,-.49F,-.78F, 5,-15,-12},
            {.35F,.31F,-.45F,-.63F, 1,-18,-8},
            {.65F,.23F,-.40F,-.52F, 0,-15,-6},
            {1.10F,.23F,-.40F,-.52F, 0,-15,-6},
            {1.45F,.23F,-.40F,-.52F, 0,-15,-6},
            {1.85F,.22F,-.39F,-.51F, 3,-14,-5},
            {2.20F,.17F,-.31F,-.44F, 25,-10,-3},
            mouth(2.80F, 72), mouth(3.02F, 76),
            mouth(3.35F, 67), mouth(3.75F, 78), mouth(3.97F, 80),
            {4.30F,.17F,-.31F,-.43F, 30,-12,-5},
            {4.90F,.31F,-.50F,-.62F, 10,-17,-9},
            {5.40F,.40F,-.72F,-.73F, 5,-18,-12}
    };

    private SyntheticUseSequence() { }

    private static float[] mouth(float time, float pitch) {
        Pose angle = new Pose(0,0,0,pitch,-8,-2);
        Pose rim = angle.anchor(0, MOUTH_Y, .020F);
        return new float[]{time, .07F-rim.x(), -.14F-rim.y(), -.16F-rim.z(), pitch,-8,-2};
    }

    private static Pose item(float time) {
        int i = 0;
        while (i < KEYS.length-2 && time > KEYS[i+1][0]) i++;
        float[] a = KEYS[i], b = KEYS[i+1];
        float u = clamp((time-a[0])/(b[0]-a[0])), u2=u*u, u3=u2*u;
        float[] p = KEYS[Math.max(0,i-1)], n = KEYS[Math.min(KEYS.length-1,i+2)];
        float[] v = new float[6];
        for (int k=1; k<=6; k++) {
            // Stop while the fingers turn the cap. Free travel uses shared
            // Catmull-Rom tangents, keeping velocity through intermediate keys.
            float m0 = a[0] >= .65F && a[0] <= 1.45F || i == 0 ? 0
                    : (b[k]-p[k])/(b[0]-p[0])*(b[0]-a[0]);
            float m1 = b[0] >= .65F && b[0] <= 1.45F || i+1 == KEYS.length-1 ? 0
                    : (n[k]-a[k])/(n[0]-a[0])*(b[0]-a[0]);
            v[k-1] = (2*u3-3*u2+1)*a[k]+(u3-2*u2+u)*m0+(-2*u3+3*u2)*b[k]+(u3-u2)*m1;
        }
        return new Pose(v[0],v[1],v[2],v[3],v[4],v[5]);
    }

    public static float opening(float time) {
        return .30F*smooth((time-.65F)/.30F) + .35F*smooth((time-1.10F)/.35F)
                + .35F*smooth((time-DETACH_START)/(DETACH_END-DETACH_START));
    }

    public static float detached(float open) { return smooth((open-.80F)/.20F); }
    public static float capTurn(float open) { return -160F*Math.min(1, open/.65F); }
    public static float threadLift(float open) { return .012F*Math.min(1, open/.65F); }
    /** Lift clear of the lip before carrying the cap sideways past the neck. */
    public static float capHeight(float open) { return threadLift(open)+.10F*smooth((open-.65F)/.15F); }

    /** Scene.spoon is the independently carried cap in this scene. */
    public static Scene scene(float time, float retainedOpening) {
        Pose bottle = item(time), park = idle(true).helper();
        float open = Math.max(retainedOpening, opening(time));
        Pose at = bottle.anchor(0, CAP_Y+capHeight(open), 0);
        Pose attached = new Pose(at.x(),at.y(),at.z(),bottle.pitch(),bottle.yaw()+capTurn(open),bottle.roll());
        float leave = smooth((time-4.45F)/.95F);
        Pose carry = new Pose(-.30F,-.51F-.55F*leave,-.52F, 8,-55,-18);
        Pose cap = mix(attached, carry, detached(open));
        Pose grip = cap.anchor(-.025F, .018F, .018F);
        // The fingers loosen and return to a fresh grip between two 80-degree
        // turns; the cap itself retains its rotation and thread height.
        float regrip = window(time,.95F,1.01F,1.05F,1.10F)*(retainedOpening < .65F ? 1 : 0);
        Pose wrist = new Pose(grip.x()-.025F,grip.y()+regrip*.025F,grip.z()+.015F,
                -52, -capTurn(open)*.45F-35-50*regrip, -35);
        float reach = smooth((time-.35F)/.30F);
        Pose helper = mix(park, wrist, reach);
        return new Scene(bottle, helper, cap, open, reach, 0, 0, false);
    }

    public static Body body(float time, boolean right) {
        float side = right ? 1 : -1;
        float rise = smooth(time/.5F)*(1-smooth((time-4.3F)/1.1F));
        float sip = window(time,2.15F,2.8F,3.97F,4.3F);
        float work = window(time,.35F,.65F,1.5F,1.85F);
        float holdCap = smooth((time-1.45F)/.4F)*(1-smooth((time-4.45F)/.95F));
        float twist = capTurn(opening(time));
        float reset = window(time,.95F,1.01F,1.05F,1.10F);
        return new Body(new Arm((-1.0F-.75F*sip)*rise,side*.12F*rise,side*.16F*rise),
                new Arm(-1.32F*work-.75F*holdCap,-side*.28F*work,
                        -side*(.22F*work+.18F*holdCap+(twist/160F*.65F+.4F*reset)*work)));
    }
}
