package com.raidpack.compat.tacz;

import com.raidpack.client.GlassHoverCard;
import com.raidpack.client.GlassTheme;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IAttachment;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.api.modifier.JsonProperty;
import com.tacz.guns.config.common.GunConfig;
import com.tacz.guns.resource.pojo.data.attachment.Modifier;
import com.tacz.guns.resource.pojo.data.gun.InaccuracyType;
import com.tacz.guns.resource.pojo.data.gun.MoveSpeed;
import it.unimi.dsi.fastutil.Pair;
import net.minecraft.ChatFormatting;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.item.ItemStack;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Reads the active TaCZ pack data without invoking its vanilla tooltip renderer. */
public final class AttachmentHoverStats {
    private AttachmentHoverStats() {
    }

    public static String descriptionOf(ItemStack stack) {
        IAttachment attachment = IAttachment.getIAttachmentOrNull(stack);
        if (attachment == null) {
            return "";
        }
        return TimelessAPI.getClientAttachmentIndex(attachment.getAttachmentId(stack))
                .map(index -> index.getTooltipKey())
                .filter(key -> !key.isBlank() && I18n.exists(key))
                .map(key -> plain(Component.translatable(key)))
                .orElse("");
    }

    public static String headerMeta(ItemStack stack) {
        IAttachment attachment = IAttachment.getIAttachmentOrNull(stack);
        if (attachment == null) {
            return "";
        }
        return TimelessAPI.getClientAttachmentIndex(attachment.getAttachmentId(stack))
                .map(index -> index.getData())
                .filter(data -> data != null && Float.isFinite(data.getWeight()) && data.getWeight() > 0)
                .map(data -> Component.translatable("ui.raidpack.hover.weight").getString()
                        + " " + number(data.getWeight()))
                .orElse("");
    }

    public static void addRows(ItemStack stack, List<GlassHoverCard.Row> rows) {
        IAttachment attachment = IAttachment.getIAttachmentOrNull(stack);
        if (attachment == null) {
            return;
        }
        TimelessAPI.getClientAttachmentIndex(attachment.getAttachmentId(stack)).ifPresent(index -> {
            var data = index.getData();
            if (data == null) {
                return;
            }
            boolean hasBaseWeight = Float.isFinite(data.getWeight()) && data.getWeight() > 0;
            if (attachment.getType(stack) == AttachmentType.SCOPE && index.getZoom() != null) {
                StringBuilder zoom = new StringBuilder();
                for (float value : index.getZoom()) {
                    if (!Float.isFinite(value) || value <= 0) {
                        continue;
                    }
                    if (!zoom.isEmpty()) {
                        zoom.append(" / ");
                    }
                    zoom.append(number(value)).append('×');
                }
                if (!zoom.isEmpty()) {
                    rows.add(GlassHoverCard.row("ui.raidpack.hover.zoom",
                            zoom.toString(), GlassTheme.TEXT));
                }
            }
            if (data.getExtendedMagLevel() > 0) {
                // Capacity depends on the gun; the attachment only specifies its level.
                rows.add(GlassHoverCard.row("ui.raidpack.hover.magazine_level",
                        Integer.toString(data.getExtendedMagLevel()), GlassTheme.TEXT));
            }
            data.getModifier().entrySet().stream().sorted(Map.Entry.comparingByKey())
                    .forEach(entry -> addModifierRows(entry.getValue(), hasBaseWeight, rows));
        });
    }

