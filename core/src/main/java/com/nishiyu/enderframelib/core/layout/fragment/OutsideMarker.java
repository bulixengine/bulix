package com.nishiyu.enderframelib.core.layout.fragment;

import com.nishiyu.enderframelib.core.box.BoxKind;
import com.nishiyu.enderframelib.core.box.BoxNode;
import com.nishiyu.enderframelib.core.kernel.LayoutUnit;

/**
 * 流れの外の {@code ::marker}（{@code list-style-position: outside}。Engine v3 M2b-1。旧 {@code BlockLayoutEngine.placeOutsideMarkers}
 * の移植）。マーカーは縮小して合わせた幅（折り返さない {@code white-space: pre}）で独立に整形し、リスト項目の border-box の行の始めの側の外に
 * 置く（CSS Lists 3 §3.2・CSS 2.2 §12.5.1）: 項目が ltr なら左外に右の余白の端が項目の左端に接するように、rtl なら右外に左の余白の端が項目の右端に
 * 接するように。向きは項目の {@code direction} で決め、マーカー自身の {@code direction} では動かさない（M8-16 ⑩。以前は rtl の項目でも左外に置いた）。
 * 縦は項目の最初の行のベースラインへマーカーのベースラインを揃え、行が無ければ内容の上端。
 * 項目の内在サイズには寄与しない。高さ・ベースラインには、項目に行が無いときだけ寄与する（{@link #linelessBaseline}）。置いた断片は項目の
 * {@link LayoutFragment#oof} に持つ（border-box 基準）。
 */
final class OutsideMarker {
    private OutsideMarker() { }

    /** {@code item}（整形済みの {@code laidOut}）の外側のマーカーを置く（無ければ null）。{@code cw} は項目の内容の幅。 */
    static PlacedFragment place(BoxNode item, LayoutFragment laidOut, float cw, LayoutFragment prior, LayoutSession s) {
        BoxNode m = item.outsideMarker();
        if (m == null || m.kind == BoxKind.NONE) return null;
        BoxGeometry mg = new BoxGeometry(m.style, cw, s);
        // 幅は項目の内容の幅で縮めて合わせる（shrink-to-fit。UA の white-space: pre では max-content のまま。作者が white-space を
        // 折り返す値にすると項目の幅で折り返す。M8-16 ⑯。WPT css-pseudo の marker-hyphens）
        var mm = s.cache().minMax(m, MinMaxContext.NONE, s);
        float w = LayoutUnit.snap(mg.clampWidth(m.style, Math.min(Math.max(mm.min, cw), mm.max), cw, s));
        LayoutFragment f = s.cache().layout(m, s.space(cw, w, Float.NaN, Float.NaN, ConstraintSpace.FORMATTING_ROOT), PriorChildren.oofOnce(prior, m), s);
        float base = laidOut.firstBaseline, own = f.firstBaseline;
        float y = !Float.isNaN(base) && !Float.isNaN(own) ? base - own : laidOut.insetTop;
        float x = LineAlign.rtl(item.style) ? laidOut.width + mg.mL : -(f.width + mg.mR);
        return new PlacedFragment(f, LayoutUnit.snap(x), LayoutUnit.snap(y));
    }

    /**
     * 行の無い項目（中身が空・ブロックの子にも行が無い。最初のベースラインが無い）で、外側のマーカー {@code marker} が作る行のベースライン
     * （項目の border-box の上端から）。マーカーはその行として項目の内容の高さを少なくとも自分の高さにし、項目のベースラインになる（Blink・
     * Gecko と同じ。M8-16 ⑭。以前は高さ 0 の項目のままで、空の項目を持つ inline-block が行のベースラインに下の端で座り、マーカーが 1 行
     * ぶん下に出た。WPT CSS2/lists の {@code *-applies-to-012}・{@code -014}）。行があれば NaN（従来どおり寄与しない）。
     */
    static float linelessBaseline(LayoutFragment laidOut, PlacedFragment marker) {
        if (!Float.isNaN(laidOut.firstBaseline)) return Float.NaN;
        float own = marker.frag().firstBaseline;
        return Float.isNaN(own) ? Float.NaN : marker.y() + own;
    }

    /**
     * 行の無い項目でマーカーが作る行も、行と同じく同じ整形の文脈の float を避ける（{@code floats} は項目の内容ボックス基準）: float が内容
     * ボックスに入り込むなら、マーカーを float を避けた行の始めの外へ動かす（Blink と同じ。M8-16 ⑭。以前は float の下〈画面の外〉に置いた。
     * WPT CSS2/lists の {@code *-applies-to-017}）。入り込まなければ {@code marker} のまま。
     */
    static PlacedFragment avoidFloats(PlacedFragment marker, BoxNode item, Floats.Space floats, float insetL, float cw, LayoutSession s) {
        if (floats.isEmpty()) return marker;
        float[] lr = floats.available(0, marker.frag().height, cw);
        boolean rtl = LineAlign.rtl(item.style);
        if (rtl ? lr[1] >= cw : lr[0] <= 0) return marker;
        BoxGeometry mg = new BoxGeometry(item.outsideMarker().style, cw, s);
        float x = rtl ? insetL + lr[1] + mg.mL : insetL + lr[0] - (marker.frag().width + mg.mR);
        return new PlacedFragment(marker.frag(), LayoutUnit.snap(x), marker.y());
    }

    /** {@code extra}（外側のマーカー・fieldset の legend）を先頭に足した流れの外の断片の並び（ブロック・flex・grid が共有する。M6a-7 C4）。 */
    static PlacedFragment[] prepend(PlacedFragment extra, PlacedFragment[] oof) {
        PlacedFragment[] all = new PlacedFragment[1 + (oof == null ? 0 : oof.length)];
        all[0] = extra;
        if (oof != null) System.arraycopy(oof, 0, all, 1, oof.length);
        return all;
    }
}
