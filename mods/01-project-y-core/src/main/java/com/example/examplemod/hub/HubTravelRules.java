package com.example.examplemod.hub;

/** Security policy kept independent of the live raid/world implementation. */
public final class HubTravelRules {
    // Temporarily hide new visits; existing visitors must still be able to return.
    public static final boolean VISITS_ENABLED = false;
    private HubTravelRules() { }
    public static String error(boolean raid, boolean deploying, boolean returning,
                               boolean visit, boolean hub, boolean base) {
        if (raid || deploying || returning) return "hub.examplemod.raid";
        return visit || hub || base ? "" : "hub.examplemod.from_base";
    }
}