    private static void addModifierRows(JsonProperty<?> property, boolean skipWeight, List<GlassHoverCard.Row> rows) {
        String weightLabel = Component.translatable("ui.raidpack.hover.weight").getString();
        boolean hasSoundDistanceRow = false;
        for (Component component : property.getComponents()) {
            String candidateKey = keyOf(component);
            if (candidateKey.contains("sound_distance")
                    && !relativeChange(property.getValue(), candidateKey).isEmpty()) {
                hasSoundDistanceRow = true;
                break;
            }
        }
        for (Component component : property.getComponents()) {
            String text = plain(component).strip();
            if (text.isBlank()) {
                continue;
            }
            String key = keyOf(component);
            String value = relativeChange(property.getValue(), key);
            boolean signed = text.startsWith("+") || text.startsWith("-") || text.startsWith("−");
            if (!signed) {
                GlassHoverCard.Tone tone = key.contains("silence")
                        ? GlassHoverCard.Tone.POSITIVE : GlassHoverCard.Tone.NEUTRAL;
                rows.add(GlassHoverCard.Row.of(
                        Component.translatable("ui.raidpack.hover.attachment_effect").getString(),
                        text, colorForTone(tone), tone));
                continue;
            }
            String label = key.contains("aim_inaccuracy")
                    ? Component.translatable("ui.raidpack.hover.aim_inaccuracy").getString()
                    : text.substring(1).strip();
            if (skipWeight && (key.contains(".weight.") || label.equalsIgnoreCase(weightLabel))) {
                continue;
            }
            // The silence flag has no magnitude of its own; the sound-distance row shows the numbers.
            if (key.endsWith(".silence")) {
                if (!hasSoundDistanceRow) {
                    rows.add(GlassHoverCard.Row.of(label, "+", colorForTone(GlassHoverCard.Tone.POSITIVE),
                            GlassHoverCard.Tone.POSITIVE));
                }
                continue;
            }
            if (value.isEmpty()) {
                continue;
            }
            GlassHoverCard.Tone tone = modifierTone(key, text, value);
            rows.add(GlassHoverCard.Row.of(label, value, colorForTone(tone), tone));
        }
    }

    static GlassHoverCard.Tone modifierTone(String key, String rawText, String value) {
        String lower = key == null ? "" : key.toLowerCase(java.util.Locale.ROOT);
        boolean hasNumericPlus = value != null && value.startsWith("+");
        boolean hasNumericMinus = value != null && (value.startsWith("-") || value.startsWith("−"));
        boolean increased;
        boolean decreased;
        if (hasNumericPlus || hasNumericMinus) {
            increased = hasNumericPlus;
            decreased = hasNumericMinus;
        } else {
            increased = lower.endsWith(".increase") || rawText.startsWith("+");
            decreased = lower.endsWith(".decrease")
                    || rawText.startsWith("-") || rawText.startsWith("−");
        }
        if (!increased && !decreased) {
            return GlassHoverCard.Tone.NEUTRAL;
        }
        // Penalties when higher: ADS time, spread/inaccuracy, recoil (pitch/yaw), weight, sound distance.
        if (lower.contains("aim_time") || lower.contains("ads_time") || lower.contains(".ads.")
                || lower.contains("inaccuracy") || lower.contains(".pitch.") || lower.contains(".yaw.")
                || lower.contains("recoil") || lower.contains("weight") || lower.contains("sound_distance")) {
            return decreased ? GlassHoverCard.Tone.POSITIVE : GlassHoverCard.Tone.NEGATIVE;
        }
        if (lower.contains("effective_range") || lower.contains("damage") || lower.contains("ads_speed")
                || lower.contains("aim_speed") || lower.contains("movement_speed") || lower.contains("reload_speed")
                || lower.contains("ammo_speed") || lower.contains("armor_ignore") || lower.contains("rpm")
                || lower.contains("fire_rate") || lower.contains("pierce") || lower.contains("head_shot")
                || lower.contains("headshot") || lower.contains("silence") || lower.contains("ignite")) {
            return increased ? GlassHoverCard.Tone.POSITIVE : GlassHoverCard.Tone.NEGATIVE;
        }
        return GlassHoverCard.Tone.NEUTRAL;
    }

    private static int colorForTone(GlassHoverCard.Tone tone) {
        return switch (tone) {
            case POSITIVE -> GlassHoverCard.POSITIVE_COLOR;
            case NEGATIVE -> GlassHoverCard.NEGATIVE_COLOR;
            case ACCENT -> GlassTheme.ACCENT;
            case NEUTRAL -> GlassTheme.TEXT;
        };
    }

