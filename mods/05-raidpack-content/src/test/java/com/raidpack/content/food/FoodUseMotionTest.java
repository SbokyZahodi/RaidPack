package com.raidpack.content.food;

import com.raidpack.content.food.FoodUseMotion.Kind;
import com.raidpack.content.food.FoodUseMotion.Pose;
import com.raidpack.content.food.FoodUseMotion.Scene;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Offline kinematics only: no Minecraft, world, renderer, audio or GL context is started. */
public final class FoodUseMotionTest {
    private static final float MOUTH_X = .07F, MOUTH_Y = -.14F, MOUTH_Z = -.16F;
    private static final float SPOON_X = .04F, SPOON_Y = -.135F, SPOON_Z = -.22F;

    public static void main(String[] args) {
        presentations();
        pathsAndContacts();
        audioMarkers();
        interruptions();
        inertia();
        System.out.println("Food motion: own energy-drink item, per-food grips, audio-marked bites, "
                + "upright spoon carry, progressive stew depletion, 3-sip energy drink, "
                + "mirrored bounded paths, continuous opening/tool hand, tick-only cancellation/reuse, "
                + "frozen release geometry and damped turn reversals passed; no game started.");
    }

    private static void presentations() {
        // The energy can is Project Y's own item now; vanilla milk stays vanilla.
        require(FoodPresentation.ENERGY.itemId.toString().equals("raidpack:energy_drink"),
                "energy drink must be a separate raidpack item");
        require(!FoodPresentation.ENERGY.itemId.getNamespace().equals("minecraft"),
                "energy drink must not reuse a vanilla item id");
        require(FoodPresentation.BREAD.itemId.toString().equals("minecraft:bread")
                        && FoodPresentation.STEW.itemId.toString().equals("minecraft:cooked_beef")
                        && FoodPresentation.SAUSAGE.itemId.toString().equals("minecraft:golden_carrot"),
                "resource-pack foods keep their vanilla ids");
        java.util.Set<String> ids = new java.util.HashSet<>();
        for (FoodPresentation food : FoodPresentation.values()) {
            require(ids.add(food.itemId.toString()),
                    "food presentation ids must be unique: " + food.itemId);
            require(food.ticks > 0, "presentation must have a positive use duration: " + food);
        }
        require(ids.size() == 4, "Project Y presents exactly four foods");
        for (FoodPresentation food : FoodPresentation.values()) {
            require(FoodPresentation.byId(food.itemId) == food, "kitchen resolves the menu's item IDs");
        }
        require(FoodPresentation.byId(new ResourceLocation("raidpack:berry_tea")) == null,
                "the kitchen rejects removed foods");
    }

    private static float duration(Kind kind) {
        return FoodPresentation.valueOf(kind.name()).ticks;
    }

