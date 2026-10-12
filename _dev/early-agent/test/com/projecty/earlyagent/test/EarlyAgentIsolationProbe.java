package com.projecty.earlyagent.test;

/**
 * Regression probe for the ForgeWrapper module conflict.
 *
 * <p>Run in a JVM started with {@code -javaagent:project-y-early-agent.jar}
 * (wired by the {@code earlyAgentIsolationTest} Gradle task). It proves two
 * things: the agent's {@code premain} actually ran, and the bundled ASM
 * stayed out of the application classloader's unnamed module. If ASM leaks
 * there, ForgeWrapper cannot define its {@code org.objectweb.asm} JPMS
 * module at bootstrap and the game exits with code 2 before any window
 * appears.</p>
 */
public final class EarlyAgentIsolationProbe {
    private EarlyAgentIsolationProbe() {
    }

    public static void main(String[] args) {
        if (!"true".equals(System.getProperty("projecty.early.applied"))) {
            throw new IllegalStateException(
                    "SELF-TEST FAILED: premain did not run; the JVM needs -javaagent");
        }
        // Query the system (application) loader explicitly: the probe's own
        // loader would delegate the same way, but being explicit documents
        // which namespace must stay clean. getDefinedPackage reports whether
        // the package was actually defined there without loading anything
        // (a Class.forName check would defeat itself: merely finding the
        // class inside the agent jar would load it).
        ClassLoader appLoader = ClassLoader.getSystemClassLoader();
        if (appLoader.getDefinedPackage("org.objectweb.asm") != null) {
            throw new IllegalStateException(
                    "SELF-TEST FAILED: org.objectweb.asm leaked into the application class loader");
        }
        if (appLoader.getDefinedPackage("net.minecraftforge.fml.earlydisplay") != null
                || appLoader.getDefinedPackage("net.minecraftforge.fml.loading.progress") != null) {
            throw new IllegalStateException("SELF-TEST FAILED: Forge stubs leaked into the application loader");
        }
        System.out.println(
                "[early-agent-test] OK: agent isolated, ASM stays out of the app loader");
    }
}