    private static Modifier modifierOf(Object value, String key) {
        if (value instanceof Modifier modifier) {
            return modifier;
        }
        if (value instanceof Pair<?, ?> pair) {
            Object axis = key.contains(".pitch.") ? pair.left()
                    : key.contains(".yaw.") ? pair.right()
                    : key.contains("sound_distance") ? pair.left() : null;
            return axis instanceof Modifier modifier ? modifier : null;
        }
        if (value instanceof Map<?, ?> map) {
            InaccuracyType type = key.contains(".aim_inaccuracy.") ? InaccuracyType.AIM
                    : key.contains(".sneak_inaccuracy.") ? InaccuracyType.SNEAK
                    : key.contains(".lie_inaccuracy.") ? InaccuracyType.LIE
                    : key.contains(".inaccuracy.") ? InaccuracyType.STAND : null;
            Object entry = type == null ? null : map.get(type);
            return entry instanceof Modifier modifier ? modifier : null;
        }
        return null;
    }

    /**
     * Signed percent change for one tooltip row. Multiplicative terms are exact for any gun;
     * absolute terms and Lua functions are evaluated against the same reference base TaCZ
     * uses for its own tooltip signs, so every row shows a number instead of a bare arrow.
     */
    static String relativeChange(Object value, String key) {
        String safeKey = key == null ? "" : key;
        if (value instanceof MoveSpeed moveSpeed) {
            String lower = safeKey.toLowerCase(java.util.Locale.ROOT);
            float change = lower.contains("aim_speed") ? moveSpeed.getAimMultiplier()
                    : lower.contains("reload_speed") ? moveSpeed.getReloadMultiplier()
                    : lower.contains("movement_speed") ? moveSpeed.getBaseMultiplier() : 0F;
            return formatChange(change * 100);
        }
        Modifier modifier = modifierOf(value, safeKey);
        if (modifier == null || isZeroChange(modifier)) {
            return "";
        }
        double base = referenceBase(safeKey);
        double factor;
        String function = modifier.getFunction();
        if (function == null || function.isBlank()) {
            factor = (base + modifier.getAddend()) * Math.max(0, 1 + modifier.getPercent())
                    * Math.max(0, modifier.getMultiplier()) / base;
        } else {
            factor = evalFunction(modifier, base);
            if (!Double.isFinite(factor) || factor < 0) {
                factor = Math.max(0, 1 + modifier.getPercent()) * Math.max(0, modifier.getMultiplier());
            }
        }
        return formatChange((factor - 1) * 100);
    }



    /**
     * Evaluates a Lua function modifier the way TaCZ does: x is the pre-function
     * value, r the reference base, y the result. The bundled engine is asked first;
     * when it is not on the classpath (unit checks), a small interpreter for the
     * arithmetic/conditional subset runs instead, so the row still gets a number.
     */
    private static double evalFunction(Modifier modifier, double base) {
        String function = modifier.getFunction();
        if (function == null || function.isBlank()) {
            return (base + modifier.getAddend()) * Math.max(0, 1 + modifier.getPercent())
                    * Math.max(0, modifier.getMultiplier()) / base;
        }
        double pre = (base + modifier.getAddend()) * Math.max(0, 1 + modifier.getPercent())
                * Math.max(0, modifier.getMultiplier());
        Double engineResult = evalWithEngine(function, pre, base);
        if (engineResult != null) {
            return engineResult;
        }
        try {
            return LuaSubset.eval(function, pre, base) / base;
        } catch (Throwable error) {
            return Double.NaN;
        }
    }

    private static Double evalWithEngine(String function, double pre, double base) {
        try {
            Class<?> factory = Class.forName("org.luaj.vm2.script.LuaScriptEngineFactory");
            Object instance = factory.getDeclaredConstructor().newInstance();
            javax.script.ScriptEngine engine = (javax.script.ScriptEngine) factory
                    .getMethod("getScriptEngine").invoke(instance);
            engine.put("x", pre);
            engine.put("r", base);
            engine.eval(function.toLowerCase(Locale.ENGLISH));
            Object result = engine.get("y");
            return result instanceof Number number ? number.doubleValue() / base : null;
        } catch (Throwable error) {
            return null;
        }
    }