    private static void pathsAndContacts() {
        for (Kind kind : Kind.values()) for (boolean support : new boolean[]{false, true}) {
            float duration = duration(kind);
            Scene previous = FoodUseMotion.scene(kind, 0, duration, true, support);
            require(poseError(previous.item(), FoodUseMotion.idle(kind, true).item()) < .0001F,
                    "each food starts smoothly from its own idle posture: " + kind);
            for (int i = 0; i <= 2000; i++) {
                float t = i/2000F;
                Scene scene = FoodUseMotion.scene(kind, t*duration, duration, true, support);
                Scene left = FoodUseMotion.scene(kind, t*duration, duration, false, support);
                mirror(scene.item(), left.item());
                mirror(scene.helper(), left.helper());
                require(scene.item().z() < -.28F && scene.item().z() > -1 && Math.abs(scene.item().x()) < .5F,
                        "item origin stays in front of camera and inside a restrained working area");
                require(distance(scene.item(), previous.item()) < .015F, "no item teleport between phases");
                require(distance(scene.helper(), previous.helper()) < .05F, "tool hand never jumps to the next contact");
                require(scene.open() >= 0 && scene.open() <= 1, "lid cannot pass its mechanical stops");
                if (!support) require(scene.help() == 0 && scene.utensil() == 0, "occupied hand keeps its own item");
                if (support && FoodUseMotion.holdsLid(kind, t*duration/20F)) {
                    Pose contact = FoodUseMotion.openingContact(scene.item(), kind, scene.open());
                    require(poseError(scene.helper(), contact) < .00001F, "opener stays on the moving lid");
                }
                boolean tinned = kind == Kind.STEW;
                if (support && tinned && t*duration/20F >= 1.72F && t*duration/20F <= 5.15F) {
                    Pose grip = scene.spoon().anchor(0, .14F, 0);
                    require(distance(grip, scene.helper()) < .00001F, "spoon stays in the helping hand");
                }
                // Compare the per-food grip anchor to the actual renderer's transform order independently.
                Pose localGrip = FoodUseMotion.holdingGripLocal(kind, true);
                Vector3f point = new Vector3f(localGrip.x(), localGrip.y(), localGrip.z());
                Pose p = scene.item();
                new Matrix4f().translation(p.x(), p.y(), p.z()).rotateY((float)Math.toRadians(p.yaw()))
                        .rotateX((float)Math.toRadians(p.pitch())).rotateZ((float)Math.toRadians(p.roll()))
                        .scale(FoodUseMotion.SCALE).transformPosition(point);
                Pose anchor = FoodUseMotion.holdingWrist(kind, p, true);
                require(Math.abs(anchor.x()-point.x) + Math.abs(anchor.y()-point.y) + Math.abs(anchor.z()-point.z) < .00001F,
                        "holding wrist uses the exact item transform including rotation and scale");
                previous = scene;
            }
        }
    }

