package io.github.bulixengine.core.l1_base.text.font.font_file.glyph_outline;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 縦だけの軽い合わせ（ヒンティング）。字の水平な辺（横画の上下・丸みの頂）を画素の境界へ寄せ、横画の太さを整数の画素
 * （最低 1 画素）にし、ベースライン・x ハイト・キャップの高さの近くの辺はその丸めた高さへ揃える。ほかの点は、辺の元の高さ →
 * 寄せた高さの単調な区分線形の写像で動かす。横の位置・送り幅は変えない（FreeType の軽いヒンティングと同じ考え方）。
 *
 * <p>小さな字（12〜16 px）の漢字の横画と、Latin の x ハイトがにじまないためのもの。字の命令（TrueType の instructions）は
 * 読まない。</p>
 */
public final class VerticalHinter {

    /** 横画とみなす上下の辺の間の上限（em の割合）。 */
    static final float MAX_STEM_EM = 0.2f;
    /** 水平な辺とみなす長さの下限（em の割合）。 */
    static final float MIN_SEGMENT_EM = 0.01f;
    /** 揃える高さに寄せる距離の上限（画素）。これより離れた辺（大きな字の丸みのはみ出し）は自分で丸める。 */
    static final float BLUE_SNAP_PX = 0.5f;

    private VerticalHinter() {}

    /** 水平な辺。{@code inkAbove} はこの辺の上に墨がある（横画の下の辺）。 */
    record Edge(float y, boolean inkAbove, float x0, float x1) {}

    /**
     * 設計単位の輪郭 {@code o} を {@code scale} 倍した画素の輪郭（y が上向き）を、縦に合わせて返す。
     *
     * @param blues 揃える高さ（設計単位。ベースラインは常に含む）。0 以下は使わない
     */
    public static GlyphOutline hint(GlyphOutline o, double scale, int unitsPerEm, float... blues) {
        GlyphOutline px = o.transformed(scale, 0, 0, scale, 0, 0);
        if (o.isEmpty() || unitsPerEm <= 0) return px;
        int orient = OutlineEmbolden.orientation(o);
        if (orient == 0) return px;
        List<Edge> edges = edges(o, orient < 0, unitsPerEm);
        if (edges.isEmpty()) return px;
        float[] map = constraints(edges, scale, unitsPerEm, blues);
        if (map.length == 0) return px;
        for (int i = 0; i < px.points; i++) px.y[i] = warp(map, (float) (o.y[i] * scale));
        return px;
    }

    /** 水平な辺を集め、同じ高さ・同じ向きのものをまとめる。 */
    static List<Edge> edges(GlyphOutline o, boolean trueType, int upem) {
        float tol = Math.max(0.5f, upem / 1000f);
        float minLen = upem * MIN_SEGMENT_EM;
        List<Edge> raw = new ArrayList<>();
        int first = 0;
        for (int c = 0; c < o.contours; c++) {
            int last = o.ends[c];
            for (int i = first; i <= last; i++) {
                int j = i == last ? first : i + 1;
                float dy = o.y[j] - o.y[i], dx = o.x[j] - o.x[i];
                if (Math.abs(dy) > tol || Math.abs(dx) < minLen) continue;
                // 時計回り（TrueType）の外の輪郭は、上の辺を左から右へ通る
                boolean topFacing = trueType == (dx > 0);
                raw.add(new Edge((o.y[i] + o.y[j]) / 2, !topFacing, Math.min(o.x[i], o.x[j]), Math.max(o.x[i], o.x[j])));
            }
            first = last + 1;
        }
        raw.sort((a, b) -> Float.compare(a.y(), b.y()));
        List<Edge> merged = new ArrayList<>();
        for (Edge e : raw) {
            Edge m = null;
            for (int k = merged.size() - 1; k >= 0 && merged.get(k).y() >= e.y() - tol; k--) {
                if (merged.get(k).inkAbove() == e.inkAbove()) {
                    m = merged.get(k);
                    merged.set(k, new Edge(m.y(), m.inkAbove(), Math.min(m.x0(), e.x0()), Math.max(m.x1(), e.x1())));
                    break;
                }
            }
            if (m == null) merged.add(e);
        }
        return merged;
    }

