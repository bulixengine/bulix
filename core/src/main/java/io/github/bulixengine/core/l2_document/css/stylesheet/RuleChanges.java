package io.github.bulixengine.core.l2_document.css.stylesheet;

import io.github.bulixengine.core.l2_document.css.at_rule_types.Keyframes;
import io.github.bulixengine.core.l2_document.css.selector_matching.Selector;
import io.github.bulixengine.core.l2_document.css.selector_matching.Selector.AttrMatcher;
import io.github.bulixengine.core.l2_document.css.selector_matching.Selector.SelectorToken;
import io.github.bulixengine.core.l2_document.css.selector_matching.SelectorMatcher;
import io.github.bulixengine.core.l2_document.css.stylesheet.StyleSheet.StyleRule;
import io.github.bulixengine.core.l2_document.css.element_state.ElementState;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import io.github.bulixengine.core.l2_document.dom.node_tree.SelectorIndex;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

/**
 * 掛かる規則が替わったとき（シートの読み直し・{@code @media} の切り替わり）の、足された規則と消えた規則、それが当たる要素（BX-370。Blink の
 * {@code InvalidateForRuleSetChanges} に当たる）。以前は規則が 1 つでも替わると、文書の全ての要素を解き直した。
 *
 * <p><b>比べ方</b>: 前後の規則をカスケード順に並べ、順を保ったまま両方にある最長の列を「変わらない規則」とし、残りを消えた・足された規則とする
 * （場所の替わった規則は両方に入る）。変わらない規則どうしの順は同じなので、消えた規則にも足された規則にも当たらない要素は、当たる規則の列が前と
 * 同じで、スタイルも同じ。規則は中身（セレクタ・宣言の順・層・{@code @container}・{@code @scope}・{@code var()} の中の名前を数える基準）で比べる。シートを読み直すと実体が替わるため。</p>
 *
 * <p><b>当たる要素</b>: 今の DOM で、状態（{@code :hover} など）と {@code @container} の条件を除いたセレクタが当たる要素。消えた規則は変わる前の DOM で
 * 当たっていた要素が要るが、同じフレームの DOM の変化で当たらなくなった要素は、変化のときに前のシートの無効化セットが台帳へ書いている。兄弟の位置と
 * {@code :has()} だけは、箱の木が今のシートの規則で範囲を決めるので、それを読む消えた規則は主語の名前（型・id・class・属性）だけで当てる。
 * 状態の規則は、主語のほかに状態の付いた祖先・兄弟も挙げる（当たり判定の項目を出すかの印が替わる。{@code DomValues#interactive}）。</p>
 */
public final class RuleChanges {
    /** 掛かる規則は同じ。 */
    public static final RuleChanges NONE = new RuleChanges(false, List.of(), List.of(), Set.of());
    /**
     * 要素を絞れない: {@code @property}（どの要素の {@code var()} にも効く）・{@code @counter-style}・カウンタ（文書順に積む値）を使うシート・
     * {@code @position-try}（候補の列が名指す規則の値はスタイルに載る。{@link NamedRules}）。
     */
    private static final RuleChanges WHOLE = new RuleChanges(true, List.of(), List.of(), Set.of());
    /** 部分木の足切り（{@link InvalidationTarget#rejectsSubtree}）に使う規則の数の上限。多ければ特徴の和はほぼ全ての部分木に当たる。 */
    private static final int PRUNED_RULES = 32;

    private final boolean whole;
    private final Set<String> keyframes;
    private final RuleIndex index;
    /** 主語の名前だけで当てる規則（{@link #byNames}）。 */
    private final Set<StyleRule> loose = new HashSet<>();
    private final List<StatePart> states = new ArrayList<>();
    /** 当たる要素が必ず持つ特徴の和（足切りしないなら {@link InvalidationTarget#ANY}）。 */
    private final InvalidationTarget features;

    /** 状態の規則 {@code rule} の、主語でない複合セレクタのうち状態を読むもの（{@code at} 番目）。 */
    private record StatePart(StyleRule rule, int at) { }

