package com.example.examplemod.armor;

import com.example.examplemod.pda.RatingProgression.Rank;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/** Deterministic, item-owned workshop tree. Stock profiles remain shared with NPCs and pricing. */
public final class ArmorProgression {
    public static final String KEY = "project_y_armor_upgrades";
    public static final String TREATMENT_BONUS_KEY = "project_y_treatment_lining";
    public enum Branch {
        BALLISTICS("Баллистика", "plates"), MUTANTS("Мутанты", "plates"),
        ANOMALY("Аномальные защиты", "ion"), UTILITY("Утилитарные", "lightweight");
        public final String title, glyph;
        Branch(String title, String glyph) { this.title = title; this.glyph = glyph; }
    }
    public record State(int ballistics, int mutants, int anomaly, int utility,
                        int physicalChoice, int anomalyChoice, int utilityChoice) {
        public static final State EMPTY = new State(0, 0, 0, 0, 0, 0, 0);
        public State {
            ballistics = clamp(ballistics); mutants = clamp(mutants);
            anomaly = clamp(anomaly); utility = clamp(utility);
            physicalChoice = physicalChoice == 1 ? 1 : 0;
            anomalyChoice = anomalyChoice == 1 ? 1 : 0;
            utilityChoice = utilityChoice == 1 ? 1 : 0;
        }
        public int level(Branch branch) {
            return switch (branch) { case BALLISTICS -> ballistics; case MUTANTS -> mutants;
                case ANOMALY -> anomaly; case UTILITY -> utility; };
        }
        public int count() { return ballistics + mutants + anomaly + utility; }
    }
    public record Node(Branch branch, int tier, int choice, String name) {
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
                    data.getInt("P"), data.getInt("E"), data.getInt("H"));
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
                nodes.add(new Node(branch, tier, 0, name(profile, branch, tier, 0)));
                if (tier == 3 && hasChoice(profile, branch))
                    nodes.add(new Node(branch, tier, 1, name(profile, branch, tier, 1)));
            }
        }
        return List.copyOf(nodes);
    }
    public static boolean hasChoice(ArmorProfile p, Branch b) {
        return b == Branch.UTILITY || b == Branch.BALLISTICS && p.stats().mutant() > 0
                || b == Branch.ANOMALY && environmentalChannels(p).size() > 1;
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
    public static State install(ArmorProfile profile, State state, Node node) {
        if (!canInstall(profile, state, node)) throw new IllegalArgumentException("Unavailable armor upgrade");
        return new State(node.branch() == Branch.BALLISTICS ? node.tier() : state.ballistics(),
                node.branch() == Branch.MUTANTS ? node.tier() : state.mutants(),
                node.branch() == Branch.ANOMALY ? node.tier() : state.anomaly(),
                node.branch() == Branch.UTILITY ? node.tier() : state.utility(),
                node.branch() == Branch.BALLISTICS && node.tier() == 3 ? node.choice() : state.physicalChoice(),
                node.branch() == Branch.ANOMALY && node.tier() == 3 ? node.choice() : state.anomalyChoice(),
                node.branch() == Branch.UTILITY && node.tier() == 3 ? node.choice() : state.utilityChoice());
    }
    public static ItemStack install(ItemStack armor, Node node) {
        State state = install(profile(armor), state(armor), node);
        ItemStack result = armor.copy();
        CompoundTag data = new CompoundTag();
        data.putInt("B", state.ballistics()); data.putInt("M", state.mutants());
        data.putInt("A", state.anomaly()); data.putInt("U", state.utility());
        data.putInt("P", state.physicalChoice()); data.putInt("E", state.anomalyChoice());
        data.putInt("H", state.utilityChoice());
        result.getOrCreateTag().put(KEY, data);
        return result;
    }
    public static int budget(Rank rank) {
        return switch (rank) { case NOVICE -> 15_000; case EXPERIENCED -> 80_000;
            case VETERAN -> 120_000; case MASTER -> 200_000; case LEGEND -> 0; };
    }
    public static int price(ArmorProfile p, Node node) {
        if (node == null || !nodes(p).contains(node)) return 0;
        int[] weights = switch (p.suitClass()) {
            case COMBAT -> new int[]{40, 25, 15, 20};
            case SCIENTIFIC -> new int[]{15, 15, 45, 25};
            default -> new int[]{30, 25, 25, 20};
        };
        int totalWeight = 0;
        for (Branch b : Branch.values()) if (available(p, b)) totalWeight += weights[b.ordinal()];
        int remaining = budget(p.rank()), remainingWeight = totalWeight;
        for (Branch b : Branch.values()) {
            if (!available(p, b)) continue;
            int w = weights[b.ordinal()];
            int branchBudget = w == remainingWeight ? remaining : round500((double) budget(p.rank()) * w / totalWeight);
            remaining -= branchBudget; remainingWeight -= w;
            if (b == node.branch()) {
                if (p.rank() == Rank.NOVICE) return switch (node.tier()) { case 1 -> 3_000; case 2 -> 5_000; default -> 7_000; };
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
        return new ArmorStats(s.knockbackResistance(), s.durability(),
                cap(s.bullet() * (factor(state.ballistics()) + (state.physicalChoice() == 0 ? physical : 0)), .95F),
                cap(s.mutant() * (factor(state.mutants()) + (state.physicalChoice() == 1 ? physical : 0)), .95F),
                cap(s.bio() * (factor(state.anomaly()) + (channel == 0 ? .1F : 0)), seal),
                cap(s.thermal() * (factor(state.anomaly()) + (channel == 1 ? .1F : 0)), .95F),
                cap(s.radiation() * (factor(state.anomaly()) + (channel == 2 ? .1F : 0)), seal),
                cap(s.psi() * (factor(state.anomaly()) + (channel == 3 ? .1F : 0)), .95F));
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
        if (p == null || s.utility() == 0) return 0;
        boolean novice = p.rank() == Rank.NOVICE;
        return s.utility() == 3 && s.utilityChoice() == 0 ? (novice ? .03F : .05F) : novice ? .01F : .02F;
    }
    public static float healingBonus(ArmorProfile p, State s) {
        if (p == null || s.utility() < 2) return 0;
        boolean novice = p.rank() == Rank.NOVICE;
        return s.utility() == 3 && s.utilityChoice() == 1 ? (novice ? .12F : .18F) : novice ? .05F : .08F;
    }
    public static float healingBonus(net.minecraft.world.entity.player.Player player) {
        ItemStack armor = com.example.examplemod.inventory.ProjectYArmorStorage.loadFor(player).getArmor();
        if (ArmorDurability.protectionFactor(armor) <= 0.0F) return 0;
        return healingBonus(profile(armor), state(armor));
    }
    private static String name(ArmorProfile p, Branch b, int tier, int choice) {
        return switch (b) {
            case BALLISTICS -> tier == 1 ? "Арамидный пакет" : tier == 2 ? "Керамика Al₂O₃"
                    : choice == 0 ? "Карбид бора" : "Стальная кольчуга";
            case MUTANTS -> tier == 1 ? "Кевларовая подкладка" : tier == 2 ? "Полиэтилен СВМПЭ" : "Титановый каркас";
            case ANOMALY -> tier == 1 ? "Бутилкаучуковые швы" : tier == 2 ? "Фторопластовая мембрана"
                    : switch (environmentalChannels(p).get(Math.min(choice, environmentalChannels(p).size() - 1))) {
                        case 0 -> "Угольный сорбент"; case 2 -> "Вольфрамовый экран";
                        case 1 -> "Кремнезёмная ткань"; default -> "Ферритовый экран";
                    };
            case UTILITY -> tier == 1 ? "Эластичная стропа" : tier == 2 ? "Хитозановая подкладка"
                    : choice == 0 ? "Титановая фурнитура" : "Гемостатический пакет";
        };
    }
}
