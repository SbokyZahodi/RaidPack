package com.example.examplemod.client;

import com.example.examplemod.pda.ProjectYPdaCatalog;

import java.util.ArrayList;
import java.util.List;

/**
 * Client-side lore notebook for the PDA Notes tab.
 *
 * <p>Presentation-only data: stable ids, localization keys and section
 * structure, never gameplay state. The first section collects one dossier per
 * grouping channel; every dossier reuses {@link #BLOCK_ORDER}, so a new channel
 * needs one catalog entry plus its localized paragraphs.</p>
 */
final class ProjectYPdaNotes {
    /** Paragraph order shared by every channel dossier. */
    static final List<String> BLOCK_ORDER = List.of("about", "zone", "work", "relations");

    static final String SECTION_FACTIONS = "factions";

    static final List<Section> SECTIONS = List.of(factions());

    private ProjectYPdaNotes() {
    }

    /** One notes section: a title, an optional introduction and its channel dossiers. */
    record Section(String id, String titleKey, String introKey, List<FactionNote> factions) {
    }

    /** One grouping channel dossier, kept in catalog order. */
    record FactionNote(String factionId, List<NoteBlock> blocks) {
        String nameKey() {
            return ProjectYPdaCatalog.factionNameKey(factionId);
        }

        String roleKey() {
            return ProjectYPdaCatalog.factionRoleKey(factionId);
        }
    }

    /** One labelled paragraph: the label is shared, the body belongs to one channel. */
    record NoteBlock(String labelKey, String bodyKey) {
    }

    private static Section factions() {
        List<FactionNote> notes = new ArrayList<>();
        for (ProjectYPdaCatalog.Faction faction : ProjectYPdaCatalog.FACTIONS) {
            List<NoteBlock> blocks = new ArrayList<>();
            for (String block : BLOCK_ORDER) {
                blocks.add(new NoteBlock(labelKey(block), bodyKey(faction.id(), block)));
            }
            notes.add(new FactionNote(faction.id(), List.copyOf(blocks)));
        }
        return new Section(SECTION_FACTIONS,
                "pda.examplemod.notes.section." + SECTION_FACTIONS,
                "pda.examplemod.notes." + SECTION_FACTIONS + ".intro",
                List.copyOf(notes));
    }

    static String labelKey(String block) {
        return "pda.examplemod.notes.label." + block;
    }

    static String bodyKey(String factionId, String block) {
        return "pda.examplemod.notes." + SECTION_FACTIONS + "." + factionId + "." + block;
    }
}
