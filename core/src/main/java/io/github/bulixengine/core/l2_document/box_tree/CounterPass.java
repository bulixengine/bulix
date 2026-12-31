package io.github.bulixengine.core.l2_document.box_tree;

import io.github.bulixengine.core.l2_document.box_tree.generated_content.Counters;
import io.github.bulixengine.core.l2_document.box_tree.generated_content.MarkerBoxes;
import io.github.bulixengine.core.l2_document.box_tree.generated_content.PseudoBoxes;
import io.github.bulixengine.core.l2_document.box_tree.box_inputs.StyleSource;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxChildren;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxChunk;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind;
import io.github.bulixengine.core.l2_document.box_tree.box_types.CounterLists;
import io.github.bulixengine.core.l2_document.box_tree.box_types.CounterReads;
import io.github.bulixengine.core.l2_document.box_tree.box_types.MarkerRules;
import io.github.bulixengine.core.l2_document.box_tree.box_types.ViewImages;
import io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle;
import io.github.bulixengine.core.l2_document.css.stylesheet.named_definitions.CounterStyles;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 組み終えた箱の木を文書順に辿り、番号と引用符の深さの替わった生成内容だけを作り直す（BX-412）。番号は文書の前の方で決まる非局所の値だが、
 * スタイルには効かないので、番号が動いても要素を解き直さない（以前は、カウンタを使う文書では 1 要素の変化でも全ての節を解き直した）。
 * 数え方は全体を組むとき（{@link BoxTreeCompiler}）と同じ {@link Counters} で、当てる順も同じ: 要素の宣言 → マーカー → {@code ::before} → 子 →
 * {@code ::after}。箱を作らない要素は数えない。
 */
final class CounterPass {
    private final Counters counters;
    private final StyleSource styles;
    private final CounterStyles counterStyles;
    private final ViewImages images;
    /** 作り直した箱の数。 */
    int rebuilt;
    /** 箱の出入りや {@code ::first-letter} の持ち主が替わり得るので、ここでは直しきれないか（呼び手が全体を組み直す）。 */
    boolean whole;

    CounterPass(Counters counters, StyleSource styles, CounterStyles counterStyles, ViewImages images) {
        this.counters = counters;
        this.styles = styles;
        this.counterStyles = counterStyles;
        this.images = images;
    }

    /**
     * 解き直した要素の前後の箱が、後ろの番号と引用符の深さに同じだけ効くか（番号の値そのものは見ない）。{@code prev} は前回の箱、残りは
     * 新しい箱の種類・スタイル・生成内容。
     */
    static boolean steady(BoxNode prev, BoxKind kind, Style style, BoxNode marker, BoxNode before, BoxNode after) {
        boolean was = prev != null && prev.kind != BoxKind.NONE, is = kind != BoxKind.NONE;
        if (!was || !is) return was == is;
        return (prev.kind == BoxKind.CONTENTS) == (kind == BoxKind.CONTENTS) && declares(prev.style, style)
                && ((prev.style.facts.containment ^ style.facts.containment) & ComputedStyle.CONTAIN_STYLE) == 0
                && steady(prev.marker(), marker) && steady(prev.pseudoChild(BoxNode.Pseudo.BEFORE), before)
                && steady(prev.pseudoChild(BoxNode.Pseudo.AFTER), after);
    }

    /** 生成内容の箱 {@code a} と {@code b}（どちらも無ければ null）で同じか。番号に依るようになったマーカーは、値をまだ読んでいない。 */
    private static boolean steady(BoxNode a, BoxNode b) {
        if (a == b) return true;
        return a != null && b != null && declares(a.style, b.style) && CounterReads.sameDepth(a.extras.reads(), b.extras.reads())
                && (a.ordinal() == MarkerRules.NO_ORDINAL) == (b.ordinal() == MarkerRules.NO_ORDINAL) && steady(a.marker(), b.marker());
    }

    private static boolean declares(Style a, Style b) {
        return a == b || MarkerRules.listItem(a) == MarkerRules.listItem(b) && (a.rare == b.rare || Objects.equals(a.rare.counterReset, b.rare.counterReset)
                && Objects.equals(a.rare.counterIncrement, b.rare.counterIncrement) && Objects.equals(a.rare.counterSet, b.rare.counterSet));
    }

    /** 箱 {@code b} とその部分木を数え直した箱（何も替わらなければ {@code b}）。 */
    BoxNode over(BoxNode b) {
        if (b.kind == BoxKind.NONE || b.kind == BoxKind.TEXT) return b;
        boolean element = b.node.nodeType == NodeType.ELEMENT, counts = b.kind != BoxKind.CONTENTS;
        if (element) styles.scope().push(b.node, b.style);
        if (counts && element) counters.apply(b.node, b.style, MarkerRules.listItem(b.style));
        int mark = counts ? counters.mark(element && (b.style.facts.containment & ComputedStyle.CONTAIN_STYLE) != 0) : 0;
        BoxNode m = b.marker(), bf = b.pseudoChild(BoxNode.Pseudo.BEFORE), af = b.pseudoChild(BoxNode.Pseudo.AFTER);
        BoxNode marker = marker(m, b.style), before = pseudo(bf);
        BoxChildren kids = over(b.children);
        BoxNode after = pseudo(af);
        if (counts) counters.release(mark);
        if (element) styles.scope().pop();
        if (marker == m && before == bf && kids == b.children && after == af) return b;
        rebuilt++;
        return b.withGenerated(marker, before, kids, after);
    }

    private BoxChildren over(BoxChildren kids) {
        List<BoxChunk> out = null;
        for (int k = 0, kc = kids.chunkCount(); k < kc; k++) {
            BoxChunk c = kids.chunk(k);
            BoxNode[] items = null;
            for (int i = 0, n = c.size(); i < n; i++) {
                BoxNode b = c.get(i), nb = over(b);
                if (nb != b && items == null) {
                    items = new BoxNode[n];
                    for (int j = 0; j < n; j++) items[j] = c.get(j);
                }
                if (items != null) items[i] = nb;
            }
            if (items != null && out == null) {
                out = new ArrayList<>(kc);
                for (int j = 0; j < k; j++) out.add(kids.chunk(j));
            }
            if (out != null) out.add(items != null ? new BoxChunk(items) : c);
        }
        return out == null ? kids : BoxChildren.ofChunks(out);
    }

    private BoxNode pseudo(BoxNode p) {
        if (p == null) return null;
        counters.apply(null, p.style, MarkerRules.listItem(p.style));
        BoxNode marker = marker(p.marker(), p.style), now = content(p);
        return marker == p.marker() ? now : now.withMarker(marker);
    }

    /** スタイル {@code owner} の項目のマーカー（番号の記号なら番号を、{@code content} なら読んだ値を比べる）。 */
    private BoxNode marker(BoxNode m, Style owner) {
        if (m == null) return null;
        if (m.ordinal() == MarkerRules.NO_ORDINAL) return content(m);
        int now = counters.value(CounterLists.LIST_ITEM);
        if (now == m.ordinal()) return m;
        rebuilt += 2;
        return MarkerBoxes.numbered(m, owner, now, styles, counterStyles);
    }

    private BoxNode content(BoxNode p) {
        CounterReads r = p.extras.reads();
        if (r == null || counters.pass(r)) return p;
        rebuilt += 2;
        whole |= styles.usesFirstLetter(); // 文字が替わると、最初の文字を持つ箱も替わり得る
        BoxNode now = PseudoBoxes.regenerate(p, styles, counters, counterStyles, images);
        if (now != null) return now;
        whole = true; // 空になったマーカーは箱を作らない
        return p;
    }
}
