package io.github.bulixengine.core.l2_document.css.selector_matching;

import io.github.bulixengine.core.l2_document.css.selector_matching.Selector.AttrMatcher;
import io.github.bulixengine.core.l2_document.css.selector_matching.Selector.Condition;
import io.github.bulixengine.core.l2_document.css.selector_matching.Selector.Nth;
import io.github.bulixengine.core.l2_document.css.selector_matching.Selector.RelativeSelector;
import io.github.bulixengine.core.l2_document.css.selector_matching.Selector.SelectorToken;
import io.github.bulixengine.core.l2_document.css.element_state.ElementState;
import io.github.bulixengine.core.l2_document.css.element_state.SiblingHasScan;
import io.github.bulixengine.core.l2_document.css.element_state.StateLookup;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.form_controls.FormRules;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import io.github.bulixengine.core.l2_document.dom.form_controls.ConstraintValidator;
import io.github.bulixengine.core.l2_document.dom.node_tree.SelectorIndex;

import java.util.List;
import java.util.Locale;
import org.jetbrains.annotations.Nullable;

/**
 * パース済みセレクタと DOM ノードの照合。
 * 以前は {@code StyleRule} と {@link SelectorToken} に分かれて埋まっていた照合ロジックをここに集約した。
 *
 * 対話状態（:hover / :active / :focus / :focus-visible / :focus-within）および
 * フォーム状態（:checked / :disabled / :indeterminate / :open）は {@link StateLookup} 経由で
 * 複合セレクタごとに照合する。
 *
 * 何が壊れていたか: 結合子（子孫・間接兄弟）の左側は最も近い一致で確定させていて、後戻りしなかった。
 * {@code .a > .b .c} は、{@code .c} に最も近い {@code .b} の親が {@code .a} でなければ、
 * もっと外側の {@code .b}（親が {@code .a}）があっても一致しなかった。いまは全候補を後戻りして試す。
 */
public final class SelectorMatcher {

    /** 実行時の対話状態が無い場合、DOM ノードの静的属性だけから状態を導出する既定の参照先。 */
    public static final StateLookup STATIC_ATTRIBUTES = ElementState::fromNodeAttributes;

    private SelectorMatcher() {}

    /** セレクタ全体（結合子を含む）が静的属性のみで node に一致するか。 */
    public static boolean matches(Selector selector, HtmlNode node) {
        return matches(selector, node, STATIC_ATTRIBUTES);
    }

    /** セレクタ全体（結合子を含む）が指定の要素状態のもとで node に一致するか。 */
    public static boolean matches(Selector selector, HtmlNode node, StateLookup stateLookup) {
        StateLookup lookup = stateLookup != null ? stateLookup : STATIC_ATTRIBUTES;
        if (selector.compounds().isEmpty()) return false;
        return matchesChain(selector, selector.compounds().size() - 1, node, lookup, null);
    }

    /**
     * セレクタの先頭から {@code index} 番目までの複合セレクタ（{@code index} 番目を node に当てる）が、
     * 状態の条件をすべて満たせるものとみなしたときに一致するか。
     *
     * 「node の状態が変わると、どこかの要素の照合が変わり得るか」の判定に使う。{@code .parent:hover .child} の
     * {@code .parent:hover} は {@code .parent} に当たり、右側（{@code .child}）は照合しない。
     */
    public static boolean matchesPrefixIgnoringState(Selector selector, int index, HtmlNode node) {
        if (index < 0 || index >= selector.compounds().size()) return false;
        return matchesChain(selector, index, node, null, null);
    }

