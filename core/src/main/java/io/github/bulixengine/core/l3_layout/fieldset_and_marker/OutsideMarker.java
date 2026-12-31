package io.github.bulixengine.core.l3_layout.fieldset_and_marker;

import io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l1_base.primitives.LayoutUnit;
import io.github.bulixengine.core.l3_layout.layout_fragment.Baselines;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutSession;
import io.github.bulixengine.core.l3_layout.layout_fragment.PlacedFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.PriorChildren;
import io.github.bulixengine.core.l3_layout.inline_layout.LineAlign;
import io.github.bulixengine.core.l3_layout.constraint_space.BoxGeometry;
import io.github.bulixengine.core.l3_layout.constraint_space.ConstraintSpace;
import io.github.bulixengine.core.l3_layout.constraint_space.FloatSpace;
import io.github.bulixengine.core.l3_layout.constraint_space.MinMaxContext;

/**
 * 流れの外の {@code ::marker}（{@code list-style-position: outside}。Engine v3 BX-181。旧 {@code BlockLayoutEngine.placeOutsideMarkers}
 * の移植）。マーカーは縮小して合わせた幅（折り返さない {@code white-space: pre}）で独立に整形し、リスト項目の border-box の行の始めの側の外に
 * 置く（CSS Lists 3 §3.2・CSS 2.2 §12.5.1）: 項目が ltr なら左外に右の余白の端が項目の左端に接するように、rtl なら右外に左の余白の端が項目の右端に
 * 接するように。向きは項目の {@code direction} で決め、マーカー自身の {@code direction} では動かさない（BX-345 ⑩。以前は rtl の項目でも左外に置いた）。
 * 縦は項目の最初の行のベースラインへマーカーのベースラインを揃え、行が無ければ内容の上端。
 * 項目の内在サイズには寄与しない。最初の行はマーカーの箱も収める高さになり（{@code LineExtent#first}。行が子のブロックの中なら中身を下げる。
 * {@link #push}）、行が無ければマーカーが 1 行を作る（{@link #linelessBaseline}）: 画像や大きな書体のマーカーが項目の上へはみ出さない（Blink と
 * 同じ。BX-345 ㉓。以前は行のある項目に寄与せず、同じ画像のマーカーが、中身のある項目と空の項目で違う高さに出た。WPT CSS2/lists の
 * list-style-image-applies-to-*）。置いた断片は項目の {@link LayoutFragment#oof} に持つ（border-box 基準）。
 */
public final class OutsideMarker {
    private OutsideMarker() { }

    /** {@code item} の外側のマーカーの断片（無ければ null）。{@code cw} は項目の内容の幅、{@code prior} は項目の前回の断片。 */
    public static LayoutFragment layout(BoxNode item, float cw, LayoutFragment prior, LayoutSession s) {
        BoxNode m = item.outsideMarker();
        if (m == null || m.kind == BoxKind.NONE) return null;
        BoxGeometry mg = new BoxGeometry(m.style, cw, s);
        // 幅は項目の内容の幅で縮めて合わせる（shrink-to-fit。UA の white-space: pre では max-content のまま。作者が white-space を
        // 折り返す値にすると項目の幅で折り返す。BX-345 ⑯。WPT css-pseudo の marker-hyphens）
        var mm = s.minMax(m, MinMaxContext.NONE);
        float w = LayoutUnit.snap(mg.clampWidth(m.style, Math.min(Math.max(mm.min, cw), mm.max), cw, s));
        return s.cache().layout(m, s.space(cw, w, Float.NaN, Float.NaN, ConstraintSpace.FORMATTING_ROOT), PriorChildren.oofOnce(prior, m), s);
    }

    /** 整形済みの項目 {@code laidOut} の外側に、マーカーの断片 {@code f}（{@link #layout}）を置く。 */
    public static PlacedFragment place(BoxNode item, LayoutFragment laidOut, LayoutFragment f, float cw, LayoutSession s) {
        BoxGeometry mg = new BoxGeometry(f.box.style, cw, s);
        float base = laidOut.firstBaseline, own = f.firstBaseline;
        float y = !Float.isNaN(base) && !Float.isNaN(own) ? base - own : laidOut.insetTop;
        float x = LineAlign.rtl(item.style) ? laidOut.width + mg.mL : -(f.width + mg.mR);
        return new PlacedFragment(f, LayoutUnit.snap(x), LayoutUnit.snap(y));
    }

    /**
     * 項目の最初の行が子のブロックの中にあるとき、マーカー（断片 {@code marker}）が項目の上へはみ出さないよう、行を持つ子 {@code f} から下を下げる量
     * （{@code f} が行を持たなければ NaN）: {@code f} の上端からそのベースラインまでに、マーカーのベースラインより上が収まらない分（Blink の UnpositionedListMarker::AddToBox と同じ）。
     */
    public static float push(LayoutFragment marker, LayoutFragment f, boolean central) {
        float b = Baselines.of(f, true, central);
        return Float.isNaN(b) ? Float.NaN : LayoutUnit.snap(Math.max(0, marker.firstBaseline - b));
    }

    /**
     * 行の無い項目（中身が空・ブロックの子にも行が無い。最初のベースラインが無い）で、外側のマーカー {@code marker} が作る行のベースライン
     * （項目の border-box の上端から）。マーカーはその行として項目の内容の高さを少なくとも自分の高さにし、項目のベースラインになる（Blink・
     * Gecko と同じ。BX-345 ⑭。以前は高さ 0 の項目のままで、空の項目を持つ inline-block が行のベースラインに下の端で座り、マーカーが 1 行
     * ぶん下に出た。WPT CSS2/lists の {@code *-applies-to-012}・{@code -014}）。行があれば NaN（従来どおり寄与しない）。
     */
    public static float linelessBaseline(LayoutFragment laidOut, PlacedFragment marker) {
        if (!Float.isNaN(laidOut.firstBaseline)) return Float.NaN;
        float own = marker.frag().firstBaseline;
        return Float.isNaN(own) ? Float.NaN : marker.y() + own;
    }

    /**
     * 行の無い項目でマーカーが作る行も、行と同じく同じ整形の文脈の float を避ける（{@code floats} は項目の内容ボックス基準）: float が内容
     * ボックスに入り込むなら、マーカーを float を避けた行の始めの外へ動かす（Blink と同じ。BX-345 ⑭。以前は float の下〈画面の外〉に置いた。
     * WPT CSS2/lists の {@code *-applies-to-017}）。入り込まなければ {@code marker} のまま。
     */
    public static PlacedFragment avoidFloats(PlacedFragment marker, BoxNode item, FloatSpace floats, float insetL, float cw, LayoutSession s) {
        if (floats.isEmpty()) return marker;
        float[] lr = floats.available(0, marker.frag().height, cw);
        boolean rtl = LineAlign.rtl(item.style);
        if (rtl ? lr[1] >= cw : lr[0] <= 0) return marker;
        BoxGeometry mg = new BoxGeometry(item.outsideMarker().style, cw, s);
        float x = rtl ? insetL + lr[1] + mg.mL : insetL + lr[0] - (marker.frag().width + mg.mR);
        return new PlacedFragment(marker.frag(), LayoutUnit.snap(x), marker.y());
    }
}
