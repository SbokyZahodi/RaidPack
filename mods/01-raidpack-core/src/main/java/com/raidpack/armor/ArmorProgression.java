package com.raidpack.armor;

import com.raidpack.pda.RatingProgression.Rank;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/** Deterministic, item-owned workshop tree. Stock profiles remain shared with NPCs and pricing. */
public final class ArmorProgression {
    public static final String KEY = "project_y_armor_upgrades";
    public static final String TREATMENT_BONUS_KEY = "project_y_treatment_lining";
    public enum Branch {
        BALLISTICS("g5.armor.branch.ballistics", "plates"), MUTANTS("g5.armor.branch.mutants", "plates"),
        ANOMALY("g5.armor.branch.anomaly", "ion"), UTILITY("g5.armor.branch.utility", "lightweight");
        public final String titleKey, glyph;
        Branch(String titleKey, String glyph) { this.titleKey = titleKey; this.glyph = glyph; }
    }
    public enum Specialization {
        NONE("", "", ""),
        COMBAT("combat", "g5.armor.spec.combat", "g5.armor.spec.combat.desc"),
        SCIENTIFIC("scientific", "g5.armor.spec.scientific", "g5.armor.spec.scientific.desc"),
        EXPLORER("explorer", "g5.armor.spec.explorer", "g5.armor.spec.explorer.desc");

        public static final List<Specialization> PLAYABLE = List.of(COMBAT, SCIENTIFIC, EXPLORER);
        private final String id, titleKey, descKey;

        Specialization(String id, String titleKey, String descKey) {
            this.id = id; this.titleKey = titleKey; this.descKey = descKey;
        }

        public String id() { return id; }
        public String titleKey() { return titleKey; }
        public String descKey() { return descKey; }

        public static Specialization byId(String raw) {
            if (raw == null || raw.isBlank()) return NONE;
            for (Specialization value : PLAYABLE) if (value.id.equals(raw)) return value;
            return NONE;
        }
    }

    public static final float COMBAT_WEAR_MULTIPLIER = 0.65F;
    /** Scientific specialization contamination clearance bonus in units per second (0..1000 scale). */
    public static final int SCIENTIFIC_CLEARANCE_PER_SECOND = 10;
    public static final int SCIENTIFIC_CLEARANCE_QUARTERS = SCIENTIFIC_CLEARANCE_PER_SECOND * 4;
    public static final float EXPLORER_SPEED_BONUS = 0.06F;
    public static final float EXPLORER_HEALING_BONUS = 0.15F;
    public static final float EXPLORER_REGEN_PER_SECOND = 0.2F;
    public static final double EXPLORER_EXHAUSTION_MULTIPLIER = 0.75D;

    public record State(int ballistics, int mutants, int anomaly, int utility,
                        int physicalChoice, int anomalyChoice, int utilityChoice,
                        Specialization specialization) {
        public static final State EMPTY = new State(0, 0, 0, 0, 0, 0, 0, Specialization.NONE);
        public State(int ballistics, int mutants, int anomaly, int utility,
                     int physicalChoice, int anomalyChoice, int utilityChoice) {
            this(ballistics, mutants, anomaly, utility, physicalChoice, anomalyChoice, utilityChoice, Specialization.NONE);
        }
        public State {
            ballistics = clamp(ballistics); mutants = clamp(mutants);
            anomaly = clamp(anomaly); utility = clamp(utility);
            physicalChoice = physicalChoice == 1 ? 1 : 0;
            anomalyChoice = anomalyChoice == 1 ? 1 : 0;
            utilityChoice = utilityChoice == 1 ? 1 : 0;
            specialization = specialization == null ? Specialization.NONE : specialization;
        }
        public int level(Branch branch) {
            return switch (branch) { case BALLISTICS -> ballistics; case MUTANTS -> mutants;
                case ANOMALY -> anomaly; case UTILITY -> utility; };
        }
        public int count() { return ballistics + mutants + anomaly + utility; }
    }
    public record Node(Branch branch, int tier, int choice, String nameKey) {
        public String id() { return branch.ordinal() + "_" + tier + "_" + choice; }
    }
    private ArmorProgression() { }
    private static int clamp(int level) { return Math.max(0, Math.min(3, level)); }
    public static ArmorProfile profile(ItemStack armor) { return ArmorProfile.get(ArmorStats.suitIdOf(armor)); }