    /** 状態の条件を満たせるものとみなした複合セレクタの照合。状態を含む {@code :not()} はどちらにもなり得るので通す。 */
    private static boolean matchesCompoundIgnoringState(SelectorToken token, HtmlNode node) {
        // :has() は子孫の状態にも左右されるので、状態を無視した照合では一致し得るものとして通す
        if (!matchesCompoundWithoutInteractiveState(token, node, STATIC_ATTRIBUTES, false)) return false;
        for (int i = 0, n = token.notSelectors.size(); i < n; i++) {
            Selector not = token.notSelectors.get(i);
            if (not.stateMask() == 0 && matches(not, node, STATIC_ATTRIBUTES)) return false;
        }
        for (int i = 0, n = token.anyOfSelectors.size(); i < n; i++) {
            List<Selector> group = token.anyOfSelectors.get(i);
            boolean any = false;
            for (int j = 0, gn = group.size(); j < gn; j++) {
                Selector s = group.get(j);
                if (s.stateMask() != 0 || matches(s, node, STATIC_ATTRIBUTES)) {
                    any = true;
                    break;
                }
            }
            if (!any) return false;
        }
        return true;
    }

    /**
     * {@code :has()} の持ち主（アンカー）。相対セレクタの左端の複合セレクタが、アンカーから
     * {@code combinator} の関係にある要素に当たったときだけ、そのセレクタは一致とみなす。
     */
    private record Anchor(HtmlNode element, char combinator) {
        boolean accepts(HtmlNode leftmost) {
            return switch (combinator) {
                case '>' -> leftmost.parent() == element;
                case '+' -> previousElementSibling(leftmost) == element;
                // 同じ親の後ろにいるか（子の並びの位置で比べる。以前は先行する兄弟をたどり、候補ごとに兄弟の数だけ歩いた）
                case '~' -> leftmost.parent() != null && leftmost.parent() == element.parent()
                        && leftmost.indexInParent() > element.indexInParent();
                default -> {
                    for (HtmlNode p = leftmost.parent(); p != null; p = p.parent()) {
                        if (p == element) yield true;
                    }
                    yield false;
                }
            };
        }
    }

    /**
     * {@link #walk} の答え: 当たった・この候補では当たらない・もっと前の兄弟を候補にしても当たらない・もっと上の祖先を候補にしても当たらない（後のものほど
     * 強い。Blink の {@code SelectorChecker::MatchStatus} と同じ分け方）。
     */
    private static final int MATCHED = 0, NOT_HERE = 1, NO_SIBLING = 2, NO_ANCESTOR = 3;

    /** {@code index} 番目の複合セレクタを {@code node} に当て、左へ結合子をたどって先頭まで一致するか（{@code states} は {@link #test}）。 */
    private static boolean matchesChain(Selector selector, int index, HtmlNode node, @Nullable StateLookup states, Anchor anchor) {
        return node != null && walk(selector, index, node, states, anchor) == MATCHED;
    }

    /**
     * {@link #matchesChain} の本体。子孫・間接兄弟の結合子は候補を近い方から試し、左の残りが「これより上の祖先（前の兄弟）では当たらない」と答えたら
     * 戻る（BX-370）: 上の候補の祖先は今の候補の祖先に全て含まれるので、残りを試し直しても当たらない。段ごとに祖先を 1 度だけ上るので、費用は深さと結合子の
     * 数の和。以前は全ての組み合わせを試し、5 段の子孫結合子が深さ 40 で 8.9 ms かかった。
     */
    private static int walk(Selector selector, int index, HtmlNode node, @Nullable StateLookup states, Anchor anchor) {
        if (!test(selector.compounds().get(index), node, states)) return NOT_HERE;
        if (index == 0) return anchor == null || anchor.accepts(node) ? MATCHED : NOT_HERE;
        switch (selector.combinators().charAt(index - 1)) {
            case '>': {
                HtmlNode p = parentElement(node);
                return p == null ? NO_ANCESTOR : walk(selector, index - 1, p, states, anchor);
            }
            case '+': {
                HtmlNode s = previousElementSibling(node);
                return s == null ? NO_SIBLING : walk(selector, index - 1, s, states, anchor);
            }
            case '~': {
                for (HtmlNode s = previousElementSibling(node); s != null; s = previousElementSibling(s)) {
                    int found = walk(selector, index - 1, s, states, anchor);
                    if (found != NOT_HERE) return found;
                }
                return NO_SIBLING;
            }
            default: { // ' ' 子孫結合子
                for (HtmlNode p = parentElement(node); p != null; p = parentElement(p)) {
                    int found = walk(selector, index - 1, p, states, anchor);
                    if (found == MATCHED || found == NO_ANCESTOR) return found;
                }
                return NO_ANCESTOR;
            }
        }
    }

