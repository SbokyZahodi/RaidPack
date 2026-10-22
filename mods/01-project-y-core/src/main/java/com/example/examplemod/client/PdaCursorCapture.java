package com.example.examplemod.client;

import org.lwjgl.glfw.GLFW;

/** Owns only the native cursor mode. Minecraft's gameplay mouse grab stays released. */
final class PdaCursorCapture implements AutoCloseable {
    private long window;
    private int previousMode;

    boolean active() { return window != 0; }

    /** @return true when native coordinates need a fresh relative-motion baseline. */
    boolean acquire(long handle) {
        if (window == handle && active()) {
            if (GLFW.glfwGetInputMode(handle, GLFW.GLFW_CURSOR) == GLFW.GLFW_CURSOR_DISABLED) return false;
            GLFW.glfwSetInputMode(handle, GLFW.GLFW_CURSOR, GLFW.GLFW_CURSOR_DISABLED);
            return true;
        }
        close();
        if (handle == 0) return false;
        previousMode = GLFW.glfwGetInputMode(handle, GLFW.GLFW_CURSOR);
        window = handle;
        // GLFW provides an unlimited virtual position through the existing
        // mouse callbacks; don't recenter it or replace Minecraft's callbacks.
        GLFW.glfwSetInputMode(handle, GLFW.GLFW_CURSOR, GLFW.GLFW_CURSOR_DISABLED);
        return true;
    }

    @Override public void close() {
        if (!active()) return;
        long handle = window;
        window = 0;
        // A different owner may already have restored its own cursor mode.
        if (GLFW.glfwGetInputMode(handle, GLFW.GLFW_CURSOR) == GLFW.GLFW_CURSOR_DISABLED) {
            GLFW.glfwSetInputMode(handle, GLFW.GLFW_CURSOR, previousMode);
        }
    }
}
