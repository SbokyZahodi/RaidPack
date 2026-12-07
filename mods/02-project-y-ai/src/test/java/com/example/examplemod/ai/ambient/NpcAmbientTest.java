package com.example.examplemod.ai.ambient;

/** Offline behavior/clip invariants; this does not launch Minecraft or exercise in-game AI. */
public final class NpcAmbientTest {
    public static void main(String[] args) {
        check(!NpcAmbientRules.threatened(false, false, false, false, 200), "calm after recovery");
        check(NpcAmbientRules.threatened(true, false, false, false, 1000), "target interrupts rest");
        check(NpcAmbientRules.threatened(false, true, false, false, 1000), "noise interrupts rest");
        check(NpcAmbientRules.threatened(false, false, true, false, 1000), "alert keeps weapon ready");
        check(NpcAmbientRules.threatened(false, false, false, true, 1000), "blowout interrupts rest");
        check(NpcAmbientRules.threatened(false, false, false, false, 199), "recent damage interrupts rest");
        for (int choice = 0; choice < 100; choice++) {
            check(NpcAmbientRules.rest(choice, false) != NpcActivity.TALK, "no talking to empty space");
        }
        check(NpcAmbientRules.rest(2, true) == NpcActivity.TALK, "conversation with a companion");
        int low = 0, relaxed = 0;
        for (int personality = 0; personality < 100; personality++) {
            for (int period = 0; period < 4; period++) {
                NpcActivity activity = NpcAmbientRules.travel(personality, period * 360L + 20);
                if (activity == NpcActivity.LOW_READY) low++; else if (activity == NpcActivity.RELAXED) relaxed++;
                check(activity == NpcAmbientRules.travel(personality, period * 360L + 250), "stable travel pose");
            }
        }
        check(low == 100 && relaxed == 300, "weapon is mostly stowed, with cautious intervals");
        check(NpcAmbientRules.travel(Long.MIN_VALUE, 10) != null, "full UUID range");
        for (NpcActivity activity : NpcActivity.values()) {
            check(NpcActivity.fromId(activity.id) == activity, "stable wire ID");
            for (float time = 0; time < 1000; time += 7.5F) {
                NpcPose.Frame frame = NpcPose.sample(activity, Long.MIN_VALUE, time, time, .8F);
                check(Float.isFinite(frame.height()) && frame.height() >= 0 && frame.height() <= 8, "valid body height");
                for (float angle : frame.angles()) check(Float.isFinite(angle) && Math.abs(angle) < 3, "bounded joint rotation");
            }
        }
        NpcPose.Frame standing = NpcPose.sample(NpcActivity.RELAXED, 0, 0, 0, 0);
        NpcPose.Frame sitting = NpcPose.sample(NpcActivity.SIT, 0, 0, 0, 0);
        check(NpcPose.blend(standing, sitting, -1).height() == 0, "blend clamps start");
        check(NpcPose.blend(standing, sitting, 2).height() == 8, "blend clamps end");
        float previous = 0;
        for (int tick = 0; tick <= 10; tick++) {
            float height = NpcPose.blend(standing, sitting, tick / 10F).height();
            check(height >= previous && height - previous <= 1.2F, "smooth sit transition");
            previous = height;
        }
        float[] walkA = NpcPose.sample(NpcActivity.RELAXED, 0, 0, 1, .8F).angles();
        float[] walkB = NpcPose.sample(NpcActivity.RELAXED, 1, 0, 1, .8F).angles();
        check(walkA[6] != walkB[6] && walkA[12] != walkB[12], "individual arm swing and stride");
        float[] shamble = NpcPose.sample(NpcActivity.SHAMBLE, 0, 0, 1, .8F).angles();
        check(shamble[0] > .15F, "the infected lean forward");
        check(shamble[6] != walkA[6] && shamble[12] != walkA[12],
                "the shambling gait differs from a normal march");
        check(NpcActivity.SHAMBLE.stowed() && !NpcActivity.SHAMBLE.seated(),
                "the infected drag their weapon instead of holding it ready");
        checkShambleFootwork();
        for (NpcActivity activity : new NpcActivity[]{NpcActivity.STRETCH, NpcActivity.CHECK_GEAR,
                NpcActivity.TALK, NpcActivity.WARM_HANDS, NpcActivity.LIGHT_FIRE, NpcActivity.SEARCH}) {
            check(!java.util.Arrays.equals(NpcPose.sample(activity, 5, 0, 0, 0).angles(),
                    NpcPose.sample(activity, 5, 13, 0, 0).angles()), "animated activity " + activity);
        }
        System.out.println("NpcAmbientTest: threat priority, personality, wire IDs and smooth clips passed (offline)");
    }

    private static void checkShambleFootwork() {
        float cycle = NpcPose.SHAMBLE_CYCLE_BLOCKS;
        NpcPose.Frame first = NpcPose.shamble(0, 0, 0, 1);
        NpcPose.Frame support = NpcPose.shamble(0, 0, cycle * .1F, 1);
        check(Math.abs(footReach(first, 15) - footReach(support, 15) - cycle * 1.6F) < .001F,
                "support foot moves back exactly as far as the body advances");
        check(Math.abs(soleHeight(support, false)) < .001F, "support sole stays on the ground");

        NpcPose.Frame weakSwing = NpcPose.shamble(0, 0, cycle * .38F, 1);
        NpcPose.Frame strongSwing = NpcPose.shamble(0, 0, cycle * .80F, 1);
        check(soleHeight(weakSwing, true) > 0 && soleHeight(weakSwing, true) < .4F,
                "weak foot clears the ground by less than half a model pixel");
        check(soleHeight(strongSwing, false) > 1, "strong foot clears the ground to step forward");
        check(Math.abs(soleHeight(strongSwing, true)) < .001F, "opposite foot supports the longer step");

        NpcPose.Frame mirrored = NpcPose.shamble(1, 0, cycle * .38F, 1);
        check(weakSwing.hipShift() == -mirrored.hipShift() && weakSwing.angles()[12] == mirrored.angles()[15],
                "personality changes which leg drags");
        NpcPose.Frame idle = NpcPose.shamble(0, 0, cycle * .38F, 0);
        NpcPose.Frame idleLater = NpcPose.shamble(0, 30, cycle * .82F, 0);
        check(idle.angles()[12] == idleLater.angles()[12] && idle.angles()[15] == idleLater.angles()[15]
                        && Math.abs(soleHeight(idle, true)) < .001F && Math.abs(soleHeight(idle, false)) < .001F,
                "stopped footwork ignores time and stride phase");
        NpcPose.Frame seam = NpcPose.shamble(0, 0, cycle - .00001F, 1);
        check(Math.abs(footReach(seam, 15) - footReach(first, 15)) < .001F,
                "the planted trajectory wraps continuously");
    }

    private static double footReach(NpcPose.Frame frame, int leg) {
        return -NpcPose.LEG_LENGTH * Math.sin(frame.angles()[leg]);
    }

    private static double soleHeight(NpcPose.Frame frame, boolean right) {
        int leg = right ? 12 : 15;
        float pitch = frame.angles()[leg], roll = frame.angles()[leg + 2];
        float offset = right ? frame.rightLegOffset() : frame.leftLegOffset();
        double bottom = NpcPose.LEG_LENGTH * Math.cos(pitch) * Math.cos(roll);
        double corner = 2 * (Math.abs(Math.sin(roll)) + Math.abs(Math.sin(pitch) * Math.cos(roll)));
        return NpcPose.LEG_LENGTH - bottom - corner - frame.height() - offset;
    }
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
