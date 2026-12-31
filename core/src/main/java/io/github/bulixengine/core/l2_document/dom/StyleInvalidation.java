package io.github.bulixengine.core.l2_document.dom;

import io.github.bulixengine.core.l2_document.css.stylesheet.InvalidationScope;
import io.github.bulixengine.core.l2_document.css.stylesheet.InvalidationSets;
import io.github.bulixengine.core.l2_document.css.stylesheet.InvalidationTarget;
import io.github.bulixengine.core.l2_document.css.element_state.ElementState;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole;
import io.github.bulixengine.core.l2_document.dom.dom_types.ChangeKind;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 1 つのビュー（{@link InteractionState}）の再スタイルの無効化: 対話状態・属性・子の並びの変化から、規則が読む範囲
 * （{@link InvalidationSets}）の要素を変更台帳へ書く（BX-199 で {@code InteractionState} から分けた。公開の入口は
 * {@code InteractionState} の同名のメソッド）。節に汚れの印は付けない: 再スタイルも「仕事があるか」も台帳だけを読む（BX-284）。
 *
 * <p>子孫・後続の兄弟へ及ぶ範囲は、規則の主語の特徴（{@link InvalidationTarget}）に合う要素だけを台帳へ書く（BX-312B。Blink の invalidation set の
 * 的の絞り込み）。部分木は子孫の Bloom で足切りし、兄弟は {@code +} の段の数までしか見ない。的が {@link InvalidationTarget#ANY} の子孫だけは
 * 部分木の全て（{@link ChangeKind#STYLE_SUBTREE}）として書く。</p>
 */
final class StyleInvalidation {

    private final InteractionState s;
    /** フォームの部品の無効と検証の状態の範囲（BX-388）。 */
    private final FormInvalidation forms = new FormInvalidation(this);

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
        InvalidationSets sets = node.parent() != null && node.parent().is(ElementRole.OPTION) ? s.invalidationSets() : null;
        if (sets != null) forms.contentChanged(node.parent(), sets); // 選択肢の文字は、値の無い選択肢の値
    }

    /** 対話状態（{@code :hover} など）のビットが変わった要素の影響範囲を台帳へ書く。 */
    void invalidateState(HtmlNode node, int stateBits) {
        InvalidationSets sets = s.invalidationSets();
        if (sets == null) {
            invalidateNode(node);
            return;
        }
        // :hover / :active は規則からしか読まれない: この要素の状態を読む規則が無ければ、自分も兄弟・子孫も変わらない（:has() は除く）
        if ((stateBits & ~(ElementState.HOVER | ElementState.ACTIVE)) == 0 && !s.sheet.usesHasSelectors() && (io.github.bulixengine.core.l2_document.css.StyleStateAutomaton.interactiveMask(node, s.sheet) & stateBits) == 0) return;
        record(node, false);
        invalidate(node, sets.forState(stateBits));
    }

    /**
     * 属性の変化を台帳へ書く。要素自身の再スタイルは呼び手が積む {@link ChangeKind#ATTR} が受け持つ（{@code hidden}・{@code style}・フォームの
     * 属性は規則の外で読まれる）。ここでは規則がその属性・class・id を読んでいる範囲と、属性が決める状態（{@code checked}・{@code disabled}・
     * {@code indeterminate}・{@code open} の 4 つだけ。{@link ElementState#fromNodeAttributes}）を読む範囲の要素を書く。以前はどの属性でも
     * この 4 つの状態の範囲を足していた（{@code data-*}・{@code style} の書き換えでも {@code :checked + label} の兄弟を書いた）。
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
        InvalidationScope scope;
        String lower = name.toLowerCase(java.util.Locale.ROOT);
        if (lower.equals("class")) {
            scope = sets.forAttribute("class");
            Set<String> before = tokens(oldValue);
            Set<String> after = tokens(newValue);
            for (String cls : before) if (!after.contains(cls)) scope = InvalidationScope.union(scope, sets.forClass(cls));
            for (String cls : after) if (!before.contains(cls)) scope = InvalidationScope.union(scope, sets.forClass(cls));
        } else if (lower.equals("id")) {
            scope = InvalidationScope.union(sets.forId(oldValue == null ? "" : oldValue), sets.forId(newValue == null ? "" : newValue));
        } else {
            scope = sets.forAttribute(lower);
            // checked / disabled / indeterminate / open は属性から状態が決まる。その属性のときだけ、そのビットを読む規則の範囲も書く
            int bit = attributeState(lower);
            if (bit != 0) scope = InvalidationScope.union(scope, sets.forState(bit));
        }
        invalidate(node, scope);
        forms.attributeChanged(node, lower, oldValue, sets);
        // 表の cellpadding・border はセルの表現の属性に写る（HTML §15.3.8。BX-325 ⑤）: 規則の外で子孫が読むので部分木を解き直す
        if (io.github.bulixengine.core.l2_document.css.stylesheet.declaration_block.PresentationalHints.affectsDescendants(node.tag, lower)) s.ledger.append(node, ChangeKind.STYLE_SUBTREE);
    }

    /** 属性に依らずに欄 {@code field} の検証の状態が変わった（{@code setCustomValidity}）。 */
    void invalidateValidity(HtmlNode field) {
        InvalidationSets sets = s.invalidationSets();
        if (sets == null) {
            invalidateNode(field);
            return;
        }
        forms.validityChanged(field, sets);
    }

    /** {@code parent} の子 {@code child} が出入りした（null なら残る子の順が替わった）。離れた部品と form の状態を読む規則の範囲を書く。 */
    void invalidateMoved(HtmlNode parent, HtmlNode child) {
        InvalidationSets sets = s.invalidationSets();
        if (sets != null) forms.childMoved(parent, child, sets);
    }

    /** 属性 {@code name}（小文字）が決める状態のビット（{@link ElementState#fromNodeAttributes} と同じ 4 つ。無ければ 0）。 */
    static int attributeState(String name) {
        return switch (name) {
            case "checked" -> ElementState.CHECKED;
            case "disabled" -> ElementState.DISABLED;
            case "indeterminate" -> ElementState.INDETERMINATE;
            case "open" -> ElementState.OPEN;
            default -> 0;
        };
    }

    /**
     * 子の増減を台帳へ書く: 記録は親（{@code :empty}）の 1 件だけ（BX-265）。兄弟・位置の規則が及ぶ範囲（子・子の部分木・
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
        forms.contentChanged(parent, sets); // 欄が増減し得る
        if ((sets.childListReach() & InvalidationSets.REACH_WHOLE_TREE) != 0) invalidateAll();
    }

    /** 状態の変わった {@code node} から見た範囲 {@code scope} の要素を台帳へ書く。 */
    void invalidate(HtmlNode node, InvalidationScope scope) {
        if (scope.isEmpty()) return;
        if (scope.wholeTree()) {
            invalidateAll(); // 全ての節を解き直す 1 件が他の範囲を全て含む
            return;
        }
        if (scope.self()) record(node, false);
        if (scope.descendants() != null) descendants(node, scope.descendants());
        HtmlNode parent = node.parent();
        if (parent == null || (scope.siblings() == null && scope.subtreeSiblings() == null && scope.precedingSpan() == 0)) {
            if (scope.ancestors()) for (HtmlNode cur = parent; cur != null; cur = cur.parent()) record(cur, false);
            return;
        }
        // 兄弟の位置は子の並びが保つ（O(1)。以前は兄弟の並びを頭から探した）
        int index = node.indexInParent();
        if (index >= 0 && (scope.siblings() != null || scope.subtreeSiblings() != null)) {
            List<HtmlNode> siblings = parent.children();
            int span = Math.max(scope.siblingSpan(), scope.subtreeSpan()), seen = 0;
            for (int i = index + 1; i < siblings.size() && seen < span; i++) {
                HtmlNode sib = siblings.get(i);
                if (!sib.countsAsSiblingElement()) continue; // 兄弟の結合子が数える要素だけ（文字の節・template は飛ばす）
                seen++;
                if (seen <= scope.siblingSpan() && scope.siblings().matches(sib)) record(sib, false);
                if (seen <= scope.subtreeSpan() && scope.subtreeSiblings().matches(sib)) descendants(sib, scope.subtreeTargets());
            }
        }
        if (scope.precedingSpan() != 0 && index >= 0) { // :has(+ X) の持ち主は近い方から段の数だけ（BX-334。以前は先行する兄弟を全て書いた）
            List<HtmlNode> siblings = parent.children();
            for (int i = index - 1, left = scope.precedingSpan(); i >= 0 && left > 0; i--) {
                HtmlNode sib = siblings.get(i);
                if (!sib.countsAsSiblingElement()) continue;
                record(sib, false);
                if (left != InvalidationSets.UNBOUNDED) left--;
            }
        }
        if (scope.ancestors()) {
            for (HtmlNode cur = parent; cur != null; cur = cur.parent()) record(cur, false);
        }
    }

    /**
     * {@code root} の子孫のうち的 {@code target} に合う要素を台帳へ書く（{@code root} 自身は含めない）。的が {@link InvalidationTarget#ANY} なら
     * 部分木の全て（{@link ChangeKind#STYLE_SUBTREE}。{@code root} 自身も解き直すが、範囲の外ではないので害は無い）。的の特徴を持つ節が
     * 確実に無い部分木は子孫の Bloom で飛ばす。
     */
    private void descendants(HtmlNode root, InvalidationTarget target) {
        if (target.isAny()) {
            record(root, true);
            return;
        }
        List<HtmlNode> kids = root.children();
        for (int i = 0, n = kids.size(); i < n; i++) {
            HtmlNode child = kids.get(i);
            if (target.rejectsSubtree(child)) continue;
            if (target.matches(child)) record(child, false);
            if (!child.children().isEmpty()) descendants(child, target);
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