    /** 複合セレクタ 1 つの照合。{@code states} が null なら、状態の条件は満たせるものとみなす（{@link #matchesPrefixIgnoringState}）。 */
    private static boolean test(SelectorToken token, HtmlNode node, @Nullable StateLookup states) {
        return states == null ? matchesCompoundIgnoringState(token, node) : matchesCompound(token, node, states);
    }

    /** 親の要素（文書・断片は要素でないので null。以前は {@code * > html} や {@code :not(.a) .b} が文書の節にも当たった）。 */
    private static HtmlNode parentElement(HtmlNode node) {
        HtmlNode p = node.parent();
        return p != null && p.nodeType == NodeType.ELEMENT ? p : null;
    }

    /** 複合セレクタ 1 単位が静的属性のみで node に一致するか。 */
    public static boolean matchesCompound(SelectorToken token, HtmlNode node) {
        return matchesCompound(token, node, STATIC_ATTRIBUTES);
    }

    /** 複合セレクタ 1 単位が指定の要素状態のもとで node に一致するか。 */
    public static boolean matchesCompound(SelectorToken token, HtmlNode node, StateLookup stateLookup) {
        StateLookup lookup = stateLookup != null ? stateLookup : STATIC_ATTRIBUTES;

        if (!matchesCompoundWithoutInteractiveState(token, node, lookup, true)) return false;

        for (int i = 0, n = token.notSelectors.size(); i < n; i++) {
            if (matches(token.notSelectors.get(i), node, lookup)) return false;
        }
        for (int i = 0, n = token.anyOfSelectors.size(); i < n; i++) {
            List<Selector> group = token.anyOfSelectors.get(i);
            boolean any = false;
            for (int j = 0, gn = group.size(); j < gn; j++) {
                if (matches(group.get(j), node, lookup)) {
                    any = true;
                    break;
                }
            }
            if (!any) return false;
        }

        if (token.stateFlags != 0 || token.absentStateFlags != 0) {
            ElementState state = lookup.stateOf(node);
            if (state == null) state = ElementState.NONE;
            if (state.hasAny(token.absentStateFlags)) return false;

            int nonFocusWithin = token.stateFlags & ~ElementState.FOCUS_WITHIN;
            if (nonFocusWithin != 0 && !state.has(nonFocusWithin)) return false;

            if ((token.stateFlags & ElementState.FOCUS_WITHIN) != 0) {
                // :focus-within は祖先方向の照合（自身に FOCUS_WITHIN が立っているか、子孫に FOCUS があるとき成立）。
                // 以前は :focus と同一フラグだったため、子孫ではなく自分のフォーカスで誤って成立していた。
                if (!state.focusWithin() && !hasFocusedDescendant(node, lookup)) return false;
            }
        }

        return true;
    }

    /**
     * 状態（:hover / :checked など）と {@code :not()} / {@code :is()} を除いた構造・属性・文書の条件が node に一致するか。
     */
    public static boolean matchesCompoundWithoutInteractiveState(SelectorToken token, HtmlNode node) {
        return matchesCompoundWithoutInteractiveState(token, node, STATIC_ATTRIBUTES, true);
    }

