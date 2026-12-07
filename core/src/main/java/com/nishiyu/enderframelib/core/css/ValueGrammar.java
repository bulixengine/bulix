package com.nishiyu.enderframelib.core.css;

import com.nishiyu.enderframelib.core.css.CssSyntax.ComponentValue;
import com.nishiyu.enderframelib.core.css.CssSyntax.Token;
import com.nishiyu.enderframelib.core.css.CssSyntax.Type;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;

/**
 * CSS の値定義の記法（CSS Values 4 §2）で書いた文法と、宣言の値の照合（M7-2a。計画書 §1.3 決定 CR）。プロパティの文法は宣言の表
 * （{@code core/src/cssgen} の {@code PropertySpecs}）に書き、解析のときに {@link CompiledDeclarations#accepts} がここで照合する。
 *
 * <p>書ける記法: キーワード（{@code auto}）・型（{@code <length>}・範囲つき {@code <length [0,∞]>}・名前つきの生成規則
 * {@code <position>}・プロパティの文法 {@code <'border-width'>}・語を除く {@code <custom-ident except none>}）・字句 {@code ,} と
 * {@code /}・関数 {@code fit-content( <length-percentage> )}・角括弧 {@code [ ]}・組み合わせ（並び・{@code &&}・{@code ||}・{@code |}。
 * この順に強く結ぶ）・回数（{@code ?} {@code *} {@code +} {@code #} {@code {m,n}} {@code #{m,n}}）・空でない群 {@code !}。</p>
 *
 * <p>照合は空白を除いた値の並びで、後戻りしながら全体に合う読み方を探す（値は短いので、組み合わせの数で困らない）。
 * 文法は不変で、ビューやスレッドをまたいで共有する。</p>
 */
public final class ValueGrammar {

    /** 文法の節。 */
    sealed interface Node permits Keyword, Literal, TypeRef, Func, Seq, AnyOrder, OneOf, Repeat, NonEmpty {}

    record Keyword(String word) implements Node {}

    /** {@code ,} か {@code /}。 */
    record Literal(char c) implements Node {}

    /** 型・生成規則・プロパティの文法への参照。{@code min}/{@code max} は数の範囲、{@code except} は {@code <custom-ident>} から除く語。 */
    record TypeRef(String name, double min, double max, Set<String> except, boolean property) implements Node {}

    record Func(String name, Node body) implements Node {}

    record Seq(List<Node> items) implements Node {}

    /** {@code &&}（{@code all}）と {@code ||}: 順不同で、{@code &&} は全部、{@code ||} は 1 つ以上（どれも高々 1 回）。 */
    record AnyOrder(List<Node> items, boolean all) implements Node {}

    record OneOf(List<Node> items) implements Node {}

    record Repeat(Node item, int min, int max, boolean comma) implements Node {}

    record NonEmpty(Node item) implements Node {}

    private final String source;
    private final Node root;
    /** 最上位の選択肢にあるキーワード（小文字）。値がそのどれか 1 語なら、字句に分けずに合うと決める（解析の確保を減らす近道）。 */
    private final String[] plainKeywords;

    private ValueGrammar(String source, Node root) {
        this.source = source;
        this.root = root;
        List<String> words = new ArrayList<>();
        for (Node n : root instanceof OneOf o ? o.items() : List.of(root)) {
            if (n instanceof Keyword kw) words.add(kw.word().toLowerCase(Locale.ROOT));
        }
        this.plainKeywords = words.toArray(new String[0]);
    }

    /** 文法の文字列を読む。書き誤りは例外（宣言の表の誤りなので、登録表の初期化で止める）。 */
    public static ValueGrammar of(String syntax) {
        Parser p = new Parser(syntax);
        Node n = p.alternatives();
        if (p.pos != p.s.length()) throw p.error("読めない字句");
        return new ValueGrammar(syntax, n);
    }

    /** 値の文字列が文法に合うか。 */
    public boolean matches(String value) {
        if (value == null) return false;
        for (String word : plainKeywords) {
            if (isWord(value, word)) return true;
        }
        return matches(CssSyntax.parseComponentValues(value));
    }

    /** {@code value} が前後の空白を除いて語 {@code word}（小文字）そのものか（大文字小文字は問わない。確保しない）。 */
    private static boolean isWord(String value, String word) {
        int s = 0, e = value.length();
        while (s < e && value.charAt(s) <= ' ') s++;
        while (e > s && value.charAt(e - 1) <= ' ') e--;
        return e - s == word.length() && value.regionMatches(true, s, word, 0, word.length());
    }

