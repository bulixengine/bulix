package com.nishiyu.enderframelib.core.layout.fragment;

import com.nishiyu.enderframelib.core.box.BoxKind;
import com.nishiyu.enderframelib.core.box.BoxNode;
import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.css.model.BorderStyle;
import com.nishiyu.enderframelib.core.css.model.Visibility;

import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.Map;

/**
 * 枠線を重ねる表の描く形（M8-9 ④。CSS 2.2 §17.6.2）: 格子の辺ごとに勝った枠線（{@link TableBorders#resolve}）を、辺の線の中心に沿った
 * 全幅の片として持つ。表の層が子のブロックの段（セルの背景）の後、行の中身の前に描く（セルと表は自分の枠線を描かない）。
 *
 * <p>片は表の書字方向の論理の矩形（表の border-box から）と、勝った枠線を持つ箱のスタイル・辺（{@link LogicalBox} の辺。direction を解いた後）で
 * 持つ。物理の枠への写しと色は描画の出口（{@code SceneEmitter}）が行う（決定 DA）。位置は整形した表の断片（行・セルの断片の位置）から、
 * スタイル（勝ち・線種）は最新の箱から読む（描く値だけが変わった箱は整形し直さない。表の層は子孫の箱が替わると作り直す）。片は詰めた配列で
 * 持ち、行ごとの帯（{@link #bandStart}）で見える行だけを描ける。</p>
 *
 * <p>LIMITATION(制約): 位置の分かる行・セルの断片の無い線（どのセルも始まらない列の線）は隣の線から等分で補う。辺の交わる角は横の片を縦の
 * 辺の半分まで伸ばして埋め、角の勝ちは比べない（後から描く横の片が上に乗る）。</p>
 */
public final class TableBorderPaint {
    /** 片 k の論理の矩形 {x, y, w, h}（表の border-box から）。 */
    private final float[] rects;
    /** 片の線種（{@link BorderStyle} の序数。inset / outset は ridge / groove に読み替え済み）と、勝った枠線を持つ箱の辺（{@link LogicalBox} の辺）。 */
    private final byte[] styles, sides;
    /** 勝った枠線を持つ箱のスタイル（色を読む）。 */
    private final Style[] owners;
    /** 帯 b（行 b の上の横の辺と行 b の縦の辺）の片は {@code bandStart[b]}〜{@code bandStart[b + 1]}。 */
    private final int[] bandStart;

    private TableBorderPaint(float[] rects, byte[] styles, byte[] sides, Style[] owners, int[] bandStart) {
        this.rects = rects;
        this.styles = styles;
        this.sides = sides;
        this.owners = owners;
        this.bandStart = bandStart;
    }

    public int size() { return styles.length; }

    public int bandCount() { return bandStart.length - 1; }

    public int bandStart(int b) { return bandStart[b]; }

    /** 片 k の論理の矩形の値 {@code i}（0 = x・1 = y・2 = w・3 = h）。 */
    public float rect(int k, int i) { return rects[k * 4 + i]; }

    public BorderStyle style(int k) { return BorderStyle.values()[styles[k]]; }

    /** 片 k の勝った枠線を持つ箱のスタイル。 */
    public Style owner(int k) { return owners[k]; }

    /** 片 k の勝った枠線の辺（0 = 上・1 = 右・2 = 下・3 = 左。表の書字方向の論理の辺で、左右は direction を解いた後）。 */
    public int side(int k) { return sides[k]; }

    /** 表の断片 {@code f}（整形した側）と最新の表の箱 {@code latest} の描く形。辺が無ければ null。 */
    public static TableBorderPaint of(LayoutFragment f, BoxNode latest, LayoutSession s) {
        TableStructure laid = TableStructure.of(f.box), cur = TableStructure.of(latest);
        if (!sameShape(laid, cur)) cur = laid;
        int rows = laid.rows.size(), cols = laid.columnCount;
        if (rows == 0 || cols == 0 || f.flow == null) return null;
        int wm = f.space.writingMode;
        boolean rtl = latest.style.facts.rtl;
        TableBorders.Grid g = TableBorders.resolve(latest, cur, wm, s);
        float[] rowLine = new float[rows + 1], colLine = new float[cols + 1];
        if (!lines(f, laid, rtl, rowLine, colLine)) return null;
        Builder out = new Builder(rows);
        for (int r = 0; r <= rows; r++) {
            out.band(r);
            for (int c = 0; c < cols; c++) { // 横の辺: 交わる縦の辺の太い方の半分まで両端を伸ばす
                int e = g.h(r, c);
                if (g.hS[e] == null || g.hW[e] <= 0) continue;
                float a = colLine[c], b = colLine[c + 1];
                float lo = Math.min(a, b) - joint(g, r, Math.min(a, b) == a ? c : c + 1) / 2;
                float hi = Math.max(a, b) + joint(g, r, Math.max(a, b) == b ? c + 1 : c) / 2;
                out.add(lo, rowLine[r] - g.hW[e] / 2, hi - lo, g.hW[e], g.hS[e], g.hOwner[e], g.hSide[e], rtl);
            }
            if (r == rows) break;
            for (int c = 0; c <= cols; c++) { // 縦の辺
                int e = g.v(r, c);
                if (g.vS[e] == null || g.vW[e] <= 0) continue;
                out.add(colLine[c] - g.vW[e] / 2, rowLine[r], g.vW[e], rowLine[r + 1] - rowLine[r], g.vS[e], g.vOwner[e], g.vSide[e], rtl);
            }
        }
        return out.build();
    }

