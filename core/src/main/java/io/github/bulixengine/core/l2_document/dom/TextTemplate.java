package io.github.bulixengine.core.l2_document.dom;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.Nullable;

/**
 * {@code {{…}}} を含む字句を読み解いた物（不変）。{@code {{名前}}} はその値、{@code {{i18n:キー, 引数…}}} は翻訳（引数は名前か、引用符で囲んだ字句）、
 * {@code {{名前|i18n}}} は値をキーにした翻訳になる。値の無い名前と、翻訳の差し込まれていないビューの {@code i18n} は、書かれたまま残る。ホストが解く
 * {@code {{@…}}} は読まない。
 */
final class TextTemplate {
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{([^}]+)}}");

    /** 差し込み 1 つ（値が決まらなければ null）。 */
    private interface Hole {
        @Nullable
        String in(Scope scope);
    }

    /** 差し込みと、それぞれの書かれた字句・前にある字句。最後の差し込みの後の字句は {@link #tail}。 */
    private final Hole[] holes;
    private final String[] written, before;
    private final String tail;

    private TextTemplate(Hole[] holes, String[] written, String[] before, String tail) {
        this.holes = holes;
        this.written = written;
        this.before = before;
        this.tail = tail;
    }

    /** {@code text} を読み解き、読む値の名前を {@code keys} へ渡す。 */
    static TextTemplate of(String text, Consumer<String> keys) {
        List<Hole> holes = new ArrayList<>();
        List<String> written = new ArrayList<>(), before = new ArrayList<>();
        Matcher m = PLACEHOLDER.matcher(text);
        int at = 0;
        while (m.find()) {
            Hole hole = hole(m.group(1).trim(), keys);
            if (hole == null) continue; // 書かれたまま残る
            holes.add(hole);
            written.add(m.group());
            before.add(text.substring(at, m.start()));
            at = m.end();
        }
        return new TextTemplate(holes.toArray(Hole[]::new), written.toArray(String[]::new), before.toArray(String[]::new), text.substring(at));
    }

    @Nullable
    private static Hole hole(String expr, Consumer<String> keys) {
        if (expr.startsWith("@") || expr.isEmpty()) return null;
        if (expr.startsWith("i18n:")) {
            List<String> parts = arguments(expr.substring("i18n:".length()));
            String key = parts.getFirst();
            if (parts.size() == 1) return scope -> translate(key);
            List<String> args = List.copyOf(parts.subList(1, parts.size()));
            for (String a : args) if (!quoted(a)) keys.accept(a);
            return scope -> {
                var formatter = BindingHooks.current().i18nFormatter();
                return formatter != null ? formatter.apply(key, args.stream().map(a -> argument(a, scope)).toArray()) : null;
            };
        }
        if (expr.contains("|") && expr.toLowerCase(Locale.ROOT).endsWith("i18n")) {
            String name = expr.substring(0, expr.indexOf('|')).trim().replaceAll("^['\"]+|['\"]+$", "");
            keys.accept(name);
            return scope -> {
                String key = scope.get(name);
                return translate(key != null ? key : name);
            };
        }
        keys.accept(expr);
        return scope -> scope.get(expr);
    }

    /** {@code キー, 引数, 引数} を分ける（引用符で囲んだ中のカンマは区切りにしない）。 */
    private static List<String> arguments(String body) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        char quote = 0;
        for (int i = 0; i < body.length(); i++) {
            char c = body.charAt(i);
            if (quote == 0 && c == ',') {
                out.add(cur.toString().trim());
                cur.setLength(0);
                continue;
            }
            if (quote != 0 && c == quote) quote = 0;
            else if (quote == 0 && (c == '\'' || c == '"')) quote = c;
            cur.append(c);
        }
        out.add(cur.toString().trim());
        return out;
    }

    private static boolean quoted(String arg) {
        return arg.length() >= 2 && (arg.charAt(0) == '\'' || arg.charAt(0) == '"') && arg.charAt(arg.length() - 1) == arg.charAt(0);
    }

    /** 引数の値: 引用符で囲んだ中身、値のある名前ならその値、それ以外は書かれたまま。 */
    private static String argument(String arg, Scope scope) {
        if (quoted(arg)) return arg.substring(1, arg.length() - 1);
        String value = scope.get(arg);
        return value != null ? value : arg;
    }

    /** {@code key} の翻訳（翻訳が差し込まれていなければ null）。 */
    @Nullable
    static String translate(String key) {
        var resolver = BindingHooks.current().i18nResolver();
        return resolver != null ? resolver.apply(key) : null;
    }

    String in(Scope scope) {
        if (holes.length == 0) return tail;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < holes.length; i++) {
            String value = holes[i].in(scope);
            sb.append(before[i]).append(value != null ? value : written[i]);
        }
        return sb.append(tail).toString();
    }
}
