package com.example.examplemod.infection;

/** Small framework-free regression check for the contamination arithmetic. */
public final class InfectionLevelsTest {
    private InfectionLevelsTest() {
    }

    public static void main(String[] args) {
        InfectionLevels levels = InfectionLevels.zero()
                .add(InfectionType.RADIATION, 12)
                .add(InfectionType.RADIATION, 200)
                .add(InfectionType.BIO, -1);
        if (levels.radiation() != InfectionLevels.MAX_VALUE || levels.bio() != 0) {
            throw new AssertionError("infection levels did not clamp or route correctly");
        }
        InfectionLevels cured = InfectionLevels.zero()
                .add(InfectionType.RADIATION, 50)
                .reduce(InfectionType.RADIATION, 20);
        if (cured.radiation() != 30) {
            throw new AssertionError("radiation reduce did not subtract correctly");
        }
        InfectionLevels floored = InfectionLevels.zero()
                .add(InfectionType.RADIATION, 10)
                .reduce(InfectionType.RADIATION, 20);
        if (floored.radiation() != 0) {
            throw new AssertionError("radiation reduce did not floor at zero");
        }
        InfectionLevels untouched = InfectionLevels.zero()
                .add(InfectionType.BIO, 40)
                .reduce(InfectionType.RADIATION, 20);
        if (untouched.bio() != 40 || untouched.radiation() != 0) {
            throw new AssertionError("reduce leaked into another channel");
        }
    }
}
