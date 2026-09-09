package com.example.examplemod.infection;

/** The four contamination channels planned for the Project Y field model. */
public enum InfectionType {
    BIO("bio"),
    THERMAL("thermal"),
    RADIATION("radiation"),
    PSI("psi");

    private final String id;

    InfectionType(String id) {
        this.id = id;
    }

    public String id() {
        return id;
    }
}
