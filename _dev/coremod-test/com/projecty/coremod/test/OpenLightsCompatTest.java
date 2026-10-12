package com.projecty.coremod.test;

import com.electronwill.nightconfig.toml.TomlParser;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipFile;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.*;

/** Installed binary compatibility, real profile parser and emitter transforms; no Minecraft loader. */
public final class OpenLightsCompatTest {
    private static final String OPEN = "com/cappleapple/openlights/";
    private static final String TACZ = "com/tacz/guns/";
    private static final Map<String, ClassNode> API = new HashMap<>();

    /** Exact Vec3 constructor/field fixture for profile colors; contains no world or rendering logic. */
    public static final class Color {
        public final double f_82479_, f_82480_, f_82481_;
        public Color(double r, double g, double b) { f_82479_ = r; f_82480_ = g; f_82481_ = b; }
    }

    public static void main(String[] args) throws Exception {
        try (var tacz = new ZipFile(args[0]); var open = new ZipFile(args[1]); var addon = new ZipFile(args[2])) {
            loadApi(tacz); loadApi(open);
            int references = 0;
            for (var entries = addon.entries(); entries.hasMoreElements();) {
                var entry = entries.nextElement();
                if (!entry.getName().endsWith(".class")) continue;
                ClassNode node = new ClassNode();
                new ClassReader(addon.getInputStream(entry).readAllBytes()).accept(node, 0);
                for (var method : node.methods) for (var instruction : method.instructions) {
                    if (instruction instanceof MethodInsnNode call && external(call.owner)) {
                        var target = method(call.owner, call.name, call.desc, new HashSet<>());
                        check(target != null, "missing installed API: " + call.owner + "." + call.name + call.desc);
                        check(((target.access & Opcodes.ACC_STATIC) != 0) == (call.getOpcode() == Opcodes.INVOKESTATIC), "API staticness changed");
                        references++;
                    } else if (instruction instanceof FieldInsnNode field && external(field.owner)) {
                        check(field(field.owner, field.name, field.desc, new HashSet<>()), "missing installed field: " + field.owner + "." + field.name);
                        references++;
                    }
                }
            }
            check(references > 10, "actual addon API calls audited");

            var config = new TomlParser().parse(Files.readString(Path.of(args[4])));
            check(Boolean.TRUE.equals(config.get("enabled")) && Boolean.FALSE.equals(config.get("automaticDetection")), "only explicit weapon lights enabled");
            check(config.<List<String>>get("emitters").equals(List.of("examplemod:weapon_flashlight=laser_illuminated")), "distinct Project Y attachment mapped");
            var excluded = config.<List<String>>get("disabledAttachments");
            check(excluded.containsAll(List.of("tacz:laser_compact", "tacz:laser_peq15", "tacz:laser_peq6", "tacz:laser_nightstick", "tacz:laser_lopro")), "native lasers do not become flashlights");
            String modelPath = "assets/tacz/custom/tacz_default_gun/assets/tacz/geo_models/attachment/laser_nightstick_geo.json";
            var model = JsonParser.parseString(new String(tacz.getInputStream(tacz.getEntry(modelPath)).readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
            var bones = model.getAsJsonObject().getAsJsonArray("minecraft:geometry").get(0).getAsJsonObject().getAsJsonArray("bones");
            boolean emitter = false;
            for (var bone : bones) emitter |= bone.getAsJsonObject().get("name").getAsString().equals("laser_illuminated");
            check(emitter, "mapped emitter exists in installed Nightstick model");

            ClassLoader isolated = new ClassLoader(OpenLightsCompatTest.class.getClassLoader()) {
                @Override protected Class<?> findClass(String name) throws ClassNotFoundException {
                    String path = name.replace('.', '/') + ".class";
                    ZipFile jar = path.startsWith(OPEN) ? open : addon;
                    var entry = jar.getEntry(path);
                    if (entry == null) throw new ClassNotFoundException(name);
                    try {
                        // Only the Vec3 color data carrier is substituted. All validation,
                        // default inheritance, JSON parsing and pose math are the shipped binaries.
                        ClassWriter writer = new ClassWriter(0);
                        new ClassReader(jar.getInputStream(entry).readAllBytes()).accept(new ClassRemapper(writer,
                                new SimpleRemapper("net/minecraft/world/phys/Vec3", Color.class.getName().replace('.', '/'))), 0);
                        byte[] bytes = writer.toByteArray();
                        return defineClass(name, bytes, 0, bytes.length);
                    } catch (Exception exception) { throw new ClassNotFoundException(name, exception); }
                }
            };
            checkProfile(isolated, Path.of(args[3], "data/examplemod/openlights/beam_profiles/weapon_flashlight.json"));
            checkPose(isolated);
            System.out.println("Open Lights integration passed: " + references + " installed API references, native emitter, actual profile parser and 56 animated camera poses (no game started).");
        }
    }

    private static void checkProfile(ClassLoader loader, Path path) throws Exception {
        Class<?> profileType = loader.loadClass("com.cappleapple.openlights.beam.BeamProfile");
        var parser = loader.loadClass("com.cappleapple.openlights.beam.BeamProfileParser").getMethod("parse", JsonElement.class, profileType);
        Object defaults = profileType.getField("DEFAULT").get(null);
        Object profile = parser.invoke(null, JsonParser.parseString(Files.readString(path)), defaults);
        Object inner = profileType.getMethod("inner").invoke(profile), outer = profileType.getMethod("outer").invoke(profile);
        check(value(inner, "angleDegrees") == 24 && value(outer, "angleDegrees") == 50, "hotspot and spill parsed");
        check(value(inner, "range") == 18 && value(outer, "range") == 18, "18-block range parsed");
        check(value(inner, "edgeSoftness") > 0 && value(outer, "edgeSoftness") > value(inner, "edgeSoftness"), "soft beam edges parsed");
        check((Boolean) profileType.getMethod("shadows").invoke(profile) && value(profile, "fogDensity") > 0, "shadows and volumetric beam enabled");
        try {
            parser.invoke(null, JsonParser.parseString("{\"inner\":{\"angleDegrees\":200}}"), defaults);
            throw new AssertionError("Native parser accepted an invalid beam profile");
        } catch (java.lang.reflect.InvocationTargetException expected) {
            check(expected.getCause() instanceof IllegalArgumentException, "native invalid-profile rejection");
        }
    }

    private static void checkPose(ClassLoader loader) throws Exception {
        var method = loader.loadClass("com.cappleapple.taczflashierflashlights.client.EmitterTransforms")
                .getMethod("toWorld", Matrix4f.class, boolean.class, Quaternionf.class, double.class, double.class, double.class);
        for (float yaw : new float[]{0, 45, 90, 135, 180, 225, 270, -90}) {
            for (float pitch : new float[]{-90, -80, -30, 0, 30, 80, 90}) {
                Quaternionf rotation = new Quaternionf().rotationYXZ((float) Math.toRadians(-yaw), (float) Math.toRadians(pitch), 0).rotateY((float) Math.PI);
                Quaternionf before = new Quaternionf(rotation);
                Object transform = method.invoke(null, new Matrix4f().translation(0, 0, -0.5F), true, rotation, 100.0, 72.0, -200.0);
                Vector3f direction = (Vector3f) transform.getClass().getMethod("direction").invoke(transform);
                double y = Math.toRadians(yaw), p = Math.toRadians(pitch);
                Vector3f expected = new Vector3f((float) (-Math.sin(y) * Math.cos(p)), (float) -Math.sin(p), (float) (Math.cos(y) * Math.cos(p)));
                check(direction.distance(expected) < 1e-5, "installed addon converts first-person aim into world space");
                Object animated = method.invoke(null, new Matrix4f().rotateY(0.18F), true, rotation, 100.0, 72.0, -200.0);
                Vector3f sway = (Vector3f) animated.getClass().getMethod("direction").invoke(animated);
                check(sway.distance(direction) > 0.1 && sway.dot(direction) > 0.98, "installed addon preserves weapon sway");
                check(rotation.equals(before), "camera quaternion unchanged");
            }
        }
        check(method.invoke(null, new Matrix4f().scale(0), true, new Quaternionf(), 0.0, 0.0, 0.0) == null, "collapsed pose rejected");
        check(method.invoke(null, new Matrix4f().translation(Float.NaN, 0, 0), true, new Quaternionf(), 0.0, 0.0, 0.0) == null, "non-finite pose rejected");
    }

    private static float value(Object object, String accessor) throws Exception {
        return ((Number) object.getClass().getMethod(accessor).invoke(object)).floatValue();
    }
    private static boolean external(String owner) { return owner.startsWith(OPEN) || owner.startsWith(TACZ); }
    private static void loadApi(ZipFile jar) throws Exception {
        for (var entries = jar.entries(); entries.hasMoreElements();) {
            var entry = entries.nextElement();
            if (!entry.getName().endsWith(".class")) continue;
            ClassNode node = new ClassNode();
            new ClassReader(jar.getInputStream(entry).readAllBytes()).accept(node, 0);
            API.put(node.name, node);
        }
    }
    private static MethodNode method(String owner, String name, String descriptor, Set<String> visited) {
        ClassNode node = API.get(owner);
        if (node == null || !visited.add(owner)) return null;
        for (var method : node.methods) if (method.name.equals(name) && method.desc.equals(descriptor)) return method;
        MethodNode inherited = method(node.superName, name, descriptor, visited);
        if (inherited != null) return inherited;
        for (var parent : node.interfaces) { inherited = method(parent, name, descriptor, visited); if (inherited != null) return inherited; }
        return null;
    }
    private static boolean field(String owner, String name, String descriptor, Set<String> visited) {
        ClassNode node = API.get(owner);
        if (node == null || !visited.add(owner)) return false;
        for (var field : node.fields) if (field.name.equals(name) && field.desc.equals(descriptor)) return true;
        if (field(node.superName, name, descriptor, visited)) return true;
        for (var parent : node.interfaces) if (field(parent, name, descriptor, visited)) return true;
        return false;
    }
    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