    /** 線 {@code (r, c)} で交わる縦の辺の太い方の幅。 */
    private static float joint(TableBorders.Grid g, int r, int c) {
        float w = 0;
        if (r > 0) w = Math.max(w, g.vW[g.v(r - 1, c)]);
        if (r < g.rows) w = Math.max(w, g.vW[g.v(r, c)]);
        return w;
    }

    private static boolean sameShape(TableStructure a, TableStructure b) {
        if (a.rows.size() != b.rows.size() || a.columnCount != b.columnCount || a.cells.size() != b.cells.size()) return false;
        for (int i = 0; i < a.cells.size(); i++) {
            TableStructure.Cell x = a.cells.get(i), y = b.cells.get(i);
            if (x.row != y.row || x.col != y.col || x.rowSpan != y.rowSpan || x.colSpan != y.colSpan) return false;
        }
        return true;
    }

    /**
     * 行の線（ブロックの軸）と列の線（インラインの軸。rtl なら列の始めは右）の位置を断片から読む（表の border-box の論理の座標）。
     * 読めなければ false。
     */
    private static boolean lines(LayoutFragment f, TableStructure t, boolean rtl, float[] rowLine, float[] colLine) {
        Map<BoxNode, float[]> at = new IdentityHashMap<>();
        f.flow.forEach((child, x, y) -> place(child, f.insetLeft + x, f.insetTop + y, at));
        int rows = t.rows.size(), cols = t.columnCount;
        Arrays.fill(rowLine, Float.NaN);
        Arrays.fill(colLine, Float.NaN);
        for (int r = 0; r < rows; r++) {
            float[] p = at.get(t.rows.get(r));
            if (p == null) continue;
            rowLine[r] = p[1];
            rowLine[r + 1] = p[1] + p[3];
        }
        for (TableStructure.Cell c : t.cells) {
            float[] p = at.get(c.box);
            if (p == null) continue;
            int end = Math.min(cols, c.col + c.colSpan);
            colLine[c.col] = rtl ? p[0] + p[2] : p[0];
            if (Float.isNaN(colLine[end])) colLine[end] = rtl ? p[0] : p[0] + p[2];
        }
        return fill(rowLine) && fill(colLine);
    }

    /** 行グループ・行・セルの断片の位置 {x, y, 幅, 高さ} を集める（セルの位置は相対位置のずれを含む）。 */
    private static void place(LayoutFragment f, float x, float y, Map<BoxNode, float[]> at) {
        if (f.box == null) return;
        BoxKind k = f.box.kind;
        if (k == BoxKind.TABLE_CELL) {
            at.put(f.box, new float[]{x, y, f.width, f.height});
            return;
        }
        if (k != BoxKind.TABLE_ROW && k != BoxKind.TABLE_ROW_GROUP) return;
        at.put(f.box, new float[]{x, y, f.width, f.height});
        if (f.flow != null) f.flow.forEach((child, cx, cy) -> place(child, x + cx, y + cy, at));
    }

    /** 読めなかった線を前後の線から等分で補う。1 本も読めなければ false。 */
    private static boolean fill(float[] line) {
        int known = -1;
        for (int i = 0; i < line.length; i++) {
            if (Float.isNaN(line[i])) continue;
            if (known < 0) for (int j = 0; j < i; j++) line[j] = line[i];
            else for (int j = known + 1; j < i; j++) line[j] = line[known] + (line[i] - line[known]) * (j - known) / (i - known);
            known = i;
        }
        if (known < 0) return false;
        for (int j = known + 1; j < line.length; j++) line[j] = line[known];
        return true;
    }

    /** 片を詰める作業域。 */
    private static final class Builder {
        private float[] rects = new float[64];
        private byte[] styles = new byte[16], sides = new byte[16];
        private Style[] owners = new Style[16];
        private final int[] bandStart;
        private int n;

        Builder(int rows) {
            this.bandStart = new int[rows + 2];
        }

        void band(int b) {
            bandStart[b] = n;
        }

        /** 論理の矩形の片（線種 {@code bs}、色は {@code owner} の方向の辺 {@code side}）。 */
        void add(float x, float y, float w, float h, BorderStyle bs, Style owner, int side, boolean rtl) {
            if (owner.inherited.visibility != Visibility.VISIBLE) return; // 見えない箱の枠線は描かない（幅は持つ）
            if (n * 4 + 4 > rects.length) rects = Arrays.copyOf(rects, rects.length * 2);
            if (n + 1 > styles.length) {
                styles = Arrays.copyOf(styles, styles.length * 2);
                sides = Arrays.copyOf(sides, sides.length * 2);
                owners = Arrays.copyOf(owners, owners.length * 2);
            }
            rects[n * 4] = x;
            rects[n * 4 + 1] = y;
            rects[n * 4 + 2] = w;
            rects[n * 4 + 3] = h;
            BorderStyle drawn = bs == BorderStyle.INSET ? BorderStyle.RIDGE : bs == BorderStyle.OUTSET ? BorderStyle.GROOVE : bs; // §17.6.2
            styles[n] = (byte) drawn.ordinal();
            sides[n] = (byte) TableBorders.logical(side, rtl);
            owners[n] = owner;
            n++;
        }

        TableBorderPaint build() {
            bandStart[bandStart.length - 1] = n;
            if (n == 0) return null;
            return new TableBorderPaint(Arrays.copyOf(rects, n * 4), Arrays.copyOf(styles, n), Arrays.copyOf(sides, n), Arrays.copyOf(owners, n),
                    bandStart);
        }
    }
}
