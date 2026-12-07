package com.example.examplemod.compat.render;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.ByteOrder;

/** Native-order packet words in owned heap storage. No cursor, temporary views or
 * native allocations; GET/SET support the unaligned Oculus entity attributes. */
public final class PacketBytes {
    private static final VarHandle FLOATS = MethodHandles.byteArrayViewVarHandle(float[].class, ByteOrder.nativeOrder());
    private static final VarHandle INTS = MethodHandles.byteArrayViewVarHandle(int[].class, ByteOrder.nativeOrder());
    private static final VarHandle SHORTS = MethodHandles.byteArrayViewVarHandle(short[].class, ByteOrder.nativeOrder());

    private PacketBytes() { }
    public static float getFloat(byte[] data, int offset) { return (float) FLOATS.get(data, offset); }
    public static void putFloat(byte[] data, int offset, float value) { FLOATS.set(data, offset, value); }
    public static void putInt(byte[] data, int offset, int value) { INTS.set(data, offset, value); }
    public static void putShort(byte[] data, int offset, short value) { SHORTS.set(data, offset, value); }
}
