package io.github.bulixengine.benchmark.engine_comparison;

import io.github.bulixengine.benchmark.engine_comparison.PairSummary.Mismatch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * 表示の照合の 2 つの記録（本エンジンと Chrome）を、場面に書いた許容（{@link BenchScenario.Check}）で比べる（計画書 BX-353）。
 * 食い違いは全て強い食い違いで、1 つでもあれば {@link PairSummary} はその場面の組を全て比較から外す（同じ表示でない区間の時間を比べない）。
 */
public final class DisplayCheck {
    private DisplayCheck() { }

    /** 反映された入力の数の差の許容（入力の届きの遅れで窓の端の 1〜2 回がずれる）。 */
    static final int REFLECT_SLACK = 2;

    /**
     * 比べた結果。
     *
     * @param mismatches 食い違い（全て強い）
     * @param rectPx     矩形の差の最大（CSS px）
     * @param cellShare  升の色の差が閾値を超えた升の割合の最大
     * @param cellWorst  升の色の差の最大（0〜255）
     * @param reflected  反映された入力の数（本エンジン・Chrome。数えない場面は -1）
     */
    public record Result(List<Mismatch> mismatches, float rectPx, double cellShare, int cellWorst, int[] reflected) {
        public boolean same() {
            return mismatches.isEmpty();
        }
    }

    /** {@code core} と {@code chrome} の記録を場面 {@code def} の許容で比べる。 */
    public static Result compare(CheckRecord core, CheckRecord chrome, BenchScenario def) {
        List<Mismatch> out = new ArrayList<>();
        String sc = def.id();
        BenchScenario.Check c = def.check();
        hard(out, sc, "docHash", core.docHash, chrome.docHash);
        String view = def.viewWidthAfter(def.input() == BenchScenario.Input.OPEN ? 0 : c.frames()) + "x" + def.height() + "@" + fmt(def.dpr());
        hard(out, sc, "view(定義)/core", view, core.width + "x" + core.height + "@" + fmt(core.dpr));
        hard(out, sc, "view(定義)/chrome", view, chrome.width + "x" + chrome.height + "@" + fmt(chrome.dpr));
        if (def.input() != BenchScenario.Input.OPEN) {
            hard(out, sc, "inputs", String.valueOf(core.inputs), String.valueOf(chrome.inputs));
            if (core.reflected >= 0 || chrome.reflected >= 0) {
                if (Math.abs(core.reflected - chrome.reflected) > REFLECT_SLACK) {
                    out.add(new Mismatch(sc, 0, "reflected", String.valueOf(core.reflected), String.valueOf(chrome.reflected), true));
                }
            }
        }
        hard(out, sc, "rects", String.valueOf(core.rects), String.valueOf(chrome.rects));
        hard(out, sc, "points", String.valueOf(ks(core)), String.valueOf(ks(chrome)));
        hard(out, sc, "cells", core.cellPx + ":" + core.cols + "x" + core.rows, chrome.cellPx + ":" + chrome.cols + "x" + chrome.rows);
        float rectMax = 0;
        double shareMax = 0;
        int worst = 0;
        if (out.isEmpty()) {
            for (int i = 0; i < core.points.size(); i++) {
                CheckRecord.Point a = core.points.get(i), b = chrome.points.get(i);
                for (int r = 0; r < core.rects.size(); r++) {
                    float d = rectDiff(a.rects[r], b.rects[r]);
                    rectMax = Math.max(rectMax, d);
                    if (!(d <= c.rectPx())) {
                        out.add(new Mismatch(sc, a.k, "rect " + core.rects.get(r) + " k=" + a.k, Arrays.toString(a.rects[r]), Arrays.toString(b.rects[r]), true));
                    }
                }
                int over = 0;
                for (int j = 0; j < a.cells.length; j++) {
                    int d = cellDiff(a.cells[j], b.cells[j]);
                    worst = Math.max(worst, d);
                    if (d > c.cellLevel()) over++;
                }
                double share = a.cells.length == 0 ? 1 : over / (double) a.cells.length;
                shareMax = Math.max(shareMax, share);
                if (a.cells.length != b.cells.length || share > c.cellShare()) {
                    out.add(new Mismatch(sc, a.k, "pixels k=" + a.k, String.format(java.util.Locale.ROOT, "%.1f%% の升が差 %d を超える", share * 100, c.cellLevel()),
                            String.format(java.util.Locale.ROOT, "許容 %.1f%%", c.cellShare() * 100), true));
                }
            }
        }
        return new Result(out, rectMax, shareMax, worst, new int[]{core.reflected, chrome.reflected});
    }

    /** 矩形の 4 つの値の差の最大（片側が欠けていれば無限大）。 */
    static float rectDiff(float[] a, float[] b) {
        if (a == null || b == null || a.length != 4 || b.length != 4) return Float.POSITIVE_INFINITY;
        float d = 0;
        for (int i = 0; i < 4; i++) d = Math.max(d, Math.abs(a[i] - b[i]));
        return d;
    }

    /** 2 つの升の色の差（3 つの色の差の最大）。 */
    static int cellDiff(int a, int b) {
        return Math.max(Math.abs((a >> 16 & 0xff) - (b >> 16 & 0xff)), Math.max(Math.abs((a >> 8 & 0xff) - (b >> 8 & 0xff)), Math.abs((a & 0xff) - (b & 0xff))));
    }

    private static List<Integer> ks(CheckRecord r) {
        List<Integer> k = new ArrayList<>();
        for (CheckRecord.Point p : r.points) k.add(p.k);
        return k;
    }

    private static void hard(List<Mismatch> out, String sc, String field, String a, String b) {
        if (!Objects.equals(a, b)) out.add(new Mismatch(sc, 0, field, a, b, true));
    }

    private static String fmt(float v) {
        return v == (long) v ? String.valueOf((long) v) : String.valueOf(v);
    }
}
