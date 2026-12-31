package io.github.bulixengine.core.l2_document.css.style_derivation;

import io.github.bulixengine.core.l2_document.css.computed_style.StyleTable;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax;
import io.github.bulixengine.core.l2_document.css.css_syntax.Substitutions;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Function;

/**
 * カスタムプロパティの参照（{@code var()}）と環境変数（{@code env()}。CSS Environment Variables 1）を解く（BX-240A で
 * {@code StyleResolver} の入れ子から最上位へ出した。{@code env()} は BX-317A）。{@code var()} の参照先は呼び出し側が渡す引き当て
 * （要素自身の表〈{@code :root} の変数は継承で届く〉→ 埋め込み側の環境変数）、{@code env()} は埋め込み側の環境変数 → UA の既定
 * （{@link #uaEnvironment}）で、循環・未定義・長すぎる置換は算出時に無効（null）。関数名は大文字小文字を区別しない。
 */
public final class VarResolver {

    /** 置換結果がこの長さを超えたら無効にする（{@code --a: var(--b) var(--b)} の倍々ゲーム対策）。 */
    private static final int MAX_LENGTH = 65536;

    private final Function<String, String> lookup;
    /** 解いた値を、登録済みのプロパティの型で算出値にする（登録が無ければそのまま返す）。 */
    private final java.util.function.BiFunction<String, String, String> finisher;
    /** 環境変数の名前（{@code safe-area-inset-top} など）→ 値。未定義なら null。 */
    private final Function<String, String> environment;

    /**
     * @param lookup カスタムプロパティ名（{@code --x}）→ 置換前の値。未定義なら null
     */
    VarResolver(Function<String, String> lookup) {
        this(lookup, (name, resolved) -> resolved, VarResolver::uaEnvironment);
    }

    VarResolver(Function<String, String> lookup, java.util.function.BiFunction<String, String, String> finisher,
                Function<String, String> environment) {
        this.lookup = lookup;
        this.finisher = finisher;
        this.environment = environment;
    }

    /**
     * 表 {@code table} のカスタムプロパティ → 埋め込み側の環境変数 {@code env}（null なら無い。{@code --name} を {@code name} で引く）の順に引く解き手。
     * {@code env()} は埋め込み側の環境変数 → UA の既定。
     */
    public static VarResolver of(StyleTable table, java.util.Map<String, String> env, java.util.function.BiFunction<String, String, String> finisher) {
        return of(table::custom, env, finisher);
    }

    /** {@link #of(StyleTable, java.util.Map, java.util.function.BiFunction)} の、カスタムプロパティを {@code custom} で引く版。 */
    static VarResolver of(Function<String, String> custom, java.util.Map<String, String> env, java.util.function.BiFunction<String, String, String> finisher) {
        return new VarResolver(name -> {
            String v = custom.apply(name);
            if (v == null && env != null) v = env.get(name.substring(2));
            // 空のカスタムプロパティ（--x:;）は空の値で、未定義ではない（フォールバックは効かない。CSS Variables 1 §2）
            return v == null ? null : v.isBlank() ? "" : v;
        }, finisher, name -> {
            String v = env != null ? env.get(name) : null;
            return v != null ? v : uaEnvironment(name);
        });
    }

    /**
     * UA が定める環境変数（CSS Environment Variables 1 §3）。窓に切り欠きも画面上の鍵盤も無いので、安全域と鍵盤の寸法は 0。
     * ほかの名前は未定義（null）で、{@code env()} のフォールバックが効く。
     */
    static String uaEnvironment(String name) {
        return switch (name) {
            case "safe-area-inset-top", "safe-area-inset-right", "safe-area-inset-bottom", "safe-area-inset-left",
                 "safe-area-max-inset-top", "safe-area-max-inset-right", "safe-area-max-inset-bottom", "safe-area-max-inset-left",
                 "keyboard-inset-top", "keyboard-inset-right", "keyboard-inset-bottom", "keyboard-inset-left",
                 "keyboard-inset-width", "keyboard-inset-height" -> "0px";
            case "preferred-text-scale" -> "1";
            default -> null;
        };
    }

