package com.nishiyu.enderframelib.core.paint.scene;

import com.nishiyu.enderframelib.core.paint.model.PaintItem;

import java.util.Arrays;

/**
 * property tree の動いている値（M3d-5。計画書 §3.5a）: 節の錨（変形・不透明度を子孫へ渡す箱・スクロールの中身・つまみ）ごとの、論理の側が目標を
 * 渡した不変の曲線（{@link MotionCurve}）。動いている（遅延の間を含む）か、終わった後も目標と違う値に止まる（キーフレームの
 * {@code animation-fill-mode: forwards}）錨だけを持ち、ほかの錨は層の静的な値のまま。
 *
 * <p>transform の木（{@link TransformTree}）と effect（不透明度）の値はこの 1 つで、同じ錨の曲線が両方を持つ（CSS の遷移は錨ごとに変形と不透明度を
 * 一緒に解く）。読み手（走査器・当たり判定・CSSOM）は自分の時刻で曲線を引く。作った後は変えない（スレッドをまたいで読んでよい）。
 * 錨は節の番号の昇順に並べ、同じ節の中は部品の ID で引く。</p>
 */
public final class MotionFrame {
    private static final int[] NO_INTS = new int[0];

    /** 動いている錨の無い値。 */
    public static final MotionFrame NONE = new MotionFrame(NO_INTS, new String[0], new MotionCurve[0]);

    private final int[] nodes;
    private final String[] ids;
    private final MotionCurve[] curves;

    private MotionFrame(int[] nodes, String[] ids, MotionCurve[] curves) {
        this.nodes = nodes;
        this.ids = ids;
        this.curves = curves;
    }

    /** 錨を足して作る道具（論理の側の {@code AnchorMotion} が使う）。 */
    public static final class Builder {
        private int[] nodes = new int[8];
        private String[] ids = new String[8];
        private MotionCurve[] curves = new MotionCurve[8];
        private int n;

        /** 節 {@code node} の部品 {@code id}（節の錨は節の鍵）の曲線 {@code curve} を足す。 */
        public Builder add(int node, String id, MotionCurve curve) {
            if (n == nodes.length) {
                nodes = Arrays.copyOf(nodes, n * 2);
                ids = Arrays.copyOf(ids, n * 2);
                curves = Arrays.copyOf(curves, n * 2);
            }
            nodes[n] = node;
            ids[n] = id != null ? id : "";
            curves[n] = curve;
            n++;
            return this;
        }

        public MotionFrame build() {
            if (n == 0) return NONE;
            boolean sorted = true; // 節の順に足した列（論理の側の作り直し）は並べ替えない
            for (int i = 1; i < n && sorted; i++) sorted = nodes[i - 1] <= nodes[i];
            if (sorted) return new MotionFrame(Arrays.copyOf(nodes, n), Arrays.copyOf(ids, n), Arrays.copyOf(curves, n));
            Integer[] order = new Integer[n];
            for (int i = 0; i < n; i++) order[i] = i;
            Arrays.sort(order, (a, b) -> Integer.compare(nodes[a], nodes[b]));
            int[] sn = new int[n];
            String[] si = new String[n];
            MotionCurve[] sc = new MotionCurve[n];
            for (int i = 0; i < n; i++) {
                sn[i] = nodes[order[i]];
                si[i] = ids[order[i]];
                sc[i] = curves[order[i]];
            }
            return new MotionFrame(sn, si, sc);
        }
    }

    /** 錨が 1 つも無いか。 */
    public boolean isEmpty() {
        return nodes.length == 0;
    }

    /** 錨の数。 */
    public int size() {
        return nodes.length;
    }

    /** 節 {@code node} の錨があるか。 */
    public boolean hasNode(int node) {
        return first(node) >= 0;
    }

    /** 節 {@code node} の部品 {@code id}（節の錨は節の鍵）の曲線（無ければ null）。 */
    public MotionCurve curve(int node, String id) {
        String key = id != null ? id : "";
        for (int i = first(node); i >= 0 && i < nodes.length && nodes[i] == node; i++) {
            if (ids[i].equals(key)) return curves[i];
        }
        return null;
    }

    /** 節 {@code node} の錨 {@code anchor}（走査が組んだ錨の値。ID を作らずに比べる）の曲線（無ければ null）。 */
    public MotionCurve curve(int node, PaintItem anchor) {
        for (int i = first(node); i >= 0 && i < nodes.length && nodes[i] == node; i++) {
            if (anchor.idIs(ids[i]) || (ids[i].isEmpty() && anchor.id() == null)) return curves[i];
        }
        return null;
    }

    /** 時刻 {@code now} に動いている錨があるか。 */
    public boolean activeAt(long now) {
        for (MotionCurve c : curves) if (c.activeAt(now)) return true;
        return false;
    }

    /**
     * 時刻 {@code now} に動いている錨の節の番号（昇順・重なり無し。番号 0〈節を持たない錨の置き場〉は返さない）。カリングで飛ばさない節
     * （{@link MovingLayers}）に使う。無ければ空の配列。
     */
    public int[] movingNodes(long now) {
        if (nodes.length == 0) return NO_INTS;
        int[] out = null;
        int k = 0;
        for (int i = 0; i < nodes.length; i++) {
            if (nodes[i] <= 0 || !curves[i].activeAt(now) || (k > 0 && out[k - 1] == nodes[i])) continue;
            if (out == null) out = new int[nodes.length];
            out[k++] = nodes[i];
        }
        return out == null ? NO_INTS : k == out.length ? out : Arrays.copyOf(out, k);
    }

    /** 錨の節の番号（昇順・重なり無し）。 */
    public int[] nodes() {
        if (nodes.length == 0) return NO_INTS;
        int[] out = new int[nodes.length];
        int k = 0;
        for (int i = 0; i < nodes.length; i++) if (k == 0 || out[k - 1] != nodes[i]) out[k++] = nodes[i];
        return k == out.length ? out : Arrays.copyOf(out, k);
    }

    /** 時刻 {@code now} より後に止まる錨の、いちばん早い止まる時刻（無ければ {@link Long#MAX_VALUE}）。 */
    public long nextEndAfter(long now) {
        long end = Long.MAX_VALUE;
        for (MotionCurve c : curves) {
            long u = c.until();
            if (u > now && u < end) end = u;
        }
        return end;
    }

    /** 節 {@code node} の最初の錨の位置（無ければ -1）。 */
    private int first(int node) {
        int i = Arrays.binarySearch(nodes, node);
        if (i < 0) return -1;
        while (i > 0 && nodes[i - 1] == node) i--;
        return i;
    }
}
