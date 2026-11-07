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
        for (NpcActivity activity : new NpcActivity[]{NpcActivity.STRETCH, NpcActivity.CHECK_GEAR,
                NpcActivity.TALK, NpcActivity.WARM_HANDS, NpcActivity.LIGHT_FIRE, NpcActivity.SEARCH}) {
            check(!java.util.Arrays.equals(NpcPose.sample(activity, 5, 0, 0, 0).angles(),
                    NpcPose.sample(activity, 5, 13, 0, 0).angles()), "animated activity " + activity);
        }
        System.out.println("NpcAmbientTest: threat priority, personality, wire IDs and smooth clips passed (offline)");
    }
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
