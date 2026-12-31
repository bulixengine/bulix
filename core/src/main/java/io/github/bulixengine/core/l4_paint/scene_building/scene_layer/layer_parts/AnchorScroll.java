package io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts;

import io.github.bulixengine.core.l2_document.css.computed_style.WritingModes;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l3_layout.constraint_space.AnchorScrollInput;
import io.github.bulixengine.core.l3_layout.flow_placement.WritingModeConverter;


/**
 * スクロールへの追従の物理の値（シーンの層 {@code SceneLayer#follow} が持つ。CSS Anchor Positioning 1 §3.3・§6.5。計画書 §3.2 の G8）。
 * レイアウトの論理の出力 {@link AnchorScrollInput} を描画の出口（{@code SceneEmitter}）が物理の枠へ写したもの（BX-330 ⑤）。描画の側が今のスクロール量
 * からこの箱をずらし（default scroll shift）、はみ出したらビューが覚えたスクロール量を取り直す（アンカーの再計算点）。
 *
 * <ul>
 *   <li>{@code x} / {@code y}: その物理の軸でずらすか。</li>
 *   <li>{@code marginBox} / {@code cb}: 選んだ候補の余白の箱と包含ブロック {左, 上, 右, 下}（包含ブロックの border-box 基準の物理の枠）。ずらした
 *       余白の箱が包含ブロックからはみ出せば、候補を選び直す（{@code retries} のときだけ。候補の判定と同じ規則）。</li>
 *   <li>{@code base}: 包含ブロックとの間の重ねの文脈の層の子に置いた流れの外の箱の位置の基準（BX-313C。{@link OofBase}）。間の層がスクロール・
 *       sticky で動くときだけ持ち、層を置く式が置いた層の子の原点から位置を求める。アンカーの再計算点にはしない（{@link #anchored} が偽の値は
 *       アンカーの分を持たない）。</li>
 * </ul>
 * 同じレイアウトの出力から写した値どうしは等しい（{@link #equals}。保持した層の照合が写し直しで外れない）。
 */
public final class AnchorScroll {
    private static final float OVERFLOW_EPS = 0.05f;
    private static final HtmlNode[] NO_NODES = new HtmlNode[0];

    private final AnchorScrollInput source;
    private final boolean x, y;
    private final float[] marginBox, cb;
    private final OofBase base;

    private AnchorScroll(AnchorScrollInput source, boolean x, boolean y, float[] marginBox, float[] cb, OofBase base) {
        this.source = source;
        this.x = x;
        this.y = y;
        this.marginBox = marginBox;
        this.cb = cb;
        this.base = base;
    }

    /**
     * レイアウトの論理の出力 {@code f} を物理の枠へ写し、位置の基準 {@code base} を足す（どちらも無ければ null）。写しの枠の大きさは
     * 包含ブロックの論理の右下で、両方の矩形に共通。
     */
    public static AnchorScroll of(AnchorScrollInput f, OofBase base) {
        if (f == null) return base == null ? null : new AnchorScroll(null, false, false, null, null, base);
        int wm = f.writingMode();
        float[] m = f.marginBox(), c = f.cb();
        float frameIn = c[0] + c[2], frameBl = c[1] + c[3];
        float[] box = WritingModeConverter.rect(wm, m[0], m[1], m[2], m[3], frameIn, frameBl);
        float[] cbp = WritingModeConverter.rect(wm, c[0], c[1], c[2], c[3], frameIn, frameBl);
        boolean swap = WritingModes.isVertical(wm); // 縦書きの枠はインラインの軸が物理の縦
        return new AnchorScroll(f, swap ? f.block() : f.inline(), swap ? f.inline() : f.block(),
                new float[]{box[0], box[1], box[0] + box[2], box[1] + box[3]}, new float[]{cbp[0], cbp[1], cbp[0] + cbp[2], cbp[1] + cbp[3]},
                base);
    }

    /** アンカーに合わせて置いた箱の値か（偽なら位置の基準だけ）。 */
    public boolean anchored() { return source != null; }
    public HtmlNode[] scrollers() { return source != null ? source.scrollers() : NO_NODES; }
    public HtmlNode[] followed() { return source != null ? source.followed() : NO_NODES; }
    /** 位置の基準（無ければ null）。 */
    public OofBase base() { return base; }
    /** 位置の基準を置いた層の箱（{@link OofBase#placer}。無ければ null。走査が基準の層を探す鍵）。 */
    public io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode basePlacer() { return base != null ? base.placer() : null; }
    public boolean x() { return x; }
    public boolean y() { return y; }
    public float usedX() { return source != null ? source.usedX() : 0f; }
    public float usedY() { return source != null ? source.usedY() : 0f; }
    public float[] marginBox() { return marginBox; }
    public float[] cb() { return cb; }
    public boolean retries() { return source != null && source.retries(); }

    /** ずらす量が {@code (dx, dy)} のとき、余白の箱が包含ブロックからはみ出すか。 */
    public boolean overflowsAfter(float dx, float dy) {
        return marginBox[0] + dx < cb[0] - OVERFLOW_EPS || marginBox[1] + dy < cb[1] - OVERFLOW_EPS
                || marginBox[2] + dx > cb[2] + OVERFLOW_EPS || marginBox[3] + dy > cb[3] + OVERFLOW_EPS;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof AnchorScroll a && a.source == source && (a.base == null ? base == null : a.base.same(base));
    }

    @Override
    public int hashCode() {
        return 31 * System.identityHashCode(source) + (base != null ? System.identityHashCode(base.placer()) : 0);
    }
}
