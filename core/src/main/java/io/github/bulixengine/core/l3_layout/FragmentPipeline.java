package io.github.bulixengine.core.l3_layout;

import io.github.bulixengine.core.l1_base.stage_timing.PipelineStage;
import io.github.bulixengine.core.l1_base.stage_timing.StageProfiler;
import io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxRole;
import io.github.bulixengine.core.l2_document.box_tree.BoxTreeCompiler;
import io.github.bulixengine.core.l2_document.box_tree.box_inputs.StyleSource;
import io.github.bulixengine.core.l2_document.css.element_state.ContainerType;
import io.github.bulixengine.core.l2_document.dom.document_context.ChangeLedger;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;

import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutSession;
import io.github.bulixengine.core.l3_layout.layout_fragment.LineFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.PlacedFragment;
import java.util.ArrayList;
import java.util.List;

/**
 * 新経路の 1 フレーム（Engine v3 BX-179）: 箱の木を増分で作り（{@link BoxTreeCompiler}）、整形する（{@link FragmentLayout}）。
 *
 * <p>コンテナ問い合わせ（{@code @container}・{@code cqw} などの単位）は 2 段: 整形した後で問い合わせコンテナ（{@code container-type} が
 * normal でない要素）の内容ボックスの寸法を測り、前と違う容器があればその部分木だけを解き直して整形し直す（旧
 * {@code RenderPipeline} と同じく最大 {@link #MAX_CONTAINER_PASSES} 回。寸法は 1 ビューの状態として {@link StyleSource} が記録する）。
 * コンテナを使わない文書は測らない。</p>
 */
public final class FragmentPipeline {
    /** 容器の寸法の確定を繰り返す上限（旧 {@code RenderPipeline.MAX_CONTAINER_PASSES} と同じ）。 */
    static final int MAX_CONTAINER_PASSES = 4;

    private StyleSource styles;
    private final BoxTreeCompiler compiler;
    private final FragmentLayout layout;
    private BoxNode boxRoot;
    /** 段の時間の計測器（ビューの。BX-362C）。 */
    private StageProfiler profiler = StageProfiler.OFF;
    /** 診断: 解き直した節（要素と文字の節）と、整形し直した箱の数の累計（計測が 1 フレームの差を取る。BX-349）。 */
    private long restyledNodes, laidOutBoxes;

    /** 段の時間を {@code p} へ記録する（ビューの計測器）。 */
    public FragmentPipeline profiler(StageProfiler p) {
        this.profiler = java.util.Objects.requireNonNull(p);
        return this;
    }

    public FragmentPipeline(StyleSource styles, LayoutSession session) {
        this.styles = styles;
        this.compiler = new BoxTreeCompiler(styles);
        this.layout = new FragmentLayout(session);
    }

    /**
     * スタイルの解き方を差し替える（ビューポートの大きさの変化）。次のフレームは全ての要素を解き直すが、箱の木は前回と照合して値が同じ箱を
     * 前回の参照のまま使い（{@link BoxTreeCompiler#restyleWith}）、整形は前回の断片木をキャッシュにする（制約が同じ部分木は整形しない）。
     */
    /** 今のスタイルの出どころ。 */
    public StyleSource styles() {
        return styles;
    }

    public void restyleWith(StyleSource styles) {
        this.styles = styles;
        compiler.restyleWith(styles);
    }

    public BoxTreeCompiler compiler() { return compiler; }
    public FragmentLayout layout() { return layout; }
    /** 直前のフレームの箱の木。 */
    public BoxNode boxRoot() { return boxRoot; }

    /** 診断: この組み立て器が解き直した節（要素と文字の節。継承し直しただけの要素を含む）の累計。 */
    public long restyledNodes() { return restyledNodes; }

    /** 診断: この組み立て器が整形し直した箱（整形の記憶が外れて組んだ箱）の累計。 */
    public long laidOutBoxes() { return laidOutBoxes; }

    private BoxNode compiled(BoxNode b) {
        BoxTreeCompiler.Stats st = compiler.stats();
        restyledNodes += st.restyled() + st.reinherited();
        return b;
    }

    private LayoutFragment laidOut(LayoutFragment f) {
        laidOutBoxes += layout.session().cache().stats().layoutComputes();
        return f;
    }

    /**
     * 要素 {@code root} の部分木だけを、一から組む（HUD の追跡表示など文書の一部を別の面に描く用）。根の幅は根自身の指定に従う
     * （文書の根と違ってビューポートの幅に固定しない）。
     */
    public LayoutFragment frameSubtree(HtmlNode root, int viewportW, int viewportH) {
        boxRoot = compiled(compiler.compile(root, null));
        return laidOut(layout.layout(boxRoot, viewportW, viewportH, false));
    }

    /** 1 フレーム。{@code ledger} は凍結済みの台帳（null なら全体を作り直す）。 */
    public LayoutFragment frame(HtmlNode domRoot, ChangeLedger ledger, int viewportW, int viewportH) {
        long t0 = profiler.begin(PipelineStage.BOX_TREE);
        boxRoot = compiled(compiler.compile(domRoot, ledger));
        profiler.end(PipelineStage.BOX_TREE, t0);
        long t1 = profiler.begin(PipelineStage.LAYOUT);
        LayoutFragment f = laidOut(layout.layout(boxRoot, viewportW, viewportH));
        profiler.end(PipelineStage.LAYOUT, t1);
        if (!compiler.containers()) return f;
        for (int pass = 0; pass < MAX_CONTAINER_PASSES; pass++) {
            List<HtmlNode> changed = new ArrayList<>();
            measure(f, changed);
            if (changed.isEmpty()) break;
            boxRoot = compiled(compiler.restyleContainers(domRoot, changed));
            f = laidOut(layout.layout(boxRoot, viewportW, viewportH));
        }
        return f;
    }

    /** 問い合わせコンテナの内容ボックスの寸法を記録し、前と違った容器を {@code changed} に足す。 */
    private void measure(LayoutFragment f, List<HtmlNode> changed) {
        BoxNode b = f.box;
        // 要素の箱だけ。書字方向の根は中の断片（根の書字方向の論理の寸法: 問い合わせの inline-size は行の長さ）で測る
        if (b != null && b.pseudo == BoxNode.Pseudo.NONE && b.kind != BoxKind.TEXT && b.role != BoxRole.DOCUMENT && !f.isOuter()) {
            ContainerType t = b.style.containerType();
            if (t != ContainerType.NORMAL) {
                // 断片はコンテナ自身の書字方向の論理の寸法。記録は物理の幅・高さにする（ContainerBox が書字方向で行・ブロックへ写す。BX-325 ①。
                // 以前は論理の行の長さを幅として記録し、縦書きのコンテナの width・cqw が行の長さを読んだ）
                float inline = Math.max(0, f.width - f.edges.hdec());
                float block = t == ContainerType.INLINE_SIZE ? Float.NaN : Math.max(0, f.height - f.edges.vdec());
                boolean vertical = io.github.bulixengine.core.l2_document.css.computed_style.WritingModes.isVertical(
                        io.github.bulixengine.core.l2_document.css.computed_style.WritingModes.flowOf(b.style.inherited.writingMode));
                if (styles.setContainerSize(b.node, vertical ? block : inline, vertical ? inline : block)) changed.add(b.node);
            }
        }
        if (f.lines != null) {
            for (LineFragment l : f.lines) for (PlacedFragment a : l.atoms()) measure(a.frag(), changed);
        }
        if (f.flow != null) f.flow.forEach((c, x, y) -> measure(c, changed));
        if (f.oof != null) for (PlacedFragment p : f.oof) measure(p.frag(), changed);
    }
}
