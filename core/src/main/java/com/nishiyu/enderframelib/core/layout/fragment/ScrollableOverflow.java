package com.nishiyu.enderframelib.core.layout.fragment;

import com.nishiyu.enderframelib.core.box.BoxNode;
import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.css.model.Overflow;
import com.nishiyu.enderframelib.core.css.model.Position;
import com.nishiyu.enderframelib.core.text.model.FontFace;
import com.nishiyu.enderframelib.core.text.model.FontStyle;

import java.util.Map;

/**
 * 断片の到達範囲（Engine v3 M2b-1。旧 {@code ScrollExtentCalc.updateScrollExtent} の移植）。断片木から求める純粋な関数で、結果は
 * {@code {scrollWidth, scrollHeight, 子孫のはみ出しの右端, 下端}}（どれも自分の border-box の左上が基準）。
 *
 * <ul>
 *   <li>中身の到達範囲: 流れの子と行の原子・インライン要素の箱の margin-box の右端と下端、文字片の右端と下端（ベースライン ＋ descent
 *       も含む）。最後の流れの子の下の余白は、余白が親を突き抜けるときは含めない。絶対配置の子は含めない。</li>
 *   <li>子孫のはみ出し: 子の border-box と、子が overflow を切らなければ子のはみ出し。</li>
 *   <li>{@code scroll = max(自分の大きさ, 中身の到達範囲 ＋ 終わりの padding と border, 子孫のはみ出し)}。</li>
 * </ul>
 *
 * <p>描画（M2c）の入力になる値で、今は一時アダプタが旧描画の {@code scrollWidth} などへ写す。1 回の写しの間だけの表
 * {@code memo}（断片 → 結果）で子の結果を使い回す（断片は不変なので値は変わらない）。</p>
 */
public final class ScrollableOverflow {
    private ScrollableOverflow() { }

    /** {@code f} の {@code {scrollWidth, scrollHeight, 子孫のはみ出しの右端, 下端}}。 */
    public static float[] of(LayoutFragment f, Map<LayoutFragment, float[]> memo, LayoutSession s) {
        return of(f, memo, s, null);
    }

