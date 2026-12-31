package io.github.bulixengine.core.l3_layout.fragment;

import io.github.bulixengine.core.l2_document.box.BoxNode;
import io.github.bulixengine.core.l2_document.css.value.CssLength;
import io.github.bulixengine.core.l2_document.css.style.Style;
import io.github.bulixengine.core.l2_document.css.model.Position;
import io.github.bulixengine.core.l1_base.kernel.LayoutUnit;

import java.util.List;

/**
 * 位置指定（Engine v3 BX-181）。
 *
 * <ul>
 *   <li><b>relative</b>: 流れは変えず、親が子を置く位置にずれ（{@code left/right/top/bottom}）を足す（{@link #relativeOffset}）。</li>
 *   <li><b>absolute / fixed</b>: 流れから外し、静的位置（あるはずだった余白の箱の左上）を {@link Pending} として断片に載せて上へ渡す。
 *       包含ブロック（{@code position} が static でない最も近い祖先、無ければ文書の根）が自分の大きさを決めた後で
 *       {@link #layout} で整形し、{@link PlacedFragment} として自分の断片に持つ（LayoutNG と同じ形。断片は純粋な出力のまま）。</li>
 * </ul>
 *
 * <p>BX-181 の範囲外: {@code fixed} の包含ブロックはビューポートでなく文書の根（スクロール 0 のときに一致）・{@code sticky}。
 * {@code anchor()} などのアンカー位置指定は {@link AnchorPlacement}（BX-179）。</p>
 */
final class OutOfFlow {
    private OutOfFlow() { }

    /**
     * 流れの外の箱の静的位置（余白の箱の左上。座標系は持ち主が決める）。flex・grid の容器の子では静的位置が点でなく領域
     * （{@code areaW} × {@code areaH}。NaN なら点）で、箱の大きさが決まった後でその中を {@code alignX} / {@code alignY}
     * （0 = 始点・0.5 = 中央・1 = 終点）で揃える（CSS Flexbox §4.1・CSS Grid §9.4）。{@code next} はブロックの流れの子の間に置いた箱の、
     * 次の流れの中の子の番号（持ち主の子の流れの通し番号。子孫から渡った静的位置・行の中の静的位置は -1）: 段組の列の区切りがちょうどこの位置で
     * 次の子の前にあれば、箱は区切りの前の列に入る（BX-309 ⑨。{@link ColumnMarks#map}）。{@code path} は今の持ち主の流れの子から箱までの道
     * （{@link OofPath}。先頭は持ち主の流れの子のうち箱を含むもの: 直下の子なら箱そのもの、行の中なら行の外側で開いているインラインの箱。子から
     * 持ち上げるたびに {@link #lift} がその子を外側へ足す）。描画が流れの外の層を文書の順に差し込み、道の上の重ねの文脈の層の子に置く
     * （{@link PlacedFragment#path}。BX-330 ②・BX-313 ①）。
     */
    record Pending(BoxNode box, float x, float y, float areaW, float areaH, float alignX, float alignY, int next, OofPath path) {
        Pending(BoxNode box, float x, float y) {
            this(box, x, y, Float.NaN, Float.NaN, 0, 0, -1, OofPath.of(box));
        }

        Pending(BoxNode box, float x, float y, float areaW, float areaH, float alignX, float alignY) {
            this(box, x, y, areaW, areaH, alignX, alignY, -1, OofPath.of(box));
        }

        /** 持ち主の流れの子のうち箱を含むもの（道の先頭）。 */
        BoxNode via() {
            return path.box;
        }

        /** 同じ持ち主の中で静的位置をずらす（持ち主の子の間の位置ではなくなる）。 */
        Pending shift(float dx, float dy) {
            return dx == 0 && dy == 0 && next < 0 ? this : new Pending(box, x + dx, y + dy, areaW, areaH, alignX, alignY, -1, path);
        }

        /**
         * 同じ持ち主の中で静的位置を {@code (x, y)} に置き直す（行を閉じて行の位置が決まった箱・ブロックの流れの子。BX-344）。{@code end} なら
         * 点は箱の右の辺（静的位置の包含ブロックの {@code direction} が rtl: {@code right} を静的位置にする。CSS 2.2 §10.3.7）で、
         * 幅 0 の領域の終わりに揃える（{@link OrthogonalFlow} が軸の逆になった点を写すのと同じ形）。
         */
        Pending at(float x, float y, boolean end) {
            return end ? new Pending(box, x, y, 0, areaH, 1, alignY, next, path) : new Pending(box, x, y, areaW, areaH, alignX, alignY, next, path);
        }

