package org.lwjgl.opengl;

import java.nio.ByteBuffer;

/** Compile-only signatures of the LWJGL API already available to Forge's early module. */
public class GL32C {
    public static final int GL_TEXTURE_2D = 3553, GL_TEXTURE0 = 33984;
    public static final int GL_ACTIVE_TEXTURE = 34016, GL_TEXTURE_BINDING_2D = 32873;
    public static final int GL_UNPACK_ALIGNMENT = 3317, GL_RGBA = 6408, GL_UNSIGNED_BYTE = 5121;
    public static final int GL_TEXTURE_MIN_FILTER = 10241, GL_TEXTURE_MAG_FILTER = 10240;
    public static final int GL_LINEAR = 9729, GL_TEXTURE_WRAP_S = 10242, GL_TEXTURE_WRAP_T = 10243;
    public static final int GL_CLAMP_TO_EDGE = 33071;
    public static int glGenTextures() { throw new UnsupportedOperationException("compile-only stub"); }
    public static int glGetInteger(int name) { throw new UnsupportedOperationException("compile-only stub"); }
    public static void glActiveTexture(int unit) { throw new UnsupportedOperationException("compile-only stub"); }
    public static void glBindTexture(int target, int texture) { throw new UnsupportedOperationException("compile-only stub"); }
    public static void glPixelStorei(int name, int value) { throw new UnsupportedOperationException("compile-only stub"); }
    public static void glTexParameteri(int target, int name, int value) { throw new UnsupportedOperationException("compile-only stub"); }
    public static void glTexImage2D(int target, int level, int internalFormat, int width,
            int height, int border, int format, int type, ByteBuffer pixels) {
        throw new UnsupportedOperationException("compile-only stub");
    }
    public static void glDeleteTextures(int texture) { throw new UnsupportedOperationException("compile-only stub"); }
}