    private RuleChanges(boolean whole, List<StyleRule> removed, List<StyleRule> added, Set<String> keyframes) {
        this.whole = whole;
        this.keyframes = keyframes;
        List<StyleRule> all = new ArrayList<>(removed.size() + added.size());
        all.addAll(removed);
        all.addAll(added);
        this.index = RuleIndex.build(all);
        InvalidationTarget union = null;
        for (int i = 0; i < all.size(); i++) {
            StyleRule rule = all.get(i);
            if (byNames(rule, i < removed.size())) loose.add(rule);
            List<SelectorToken> parts = rule.parsedSelector().compounds();
            for (int p = 0, last = parts.size() - 1; p <= last; p++) {
                boolean state = p < last && (parts.get(p).dependentStateMask() & ElementState.INTERACTIVE_MASK) != 0;
                if (state) states.add(new StatePart(rule, p));
                if ((state || p == last) && all.size() <= PRUNED_RULES) {
                    union = InvalidationTarget.or(union, InvalidationTarget.of(parts.get(p), InvalidationTarget::single));
                }
            }
        }
        this.features = union != null ? union : InvalidationTarget.ANY;
    }

    /** 今の DOM の照合では足りず、主語の名前だけで当てる規則か。状態と位置を両方読むもの（{@code :nth-child(1 of :hover)}）も、状態を除いて照らせない。 */
    private static boolean byNames(StyleRule rule, boolean removed) {
        Selector s = rule.parsedSelector();
        return s.readsSiblingPosition() && (removed || rule.stateMask != 0) || removed && s.usesHas();
    }

    /**
     * シート {@code before}（{@code activeBefore} は掛かっていた規則の位置）から {@code now} への変化。どちらかのシートが無ければ、両方無いときだけ
     * {@link #NONE}。
     */
    public static RuleChanges between(StyleSheet before, BitSet activeBefore, StyleSheet now, BitSet activeNow) {
        if (before == now && activeBefore.equals(activeNow)) return NONE;
        if (before == null || now == null) return WHOLE;
        if (!before.registeredProperties.equals(now.registeredProperties) || !before.counterStyles.equals(now.counterStyles)
                || !before.positionTryRules.equals(now.positionTryRules)) return WHOLE;
        List<StyleRule> removed = new ArrayList<>(), added = new ArrayList<>();
        diff(active(before, activeBefore), active(now, activeNow), removed, added);
        Set<String> names = changedKeyframes(before.keyframes, now.keyframes);
        if (removed.isEmpty() && added.isEmpty() && names.isEmpty()) return NONE;
        if (before.rules().usesCounters() != now.rules().usesCounters()) return WHOLE; // 番号の数え方（文書順か、兄弟の並びか）が替わる
        return new RuleChanges(false, removed, added, names);
    }

    /** 全ての要素を解き直すか。 */
    public boolean whole() { return whole; }

    /** 中身が替わった・足された・消えた {@code @keyframes} の名前。 */
    public Set<String> keyframes() { return keyframes; }

    /** 文書 {@code root} の、足された・消えた規則が当たり得る要素を、文書順に {@code out} へ渡す。 */
    public void elements(HtmlNode root, Consumer<HtmlNode> out) {
        if (index.size() == 0) return;
        List<HtmlNode> kids = root.children();
        for (int i = 0, n = kids.size(); i < n; i++) {
            HtmlNode child = kids.get(i);
            if (child.nodeType != NodeType.ELEMENT || features.rejectsSubtree(child)) continue;
            if (features.matches(child) && hits(child)) out.accept(child);
            if (!child.children().isEmpty()) elements(child, out);
        }
    }

    private boolean hits(HtmlNode node) {
        for (StyleRule rule : index.candidates(node)) if (hits(rule, rule.parsedSelector().compounds().size() - 1, node)) return true;
        for (int i = 0, n = states.size(); i < n; i++) if (hits(states.get(i).rule(), states.get(i).at(), node)) return true;
        return false;
    }

    private boolean hits(StyleRule rule, int at, HtmlNode node) {
        Selector s = rule.parsedSelector();
        if (loose.contains(rule)) return hasNames(s.compounds().get(at), node);
        return rule.stateMask == 0 ? SelectorMatcher.matches(s, node) : SelectorMatcher.matchesPrefixIgnoringState(s, at, node);
    }

    /** 要素が複合セレクタの型・id・class・属性を持つか（自分の属性の変化は、要素が台帳に載る）。 */
    private static boolean hasNames(SelectorToken token, HtmlNode node) {
        if (token.id != null && !token.id.equals(node.getId()) || !"*".equals(token.tag) && !token.tag.equals(node.tag)) return false;
        int[] hashes = token.classHashes();
        for (int i = 0; i < hashes.length; i++) if (!SelectorIndex.hasClass(node, token.classes.get(i), hashes[i])) return false;
        for (AttrMatcher m : token.attrMatchers) if (!m.matches(node.getAttribute(m.name()))) return false;
        return true;
    }