    private static void audioMarkers() {
        require(FoodUseMotion.bites(Kind.BREAD, 1.85F) == 0 && FoodUseMotion.bites(Kind.BREAD, 1.86F) == 1
                && FoodUseMotion.bites(Kind.BREAD, 3.17F) == 1 && FoodUseMotion.bites(Kind.BREAD, 3.18F) == 2,
                "bread bite models switch just after each mouth contact");
        require(FoodUseMotion.bites(Kind.SAUSAGE, 2.01F) == 0 && FoodUseMotion.bites(Kind.SAUSAGE, 2.02F) == 1
                && FoodUseMotion.bites(Kind.SAUSAGE, 3.44F) == 1 && FoodUseMotion.bites(Kind.SAUSAGE, 3.45F) == 2,
                "sausage bite models switch on the two eating clusters");
        require(FoodUseMotion.bites(Kind.STEW, 2.00F) == 0 && FoodUseMotion.bites(Kind.STEW, 2.05F) == 1
                && FoodUseMotion.bites(Kind.STEW, 3.00F) == 1 && FoodUseMotion.bites(Kind.STEW, 3.08F) == 2,
                "stew contents deplete progressively after scoop 1 and scoop 2");
        require(FoodUseMotion.opening(Kind.STEW, .68F) == 0 && FoodUseMotion.opening(Kind.STEW, .80F) > .15F
                && FoodUseMotion.opening(Kind.STEW, 1.55F) > .999F, "stew tab pops, then the lid is peeled open");
        require(FoodUseMotion.opening(Kind.ENERGY, .58F) == 0 && FoodUseMotion.opening(Kind.ENERGY, .68F) > .15F
                && FoodUseMotion.opening(Kind.ENERGY, .98F) > .999F, "energy tab pops with the can crack");

        // Sausage stays purely one-handed (two bites, no unwrap step)
        require(FoodUseMotion.scene(Kind.SAUSAGE, .55F * 20F, 78, true, true).help() == 0,
                "sausage stays one-handed without an unwrap helper hand");

        Scene breadChewing = FoodUseMotion.scene(Kind.BREAD, 2.50F*20F, 72, true, true);
        for (int bites = 0; bites < 2; bites++) {
            Scene bread = FoodUseMotion.scene(Kind.BREAD, (bites == 0 ? 1.81F : 3.12F)*20F, 72, true, true);
            require(distance(FoodUseMotion.biteRim(Kind.BREAD, bread.item(), bites),
                    new Pose(MOUTH_X, MOUTH_Y, MOUTH_Z, 0, 0, 0)) < .035F, "bread reaches the mouth for each bite");
            require(breadChewing.item().z() < bread.item().z() - .07F
                    && breadChewing.item().y() < bread.item().y() - .06F,
                    "bread withdraws toward the chest between contacts");
            Scene sausage = FoodUseMotion.scene(Kind.SAUSAGE, (bites == 0 ? 1.96F : 3.38F)*20F, 78, true, true);
            require(distance(FoodUseMotion.biteRim(Kind.SAUSAGE, sausage.item(), bites),
                    new Pose(MOUTH_X, MOUTH_Y, MOUTH_Z, 0, 0, 0)) < .035F, "sausage reaches the mouth for each bite");
        }
        for (float sip : new float[]{1.96F, 3.08F, 3.84F}) {
            for (boolean support : new boolean[]{false, true}) {
                Scene energy = FoodUseMotion.scene(Kind.ENERGY, sip*20F, 82, true, support);
                require(distance(FoodUseMotion.energySpout(energy.item()),
                        new Pose(MOUTH_X, MOUTH_Y, MOUTH_Z, 0, 0, 0)) < .035F,
                        "energy aperture reaches the mouth for each swallow at " + sip);
            }
        }
        for (float mouth : new float[]{2.20F, 3.20F, 4.70F}) {
            Scene stew = FoodUseMotion.scene(Kind.STEW, mouth*20F, 110, true, true);
            require(distance(FoodUseMotion.spoonBowl(stew.spoon()),
                    new Pose(SPOON_X, SPOON_Y, SPOON_Z, 0, 0, 0)) < .035F, "spoon bowl reaches the mouth");
            // Verify spoon bowl concave face (+Z) stays upright (+Y in camera space) so meat sits on top
            Pose sp = stew.spoon();
            Vector3f bowlUp = new Vector3f(0, 0, 1);
            new Matrix4f().rotateY((float)Math.toRadians(sp.yaw()))
                    .rotateX((float)Math.toRadians(sp.pitch()))
                    .rotateZ((float)Math.toRadians(sp.roll()))
                    .transformDirection(bowlUp);
            require(bowlUp.y > .85F, "spoon bowl carries stew upright toward the mouth: upY=" + bowlUp.y);
            Scene solo = FoodUseMotion.scene(Kind.STEW, mouth*20F, 110, true, false);
            require(distance(FoodUseMotion.stewRim(solo.item()),
                    new Pose(MOUTH_X, MOUTH_Y, MOUTH_Z, 0, 0, 0)) < .035F, "occupied-hand can reaches the mouth");
        }
    }