    /** 辺の元の高さ → 寄せた高さ（画素）の組を、元の高さの順に並べて返す（{@code [o0, n0, o1, n1, ...]}）。 */
    static float[] constraints(List<Edge> edges, double scale, int upem, float[] blues) {
        int n = edges.size();
        float[] target = new float[n];
        boolean[] done = new boolean[n];
        float maxStem = upem * MAX_STEM_EM;
        // 横画: 墨が上にある辺と、そのすぐ上の墨が下にある辺（横に重なる）を組にする
        for (int b = 0; b < n; b++) {
            Edge lo = edges.get(b);
            if (!lo.inkAbove() || done[b]) continue;
            int best = -1;
            for (int t = b + 1; t < n; t++) {
                Edge hi = edges.get(t);
                if (hi.y() - lo.y() > maxStem) break;
                if (hi.x1() <= lo.x0() || hi.x0() >= lo.x1()) continue;
                // 横に重なる別の下の辺が先に来たら、lo は横画の下ではない（縦画の下端など）
                if (hi.inkAbove()) break;
                if (done[t]) break;
                best = t;
                break;
            }
            if (best < 0) continue;
            Edge hi = edges.get(best);
            float yb = (float) (lo.y() * scale), yt = (float) (hi.y() * scale);
            float w = yt - yb;
            int width = Math.max(1, Math.round(w));
            float blueLo = blue(yb, scale, blues), blueHi = blue(yt, scale, blues);
            float nb;
            if (!Float.isNaN(blueLo)) nb = blueLo;
            else if (!Float.isNaN(blueHi)) nb = blueHi - width;
            else nb = Math.round((yb + yt) / 2f - width / 2f);
            target[b] = nb;
            target[best] = nb + width;
            done[b] = done[best] = true;
        }
        // 組にならない辺（丸みの頂・飾り）: 揃える高さの近くならそこへ、ほかは最も近い画素の境界へ
        for (int i = 0; i < n; i++) {
            if (done[i]) continue;
            float y = (float) (edges.get(i).y() * scale);
            float b = blue(y, scale, blues);
            target[i] = Float.isNaN(b) ? Math.round(y) : b;
        }
        if (collapses(edges, target, scale)) return new float[0];
        // 元の高さの順に並べ、寄せた高さが逆転する組は捨てる（写像を単調に保つ）
        float[] out = new float[n * 2];
        int k = 0;
        float lastNew = Float.NEGATIVE_INFINITY, lastOld = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < n; i++) {
            float y = (float) (edges.get(i).y() * scale);
            if (target[i] < lastNew) continue;
            if (y == lastOld) continue;
            out[k++] = y;
            out[k++] = target[i];
            lastNew = target[i];
            lastOld = y;
        }
        return Arrays.copyOf(out, k);
    }

    /**
     * 寄せた位置で、元は隙間のあった 2 つの辺（下の横画の上の辺と、横に重なる上の横画の下の辺）の隙間が 1 画素より狭くなるか。
     * 混んだ漢字（小さな字の「章」）は画素の行が足りず、どう丸めても横画がくっついて画が消えるので、その字は合わせない。
     */
    private static boolean collapses(List<Edge> edges, float[] target, double scale) {
        int n = edges.size();
        for (int i = 0; i < n; i++) {
            Edge lo = edges.get(i);
            if (lo.inkAbove()) continue; // 墨が下にある辺（横画の上の辺）から上の隙間を見る
            float loY = (float) (lo.y() * scale);
            for (int j = i + 1; j < n; j++) {
                Edge hi = edges.get(j);
                float hiY = (float) (hi.y() * scale);
                if (hiY - loY > 2f) break;
                if (!hi.inkAbove() || hi.x1() <= lo.x0() || hi.x0() >= lo.x1()) continue;
                if (hiY - loY > 0.2f && target[j] - target[i] < 1f) return true;
                break;
            }
        }
        return false;
    }

    /** {@code y}（画素）が揃える高さの近くなら、その丸めた高さ。無ければ NaN。ベースライン（0）は常に揃える高さ。 */
    private static float blue(float y, double scale, float[] blues) {
        if (Math.abs(y) <= BLUE_SNAP_PX) return 0f;
        for (float b : blues) {
            if (b <= 0) continue;
            float by = (float) (b * scale);
            if (Math.abs(y - by) <= BLUE_SNAP_PX) return Math.round(by);
        }
        return Float.NaN;
    }

    /** 単調な区分線形の写像。範囲の外は端の組のずれだけ動かす。 */
    private static float warp(float[] map, float y) {
        int n = map.length / 2;
        if (y <= map[0]) return y + (map[1] - map[0]);
        if (y >= map[(n - 1) * 2]) return y + (map[(n - 1) * 2 + 1] - map[(n - 1) * 2]);
        int lo = 0, hi = n - 1;
        while (hi - lo > 1) {
            int mid = (lo + hi) >>> 1;
            if (map[mid * 2] <= y) lo = mid;
            else hi = mid;
        }
        float o0 = map[lo * 2], n0 = map[lo * 2 + 1], o1 = map[hi * 2], n1 = map[hi * 2 + 1];
        return n0 + (y - o0) * (n1 - n0) / (o1 - o0);
    }
}