    /** Minimal Lua subset for pack function strings: numbers, x/r/y, if/then/else/end, comparisons, arithmetic. */
    private static final class LuaSubset {
        private final List<String> tokens;
        private int pos;
        private double x;
        private double r;
        private double y;

        private LuaSubset(List<String> tokens) {
            this.tokens = tokens;
        }

        static double eval(String source, double x, double r) {
            LuaSubset parser = new LuaSubset(tokenize(source));
            parser.x = x;
            parser.r = r;
            parser.y = Double.NaN;
            parser.program();
            return parser.y;
        }

        private void program() {
            while (pos < tokens.size()) {
                statement();
            }
        }

        private void statement() {
            String token = peek();
            if (token == null || token.equals("end") || token.equals("else")) {
                return;
            }
            if (token.equals("if")) {
                consume();
                boolean cond = condition();
                expect("then");
                if (cond) {
                    block();
                    if (peekIs("else")) {
                        consume();
                        skipBlock();
                    }
                } else {
                    skipBlock();
                    if (peekIs("else")) {
                        consume();
                        block();
                    }
                }
                expect("end");
                return;
            }
            if (token.equals("y") || token.equals("x") || token.equals("r")) {
                consume();
                expect("=");
                double value = expression();
                if (token.equals("y")) {
                    y = value;
                } else if (token.equals("x")) {
                    x = value;
                } else {
                    r = value;
                }
                return;
            }
            throw new IllegalArgumentException("Unsupported token: " + token);
        }

        private void block() {
            while (pos < tokens.size() && !peekIs("end") && !peekIs("else")) {
                statement();
            }
        }

        private void skipBlock() {
            int depth = 0;
            while (pos < tokens.size()) {
                String token = tokens.get(pos);
                if (token.equals("if")) {
                    depth++;
                } else if (token.equals("else") && depth == 0) {
                    return;
                } else if (token.equals("end")) {
                    if (depth == 0) {
                        return;
                    }
                    depth--;
                }
                pos++;
            }
        }

        private boolean condition() {
            if (peekIs("(")) {
                consume();
                boolean nested = condition();
                expect(")");
                return nested;
            }
            double left = expression();
            String op = next();
            double right = expression();
            return switch (op) {
                case ">" -> left > right;
                case ">=" -> left >= right;
                case "<" -> left < right;
                case "<=" -> left <= right;
                case "==" -> left == right;
                case "~=" -> left != right;
                default -> throw new IllegalArgumentException("Unsupported comparison: " + op);
            };
        }

        private double expression() {
            return additive();
        }

        private double additive() {
            double value = multiplicative();
            while (peekIs("+") || peekIs("-")) {
                String op = next();
                double rhs = multiplicative();
                value = op.equals("+") ? value + rhs : value - rhs;
            }
            return value;
        }

        private double multiplicative() {
            double value = unary();
            while (peekIs("*") || peekIs("/") || peekIs("%")) {
                String op = next();
                double rhs = unary();
                value = switch (op) {
                    case "*" -> value * rhs;
                    case "/" -> value / rhs;
                    default -> value % rhs;
                };
            }
            return value;
        }

        private double unary() {
            if (peekIs("-")) {
                consume();
                return -unary();
            }
            if (peekIs("(")) {
                consume();
                double value = expression();
                expect(")");
                return value;
            }
            String token = next();
            if (token.equals("x")) {
                return x;
            }
            if (token.equals("r")) {
                return r;
            }
            if (token.equals("y")) {
                return y;
            }
            return Double.parseDouble(token);
        }

        private String peek() {
            return pos < tokens.size() ? tokens.get(pos) : null;
        }

        private boolean peekIs(String value) {
            return value.equals(peek());
        }

        private String next() {
            if (pos >= tokens.size()) {
                throw new IllegalArgumentException("Unexpected end of function");
            }
            return tokens.get(pos++);
        }

