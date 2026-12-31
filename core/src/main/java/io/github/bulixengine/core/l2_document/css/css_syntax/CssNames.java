package io.github.bulixengine.core.l2_document.css.css_syntax;

import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.Block;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.ComponentValue;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.Function;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.Preserved;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.Token;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.Type;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;

/**
 * CSS の中の名前（{@code url()}・{@code src()}・{@code image-set()} の文字列・{@code @import}・{@code @font-face} の {@code src}）を、その CSS の
 * 名前から数えて、頁から見た名前にする（CSS Values 4 §4.5.1。BX-409）。ホストは今までどおり、頁から見た名前だけを受け取る。
 *
 * <p>そのまま通す名前: {@code #} で始まる（文書の中を指す）・空・{@code https:}・{@code data:}・名前空間つき（最初の {@code /} より前に {@code :} が
 * ある）。{@code /} で始まる名前は、CSS の名前が {@code https://…} の形のときだけ、その出所からの名前にする。</p>
 *
 * <p>{@code --*} の値は書いたまま持ち、使った宣言が {@code var()} を置き換えた後に、使った CSS から数える（Chrome と同じ）。</p>
 */
public final class CssNames {

    private CssNames() {}

    /**
     * CSS の名前 {@code sheet}（{@code <link>} の {@code href} など、頁から見た名前）の、中の名前を数える基準（問い合わせと断片を除いた名前）。
     * 頁から数える CSS（名前が無い・{@code data:}）は null。
     */
    public static @Nullable String base(@Nullable String sheet) {
        if (sheet == null) return null;
        String s = sheet.strip();
        if (s.isEmpty() || s.regionMatches(true, 0, "data:", 0, 5)) return null;
        return s.substring(0, pathEnd(s));
    }

    /** 名前 {@code name} を、基準 {@code base}（{@link #base}。null なら頁）から数えた、頁から見た名前。 */
    public static String resolve(@Nullable String base, String name) {
        if (base == null) return name;
        String n = name.strip();
        if (n.isEmpty() || n.charAt(0) == '#' || schemeEnd(n) > 0) return name;
        int scheme = schemeEnd(base);
        boolean origin = scheme > 0 && base.startsWith("//", scheme);
        int path = !origin ? scheme : base.indexOf('/', scheme + 2) < 0 ? base.length() : base.indexOf('/', scheme + 2);
        if (n.charAt(0) == '/') return !origin ? name : n.startsWith("//") ? base.substring(0, scheme) + n : base.substring(0, path) + n;
        if (n.charAt(0) == '?') return base + n;
        int end = pathEnd(n), slash = base.lastIndexOf('/');
        String folder = slash >= path ? base.substring(path, slash + 1) : origin ? "/" : "";
        return base.substring(0, path) + withoutDots(folder + n.substring(0, end)) + n.substring(end);
    }

    /** 道筋の終わり（{@code ?} か {@code #} の位置。無ければ長さ）。 */
    private static int pathEnd(String s) {
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) == '?' || s.charAt(i) == '#') return i;
        return s.length();
    }

    /** {@code https:}・{@code ns:} などの、{@code :} の次の位置。無ければ 0。 */
    private static int schemeEnd(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == ':') return i == 0 ? 0 : i + 1;
            if (c == '/' || c == '?' || c == '#') return 0;
        }
        return 0;
    }

    /** 道筋の {@code .} と {@code ..} を解く。頁より上へ出る分の {@code ..} は残す（{@code /} で始まる道筋では捨てる）。 */
    private static String withoutDots(String path) {
        if (!path.startsWith(".") && !path.contains("/.")) return path;
        boolean rooted = path.startsWith("/");
        String[] parts = path.substring(rooted ? 1 : 0).split("/", -1);
        Deque<String> out = new ArrayDeque<>();
        for (int i = 0; i < parts.length; i++) {
            boolean up = parts[i].equals("..");
            if (!up && !parts[i].equals(".")) {
                out.addLast(parts[i]);
                continue;
            }
            if (up) {
                if (!out.isEmpty() && !out.peekLast().equals("..")) out.removeLast();
                else if (!rooted) out.addLast("..");
            }
            if (i == parts.length - 1) out.addLast(""); // 置き場そのものを指す名前は / で終わる
        }
        return (rooted ? "/" : "") + String.join("/", out);
    }

    // ---- 値の中の名前

    /** 読んだ値 {@code values} の中の名前を、基準 {@code base} から数えた列（変わらなければ同じ列）。 */
    public static List<ComponentValue> rebase(@Nullable String base, List<ComponentValue> values) {
        return base == null ? values : rebase(base, values, false);
    }

    /** 字句 {@code text}（{@code var()} を置き換えた値）の中の名前を、基準 {@code base} から数えた字句（null は null）。名前が無ければ読まない。 */
    public static @Nullable String rebase(@Nullable String base, @Nullable String text) {
        if (base == null || text == null || !mayName(text)) return text;
        List<ComponentValue> values = CssSyntax.parseComponentValues(text), out = rebase(base, values, false);
        return out == values ? text : CssSyntax.serialize(out);
    }

    private static boolean mayName(String text) {
        String t = text.toLowerCase(Locale.ROOT);
        return t.contains("url(") || t.contains("src(") || t.contains("image-set(");
    }

    /** {@code strings} なら、並びの文字列も名前（{@code url("…")}・{@code image-set("…" 1x)}）。 */
    private static List<ComponentValue> rebase(String base, List<ComponentValue> values, boolean strings) {
        List<ComponentValue> out = null;
        for (int i = 0; i < values.size(); i++) {
            ComponentValue v = values.get(i), r = rebase(base, v, strings);
            if (r != v && out == null) out = new ArrayList<>(values);
            if (r != v) out.set(i, r);
        }
        return out == null ? values : out;
    }

    private static ComponentValue rebase(String base, ComponentValue v, boolean strings) {
        switch (v) {
            case Preserved p -> {
                Token t = p.token();
                if (t.type() != Type.URL && !(strings && t.type() == Type.STRING)) return v;
                String name = resolve(base, t.value());
                if (name.equals(t.value())) return v;
                StringBuilder text = new StringBuilder(name.length() + 8);
                CssSerialization.appendString(text, name);
                Token string = new Token(Type.STRING, name, 0, "", false, text.toString(), t.start(), t.end());
                if (t.type() == Type.STRING) return new Preserved(string);
                return plain(name) ? new Preserved(new Token(Type.URL, name, 0, "", false, "url(" + name + ")", t.start(), t.end()))
                        : new Function("url", List.of(new Preserved(string)), t.start(), t.end());
            }
            case Function f -> {
                boolean names = f.is("url") || f.is("src") || f.is("image-set") || f.is("-webkit-image-set");
                List<ComponentValue> args = rebase(base, f.args(), names);
                return args == f.args() ? v : new Function(f.name(), args, f.start(), f.end());
            }
            case Block b -> {
                List<ComponentValue> body = rebase(base, b.body(), false);
                return body == b.body() ? v : new Block(b.open(), body, b.start(), b.end());
            }
        }
    }

    /** 引用符の無い {@code url()} にそのまま書ける名前か（空白・引用符・括弧・{@code \}・制御文字を持たない）。 */
    private static boolean plain(String name) {
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c <= ' ' || c == 0x7F || c == '"' || c == '\'' || c == '(' || c == ')' || c == '\\') return false;
        }
        return true;
    }
}