    /** 値の並びが文法に合うか（空白は読み飛ばす）。 */
    public boolean matches(List<ComponentValue> values) {
        ComponentValue[] in = withoutWhitespace(values);
        return in.length > 0 && match(root, in, 0, p -> p == in.length);
    }

    Node root() {
        return root;
    }

    /** 参照している型・生成規則・プロパティの名前を {@code out} へ渡す（表の検査用）。 */
    void references(Consumer<TypeRef> out) {
        references(root, out);
    }

    private static void references(Node n, Consumer<TypeRef> out) {
        switch (n) {
            case TypeRef t -> out.accept(t);
            case Func f -> references(f.body(), out);
            case Seq s -> s.items().forEach(i -> references(i, out));
            case AnyOrder a -> a.items().forEach(i -> references(i, out));
            case OneOf o -> o.items().forEach(i -> references(i, out));
            case Repeat r -> references(r.item(), out);
            case NonEmpty e -> references(e.item(), out);
            default -> { }
        }
    }

    @Override
    public String toString() {
        return source;
    }

    static ComponentValue[] withoutWhitespace(List<ComponentValue> values) {
        int n = 0;
        for (ComponentValue v : values) if (!CssSyntax.isWhitespace(v)) n++;
        ComponentValue[] out = new ComponentValue[n];
        int i = 0;
        for (ComponentValue v : values) if (!CssSyntax.isWhitespace(v)) out[i++] = v;
        return out;
    }

    // ==========================================
    // 照合（続きを渡す後戻り）
    // ==========================================

    @FunctionalInterface
    interface Cont {
        boolean at(int pos);
    }

    static boolean match(Node node, ComponentValue[] in, int pos, Cont k) {
        return switch (node) {
            case Keyword kw -> pos < in.length && isIdent(in[pos], kw.word()) && k.at(pos + 1);
            case Literal lit -> pos < in.length && isLiteral(in[pos], lit.c()) && k.at(pos + 1);
            case TypeRef t -> matchType(t, in, pos, k);
            case Func f -> pos < in.length && in[pos] instanceof CssSyntax.Function fn && fn.name().equalsIgnoreCase(f.name())
                    && matchAll(f.body(), withoutWhitespace(fn.args())) && k.at(pos + 1);
            case Seq s -> seq(s.items(), 0, in, pos, k);
            case OneOf o -> {
                for (Node item : o.items()) {
                    if (match(item, in, pos, k)) yield true;
                }
                yield false;
            }
            case AnyOrder a -> anyOrder(a, 0, 0, in, pos, k);
            case Repeat r -> repeat(r, 0, in, pos, k);
            case NonEmpty e -> match(e.item(), in, pos, p -> p > pos && k.at(p));
        };
    }

    /**
     * 文法の中の長さと割合の型（{@code <length>}・{@code <length-percentage>}・{@code <percentage>}。生成規則とプロパティの参照を
     * たどる）が 1 つ以上あり、どれも下限が 0 以上か。算出値の数式の負の結果を 0 に丸めてよいプロパティ（{@link CalcSimplifier}）。
     */
    static boolean lengthsNonNegative(Node root) {
        int[] found = {0};
        return nonNegative(root, new java.util.HashSet<>(), found) && found[0] > 0;
    }

    private static boolean nonNegative(Node n, Set<String> seen, int[] found) {
        return switch (n) {
            case TypeRef t when t.property() -> {
                if (!seen.add("'" + t.name())) yield true;
                PropertyRegistry.Property p = PropertyRegistry.get(t.name());
                yield p == null || p.grammar() == null || nonNegative(p.grammar().root, seen, found);
            }
            case TypeRef t when ValueTypes.production(t.name()) != null ->
                    !seen.add(t.name()) || nonNegative(ValueTypes.production(t.name()), seen, found);
            case TypeRef t -> {
                boolean lengthLike = t.name().equals("length") || t.name().equals("length-percentage") || t.name().equals("percentage");
                if (lengthLike) found[0]++;
                yield !lengthLike || t.min() >= 0;
            }
            case Func f -> nonNegative(f.body(), seen, found);
            case Seq s -> s.items().stream().allMatch(i -> nonNegative(i, seen, found));
            case AnyOrder a -> a.items().stream().allMatch(i -> nonNegative(i, seen, found));
            case OneOf o -> o.items().stream().allMatch(i -> nonNegative(i, seen, found));
            case Repeat r -> nonNegative(r.item(), seen, found);
            case NonEmpty e -> nonNegative(e.item(), seen, found);
            case Keyword k -> true;
            case Literal l -> true;
        };
    }