    private static boolean matchesCompoundWithoutInteractiveState(SelectorToken token, HtmlNode node,
                                                                  StateLookup lookup, boolean evaluateHas) {
        if (node == null) return false;
        int conditions = token.conditions;
        if ((conditions & Condition.NEVER_MATCHES) != 0) return false;
        // :root は文書要素（ルートの子の html）だけ。BX-012 までは文書に html が無いことがあったので、
        // パーサの合成ノードにも一致させていた（html を書いた文書では :root の宣言が 2 つの箱に掛かっていた）
        if ((conditions & Condition.ROOT.bit) != 0 && !isDocumentElement(node)) return false;
        if ((conditions & Condition.SCOPE.bit) != 0) {
            HtmlNode scope = lookup.scopingRoot(); // 断片から問えば、断片は要素でないので何にも当たらない
            if (scope == null || scope.nodeType == NodeType.ROOT ? !isDocumentElement(node) : node != scope) return false;
        }
        if (bloomRejects(token, node)) return false;
        if (token.id != null && !token.id.equals(node.getId())) return false;
        if (!token.tag.equals("*") && !token.tag.equals(node.tag)) return false;

        // 添字ループ: 拡張 for は項目のある一覧ごとに反復子を作る（照合は再スタイルのたびに大量に走る）
        if (!token.classes.isEmpty()) {
            // 整数の比較で絞り、一致したときだけ文字列で確かめる（節の class のハッシュは属性が変わるたびに SelectorIndex が作り直している）
            int[] wanted = token.classHashes();
            for (int i = 0; i < wanted.length; i++) {
                if (!SelectorIndex.hasClass(node, token.classes.get(i), wanted[i])) return false;
            }
        }

        if ((conditions & Condition.EMPTY.bit) != 0 && hasContent(node)) return false;
        if ((conditions & Condition.LINK.bit) != 0 && !isLink(node)) return false;
        if ((conditions & Condition.ENABLED.bit) != 0 && !FormRules.canBeDisabled(node)) return false;
        if ((conditions & (Condition.REQUIRED.bit | Condition.OPTIONAL.bit)) != 0) {
            if (!FormRules.canBeRequired(node)) return false;
            boolean required = node.hasAttribute("required");
            if ((conditions & Condition.REQUIRED.bit) != 0 && !required) return false;
            if ((conditions & Condition.OPTIONAL.bit) != 0 && required) return false;
        }
        for (int i = 0, n = token.attrMatchers.size(); i < n; i++) {
            AttrMatcher m = token.attrMatchers.get(i);
            if (!m.matches(node.getAttribute(m.name()))) return false;
        }
        if ((conditions & (Condition.FORM_STATE | Condition.DOCUMENT_STATE)) != 0 && !matchesDocumentConditions(conditions, node)) {
            return false;
        }
        for (int i = 0, n = token.langRanges.size(); i < n; i++) {
            if (!matchesLanguage(token.langRanges.get(i), languageOf(node))) return false;
        }
        for (int i = 0, n = token.directions.size(); i < n; i++) {
            if (!token.directions.get(i).equals(Directionality.of(node))) return false;
        }
        if (!matchesStructuralPosition(token, node, lookup)) return false;
        if (evaluateHas) {
            for (int i = 0, n = token.hasSelectors.size(); i < n; i++) {
                if (!matchesHas(token.hasSelectors.get(i), node, lookup)) return false;
            }
        }
        return true;
    }

    // ---- :has()

    /** {@code :has()} の相対セレクタのうち 1 つでも、{@code anchor} から見て一致する要素があるか。 */
    private static boolean matchesHas(List<RelativeSelector> group, HtmlNode anchor, StateLookup lookup) {
        SiblingHasScan scan = lookup.siblingHasScan();
        for (RelativeSelector relative : group) {
            if (descendantBloomRejects(relative, anchor)) continue;
            if (matchesRelative(relative, anchor, lookup, scan)) return true;
        }
        return false;
    }

