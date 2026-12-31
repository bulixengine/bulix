package io.github.bulixengine.core.l2_document.css;

import io.github.bulixengine.core.l2_document.css.model.*;

import io.github.bulixengine.core.l2_document.css.StyleResolver.PseudoType;
import io.github.bulixengine.core.l2_document.css.StyleSheet.CascadeOrigin;
import io.github.bulixengine.core.l2_document.css.StyleSheet.Specificity;
import io.github.bulixengine.core.l2_document.dom.node.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node.SelectorIndex;

import java.util.List;
import java.util.Locale;

/**
 * パース済みのセレクタ 1 本（カンマで区切られた 1 要素）。不変。
 *
 * <p>{@code compounds} と {@code combinators} は対になっていて、{@code combinators.charAt(i)} は {@code compounds.get(i)} と
 * {@code compounds.get(i + 1)} の間の結合子（{@code ' '} / {@code '>'} / {@code '+'} / {@code '~'}）を表す。{@code text} は CSSOM の
 * {@code selectorText} に当たる正準の直列化（{@link SelectorParser} が解析しながら書く）。</p>
 */
public record Selector(
        String text,
        List<SelectorToken> compounds,
        String combinators,
        PseudoType pseudoElement,
        int stateMask,
        Specificity specificity
) {

    public boolean isBefore() {
        return pseudoElement == PseudoType.BEFORE;
    }

    public boolean isAfter() {
        return pseudoElement == PseudoType.AFTER;
    }

    /** {@code :has()} を（{@code :is()} / {@code :not()} の中も含めて）使っているか。 */
    public boolean usesHas() {
        for (SelectorToken token : compounds) {
            if (!token.hasSelectors.isEmpty()) return true;
            for (Selector nested : token.notSelectors) {
                if (nested.usesHas()) return true;
            }
            for (List<Selector> group : token.anyOfSelectors) {
                for (Selector nested : group) {
                    if (nested.usesHas()) return true;
                }
            }
        }
        return false;
    }

    /** 兄弟の並び・位置〔{@code +}・{@code ~}・{@code :nth-*}・{@code :empty}〕を（{@code :is()} / {@code :not()} / {@code :has()} の中も含めて）読むか。 */
    public boolean readsSiblingPosition() {
        if (combinators.indexOf('+') >= 0 || combinators.indexOf('~') >= 0) return true;
        for (SelectorToken token : compounds) {
            if (token.has(Condition.EMPTY) || !token.nths.isEmpty()) return true;
            for (Selector nested : token.notSelectors) if (nested.readsSiblingPosition()) return true;
            for (List<Selector> group : token.anyOfSelectors) for (Selector nested : group) if (nested.readsSiblingPosition()) return true;
            for (List<RelativeSelector> group : token.hasSelectors) for (RelativeSelector rel : group) {
                if (rel.combinator() == '+' || rel.combinator() == '~' || rel.selector().readsSiblingPosition()) return true;
            }
        }
        return false;
    }

    /** 右端の複合セレクタ（セレクタが選ぶ要素＝主語）。 */
    public SelectorToken subject() {
        return compounds.getLast();
    }

    public boolean matches(HtmlNode node) {
        return SelectorMatcher.matches(this, node);
    }

    public boolean matches(HtmlNode node, StateLookup stateLookup) {
        return SelectorMatcher.matches(this, node, stateLookup);
    }

    /** 重要度だけを差し替えた同等のセレクタを返す（通常宣言と !important 宣言で同じセレクタを共有する）。 */
    public Selector withImportant(boolean important) {
        return new Selector(text, compounds, combinators, pseudoElement, stateMask, specificity.withImportant(important));
    }

    /** オリジンだけを差し替えた同等のセレクタを返す（UA → 作者の昇格などに使う）。 */
    public Selector withOrigin(CascadeOrigin origin) {
        return new Selector(text, compounds, combinators, pseudoElement, stateMask, specificity.withOrigin(origin));
    }

    /**
     * 構文として正しいか。無効なセレクタは何にも一致せず、セレクタリストに 1 つでもあれば規則全体が捨てられる
     * （Selectors 4 §3.1）。{@code :is()} / {@code :where()} の中の無効な引数は寛容に捨てるのでここには響かない。
     */
    public boolean isValid() {
        for (SelectorToken t : compounds) {
            if (t.has(Condition.INVALID)) return false;
        }
        return true;
    }

    /**
     * {@code @supports selector(…)}（{@code CSS.supports}）が真か: 正しく、寛容なリスト（{@code :is()}・{@code :where()}）で捨てた引数も無い
     * （Conditional 4 §6.2。寛容に捨てたものは「解析できた」に数えない）。
     */
    public boolean isSupported() {
        for (SelectorToken t : compounds) {
            if (t.has(Condition.INVALID) || t.has(Condition.FORGAVE)) return false;
        }
        return true;
    }

    /**
     * {@code :nth-child(An+B)} 系の位置の条件 1 つ。{@code index} は 1 始まりで、
     * {@code ofType} なら同じ型の兄弟だけを、{@code fromEnd} なら末尾から数える。
     * {@code :first-child} は (0, 1)、{@code :last-child} は (0, 1, 末尾から)。
     */
    public record Nth(int a, int b, boolean ofType, boolean fromEnd, List<Selector> of) {

        /** {@code of S} の絞り込みが無い位置の条件。 */
        public Nth(int a, int b, boolean ofType, boolean fromEnd) {
            this(a, b, ofType, fromEnd, List.of());
        }

        /** {@code :nth-child(2n of .a)} のように、数える兄弟を {@code S} に一致するものだけに絞るか。 */
        public boolean hasFilter() {
            return !of.isEmpty();
        }

        public boolean matchesIndex(int index) {
            if (a == 0) return index == b;
            long diff = (long) index - b;
            return diff % a == 0 && diff / a >= 0;
        }
    }

    /**
     * 属性セレクタ 1 つ。{@code op} は {@code 0}（存在のみ）・{@code '='}・{@code '^'}・{@code '$'}・{@code '*'}・
     * {@code '~'}・{@code '|'}。{@code ignoreCase} は {@code i} 修飾子か、修飾子の無い {@link #HTML_CASE_INSENSITIVE} の属性。
     *
     * 何が壊れていたか: 以前は演算子ごとの {@code Map<名前, 値>} に入れていたので、同じ属性への 2 つ目の条件
     * （{@code [class*="a"][class*="b"]}）が 1 つ目を上書きし、最後の 1 つしか評価されなかった。
     */
    public record AttrMatcher(String name, char op, String value, boolean ignoreCase) {
        /**
         * 修飾子が無ければ値を ASCII の大文字小文字を区別せずに比べる HTML の属性（HTML §4.16.2「Case-sensitivity of selectors」の表）。
         * {@code input[type="checkbox"]} は {@code type=CHECKBOX} にも当たる。{@code s} 修飾子なら区別する。
         */
        static final java.util.Set<String> HTML_CASE_INSENSITIVE = java.util.Set.of("accept", "accept-charset", "align", "alink", "axis",
                "bgcolor", "charset", "checked", "clear", "codetype", "color", "compact", "declare", "defer", "dir", "direction", "disabled",
                "enctype", "face", "frame", "hreflang", "http-equiv", "lang", "language", "link", "media", "method", "multiple", "nohref",
                "noresize", "noshade", "nowrap", "readonly", "rel", "rev", "rules", "scope", "scrolling", "selected", "shape", "target",
                "text", "type", "valign", "valuetype", "vlink");

        public boolean matches(String actual) {
            if (actual == null) return false;
            if (op == 0) return true;
            String v = ignoreCase ? value.toLowerCase(Locale.ROOT) : value;
            String a = ignoreCase ? actual.toLowerCase(Locale.ROOT) : actual;
            return switch (op) {
                case '=' -> a.equals(v);
                // 空の値への ^= / $= / *= / ~= は何にも一致しない（Selectors 4 §6.2〜6.3）
                case '^' -> !v.isEmpty() && a.startsWith(v);
                case '$' -> !v.isEmpty() && a.endsWith(v);
                case '*' -> !v.isEmpty() && a.contains(v);
                case '~' -> {
                    if (v.isEmpty() || v.chars().anyMatch(Character::isWhitespace)) yield false;
                    for (String word : a.trim().split("\\s+")) {
                        if (word.equals(v)) yield true;
                    }
                    yield false;
                }
                case '|' -> a.equals(v) || a.startsWith(v + "-");
                default -> false;
            };
        }
    }

    /**
     * {@code :has()} の相対セレクタ 1 つ。{@code combinator} は {@code :has()} の持ち主（アンカー）から
     * {@code selector} の左端の複合セレクタへの結合子（{@code ' '} / {@code '>'} / {@code '+'} / {@code '~'}）。
     */
    public record RelativeSelector(char combinator, Selector selector) {}

    /**
     * 複合セレクタの、引数を持たない条件（BX-312A）。複合セレクタは {@link SelectorToken#conditions} のビット集合で持つ。
     *
     * <p>何が壊れていたか: 以前は {@code isLink}・{@code isEmpty}・{@code isRoot} ほか 18 個の可変の boolean と、文書の状態の擬似クラスの一覧を
     * 別々に持っていた（照合と無効化セットが同じ意味を 2 通りの欄から読み、増やすたびに 3 箇所を足していた）。</p>
     */
    public enum Condition {
        /** 構文が無効（未知の擬似クラス・解釈できない An+B・余計な字句など）。何にも一致せず、規則ごと捨てる。 */
        INVALID,
        /** 寛容なリスト（{@code :is()}・{@code :where()}）が無効な引数を捨てた（照合には響かない。{@link Selector#isSupported}）。 */
        FORGAVE,
        /**
         * 構文は正しいが何にも一致しない: 描かない擬似要素（{@code ::placeholder}）・履歴を持たない {@code :visited}・シャドウ木が無いので
         * {@code :host}・{@code ::part()}・{@code ::slotted()}・名前の無い {@code |E}・カスタム要素の状態 {@code :state()}。
         */
        NEVER,
        /** {@code :root}。 */
        ROOT,
        /** {@code @scope} の外の {@code :scope} と最上位の {@code &}: 問いを始めた節（{@link StateLookup#scopingRoot}）。規則では {@code :root} と同じ。 */
        SCOPE,
        EMPTY,
        /** {@code :link}・{@code :any-link}（href を持つ a / area）。 */
        LINK,
        /** {@code :enabled} の、フォームの部品であること（{@code DISABLED} が無いことは状態の欄）。 */
        ENABLED,
        REQUIRED,
        OPTIONAL,
        PLACEHOLDER_SHOWN,
        READ_ONLY,
        READ_WRITE,
        VALID,
        INVALID_VALUE,
        IN_RANGE,
        OUT_OF_RANGE,
        DEFINED,
        TARGET;

        public final int bit = 1 << ordinal();

        /** 照合を待たずに不一致になる条件。 */
        public static final int NEVER_MATCHES = INVALID.bit | NEVER.bit;
        /** 入力の値や検証の状態で決まる条件（{@code value} などの属性の変化が及ぶ）。 */
        public static final int FORM_STATE = PLACEHOLDER_SHOWN.bit | READ_ONLY.bit | READ_WRITE.bit | VALID.bit
                | INVALID_VALUE.bit | IN_RANGE.bit | OUT_OF_RANGE.bit;
        /** 文書の状態で決まる条件（{@code id} の変化が及ぶ）。 */
        public static final int DOCUMENT_STATE = DEFINED.bit | TARGET.bit;
    }

    /**
     * 複合セレクタ（結合子で区切られた 1 単位、例: {@code div#main.active[data-x]:first-child}）。不変で、{@link SelectorParser} が
     * 解析の終わりに 1 回だけ組む。名前の Bloom・class のハッシュ・依存する状態のビットは組むときに求める（照合のたびの遅延の覚え書きを持たない）。
     */
    public static final class SelectorToken {

        /** 型セレクタ（小文字）。{@code *} は任意。 */
        public final String tag;
        public final String id;
        public final List<String> classes;
        public final List<AttrMatcher> attrMatchers;
        /** {@code :not()} の引数（セレクタリスト）。どれか 1 つに一致すれば不一致。 */
        public final List<Selector> notSelectors;
        /** {@code :is()} / {@code :where()} 1 つにつき 1 リスト。各リストのどれか 1 つに一致しなければならない。 */
        public final List<List<Selector>> anyOfSelectors;
        public final List<Nth> nths;
        /** {@code :has()} 1 つにつき 1 リスト。各リストのどれか 1 つに一致する子孫・兄弟が要る。 */
        public final List<List<RelativeSelector>> hasSelectors;
        /** {@code :lang()} 1 つにつき言語範囲のリスト（小文字）。どれか 1 つに合えばよい。 */
        public final List<List<String>> langRanges;
        /** {@code :dir()} の向き（{@code ltr} / {@code rtl}）。 */
        public final List<String> directions;
        /** この複合セレクタが要求する {@link ElementState} ビット集合。 */
        public final int stateFlags;
        /** 立っていてはならない {@link ElementState} ビット集合（{@code :enabled} の DISABLED）。 */
        public final int absentStateFlags;
        /** 引数を持たない条件（{@link Condition} のビット集合）。 */
        public final int conditions;

        private final long requiredBloom;
        private final int[] classHashes;
        private final int dependentStateMask;

        SelectorToken(String tag, String id, List<String> classes, List<AttrMatcher> attrMatchers,
                      List<Selector> notSelectors, List<List<Selector>> anyOfSelectors, List<Nth> nths,
                      List<List<RelativeSelector>> hasSelectors, List<List<String>> langRanges, List<String> directions,
                      int stateFlags, int absentStateFlags, int conditions) {
            this.tag = tag;
            this.id = id;
            this.classes = List.copyOf(classes);
            this.attrMatchers = List.copyOf(attrMatchers);
            this.notSelectors = List.copyOf(notSelectors);
            this.anyOfSelectors = List.copyOf(anyOfSelectors);
            this.nths = List.copyOf(nths);
            this.hasSelectors = List.copyOf(hasSelectors);
            this.langRanges = List.copyOf(langRanges);
            this.directions = List.copyOf(directions);
            this.stateFlags = stateFlags;
            this.absentStateFlags = absentStateFlags;
            this.conditions = conditions;

            long bits = 0L;
            if (!"*".equals(tag)) bits |= SelectorIndex.nameBits(tag);
            bits |= SelectorIndex.nameBits(id);
            int[] hashes = new int[this.classes.size()];
            for (int i = 0; i < hashes.length; i++) {
                bits |= SelectorIndex.nameBits(this.classes.get(i));
                hashes[i] = this.classes.get(i).hashCode();
            }
            this.requiredBloom = bits;
            this.classHashes = hashes;

            int mask = stateFlags | absentStateFlags;
            for (Selector s : this.notSelectors) mask |= s.stateMask();
            for (List<Selector> group : this.anyOfSelectors) for (Selector s : group) mask |= s.stateMask();
            for (List<RelativeSelector> group : this.hasSelectors) for (RelativeSelector r : group) mask |= r.selector().stateMask();
            for (Nth nth : this.nths) for (Selector s : nth.of()) mask |= s.stateMask();
            this.dependentStateMask = mask;
        }

        /** 書いた条件が全て同じか（求めて持つ欄は書いた条件から決まる）。シートを読み直した前後で、変わっていない規則を見分ける（BX-370）。 */
        @Override
        public boolean equals(Object o) {
            return this == o || o instanceof SelectorToken t && stateFlags == t.stateFlags && absentStateFlags == t.absentStateFlags
                    && conditions == t.conditions && tag.equals(t.tag) && java.util.Objects.equals(id, t.id) && classes.equals(t.classes)
                    && attrMatchers.equals(t.attrMatchers) && notSelectors.equals(t.notSelectors) && anyOfSelectors.equals(t.anyOfSelectors)
                    && nths.equals(t.nths) && hasSelectors.equals(t.hasSelectors) && langRanges.equals(t.langRanges)
                    && directions.equals(t.directions);
        }

        @Override
        public int hashCode() {
            return (tag.hashCode() * 31 + java.util.Objects.hashCode(id)) * 31 + classes.hashCode();
        }

        /** 条件 {@code c} を持つか。 */
        public boolean has(Condition c) {
            return (conditions & c.bit) != 0;
        }

        /**
         * タグ・id・class の名前が要求する 64-bit Bloom（{@link SelectorIndex#nameBits}）。節の {@code selfBloom} が
         * これを含まなければ、この複合セレクタは確実に一致しない（ビット AND 1 回で棄却）。要求が無ければ 0。
         */
        public long requiredBloom() {
            return requiredBloom;
        }

        /** {@link #classes} のハッシュ（{@link String#hashCode}。節の class のハッシュと整数で比べ、一致したら文字列で確かめる）。 */
        public int[] classHashes() {
            return classHashes;
        }

        /** この複合セレクタ（{@code :not()} / {@code :is()} / {@code :has()} / {@code of S} の中も含む）の照合が依存する状態ビット集合。 */
        public int dependentStateMask() {
            return dependentStateMask;
        }

        public boolean matches(HtmlNode node) {
            return SelectorMatcher.matchesCompound(this, node);
        }

        public boolean matches(HtmlNode node, StateLookup stateLookup) {
            return SelectorMatcher.matchesCompound(this, node, stateLookup);
        }
    }
}