    /** {@code var()} を含まない値に置き換える。算出時に無効なら null。 */
    public String substitute(String value) {
        return substitute(value, new HashSet<>());
    }

    /** カスタムプロパティ {@code name} の算出値（参照を解いた値）。循環・未定義なら null。 */
    public String resolveCustomProperty(String name) {
        return resolveVariable(name, new HashSet<>());
    }

    private String substitute(String value, Set<String> resolving) {
        if (value == null) return null;
        if (!Substitutions.resolvable(value)) return value;

        StringBuilder out = new StringBuilder();
        int i = 0;
        int len = value.length();
        while (i < len) {
            int var = Substitutions.indexOf(value, "var", i);
            int env = Substitutions.indexOf(value, "env", i);
            int start = var < 0 ? env : env < 0 ? var : Math.min(var, env);
            if (start < 0) {
                out.append(value, i, len);
                break;
            }
            boolean isEnv = start == env;
            out.append(value, i, start);
            int open = start + 3; // "var" / "env" の後ろの '('
            int close = matchingParen(value, open);
            if (close < 0) return null; // 閉じていない var( は構文として無効

            String args = value.substring(open + 1, close);
            int comma = topLevelComma(args);
            String name = (comma >= 0 ? args.substring(0, comma) : args).trim();
            // フォールバックは空でもよい（var(--x,) は空の値。CSS Variables 1 §3）
            String fallback = comma >= 0 ? args.substring(comma + 1).trim() : null;
            String resolved;
            if (isEnv) {
                // env(<custom-ident> <integer>*, <fallback>?)。添字つきの変数（viewport-segment-*）は持たない
                if (name.isEmpty() || name.startsWith("--") || name.indexOf(' ') >= 0 || !CssSyntax.startsIdentifier(name, 0)) {
                    return null;
                }
                resolved = environment.apply(name);
            } else {
                if (!name.startsWith("--")) return null;
                resolved = resolveVariable(name, resolving);
            }
            if (resolved == null && fallback != null) resolved = substitute(fallback, resolving);
            if (resolved == null) return null;

            out.append(resolved);
            if (out.length() > MAX_LENGTH) return null;
            i = close + 1;
        }
        return out.toString();
    }

    private String resolveVariable(String name, Set<String> resolving) {
        if (!resolving.add(name)) return null; // 循環
        try {
            String raw = lookup.apply(name);
            String substituted = raw == null ? null : substitute(raw, resolving);
            return finisher.apply(name, substituted);
        } finally {
            resolving.remove(name);
        }
    }

    /** 値 {@code value} の {@code var()}・{@code env()} が名指す変数の名前を {@code out} へ集める（フォールバックの中の参照を含む）。 */
    static void names(String value, Set<String> out) {
        for (String function : new String[]{"var", "env"}) {
            for (int at = Substitutions.indexOf(value, function, 0); at >= 0; at = Substitutions.indexOf(value, function, at + 3)) {
                int open = at + 3, close = matchingParen(value, open);
                String args = value.substring(open + 1, close < 0 ? value.length() : close);
                int comma = topLevelComma(args);
                out.add((comma >= 0 ? args.substring(0, comma) : args).trim());
            }
        }
    }

    private static int matchingParen(String s, int open) {
        int depth = 0;
        char quote = 0;
        for (int i = open; i < s.length(); i++) {
            char c = s.charAt(i);
            if (quote != 0) {
                if (c == quote) quote = 0;
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '(') {
                depth++;
            } else if (c == ')') {
                depth--;
                if (depth == 0) return i;
            }
        }
        return -1;
    }

    private static int topLevelComma(String s) {
        int depth = 0;
        char quote = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (quote != 0) {
                if (c == quote) quote = 0;
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '(') {
                depth++;
            } else if (c == ')') {
                depth--;
            } else if (c == ',' && depth == 0) {
                return i;
            }
        }
        return -1;
    }
}
