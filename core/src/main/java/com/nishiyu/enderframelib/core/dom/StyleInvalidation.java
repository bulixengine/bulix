package com.nishiyu.enderframelib.core.dom;

import com.nishiyu.enderframelib.core.css.InvalidationSets;
import com.nishiyu.enderframelib.core.css.InvalidationSets.Relation;
import com.nishiyu.enderframelib.core.css.model.ElementState;
import com.nishiyu.enderframelib.core.dom.node.ChangeKind;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 1 つのビュー（{@link InteractionState}）の再スタイルの無効化: 対話状態・属性・子の並びの変化から、規則が読む範囲
 * （{@link InvalidationSets}）の要素を変更台帳へ書く（M5-2 で {@code InteractionState} から分けた。公開の入口は
 * {@code InteractionState} の同名のメソッド）。節に汚れの印は付けない: 再スタイルも「仕事があるか」も台帳だけを読む（M3f-1）。
 */
final class StyleInvalidation {

    private final InteractionState s;

    StyleInvalidation(InteractionState s) {
        this.s = s;
    }

    /**
     * 理由を絞らずに要素の再スタイルを台帳へ書く。変化の種類が分かる呼び出しは
     * {@link #invalidateState} などで影響範囲を絞ること。
     */
    void invalidateNode(HtmlNode node) {
        if (node == null) return;
        s.ledger.append(node, ChangeKind.STYLE);
    }

    /** 対話状態（{@code :hover} など）のビットが変わった要素の影響範囲を台帳へ書く。 */
    void invalidateState(HtmlNode node, int stateBits) {
        InvalidationSets sets = s.invalidationSets();
        if (sets == null) {
            invalidateNode(node);
            return;
        }
        // :hover / :active は規則からしか読まれない: この要素の状態を読む規則が無ければ、自分も兄弟・子孫も変わらない（:has() は除く）
        if ((stateBits & ~(ElementState.HOVER | ElementState.ACTIVE)) == 0 && !s.sheet.usesHasSelectors() && (com.nishiyu.enderframelib.core.css.StyleStateAutomaton.interactiveMask(node, s.sheet) & stateBits) == 0) return;
        record(node, false);
        invalidate(node, sets.forState(stateBits));
    }

    /**
     * 属性の変化を台帳へ書く。要素自身は常に再スタイルする（{@code hidden}・{@code style}・フォームの属性は規則の外で読まれる）。
     * 加えて、規則がその属性・class・id を読んでいる範囲の要素を書く。
     *
     * @param oldValue 変わる前の値（無ければ null）
     * @param newValue 変わった後の値（無ければ null）
     */
    void invalidateAttribute(HtmlNode node, String name, String oldValue, String newValue) {
        InvalidationSets sets = s.invalidationSets();
        if (sets == null) {
            invalidateNode(node);
            return;
        }
        Set<Relation> relations = EnumSet.noneOf(Relation.class);
        String lower = name.toLowerCase(java.util.Locale.ROOT);
        if (lower.equals("class")) {
            relations.addAll(sets.forAttribute("class"));
            Set<String> before = tokens(oldValue);
            Set<String> after = tokens(newValue);
            Set<String> changed = new HashSet<>(before);
            changed.addAll(after);
            Set<String> kept = new HashSet<>(before);
            kept.retainAll(after);
            changed.removeAll(kept);
            for (String cls : changed) relations.addAll(sets.forClass(cls));
        } else if (lower.equals("id")) {
            relations.addAll(sets.forId(oldValue == null ? "" : oldValue));
            relations.addAll(sets.forId(newValue == null ? "" : newValue));
        } else {
            relations.addAll(sets.forAttribute(lower));
            // checked / disabled / open などは属性から状態が決まる。そのビットを読む規則があれば一緒に書く
            relations.addAll(sets.forState(ElementState.CHECKED | ElementState.DISABLED
                    | ElementState.INDETERMINATE | ElementState.OPEN));
        }
        if (lower.equals("style")) {
            StateFlags flags = s.getOrCreate(node);
            flags.inheritsExplicitly = containsInheritIgnoreCase(newValue);
            flags.inheritsAttrVersion = node.attrVersion();
        }
        invalidate(node, relations);
    }

