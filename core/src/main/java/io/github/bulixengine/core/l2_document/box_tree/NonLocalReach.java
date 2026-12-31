package io.github.bulixengine.core.l2_document.box_tree;

import io.github.bulixengine.core.l2_document.box_tree.generated_content.Counters;
import io.github.bulixengine.core.l2_document.box_tree.box_node.TextContent;
import io.github.bulixengine.core.l2_document.css.selector_matching.Directionality;
import io.github.bulixengine.core.l2_document.css.stylesheet.InvalidationSets;
import io.github.bulixengine.core.l2_document.css.stylesheet.RuleSet;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.stylesheet.StyleSheet;
import io.github.bulixengine.core.l2_document.css.keyword_types.CssKeywords;
import io.github.bulixengine.core.l2_document.dom.dom_types.ChangeKind;
import io.github.bulixengine.core.l2_document.dom.document_context.ChangeLedger;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * 箱の木の非局所の依存が、台帳の 1 件から届く節（BX-262 ⑩・計画書 §1.13 決定 BK）。以前は {@code :has()}・{@code text-transform:
 * capitalize}・CSS カウンタが 1 つでもあるシートで、台帳に 1 件あれば前回の箱の木を捨てて全体を作り直していた。
 * <ul>
 *   <li><b>{@code :has()}</b>: 持ち主が規則の主語なら（{@link InvalidationSets#hasReach}）、持ち主は {@code :has()} の中で変わった節の
 *       祖先（{@code :has(+ X)}・{@code :has(~ X)} があれば、祖先と変わった節の先行する兄弟も。{@code +} の連なりなら前へその数だけ。
 *       {@link InvalidationSets#hasSiblingReach}）にいる。子の並びが変わった節は、それ自身（{@code :has(> X)}。台帳に {@code STYLE} としても
 *       載る）と、兄弟の結合子があればその子の全て（挿入・削除の位置は台帳に無い）も持ち主になり得る。持ち主の子孫へは継承の規則で届く（主語でない持ち主
 *       〔{@code .a:has(.x) .b}〕と、引数の入れ子が持ち主の外を読む規則は範囲を絞れないので、一致を変え得る変化なら呼び出し側が全体を解き直す。
 *       {@link #wholeTree}）。</li>
 *   <li><b>{@code capitalize}</b>: 語の続き（{@link TextContent#continuesWord}）は DOM の前の文字だけを読む。変わった中身の後ろで、語の
 *       中で開く書式の要素の中をたどって届く文字の節を、文字のある兄弟に当たるまで挙げる（それより後ろはその兄弟の文字を読む）。
 *       スタイルの変化は前の文字を変えないので届かない。</li>
 * </ul>
 * {@code dir=auto} と {@code bdi} の向き（{@link Directionality}）は中身の最初の強い文字で決まるので、中身が変わった節から最も近いその要素を
 * 解き直す（向きを固定する {@code dir} が間にあれば届かない。祖先を 1 回たどるだけ）。
 * カウンタの番号は要素のスタイルに効かないので、届く節は無い: 番号を動かし得る変更（{@link #renumbers}）があれば、呼び出し側が組み終えた木の上で
 * 数え直す（{@link CounterPass}。BX-412。以前は全体を解き直した）。規則の事実は規則の集合（{@link RuleSet}）の
 * 値の一部で、集合を作り直したときだけ変わる（BX-285。以前は規則の版を覚えて比べていた）。
 */
final class NonLocalReach {
    private boolean counters;
    /** 前に全体を組んだとき、生成内容が番号か引用符の深さを読んだか（{@link Counters#asked}。規則の字句に現れない {@code var()} の分）。 */
    private boolean counted;
    /** 前に全体を組んだとき、番号を読んで箱を作らなかった生成内容があったか（{@link Counters#hidden}。箱の木の上では数え直せない）。 */
    private boolean hidden;
    /** 読んでいる台帳に、番号を動かし得る変更があるか（{@link #numbers}）。 */
    private boolean renumbers;
    /** 前回の箱の木に、{@code capitalize} の要素（算出値）があり得るか（{@link #sees}）。 */
    private boolean capitalize;
    private int has, siblingReach;
    /** 祖先をたどり終えた節（1 回の台帳の読みの間。同じ祖先の列を台帳の件数だけたどらない）。 */
    private final Set<HtmlNode> climbed = Collections.newSetFromMap(new IdentityHashMap<>());
    /**
     * 限りの無い先行する兄弟（{@code :has(~ X)}）として挙げた節（1 回の台帳の読みの間）。ここにある節より前の要素の兄弟は全て挙げてあるので、
     * 次の節からの歩きはそこで止まる（BX-334。以前は台帳の件数だけ先頭まで歩き、台帳に兄弟が並ぶと兄弟の数の二乗になった）。
     */
    private final Set<HtmlNode> walkedAll = Collections.newSetFromMap(new IdentityHashMap<>());

    /** 規則の事実を読む（規則の集合の派生。集合が同じなら同じ値）。 */
    void read(StyleSheet s) {
        RuleSet rules = s != null ? s.rules() : RuleSet.EMPTY;
        counters = rules.usesCounters();
        has = rules.usesHasSelectors() ? rules.invalidationSets().hasReach() : 0;
        siblingReach = has != 0 ? rules.invalidationSets().hasSiblingReach() : 0;
        renumbers = false;
    }

    /** 台帳の {@code i} 件目が、解き直した要素の前後を比べても分からない形で番号を動かし得るか: 子の出入りと、番号を決める属性。 */
    void numbers(ChangeLedger ledger, int i) {
        renumbers |= ledger.frozenIs(i, ChangeKind.CHILDREN) || ledger.frozenIs(i, ChangeKind.RETURNED)
                || ledger.frozenIs(i, ChangeKind.ATTR) && Counters.numbering(ledger.frozenDetail(i));
    }

    boolean renumbers() { return renumbers; }

    /** 全体を組み始める: 要素の算出値から決める事実を忘れる。 */
    void begin() {
        capitalize = false;
    }

    /**
     * 箱の木を組む間に、要素の算出スタイルを見る。{@code capitalize} を使うかは宣言の在りかでなく算出値で決める: シートの字句だけを探すと、
     * {@code style} 属性と {@code var()} の {@code capitalize} を見落とし、前の文字が変わっても古い字が残った（不具合 47。BX-399B）。
     */
    void sees(Style style) {
        capitalize |= style.inherited.textTransform == CssKeywords.TextTransform.CAPITALIZE;
    }

    /** 全体を組み終えた（カウンタを使わないと思って組んだ文書なら、変わった所だけでも）: 組んだ結果から決める事実を覚える。 */
    void counted(Counters counters) {
        counted = counters.asked();
        hidden = counters.hidden();
    }

    boolean counters() { return counters || counted; }

    /**
     * 台帳の {@code i} 件目が、箱の木の全体の解き直しを要する: 箱を作らない生成内容が番号を読む文書の変化と、持ち主を絞れない {@code :has()}
     * （{@link InvalidationSets#HAS_ELSEWHERE}）のある文書の、子の出入りと文字の変化（出入りした部分木と {@code :empty}・{@code :dir()} が一致を
     * 変え得る）。class・属性・状態の変化は、{@code :has()} の中の選択子が読む名前のものだけが、文書全体の 1 件として台帳に載る（BX-411。以前は、
     * どの変化でも全体を解き直し、リンクの {@code :hover} が替わるだけで要素 1 万の頁が 0.3 秒止まった）。
     */
    boolean wholeTree(ChangeLedger ledger, int i) {
        return hidden || (has & InvalidationSets.HAS_ELSEWHERE) != 0
                && (ledger.frozenIs(i, ChangeKind.CHILDREN) || ledger.frozenIs(i, ChangeKind.RETURNED) || ledger.frozenIs(i, ChangeKind.TEXT));
    }

    void clear() {
        climbed.clear();
        walkedAll.clear();
    }

    /**
     * 台帳の節 {@code n} の変化が届く節を挙げる: {@code :has()} の持ち主になり得る要素を {@code restyle} へ、語の続きを読む文字の節を
     * {@code text} へ。{@code childList} は {@code n} の子の並びが変わった、{@code textChanged} は {@code n}（文字の節）の文字が変わった。
     */
    void reach(HtmlNode n, boolean childList, boolean textChanged, Consumer<HtmlNode> restyle, Consumer<HtmlNode> text) {
        if ((has & (InvalidationSets.HAS_ANCESTORS | InvalidationSets.HAS_SIBLINGS)) != 0) hasOwners(n, childList, (has & InvalidationSets.HAS_SIBLINGS) != 0, restyle);
        if (capitalize && (childList || textChanged)) wordFollowers(n, childList, text);
        if (childList || textChanged) {
            HtmlNode auto = Directionality.autoRoot(n); // 中身で向きを決める要素（dir=auto・bdi）の向きは中身の変化で変わる（BX-361D）
            if (auto != null) restyle.accept(auto);
        }
    }

    private void hasOwners(HtmlNode n, boolean childList, boolean siblings, Consumer<HtmlNode> restyle) {
        // 子の並びが変わった節自身（:has(> X) の持ち主）は、子の増減が台帳に STYLE としても載せる（HtmlDocument#childListChanged）
        if (childList && siblings) for (HtmlNode c : n.children()) element(c, restyle);
        if (siblings) preceding(n, restyle);
        for (HtmlNode cur = n.parent(); cur != null && cur.nodeType == NodeType.ELEMENT && climbed.add(cur); cur = cur.parent()) {
            restyle.accept(cur);
            if (siblings) preceding(cur, restyle);
        }
    }

    /** {@code n} の前の要素の兄弟を、近い方から {@link #siblingReach} 個まで。 */
    private void preceding(HtmlNode n, Consumer<HtmlNode> restyle) {
        if (n.parent() == null) return;
        List<HtmlNode> sib = n.parent().children();
        boolean all = siblingReach == InvalidationSets.UNBOUNDED;
        for (int i = n.indexInParent() - 1, left = siblingReach; i >= 0 && left > 0; i--) { // 位置は子の並びが保つ（以前は indexOf で探した）
            HtmlNode s = sib.get(i);
            if (s.nodeType != NodeType.ELEMENT) continue;
            if (all && !walkedAll.add(s)) return; // s とそれより前は、前の歩きが挙げた
            restyle.accept(s);
            if (!all) left--;
        }
    }

    private static void element(HtmlNode n, Consumer<HtmlNode> restyle) {
        if (n.nodeType == NodeType.ELEMENT) restyle.accept(n);
    }

    private static void wordFollowers(HtmlNode n, boolean childList, Consumer<HtmlNode> text) {
        if (childList) for (HtmlNode c : n.children()) leading(c, text); // 変わった位置は台帳に無いので、子の全てが後ろになり得る
        for (HtmlNode cur = n; cur.parent() != null; cur = cur.parent()) {
            List<HtmlNode> sib = cur.parent().children();
            for (int i = sib.indexOf(cur) + 1; i < sib.size(); i++) {
                HtmlNode s = sib.get(i);
                leading(s, text);
                if (TextContent.lastChar(s) >= 0) return; // この兄弟より後ろの文字は、この兄弟の最後の文字を読む
            }
        }
    }

    /** 節 {@code s} の中で、前の兄弟の文字を語の続きとして読む文字の節（語の中で開く書式の要素の中を、文字に当たるまで）。 */
    private static void leading(HtmlNode s, Consumer<HtmlNode> text) {
        if (s.nodeType == NodeType.TEXT) {
            if (s.text() != null && !s.text().isBlank()) text.accept(s);
            return;
        }
        if (s.nodeType != NodeType.ELEMENT || !s.definition().inlineFormatting()) return;
        for (HtmlNode c : s.children()) {
            leading(c, text);
            if (TextContent.lastChar(c) >= 0) return;
        }
    }
}
