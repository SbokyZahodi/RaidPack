package com.projecty.earlyagent;

import java.lang.instrument.Instrumentation;

/** Entry point of the {@code project-y-early-agent} javaagent. Fail-open by design. */
public final class ProjectYPremain {
    private ProjectYPremain() {
    }

    public static void premain(String agentArgs, Instrumentation inst) {
        try {
            inst.addTransformer(new EarlyDisplayTransformer(), false);
        } catch (Throwable error) {
            System.err.println("[project-y-early] agent disabled: " + error);
        }
    }
}
