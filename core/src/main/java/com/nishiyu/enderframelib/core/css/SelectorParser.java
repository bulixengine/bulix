package com.nishiyu.enderframelib.core.css;

import com.nishiyu.enderframelib.core.css.CssSyntax.ComponentValue;
import com.nishiyu.enderframelib.core.css.CssSyntax.Function;
import com.nishiyu.enderframelib.core.css.CssSyntax.Token;
import com.nishiyu.enderframelib.core.css.CssSyntax.Type;
import com.nishiyu.enderframelib.core.css.Selector.Condition;
import com.nishiyu.enderframelib.core.css.Selector.RelativeSelector;
import com.nishiyu.enderframelib.core.css.Selector.SelectorToken;
import com.nishiyu.enderframelib.core.css.StyleResolver.PseudoType;
import com.nishiyu.enderframelib.core.css.StyleSheet.CascadeOrigin;
import com.nishiyu.enderframelib.core.css.StyleSheet.Specificity;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * セレクタを {@link Selector} にするパーサ（M7-4a。CSS Syntax 3 のトークンとコンポーネント値の上で読む）。
 *
 * <p>何が壊れていたか: 以前はセレクタを文字列のまま 1 文字ずつ走査し、結合子での分割・括弧の対応・エスケープの読み飛ばしを手で書き、
 * {@code @scope} の {@code :scope} は正規表現で文字列を置き換えていた。そのためコメント（{@code a/**}{@code /.b} を子孫結合子と読んだ）・
 * {@code An+B} のトークンの境・擬似要素の後ろに書ける擬似クラスの制限・{@code :has()} の中の {@code :is(:has())}・名前空間の接頭辞を
 * 正しく扱えなかった。ここでは字句解析器のトークンを読み、規則の置かれた文脈（{@link Nesting}）を引数で渡す。読みながら CSSOM の
 * {@code selectorText} に当たる正準の直列化（{@link Selector#text}）も書く。</p>
 *
 * <p>ネスト（CSS Nesting）では、入れ子の規則のセレクタの {@code &} が親のセレクタリストを {@code :is()} と同じ意味（詳細度は引数の最大）で
 * 指す。最上位の {@code &} と {@code :scope} は文書のルート、{@code @scope} の中の {@code :scope} は根（詳細度 (0,1,0)）。</p>
 */
public final class SelectorParser {

    private SelectorParser() {}

    /**
     * 規則の置かれた所。{@code parents} は {@code &} の指す先（null は最上位）、{@code scopeRoot} は {@code @scope} の根
     * （{@code :where(<根>)} のセレクタ。null は {@code @scope} の外）、{@code limit} は {@code @scope (…) to (…)} の下限
     * （どれかに当たる位置は主語になれない。詳細度には足さない）。
     */
    public record Nesting(List<Selector> parents, List<Selector> scopeRoot, List<Selector> limit) {}

    public static Selector parse(String raw) {
        return parse(raw, CascadeOrigin.AUTHOR, false);
    }

    /** 複合セレクタを結合子でつないだ 1 本（リストではない。最上位のカンマは無効）。 */
    public static Selector parse(String raw, CascadeOrigin origin, boolean important) {
        return complex(values(raw), origin, important, null, 0, null, false);
    }

    /**
     * スタイル規則のセレクタ 1 本（規則の前置きをカンマで分けた 1 つ）。{@code nesting} が null なら最上位。入れ子の中では {@code &} も
     * （{@code @scope} の中なら）{@code :scope} も含まないとき相対セレクタとして、先頭に {@code & }（子孫結合子）が付いたものとして読む
     * （{@code .b} は {@code & .b}、{@code > .b} は {@code & > .b}）。
     */
    public static Selector parseRule(List<ComponentValue> values, CascadeOrigin origin, boolean important, Nesting nesting) {
        if (nesting == null || nesting.parents() == null) return complex(values, origin, important, nesting, 0, null, false);
        boolean relative = !mentionsAnchor(values, nesting.scopeRoot() != null);
        return complex(values, origin, important, nesting, 0, null, relative);
    }

    /**
     * セレクタリスト（{@code querySelector}・{@code @scope} の根）。1 つでも無効なら、または空なら null（DOM は {@code SyntaxError} を投げる）。
     */
    public static List<Selector> parseList(String text) {
        return strictList(values(text), null, 0);
    }

    /** {@code :where(<list>)} に当たるセレクタ（詳細度 0。{@code @scope} の根）。 */
    public static Selector where(List<Selector> list) {
        StringBuilder text = new StringBuilder(":where(");
        for (int i = 0; i < list.size(); i++) text.append(i == 0 ? "" : ", ").append(list.get(i).text());
        text.append(')');
        int mask = 0;
        for (Selector s : list) mask |= s.stateMask();
        SelectorToken token = new SelectorToken("*", null, List.of(), List.of(), List.of(), List.of(List.copyOf(list)), List.of(),
                List.of(), List.of(), List.of(), 0, 0, 0);
        return new Selector(text.toString(), List.of(token), "", null, mask | token.dependentStateMask(),
                new Specificity(CascadeOrigin.AUTHOR, false, 0, 0, 0));
    }

    private static List<ComponentValue> values(String raw) {
        return CssSyntax.parseComponentValues(CssSyntax.tokenize(raw == null ? "" : raw));
    }

    // ==========================================
    // 複雑セレクタ
    // ==========================================

    /**
     * 複合セレクタを結合子でつないだ 1 本を読む。
     *
     * @param flags        {@link CompoundParser} の文脈のビット（入れ子の引数の中で受け継ぐ）
     * @param lead         非 null なら先頭の結合子を許し（{@code :has()} の相対セレクタ）、[0] に入れる。無ければ子孫
     * @param prefixNesting 先頭に {@code &} と結合子を補う（入れ子の規則の相対セレクタ）
     */
    static Selector complex(List<ComponentValue> in, CascadeOrigin origin, boolean important, Nesting nesting, int flags,
                            char[] lead, boolean prefixNesting) {
        List<ComponentValue> v = CssSyntax.trim(in);
        int[] spec = new int[3];
        List<CompoundParser> parts = new ArrayList<>();
        StringBuilder combinators = new StringBuilder();
        StringBuilder text = new StringBuilder();
        boolean invalid = false;
        int i = 0;
        char first = combinatorAt(v, 0);
        if (first != 0) {
            if (lead == null && !prefixNesting) invalid = true;
            if (lead != null) lead[0] = first;
            i = skipWhitespace(v, 1);
        }
        if (prefixNesting) {
            CompoundParser amp = new CompoundParser(nesting, flags, spec);
            amp.nesting();
            parts.add(amp);
            text.append('&');
            char c = first == 0 ? ' ' : first;
            combinators.append(c);
            text.append(c == ' ' ? " " : " " + c + " ");
        }
        char pending = 0;
        boolean needCompound = prefixNesting;
        while (i < v.size()) {
            ComponentValue c = v.get(i);
            if (CssSyntax.isWhitespace(c)) {
                i++;
                continue;
            }
            char comb = combinatorAt(v, i);
            if (comb != 0) {
                if (pending != 0 || parts.isEmpty() || needCompound) invalid = true;
                pending = comb;
                i++;
                continue;
            }
            if (!parts.isEmpty() && !needCompound) {
                char use = pending != 0 ? pending : ' ';
                combinators.append(use);
                text.append(use == ' ' ? " " : " " + use + " ");
            }
            CompoundParser part = new CompoundParser(nesting, flags, spec);
            i = part.parse(v, i);
            parts.add(part);
            part.appendText(text);
            pending = 0;
            needCompound = false;
        }
        if (pending != 0 || needCompound || parts.isEmpty()) invalid = true;
        if ((flags & CompoundParser.COMPOUND_ONLY) != 0 && parts.size() > 1) invalid = true;

        List<SelectorToken> compounds = new ArrayList<>(Math.max(1, parts.size()));
        for (int k = 0; k < parts.size(); k++) {
            CompoundParser p = parts.get(k);
            // 擬似要素は最後の複合セレクタにしか書けない
            if (p.hasPseudoElement() && k != parts.size() - 1) p.invalidate();
            if (invalid && k == 0) p.invalidate();
            compounds.add(p.build());
        }
        if (compounds.isEmpty()) {
            compounds.add(new SelectorToken("*", null, List.of(), List.of(), List.of(), List.of(), List.of(), List.of(),
                    List.of(), List.of(), 0, 0, Condition.INVALID.bit));
        }
        if (nesting != null && nesting.limit() != null && !nesting.limit().isEmpty()) {
            compounds.set(compounds.size() - 1, withLimit(compounds.getLast(), nesting.limit()));
        }
        int stateMask = 0;
        for (SelectorToken t : compounds) stateMask |= t.dependentStateMask();
        PseudoType pseudo = parts.isEmpty() ? null : parts.getLast().renderedPseudo();
        return new Selector(text.toString(), List.copyOf(compounds), combinators.toString(), pseudo, stateMask,
                new Specificity(origin, important, spec[0], spec[1], spec[2]));
    }

    /** 主語の複合セレクタに {@code :not(<下限>)} を足す（直列化と詳細度には響かない）。 */
    private static SelectorToken withLimit(SelectorToken t, List<Selector> limit) {
        List<Selector> not = new ArrayList<>(t.notSelectors);
        not.addAll(limit);
        return new SelectorToken(t.tag, t.id, t.classes, t.attrMatchers, not, t.anyOfSelectors, t.nths, t.hasSelectors,
                t.langRanges, t.directions, t.stateFlags, t.absentStateFlags, t.conditions);
    }

    /** {@code v[i]} が結合子（{@code >}・{@code +}・{@code ~}）ならその字。 */
    static char combinatorAt(List<ComponentValue> v, int i) {
        if (i >= v.size()) return 0;
        Token t = CssSyntax.tokenOf(v.get(i));
        if (t == null || t.type() != Type.DELIM) return 0;
        return t.isDelim('>') || t.isDelim('+') || t.isDelim('~') ? t.value().charAt(0) : 0;
    }

    private static int skipWhitespace(List<ComponentValue> v, int i) {
        while (i < v.size() && CssSyntax.isWhitespace(v.get(i))) i++;
        return i;
    }

    /** {@code &}（{@code @scope} の中なら {@code :scope} も）をどこかに含むか（関数の引数の中も）。 */
    private static boolean mentionsAnchor(List<ComponentValue> values, boolean scope) {
        for (int i = 0; i < values.size(); i++) {
            ComponentValue c = values.get(i);
            Token t = CssSyntax.tokenOf(c);
            if (t != null && t.isDelim('&')) return true;
            if (scope && t != null && t.type() == Type.COLON && i + 1 < values.size()
                    && CssSyntax.tokenOf(values.get(i + 1)) instanceof Token n && n.isIdent("scope")) {
                return true;
            }
            if (c instanceof Function f && mentionsAnchor(f.args(), scope)) return true;
            if (c instanceof CssSyntax.Block b && mentionsAnchor(b.body(), scope)) return true;
        }
        return false;
    }

    // ==========================================
    // 引数のリスト
    // ==========================================

    /** 寛容でないリスト（{@code :not()}・{@code of S}・{@code querySelector}）。1 つでも無効なら、または空なら null。 */
    static List<Selector> strictList(List<ComponentValue> args, Nesting nesting, int flags) {
        List<Selector> out = new ArrayList<>();
        for (List<ComponentValue> item : CssSyntax.split(args, Type.COMMA)) {
            Selector s = complex(item, CascadeOrigin.AUTHOR, false, nesting, flags, null, false);
            if (!s.isValid()) return null;
            out.add(s);
        }
        return out;
    }

    /**
     * 寛容なリスト（{@code :is()}・{@code :where()}）。無効な引数は捨て（{@code forgave[0]} を立てる）、直列化には書いたまま残す
     * （CSSOM: 解析できない引数は前後の空白を除いてそのまま）。壊れた字句（閉じの無い文字列・URL、対の無い閉じ括弧）を含むと
     * {@code <any-value>} に当たらないので、リストごと無効（null）。
     */
    static List<Selector> forgivingList(List<ComponentValue> args, Nesting nesting, int flags, List<String> texts, boolean[] forgave) {
        List<Selector> out = new ArrayList<>();
        if (CssSyntax.trim(args).isEmpty()) return out;
        if (hasBadTokens(args)) return null;
        for (List<ComponentValue> item : CssSyntax.split(args, Type.COMMA)) {
            Selector s = complex(item, CascadeOrigin.AUTHOR, false, nesting, flags, null, false);
            if (s.isValid()) {
                out.add(s);
                texts.add(s.text());
            } else {
                forgave[0] = true;
                texts.add(CssSyntax.serialize(CssSyntax.trim(item)));
            }
        }
        return out;
    }

    private static boolean hasBadTokens(List<ComponentValue> values) {
        for (ComponentValue c : values) {
            Token t = CssSyntax.tokenOf(c);
            if (t != null && (t.type() == Type.BAD_STRING || t.type() == Type.BAD_URL || t.type() == Type.RIGHT_PAREN
                    || t.type() == Type.RIGHT_BRACKET || t.type() == Type.RIGHT_BRACE)) {
                return true;
            }
            if (c instanceof Function f && hasBadTokens(f.args())) return true;
            if (c instanceof CssSyntax.Block b && hasBadTokens(b.body())) return true;
        }
        return false;
    }

    /** {@code :has()} の相対セレクタのリスト。寛容でない。1 つでも無効なら、または空なら null。 */
    static List<RelativeSelector> relativeList(List<ComponentValue> args, Nesting nesting, int flags, List<String> texts) {
        List<RelativeSelector> out = new ArrayList<>();
        for (List<ComponentValue> item : CssSyntax.split(args, Type.COMMA)) {
            char[] lead = {' '};
            Selector s = complex(item, CascadeOrigin.AUTHOR, false, nesting, flags, lead, false);
            if (!s.isValid()) return null;
            out.add(new RelativeSelector(lead[0], s));
            texts.add(lead[0] == ' ' ? s.text() : lead[0] + " " + s.text());
        }
        return out;
    }

    /** {@code :lang()} の言語範囲のリスト（小文字）。{@code en}・{@code "*-US"}・{@code de, fr}。空や無効なら null。 */
    static List<String> languageRanges(List<ComponentValue> args, StringBuilder text) {
        List<String> out = new ArrayList<>();
        for (List<ComponentValue> part : CssSyntax.split(args, Type.COMMA)) {
            if (part.size() != 1) return null;
            Token t = CssSyntax.tokenOf(part.getFirst());
            if (t == null || (t.type() != Type.IDENT && t.type() != Type.STRING) || t.value().isEmpty()) return null;
            if (!out.isEmpty()) text.append(", ");
            if (t.type() == Type.IDENT) CssSerialization.appendIdentifier(text, t.value());
            else CssSerialization.appendString(text, t.value());
            out.add(t.value().toLowerCase(Locale.ROOT));
        }
        return out.isEmpty() ? null : out;
    }

    /** 引数がただ 1 つの識別子なら、その名前（{@code :dir()}・{@code :state()}・{@code ::highlight()}）。 */
    static String singleIdent(List<ComponentValue> args) {
        List<ComponentValue> t = CssSyntax.trim(args);
        if (t.size() != 1) return null;
        Token tok = CssSyntax.tokenOf(t.getFirst());
        return tok != null && tok.type() == Type.IDENT ? tok.value() : null;
    }
}
