package io.github.bulixengine.core.l3_layout.table_layout;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.keyword_types.Position;
import io.github.bulixengine.core.l1_base.primitives.LayoutUnit;

import io.github.bulixengine.core.l3_layout.layout_fragment.FlowChunk;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutSession;
import io.github.bulixengine.core.l3_layout.layout_fragment.LineFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts.LinePiece;
import io.github.bulixengine.core.l3_layout.layout_fragment.PlacedFragment;
import io.github.bulixengine.core.l3_layout.flow_placement.WritingModeConverter;
import io.github.bulixengine.core.l3_layout.constraint_space.BoxGeometry;
import io.github.bulixengine.core.l3_layout.constraint_space.BreakToken;
import io.github.bulixengine.core.l3_layout.constraint_space.LogicalBox;
import java.util.Map;

/**
 * 断片の到達範囲（Engine v3 BX-181。旧 {@code ScrollExtentCalc.updateScrollExtent} の移植）。断片木から求める純粋な関数で、結果は {@link Reach}。
 *
 * <ul>
 *   <li>中身の到達範囲: 流れの子と行の原子・インライン要素の箱の margin-box の右端と下端、文字片の右端と下端（ベースライン ＋ descent
 *       も含む）。最後の流れの子の下の余白は、余白が親を突き抜けるときは含めない。</li>
 *   <li>子孫のはみ出し: 子の border-box と、子が overflow を切らなければ子のはみ出し。自分を包含ブロックとする絶対配置の箱も含める（CSS Overflow 3
 *       §2.2。余白と自分の終わりの padding は足さない）。ビューポートに留まる {@code fixed} は含めない。</li>
 *   <li>{@code scroll = max(自分の大きさ, 中身の到達範囲 ＋ 終わりの padding と border, 子孫のはみ出し)}。</li>
 * </ul>
 *
 * <p>描画（BX-176）の入力になる値で、今は一時アダプタが旧描画の {@code scrollWidth} などへ写す。1 回の写しの間だけの表
 * {@code memo}（断片 → 結果）で子の結果を使い回す（断片は不変なので値は変わらない）。</p>
 */
public final class ScrollableOverflow {
    private ScrollableOverflow() { }

    /**
     * 断片の到達範囲（断片の軸。どれも自分の border-box の左上が基準）。前のフレームの値を持つ物（シーンの層の控え）は、写しを作らずに自分で答える
     * （BX-399C: 以前は 4 つの数の配列で、使い回した子のたびに作った）。
     */
    public interface Reach {
        /** スクロールできる幅と高さ。 */
        float scrollW();
        float scrollH();
        /** 子孫のはみ出しの右端と下端。 */
        float right();
        float bottom();
    }

    private record Extent(float scrollW, float scrollH, float right, float bottom) implements Reach { }

    /** {@code f} の到達範囲。 */
    public static Reach of(LayoutFragment f, Map<LayoutFragment, Reach> memo, LayoutSession s) {
        return of(f, memo, s, null);
    }

    /**
     * {@link #of(LayoutFragment, Map, LayoutSession)} と同じ値。{@code chunks} は流れのチャンク {@code k} の到達範囲（{@link #chunk}。
     * 呼び手が作ったか、使い回したチャンクが持っていた値。null の要素・配列はその場で求める）。8,000 子の流れでも、使い回したチャンクの
     * 中は下りない（BX-228）。
     */
    public static Reach of(LayoutFragment f, Map<LayoutFragment, Reach> memo, LayoutSession s, float[][] chunks) {
        Reach r = memo.get(f);
        if (r != null) return r;
        r = compute(f, memo, s, chunks);
        memo.put(f, r);
        return r;
    }

    /** {@link #chunk} の結果の添字。 */
    private static final int C_EXT_R = 0, C_EXT_B = 1, C_EXT_B_LAST = 2, C_DESC_R = 3, C_DESC_B = 4, C_FLAGS = 5;
    /** {@link #chunk} の印: 箱の子があった・流れのブロックの子があった。 */
    private static final int F_ANY = 1, F_BLOCK = 2;