        /**
         * 流れの子 {@code child} の断片の静的位置を持ち主の座標へ持ち上げる（道の外側に {@code child} を足す。子が箱を持たない匿名の行の塊なら
         * 行が決めたまま）。
         */
        Pending lift(float dx, float dy, BoxNode child) {
            return new Pending(box, x + dx, y + dy, areaW, areaH, alignX, alignY, -1, path.lift(child));
        }

        /** 静的位置を {@code (dx, dy)} ずらし、持ち主の流れの子の {@code next} 番目の前に置いた箱として。 */
        Pending before(float dx, float dy, int next) {
            return new Pending(box, x + dx, y + dy, areaW, areaH, alignX, alignY, next, path);
        }

        /** 道の外側に、断片を持ち上げずに通る箱 {@code outer} を足す（表のセルの上の行・行グループ）。 */
        Pending through(BoxNode outer) {
            return new Pending(box, x, y, areaW, areaH, alignX, alignY, next, path.lift(outer));
        }

        /** 持ち主の塊の静的位置を持ち主の座標へ移し、次の子の番号に塊の最初の子の通し番号 {@code base} を足す。 */
        Pending inFlow(float dx, float dy, int base) {
            return dx == 0 && dy == 0 && (next < 0 || base == 0) ? this
                    : new Pending(box, x + dx, y + dy, areaW, areaH, alignX, alignY, next < 0 ? -1 : next + base, path);
        }

        /** 領域の中で、余白の箱の幅 {@code outerW}・高さ {@code outerH} の箱を揃えるずれ {dx, dy}。 */
        float dx(float outerW) {
            return Float.isNaN(areaW) ? 0 : aligned(alignX, areaW - outerW);
        }

        float dy(float outerH) {
            return Float.isNaN(areaH) ? 0 : aligned(alignY, areaH - outerH);
        }

        /** 余り {@code free} のうち始まりの側に入る分（{@code factor} は始まり 0・中央 0.5・終わり 1）。中央は流れの中の揃えと同じ丸め。 */
        private static float aligned(float factor, float free) {
            return factor == 0.5f ? LayoutUnit.share(free, 2) : factor * free;
        }
    }

    static final Pending[] NONE = new Pending[0];

    /**
     * 流れの外の子孫の包含ブロックになるか（{@code position} が static でない、または {@code transform}・{@code filter}・layout / paint
     * containment・それらか {@code position} を挙げた {@code will-change}。文書の根は呼び出し側が足す）。
     */
    static boolean containsOutOfFlow(Style st) {
        Position p = st.box.position;
        return p != null && p != Position.STATIC || st.facts.containsFixed || st.facts.containsAbsolute;
    }

    /** 流れの外の子孫の振り分け: この箱が置く分（{@code here}）と、上へ渡す分（{@code up}。無ければ null）。 */
    record Split(List<Pending> here, Pending[] up) { }

    /**
     * 流れの外の子孫 {@code pend} を、箱（スタイル {@code st}）が包含ブロックとして置く分と上へ渡す分に分ける。位置指定の箱は
     * {@code absolute} だけを置き、{@code fixed}（包含ブロックはビューポート。新経路では文書の根）は上へ渡す（CSS 2.2 §10.1）。
     * 位置指定でない箱は全てを上へ渡す。{@code transform} などで {@code fixed} の包含ブロックにもなる箱は全てを置く（CSS Transforms 1 §2）。
     */
    static Split route(List<Pending> pend, Style st) {
        if (!containsOutOfFlow(st)) return new Split(List.of(), pend.toArray(NONE));
        if (st.facts.containsFixed) return new Split(pend, null);
        List<Pending> here = null, up = null;
        for (Pending p : pend) {
            if (p.box().style.box.position == Position.FIXED) {
                if (up == null) up = new java.util.ArrayList<>();
                up.add(p);
            } else {
                if (here == null) here = new java.util.ArrayList<>(pend.size());
                here.add(p);
            }
        }
        return new Split(here == null ? List.of() : here, up == null ? null : up.toArray(NONE));
    }

