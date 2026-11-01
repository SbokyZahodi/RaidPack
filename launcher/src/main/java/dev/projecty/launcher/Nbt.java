package dev.projecty.launcher;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/** Bounded read-only NBT audit. Publishing never edits the accepted source or strips worldgen. */
final class Nbt {
    private Nbt() { }
    static void verifyCleanTemplate(Path file) throws IOException {
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(read(file)))) {
            if (in.readUnsignedByte() != 10) throw new IOException("level.dat: нет корневого compound"); in.readUTF();
            Map<String, Object> root = compound(in, 0);
            if (!(root.get("Data") instanceof Map<?, ?> data) || data.containsKey("Player")
                    || !(data.get("WorldGenSettings") instanceof Map<?, ?> worldgen) || !worldgen.containsKey("seed")
                    || !(worldgen.get("dimensions") instanceof Map<?, ?> dimensions) || !dimensions.containsKey("minecraft:overworld"))
                throw new IOException("Шаблон содержит Data.Player или не содержит worldgen/основное измерение. Подготовьте отдельную чистую копию; исходник не изменён");
        }
    }
    static void cleanCopy(Path source, Path target) throws IOException {
        byte[] raw = read(source);
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(raw));
             DataOutputStream out = new DataOutputStream(new GZIPOutputStream(Files.newOutputStream(target, StandardOpenOption.CREATE_NEW)))) {
            int type = in.readUnsignedByte(); if (type != 10) throw new IOException("Некорректный level.dat");
            out.writeByte(type); out.writeUTF(in.readUTF()); copyCompound(in, out, raw, false, true);
        }
        verifyCleanTemplate(target);
    }
    private static void copyCompound(DataInputStream in, DataOutputStream out, byte[] raw, boolean data, boolean root) throws IOException {
        int type;
        while ((type = in.readUnsignedByte()) != 0) {
            String name = in.readUTF();
            if (data && name.equals("Player")) { value(in, type, 0); continue; }
            out.writeByte(type); out.writeUTF(name);
            if (root && name.equals("Data") && type == 10) copyCompound(in, out, raw, true, false);
            else { int start = raw.length - in.available(); value(in, type, 0); out.write(raw, start, raw.length - in.available() - start); }
        }
        out.writeByte(0);
    }
    private static byte[] read(Path path) throws IOException {
        try (InputStream in = new GZIPInputStream(Files.newInputStream(path))) {
            byte[] data = in.readNBytes(32 * 1024 * 1024 + 1);
            if (data.length > 32 * 1024 * 1024) throw new IOException("level.dat слишком велик"); return data;
        }
    }
    private static Map<String, Object> compound(DataInputStream in, int depth) throws IOException {
        if (depth > 64) throw new IOException("Слишком глубокий NBT");
        Map<String, Object> entries = new HashMap<>(); int type;
        while ((type = in.readUnsignedByte()) != 0) {
            String name = in.readUTF(); if (entries.size() > 100000 || entries.containsKey(name)) throw new IOException("Некорректный NBT compound");
            entries.put(name, value(in, type, depth + 1));
        }
        return entries;
    }
    private static Object value(DataInputStream in, int type, int depth) throws IOException {
        if (depth > 64) throw new IOException("Слишком глубокий NBT");
        switch (type) {
            case 1: return in.readByte();
            case 2: return in.readShort();
            case 3: return in.readInt();
            case 4: return in.readLong();
            case 5: return in.readFloat();
            case 6: return in.readDouble();
            case 7: skip(in, length(in), 1); return Boolean.TRUE;
            case 8: return in.readUTF();
            case 9: { int child = in.readUnsignedByte(), length = length(in); if (length > 1000000) throw new IOException("NBT list limit"); for (int i = 0; i < length; i++) value(in, child, depth + 1); return Boolean.TRUE; }
            case 10: return compound(in, depth);
            case 11: skip(in, length(in), 4); return Boolean.TRUE;
            case 12: skip(in, length(in), 8); return Boolean.TRUE;
            default: throw new IOException("Неизвестный NBT tag");
        }
    }
    private static int length(DataInputStream in) throws IOException { int n = in.readInt(); if (n < 0 || n > 32 * 1024 * 1024) throw new IOException("NBT length limit"); return n; }
    private static void skip(DataInputStream in, int length, int size) throws IOException { long n = (long) length * size; if (n > 32 * 1024 * 1024) throw new IOException("NBT array limit"); in.skipNBytes(n); }
}