    /**
     * 断片 {@code f} の一様なチャンク {@code k}（{@code ChunkedFlow#isKeyed}）の子の到達範囲。値はチャンクの原点（親の内容ボックスの
     * 左上から {@code chunkY[k]} 下）からで、チャンク（{@link FlowChunk} の {@code ==}）が同じなら同じ値になる（親の値を読まない）。
     * {@code {中身の右端, 下端, 最後の流れのブロックの子の下の余白を除いた下端, 子孫のはみ出しの右端, 下端, 印}}。
     */
    public static float[] chunk(LayoutFragment f, int k, Map<LayoutFragment, Reach> memo, LayoutSession s) {
        FlowChunk c = f.flow.chunks[k];
        Acc a = new Acc(Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY);
        float extBLast = Float.NEGATIVE_INFINITY;
        int flags = 0, lastI = -1;
        for (int i = c.frags.length - 1; i >= 0; i--) {
            LayoutFragment ch = c.frags[i];
            if (ch.box != null && ch.box.kind.blockLevel()) {
                lastI = i;
                break;
            }
        }
        for (int i = 0; i < c.frags.length; i++) {
            LayoutFragment ch = c.frags[i];
            float x = c.x[i], y = c.y[i];
            if (ch.box == null) {
                if (ch.lines == null) continue;
                lines(ch.lines, x, y, a, memo, s);
                if (lastI >= 0 && i > lastI) {
                    Acc tail = new Acc(Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY);
                    lines(ch.lines, x, y, tail, memo, s);
                    extBLast = Math.max(extBLast, tail.extB);
                }
                continue;
            }
            float beforeB = a.extB;
            child(ch, x, y, false, a, memo, s);
            if (i == lastI) {
                // 最後の流れのブロックの子だけ下の余白を含めない値も持つ（余白が親を突き抜けるときに親が使う）
                extBLast = Math.max(beforeB, y + ch.height);
                flags |= F_BLOCK;
            } else if (lastI >= 0 && i > lastI) {
                // 最後の流れのブロックの子より後ろの子（float などの箱）は、その子の分だけを足す
                Acc tail = new Acc(Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY);
                child(ch, x, y, false, tail, memo, s);
                extBLast = Math.max(extBLast, tail.extB);
            }
            flags |= F_ANY;
        }
        if (lastI < 0) extBLast = a.extB;
        return new float[]{a.extR, a.extB, extBLast, a.descR, a.descB, flags};
    }

    /** {@link #chunk} の結果を、同じチャンクを使い回す層が持ち続けてよいか（値は親の箱を読まないので、計算した結果なら持ち続けてよい）。 */
    public static boolean reusable(float[] chunk) {
        return chunk != null;
    }