    /**
     * 置いた流れの外の断片 {@code placed} が上へ渡した {@code fixed}（置いた位置の分ずらして包含ブロックの border-box 基準にする）を
     * {@code up} に足した列。無ければ {@code up} のまま（null もあり得る）。
     */
    static Pending[] withEscaped(Pending[] up, PlacedFragment[] placed) {
        if (placed == null) return up;
        List<Pending> out = null;
        for (PlacedFragment p : placed) {
            Pending[] pend = p.frag().pending;
            if (pend == null) continue;
            if (out == null) {
                out = new java.util.ArrayList<>();
                if (up != null) out.addAll(List.of(up));
            }
            for (Pending q : pend) { // 道は置いた箱までの道に、箱の中の道を続ける
                out.add(new Pending(q.box(), q.x() + p.x(), q.y() + p.y(), q.areaW(), q.areaH(), q.alignX(), q.alignY(), -1, (p.path() != null ? p.path().then(q.path()) : q.path())));
            }
        }
        return out == null ? up : out.toArray(NONE);
    }

    /**
     * 置いた子の断片 {@code f} の {@code position: relative} のずれ {dx, dy}（ずれなしなら null。BX-326 ④）。% の基準は子が受け取った制約の
     * 包含ブロック（幅は {@link ConstraintSpace#availableWidth}、高さは {@link ConstraintSpace#percentHeightBase}。相対位置の % を持つ子には
     * 親が載せる {@link LayoutSession#childSpace}）。ブロック・flex・グリッド・表の全ての親がこの口を通るので、グリッドの項目は領域、
     * 表のセルは表が渡した基準で解ける（以前は親ごとに容器の内容の高さ・NaN などを別々に渡していた）。
     */
    static float[] relativeOffset(LayoutFragment f, LayoutSession s) {
        return f.box == null ? null : relativeOffset(f.box.style, f.space.availableWidth, f.space.percentHeightBase, s);
    }

    /**
     * {@code position: relative} のずれ {dx, dy}（ずれなしなら null）。{@code cbw}, {@code cbh} は % の基準。行の中のインライン要素の箱は
     * 断片を持たないので、行を組む側が包含ブロック（行の持ち主の内容ボックス）の基準で直接引く（{@link InlineLineBuilder}。BX-322 ⓪）。
     */
    static float[] relativeOffset(Style st, float cbw, float cbh, LayoutSession s) {
        if (st.box.position != Position.RELATIVE) return null;
        int wm = s.writingMode();
        float l = inset(st, LogicalBox.inset(st, LogicalBox.LEFT, wm), cbw, s), r = inset(st, LogicalBox.inset(st, LogicalBox.RIGHT, wm), cbw, s);
        float t = inset(st, LogicalBox.inset(st, LogicalBox.TOP, wm), cbh, s), b = inset(st, LogicalBox.inset(st, LogicalBox.BOTTOM, wm), cbh, s);
        float dx = !Float.isNaN(l) ? l : !Float.isNaN(r) ? -r : 0;
        float dy = !Float.isNaN(t) ? t : !Float.isNaN(b) ? -b : 0;
        return dx == 0 && dy == 0 ? null : new float[]{dx, dy};
    }

    /** インセット（{@code left} など）を px へ（auto・宣言なし・基準の無い % は NaN）。 */
    private static float inset(Style st, long v, float base, LayoutSession s) {
        if (!CssLength.isDeclared(v) || CssLength.isAuto(v) || CssLength.isKeyword(v)) return Float.NaN;
        if (CssLength.hasPercent(v, st.box.exprs) && !Float.isFinite(base)) return Float.NaN;
        return LayoutUnit.snap(st.boxPx(v, Float.isFinite(base) ? base : 0));
    }