    /**
     * {@link #of(LayoutFragment, Map, LayoutSession)} と同じ値。{@code chunks} は流れのチャンク {@code k} の到達範囲（{@link #chunk}。
     * 呼び手が作ったか、使い回したチャンクが持っていた値。null の要素・配列はその場で求める）。8,000 子の流れでも、使い回したチャンクの
     * 中は下りない（M3b-4c-2b-3a）。
     */
    public static float[] of(LayoutFragment f, Map<LayoutFragment, float[]> memo, LayoutSession s, float[][] chunks) {
        float[] r = memo.get(f);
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
     * 断片 {@code f} の一様なチャンク {@code k}（{@link ChunkedFlow#isUniformChunk}）の子の到達範囲。値はチャンクの原点（親の内容ボックスの
     * 左上から {@code chunkY[k]} 下）からで、チャンク（{@link FlowChunk} の {@code ==}）が同じなら同じ値になる（親の値を読まない）。
     * {@code {中身の右端, 下端, 最後の流れのブロックの子の下の余白を除いた下端, 子孫のはみ出しの右端, 下端, 印}}。
     */
    public static float[] chunk(LayoutFragment f, int k, Map<LayoutFragment, float[]> memo, LayoutSession s) {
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
                lines(ch.lines, x, y, a, memo, f.space.writingMode, s);
                if (lastI >= 0 && i > lastI) {
                    Acc tail = new Acc(Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY);
                    lines(ch.lines, x, y, tail, memo, f.space.writingMode, s);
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

    private static float[] compute(LayoutFragment f, Map<LayoutFragment, float[]> memo, LayoutSession s, float[][] given) {
        float w = f.width, h = f.height;
        if (f.box == null) return new float[]{w, h, w, h};
        if (OrthogonalFlow.isOuter(f)) return outer(f, memo, s);
        Style st = f.box.style;
        // 縁は要る辺だけを読む（BoxGeometry を作らない。M3d-9: 作ると C2 がインライン化して脱出解析で消すかどうかが実行ごとに揺れ、
        // 1 フレームの確保が 2 つの値を取った）。断片の書字方向の論理の辺（M8-2）
        float cbw = f.space.edgeBase();
        int wm = f.space.writingMode;
        float endR = edge(st, LogicalBox.padding(st, LogicalBox.RIGHT, wm), cbw, s) + edge(st, LogicalBox.borderWidth(st, LogicalBox.RIGHT, wm), cbw, s);
        float endB = edge(st, LogicalBox.padding(st, LogicalBox.BOTTOM, wm), cbw, s) + edge(st, LogicalBox.borderWidth(st, LogicalBox.BOTTOM, wm), cbw, s);
        Acc a = new Acc(f.insetLeft, f.insetTop, w, h);
        boolean any = false;
        if (f.lines != null) {
            lines(f.lines, f.insetLeft, f.insetTop, a, memo, wm, s);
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
                if (f.flow.isUniformChunk(k)) {
                    // 一様なチャンクはチャンクの原点からの値を足す（使い回したチャンクは呼び手が持っていた値。中を下りない）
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
                for (int i = 0; i < c.frags.length; i++) {
                    LayoutFragment ch = c.frags[i];
                    float x = f.insetLeft + c.x[i], y = f.insetTop + f.flow.y(k, i);
                    if (ch.box == null) { // 混在の流れの匿名の塊: 中の行
                        if (ch.lines != null) lines(ch.lines, x, y, a, memo, f.space.writingMode, s);
                        continue;
                    }
                    child(ch, x, y, k == lastK && i == lastI, a, memo, s);
                    any = true;
                }
            }
        }
        if (f.oof != null) { // 流れの外の断片のうち、絶対配置でないもの（fieldset の legend・外側のマーカー）
            for (PlacedFragment p : f.oof) {
                BoxNode b = p.frag().box;
                Position pos = b == null ? null : b.style.box.position;
                if (pos == Position.ABSOLUTE || pos == Position.FIXED) continue;
                child(p.frag(), p.x(), p.y(), false, a, memo, s);
                any = true;
            }
        }
        boolean visible = (st.box.overflowX == null || st.box.overflowX == Overflow.VISIBLE)
                && (st.box.overflowY == null || st.box.overflowY == Overflow.VISIBLE);
        // 枠線を重ねる表（クリップしない）: ブラウザはセルの端まで測る（外周の枠線の半分と padding を足さず、箱の大きさで下駄を履かせない。
        // 旧 ScrollExtentCalc の isCollapsedTable と同じ。G9）
        if (visible && TableBorders.collapses(f.box)) return new float[]{a.extR, a.extB, a.descR, a.descB};
        if (!any) {
            float startL = edge(st, LogicalBox.padding(st, LogicalBox.LEFT, wm), cbw, s) + edge(st, LogicalBox.borderWidth(st, LogicalBox.LEFT, wm), cbw, s);
            float startT = edge(st, LogicalBox.padding(st, LogicalBox.TOP, wm), cbw, s) + edge(st, LogicalBox.borderWidth(st, LogicalBox.TOP, wm), cbw, s);
            return new float[]{Math.max(w, startL + endR), Math.max(h, startT + endB), w, h};
        }
        return new float[]{Math.max(Math.max(w, a.extR + endR), a.descR), Math.max(Math.max(h, a.extB + endB), a.descB), a.descR, a.descB};
    }

    /** padding・border の 1 辺の幅（{@link BoxGeometry} の構築と同じ式: 負は 0）。 */
    private static float edge(Style st, long v, float cbw, LayoutSession s) {
        return Math.max(0, BoxGeometry.len(st, v, cbw, s));
    }

    /** 中身の到達範囲（{@code ext*}）と子孫のはみ出し（{@code desc*}）の集計。 */
    private static final class Acc {
        float extR, extB, descR, descB;

        Acc(float insetL, float insetT, float w, float h) {
            extR = insetL;
            extB = insetT;
            descR = w;
            descB = h;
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
    private static void child(LayoutFragment c, float x, float y, boolean last, Acc a, Map<LayoutFragment, float[]> memo, LayoutSession s) {
        Style cs = c.box.style;
        float cbw = c.space.edgeBase();
        int wm = c.space.writingMode; // 子を置いた流れ（親）の書字方向
        a.ext(x + c.width + BoxGeometry.len(cs, LogicalBox.margin(cs, LogicalBox.RIGHT, wm), cbw, s),
                y + c.height + (last ? 0 : BoxGeometry.len(cs, LogicalBox.margin(cs, LogicalBox.BOTTOM, wm), cbw, s)));
        a.desc(x + c.width, y + c.height);
        boolean clips = (cs.box.overflowX != null && cs.box.overflowX != Overflow.VISIBLE)
                || (cs.box.overflowY != null && cs.box.overflowY != Overflow.VISIBLE);
        if (!clips) {
            float[] r = of(c, memo, s);
            a.desc(x + r[2], y + r[3]);
        }
    }

    /**
     * 書字方向の根の外の断片 {@code f}（M8-2。親の軸）: 中の断片の到達範囲（根の軸）を、同じ物理の矩形を親の軸で見た矩形へ写す。ブロックの
     * 向きが逆（{@code vertical-rl} の根の左へのはみ出しなど）で原点より前へ出る分は、スクロールで届かないので数えない。
     */
    private static float[] outer(LayoutFragment f, Map<LayoutFragment, float[]> memo, LayoutSession s) {
        LayoutFragment in = OrthogonalFlow.inner(f);
        float[] r = of(in, memo, s);
        int own = in.space.writingMode, out = f.space.writingMode;
        float[] scroll = WritingModeConverter.between(own, out, 0, 0, r[0], r[1], in.width, in.height);
        float[] desc = WritingModeConverter.between(own, out, 0, 0, r[2], r[3], in.width, in.height);
        return new float[]{Math.max(f.width, scroll[0] + scroll[2]), Math.max(f.height, scroll[1] + scroll[3]),
                Math.max(f.width, desc[0] + desc[2]), Math.max(f.height, desc[1] + desc[3])};
    }

    /** 行の文字片・インライン要素の箱・原子（行の原点が {@code (ox, oy)}）。 */
    private static void lines(LineFragment[] lines, float ox, float oy, Acc a, Map<LayoutFragment, float[]> memo, int wm, LayoutSession s) {
        for (LineFragment l : lines) {
            float lx = ox + l.x(), ly = oy + l.y();
            for (LineFragment.Piece p : l.pieces()) {
                Style st = p.text().style;
                FontFace face = s.face(st);
                FontStyle fs = st.facts.fontStyle;
                float runH = InlineFlow.lineHeight(st, face), runBase = InlineFlow.runBaseline(st, s);
                float top = ly + (l.baseline() - InlineFlow.alignBaseline(st, s, wm)) + p.dy();
                float r = lx + p.x() + p.width(), b = top + Math.max(runH, runBase + face.descent(fs));
                a.ext(r, b);
                a.desc(r, b);
            }
            for (LineFragment.Span sp : l.spans()) {
                float r = lx + sp.x() + sp.width(), b = ly + sp.y() + sp.height();
                a.ext(r, b);
                a.desc(r, b);
            }
            for (PlacedFragment at : l.atoms()) child(at.frag(), lx + at.x(), ly + at.y(), false, a, memo, s);
        }
    }
}