    // ---- 前後の規則の比べ

    /** 掛かっている規則（カスケード順）。{@code @starting-style} の規則は、既にある要素のスタイルを変えないので除く。 */
    private static StyleRule[] active(StyleSheet sheet, BitSet active) {
        RuleSet rules = sheet.rules();
        List<StyleRule> out = new ArrayList<>(active.cardinality());
        for (int i = active.nextSetBit(0); i >= 0; i = active.nextSetBit(i + 1)) if (!rules.get(i).startingStyle) out.add(rules.get(i));
        return out.toArray(StyleRule[]::new);
    }

    /** 並び {@code a} から {@code b} への変化（両方にあって順の同じ最長の列を残す）。 */
    static void diff(StyleRule[] a, StyleRule[] b, List<StyleRule> removed, List<StyleRule> added) {
        int from = 0, ea = a.length, eb = b.length;
        while (from < ea && from < eb && same(a[from], b[from])) from++;
        while (ea > from && eb > from && same(a[ea - 1], b[eb - 1])) {
            ea--;
            eb--;
        }
        BitSet keptA = new BitSet(), keptB = new BitSet();
        if (from < ea && from < eb) keep(a, b, from, ea, eb, keptA, keptB);
        for (int i = from; i < ea; i++) if (!keptA.get(i)) removed.add(a[i]);
        for (int i = from; i < eb; i++) if (!keptB.get(i)) added.add(b[i]);
    }

    /** {@code a[from, ea)} と {@code b[from, eb)} の両方にある規則の、順の同じ最長の列（{@code b} での位置の最長増加部分列。同じ規則が並ぶなら順に組にする）。 */
    private static void keep(StyleRule[] a, StyleRule[] b, int from, int ea, int eb, BitSet keptA, BitSet keptB) {
        Map<Key, ArrayDeque<Integer>> places = new HashMap<>();
        for (int i = from; i < eb; i++) places.computeIfAbsent(new Key(b[i]), k -> new ArrayDeque<>(1)).add(i);
        int n = ea - from, longest = 0;
        int[] to = new int[n], tails = new int[n], previous = new int[n];
        for (int i = 0; i < n; i++) {
            ArrayDeque<Integer> at = places.get(new Key(a[from + i]));
            if (at == null || at.isEmpty()) continue;
            to[i] = at.poll();
            int low = 0, high = longest;
            while (low < high) {
                int mid = (low + high) >>> 1;
                if (to[tails[mid]] < to[i]) low = mid + 1;
                else high = mid;
            }
            previous[i] = low > 0 ? tails[low - 1] : -1;
            tails[low] = i;
            if (low == longest) longest++;
        }
        for (int i = longest > 0 ? tails[longest - 1] : -1; i >= 0; i = previous[i]) {
            keptA.set(from + i);
            keptB.set(to[i]);
        }
    }

    /** 規則を中身で引く鍵。 */
    private record Key(StyleRule rule) {
        @Override public boolean equals(Object o) { return o instanceof Key k && same(rule, k.rule); }

        @Override public int hashCode() { return rule.selector.hashCode() * 31 + rule.properties.size(); }
    }

    /** 当たる要素と、当たったときの宣言の効き方が同じ規則か（層の順位は並びの順に現れるので、層の名前で比べる）。 */
    static boolean same(StyleRule a, StyleRule b) {
        return a == b || a.selector.equals(b.selector) && a.parsedSelector().equals(b.parsedSelector()) && a.layer.equals(b.layer)
                && a.containerQueries.equals(b.containerQueries) && Objects.equals(a.scopeRoot, b.scopeRoot)
                && Objects.equals(a.compiled().base, b.compiled().base)
                && sameDeclarations(a.properties, b.properties);
    }

    /** 宣言が順も含めて同じか（後のショートハンドは前のロングハンドを消す）。 */
    private static boolean sameDeclarations(Map<String, String> a, Map<String, String> b) {
        if (a == b) return true;
        if (a.size() != b.size()) return false;
        Iterator<Map.Entry<String, String>> other = b.entrySet().iterator();
        for (Map.Entry<String, String> e : a.entrySet()) if (!e.equals(other.next())) return false;
        return true;
    }

    private static Set<String> changedKeyframes(Map<String, Keyframes> before, Map<String, Keyframes> now) {
        if (before.equals(now)) return Set.of();
        Set<String> names = new HashSet<>(before.keySet());
        names.addAll(now.keySet());
        names.removeIf(name -> Objects.equals(before.get(name), now.get(name)));
        return names;
    }
}