    /** {@code node} が並び全体に合うか。 */
    static boolean matchAll(Node node, ComponentValue[] in) {
        return match(node, in, 0, p -> p == in.length);
    }

    private static boolean matchType(TypeRef t, ComponentValue[] in, int pos, Cont k) {
        if (t.property()) {
            PropertyRegistry.Property p = PropertyRegistry.get(t.name());
            ValueGrammar g = p != null ? p.grammar() : null;
            if (g == null) throw new IllegalStateException("文法の無いプロパティを参照した: " + t.name());
            return match(g.root, in, pos, k);
        }
        Node production = ValueTypes.production(t.name());
        if (production != null) return match(production, in, pos, k);
        return pos < in.length && ValueTypes.one(t, in[pos]) && k.at(pos + 1);
    }

    private static boolean seq(List<Node> items, int i, ComponentValue[] in, int pos, Cont k) {
        if (i == items.size()) return k.at(pos);
        return match(items.get(i), in, pos, p -> seq(items, i + 1, in, p, k));
    }

    private static boolean anyOrder(AnyOrder a, int used, int count, ComponentValue[] in, int pos, Cont k) {
        int n = a.items().size();
        if ((a.all() ? used == (1 << n) - 1 : count > 0) && k.at(pos)) return true;
        for (int i = 0; i < n; i++) {
            if ((used & (1 << i)) != 0) continue;
            int next = used | (1 << i);
            if (match(a.items().get(i), in, pos, p -> anyOrder(a, next, count + 1, in, p, k))) return true;
        }
        return false;
    }

    private static boolean repeat(Repeat r, int count, ComponentValue[] in, int pos, Cont k) {
        if (count < r.max()) {
            int start = pos;
            if (r.comma() && count > 0) {
                if (pos >= in.length || !isLiteral(in[pos], ',')) return count >= r.min() && k.at(pos);
                start = pos + 1;
            }
            int from = start;
            if (match(r.item(), in, from, p -> p > from && repeat(r, count + 1, in, p, k))) return true;
        }
        return count >= r.min() && k.at(pos);
    }

    static boolean isIdent(ComponentValue v, String word) {
        Token t = CssSyntax.tokenOf(v);
        return t != null && t.type() == Type.IDENT && t.value().equalsIgnoreCase(word);
    }

    private static boolean isLiteral(ComponentValue v, char c) {
        Token t = CssSyntax.tokenOf(v);
        if (t == null) return false;
        return c == ',' ? t.type() == Type.COMMA : t.isDelim(c);
    }

    // ==========================================
    // 文法の読み取り
    // ==========================================

    private static final class Parser {
        final String s;
        int pos;

        Parser(String s) {
            this.s = s;
        }

        IllegalArgumentException error(String what) {
            return new IllegalArgumentException("文法の書き誤り（" + what + "）: " + s + " の位置 " + pos);
        }

        /** {@code a | b | c}（最も弱い結び）。 */
        Node alternatives() {
            List<Node> items = new ArrayList<>();
            items.add(anyOrder(false));
            while (eat("|")) items.add(anyOrder(false));
            return items.size() == 1 ? items.getFirst() : new OneOf(List.copyOf(items));
        }

        /** {@code ||}（{@code all} なら {@code &&}）。{@code ||} の項は {@code &&} の結び。 */
        Node anyOrder(boolean all) {
            List<Node> items = new ArrayList<>();
            items.add(all ? sequence() : anyOrder(true));
            String op = all ? "&&" : "||";
            while (eat(op)) items.add(all ? sequence() : anyOrder(true));
            if (items.size() > 30) throw error("順不同の項が多すぎる");
            return items.size() == 1 ? items.getFirst() : new AnyOrder(List.copyOf(items), all);
        }

        Node sequence() {
            List<Node> items = new ArrayList<>();
            while (true) {
                skipSpace();
                if (pos >= s.length() || s.charAt(pos) == '|' || peek("&&") || s.charAt(pos) == ']' || s.charAt(pos) == ')') break;
                items.add(multiplied(primary()));
            }
            if (items.isEmpty()) throw error("項が無い");
            return items.size() == 1 ? items.getFirst() : new Seq(List.copyOf(items));
        }

