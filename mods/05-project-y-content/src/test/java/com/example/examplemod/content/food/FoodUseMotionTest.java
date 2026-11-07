package com.example.examplemod.content.food;

import com.example.examplemod.content.food.FoodUseMotion.Kind;
import com.example.examplemod.content.food.FoodUseMotion.Pose;
import com.example.examplemod.content.food.FoodUseMotion.Scene;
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
        kitchenContacts();
        syntheticContacts();
        interruptions();
        inertia();
        System.out.println("Food motion: own energy-drink item, audio-marked bites, spoon and drink contacts, "
                + "mirrored bounded paths, continuous opening/tool hand, tick-only cancellation/reuse, "
                + "frozen release geometry and damped turn reversals passed; no game started.");
    }

    private static void presentations() {
        // The energy can is Project Y's own item now; vanilla milk stays vanilla.
        require(FoodPresentation.ENERGY.itemId.toString().equals("examplemod:energy_drink"),
                "energy drink must be a separate examplemod item");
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
        require(FoodPresentation.TRAIL.motion == Kind.STEW && FoodPresentation.TRAIL.hasLid(),
                "trail breakfast uses the full can-opening scene");
        require(FoodPresentation.HEARTY.motion == Kind.PORRIDGE && FoodPresentation.HEARTY.usesSpoon()
                        && !FoodPresentation.HEARTY.hasLid(), "prepared stew is an open bowl with a spoon");
        require(FoodPresentation.CORN.hasLid() && FoodPresentation.CORN.usesSpoon()
                        && FoodPresentation.CORN.itemId.toString().equals("examplemod:canned_corn"),
                "canned corn is a Project Y tin opened and eaten like the stew");
        require(FoodPresentation.CHOCOLATE.usesBites() && !FoodPresentation.CHOCOLATE.hasLid()
                        && FoodPresentation.PROTEIN.usesBites() && !FoodPresentation.PROTEIN.hasLid(),
                "the two bars bite down from the top instead of opening a lid");
        var meals = com.example.examplemod.content.HideoutFoodContent.Meal.values();
        require(meals.length == 4, "kitchen provides four meals");
        java.util.Set<String> effects = new java.util.HashSet<>();
        for (var meal : meals) {
            require(effects.add(meal.effectId()), "each meal has its own effect identity");
            require(com.example.examplemod.content.HideoutFoodContent.Meal.byId(meal.id) == meal,
                    "server resolves the same meal ids as the menu");
            require(ids.contains("examplemod:"+meal.itemId), "each kitchen item has an authored presentation");
        }
        require(com.example.examplemod.content.HideoutFoodContent.Meal.byId("speed") == null,
                "unknown meal ids are rejected");
    }

    private static float duration(Kind kind) {
        return switch (kind) { case BREAD, CHOCOLATE -> 72; case SAUSAGE, PROTEIN -> 78; case ENERGY -> 82;
            case SYNTHETIC -> 108;
            case STEW, CORN -> 110; case PORRIDGE -> 90; case TEA -> 76; };
    }

    private static void kitchenContacts() {
        for (float contact : new float[]{.95F, 1.95F, 3.45F}) {
            Scene bowl = FoodUseMotion.scene(Kind.PORRIDGE, contact*20, 90, true, true);
            require(distance(FoodUseMotion.spoonBowl(bowl.spoon()),
                    new Pose(SPOON_X,SPOON_Y,SPOON_Z,0,0,0)) < .035F, "mess-tin spoon reaches mouth");
            require(distance(bowl.spoon().anchor(0,.14F,0), bowl.helper()) < .00001F,
                    "spoon remains in the helping hand at each mouth contact");
            Scene solo = FoodUseMotion.scene(Kind.PORRIDGE, contact*20, 90, true, false);
            require(distance(FoodUseMotion.stewRim(solo.item()), new Pose(MOUTH_X,MOUTH_Y,MOUTH_Z,0,0,0)) < .035F,
                    "occupied-hand meal brings near rim to the mouth");
        }
        for (float contact : new float[]{1.4F,1.64F,2.8F,3.04F}) {
            Scene tea = FoodUseMotion.scene(Kind.TEA, contact*20, 76, true, true);
            require(distance(tea.item().anchor(0,.17F,.125F),
                    new Pose(MOUTH_X,MOUTH_Y,MOUTH_Z,0,0,0)) < .00001F, "tea rim stays at lips through each sip");
            require(tea.open() == 0 && tea.utensil() == 0 && tea.help() == 0,
                    "cup has no imaginary lid, spoon or extra hand");
        }
    }

    private static void pathsAndContacts() {
        for (Kind kind : Kind.values()) for (boolean support : new boolean[]{false, true}) {
            // A screw-top bottle explicitly refuses use with an occupied helper hand.
            if (kind == Kind.SYNTHETIC && !support) continue;
            float duration = duration(kind);
            Scene previous = FoodUseMotion.scene(kind, 0, duration, true, support);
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
                boolean tinned = kind == Kind.STEW || kind == Kind.CORN;
                if (support && tinned && t*duration/20F >= 1.72F && t*duration/20F <= 5.15F) {
                    Pose grip = scene.spoon().anchor(0, .14F, 0);
                    require(distance(grip, scene.helper()) < .00001F, "spoon stays in the helping hand");
                }
                if (support && kind == Kind.PORRIDGE && scene.utensil() > .001F) {
                    require(distance(scene.spoon().anchor(0,.14F,0), scene.helper()) < .00001F,
                            "open-bowl spoon stays in the hand through draw, eating and stowing");
                }
                // Compare the pure anchor to the actual renderer's transform order independently.
                Vector3f point = new Vector3f(.065F, -.12F, .03F);
                Pose p = scene.item();
                new Matrix4f().translation(p.x(), p.y(), p.z()).rotateY((float)Math.toRadians(p.yaw()))
                        .rotateX((float)Math.toRadians(p.pitch())).rotateZ((float)Math.toRadians(p.roll()))
                        .scale(FoodUseMotion.SCALE).transformPosition(point);
                Pose anchor = p.anchor(.065F, -.12F, .03F);
                require(Math.abs(anchor.x()-point.x) + Math.abs(anchor.y()-point.y) + Math.abs(anchor.z()-point.z) < .00001F,
                        "holding wrist uses the exact item transform including rotation and scale");
                previous = scene;
            }
        }
    }

    private static void syntheticContacts() {
        require(SyntheticDrinkContent.SPEED_TICKS == 6000
                        && SyntheticDrinkContent.SPEED_AMPLIFIER == 0,
                "synthetic gives five minutes of Speed I, matching caffeine strength");
        require(FoodPresentation.SYNTHETIC.motion == Kind.SYNTHETIC
                && FoodPresentation.SYNTHETIC.hasLid() && FoodPresentation.SYNTHETIC.usesHelper(),
                "synthetic uses a distinct screw-cap scene");
        for (float sip : new float[]{2.8F,3.02F,3.75F,3.97F}) {
            Scene frame = FoodUseMotion.scene(Kind.SYNTHETIC,sip*20,108,true,true);
            require(distance(frame.item().anchor(0,SyntheticUseSequence.MOUTH_Y,.020F),
                    new Pose(MOUTH_X,MOUTH_Y,MOUTH_Z,0,0,0)) < .00001F,
                    "bottle neck reaches lips at every liquid contact");
            require(frame.open() == 1 && distance(frame.spoon(),frame.item()) > .3F,
                    "cap is fully detached before drinking");
        }
        for (float time=.65F;time<=1.45F;time+=.005F) {
            Scene frame = SyntheticUseSequence.scene(time,0);
            Pose seat = frame.item().anchor(0,SyntheticUseSequence.CAP_Y
                    +SyntheticUseSequence.threadLift(frame.open()),0);
            require(distance(seat,frame.spoon()) < .00001F,
                    "cap stays on the thread axis during both turns");
        }
        float last = 0;
        for (int i=0;i<=1080;i++) {
            Scene frame = SyntheticUseSequence.scene(i/200F,0);
            require(frame.open() >= last && frame.open() <= 1,"cap never reverses or reseals");
            last = frame.open();
            if (i/200F >= 1.85F) require(distance(frame.helper(),frame.spoon()) < .09F,
                    "removed cap remains in the carrying hand");
        }
        for (float time=1.45F;time<=1.85F;time+=.001F) {
            Scene frame = SyntheticUseSequence.scene(time,0);
            Pose p = frame.item(), cap = frame.spoon();
            Vector3f local = new Matrix4f().translation(p.x(),p.y(),p.z())
                    .rotateY((float)Math.toRadians(p.yaw())).rotateX((float)Math.toRadians(p.pitch()))
                    .rotateZ((float)Math.toRadians(p.roll())).scale(FoodUseMotion.SCALE).invert()
                    .transformPosition(new Vector3f(cap.x(),cap.y(),cap.z()));
            float radius = (float)Math.hypot(local.x,local.z);
            if (SyntheticUseSequence.detached(frame.open()) > 0) {
                require(local.y-.010F > SyntheticUseSequence.MOUTH_Y
                                || radius > (local.y < .19F ? .14F : .09F),
                        "cap clears the mouth before moving sideways past neck and shoulder");
            }
        }
        Scene reused = FoodUseMotion.scene(Kind.SYNTHETIC,0,108,true,true,1);
        require(reused.open() == 1,"rapid reuse does not conjure a sealed bottle");
    }

    private static void audioMarkers() {
        require(FoodUseMotion.bites(Kind.BREAD, 1.65F) == 0 && FoodUseMotion.bites(Kind.BREAD, 1.66F) == 1
                && FoodUseMotion.bites(Kind.BREAD, 2.21F) == 1 && FoodUseMotion.bites(Kind.BREAD, 2.22F) == 2,
                "bread bite models switch on the two crunchy onsets");
        require(FoodUseMotion.bites(Kind.SAUSAGE, 2.01F) == 0 && FoodUseMotion.bites(Kind.SAUSAGE, 2.02F) == 1
                && FoodUseMotion.bites(Kind.SAUSAGE, 3.44F) == 1 && FoodUseMotion.bites(Kind.SAUSAGE, 3.45F) == 2,
                "sausage bite models switch on the two eating clusters");
        require(FoodUseMotion.opening(Kind.STEW, .68F) == 0 && FoodUseMotion.opening(Kind.STEW, .80F) > .15F
                && FoodUseMotion.opening(Kind.STEW, 1.55F) > .999F, "stew tab pops, then the lid is peeled open");
        require(FoodUseMotion.opening(Kind.ENERGY, .58F) == 0 && FoodUseMotion.opening(Kind.ENERGY, .68F) > .15F
                && FoodUseMotion.opening(Kind.ENERGY, .98F) > .999F, "energy tab pops with the can crack");
        require(FoodUseMotion.opening(Kind.CORN, .68F) == 0 && FoodUseMotion.opening(Kind.CORN, .80F) > .15F
                && FoodUseMotion.opening(Kind.CORN, 1.55F) > .999F, "corn tin peels its lid on the same tin rhythm");
        require(FoodUseMotion.bites(Kind.CHOCOLATE, 1.65F) == 0 && FoodUseMotion.bites(Kind.CHOCOLATE, 1.66F) == 1
                && FoodUseMotion.bites(Kind.CHOCOLATE, 2.22F) == 2, "chocolate snaps on the bread onsets");
        require(FoodUseMotion.bites(Kind.PROTEIN, 2.01F) == 0 && FoodUseMotion.bites(Kind.PROTEIN, 2.02F) == 1
                && FoodUseMotion.bites(Kind.PROTEIN, 3.45F) == 2, "protein bar bites on the sausage onsets");

        for (int bites = 0; bites < 2; bites++) {
            Scene bread = FoodUseMotion.scene(Kind.BREAD, (bites == 0 ? 1.60F : 2.18F)*20F, 72, true, true);
            require(distance(FoodUseMotion.biteRim(Kind.BREAD, bread.item(), bites),
                    new Pose(MOUTH_X, MOUTH_Y, MOUTH_Z, 0, 0, 0)) < .035F, "bread reaches the mouth for each bite");
            Scene sausage = FoodUseMotion.scene(Kind.SAUSAGE, (bites == 0 ? 1.96F : 3.38F)*20F, 78, true, true);
            require(distance(FoodUseMotion.biteRim(Kind.SAUSAGE, sausage.item(), bites),
                    new Pose(MOUTH_X, MOUTH_Y, MOUTH_Z, 0, 0, 0)) < .035F, "sausage reaches the mouth for each bite");
            Scene chocolate = FoodUseMotion.scene(Kind.CHOCOLATE, (bites == 0 ? 1.60F : 2.18F)*20F, 72, true, true);
            require(distance(FoodUseMotion.biteRim(Kind.CHOCOLATE, chocolate.item(), bites),
                    new Pose(MOUTH_X, MOUTH_Y, MOUTH_Z, 0, 0, 0)) < .035F, "chocolate bar reaches the mouth for each bite");
            Scene protein = FoodUseMotion.scene(Kind.PROTEIN, (bites == 0 ? 1.96F : 3.38F)*20F, 78, true, true);
            require(distance(FoodUseMotion.biteRim(Kind.PROTEIN, protein.item(), bites),
                    new Pose(MOUTH_X, MOUTH_Y, MOUTH_Z, 0, 0, 0)) < .035F, "protein bar reaches the mouth for each bite");
        }
        for (float sip : new float[]{3.08F, 3.84F}) {
            for (boolean support : new boolean[]{false, true}) {
                Scene energy = FoodUseMotion.scene(Kind.ENERGY, sip*20F, 82, true, support);
                require(distance(FoodUseMotion.energySpout(energy.item()),
                        new Pose(MOUTH_X, MOUTH_Y, MOUTH_Z, 0, 0, 0)) < .035F,
                        "energy aperture reaches the mouth for each swallow");
            }
        }
        for (float mouth : new float[]{2.20F, 3.20F, 4.70F}) {
            Scene stew = FoodUseMotion.scene(Kind.STEW, mouth*20F, 110, true, true);
            require(distance(FoodUseMotion.spoonBowl(stew.spoon()),
                    new Pose(SPOON_X, SPOON_Y, SPOON_Z, 0, 0, 0)) < .035F, "spoon bowl reaches the mouth");
            Scene solo = FoodUseMotion.scene(Kind.STEW, mouth*20F, 110, true, false);
            require(distance(FoodUseMotion.stewRim(solo.item()),
                    new Pose(MOUTH_X, MOUTH_Y, MOUTH_Z, 0, 0, 0)) < .035F, "occupied-hand can reaches the mouth");
            Scene corn = FoodUseMotion.scene(Kind.CORN, mouth*20F, 110, true, true);
            require(distance(FoodUseMotion.spoonBowl(corn.spoon()),
                    new Pose(SPOON_X, SPOON_Y, SPOON_Z, 0, 0, 0)) < .035F, "corn tin spoons at the same mouth contacts");
            Scene cornSolo = FoodUseMotion.scene(Kind.CORN, mouth*20F, 110, true, false);
            require(distance(FoodUseMotion.stewRim(cornSolo.item()),
                    new Pose(MOUTH_X, MOUTH_Y, MOUTH_Z, 0, 0, 0)) < .035F, "occupied-hand corn tin reaches the mouth");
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
                require(!state.ownsHands() && state.sample(1).equals(FoodUseMotion.idle(true)),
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
        FoodUseAnimation state = new FoodUseAnimation(Kind.BREAD, 72, true);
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
