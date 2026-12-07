package com.example.examplemod.content;

import java.util.List;
import java.util.Set;

/** Pure artefact-family catalog checks; does not bootstrap Forge or launch Minecraft. */
public final class ArtefactCatalogGroupsTest {
    private ArtefactCatalogGroupsTest() {
    }

    public static void main(String[] args) {
        List<ArtefactCatalog.Entry> entries = ArtefactCatalog.entries();
        check(entries.stream().allMatch(entry -> entry.group() != null && !entry.group().isBlank()),
                "every artefact belongs to a family");
        check(ArtefactCatalog.tierOneGroups().equals(
                        List.of("electra", "jarka", "carousel", "puh", "trampoline")),
                "tier-one orders cover exactly the families with a tier-one drop");
        check(entries.stream()
                        .filter(entry -> entry.profile().tier() == 1)
                        .allMatch(entry -> ArtefactCatalog.tierOneGroups().contains(entry.group())),
                "every tier-one artefact family is orderable");

        List<String> electra = ArtefactCatalog.tierOneEntriesInGroup("electra").stream()
                .map(ArtefactCatalog.Entry::id).toList();
        check(electra.equals(List.of("batareyka", "bengal", "snejinka", "vspyshka_electra", "sc2019_11000")),
                "electra tier-one pool changed unexpectedly");
        for (String group : ArtefactCatalog.tierOneGroups()) {
            List<ArtefactCatalog.Entry> pool = ArtefactCatalog.tierOneEntriesInGroup(group);
            check(!pool.isEmpty(), "orderable family has no members: " + group);
            check(pool.stream().allMatch(entry -> entry.profile().tier() == 1),
                    "family pool leaked a higher-tier artefact: " + group);
            check(pool.stream().allMatch(entry -> ArtefactCatalog.availableAsLoot(entry.id())),
                    "orderable family contains retired loot: " + group);
        }
        check(ArtefactCatalog.tierOneEntriesInGroup("kissel").isEmpty(),
                "a family without tier-one members cannot be ordered");
        check(Set.of("sc2019_11400", "sc2019_11401").stream()
                        .noneMatch(ArtefactCatalog::availableAsLoot),
                "retired event artefacts stay out of loot");

        check(ArtefactCatalog.categoryOf("electra") == ArtefactCatalog.Category.ELECTRO
                        && ArtefactCatalog.categoryOf("puzir") == ArtefactCatalog.Category.ELECTRO,
                "electra and puzir are electrophysical");
        check(ArtefactCatalog.categoryOf("jarka") == ArtefactCatalog.Category.THERMAL,
                "jarka is thermal");
        check(ArtefactCatalog.categoryOf("carousel") == ArtefactCatalog.Category.GRAVITY
                        && ArtefactCatalog.categoryOf("trampoline") == ArtefactCatalog.Category.GRAVITY
                        && ArtefactCatalog.categoryOf("voronka") == ArtefactCatalog.Category.GRAVITY,
                "carousel, trampoline and voronka are gravitational");
        check(ArtefactCatalog.categoryOf("kissel") == ArtefactCatalog.Category.BIOCHEM
                        && ArtefactCatalog.categoryOf("puh") == ArtefactCatalog.Category.BIOCHEM,
                "kissel and puh are biochemical");
        check(entries.stream().filter(entry -> !entry.group().equals("event"))
                        .allMatch(entry -> ArtefactCatalog.categoryOf(entry.group()) != null),
                "every active artefact family has a physical category");
        check(entries.stream().filter(entry -> entry.group().equals("event"))
                        .allMatch(entry -> ArtefactCatalog.categoryOf(entry.group()) == null),
                "retired event artefacts have no physical category");
        System.out.println("Artefact catalog families: " + entries.size() + " entries checked.");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