        Node primary() {
            skipSpace();
            char c = s.charAt(pos);
            if (c == '[') {
                pos++;
                Node inner = alternatives();
                skipSpace();
                if (!eat("]")) throw error("] が無い");
                return inner;
            }
            if (c == '<') return typeRef();
            if (c == ',' || c == '/') {
                pos++;
                return new Literal(c);
            }
            int start = pos;
            while (pos < s.length() && isNameChar(s.charAt(pos))) pos++;
            if (pos == start) throw error("名前が無い");
            String word = s.substring(start, pos);
            if (pos < s.length() && s.charAt(pos) == '(') {
                pos++;
                skipSpace();
                Node body = s.charAt(pos) == ')' ? new Seq(List.of()) : alternatives();
                skipSpace();
                if (!eat(")")) throw error(") が無い");
                return new Func(word, body);
            }
            return new Keyword(word.toLowerCase(Locale.ROOT));
        }

        Node typeRef() {
            int close = s.indexOf('>', pos);
            if (close < 0) throw error("> が無い");
            String body = s.substring(pos + 1, close).trim();
            pos = close + 1;
            if (body.startsWith("'")) {
                if (!body.endsWith("'") || body.length() < 3) throw error("プロパティの名前の引用");
                return new TypeRef(body.substring(1, body.length() - 1), 0, 0, Set.of(), true);
            }
            double min = Double.NEGATIVE_INFINITY, max = Double.POSITIVE_INFINITY;
            Set<String> except = Set.of();
            String name = body;
            int bracket = body.indexOf('[');
            int exceptAt = body.indexOf(" except ");
            if (bracket > 0) {
                name = body.substring(0, bracket).trim();
                String[] range = body.substring(bracket + 1, body.indexOf(']')).split(",");
                min = bound(range[0]);
                max = bound(range[1]);
            } else if (exceptAt > 0) {
                name = body.substring(0, exceptAt).trim();
                except = Set.of(body.substring(exceptAt + 8).trim().toLowerCase(Locale.ROOT).split("\\s+"));
            }
            return new TypeRef(name, min, max, except, false);
        }

        private double bound(String b) {
            String t = b.trim();
            return switch (t) {
                case "∞", "inf" -> Double.POSITIVE_INFINITY;
                case "-∞", "-inf" -> Double.NEGATIVE_INFINITY;
                default -> Double.parseDouble(t);
            };
        }

        Node multiplied(Node n) {
            while (pos < s.length()) {
                char c = s.charAt(pos);
                if (c == '?') {
                    pos++;
                    n = new Repeat(n, 0, 1, false);
                } else if (c == '*') {
                    pos++;
                    n = new Repeat(n, 0, Integer.MAX_VALUE, false);
                } else if (c == '+') {
                    pos++;
                    n = new Repeat(n, 1, Integer.MAX_VALUE, false);
                } else if (c == '#') {
                    pos++;
                    if (pos < s.length() && s.charAt(pos) == '{') {
                        int[] r = braces();
                        n = new Repeat(n, r[0], r[1], true);
                    } else {
                        n = new Repeat(n, 1, Integer.MAX_VALUE, true);
                    }
                } else if (c == '{') {
                    int[] r = braces();
                    n = new Repeat(n, r[0], r[1], false);
                } else if (c == '!') {
                    pos++;
                    n = new NonEmpty(n);
                } else {
                    break;
                }
            }
            return n;
        }

        private int[] braces() {
            int close = s.indexOf('}', pos);
            String[] parts = s.substring(pos + 1, close).split(",", -1);
            pos = close + 1;
            int min = Integer.parseInt(parts[0].trim());
            int max = parts.length == 1 ? min : parts[1].isBlank() ? Integer.MAX_VALUE : Integer.parseInt(parts[1].trim());
            return new int[]{min, max};
        }

        private static boolean isNameChar(char c) {
            return Character.isLetterOrDigit(c) || c == '-' || c == '_';
        }

        void skipSpace() {
            while (pos < s.length() && s.charAt(pos) == ' ') pos++;
        }

        boolean peek(String t) {
            return s.startsWith(t, pos) && !(t.equals("|") && s.startsWith("||", pos));
        }

        boolean eat(String t) {
            skipSpace();
            if (!peek(t)) return false;
            pos += t.length();
            return true;
        }
    }
}