    /** ASCII 大文字小文字を無視して {@code "inherit"} を含むかを割り当て無しで判定する。 */
    static boolean containsInheritIgnoreCase(String value) {
        if (value == null || value.length() < 7) return false;
        int limit = value.length() - 7;
        for (int i = 0; i <= limit; i++) {
            char c = value.charAt(i);
            if ((c == 'i' || c == 'I')
                    && asciiLower(value.charAt(i + 1)) == 'n'
                    && asciiLower(value.charAt(i + 2)) == 'h'
                    && asciiLower(value.charAt(i + 3)) == 'e'
                    && asciiLower(value.charAt(i + 4)) == 'r'
                    && asciiLower(value.charAt(i + 5)) == 'i'
                    && asciiLower(value.charAt(i + 6)) == 't') {
                return true;
            }
        }
        return false;
    }

    private static char asciiLower(char c) { return (c >= 'A' && c <= 'Z') ? (char) (c + 32) : c; }

    /**
     * 子の増減を台帳へ書く: 記録は親（{@code :empty}）の 1 件だけ（M5-11）。兄弟・位置の規則が及ぶ範囲（子・子の部分木・
     * {@code :empty} が変わった親の兄弟）は、箱の木が子の並びの変わった親から解き直す（{@code BoxTreeCompiler#compileChildren}。範囲は
     * {@link InvalidationSets#childListReach}）。以前は後続・先行の兄弟を全て台帳に積み、1 万個の子の先頭近くの 1 個の挿入で台帳が
     * あふれて全体の作り直しへ退いていた（箱の木は印に依らずに子を全て解き直していた）。
     */
    void invalidateChildList(HtmlNode parent) {
        InvalidationSets sets = s.invalidationSets();
        if (sets == null) {
            invalidateNode(parent);
            return;
        }
        record(parent, false);
        if ((sets.childListReach() & InvalidationSets.REACH_WHOLE_TREE) != 0) invalidateAll();
    }

    private void invalidate(HtmlNode node, Set<Relation> relations) {
        for (Relation relation : relations) {
            switch (relation) {
                case SELF -> record(node, false);
                case DESCENDANTS -> record(node, true);
                case FOLLOWING_SIBLINGS, FOLLOWING_SIBLINGS_SUBTREE -> {
                    boolean subtree = relation == Relation.FOLLOWING_SIBLINGS_SUBTREE;
                    List<HtmlNode> siblings = node.parent() != null ? node.parent().children() : List.of();
                    int index = siblings.indexOf(node);
                    for (int i = index + 1; index >= 0 && i < siblings.size(); i++) record(siblings.get(i), subtree);
                }
                case PRECEDING_SIBLINGS -> {
                    List<HtmlNode> siblings = node.parent() != null ? node.parent().children() : List.of();
                    int index = siblings.indexOf(node);
                    for (int i = 0; i < index; i++) record(siblings.get(i), false);
                }
                case ANCESTORS -> {
                    for (HtmlNode cur = node.parent(); cur != null; cur = cur.parent()) record(cur, false);
                }
                case WHOLE_TREE -> invalidateAll();
            }
        }
    }

    /** 要素の再スタイルを台帳へ書く（{@code subtree} なら子孫も解き直す {@link ChangeKind#STYLE_SUBTREE}）。 */
    void record(HtmlNode node, boolean subtree) {
        s.ledger.append(node, subtree ? ChangeKind.STYLE_SUBTREE : ChangeKind.STYLE);
    }

    private static Set<String> tokens(String classAttribute) {
        Set<String> out = new HashSet<>();
        if (classAttribute == null) return out;
        for (String token : classAttribute.trim().split("\\s+")) {
            if (!token.isEmpty()) out.add(token);
        }
        return out;
    }

    /** 全ての節の再スタイルを台帳へ書く（節を絞れない 1 件）。 */
    void invalidateAll() { s.ledger.appendWhole(); }

    /**
     * 問い合わせコンテナの寸法を記録する。以前と違う（NaN から測れた場合も含む）なら true を返す。
     * 寸法が変わるとコンテナ問い合わせの結果とコンテナ単位の長さが変わるので、呼び出し側（レイアウトの段）が変わった要素を解き直して測り直す。
     */
    boolean setContainerSize(HtmlNode node, float width, float height) {
        if (node == null) return false;
        StateFlags flags = s.getOrCreate(node);
        boolean changed = differs(flags.containerWidth, width) || differs(flags.containerHeight, height);
        flags.containerWidth = width;
        flags.containerHeight = height;
        return changed;
    }

    private static boolean differs(float a, float b) {
        if (Float.isNaN(a) || Float.isNaN(b)) return Float.isNaN(a) != Float.isNaN(b);
        return Math.abs(a - b) > 0.01f;
    }
}
