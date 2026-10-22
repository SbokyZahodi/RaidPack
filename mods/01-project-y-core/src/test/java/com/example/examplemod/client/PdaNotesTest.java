package com.example.examplemod.client;

import com.example.examplemod.pda.ProjectYPdaCatalog;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Offline checks for the PDA Notes tab data. Every channel gets a complete
 * dossier in catalog order, every key exists in both languages, and the
 * notebook stays presentation-only: long-form paragraphs carry no format
 * placeholders and the English file stays plain ASCII.
 */
public final class PdaNotesTest {
    private static final List<String> LANGUAGES = List.of("ru_ru", "en_us");

    private PdaNotesTest() {
    }

    public static void main(String[] args) {
        List<ProjectYPdaNotes.Section> sections = ProjectYPdaNotes.SECTIONS;
        require(!sections.isEmpty(), "notes expose at least one section");

        Set<String> sectionIds = new LinkedHashSet<>();
        for (ProjectYPdaNotes.Section section : sections) {
            require(!section.id().isBlank(), "section id is stable");
            require(sectionIds.add(section.id()), "section ids are unique: " + section.id());
            require(!section.titleKey().isBlank(), "section " + section.id() + " has a title key");
            require(!section.introKey().isBlank(), "section " + section.id() + " has an intro key");
            require(!section.factions().isEmpty(), "section " + section.id() + " has a dossier");
        }

        ProjectYPdaNotes.Section factions = sections.stream()
                .filter(section -> section.id().equals(ProjectYPdaNotes.SECTION_FACTIONS))
                .findFirst()
                .orElseThrow(() -> new AssertionError("notes are missing the factions section"));
        require(factions.titleKey().equals("pda.examplemod.notes.section.factions"),
                "factions section title key is stable");

        List<ProjectYPdaNotes.FactionNote> dossiers = factions.factions();
        require(dossiers.size() == ProjectYPdaCatalog.FACTIONS.size(),
                "every catalog channel has a dossier: " + dossiers.size() + "/"
                        + ProjectYPdaCatalog.FACTIONS.size());
        for (int index = 0; index < ProjectYPdaCatalog.FACTIONS.size(); index++) {
            ProjectYPdaCatalog.Faction faction = ProjectYPdaCatalog.FACTIONS.get(index);
            ProjectYPdaNotes.FactionNote note = dossiers.get(index);
            require(note.factionId().equals(faction.id()),
                    "dossier order follows the catalog at " + index);
            require(note.nameKey().equals(faction.nameKey()),
                    "dossier reuses the catalog name key for " + faction.id());
            require(note.roleKey().equals(faction.roleKey()),
                    "dossier reuses the catalog role key for " + faction.id());
            require(note.blocks().size() == ProjectYPdaNotes.BLOCK_ORDER.size(),
                    "dossier " + faction.id() + " has one block per topic");
            for (int block = 0; block < ProjectYPdaNotes.BLOCK_ORDER.size(); block++) {
                String topic = ProjectYPdaNotes.BLOCK_ORDER.get(block);
                require(note.blocks().get(block).labelKey().equals(ProjectYPdaNotes.labelKey(topic)),
                        "label key for " + topic);
                require(note.blocks().get(block).bodyKey()
                                .equals(ProjectYPdaNotes.bodyKey(faction.id(), topic)),
                        "body key for " + faction.id() + "/" + topic);
            }
        }

        Set<String> keys = new LinkedHashSet<>();
        keys.add("pda.examplemod.notes.title");
        keys.add("pda.examplemod.notes.sections");
        keys.add("pda.examplemod.notes.factions.count");
        keys.add("pda.examplemod.notes.empty");
        for (ProjectYPdaNotes.Section section : sections) {
            keys.add(section.titleKey());
            keys.add(section.introKey());
            for (ProjectYPdaNotes.FactionNote note : section.factions()) {
                for (ProjectYPdaNotes.NoteBlock block : note.blocks()) {
                    keys.add(block.labelKey());
                    keys.add(block.bodyKey());
                }
            }
        }
        int expectedKeys = 4 + sections.size() * 2
                + dossiers.size() * ProjectYPdaNotes.BLOCK_ORDER.size()
                + ProjectYPdaNotes.BLOCK_ORDER.size();
        require(keys.size() == expectedKeys,
                "notes keys are unique: " + keys.size() + "/" + expectedKeys);

        Map<String, JsonObject> languages = new LinkedHashMap<>();
        for (String language : LANGUAGES) {
            JsonObject json = load(language);
            languages.put(language, json);
            for (String key : keys) {
                require(json.has(key), language + " is missing " + key);
                require(!json.get(key).getAsString().isBlank(), language + " has blank " + key);
            }
        }
        require(languages.get("ru_ru").get("pda.examplemod.notes.sections")
                .getAsString().contains("%s"), "section count is formatted");
        require(languages.get("en_us").get("pda.examplemod.notes.factions.count")
                .getAsString().contains("%s"), "channel count is formatted");

        for (ProjectYPdaNotes.FactionNote note : dossiers) {
            for (ProjectYPdaNotes.NoteBlock block : note.blocks()) {
                for (String language : LANGUAGES) {
                    String body = languages.get(language).get(block.bodyKey()).getAsString();
                    require(!body.contains("%"),
                            language + " dossier paragraph has no placeholders: " + block.bodyKey());
                    require(body.length() >= 100 && body.length() <= 700,
                            language + " dossier paragraph length is readable: " + body.length()
                                    + " chars in " + block.bodyKey());
                    if (language.equals("en_us")) {
                        require(body.chars().allMatch(c -> c < 128),
                                "English dossier stays ASCII: " + block.bodyKey());
                    }
                }
            }
        }
        for (String language : LANGUAGES) {
            String intro = languages.get(language).get(factions.introKey()).getAsString();
            require(intro.length() >= 100, language + " section intro explains the notebook");
            if (language.equals("en_us")) {
                require(intro.chars().allMatch(c -> c < 128), "English section intro stays ASCII");
            }
        }

        System.out.println("PDA notes checks passed: " + dossiers.size() + " dossiers, "
                + keys.size() + " localized keys, " + LANGUAGES.size() + " languages");
    }

    private static JsonObject load(String language) {
        String path = "/assets/examplemod/lang/" + language + ".json";
        try (var stream = PdaNotesTest.class.getResourceAsStream(path)) {
            require(stream != null, "missing language resource " + path);
            return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8))
                    .getAsJsonObject();
        } catch (IOException exception) {
            throw new IllegalStateException("cannot read " + path, exception);
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