    /**
     * 相対セレクタ 1 つが {@code anchor} から見て一致するか（BX-334）。候補は相対セレクタの形で決め、一致した所で打ち切る:
     * <ul>
     *   <li>{@code +} だけの連なり（{@code + X}・{@code + A + X}）: 主語は持ち主の（複合セレクタの数）個後ろの要素だけ。文字の節は飛ばす。</li>
     *   <li>単純な {@code ~ X}: 後続の兄弟のどれか。組み立ての作業域があれば、同じ親・同じ相対セレクタにつき後ろから 1 度だけ調べる
     *       （{@link SiblingHasScan}）。</li>
     *   <li>兄弟の結合子だけ（{@code + A ~ X}・{@code ~ A + X}）: 後続の兄弟（部分木は見ない）。{@code >} で始まり残りが兄弟の結合子なら子だけ。</li>
     *   <li>子孫・子の結合子を含む（{@code X}・{@code + A X}）: 部分木（兄弟で始まるなら後続の兄弟の部分木）。</li>
     * </ul>
     * 以前は兄弟で始まる全ての相対セレクタで後続の兄弟の部分木を全て列挙し、一致した後も列挙を続けた。
     */
    private static boolean matchesRelative(RelativeSelector relative, HtmlNode anchor, StateLookup lookup, SiblingHasScan scan) {
        Selector selector = relative.selector();
        int last = selector.compounds().size() - 1;
        char lead = relative.combinator();
        String inner = selector.combinators();
        boolean siblingsOnly = onlySiblingCombinators(inner);
        Anchor boundary = new Anchor(anchor, lead);
        if ((lead == '+' || lead == '~') && siblingsOnly) {
            if (lead == '+' && inner.indexOf('~') < 0) {
                HtmlNode c = anchor;
                for (int i = 0; i <= last && c != null; i++) c = nextElementSibling(c);
                if (c == null) return false;
                if (scan != null) scan.visit();
                return matchesChain(selector, last, c, lookup, boundary);
            }
            if (lead == '~' && last == 0) return laterSiblingMatches(relative, anchor, lookup, scan);
            for (HtmlNode c = nextElementSibling(anchor); c != null; c = nextElementSibling(c)) {
                if (scan != null) scan.visit();
                if (matchesChain(selector, last, c, lookup, boundary)) return true;
            }
            return false;
        }
        if (lead == '>' && siblingsOnly) {
            for (HtmlNode child : anchor.children()) {
                if (!isCountableElement(child)) continue;
                if (scan != null) scan.visit();
                if (matchesChain(selector, last, child, lookup, boundary)) return true;
            }
            return false;
        }
        if (lead == '+' || lead == '~') {
            for (HtmlNode c = nextElementSibling(anchor); c != null; c = nextElementSibling(c)) {
                if (subtreeMatches(c, selector, last, lookup, boundary, scan)) return true;
            }
            return false;
        }
        for (HtmlNode child : anchor.children()) {
            if (isCountableElement(child) && subtreeMatches(child, selector, last, lookup, boundary, scan)) return true;
        }
        return false;
    }

    /**
     * 単純な {@code :has(~ X)}: {@code anchor} より後ろの兄弟に X があるか。作業域があれば、X に一致する最後の子の位置を同じ親・同じ相対セレクタ
     * につき後ろから 1 度だけ調べ、持ち主の位置と比べる（現在の要素自身は含めない）。無ければ前から調べて一致した所で打ち切る。
     */
    private static boolean laterSiblingMatches(RelativeSelector relative, HtmlNode anchor, StateLookup lookup,
                                               SiblingHasScan scan) {
        HtmlNode parent = anchor.parent();
        if (parent == null) return false;
        SelectorToken subject = relative.selector().compounds().get(0);
        if (scan == null) {
            for (HtmlNode c = nextElementSibling(anchor); c != null; c = nextElementSibling(c)) if (test(subject, c, lookup)) return true;
            return false;
        }
        int at = scan.lastMatch(relative, parent);
        if (at == SiblingHasScan.UNKNOWN) {
            at = -1;
            List<HtmlNode> kids = parent.children();
            for (int i = kids.size() - 1; i >= 0; i--) {
                HtmlNode c = kids.get(i);
                if (!isCountableElement(c)) continue;
                scan.visit();
                if (test(subject, c, lookup)) {
                    at = i;
                    break;
                }
            }
            scan.remember(relative, parent, at);
        }
        return at > anchor.indexInParent();
    }

    /** {@code root} とその子孫のどれかが相対セレクタの主語として一致するか（一致した所で打ち切る）。 */
    private static boolean subtreeMatches(HtmlNode root, Selector selector, int last, StateLookup lookup,
                                          Anchor boundary, SiblingHasScan scan) {
        if (scan != null) scan.visit();
        if (matchesChain(selector, last, root, lookup, boundary)) return true;
        for (HtmlNode child : root.children()) {
            if (isCountableElement(child) && subtreeMatches(child, selector, last, lookup, boundary, scan)) return true;
        }
        return false;
    }