    private static Reach compute(LayoutFragment f, Map<LayoutFragment, Reach> memo, LayoutSession s, float[][] given) {
        float w = f.width, h = f.height;
        if (f.box == null) return new Extent(w, h, w, h);
        if (f.isOuter()) return outer(f, memo, s);
        Style st = f.box.style;
        // 縁は要る辺だけを読む（BoxGeometry を作らない。BX-292: 作ると C2 がインライン化して脱出解析で消すかどうかが実行ごとに揺れ、
        // 1 フレームの確保が 2 つの値を取った）。断片の書字方向の論理の辺（BX-307）
        float cbw = f.space.edgeBase();
        int wm = f.space.writingMode;
        float endR = edge(st, LogicalBox.padding(st, LogicalBox.RIGHT, wm), cbw, s) + edge(st, LogicalBox.borderWidth(st, LogicalBox.RIGHT, wm), cbw, s);
        BreakToken cut = f.space.breakToken();
        // 次の断片へ続く断片は下の枠線・パディングを持たない（切り口。BX-309）
        float endB = cut != null && cut.continues() ? 0
                : edge(st, LogicalBox.padding(st, LogicalBox.BOTTOM, wm), cbw, s) + edge(st, LogicalBox.borderWidth(st, LogicalBox.BOTTOM, wm), cbw, s);
        Acc a = new Acc(f.insetLeft, f.insetTop, w, h);
        boolean any = false;
        if (f.lines != null) {
            lines(f.lines, f.insetLeft, f.insetTop, a, memo, s);
            any = true;
        }
        if (f.flow != null) {
            boolean escapes = !BoxGeometry.establishesBfc(st) && endB == 0 && !BoxGeometry.definite(st, LogicalBox.height(st, wm), Float.NaN);
            FlowChunk[] cs = f.flow.chunks;
            int lastK = -1, lastI = -1;
            if (escapes) {
                for (int k = cs.length - 1; k >= 0 && lastK < 0; k--) {
                    for (int i = cs[k].frags.length - 1; i >= 0; i--) {
                        LayoutFragment c = cs[k].frags[i];
                        if (c.box != null && c.box.kind.blockLevel()) {
                            lastK = k;
                            lastI = i;
                            break;
                        }
                    }
                }
            }
            for (int k = 0; k < cs.length; k++) {
                FlowChunk c = cs[k];
                if (f.flow.isKeyed(k) && (cs.length > 1 || given != null && given.length > k && given[k] != null)) {
                    // 一様なチャンクはチャンクの原点からの値を足す（使い回したチャンクは呼び手が持っていた値。中を下りない）。1 つだけのチャンクは
                    // 使い回す先が無いので、チャンクの値を作らずに子をたどる（BX-354）
                    float[] e = given != null && k < given.length && given[k] != null ? given[k] : chunk(f, k, memo, s);
                    int fl = (int) e[C_FLAGS];
                    float ox = f.insetLeft, oy = f.insetTop + f.flow.chunkY[k];
                    if (e[C_EXT_R] != Float.NEGATIVE_INFINITY) {
                        a.ext(ox + e[C_EXT_R], oy + (k == lastK ? e[C_EXT_B_LAST] : e[C_EXT_B]));
                    }
                    if (e[C_DESC_R] != Float.NEGATIVE_INFINITY) a.desc(ox + e[C_DESC_R], oy + e[C_DESC_B]);
                    if ((fl & F_ANY) != 0) any = true;
                    continue;
                }
                // 塊の値を足すときと同じ順に足す（順番が違うと、文字の幅の端数で、塊の分かれ方によって値の末尾の桁が変わる。BX-369）
                float r0 = a.extR, b0 = a.extB, r1 = a.descR, b1 = a.descB;
                a.set(Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY);
                for (int i = 0; i < c.frags.length; i++) {
                    LayoutFragment ch = c.frags[i];
                    float x = c.x[i], y = c.y[i];
                    if (ch.box == null) { // 混在の流れの匿名の塊: 中の行
                        if (ch.lines != null) lines(ch.lines, x, y, a, memo, s);
                        continue;
                    }
                    child(ch, x, y, k == lastK && i == lastI, a, memo, s);
                    any = true;
                }
                float ox = f.insetLeft, oy = f.insetTop + f.flow.chunkY[k];
                a.set(Math.max(r0, ox + a.extR), Math.max(b0, oy + a.extB), Math.max(r1, ox + a.descR), Math.max(b1, oy + a.descB));
            }
        }
        if (f.oof != null) { // 流れの外の断片（絶対配置の箱は子孫のはみ出しだけ。fieldset の legend・外側のマーカーは中身）
            for (PlacedFragment p : f.oof) {
                BoxNode b = p.frag().box;
                Position pos = b == null ? null : b.style.box.position;
                if (pos == Position.FIXED) continue;
                if (pos == Position.ABSOLUTE) overflow(p.frag(), p.x(), p.y(), a, memo, s);
                else child(p.frag(), p.x(), p.y(), false, a, memo, s);
                any = true;
            }
        }
        boolean visible = st.facts.overflowVisible();
        // 枠線を重ねる表（クリップしない）: ブラウザはセルの端まで測る（外周の枠線の半分と padding を足さず、箱の大きさで下駄を履かせない。
        // 旧 ScrollExtentCalc の isCollapsedTable と同じ。G9）
        if (visible && TableBorders.collapses(f.box)) return new Extent(a.extR, a.extB, a.descR, a.descB);
        if (!any) {
            float startL = edge(st, LogicalBox.padding(st, LogicalBox.LEFT, wm), cbw, s) + edge(st, LogicalBox.borderWidth(st, LogicalBox.LEFT, wm), cbw, s);
            float startT = edge(st, LogicalBox.padding(st, LogicalBox.TOP, wm), cbw, s) + edge(st, LogicalBox.borderWidth(st, LogicalBox.TOP, wm), cbw, s);
            return new Extent(Math.max(w, startL + endR), Math.max(h, startT + endB), w, h);
        }
        // 箱と行の位置は LayoutUnit の格子に載るが、行の幅は載らない。終わりの側へ寄せた行（rtl・text-align: right）の端は箱より格子の半分まで
        // 外へ出るので、比べる前に同じ格子へ載せる（BX-399B。以前は、あふれていない rtl の箱がスクロールできると答えた）
        return new Extent(Math.max(w, LayoutUnit.snap(Math.max(a.extR + endR, a.descR))), Math.max(h, LayoutUnit.snap(Math.max(a.extB + endB, a.descB))),
                a.descR, a.descB);
    }

    /** padding・border の 1 辺の幅（{@link BoxGeometry} の構築と同じ式: 負は 0）。 */
    private static float edge(Style st, long v, float cbw, LayoutSession s) {
        return Math.max(0, BoxGeometry.len(st, v, cbw, s));
    }

    /** 中身の到達範囲（{@code ext*}）と子孫のはみ出し（{@code desc*}）の集計。 */
    private static final class Acc {
        float extR, extB, descR, descB;

        Acc(float insetL, float insetT, float w, float h) {
            set(insetL, insetT, w, h);
        }

        void set(float extR, float extB, float descR, float descB) {
            this.extR = extR;
            this.extB = extB;
            this.descR = descR;
            this.descB = descB;
        }

        void ext(float r, float b) {
            extR = Math.max(extR, r);
            extB = Math.max(extB, b);
        }

