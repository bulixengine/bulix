package io.github.bulixengine.core.css;

import io.github.bulixengine.core.css.StyleSheet.RuleIndex;
import io.github.bulixengine.core.css.StyleSheet.StyleRule;
import io.github.bulixengine.core.css.model.ElementState;

import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * カスケード順（重要度 → オリジン → レイヤー → 詳細度 → 出現順）に並んだ規則の不変の集合と、規則から決まる派生（M3f-2。計画書
 * §1.16 の 2・§2.3）。シートの規則が変わるときは集合ごと作り直し（{@link StyleSheet#merge}・{@link StyleSheet#sortCascade} ほか）、
 * 読み手は集合を {@code ==} で比べる。以前は可変の規則の列が版の数を持ち、派生の 8 つと箱の木の非局所の依存がそれぞれ版を比べて
 * 作り直していた。
 *
 * <p>派生（規則の索引・無効化セット・{@code :hover} ほかの規則・規則の事実）は集合の値の一部で、最初に読んだときに 1 度だけ解く
 * （シートを組む途中の集合〈UA シートへ作者シートを重ねる前など〉は読まれないので解かない）。鍵は集合の実体そのもので、ほかの照合を
 * 持たない。派生は不変の値なので、どのスレッドが先に解いても同じ値になる。</p>
 *
 * <p>規則の {@code @media} の有効・無効（{@link StyleRule#mediaActive}）は集合の外の状態で、派生はそれを読まない（ビューポートが
 * 変わっても集合を作り直さない。掛かる規則の比べは {@code StyleSource#sameRules} が値で行う）。</p>
 */
public final class RuleSet implements Iterable<StyleRule> {

    /** 規則の無い集合。 */
    public static final RuleSet EMPTY = new RuleSet(List.of());

    private final List<StyleRule> rules;
    private volatile Derived derived;

    private RuleSet(List<StyleRule> rules) {
        this.rules = rules;
    }

    /** 並びをそのまま写した集合（並べ替えない。呼び出し側がカスケード順に並べる）。 */
    static RuleSet of(List<StyleRule> rules) {
        return rules.isEmpty() ? EMPTY : new RuleSet(List.copyOf(rules));
    }

    public int size() { return rules.size(); }
    public boolean isEmpty() { return rules.isEmpty(); }
    public StyleRule get(int i) { return rules.get(i); }
    /** 変えられない並び。 */
    public List<StyleRule> list() { return rules; }
    public Stream<StyleRule> stream() { return rules.stream(); }
    @Override public Iterator<StyleRule> iterator() { return rules.iterator(); }

    /** 規則を右端の複合セレクタで振り分けた索引。 */
    public RuleIndex index() { return derived().index; }

    /** 規則から作った無効化セット（class・id・属性・状態の変化が届く範囲）。 */
    public InvalidationSets invalidationSets() { return derived().invalidation; }

    /** :hover / :active / :focus* を含む規則だけ（要素ごとの照合は全規則でなくこの部分集合を見る）。 */
    StyleRule[] interactiveRules() { return derived().interactive; }

    /** {@code container-type} / {@code container-name} / {@code container} を宣言する規則があるか。 */
    public boolean declaresContainers() { return (derived().facts & DECLARES_CONTAINERS) != 0; }

    /** {@code :has()} を使う規則があるか。 */
    public boolean usesHasSelectors() { return (derived().facts & USES_HAS) != 0; }

    /** 兄弟の並び・位置（{@code + ~ :nth-* :empty}）を読む規則があるか。 */
    public boolean usesPositionalSelectors() { return (derived().facts & POSITIONAL) != 0; }

    /** どれかの規則が {@code inherit} を宣言値に取るか。 */
    public boolean usesInheritKeyword() { return (derived().facts & USES_INHERIT) != 0; }

    /** {@code @container} の中の規則があるか。 */
    public boolean usesContainerQueries() { return (derived().facts & USES_CQ) != 0; }

    /**
     * CSS のカウンタを使うか（作者の {@code counter-*} の宣言・UA の {@code counter-*} の宣言が list-item 以外の名前を持つ・値に
     * {@code counter()} / {@code counters()}）。UA の暗黙の {@code list-item} だけなら使わない扱い（番号は {@code MarkerBoxes#renumber} が
     * 数える。作者が {@code list-item} を増減・設定する文書は {@code Counters} が数える。M8-16 ⑧）。{@code content} の引用符の語
     * （{@code open-quote}・{@code close-quote}・{@code no-open-quote}・{@code no-close-quote}）も同じ扱い: 引用符の入れ子の深さは
     * カウンタと同じく文書順に積み上がる（CSS Generated Content 3 §2.1。M8-16 ⑪。以前は祖先の {@code q} の数で近似した）。{@code <q>} の UA の
     * 引用符の片側だけを替える規則（{@code q::after} だけの {@code content}。対にならなくなる）も同じ扱いで、両側を替える規則（よくあるリセットの
     * {@code q:before, q:after { content: none }}）は対のままなので数えない。疑似要素を
     * {@code list-item} にする規則も同じ扱い: 要素の項目と混ざって数えるので、子の並びだけでは数え直せない（M8-16 ㉑）。
     */
    public boolean usesCounters() { return (derived().facts & USES_COUNTERS) != 0; }

    /** {@code @starting-style} の中の規則があるか（前のスタイルの無い要素の遷移の始まりを解き直す。M7-3b）。 */
    public boolean usesStartingStyle() { return (derived().facts & USES_STARTING) != 0; }

    /** {@code text-transform: capitalize} を使うか（語の続きが前の節の文字に依る非局所の依存）。 */
    public boolean usesCapitalize() { return (derived().facts & USES_CAPITALIZE) != 0; }

    private static final int DECLARES_CONTAINERS = 1, USES_HAS = 1 << 1, POSITIONAL = 1 << 2, USES_INHERIT = 1 << 3,
            USES_CQ = 1 << 4, USES_COUNTERS = 1 << 5, USES_CAPITALIZE = 1 << 6, USES_STARTING = 1 << 7;

    /** 規則から決まる派生の全部（不変）。 */
    private record Derived(RuleIndex index, InvalidationSets invalidation, StyleRule[] interactive, int facts) {}

    private Derived derived() {
        Derived d = derived;
        if (d == null) derived = d = derive(rules);
        return d;
    }

    private static Derived derive(List<StyleRule> rules) {
        int facts = 0, interactiveCount = 0, replaced = 0;
        for (StyleRule rule : rules) {
            if ((rule.stateMask & ElementState.INTERACTIVE_MASK) != 0) interactiveCount++;
            Selector selector = rule.parsedSelector();
            if (selector.usesHas()) facts |= USES_HAS;
            if (selector.readsSiblingPosition()) facts |= POSITIONAL;
            if (!rule.containerQueries.isEmpty()) facts |= USES_CQ;
            if (rule.startingStyle) facts |= USES_STARTING;
            boolean ua = rule.specificity != null && rule.specificity.origin() == StyleSheet.CascadeOrigin.USER_AGENT;
            for (var e : rule.properties.entrySet()) facts |= declarationFacts(e.getKey(), e.getValue(), ua);
            if (selector.pseudoElement() == null) continue;
            if (listItem(rule.properties.get(CssProperty.DISPLAY))) facts |= USES_COUNTERS;
            if ("q".equals(selector.subject().tag) && rule.properties.containsKey(CssProperty.CONTENT)) replaced |= selector.isAfter() ? 2 : 1;
        }
        if (replaced == 1 || replaced == 2) facts |= USES_COUNTERS;
        StyleRule[] interactive = new StyleRule[interactiveCount];
        int i = 0;
        for (StyleRule rule : rules) if ((rule.stateMask & ElementState.INTERACTIVE_MASK) != 0) interactive[i++] = rule;
        return new Derived(RuleIndex.build(rules), InvalidationSets.build(rules), interactive, facts);
    }

    private static int declarationFacts(String property, String value, boolean ua) {
        int facts = 0;
        if (property.equals(CssProperty.CONTAINER_TYPE) || property.equals(CssProperty.CONTAINER_NAME) || property.equals("container")) {
            facts |= DECLARES_CONTAINERS;
        }
        if (value == null) return facts;
        if (ValueComputer.CssWideKeyword.of(value) == ValueComputer.CssWideKeyword.INHERIT) facts |= USES_INHERIT;
        if ((property.startsWith("counter-") && (ua ? namesOtherThanListItem(value) : !value.isBlank() && !value.trim().equalsIgnoreCase("none")))
                || value.contains("counter(") || value.contains("counters(")
                || property.equals(CssProperty.CONTENT) && quoteKeyword(value)) {
            facts |= USES_COUNTERS;
        }
        if (property.equals("text-transform") && value.toLowerCase(Locale.ROOT).contains("capitalize")) facts |= USES_CAPITALIZE;
        return facts;
    }

    private static boolean listItem(String display) {
        return display != null && display.toLowerCase(Locale.ROOT).contains("list-item");
    }

    /** 値が引用符の語（{@code open-quote}・{@code close-quote} と {@code no-} の付く形）を含むか。 */
    private static boolean quoteKeyword(String value) {
        String v = value.toLowerCase(Locale.ROOT);
        return v.contains("open-quote") || v.contains("close-quote");
    }

    private static boolean namesOtherThanListItem(String value) {
        for (String t : value.trim().split("\\s+")) {
            if (t.isEmpty() || t.equalsIgnoreCase("none") || t.equalsIgnoreCase("list-item") || t.matches("[+-]?\\d+")) continue;
            return true;
        }
        return false;
    }
}