    /** 結合子の列が兄弟の結合子（{@code +}・{@code ~}）だけか（空も真）。 */
    private static boolean onlySiblingCombinators(String combinators) {
        for (int i = 0, n = combinators.length(); i < n; i++) {
            char c = combinators.charAt(i);
            if (c != '+' && c != '~') return false;
        }
        return true;
    }

    // ---- 文書や入力の状態で決まる疑似クラス

    /** 文書や入力の状態で決まる条件（{@link Condition#FORM_STATE}・{@link Condition#DOCUMENT_STATE}）が全て成り立つか。 */
    private static boolean matchesDocumentConditions(int c, HtmlNode node) {
        if ((c & Condition.PLACEHOLDER_SHOWN.bit) != 0 && !isPlaceholderShown(node)) return false;
        if ((c & (Condition.READ_WRITE.bit | Condition.READ_ONLY.bit)) != 0) {
            boolean readWrite = isReadWrite(node);
            if ((c & Condition.READ_WRITE.bit) != 0 && !readWrite) return false;
            if ((c & Condition.READ_ONLY.bit) != 0 && readWrite) return false;
        }
        if ((c & (Condition.VALID.bit | Condition.INVALID_VALUE.bit)) != 0) {
            Boolean valid = validity(node);
            if ((c & Condition.VALID.bit) != 0 && valid != Boolean.TRUE) return false;
            if ((c & Condition.INVALID_VALUE.bit) != 0 && valid != Boolean.FALSE) return false;
        }
        if ((c & (Condition.IN_RANGE.bit | Condition.OUT_OF_RANGE.bit)) != 0) {
            Boolean in = rangeState(node);
            if ((c & Condition.IN_RANGE.bit) != 0 && in != Boolean.TRUE) return false;
            if ((c & Condition.OUT_OF_RANGE.bit) != 0 && in != Boolean.FALSE) return false;
        }
        if ((c & Condition.DEFINED.bit) != 0 && documentOf(node) instanceof HtmlDocument doc && !doc.isElementDefined(node.tag)) {
            return false;
        }
        return (c & Condition.TARGET.bit) == 0 || (documentOf(node) instanceof HtmlDocument doc && doc.getTargetElement() == node);
    }

    private static HtmlNode documentOf(HtmlNode node) {
        return node.getOwnerDocument() instanceof HtmlNode doc ? doc : null;
    }

    /** {@code placeholder} を持つ入力欄で、値が空のとき（HTML §4.16.3）。 */
    private static boolean isPlaceholderShown(HtmlNode node) {
        if (!(node instanceof HtmlElement el)) return false;
        boolean textarea = node.is(io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole.TEXTAREA);
        boolean input = node.is(io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole.INPUT) && supportsPlaceholder(inputType(node));
        if (!textarea && !input) return false;
        String placeholder = node.getAttribute("placeholder");
        return placeholder != null && !placeholder.isEmpty() && ConstraintValidator.getControlValue(el).isEmpty();
    }

    private static boolean supportsPlaceholder(String type) {
        return switch (type) {
            case "text", "search", "url", "tel", "email", "password", "number" -> true;
            default -> false;
        };
    }

    private static String inputType(HtmlNode node) {
        String type = node.getAttribute("type");
        return type == null || type.isBlank() ? "text" : type.trim().toLowerCase(Locale.ROOT);
    }

    /** 利用者が値を編集できる要素（HTML §4.16.3 の :read-write）。 */
    private static boolean isReadWrite(HtmlNode node) {
        if (node.nodeType != NodeType.ELEMENT) return false;
        boolean editableControl = switch (node.tag) {
            case "textarea" -> true;
            case "input" -> node instanceof io.github.bulixengine.api.form.HTMLInputElement input && FormRules.isTypedInto(input);
            default -> false;
        };
        if (editableControl) return io.github.bulixengine.core.l2_document.dom.form_controls.TextControls.isMutable(node);
        // contenteditable は編集ホストとその子孫（false の島は除く。BX-361E）
        return io.github.bulixengine.core.l2_document.dom.ranges_and_selection.EditableDom.isContentEditable(node);
    }