    public static State state(ItemStack armor) {
        if (armor == null || armor.isEmpty()) return State.EMPTY;
        CompoundTag tag = armor.getTag();
        if (tag != null && tag.contains(KEY, net.minecraft.nbt.Tag.TAG_COMPOUND)) {
            CompoundTag data = tag.getCompound(KEY);
            return new State(data.getInt("B"), data.getInt("M"), data.getInt("A"), data.getInt("U"),
                    data.getInt("P"), data.getInt("E"), data.getInt("H"),
                    Specialization.byId(data.getString("S")));
        }
        // Old modules get a useful deterministic starting node, once, on this very suit.
        ArmorProfile profile = profile(armor);
        if (profile == null || profile.rank() == Rank.LEGEND) return State.EMPTY;
        return switch (ArmorModifications.module(armor)) {
            case "lightweight" -> new State(0, 0, 0, 1, 0, 0, 0);
            case "life_support" -> new State(0, 0, 0, 2, 0, 0, 0);
            case "plates" -> available(profile, Branch.BALLISTICS)
                    ? new State(1, 0, 0, 0, 0, 0, 0) : new State(0, 0, 0, 1, 0, 0, 0);
            case "ion" -> available(profile, Branch.ANOMALY)
                    ? new State(0, 0, 1, 0, 0, 0, 0) : new State(0, 0, 0, 1, 0, 0, 0);
            default -> State.EMPTY;
        };
    }
    public static boolean available(ArmorProfile profile, Branch branch) {
        if (profile == null || profile.rank() == Rank.LEGEND) return false;
        if (branch == Branch.UTILITY) return true;
        if (profile.rank() == Rank.NOVICE) return false;
        ArmorStats s = profile.stats();
        return switch (branch) {
            case BALLISTICS -> s.bullet() > 0;
            case MUTANTS -> s.mutant() > 0;
            case ANOMALY -> s.bio() + s.thermal() + s.radiation() + s.psi() > 0;
            default -> true;
        };
    }
    public static List<Node> nodes(ArmorProfile profile) {
        List<Node> nodes = new ArrayList<>();
        for (Branch branch : Branch.values()) {
            if (!available(profile, branch)) continue;
            for (int tier = 1; tier <= 3; tier++) {
                nodes.add(new Node(branch, tier, 0, nameKey(profile, branch, tier, 0)));
                if (tier == 3 && hasChoice(profile, branch))
                    nodes.add(new Node(branch, tier, 1, nameKey(profile, branch, tier, 1)));
            }
        }
        return List.copyOf(nodes);
    }
    public static boolean hasChoice(ArmorProfile p, Branch b) {
        return b == Branch.UTILITY || b == Branch.BALLISTICS && p.stats().mutant() > 0
                || b == Branch.ANOMALY && environmentalChannels(p).size() > 1;
    }
    public static boolean isFullyUpgraded(ItemStack armor) {
        ArmorProfile profile = profile(armor);
        if (profile == null) return false;
        return isFullyUpgraded(profile, state(armor));
    }

    /** True when the suit has an upgrade tree and every available branch reached tier 3 (final fork chosen). */
    public static boolean isFullyUpgraded(ArmorProfile profile, State state) {
        if (profile == null || state == null || profile.rank() == Rank.LEGEND) return false;
        boolean hasAnyBranch = false;
        for (Branch branch : Branch.values()) {
            if (!available(profile, branch)) continue;
            hasAnyBranch = true;
            if (state.level(branch) < 3) return false;
        }
        return hasAnyBranch;
    }

