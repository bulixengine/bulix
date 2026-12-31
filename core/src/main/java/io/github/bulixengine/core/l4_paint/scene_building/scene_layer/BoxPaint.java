package io.github.bulixengine.core.l4_paint.scene_building.scene_layer;

import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.box_tree.box_types.Display;
import io.github.bulixengine.core.l2_document.box_tree.box_node.DomValues;
import io.github.bulixengine.core.l2_document.box_tree.box_node.ReplacedInput;
import io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementDefinition;
import io.github.bulixengine.core.l3_layout.constraint_space.UsedEdges;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.ClipShape;
import io.github.bulixengine.core.l4_paint.scene_building.draw_ops.DrawOps;

/**
 * 箱 1 つの描画命令を作る入力（BX-399C）: 箱の値・算出スタイル・使った大きさと縁・解いた変形と角丸・組み終えた子の並び。
 * {@code SceneEmitter.OpsSource} が受け取り、命令ができたら捨てる（層は命令だけを持つ）。{@link #style} が覚える解き直しの控え
 * （角丸・書体の指定）も、命令を作る間だけ生きる。
 *
 * <p>以前は命令の作り手が、作りかけの層 {@link SceneLayer} そのものを入力に受けた。層が命令を作るためだけの値を持ち続け、毎フレームの走査からも
 * スタイルを読み返せた。</p>
 */
public final class BoxPaint {
    public final BoxNode box;
    public final ElementDefinition def;
    public final ComputedStyle style;
    public final Display display;
    /** 枠の箱の大きさ。 */
    public final float w, h;
    /** 枠の箱の角丸（{@link SceneLayer#corners}）。 */
    public final ClipShape corners;
    public final Transform2D transform;
    public final SceneChildren children;
    /** 箱の行に置かれた断片（文字とインラインの箱。命令の列がそのまま引き継ぐ）。 */
    public final DrawOps runs;
    private final LayerSource source;
    private final int flags;

    public BoxPaint(LayerSource source, ComputedStyle style, Display display, float w, float h, ClipShape corners, Transform2D transform, int flags,
             SceneChildren children, DrawOps runs) {
        this.source = source;
        this.box = source.box;
        this.def = source.def();
        this.style = style;
        this.display = display;
        this.w = w;
        this.h = h;
        this.corners = corners;
        this.transform = transform;
        this.flags = flags;
        this.children = children;
        this.runs = runs;
    }

    /**
     * 組んだ層 {@code l} の入力を作り直す。層の外で決まる値（キャンバスの大きさ・背景を譲る先・文字で切る背景の子孫の文字）に依って、層を組むときには
     * 命令を作れない 2 つの絵だけが使う（{@code CanvasBackground}・{@code background-clip: text} のマスク）。
     */
    public static BoxPaint of(SceneLayer l) {
        LayerSource s = l.source();
        return new BoxPaint(s, new ComputedStyle(s.box.style), s.display(), l.w, l.h, l.corners(), l.transform(), l.flags, l.children, l.ops());
    }

    public String key() { return source.key(); }
    public int paintHandle() { return source.paintHandle(); }
    /** 層の DOM の節（{@link LayerSource#node}）。 */
    public HtmlNode node() { return source.node(); }
    public int nodeId() { return source.nodeId(); }
    public String authorId() { return source.authorId(); }
    public DomValues values() { return source.values(); }
    /** 置換要素の入力の写し（固有の大きさ・画像の候補。置換要素でなければ null。BX-323B ②）。 */
    public ReplacedInput replaced() { return box.replaced(); }
    public UsedEdges edges() { return source.edges; }
    public float bT() { return source.edges.bT(); }
    public float bR() { return source.edges.bR(); }
    public float bB() { return source.edges.bB(); }
    public float bL() { return source.edges.bL(); }
    public float pT() { return source.edges.pT(); }
    public float pR() { return source.edges.pR(); }
    public float pB() { return source.edges.pB(); }
    public float pL() { return source.edges.pL(); }
    /** 段組の列の間の線（{@link LayerSource#columnRules}）。 */
    public float[] columnRules() { return source.columnRules(); }
    /** 段組の列で切り出した断片の、辺ごとの「残す」印（{@link LayerSource#sliceKeep}）。 */
    public float[] sliceKeep() { return source.sliceKeep(); }
    /** 部品の文字のベースライン（{@link LayerSource#textBaseline}）。 */
    public float textBaseline() { return source.textBaseline(); }
    public boolean collapsesBorders() { return source.collapsesBorders(); }
    public boolean isEmptyCellHidden() { return source.isEmptyCellHidden(); }
    /** 自分の節（錨）を出す（{@link SceneLayer#FLAG_HAS_NODE}）。 */
    public boolean hasNode() { return (flags & SceneLayer.FLAG_HAS_NODE) != 0; }
    /** 断片の座標がこの箱自身からか（{@link SceneLayer#runsFromSelf}）。 */
    public boolean runsFromSelf() { return (flags & SceneLayer.FLAG_TEXT) != 0 && source.frag != null; }
}