    /**
     * 制約検証の結果。検証の対象でない要素は null、対象なら妥当かどうか。
     * {@code form} は持ち主である部品、{@code fieldset} は子孫の部品がすべて妥当なら妥当（HTML §4.16.3）。
     */
    private static Boolean validity(HtmlNode node) {
        if (!(node instanceof HtmlElement el)) return null;
        if (node.is(io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole.FORM)) return allValid(FormRules.controlsOf(node));
        if (node.is(io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole.FIELDSET)) return allValid(FormRules.controlsIn(node, c -> true));
        if (!ConstraintValidator.willValidate(el)) return null;
        return el.getValidity().isValid();
    }

    private static boolean allValid(List<HtmlNode> controls) {
        for (HtmlNode c : controls) if (ConstraintValidator.willValidate(c) && !ConstraintValidator.validity(c).isValid()) return false;
        return true;
    }

    /** 範囲の制約。範囲が当てはまらない要素は null、当てはまるなら範囲内かどうか。 */
    private static Boolean rangeState(HtmlNode node) {
        if (!(node instanceof HtmlElement el) || !node.is(io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole.INPUT)) return null;
        switch (inputType(node)) {
            case "number", "range", "date", "month", "week", "time", "datetime-local" -> {
            }
            default -> {
                return null;
            }
        }
        // min / max を書いていない number なども範囲内として扱う（ブラウザの :in-range と同じ）
        if (!ConstraintValidator.willValidate(el) || node.hasAttribute("readonly")) return null;
        var state = el.getValidity();
        return !(state.isRangeOverflow() || state.isRangeUnderflow());
    }

    // ---- :lang() / :dir()

    /** 要素の言語。自分か最も近い祖先の {@code lang}（{@code xml:lang}）。無ければ空。 */
    private static String languageOf(HtmlNode node) {
        return ElementLanguage.of(node);
    }

    private static boolean matchesLanguage(List<String> ranges, String language) {
        for (String range : ranges) {
            if (languageMatches(range, language)) return true;
        }
        return false;
    }

    /** RFC 4647 の拡張フィルタリング（{@code en} は {@code en-US} に、{@code *-US} は {@code en-US} に合う）。 */
    static boolean languageMatches(String range, String language) {
        if (language.isEmpty()) return range.isEmpty();
        if (range.equals("*")) return true;
        String[] r = range.split("-");
        String[] t = language.split("-");
        if (!r[0].equals("*") && !r[0].equals(t[0])) return false;
        int ri = 1;
        int ti = 1;
        while (ri < r.length) {
            if (r[ri].equals("*")) {
                ri++;
            } else if (ti >= t.length) {
                return false;
            } else if (r[ri].equals(t[ti])) {
                ri++;
                ti++;
            } else if (t[ti].length() == 1) {
                return false;
            } else {
                ti++;
            }
        }
        return true;
    }

    private static boolean hasFocusedDescendant(HtmlNode node, StateLookup stateLookup) {
        if (node == null || stateLookup == null) return false;
        for (HtmlNode child : node.children()) {
            ElementState childState = stateLookup.stateOf(child);
            if (childState != null && (childState.focus() || childState.focusWithin())) return true;
            if (hasFocusedDescendant(child, stateLookup)) return true;
        }
        return false;
    }

    // ---- 位置（:nth-*）

    private static boolean matchesStructuralPosition(SelectorToken token, HtmlNode node, StateLookup lookup) {
        for (int i = 0, n = token.nths.size(); i < n; i++) {
            Nth nth = token.nths.get(i);
            // :nth-child(An+B of S) は S に合う要素だけが対象
            if (nth.hasFilter() && !matchesAnyOf(nth.of(), node, lookup)) return false;
            int index = siblingIndex(node, nth, lookup);
            if (index <= 0 || !nth.matchesIndex(index)) return false;
        }
        return true;
    }

    private static boolean matchesAnyOf(List<Selector> selectors, HtmlNode node, StateLookup lookup) {
        for (int i = 0, n = selectors.size(); i < n; i++) {
            if (matches(selectors.get(i), node, lookup)) return true;
        }
        return false;
    }