    public static Node node(ArmorProfile profile, String id) {
        return nodes(profile).stream().filter(n -> n.id().equals(id)).findFirst().orElse(null);
    }
    public static boolean installed(State state, Node node) {
        if (state.level(node.branch()) < node.tier()) return false;
        return node.tier() < 3 || node.choice() == choice(state, node.branch());
    }
    private static int choice(State s, Branch b) {
        return switch (b) { case BALLISTICS -> s.physicalChoice(); case ANOMALY -> s.anomalyChoice();
            case UTILITY -> s.utilityChoice(); default -> 0; };
    }
    public static boolean canInstall(ArmorProfile p, State state, Node node) {
        if (node == null || !nodes(p).contains(node) || state.level(node.branch()) + 1 != node.tier()) return false;
        // Both physical packages support the final shared frame; there is no second independent focus.
        return node.branch() != Branch.BALLISTICS || node.tier() != 3
                || !available(p, Branch.MUTANTS) || state.mutants() >= 2;
    }
    /** True when a small modification kit can finish the branch up to this tier-3 node in one action. */
    public static boolean canInstallBranch(ArmorProfile p, State state, Node node) {
        if (node == null || node.tier() != 3 || !nodes(p).contains(node)) return false;
        if (state.level(node.branch()) >= 3) return false;
        return node.branch() != Branch.BALLISTICS || !available(p, Branch.MUTANTS) || state.mutants() >= 2;
    }
    public static State installBranch(ArmorProfile profile, State state, Node node) {
        if (!canInstallBranch(profile, state, node)) throw new IllegalArgumentException("Unavailable armor branch upgrade");
        return new State(node.branch() == Branch.BALLISTICS ? 3 : state.ballistics(),
                node.branch() == Branch.MUTANTS ? 3 : state.mutants(),
                node.branch() == Branch.ANOMALY ? 3 : state.anomaly(),
                node.branch() == Branch.UTILITY ? 3 : state.utility(),
                node.branch() == Branch.BALLISTICS ? node.choice() : state.physicalChoice(),
                node.branch() == Branch.ANOMALY ? node.choice() : state.anomalyChoice(),
                node.branch() == Branch.UTILITY ? node.choice() : state.utilityChoice(),
                state.specialization());
    }
    public static ItemStack installBranch(ItemStack armor, Node node) {
        State state = installBranch(profile(armor), state(armor), node);
        return writeState(armor, state);
    }
    public static State install(ArmorProfile profile, State state, Node node) {
        if (!canInstall(profile, state, node)) throw new IllegalArgumentException("Unavailable armor upgrade");
        return new State(node.branch() == Branch.BALLISTICS ? node.tier() : state.ballistics(),
                node.branch() == Branch.MUTANTS ? node.tier() : state.mutants(),
                node.branch() == Branch.ANOMALY ? node.tier() : state.anomaly(),
                node.branch() == Branch.UTILITY ? node.tier() : state.utility(),
                node.branch() == Branch.BALLISTICS && node.tier() == 3 ? node.choice() : state.physicalChoice(),
                node.branch() == Branch.ANOMALY && node.tier() == 3 ? node.choice() : state.anomalyChoice(),
                node.branch() == Branch.UTILITY && node.tier() == 3 ? node.choice() : state.utilityChoice(),
                state.specialization());
    }
    public static boolean canSpecialize(ArmorProfile profile, State state, Specialization spec) {
        return profile != null && state != null && spec != null && spec != Specialization.NONE
                && isFullyUpgraded(profile, state) && state.specialization() != spec;
    }
    public static State specialize(ArmorProfile profile, State state, Specialization spec) {
        if (!canSpecialize(profile, state, spec)) throw new IllegalArgumentException("Unavailable armor specialization");
        return new State(state.ballistics(), state.mutants(), state.anomaly(), state.utility(),
                state.physicalChoice(), state.anomalyChoice(), state.utilityChoice(), spec);
    }
    public static ItemStack specialize(ItemStack armor, Specialization spec) {
        State state = specialize(profile(armor), state(armor), spec);
        return writeState(armor, state);
    }
    public static ItemStack install(ItemStack armor, Node node) {
        State state = install(profile(armor), state(armor), node);
        return writeState(armor, state);
    }
    private static ItemStack writeState(ItemStack armor, State state) {
        ItemStack result = armor.copy();
        CompoundTag data = new CompoundTag();
        data.putInt("B", state.ballistics()); data.putInt("M", state.mutants());
        data.putInt("A", state.anomaly()); data.putInt("U", state.utility());
        data.putInt("P", state.physicalChoice()); data.putInt("E", state.anomalyChoice());
        data.putInt("H", state.utilityChoice());
        if (state.specialization() != Specialization.NONE) {
            data.putString("S", state.specialization().id());
        }
        result.getOrCreateTag().put(KEY, data);
        return result;
    }
    /** Full-tree upgrade budget scales with the suit's own price so mid-tier suits remain worth upgrading. */
    public static int budget(ArmorProfile p) {
        if (p == null || p.rank() == Rank.LEGEND) return 0;
        if (p.rank() == Rank.NOVICE) return Math.max(4_000, round500(p.price() * 0.50));
        return Math.max(20_000, round500(p.price() * 0.60));
    }
    public static int price(ArmorProfile p, Node node) {
        if (node == null || !nodes(p).contains(node)) return 0;
        int totalBudget = budget(p);
        int[] weights = switch (p.suitClass()) {
            case COMBAT -> new int[]{40, 25, 15, 20};
            case SCIENTIFIC -> new int[]{15, 15, 45, 25};
            default -> new int[]{30, 25, 25, 20};
        };
        int totalWeight = 0;
        for (Branch b : Branch.values()) if (available(p, b)) totalWeight += weights[b.ordinal()];
        int remaining = totalBudget, remainingWeight = totalWeight;
        for (Branch b : Branch.values()) {
            if (!available(p, b)) continue;
            int w = weights[b.ordinal()];
            int branchBudget = w == remainingWeight ? remaining : round500((double) totalBudget * w / totalWeight);
            remaining -= branchBudget; remainingWeight -= w;
            if (b == node.branch()) {
                int first = round500(branchBudget * .25), second = round500(branchBudget * .35);
                return switch (node.tier()) { case 1 -> first; case 2 -> second; default -> branchBudget - first - second; };
            }
        }
        return 0;
    }
    private static int round500(double value) { return (int) Math.round(value / 500) * 500; }
    private static float factor(int level) { return switch (level) { case 1 -> .85F; case 2 -> .95F; case 3 -> 1F; default -> .75F; }; }
    public static ArmorStats effective(ItemStack armor) {
        ArmorProfile p = profile(armor);
        ArmorStats stats = p == null
                ? ArmorModifications.adjusted(ArmorModifications.module(armor), ArmorStats.get(ArmorStats.suitIdOf(armor)))
                : effective(p, state(armor));
        return ArmorDurability.applyDurability(stats, ArmorDurability.protectionFactor(armor));
    }
    public static ArmorStats effective(ArmorProfile p, State state) {
        ArmorStats s = p.stats();
        float physical = state.ballistics() == 3 ? .1F : 0;
        List<Integer> channels = environmentalChannels(p);
        int channel = state.anomaly() == 3 && !channels.isEmpty()
                ? channels.get(Math.min(state.anomalyChoice(), channels.size() - 1)) : -1;
        float seal = switch (p.breathing()) { case NONE -> .25F; case FILTER -> .85F; default -> .95F; };
        float bullet = cap(s.bullet() * (factor(state.ballistics()) + (state.physicalChoice() == 0 ? physical : 0)), .95F);
        float mutant = cap(s.mutant() * (factor(state.mutants()) + (state.physicalChoice() == 1 ? physical : 0)), .95F);
        float bio = cap(s.bio() * (factor(state.anomaly()) + (channel == 0 ? .1F : 0)), seal);
        float thermal = cap(s.thermal() * (factor(state.anomaly()) + (channel == 1 ? .1F : 0)), .95F);
        float radiation = cap(s.radiation() * (factor(state.anomaly()) + (channel == 2 ? .1F : 0)), seal);
        float psi = cap(s.psi() * (factor(state.anomaly()) + (channel == 3 ? .1F : 0)), .95F);
        if (state.specialization() == Specialization.COMBAT) {
            float classCap = switch (p.suitClass()) {
                case COMBAT -> 0.78F;
                case COMBINED -> 0.65F;
                case SCIENTIFIC -> 0.50F;
                case CLOTHING -> 0.35F;
            };
            float bulletAdd = p.suitClass() == ArmorProfile.SuitClass.COMBAT ? 0.07F : 0.06F;
            float mutantAdd = p.suitClass() == ArmorProfile.SuitClass.COMBAT ? 0.05F : 0.04F;
            bullet = Math.max(bullet, cap(bullet + bulletAdd, classCap));
            mutant = Math.max(mutant, cap(mutant + mutantAdd, classCap));
        } else if (state.specialization() == Specialization.SCIENTIFIC) {
            float sciSeal = switch (p.breathing()) { case NONE -> .45F; case FILTER -> .85F; default -> .95F; };
            bio = Math.max(bio, cap(bio + 0.18F, sciSeal));
            radiation = Math.max(radiation, cap(radiation + 0.18F, sciSeal));
            thermal = cap(thermal + 0.15F, .95F);
            psi = cap(psi + 0.15F, .95F);
        }
        return new ArmorStats(s.durability(), bullet, mutant, bio, thermal, radiation, psi);
    }
    private static float cap(float value, float limit) { return Math.min(limit, Math.max(0, value)); }
    /** Prefer the requested bio/radiation fork; use actual channels for non-sealed suits. */
    private static List<Integer> environmentalChannels(ArmorProfile p) {
        List<Integer> result = new ArrayList<>();
        float seal = switch (p.breathing()) { case NONE -> .25F; case FILTER -> .85F; default -> .95F; };
        float[] values = {p.stats().bio(), p.stats().thermal(), p.stats().radiation(), p.stats().psi()};
        for (int channel : new int[]{0, 2, 1, 3}) {
            float limit = channel == 0 || channel == 2 ? seal : .95F;
            if (values[channel] > 0 && cap(values[channel] * 1.1F, limit) - values[channel] > .00001F) result.add(channel);
        }
        // A fully saturated suit still has a useful restoring final step, without a fake fork.
        if (result.isEmpty()) for (int channel : new int[]{0, 2, 1, 3}) if (values[channel] > 0) { result.add(channel); break; }
        return result;
    }
    public static float speedBonus(ArmorProfile p, State s) {
        if (p == null || s == null) return 0;
        float tree = 0;
        if (s.utility() > 0) {
            boolean novice = p.rank() == Rank.NOVICE;
            tree = s.utility() == 3 && s.utilityChoice() == 0 ? (novice ? .03F : .05F) : novice ? .01F : .02F;
        }
        float spec = s.specialization() == Specialization.EXPLORER ? EXPLORER_SPEED_BONUS : 0;
        return tree + spec;
    }
    /** Net suit movement speed modifier: carry weight delta plus workshop mobility upgrades. */
    public static float netSpeedModifier(ArmorProfile p, State s, boolean intact) {
        if (p == null) return 0;
        float weight = p.weightClass().speedDelta();
        // Heavy gear stays heavy even when broken; light carry comfort and workshop mobility require an intact suit.
        float activeWeight = weight < 0 ? weight : (intact ? weight : 0);
        float upgrade = intact ? speedBonus(p, s) : 0;
        return activeWeight + upgrade;
    }
    public static float healingBonus(ArmorProfile p, State s) {
        if (p == null || s == null) return 0;
        float tree = 0;
        if (s.utility() >= 2) {
            boolean novice = p.rank() == Rank.NOVICE;
            tree = s.utility() == 3 && s.utilityChoice() == 1 ? (novice ? .12F : .18F) : novice ? .05F : .08F;
        }
        float spec = s.specialization() == Specialization.EXPLORER ? EXPLORER_HEALING_BONUS : 0;
        return tree + spec;
    }
    public static float healingBonus(net.minecraft.world.entity.player.Player player) {
        ItemStack armor = com.raidpack.inventory.ProjectYArmorStorage.loadFor(player).getArmor();
        if (ArmorDurability.protectionFactor(armor) <= 0.0F) return 0;
        return healingBonus(profile(armor), state(armor));
    }
    public static float wearMultiplier(ArmorProfile p, State s, boolean intact) {
        if (p == null || s == null || !intact) return 1.0F;
        return s.specialization() == Specialization.COMBAT ? COMBAT_WEAR_MULTIPLIER : 1.0F;
    }
    public static float wearMultiplier(ItemStack armor) {
        ArmorProfile p = profile(armor);
        if (p == null) return 1.0F;
        return wearMultiplier(p, state(armor), ArmorDurability.protectionFactor(armor) > 0.0F);
    }
    public static float infectionClearancePerSecond(ArmorProfile p, State s, boolean intact) {
        if (p == null || s == null || !intact) return 0.0F;
        return s.specialization() == Specialization.SCIENTIFIC ? SCIENTIFIC_CLEARANCE_PER_SECOND : 0.0F;
    }
    public static float infectionClearancePerSecond(net.minecraft.world.entity.player.Player player) {
        if (player == null) return 0.0F;
        ItemStack armor = com.raidpack.inventory.ProjectYArmorStorage.loadFor(player).getArmor();
        ArmorProfile p = profile(armor);
        if (p == null) return 0.0F;
        return infectionClearancePerSecond(p, state(armor), ArmorDurability.protectionFactor(armor) > 0.0F);
    }
    public static int infectionClearanceQuarters(ArmorProfile p, State s, boolean intact) {
        if (p == null || s == null || !intact) return 0;
        return s.specialization() == Specialization.SCIENTIFIC ? SCIENTIFIC_CLEARANCE_QUARTERS : 0;
    }
    public static int infectionClearanceQuarters(net.minecraft.world.entity.player.Player player) {
        if (player == null) return 0;
        ItemStack armor = com.raidpack.inventory.ProjectYArmorStorage.loadFor(player).getArmor();
        ArmorProfile p = profile(armor);
        if (p == null) return 0;
        return infectionClearanceQuarters(p, state(armor), ArmorDurability.protectionFactor(armor) > 0.0F);
    }
    public static float regenPerSecond(ArmorProfile p, State s, boolean intact) {
        if (p == null || s == null || !intact) return 0.0F;
        return s.specialization() == Specialization.EXPLORER ? EXPLORER_REGEN_PER_SECOND : 0.0F;
    }
    public static double exhaustionMultiplier(ArmorProfile p, State s, boolean intact) {
        if (p == null || s == null || !intact) return 1.0D;
        return s.specialization() == Specialization.EXPLORER ? EXPLORER_EXHAUSTION_MULTIPLIER : 1.0D;
    }
    public static double exhaustionMultiplier(net.minecraft.world.entity.player.Player player) {
        if (player == null) return 1.0D;
        ItemStack armor = com.raidpack.inventory.ProjectYArmorStorage.loadFor(player).getArmor();
        ArmorProfile p = profile(armor);
        if (p == null) return 1.0D;
        return exhaustionMultiplier(p, state(armor), ArmorDurability.protectionFactor(armor) > 0.0F);
    }
    private static String nameKey(ArmorProfile p, Branch b, int tier, int choice) {
        return switch (b) {
            case BALLISTICS -> tier == 1 ? "g5.armor.node.ballistics1" : tier == 2 ? "g5.armor.node.ballistics2"
                    : choice == 0 ? "g5.armor.node.ballistics3a" : "g5.armor.node.ballistics3b";
            case MUTANTS -> tier == 1 ? "g5.armor.node.mutants1" : tier == 2 ? "g5.armor.node.mutants2" : "g5.armor.node.mutants3";
            case ANOMALY -> tier == 1 ? "g5.armor.node.anomaly1" : tier == 2 ? "g5.armor.node.anomaly2"
                    : switch (environmentalChannels(p).get(Math.min(choice, environmentalChannels(p).size() - 1))) {
                        case 0 -> "g5.armor.node.anomaly_charcoal"; case 2 -> "g5.armor.node.anomaly_tungsten";
                        case 1 -> "g5.armor.node.anomaly_silica"; default -> "g5.armor.node.anomaly_ferrite";
                    };
            case UTILITY -> tier == 1 ? "g5.armor.node.utility1" : tier == 2 ? "g5.armor.node.utility2"
                    : choice == 0 ? "g5.armor.node.utility3a" : "g5.armor.node.utility3b";
        };
    }
}
