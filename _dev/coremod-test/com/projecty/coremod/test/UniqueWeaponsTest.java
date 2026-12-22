package com.projecty.coremod.test;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipFile;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;

/** Offline audit of complete blueprints against real TaCZ data and server lock enforcement. */
public final class UniqueWeaponsTest {
    private static final String ROOT = "assets/tacz/custom/tacz_default_gun/data/tacz/";

    public static void main(String[] args) throws Exception {
        JsonArray catalog = JsonParser.parseString(Files.readString(Path.of(args[1]))).getAsJsonArray();
        String trades = Files.readString(Path.of(args[3]));
        Set<String> ids = new HashSet<>(), names = new HashSet<>(), guns = new HashSet<>();
        Map<String, Integer> ranks = new HashMap<>();
        int stashBlueprints = 0, bossBlueprints = 0;
        boolean prikaz = false, vyshibala = false;
        try (ZipFile jar = new ZipFile(args[0])) {
            for (var element : catalog) {
                JsonObject b = element.getAsJsonObject();
                String id = b.get("id").getAsString(), name = b.get("name").getAsString();
                String rank = b.get("rank").getAsString(), gun = b.get("gun").getAsString();
                boolean bossOnly = b.has("bossOnly") && b.get("bossOnly").getAsBoolean();
                require(id.matches("[a-z][a-z0-9_]+") && ids.add(id), "unique stable id: " + id);
                require(!name.isBlank() && names.add(name), "unique name: " + name);
                require(!b.get("description").getAsString().isBlank(), "description: " + id);
                if (bossOnly) {
                    bossBlueprints++;
                    prikaz |= id.equals("prikaz") && name.equals("Приказ");
                    vyshibala |= id.equals("vyshibala") && name.equals("Вышибала")
                            && b.has("fireModes") && b.getAsJsonArray("fireModes").toString().contains("\"AUTO\"");
                } else {
                    stashBlueprints++;
                    require(guns.add(gun), "distinct base guns");
                    ranks.merge(rank, 1, Integer::sum);
                    require(java.util.regex.Pattern.compile("Offer\\.gun\\([^\\n]*\"" + gun
                            + "\"[^\\n]*Rank\\." + rank + "[,)]").matcher(trades).find(), "base rank: " + id);
                }
                JsonObject data = read(jar, "data/guns/" + gun.substring(5) + "_data.json");
                Set<String> types = new HashSet<>();
                data.getAsJsonArray("allow_attachment_types").forEach(t -> types.add(t.getAsString()));
                Set<String> allowed = expand(jar, "allow_attachments/" + gun.substring(5), new HashSet<>());
                var parts = b.getAsJsonObject("attachments");
                require(parts.size() >= 4, "heavily equipped: " + id);
                for (var part : parts.entrySet()) {
                    String attachment = part.getValue().getAsString();
                    require(types.contains(part.getKey().toLowerCase(java.util.Locale.ROOT)), "supported slot: " + id + "/" + part.getKey());
                    require(allowed.contains(attachment), "compatible attachment: " + id + "/" + attachment);
                    JsonObject index = read(jar, "index/attachments/" + attachment.substring(5) + ".json");
                    String dataId = index.get("data").getAsString();
                    read(jar, "data/attachments/" + dataId.substring(5) + ".json");
                    require(index.get("type").getAsString().equalsIgnoreCase(part.getKey()), "correct attachment type");
                }
            }
            require(stashBlueprints == 10 && ranks.size() == 5, "ten random blueprints across five ranks");
            for (String rank : new String[]{"NOVICE", "EXPERIENCED", "VETERAN", "MASTER", "LEGEND"}) {
                require(Integer.valueOf(2).equals(ranks.get(rank)), "two random weapons per rank: " + rank);
            }
            require(bossBlueprints >= 2 && prikaz && vyshibala, "boss-exclusive AKM Приказ and SKS Вышибала");
            for (String packet : new String[]{"ClientMessageRefitGun", "ClientMessageUnloadAttachment"}) {
                ClassNode node = new ClassNode();
                new ClassReader(jar.getInputStream(jar.getEntry("com/tacz/guns/network/message/" + packet + ".class")).readAllBytes()).accept(node, 0);
                require(calls(node, "hasAttachmentLock"), "server enforces attachment lock: " + packet);
            }
        }
        ClassNode factory = new ClassNode();
        new ClassReader(Files.readAllBytes(Path.of(args[2], "com/raidpack/compat/tacz/UniqueWeapons.class"))).accept(factory, 0);
        for (String call : new String[]{"setAttachmentLock", "installAttachment", "allowAttachment", "setHoverName", "putString"}) {
            require(calls(factory, call), "factory contract: " + call);
        }
        for (String loot : new String[]{"content/discovery/DiscoveryStashLoot", "pda/QuestStashLoot"}) {
            ClassNode node = new ClassNode();
            new ClassReader(Files.readAllBytes(Path.of(args[2], "com/raidpack/" + loot + ".class"))).accept(node, 0);
            require(calls(node, "rollReward"), "unique rewards connected: " + loot);
        }
        ClassNode attachments = new ClassNode();
        new ClassReader(Files.readAllBytes(Path.of(args[2], "com/raidpack/compat/tacz/StashWeaponAttachments.class"))).accept(attachments, 0);
        require(calls(attachments, "hasAttachmentLock"), "random attachment rolls must preserve locked loadouts");
        System.out.println("UniqueWeaponsTest: ten random + boss-exclusive blueprints complete and compatible; native server locks OK");
    }

    private static boolean calls(ClassNode node, String name) {
        return node.methods.stream().anyMatch(m -> {
            for (var insn : m.instructions) if (insn instanceof MethodInsnNode call && call.name.equals(name)) return true;
            return false;
        });
    }

    private static JsonObject read(ZipFile jar, String path) throws Exception {
        return JsonParser.parseString(text(jar, path)).getAsJsonObject();
    }

    private static String text(ZipFile jar, String path) throws Exception {
        var entry = jar.getEntry(ROOT + path);
        require(entry != null, "pack resource exists: " + path);
        return new String(jar.getInputStream(entry).readAllBytes(), StandardCharsets.UTF_8);
    }

    private static Set<String> expand(ZipFile jar, String tag, Set<String> visiting) throws Exception {
        require(visiting.add(tag), "acyclic attachment tags");
        Set<String> values = new HashSet<>();
        for (var e : JsonParser.parseString(text(jar, "tacz_tags/attachments/" + tag + ".json")).getAsJsonArray()) {
            String value = e.getAsString();
            if (value.startsWith("#tacz:")) values.addAll(expand(jar, value.substring(6), visiting));
            else values.add(value);
        }
        visiting.remove(tag);
        return values;
    }

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