    private static void interruptions() {
        for (Kind kind : Kind.values()) for (boolean support : new boolean[]{true, false}) {
            int duration = (int)duration(kind);
            for (int stop : new int[]{1, 8, duration/5, duration/3, duration/2, duration*3/4, duration-1}) {
                FoodUseAnimation state = new FoodUseAnimation(kind, duration, true);
                for (int tick = 0; tick <= stop; tick++) state.tick(true, tick, support, 0, 0);
                Scene before = state.sample(1);
                Pose speed = before.item().subtract(state.sample(.999F).item()).scale(1000);
                state.tick(false, 0, support, 0, 0);
                require(poseError(before.item(), state.sample(0).item()) < .0001F, "release starts at current pose");
                Pose incoming = state.sample(.001F).item().subtract(state.sample(0).item()).scale(1000);
                require(poseError(speed, incoming) < .16F, "release retains incoming velocity");
                for (int tail = 1; tail < FoodUseMotion.RETURN_TICKS; tail++) {
                    float lid = before.open();
                    require(state.sample(.5F).bites() == before.bites() && state.sample(.5F).open() == lid,
                            "lid and bites do not reset while leaving view");
                    state.tick(false, 0, support, 0, 0);
                }
                before = state.sample(1);
                speed = before.item().subtract(state.sample(.999F).item()).scale(1000);
                state.tick(true, 0, support, 0, 0);
                require(poseError(before.item(), state.sample(0).item()) < .0001F, "reuse during withdrawal preserves pose");
                incoming = state.sample(.001F).item().subtract(state.sample(0).item()).scale(1000);
                require(poseError(speed, incoming) < .20F, "reuse during withdrawal preserves velocity");
                Scene sampled = state.sample(.4F);
                for (int render = 0; render < 1000; render++) require(state.sample(.4F).equals(sampled),
                        "extra render passes and paused sampling cannot advance animation");
                for (int tick = 1; tick <= duration; tick++) state.tick(true, tick, support, 0, 0);
                for (int tick = 0; tick < 20; tick++) state.tick(false, 0, support, 0, 0);
                require(!state.ownsHands() && state.sample(1).equals(FoodUseMotion.idle(kind, true))
                                && state.sample(1).open() == 0 && state.sample(1).bites() == 0,
                        "finished action releases ownership and restores a whole item after stowing");
            }
        }
        // Restart before the outgoing scene reaches the screen edge: its geometry must not heal in view.
        for (Kind kind : Kind.values()) {
            FoodUseAnimation state = new FoodUseAnimation(kind, duration(kind), true);
            for (int tick = 0; tick < duration(kind)*.8F; tick++) state.tick(true, tick, true, 0, 0);
            state.tick(false, 0, true, 0, 0);
            Scene outgoing = state.sample(1);
            state.tick(true, 0, true, 0, 0);
            require(state.sample(0).bites() == outgoing.bites() && state.sample(0).open() >= outgoing.open()-.00001F,
                    "rapid reuse keeps the previous bite/lid geometry in view");
            for (int tick = 1; tick <= 20; tick++) {
                state.tick(true, tick, true, 0, 0);
                require(state.sample(1).bites() >= outgoing.bites() && state.sample(1).open() >= outgoing.open()-.00001F,
                        "an already-open can does not close and reopen during reuse");
            }
        }
    }

    private static void inertia() {
        for (Kind kind : Kind.values()) {
            FoodUseAnimation state = new FoodUseAnimation(kind, duration(kind), true);
            Pose previous = state.lag(1, .65F);
            for (int tick = 0; tick < 100; tick++) {
                state.tick(false, 0, false, tick < 40 ? 12 : tick < 60 ? -12 : 0, 10);
                require(poseError(previous, state.lag(0, .65F)) < .00001F, "turn reversal keeps prior pose");
                Pose current = state.lag(1, .65F);
                require(Math.abs(current.yaw()) < 2 && Math.abs(current.x()) < .02F, "turn lag stays restrained");
                previous = current;
            }
            require(Math.abs(previous.yaw()) < .001F, "turn inertia settles without oscillating");
        }
    }

    private static void mirror(Pose right, Pose left) {
        require(Math.abs(right.x()+left.x()) < .00001F && Math.abs(right.y()-left.y()) < .00001F
                && Math.abs(right.z()-left.z()) < .00001F && Math.abs(right.pitch()-left.pitch()) < .00001F
                && Math.abs(right.yaw()+left.yaw()) < .00001F && Math.abs(right.roll()+left.roll()) < .00001F,
                "left hand mirrors position and rotation without negative geometry scale");
    }

    private static float distance(Pose a, Pose b) {
        return (float)Math.sqrt(Math.pow(a.x()-b.x(), 2)+Math.pow(a.y()-b.y(), 2)+Math.pow(a.z()-b.z(), 2));
    }
    private static float poseError(Pose a, Pose b) {
        return distance(a,b)+Math.abs(a.pitch()-b.pitch())+Math.abs(a.yaw()-b.yaw())+Math.abs(a.roll()-b.roll());
    }
    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
