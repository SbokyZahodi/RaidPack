package com.projecty.earlyagent;

import java.io.File;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.net.URL;
import java.net.URLClassLoader;
import java.security.ProtectionDomain;

/**
 * Entry point of the {@code project-y-early-agent} javaagent. Fail-open by design.
 *
 * <p>A {@code -javaagent} jar sits on the system classpath, so any class it
 * touches directly lands in the application classloader's unnamed module.
 * The agent bundles ASM, and Prism starts the game through ForgeWrapper,
 * which defines ASM as a JPMS module at bootstrap: if
 * {@code org.objectweb.asm} is already in the unnamed module, the launch
 * dies with {@code IllegalStateException: Package org/objectweb/asm ... is
 * already in the unnamed module}. To avoid that, the transformer (the only
 * ASM user) is loaded in an isolated child loader with a {@code null}
 * parent, purely by name through reflection. This class itself must keep
 * zero direct references to ASM or to the transformer, otherwise the
 * application loader pulls them in and the conflict returns.</p>
 */
public final class ProjectYPremain {
    private static final String TRANSFORMER = "com.projecty.earlyagent.EarlyDisplayTransformer";

    /**
     * Kept reachable: letting the loader go would risk lazy ASM lookups
     * failing mid-transform when RenderElement is being defined.
     */
    private static volatile ClassLoader isolatedLoader;

    private ProjectYPremain() {
    }

    public static void premain(String agentArgs, Instrumentation inst) {
        try {
            isolatedLoader = isolatedLoaderForOwnJar();
            System.setProperty("projecty.early.agent.path",
                    new File(ProjectYPremain.class.getProtectionDomain().getCodeSource().getLocation().toURI())
                            .getAbsolutePath());
            Class<?> transformerClass = Class.forName(TRANSFORMER, true, isolatedLoader);
            Object transformer = transformerClass.getDeclaredConstructor().newInstance();
            inst.addTransformer((ClassFileTransformer) transformer, false);
            System.setProperty("projecty.early.applied", "true");
        } catch (Throwable error) {
            System.err.println("[project-y-early] agent disabled: " + error);
        }
    }

    private static ClassLoader isolatedLoaderForOwnJar() throws Exception {
        ProtectionDomain domain = ProjectYPremain.class.getProtectionDomain();
        URL location = domain.getCodeSource().getLocation();
        File jar;
        try {
            jar = new File(location.toURI());
        } catch (IllegalArgumentException notFile) {
            jar = null;
        }
        URL[] urls = jar != null && jar.isFile()
                ? new URL[] { jar.toURI().toURL() }
                : new URL[] { location };
        // Null parent: the transformer and its bundled ASM resolve inside
        // this loader only; JDK types still come from the bootstrap loader.
        return new URLClassLoader(urls, null);
    }
}