        void desc(float r, float b) {
            descR = Math.max(descR, r);
            descB = Math.max(descB, b);
        }
    }

    /** 箱の子 {@code c}（border-box の左上が {@code (x, y)}）。{@code last} は余白が突き抜ける最後の流れの子（下の余白を含めない）。 */
    private static void child(LayoutFragment c, float x, float y, boolean last, Acc a, Map<LayoutFragment, Reach> memo, LayoutSession s) {
        Style cs = c.box.style;
        float cbw = c.space.edgeBase();
        int wm = c.space.writingMode; // 子を置いた流れ（親）の書字方向
        a.ext(x + c.width + BoxGeometry.len(cs, LogicalBox.margin(cs, LogicalBox.RIGHT, wm), cbw, s),
                y + c.height + (last ? 0 : BoxGeometry.len(cs, LogicalBox.margin(cs, LogicalBox.BOTTOM, wm), cbw, s)));
        overflow(c, x, y, a, memo, s);
    }

    /** 箱 {@code c} の border-box と、切らなければ中のはみ出しを、子孫のはみ出しに足す。 */
    private static void overflow(LayoutFragment c, float x, float y, Acc a, Map<LayoutFragment, Reach> memo, LayoutSession s) {
        a.desc(x + c.width, y + c.height);
        if (c.box.style.facts.overflowVisible()) {
            Reach r = of(c, memo, s);
            a.desc(x + r.right(), y + r.bottom());
        }
    }

    /**
     * 書字方向の根の外の断片 {@code f}（BX-307。親の軸）: 中の断片の到達範囲（根の軸）を、同じ物理の矩形を親の軸で見た矩形へ写す。ブロックの
     * 向きが逆（{@code vertical-rl} の根の左へのはみ出しなど）で原点より前へ出る分は、スクロールで届かないので数えない。
     */
    private static Reach outer(LayoutFragment f, Map<LayoutFragment, Reach> memo, LayoutSession s) {
        LayoutFragment in = f.inner();
        Reach r = of(in, memo, s);
        int own = in.space.writingMode, out = f.space.writingMode;
        float[] scroll = WritingModeConverter.between(own, out, 0, 0, r.scrollW(), r.scrollH(), in.width, in.height);
        float[] desc = WritingModeConverter.between(own, out, 0, 0, r.right(), r.bottom(), in.width, in.height);
        return new Extent(Math.max(f.width, scroll[0] + scroll[2]), Math.max(f.height, scroll[1] + scroll[3]),
                Math.max(f.width, desc[0] + desc[2]), Math.max(f.height, desc[1] + desc[3]));
    }

    /**
     * 行の文字片・インライン要素の箱・原子（行の原点が {@code (ox, oy)}）。文字片の縦はレイアウトが記録した並びの位置を読む（BX-308 ④。
     * ベースラインの式を写さず、書体も引かない）。並びの下は行の高さか、字を描くベースラインに書体の descent を足した位置の下の方。
     */
    private static void lines(LineFragment[] lines, float ox, float oy, Acc a, Map<LayoutFragment, Reach> memo, LayoutSession s) {
        for (LineFragment l : lines) {
            float lx = ox + l.x(), ly = oy + l.y();
            // 行末にぶら下がる空白は溢れに数えない（CSS Text 3 §4.1.3。スクロールバーを作らない。BX-345 ⑬）: 行の幅はぶら下がる分を除いた
            // 中身の幅（入らない語の行はその語まで、両端揃えの行は行の幅）なので、片の右端をそこで止める
            float lineR = lx + l.width();
            a.ext(lineR, ly + l.height()); // 片を持たない行（改行だけ・ぶら下がらないタブ）も場所を取る（BX-345 ⑲）
            a.desc(lx, ly + l.height()); // 行の幅は原子の余白を含むので、子孫のはみ出しの右端は片と原子から決める
            for (LinePiece p : l.pieces()) {
                float top = ly + p.top();
                float r = Math.min(lx + p.x() + p.width(), lineR), b = top + Math.max(p.height(), p.base() + p.descent());
                a.ext(r, b);
                a.desc(r, b);
            }
            for (LineFragment.Span sp : l.spans()) {
                // ぶら下がる空白を載せた箱も行の幅まで（BX-345 ㉓）。負の余白で行の幅より右へ出た箱は数える
                float r = lx + sp.x() + sp.width(), b = ly + sp.y() + sp.height();
                if (l.hangs()) r = Math.min(r, lineR);
                a.ext(r, b);
                a.desc(r, b);
            }
            for (PlacedFragment at : l.atoms()) child(at.frag(), lx + at.x(), ly + at.y(), false, a, memo, s);
        }
    }
}