    /**
     * 包含ブロックのパディングの箱（border-box 基準の左上 {@code cbX, cbY}・大きさ {@code cbW, cbH}）で、流れの外の箱を整形して置く。
     * {@code priors} は包含ブロックの前回の置いた断片（{@link PriorChildren#oof}。1 回の包含ブロックの整形で共有し、箱ごとに先頭から探し直さない。BX-335）。{@code anchors} は包含ブロックの中のアンカー（BX-179。
     * {@code anchor()} などを使う箱は {@link AnchorPlacement} が置き、置いた断片は後ろの箱のアンカーになる）。
     */
    static PlacedFragment[] layout(List<Pending> list, float cbX, float cbY, float cbW, float cbH, PriorChildren priors, Anchors anchors,
                                   LayoutSession s) {
        PlacedFragment[] out = new PlacedFragment[list.size()];
        for (int i = 0; i < out.length; i++) {
            Pending p = list.get(i);
            BoxNode box = p.box();
            Style st = box.style;
            if (AnchorPlacement.applies(st)) {
                out[i] = AnchorPlacement.place(p, cbX, cbY, cbW, cbH, PriorChildren.take(priors, box), anchors, s);
                if (anchors != null) anchors.placed(out[i]);
                continue;
            }
            BoxGeometry g = new BoxGeometry(st, cbW, s);
            int wm = s.writingMode();
            float l = inset(st, LogicalBox.inset(st, LogicalBox.LEFT, wm), cbW, s), r = inset(st, LogicalBox.inset(st, LogicalBox.RIGHT, wm), cbW, s);
            float t = inset(st, LogicalBox.inset(st, LogicalBox.TOP, wm), cbH, s), b = inset(st, LogicalBox.inset(st, LogicalBox.BOTTOM, wm), cbH, s);
            // 大きさは共通のサイジング核の式（BoxSizing。アンカー配置と同じ）: 高さが auto なら上下のオフセットの間いっぱい
            float fixedH = BoxSizing.absoluteHeight(box, g, cbH, t, b, true, s);
            boolean heightFromInsets = Float.isNaN(g.specifiedHeight(st, cbH, s)) && BoxSizing.heightFromInsets(box, t, b, s);
            // 内在サイズの文脈: 包含ブロックの高さと、決まった高さ（縦書きの根はそれを行の長さにする。整形に渡す制約と同じ）
            MinMaxContext ctx = MinMaxContext.of(cbH, fixedH);
            boolean widthFromInsets = BoxSizing.widthFromInsets(box, g, cbW, l, r, ctx, s);
            float w = BoxSizing.absoluteWidth(box, g, cbW, l, r, true, ctx, s);
            ConstraintSpace space = s.childSpace(box, cbW, w, fixedH, cbH, ConstraintSpace.FORMATTING_ROOT);
            LayoutFragment f = s.cache().layout(box, space, PriorChildren.take(priors, box), s);
            float ml = g.mL, mt = g.mT;
            // 左右（上下）のオフセットと幅（高さ）が決まっていて余白が auto なら、余りを auto の余白へ配る（CSS 2.2 §10.3.7・§10.6.4）
            if (!Float.isNaN(l) && !Float.isNaN(r) && !widthFromInsets) {
                ml = BoxSizing.absoluteStartMargin(cbW - l - r - f.width, g.mL, g.mR, g.autoML, g.autoMR, true, st.facts.rtl);
            }
            if (!Float.isNaN(t) && !Float.isNaN(b) && !heightFromInsets) {
                mt = BoxSizing.absoluteStartMargin(cbH - t - b - f.height, g.mT, g.mB, g.autoMT, g.autoMB, false, false);
            }
            float x = !Float.isNaN(l) ? cbX + l + ml : !Float.isNaN(r) ? cbX + cbW - r - f.width - g.mR
                    : p.x() + g.mL + p.dx(f.width + g.mL + g.mR);
            float y = !Float.isNaN(t) ? cbY + t + mt : !Float.isNaN(b) ? cbY + cbH - b - f.height - g.mB
                    : p.y() + g.mT + p.dy(f.height + g.mT + g.mB);
            out[i] = new PlacedFragment(f, LayoutUnit.snap(x), LayoutUnit.snap(y), p.path());
            if (anchors != null) anchors.placed(out[i]);
        }
        return out;
    }

    /** 置いた断片の並び {@code a} の後ろに {@code b} を足す（どちらかが null ならもう一方）。 */
    static PlacedFragment[] concat(PlacedFragment[] a, PlacedFragment[] b) {
        if (a == null) return b;
        if (b == null) return a;
        PlacedFragment[] out = java.util.Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

}