    /**
     * 要素の兄弟の中での 1 始まりの位置。{@code ofType} なら同じ型の兄弟の中で、{@code of S} があれば
     * {@code S} に合う兄弟の中で数える。親が無ければ 1。
     */
    private static int siblingIndex(HtmlNode node, Nth nth, StateLookup lookup) {
        if (node.parent() == null) return 1;
        // 型・of S で絞らない数え方は、子の並びが保つ位置から O(1)（BX-265。以前は照合のたびに兄弟を全部数え、1 万個の子の解き直しが 2 乗だった）
        int at = nth.ofType() || nth.hasFilter() ? -1 : node.siblingElementPosition(nth.fromEnd());
        if (at >= 0) return at + 1;
        int count = 0, found = -1;
        for (HtmlNode child : node.parent().children()) {
            if (!isCountableElement(child) || (nth.ofType() && !child.tag.equals(node.tag))) continue;
            if (nth.hasFilter() && !matchesAnyOf(nth.of(), child, lookup)) continue;
            count++;
            if (child == node) found = count;
        }
        return found < 0 ? -1 : nth.fromEnd() ? count - found + 1 : found;
    }

    private static boolean isLink(HtmlNode node) {
        return (node.is(io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole.LINK) || "area".equals(node.tag)) && node.hasAttribute("href");
    }

    private static boolean isDocumentElement(HtmlNode node) {
        return node.nodeType == NodeType.ELEMENT && "html".equals(node.tag)
                && (node.parent() == null || node.parent().nodeType == NodeType.ROOT);
    }

    private static boolean hasContent(HtmlNode node) {
        if (node.text() != null && !node.text().trim().isEmpty()) return true;
        for (HtmlNode c : node.children()) {
            if (c.isPseudoNode()) continue;
            if (c.nodeType != NodeType.TEXT) return true;
            if (c.text() != null && !c.text().trim().isEmpty()) return true;
        }
        return false;
    }

    /** タグ・id・class の Bloom で、確実に一致しない節を O(1) で棄却する（{@link SelectorIndex}。番号の有無に依らない）。 */
    private static boolean bloomRejects(SelectorToken token, HtmlNode node) {
        return SelectorIndex.rejectsSelf(node, token.requiredBloom());
    }

    /** {@code :has(> .x)} / {@code :has(.x)}: 主語の Bloom が子孫 Bloom に含まれなければ、子孫に当たりはない。 */
    private static boolean descendantBloomRejects(RelativeSelector relative, HtmlNode anchor) {
        char c = relative.combinator();
        if (c == '+' || c == '~') return false;
        SelectorToken subject = relative.selector().subject();
        if (subject == null || !subject.hasSelectors.isEmpty()) return false;
        return SelectorIndex.rejectsDescendants(anchor, subject.requiredBloom());
    }

    /** 前の兄弟の要素。子の並びの位置（{@link HtmlNode#indexInParent}）から O(1) で戻る。並びに載らない仮想の節は null。 */
    /** 後ろの最初の数える要素（文字の節・{@code template}・疑似要素は飛ばす）。 */
    private static HtmlNode nextElementSibling(HtmlNode node) {
        if (node == null || node.parent() == null) return null;
        List<HtmlNode> siblings = node.parent().children();
        int at = node.indexInParent();
        if (at < 0) return null;
        for (int i = at + 1, n = siblings.size(); i < n; i++) {
            HtmlNode sib = siblings.get(i);
            if (isCountableElement(sib)) return sib;
        }
        return null;
    }

    private static HtmlNode previousElementSibling(HtmlNode node) {
        if (node == null || node.parent() == null) return null;
        List<HtmlNode> siblings = node.parent().children();
        for (int i = node.indexInParent() - 1; i >= 0; i--) {
            HtmlNode sib = siblings.get(i);
            if (isCountableElement(sib)) return sib;
        }
        return null;
    }

    private static boolean isCountableElement(HtmlNode node) {
        return node.countsAsSiblingElement();
    }
}
