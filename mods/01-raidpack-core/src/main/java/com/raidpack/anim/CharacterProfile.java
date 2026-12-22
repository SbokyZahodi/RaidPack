package com.raidpack.anim;

/**
 * Physical locomotion profile shared across the Player and all humanoid NPCs.
 * Allows Stalker, Heavy Exo, Wounded/Limp, and Cautious characters to run on
 * the exact same biomechanical solver without duplicate rigs.
 */
public record CharacterProfile(
        String id,
        double walkSpeed,
        double jogSpeed,
        double sprintSpeed,
        double crouchSpeed,
        double strideScale,
        double pelvisDropBase,
        double armSwingScale,
        double spineLeanScale,
        double hipSwayScale,
        double massInertia,
        double breathDepth,
        double breathRate,
        double asymmetry,
        double crouchBias,
        double slouchPitch) {

    /** Exact 1:1 match to anim-studio Polygon CHARACTER_PROFILES.stalker. */
    public static final CharacterProfile STALKER = new CharacterProfile(
            "stalker", 1.55, 3.25, 5.55, 1.05,
            1.00, 0.001, 1.00, 1.00, 1.00,
            1.00, 1.00, 0.27, 0.00, 0.00, 0.03);

    /**
     * Player profile sharing 100% identical biomechanics to Polygon STALKER;
     * {@code HumanoidLocomotion} maps Minecraft world speeds (4.32 walk / 5.61 sprint / 1.30 crouch)
     * 1:1 onto Polygon's reference speed spectrum (1.55 walk / 3.25 jog / 1.05 crouch).
     */
    public static final CharacterProfile PLAYER_STALKER = new CharacterProfile(
            "player_stalker", 1.55, 3.25, 5.55, 1.05,
            1.00, 0.001, 1.00, 1.00, 1.00,
            1.00, 1.00, 0.27, 0.00, 0.00, 0.03);

    /** Player heavy-armor profile sharing 100% identical biomechanics to Polygon HEAVY (Bulat / Exo). */
    public static final CharacterProfile PLAYER_HEAVY = new CharacterProfile(
            "player_heavy", 1.32, 2.75, 4.35, 0.90,
            0.87, 0.001, 0.82, 1.18, 1.25,
            1.55, 1.25, 0.30, 0.00, 0.00, 0.065);

    public static final CharacterProfile HEAVY = new CharacterProfile(
            "heavy", 1.32, 2.75, 4.35, 0.90,
            0.87, 0.001, 0.82, 1.18, 1.25,
            1.55, 1.25, 0.30, 0.00, 0.00, 0.065);

    public static final CharacterProfile WOUNDED = new CharacterProfile(
            "wounded", 1.15, 2.25, 3.15, 0.82,
            0.82, 0.012, 0.72, 1.10, 1.38,
            1.25, 1.75, 0.42, 0.75, 0.015, 0.14);

    public static final CharacterProfile CAUTIOUS = new CharacterProfile(
            "cautious", 1.25, 2.85, 4.95, 0.95,
            0.91, 0.012, 0.65, 1.12, 0.78,
            0.90, 0.85, 0.25, 0.00, 0.025, 0.11);
}
