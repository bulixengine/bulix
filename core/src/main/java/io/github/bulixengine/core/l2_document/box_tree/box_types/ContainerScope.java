package io.github.bulixengine.core.l2_document.box_tree.box_types;

import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.element_state.ContainerBox;
import io.github.bulixengine.core.l2_document.css.element_state.ContainerType;
import io.github.bulixengine.core.l2_document.css.element_state.ElementState;
import io.github.bulixengine.core.l2_document.css.element_state.SiblingHasScan;
import io.github.bulixengine.core.l2_document.css.element_state.StateLookup;
import io.github.bulixengine.core.l2_document.dom.InteractionState;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * コンテナ問い合わせ（{@code @container}・{@code cqw} などの単位）に答える {@link StateLookup}（Engine v3 BX-179）。要素の状態
 * （{@code :hover} など）は元の問い合わせ先へ渡し、{@link #containerOf} はコンパイル中の祖先の列から答える。
 *
 * <p>{@code BoxTreeCompiler} は根から下へ辿るので、解いている節の祖先は必ずこの列に載っている（{@link #push} / {@link #pop}）。
 * 祖先の種類・名前・カスタムプロパティは列の算出スタイル、寸法は前のレイアウトで測った値（{@link InteractionState#setContainerSize}。
 * 1 ビューの状態で、旧経路と同じ置き場所）。測っていなければ NaN で、寸法の問い合わせは偽（旧経路の最初のパスと同じ）。
 * 節 → スタイルの表は作らない（列はコンパイルの間だけ）。</p>
 */
public final class ContainerScope implements StateLookup {
    private final StateLookup base;
    private final List<HtmlNode> nodes = new ArrayList<>();
    private final List<Style> styles = new ArrayList<>();
    /** 兄弟を対象にする {@code :has()} の作業域（{@link #beginPass} から {@link #endPass} まで。BX-334）。 */
    private SiblingHasScan siblingHas;

    public ContainerScope(StateLookup base) {
        this.base = base;
    }

    /** 箱の木の組み立てを始める: 兄弟を対象にする {@code :has()} の作業域を新しく作る。 */
    public void beginPass() {
        siblingHas = new SiblingHasScan();
    }

    /** 組み立てを終える: 作業域を捨てる（DOM と対話状態は次の組み立てまでに変わり得る）。 */
    public void endPass() {
        siblingHas = null;
    }

    @Override
    public SiblingHasScan siblingHasScan() {
        return siblingHas;
    }

    public void push(HtmlNode n, Style computed) {
        nodes.add(n);
        styles.add(computed);
    }

    public void pop() {
        nodes.removeLast();
        styles.removeLast();
    }

    /** 今の節（列の末尾）を囲む {@code <q>} の数（{@code Quotes}）。 */
    public int quotes() {
        int n = 0;
        for (int i = nodes.size() - 2; i >= 0; i--) if (nodes.get(i).is(ElementRole.QUOTE)) n++;
        return n;
    }

    /** 今の節（列の末尾）の親の言語（無ければ null）。 */
    public String parentLanguage() {
        return styles.size() < 2 ? null : styles.get(styles.size() - 2).inherited.language;
    }

    @Override
    public ElementState stateOf(HtmlNode node) {
        return base.stateOf(node);
    }

    @Override
    public ContainerBox containerOf(HtmlNode node) {
        Style st = styleOf(node);
        return st != null ? box(node, st) : null;
    }

    /** {@inheritDoc} 要素ごとに 1 度たどり、祖先のほとんどはコンテナでないので、寸法の問い合わせに答えられるものだけを組む。 */
    @Override
    public ContainerBox nearestSizeContainer(HtmlNode from) {
        for (HtmlNode cur = from; cur != null; cur = cur.parent()) {
            Style st = styleOf(cur);
            if (st != null && st.containerType() != ContainerType.NORMAL) return box(cur, st);
        }
        return ContainerBox.NONE_SIZE;
    }

    /** 今たどっている列にある {@code node} の算出スタイル（無ければ null）。 */
    private Style styleOf(HtmlNode node) {
        for (int i = nodes.size() - 1; i >= 0; i--) {
            if (nodes.get(i) == node) return styles.get(i);
        }
        return null;
    }

    private ContainerBox box(HtmlNode node, Style st) {
        ContainerType type = st.containerType();
        float w = Float.NaN, h = Float.NaN;
        if (type != ContainerType.NORMAL && base instanceof InteractionState is) {
            w = is.containerSize(node, false);
            h = is.containerSize(node, true);
        }
        return new ContainerBox(w, h, type, names(st.rare.containerName), st.custom != null ? st.custom.asMap() : Map.of(),
                io.github.bulixengine.core.l2_document.css.computed_style.WritingModes.isVertical(
                        io.github.bulixengine.core.l2_document.css.computed_style.WritingModes.flowOf(st.inherited.writingMode)));
    }

    private static List<String> names(String list) {
        if (list == null || list.isBlank() || "none".equalsIgnoreCase(list.trim())) return List.of();
        List<String> out = new ArrayList<>();
        for (String name : list.trim().toLowerCase(java.util.Locale.ROOT).split("\\s+")) {
            if (!name.isEmpty() && !name.equals("none")) out.add(name);
        }
        return out;
    }
}