        private void consume() {
            pos++;
        }

        private void expect(String value) {
            String token = next();
            if (!value.equals(token)) {
                throw new IllegalArgumentException("Expected " + value + " but got " + token);
            }
        }

        private static List<String> tokenize(String source) {
            List<String> out = new java.util.ArrayList<>();
            int i = 0;
            String lower = source.toLowerCase(Locale.ENGLISH);
            while (i < lower.length()) {
                char ch = lower.charAt(i);
                if (Character.isWhitespace(ch)) {
                    i++;
                    continue;
                }
                if (Character.isDigit(ch) || ch == '.') {
                    int start = i;
                    while (i < lower.length()
                            && (Character.isDigit(lower.charAt(i)) || lower.charAt(i) == '.')) {
                        i++;
                    }
                    out.add(lower.substring(start, i));
                    continue;
                }
                if (Character.isJavaIdentifierStart(ch)) {
                    int start = i;
                    while (i < lower.length() && Character.isJavaIdentifierPart(lower.charAt(i))) {
                        i++;
                    }
                    out.add(lower.substring(start, i));
                    continue;
                }
                if (ch == '>' || ch == '<' || ch == '=' || ch == '~') {
                    if (i + 1 < lower.length() && lower.charAt(i + 1) == '=') {
                        out.add(lower.substring(i, i + 2));
                        i += 2;
                    } else {
                        out.add(String.valueOf(ch));
                        i++;
                    }
                    continue;
                }
                out.add(String.valueOf(ch));
                i++;
            }
            return out;
        }
    }

    private static boolean isZeroChange(Modifier modifier) {
        return modifier.getAddend() == 0 && modifier.getPercent() == 0 && modifier.getMultiplier() == 1
                && (modifier.getFunction() == null || modifier.getFunction().isBlank());
    }

    private static String formatChange(double change) {
        if (!Double.isFinite(change) || Math.abs(change) < 0.005) {
            return "";
        }
        return (change > 0 ? "+" : "−") + number(Math.abs(change)) + "%";
    }

    /**
     * Reference stat TaCZ evaluates a modifier against when signing its tooltip rows
     * (its JsonProperty classes). Percent-only modifiers do not depend on the base.
     */
    private static double referenceBase(String key) {
        String lower = key == null ? "" : key.toLowerCase(java.util.Locale.ROOT);
        if (lower.contains("sound_distance")) {
            return soundDistanceBase();
        }
        if (lower.contains(".ads.")) {
            return 0.2;
        }
        if (lower.contains("inaccuracy")) {
            return 5.0;
        }
        if (lower.contains(".pitch.") || lower.contains(".yaw.") || lower.contains("recoil")) {
            return 1.0;
        }
        if (lower.contains("effective_range")) {
            return 25.0;
        }
        if (lower.contains("ammo_speed")) {
            return 300.0;
        }
        if (lower.contains("armor_ignore")) {
            return 0.5;
        }
        if (lower.contains("head_shot") || lower.contains("headshot")) {
            return 2.0;
        }
        if (lower.contains("damage")) {
            return 9.0;
        }
        if (lower.contains("rpm") || lower.contains("fire_rate")) {
            return 300.0;
        }
        if (lower.contains("pierce")) {
            return 5.0;
        }
        if (lower.contains("knockback")) {
            return 0.2;
        }
        if (lower.contains("weight")) {
            return 0.2;
        }
        return 1.0;
    }

    private static double soundDistanceBase() {
        try {
            Integer distance = GunConfig.DEFAULT_GUN_FIRE_SOUND_DISTANCE.get();
            return distance != null && distance > 0 ? distance : 64.0;
        } catch (Throwable error) {
            return 64.0;
        }
    }

    private static String keyOf(Component component) {
        return component.getContents() instanceof TranslatableContents translation
                ? translation.getKey() : "";
    }

    private static String number(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP)
                .stripTrailingZeros().toPlainString();
    }

    private static String plain(Component component) {
        String text = ChatFormatting.stripFormatting(component.getString());
        return text == null ? "" : text;
    }
}
